package io.github.lcebot.arcardia.module

/**
 * What the app and the hooks in the NFC service agree on. The app tells the hooks the PMm to use
 * through the remote preferences group [PREFS_EMULATION]; the hooks answer through the app's
 * [REPORT_AUTHORITY] provider.
 */
object ModuleProtocol {
    const val AOSP_NFC = "com.android.nfc"

    /** Pixel phones run the NFC service under this package, with the AOSP one left as a stub. */
    const val PIXEL_NFC = "com.google.android.nfc"

    /** The NFC service's packages, which are also the names of its processes. */
    val NFC_PACKAGES = setOf(AOSP_NFC, PIXEL_NFC)

    const val PREFS_EMULATION = "emulation"

    /** The PMm to give the emulator service, 16 hex digits, or empty for the manifest's own. */
    const val KEY_PMM = "pmm"

    /** Raised with every change, so the hooks can confirm which change they have seen. */
    const val KEY_SEQ = "seq"

    const val EMULATOR_SERVICE = "io.github.lcebot.arcardia.felica.EmuCardService"

    const val REPORT_AUTHORITY = "io.github.lcebot.arcardia.report"

    /** The hooks have seen the preferences of [EXTRA_SEQ]; [EXTRA_NCI] carries the controller's NCI version. */
    const val METHOD_ARMED = "armed"

    /** The hooks gave the emulator service [EXTRA_PMM] while the preferences of [EXTRA_SEQ] applied. */
    const val METHOD_SUBSTITUTED = "substituted"

    const val EXTRA_SEQ = "seq"
    const val EXTRA_PMM = "pmm"
    const val EXTRA_NCI = "nci"
}
