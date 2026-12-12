package io.github.lcebot.arcardia.hook

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Executable
import java.util.concurrent.ConcurrentHashMap

/*
 * Thin wrappers over the libxposed hook builder. module.prop sets exceptionMode=protective, so an
 * exception thrown by a hooker is handled by the framework and the original call still runs, which
 * keeps a mistake here from taking NFC down. Every hook gets an id, so installing the same one
 * again replaces it instead of stacking.
 */

private const val ID_PREFIX = "arcardia:"

internal fun XposedInterface.around(target: Executable, id: String, hooker: (Chain) -> Any?): HookHandle =
    hook(target).setId(ID_PREFIX + id).intercept { chain -> hooker(chain) }

/**
 * Problems and the one line that says the hooks are in place, each message once per process, so the
 * LSPosed log shows what happened in the NFC service without being flooded by repeated calls.
 */
internal object HookLog {
    private const val TAG = "Arcardia"

    @Volatile
    private var framework: XposedInterface? = null
    private val reported = ConcurrentHashMap.newKeySet<String>()

    fun attach(xposed: XposedInterface) {
        framework = xposed
    }

    fun i(message: String) = report(Log.INFO, message, null)

    fun w(message: String, error: Throwable? = null) = report(Log.WARN, message, error)

    fun e(message: String, error: Throwable? = null) = report(Log.ERROR, message, error)

    private fun report(priority: Int, message: String, error: Throwable?) {
        if (!reported.add(message)) return
        // Logging runs inside the NFC service and must never be what breaks it.
        try {
            framework?.log(priority, TAG, message, error)
        } catch (_: Throwable) {
        }
    }
}
