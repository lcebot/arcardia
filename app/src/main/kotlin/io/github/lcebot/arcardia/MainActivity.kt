package io.github.lcebot.arcardia

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.ui.ArcardiaTheme
import io.github.lcebot.arcardia.ui.WalletScreen

/** The wallet, which emulates the active card while it is in front. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        setContent {
            ArcardiaTheme {
                WalletScreen(
                    onOpenCard = { startActivity(CardActivity.intent(this, it)) },
                    onEnterCard = { startActivity(EditCardActivity.intent(this, null)) },
                    onEditCard = { startActivity(EditCardActivity.intent(this, it)) },
                    onShowQrCard = { startActivity(CardQrActivity.intent(this, it)) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Emulation.attach(this)
    }

    override fun onPause() {
        Emulation.detach(this)
        super.onPause()
    }
}
