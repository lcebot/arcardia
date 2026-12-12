package io.github.lcebot.arcardia.emulation

import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.module.ModulePhase
import io.github.lcebot.arcardia.module.ModuleReports
import io.github.lcebot.arcardia.module.ModuleState

/** How one check of the phone came out, from still being found out to standing in the way. */
enum class Verdict { CHECKING, GOOD, ATTENTION, PROBLEM }

/** The one finding the status chip names: the first check, in the order of the entries, that is not fine. */
enum class Headline(val verdict: Verdict) {
    NO_FELICA_EMULATION(Verdict.PROBLEM),
    NFC_OFF(Verdict.PROBLEM),
    CHECKING(Verdict.CHECKING),
    NO_MODULE(Verdict.ATTENTION),
    OUT_OF_SCOPE(Verdict.ATTENTION),
    RESTART(Verdict.ATTENTION),
    OLD_CONTROLLER(Verdict.ATTENTION),
    READY(Verdict.GOOD),
}

/**
 * Everything that decides whether the phone can emulate a card, judged in one place, so the status
 * chip, the status sheet and emulation itself always agree.
 */
data class Readiness(
    /** Whether NFC is on, or null until the NFC service has been asked. */
    val nfcOn: Boolean?,
    val felicaEmulation: Boolean,
    val module: ModuleState,
    val reports: ModuleReports,
) {
    /**
     * Whether the module's hooks run in the NFC service. A copy from before an update still runs
     * them, with the same protocol, until the phone restarts, so it serves emulation meanwhile.
     */
    val hooked: Boolean get() = module.phase == ModulePhase.Loaded || module.phase == ModulePhase.Outdated

    val nfc: Verdict
        get() = when (nfcOn) {
            null -> Verdict.CHECKING
            true -> Verdict.GOOD
            false -> Verdict.PROBLEM
        }

    val felicaEmulationVerdict: Verdict get() = if (felicaEmulation) Verdict.GOOD else Verdict.PROBLEM

    /** The module is fine only once loaded as it is now; any other known phase asks for a step. */
    val moduleVerdict: Verdict
        get() = when (module.phase) {
            ModulePhase.Unknown -> Verdict.CHECKING
            ModulePhase.Loaded -> Verdict.GOOD
            else -> Verdict.ATTENTION
        }

    /**
     * Each card's own PMm needs the hooks, and a controller older than NCI 2.0 sends its own whatever
     * is registered. Without the hooks the PMm is not wrong, only fixed, which is a note rather than
     * a step to take.
     */
    val pmmVerdict: Verdict
        get() = when {
            !hooked -> Verdict.CHECKING
            reports.oldController -> Verdict.ATTENTION
            else -> Verdict.GOOD
        }

    val headline: Headline
        get() = when {
            !felicaEmulation -> Headline.NO_FELICA_EMULATION
            nfcOn == false -> Headline.NFC_OFF
            nfcOn == null || module.phase == ModulePhase.Unknown -> Headline.CHECKING
            module.phase == ModulePhase.Inactive -> Headline.NO_MODULE
            module.phase == ModulePhase.OutOfScope -> Headline.OUT_OF_SCOPE
            module.phase != ModulePhase.Loaded -> Headline.RESTART
            reports.oldController -> Headline.OLD_CONTROLLER
            else -> Headline.READY
        }

    /**
     * Whether something emulation depends on is still being found out, so whether a card can be
     * emulated is not known yet.
     */
    val pending: Boolean get() = felicaEmulation && (nfcOn == null || module.phase == ModulePhase.Unknown)

    /** Why [card] cannot be emulated, or null when it can; decided once nothing is [pending]. */
    fun failure(card: Card): Failure? = when {
        !felicaEmulation -> Failure.NO_FELICA_EMULATION
        nfcOn == false -> Failure.NFC_OFF
        !card.isValid -> Failure.INVALID_CARD
        // Without the hooks the NFC service takes no IDm a reader knows, so every card needs them.
        !hooked -> Failure.NEEDS_MODULE
        else -> null
    }
}
