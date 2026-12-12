package io.github.lcebot.arcardia.hook

import io.github.lcebot.arcardia.module.ModuleProtocol
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * Listed in META-INF/xposed/java_init.list; created by the framework in the NFC service, the only
 * process in scope.list.
 */
class HookEntry : XposedModule() {
    @Volatile
    private var classLoader: ClassLoader? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        HookLog.attach(this)
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName !in ModuleProtocol.NFC_PACKAGES || !param.isFirstPackage) return
        classLoader = param.classLoader
        NfcHooks.install(this, param.classLoader)
    }

    /**
     * Runs in the old code when Arcardia is updated while the NFC service runs. The old code lets go
     * of its preferences listener and report thread, and hands over only the NFC classloader, so the
     * update takes effect without restarting NFC.
     */
    override fun onHotReloading(param: HotReloadingParam): Boolean {
        NfcHooks.release()
        param.setSavedInstanceState(classLoader)
        return true
    }

    /** Runs in the new code; package callbacks are not replayed, so the hooks go in again from the saved classloader. */
    override fun onHotReloaded(param: HotReloadedParam) {
        HookLog.attach(this)
        super.onHotReloaded(param)
        val saved = param.savedInstanceState as? ClassLoader ?: return
        classLoader = saved
        NfcHooks.install(this, saved)
    }
}
