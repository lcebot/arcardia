package io.github.lcebot.arcardia.hook

import android.content.Context
import android.net.Uri
import android.os.Bundle
import io.github.lcebot.arcardia.module.ModuleProtocol
import java.util.concurrent.Executors

/**
 * Tells the app what the hooks did, through its report provider. A provider call is a binder call
 * that may have to start the app's process, so it runs on a thread of its own rather than on the
 * NFC service's handler thread, which the hooked methods run on. Reports are sent only in answer to
 * something the app just did, so they never start the app by themselves.
 */
internal class Reporter(private val classLoader: ClassLoader) {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "arcardia-report").apply { isDaemon = true } }
    private val uri = Uri.parse("content://" + ModuleProtocol.REPORT_AUTHORITY)

    fun armed(seq: Long) = send(ModuleProtocol.METHOD_ARMED) {
        putLong(ModuleProtocol.EXTRA_SEQ, seq)
        putInt(ModuleProtocol.EXTRA_NCI, nciVersion())
    }

    fun substituted(seq: Long, pmm: String) = send(ModuleProtocol.METHOD_SUBSTITUTED) {
        putLong(ModuleProtocol.EXTRA_SEQ, seq)
        putString(ModuleProtocol.EXTRA_PMM, pmm)
    }

    fun shutdown() = thread.shutdown()

    private fun send(method: String, fill: Bundle.() -> Unit) {
        try {
            thread.execute {
                try {
                    val context = application() ?: return@execute
                    context.contentResolver.call(uri, method, null, Bundle().apply(fill))
                } catch (t: Throwable) {
                    HookLog.w("report not delivered", t)
                }
            }
        } catch (_: RuntimeException) {
            // Shut down by a hot reload; the new code reports from now on.
        }
    }

    private fun application(): Context? =
        Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as Context?

    /** The controller's NCI version, as NfcService has it (0x20 for NCI 2.0), or -1 if unknown. */
    private fun nciVersion(): Int = try {
        val service = classLoader.loadClass("com.android.nfc.NfcService")
        val instance = service.getMethod("getInstance").invoke(null)
        if (instance == null) -1 else service.getMethod("getNciVersion").invoke(instance) as Int
    } catch (t: Throwable) {
        HookLog.w("NCI version unavailable", t)
        -1
    }
}
