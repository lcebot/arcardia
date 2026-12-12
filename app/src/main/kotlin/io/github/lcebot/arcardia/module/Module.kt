package io.github.lcebot.arcardia.module

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.libxposed.service.HookedTarget
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Where the module stands in the NFC service, as the LSPosed framework reports it. */
enum class ModulePhase {
    /** Not known yet: the framework may still be handing its service over as the app starts. */
    Unknown,

    /** No framework service reached the app: LSPosed is not running, or the module is not enabled. */
    Inactive,

    /** The module is enabled, but the NFC service is not in its scope. */
    OutOfScope,

    /** In scope, but not loaded in the running NFC service, which happens only after a restart. */
    Enabled,

    /** Loaded in the running NFC service. */
    Loaded,

    /** The running NFC service still holds the module from before an update, until a restart. */
    Outdated,
}

data class ModuleState(
    val phase: ModulePhase = ModulePhase.Unknown,
    /** The framework's name and version, once its service has reached the app. */
    val framework: String? = null,
    /** The package the NFC service runs under on this phone. */
    val nfcPackage: String = ModuleProtocol.AOSP_NFC,
) {
    val loaded: Boolean get() = phase == ModulePhase.Loaded

    /** On Pixel phones the controller answers with its own IDm whatever is registered. */
    val pixel: Boolean get() = nfcPackage == ModuleProtocol.PIXEL_NFC
}

/** What the hooks last reported, through [ReportProvider]. */
data class ModuleReports(
    val armedSeq: Long = -1,
    /** The controller's NCI version as the NFC service reads it, e.g. 0x20 for NCI 2.0. */
    val nciVersion: Int? = null,
    val substitutedPmm: String? = null,
) {
    /** Whether the controller is older than NCI 2.0, which keeps its own PMm whatever is registered. */
    val oldController: Boolean get() = nciVersion != null && nciVersion in 0 until 0x20
}

/**
 * The app's end of the module. Whether the module is in scope and loaded comes from the framework
 * itself, through the libxposed service it hands the app as the app starts; the PMm to use goes to
 * the hooks through remote preferences, and the hooks confirm through [ReportProvider].
 */
object Module {
    /** How long after the app starts the framework may still be handing its service over. */
    private const val BIND_GRACE_MS = 2000L

    private val main = Handler(Looper.getMainLooper())
    private val listeningSince = SystemClock.elapsedRealtime()
    private val service = MutableStateFlow<XposedService?>(null)
    private val _state = MutableStateFlow(ModuleState())
    private val _reports = MutableStateFlow(ModuleReports())
    private val seq = AtomicLong(System.currentTimeMillis())

    /** Every call to the framework is a binder call; they run here, in order, off the main thread. */
    private val frameworkThread = Executors.newSingleThreadExecutor { Thread(it, "arcardia-framework") }
    private val framework = frameworkThread.asCoroutineDispatcher()

    private lateinit var app: Context

    val state: StateFlow<ModuleState> = _state.asStateFlow()
    val reports: StateFlow<ModuleReports> = _reports.asStateFlow()

    fun init(context: Context) {
        app = context.applicationContext
        // The framework may hand the service over before this runs; XposedServiceHelper keeps it until then.
        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(bound: XposedService) {
                service.value = bound
                frameworkThread.execute { update() }
            }

            override fun onServiceDied(dead: XposedService) {
                if (service.compareAndSet(dead, null)) frameworkThread.execute { update() }
            }
        })
        frameworkThread.execute { update() }
    }

    /** Asks the framework again, as after returning from LSPosed or a restart of the NFC service. */
    suspend fun refresh() = withContext(framework) { update() }

    /**
     * Asks the framework to add the NFC service to the module's scope, which it confirms with the
     * user. [onResult] runs on the main thread with whether it was added.
     */
    fun requestScope(onResult: (Boolean) -> Unit) {
        frameworkThread.execute {
            val bound = service.value
            if (bound == null) {
                main.post { onResult(false) }
                return@execute
            }
            try {
                bound.requestScope(listOf(_state.value.nfcPackage), object : XposedService.OnScopeEventListener {
                    override fun onScopeRequestApproved(approved: List<String>) {
                        frameworkThread.execute { update() }
                        main.post { onResult(true) }
                    }

                    override fun onScopeRequestFailed(message: String) {
                        main.post { onResult(false) }
                    }
                })
            } catch (e: RuntimeException) {
                main.post { onResult(false) }
            }
        }
    }

    /**
     * Tells the hooks to give the emulator [pmm], or the manifest's own PMm for null. Returns the
     * sequence number the hooks will confirm, or null if there is no framework to tell.
     */
    suspend fun arm(pmm: String?): Long? = withContext(framework) {
        val bound = service.value ?: return@withContext null
        val next = seq.incrementAndGet()
        try {
            val committed = bound.getRemotePreferences(ModuleProtocol.PREFS_EMULATION).edit()
                .putString(ModuleProtocol.KEY_PMM, pmm.orEmpty())
                .putLong(ModuleProtocol.KEY_SEQ, next)
                .commit()
            if (committed) next else null
        } catch (e: RuntimeException) {
            null
        }
    }

    internal fun onArmed(seq: Long, nci: Int) {
        _reports.update { it.copy(armedSeq = maxOf(it.armedSeq, seq), nciVersion = nci.takeIf { v -> v >= 0 } ?: it.nciVersion) }
    }

    internal fun onSubstituted(pmm: String) {
        _reports.update { it.copy(substitutedPmm = pmm) }
    }

    private fun update() {
        val nfcPackage = if (installed(ModuleProtocol.PIXEL_NFC)) ModuleProtocol.PIXEL_NFC else ModuleProtocol.AOSP_NFC
        val bound = service.value
        val waiting = BIND_GRACE_MS - (SystemClock.elapsedRealtime() - listeningSince)
        if (bound == null) {
            // Still within the time the framework takes to hand its service over, so ask again after it.
            if (waiting > 0) main.postDelayed({ frameworkThread.execute { update() } }, waiting)
            val phase = if (waiting > 0) ModulePhase.Unknown else ModulePhase.Inactive
            _state.value = ModuleState(phase, null, nfcPackage)
            return
        }
        val state = try {
            val name = "${bound.frameworkName} ${bound.frameworkVersion}"
            val phase = when {
                nfcPackage !in bound.scope -> ModulePhase.OutOfScope
                else -> {
                    val targets = bound.runningTargets.filter { it.processName in ModuleProtocol.NFC_PACKAGES }
                    when {
                        targets.isEmpty() -> ModulePhase.Enabled
                        targets.any { it.state == HookedTarget.State.UP_TO_DATE } -> ModulePhase.Loaded
                        else -> ModulePhase.Outdated
                    }
                }
            }
            ModuleState(phase, name, nfcPackage)
        } catch (e: RuntimeException) {
            // A dying service leaves what is known as it is; its death notice brings an update.
            return
        }
        // The service went away or was replaced while it was asked; the newer update decides.
        if (service.value === bound) _state.value = state
    }

    private fun installed(pkg: String): Boolean = try {
        app.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
