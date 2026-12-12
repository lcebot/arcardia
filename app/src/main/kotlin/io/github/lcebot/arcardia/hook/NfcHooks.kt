package io.github.lcebot.arcardia.hook

import android.content.ComponentName
import android.content.SharedPreferences
import android.os.Binder
import io.github.lcebot.arcardia.module.ModuleProtocol
import io.github.libxposed.api.XposedInterface

/**
 * The hooks in the NFC service. Android's own FeliCa emulation accepts only NFCID2 values starting
 * with 02FE and system codes 4000 to 4FFF, and takes a service's PMm from its manifest; Arcardia
 * needs any IDm, any system code and the card's own PMm.
 *
 * The NFC service checks a new NFCID2 or system code with two static methods of the framework, on
 * the binder thread of the app's call, so the caller is known there. The PMm travels from the
 * service's info object into the T3T identifier that the service registers with the controller; on
 * NCI 2.0 controllers that identifier is what the controller listens with, so replacing the PMm at
 * its source is enough, and keeps registering and deregistering the identifier consistent.
 */
internal object NfcHooks {
    private const val CARD_EMULATION = "android.nfc.cardemulation.NfcFCardEmulation"
    private const val SERVICE_INFO = "android.nfc.cardemulation.NfcFServiceInfo"
    private const val SERVICES_CACHE = "com.android.nfc.cardemulation.RegisteredNfcFServicesCache"
    private const val T3T_CACHE = "com.android.nfc.cardemulation.RegisteredT3tIdentifiersCache"
    private const val ENABLED_SERVICES = "com.android.nfc.cardemulation.EnabledNfcFServices"

    /** The uids each user is given, so a uid modulo this is its app id (UserHandle.PER_USER_RANGE). */
    private const val PER_USER_RANGE = 100_000

    private val HEX = Regex("[0-9A-Fa-f]+")

    @Volatile
    private var emulation: EmulationPrefs? = null

    fun install(xposed: XposedInterface, classLoader: ClassLoader) {
        val module = xposed.moduleApplicationInfo
        val unlocked = attempt("validation") { unlockValidation(xposed, classLoader, module.uid) }
        val pmm = attempt("PMm") {
            val service = ComponentName(module.packageName, ModuleProtocol.EMULATOR_SERVICE)
            substitutePmm(xposed, classLoader, service)
        }
        if (unlocked && pmm) HookLog.i("hooks in place")
    }

    /** Lets go of the preferences listener and the report thread before a hot reload replaces this code. */
    fun release() {
        emulation?.release()
        emulation = null
    }

    private inline fun attempt(part: String, block: () -> Unit): Boolean = try {
        block()
        true
    } catch (t: Throwable) {
        HookLog.e("$part hooks failed", t)
        false
    }

    /** Lets the app's own calls through the NFCID2 and system code checks, as long as they are well formed. */
    private fun unlockValidation(xposed: XposedInterface, classLoader: ClassLoader, appUid: Int) {
        val emulation = classLoader.loadClass(CARD_EMULATION)
        mapOf("isValidNfcid2" to 16, "isValidSystemCode" to 4).forEach { (name, length) ->
            xposed.around(emulation.getDeclaredMethod(name, String::class.java), name) { chain ->
                val value = chain.args[0] as String?
                // By app id, so the app installed for a work profile or another user passes too.
                // UserHandle.getAppId is a system API, so its arithmetic is written out.
                val fromApp = Binder.getCallingUid() % PER_USER_RANGE == appUid % PER_USER_RANGE
                if (fromApp && value != null && value.length == length && HEX.matches(value)) true else chain.proceed()
            }
        }
        // The checks are tiny statics, which the runtime may have inlined into the methods calling them.
        deoptimize(xposed, classLoader, SERVICES_CACHE, "setNfcid2ForService", "registerSystemCodeForService")
    }

    /** Gives the app's service the PMm of the card being emulated, as the app wrote it to the remote preferences. */
    private fun substitutePmm(xposed: XposedInterface, classLoader: ClassLoader, service: ComponentName) {
        val info = classLoader.loadClass(SERVICE_INFO)
        val component = info.getDeclaredMethod("getComponent")
        val prefs = xposed.getRemotePreferences(ModuleProtocol.PREFS_EMULATION)
        val current = EmulationPrefs(prefs, Reporter(classLoader))
        emulation?.release()
        emulation = current
        xposed.around(info.getDeclaredMethod("getT3tPmm"), "getT3tPmm") { chain ->
            val state = emulation
            val pmm = state?.pmm
            if (state != null && pmm != null && component.invoke(chain.thisObject) == service) {
                state.substituted(pmm)
                pmm
            } else {
                chain.proceed()
            }
        }
        // A getter this small is the first thing the runtime inlines into its callers.
        deoptimize(xposed, classLoader, T3T_CACHE, "updateRoutingLocked")
        deoptimize(xposed, classLoader, ENABLED_SERVICES, "registerEnabledForegroundService")
    }

    private fun deoptimize(xposed: XposedInterface, classLoader: ClassLoader, className: String, vararg methods: String) {
        val owner = try {
            classLoader.loadClass(className)
        } catch (t: Throwable) {
            HookLog.w("$className not found", t)
            return
        }
        val targets = owner.declaredMethods.filter { it.name in methods }
        if (targets.isEmpty()) HookLog.w("${methods.joinToString()} not found in $className")
        targets.forEach { if (!xposed.deoptimize(it)) HookLog.w("${it.name} could not be deoptimized") }
    }

    /**
     * The app's emulation preferences, followed as they change. Each change the app makes raises
     * the sequence number, which is confirmed back to the app so it knows the new PMm is in place
     * before it registers the card.
     */
    private class EmulationPrefs(private val prefs: SharedPreferences, private val reporter: Reporter) {
        @Volatile
        var pmm: String? = null
            private set

        @Volatile
        private var seq = 0L

        @Volatile
        private var reportedSeq = -1L

        // Held here, since preferences hold their listeners only weakly.
        private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            reload()
            if (key == ModuleProtocol.KEY_SEQ || key == null) reporter.armed(seq)
        }

        init {
            reload()
            prefs.registerOnSharedPreferenceChangeListener(listener)
        }

        private fun reload() {
            val value = prefs.getString(ModuleProtocol.KEY_PMM, null)
            pmm = value?.takeIf { it.length == 16 && HEX.matches(it) }?.uppercase()
            seq = prefs.getLong(ModuleProtocol.KEY_SEQ, 0L)
        }

        /** Reports [value] once for each change of the preferences, though the getter runs far more often. */
        fun substituted(value: String) {
            val now = seq
            if (reportedSeq == now) return
            reportedSeq = now
            reporter.substituted(now, value)
        }

        fun release() {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
            reporter.shutdown()
        }
    }
}
