@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.card.CardLink
import kotlin.random.Random

/** The light margin a scanner needs around a QR code, in modules. */
private const val QUIET_ZONE = 4

/**
 * The card as a QR code for another phone to scan with any scanner, which opens it in Arcardia
 * there. The page runs at full brightness, which its activity sets, so the code reads at a glance.
 */
@Composable
internal fun CardQrScreen(cardId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CardStore.of(context) }
    val card = remember { store.card(cardId) }
    if (card == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val link = remember(card) { CardLink.encode(card) }
    PlainPage(title = R.string.qr_title, onBack = onBack) {
        Text(displayName(card), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        QrCode(link, stringResource(R.string.qr_code_description, displayName(card)), Modifier.widthIn(max = 360.dp).fillMaxWidth())
        Text(
            stringResource(R.string.qr_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A card arriving from another phone's QR code: shown for a look before it is added, with a word if
 * the wallet already has its IDm. A code that cannot be read says so.
 */
@Composable
internal fun ImportScreen(link: String?, onBack: () -> Unit, onAdded: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CardStore.of(context) }
    val wallet by store.wallet.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    // A look the link does not carry is picked by a random seeded with the link, so the page shows the
    // same one however often it is made again, as on a rotation.
    val card = remember(link) { link?.let { CardLink.decode(it, store.looksBesideNew(), Random(it.hashCode())) } }
    PlainPage(title = R.string.import_title, onBack = onBack) {
        if (card == null) {
            Icon(painterResource(R.drawable.ic_error), null, tint = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.import_unreadable), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.import_unreadable_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            return@PlainPage
        }
        CardFace(card, Modifier.widthIn(max = 420.dp).fillMaxWidth())
        val duplicate = wallet.withIdm(card.idm)
        Text(
            if (duplicate == null) stringResource(R.string.import_body) else stringResource(R.string.import_duplicate, displayName(duplicate)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        // A second tap before the page goes would add nothing but leave twice.
        var adding by remember { mutableStateOf(false) }
        Button(
            onClick = {
                if (adding) return@Button
                adding = true
                haptics.confirm()
                AddedElsewhere.post(store.add(card).id)
                onAdded()
            },
            shapes = ButtonDefaults.shapes(),
        ) {
            Text(stringResource(R.string.import_add))
        }
    }
}

/** A page of centred content under a small top bar with a back arrow, for pages that show one thing. */
@Composable
private fun PlainPage(@StringRes title: Int, onBack: () -> Unit, content: @Composable () -> Unit) {
    val haptics = rememberHaptics()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = { haptics.tap(); onBack() }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        // At least as tall as the page, so content shorter than it is centred in it; a scrolling
        // column alone measures to its content and would keep it at the top.
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .fillMaxWidth()
                    .heightIn(min = maxHeight)
                    .padding(horizontal = PAGE_SIDE + LIST_TEXT_INSET, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            ) {
                content()
            }
        }
    }
}

/**
 * [text] as a QR code, dark on white whatever the theme, since scanners need that contrast, on a
 * white square that includes the quiet zone. The code is one path, built once for the text and
 * scaled to the square when drawn.
 */
@Composable
private fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val code = remember(text) { QrPath(encode(text)) }
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.aspectRatio(1f).semantics { contentDescription = description },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cell = size.minDimension / code.modules
            scale(cell, cell, pivot = Offset.Zero) { drawPath(code.path, Color.Black) }
        }
    }
}

/**
 * The dark modules of [matrix] as one path in module units, quiet zone included, each run of dark
 * modules along a row one rectangle. Filled as one path, neighbouring modules meet without a seam.
 */
private class QrPath(matrix: BitMatrix) {
    val modules = matrix.width + QUIET_ZONE * 2
    val path = Path().apply {
        for (y in 0 until matrix.height) {
            var x = 0
            while (x < matrix.width) {
                if (!matrix[x, y]) {
                    x++
                    continue
                }
                val start = x
                while (x < matrix.width && matrix[x, y]) x++
                val top = (y + QUIET_ZONE).toFloat()
                addRect(Rect((start + QUIET_ZONE).toFloat(), top, (x + QUIET_ZONE).toFloat(), top + 1f))
            }
        }
    }
}

private fun encode(text: String): BitMatrix = QRCodeWriter().encode(
    text,
    BarcodeFormat.QR_CODE,
    0,
    0,
    mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0),
)
