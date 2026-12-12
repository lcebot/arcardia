package io.github.lcebot.arcardia

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.core.view.WindowCompat
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.ui.ArcardiaTheme
import io.github.lcebot.arcardia.ui.CardScreen
import io.github.lcebot.arcardia.ui.EditCardScreen
import io.github.lcebot.arcardia.ui.ImportScreen
import io.github.lcebot.arcardia.ui.CardQrScreen

private const val EXTRA_CARD = "card"

/**
 * A page above the wallet. Each is an activity of its own, so going back from it plays the system's
 * own predictive back animation, and its back arrow simply finishes it.
 */
abstract class PageActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        setContent {
            ArcardiaTheme { Page() }
        }
    }

    @Composable
    protected abstract fun Page()

    protected val cardId: String? get() = intent.getStringExtra(EXTRA_CARD)
}

/** One card. It keeps the active card emulated while in front, as the wallet does. */
class CardActivity : PageActivity() {
    @Composable
    override fun Page() = CardScreen(
        cardId = cardId.orEmpty(),
        onBack = ::finish,
        onEdit = { startActivity(EditCardActivity.intent(this, cardId)) },
        onShowQr = { startActivity(CardQrActivity.intent(this, cardId.orEmpty())) },
    )

    override fun onResume() {
        super.onResume()
        Emulation.attach(this)
    }

    override fun onPause() {
        Emulation.detach(this)
        super.onPause()
    }

    companion object {
        fun intent(context: Context, cardId: String): Intent =
            Intent(context, CardActivity::class.java).putExtra(EXTRA_CARD, cardId)
    }
}

/** Editing a card, or entering a new one when started without a card. */
class EditCardActivity : PageActivity() {
    @Composable
    override fun Page() = EditCardScreen(cardId = cardId, onDone = ::finish)

    companion object {
        fun intent(context: Context, cardId: String?): Intent =
            Intent(context, EditCardActivity::class.java).apply { if (cardId != null) putExtra(EXTRA_CARD, cardId) }
    }
}

/** A card's QR code, at full brightness so another phone reads it at once. */
class CardQrActivity : PageActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.attributes = window.attributes.apply { screenBrightness = 1f }
    }

    @Composable
    override fun Page() = CardQrScreen(cardId = cardId.orEmpty(), onBack = ::finish)

    companion object {
        fun intent(context: Context, cardId: String): Intent =
            Intent(context, CardQrActivity::class.java).putExtra(EXTRA_CARD, cardId)
    }
}

/**
 * Opens an `arcardia://card/` link, as a QR scanner on this phone does with a card's QR code. Once
 * the card is added, the wallet comes to the front with it.
 */
class ImportActivity : PageActivity() {
    @Composable
    override fun Page() = ImportScreen(
        link = intent.dataString,
        onBack = ::finish,
        onAdded = {
            // The wallet is the task's root, so clearing above it shows the wallet whatever page was on
            // top, and single top keeps the wallet that is there rather than starting it again.
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        },
    )
}
