package io.github.lcebot.arcardia

import android.app.Application
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.module.Module

/**
 * Starts the process-wide parts, so the wallet, the module's status and the emulation loop are ready
 * before any page asks for them.
 */
class ArcardiaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CardStore.of(this)
        Module.init(this)
        Emulation.init(this)
    }
}
