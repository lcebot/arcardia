package io.github.lcebot.arcardia.emulation

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.nfc.cardemulation.NfcFCardEmulation
import android.util.Log
import io.github.lcebot.arcardia.felica.EmuCardService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How registering a card with the NFC service went. */
enum class Registration { DONE, REFUSED, HOST_GONE, FAILED }

/**
 * The NFC calls emulation needs. Each is a binder call into the NFC service, which can block for a
 * while as the service starts, so callers run them off the main thread, one at a time. A call that
 * fails looks the adapter up once more and tries again, in case the NFC service restarted.
 */
class NfcFacade(context: Context) {
    private val app = context.applicationContext
    private val component = ComponentName(app, EmuCardService::class.java)

    /** Written on the NFC thread and read by [release] on the main thread. */
    @Volatile private var emulation: NfcFCardEmulation? = null

    /**
     * The page that last paused, until it resumes. A registration for it that is still under way on
     * the NFC thread as it pauses must not leave the service enabled for it.
     */
    @Volatile private var released: Activity? = null

    val hasFelicaEmulation: Boolean = app.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION_NFCF)

    private val _nfcState = MutableStateFlow<Boolean?>(null)

    /** Whether NFC is switched on, or null until [refreshNfcState] or the NFC service has said. */
    val nfcState: StateFlow<Boolean?> = _nfcState.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_OFF)
                _nfcState.value = state == NfcAdapter.STATE_ON
            }
        }
        // Sent by the NFC service, which does not run as the system, and protected, so no app can fake it.
        app.registerReceiver(receiver, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED), Context.RECEIVER_EXPORTED)
    }

    private val _field = MutableStateFlow(false)

    /**
     * Whether a reader's field reaches the phone, as the NFC service reports it once [watchField]
     * has asked. The controller answers a reader's polling on its own, so for a card that readers
     * know by its IDm alone, the field is all the phone learns of a reader.
     */
    val field: StateFlow<Boolean> = _field.asStateFlow()

    /**
     * Starts following the reader's field; a binder call. A phone whose NFC service does not report
     * the field leaves [field] off.
     */
    fun watchField() {
        val adapter = NfcAdapter.getDefaultAdapter(app) ?: return
        try {
            CardEmulation.getInstance(adapter).registerNfcEventCallback(
                app.mainExecutor,
                object : CardEmulation.NfcEventCallback {
                    override fun onRemoteFieldChanged(isDetected: Boolean) {
                        _field.value = isDetected
                    }
                },
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "reader field not followed", e)
        }
    }

    /** Reads whether NFC is on; a binder call. */
    fun refreshNfcState() {
        _nfcState.value = try {
            NfcAdapter.getDefaultAdapter(app)?.isEnabled == true
        } catch (e: RuntimeException) {
            false
        }
    }

    /**
     * Registers the card's [idm] and [systemCode] for the emulator service and enables it for
     * [host]. The service is disabled first: the NFC service compares registered identifiers without
     * their PMm, so only a fresh registration carries a changed PMm to the controller.
     */
    fun register(host: Activity, idm: String, systemCode: String): Registration = withRetry { emulation ->
        // Both calls on the activity throw IllegalArgumentException once it is no longer resumed.
        emulation.disableService(host)
        when {
            !emulation.setNfcid2ForService(component, idm) -> Registration.REFUSED
            !emulation.registerSystemCodeForService(component, systemCode) -> Registration.REFUSED
            released === host -> Registration.HOST_GONE
            !emulation.enableService(host, component) -> Registration.REFUSED
            // The page may have paused while the service was being enabled, too late for the check
            // above and still early enough for the enabling to succeed.
            released === host -> {
                emulation.disableService(host)
                Registration.HOST_GONE
            }
            else -> Registration.DONE
        }
    }

    /**
     * A page resumed. The one that paused before it is no longer resumed by now, so the NFC service
     * refuses to enable the emulator for it on its own, and it is not held on to.
     */
    fun resumed() {
        released = null
    }

    /**
     * Disables the emulator service for [host], which is pausing; called on the main thread. Only an
     * instance already looked up is used, as the lookup is a binder call and without one nothing was
     * ever enabled.
     */
    fun release(host: Activity) {
        released = host
        try {
            emulation?.disableService(host)
        } catch (e: RuntimeException) {
            Log.w(TAG, "emulation not disabled", e)
        }
    }

    /** Disables the emulator service for [host]; a host no longer resumed is left to the NFC service. */
    fun disable(host: Activity) {
        try {
            emulation()?.disableService(host)
        } catch (e: RuntimeException) {
            Log.w(TAG, "emulation not disabled", e)
        }
    }

    private fun emulation(fresh: Boolean = false): NfcFCardEmulation? {
        if (!fresh) emulation?.let { return it }
        val adapter = NfcAdapter.getDefaultAdapter(app) ?: return null
        return NfcFCardEmulation.getInstance(adapter).also { emulation = it }
    }

    private inline fun withRetry(call: (NfcFCardEmulation) -> Registration): Registration {
        for (attempt in 0..1) {
            try {
                val emulation = emulation(fresh = attempt > 0) ?: return Registration.FAILED
                return call(emulation)
            } catch (e: IllegalArgumentException) {
                // The framework's way of saying the activity is no longer resumed.
                return Registration.HOST_GONE
            } catch (e: RuntimeException) {
                Log.w(TAG, "NFC call failed", e)
            }
        }
        return Registration.FAILED
    }

    private companion object {
        const val TAG = "Arcardia"
    }
}
