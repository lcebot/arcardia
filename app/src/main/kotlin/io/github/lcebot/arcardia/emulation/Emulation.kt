package io.github.lcebot.arcardia.emulation

import android.app.Activity
import android.content.Context
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.module.Module
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Why the active card is not being emulated. */
enum class Failure {
    NFC_OFF,
    NO_FELICA_EMULATION,

    /** A field of the card is not valid. */
    INVALID_CARD,

    /** The card needs the module, which is not loaded in the NFC service. */
    NEEDS_MODULE,

    /** The NFC service refused the card's IDm or system code. */
    REFUSED,

    /** The NFC service could not be reached. */
    UNAVAILABLE,
}

/** How a reader's exchange with the emulated card ended, as the emulator service saw it. */
enum class ReaderResult {
    /** The reader read the card's data. */
    READ,

    /** The reader asked for data the card does not have, and read nothing. */
    REFUSED,
}

sealed interface EmulationState {
    /** Nothing to emulate: no card, no Arcardia page in front, or the reader is in use. */
    data object Idle : EmulationState

    data class Starting(val cardId: String) : EmulationState

    data class Ready(val cardId: String) : EmulationState

    data class Failed(val cardId: String?, val failure: Failure) : EmulationState
}

/**
 * Emulation of the active card, for as long as an Arcardia page that hosts it is resumed. What
 * should be emulated is one state, the latest of which [collectLatest] applies: a newer state
 * cancels a run in progress, so there is only ever one run and no older run can finish after a
 * newer one. A run registers the card with one disable and enable cycle.
 *
 * Two outputs say what happens: [state], for the pages, which holds across a handover between
 * pages, and [emulated], the card registered with the NFC service at this moment, which the
 * emulator service answers for.
 */
object Emulation {
    /** How long a run waits for the hooks to confirm a new PMm before registering anyway. */
    private const val ARM_TIMEOUT_MS = 500L

    /**
     * How long the state holds once no page hosts the card. Opening one Arcardia page from another
     * pauses the first before the second resumes; holding through that gap keeps every line from
     * dropping to idle and getting ready again for a card that goes on being emulated.
     */
    private const val HANDOVER_MS = 600L

    /** How often, and how far apart, a registration refused with a reader near is tried again. */
    private const val REFUSED_RETRIES = 6
    private const val REFUSED_RETRY_MS = 500L

    private class Local(val host: Activity?, val paused: Boolean, val attempt: Int)

    private class Desired(
        val host: Activity?,
        val paused: Boolean,
        val attempt: Int,
        val card: Card?,
        val readiness: Readiness,
    )

    private val nfcThread = Executors.newSingleThreadExecutor { Thread(it, "arcardia-nfc") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val local = MutableStateFlow(Local(null, paused = false, attempt = 0))
    private val _state = MutableStateFlow<EmulationState>(EmulationState.Idle)
    private val _emulated = MutableStateFlow<Card?>(null)
    private val _results = MutableSharedFlow<ReaderResult>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private lateinit var nfc: NfcFacade

    /** The PMm the hooks last confirmed, so a run that keeps it does not wait for them again. */
    private var armedPmm: String? = null
    private var armed = false

    val state: StateFlow<EmulationState> = _state.asStateFlow()

    /**
     * The card registered with the NFC service and enabled for a page, as it was registered: the IDm
     * a reader polls for is this card's, so its blocks are the ones to serve. Null while nothing is.
     */
    val emulated: StateFlow<Card?> = _emulated.asStateFlow()

    /** How each exchange of a reader with the emulated card ended. */
    val results: SharedFlow<ReaderResult> = _results.asSharedFlow()

    /** Whether a reader's field reaches the phone, where the NFC service reports it. */
    val readerNear: StateFlow<Boolean> get() = nfc.field

    val hasFelicaEmulation: Boolean get() = nfc.hasFelicaEmulation

    /** Everything that decides whether a card can be emulated, as currently known. */
    lateinit var readiness: StateFlow<Readiness>
        private set

    /** Whether NFC is on, as far as known: on until the NFC service has said otherwise. */
    lateinit var nfcOn: StateFlow<Boolean>
        private set

    fun init(context: Context) {
        nfc = NfcFacade(context)
        val store = CardStore.of(context)
        scope.launch(nfcThread) {
            nfc.refreshNfcState()
            nfc.watchField()
        }
        readiness = combine(nfc.nfcState, Module.state, Module.reports) { on, module, reports ->
            Readiness(on, nfc.hasFelicaEmulation, module, reports)
        }.stateIn(scope, SharingStarted.Eagerly, Readiness(null, nfc.hasFelicaEmulation, Module.state.value, Module.reports.value))
        nfcOn = nfc.nfcState.map { it != false }.stateIn(scope, SharingStarted.Eagerly, true)
        // Emulation follows NFC and the module, not the hooks' reports, which change with every PMm armed.
        val gate = readiness.distinctUntilChanged { a, b -> a.nfcOn == b.nfcOn && a.module == b.module }
        val desired = combine(
            local,
            store.wallet.map { it.activeCard }.distinctUntilChanged(),
            gate,
        ) { l, card, ready -> Desired(l.host, l.paused, l.attempt, card, ready) }
        scope.launch { desired.collectLatest(::run) }
    }

    /**
     * [activity] is resumed and shows the active card; called from its onResume. The module's scope
     * and the running NFC service change while the app is away, as in LSPosed, so they are asked
     * again as any page comes back.
     */
    fun attach(activity: Activity) {
        nfc.resumed()
        local.update { Local(activity, it.paused, it.attempt) }
        scope.launch { Module.refresh() }
    }

    /**
     * [activity] is pausing. The emulator is disabled here, on the main thread, while the activity
     * can still do so; the NFC service would disable it anyway once the app leaves the foreground.
     */
    fun detach(activity: Activity) {
        if (local.value.host !== activity) return
        local.update { Local(null, it.paused, it.attempt) }
        _emulated.value = null
        nfc.release(activity)
    }

    /** Pauses emulation while the phone reads a card itself. */
    fun pause(paused: Boolean) {
        local.update { Local(it.host, paused, it.attempt) }
    }

    fun retry() {
        local.update { Local(it.host, it.paused, it.attempt + 1) }
    }

    /** Called by the emulator service as a reader's exchange with the card ends in [result]. */
    fun report(result: ReaderResult) {
        _results.tryEmit(result)
    }

    private suspend fun run(desired: Desired) {
        val host = desired.host
        val card = desired.card
        if (host == null || card == null) {
            // A page still in front with no card left stops serving the one it had.
            if (host != null) stop(host) else if (card != null) delay(HANDOVER_MS)
            _state.value = EmulationState.Idle
            return
        }
        if (desired.paused) {
            _state.value = EmulationState.Idle
            stop(host)
            return
        }
        val readiness = desired.readiness
        if (readiness.pending) {
            // Decided by the next readiness, which collectLatest brings as soon as it is known.
            // Another card registered before stops meanwhile, so no reader gets it under this one's name.
            if (_emulated.value.let { it != null && it != card }) stop(host)
            _state.value = EmulationState.Starting(card.id)
            return
        }
        val failure = readiness.failure(card)
        if (failure != null) {
            // Whatever an earlier run registered stops too, so no reader polls a card the page says is off.
            stop(host)
            _state.value = EmulationState.Failed(card.id, failure)
            return
        }
        // A card that was ready a moment ago and is unchanged, as across a handover between pages,
        // reads as ready while it is registered again rather than getting ready from the start.
        val keepsReady = _state.value.let { it is EmulationState.Ready && it.cardId == card.id } && _emulated.value.let { it == null || it == card }
        if (!keepsReady) _state.value = EmulationState.Starting(card.id)
        if (readiness.hooked) armPmm(card)
        _state.value = when (register(host, card)) {
            Registration.DONE -> {
                _emulated.value = card
                EmulationState.Ready(card.id)
            }
            // The page is going away; the next one starts its own run.
            Registration.HOST_GONE -> EmulationState.Idle
            Registration.REFUSED -> EmulationState.Failed(card.id, Failure.REFUSED)
            Registration.FAILED -> EmulationState.Failed(card.id, Failure.UNAVAILABLE)
        }
    }

    /**
     * Registers [card] for [host]. The NFC service refuses a new registration while a reader's
     * session is under way, as when another card is put in use with the phone still on a reader. The
     * session ends when the reader is done, which a reader that keeps its field on does not show, so
     * a refusal with a reader in the field is tried again as the field drops or a moment passes, a
     * few times, before it stands as a failure with a retry button.
     */
    private suspend fun register(host: Activity, card: Card): Registration {
        repeat(REFUSED_RETRIES) {
            // The cycle disables the service first, so from here nothing is registered until it is done.
            _emulated.value = null
            val result = withContext(nfcThread) { nfc.register(host, card.idm, card.systemCode) }
            if (result != Registration.REFUSED || !nfc.field.value) return result
            _state.value = EmulationState.Starting(card.id)
            withTimeoutOrNull(REFUSED_RETRY_MS) { nfc.field.first { !it } }
        }
        _emulated.value = null
        return withContext(nfcThread) { nfc.register(host, card.idm, card.systemCode) }
    }

    private suspend fun stop(host: Activity) {
        _emulated.value = null
        withContext(nfcThread) { nfc.disable(host) }
    }

    /**
     * Gives the hooks the card's PMm and waits briefly for them to confirm, so the registration that
     * follows carries it. Without a confirmation the card is registered anyway: the PMm may then be
     * the previous one until the next run. A card with the manifest's own PMm is armed with it too,
     * rather than left to the manifest, so the hooks report every card's PMm as they put it in place
     * and the status never shows the PMm of a card emulated before.
     */
    private suspend fun armPmm(card: Card) {
        val pmm = card.pmm
        if (armed && armedPmm == pmm) return
        val seq = Module.arm(pmm) ?: return
        val confirmed = withTimeoutOrNull(ARM_TIMEOUT_MS) { Module.reports.first { it.armedSeq >= seq } } != null
        armed = confirmed
        armedPmm = pmm
    }
}
