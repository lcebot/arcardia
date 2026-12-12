@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardKind
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.felica.CardReader
import io.github.lcebot.arcardia.felica.ScanResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Adds a card by reading it. The phone reads cards only while the sheet is open, with
 * emulation paused, since a phone cannot read and be read at once. A card read shows as the card it
 * becomes, with its name to change before adding; holding another card replaces it. Each read is
 * felt, even one that reads the same as the last. With NFC off, the sheet says so and offers its
 * settings in place of waiting. Each change crossfades as the sheet resizes to it.
 */
@Composable
internal fun ScanSheet(onDismiss: () -> Unit, onAdded: (Card) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val store = remember { CardStore.of(context) }
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val closer = rememberSheetCloser(onDismiss)
    var result by remember { mutableStateOf<ScanResult?>(null) }
    val nfcOn by Emulation.nfcOn.collectAsStateWithLifecycle()
    // Only read in the button's callback, so a second tap while the sheet closes adds nothing.
    var adding by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        Emulation.pause(true)
        onDispose { Emulation.pause(false) }
    }
    // Reader mode belongs to the resumed activity, so it goes with every pause and comes back after.
    LifecycleResumeEffect(activity) {
        val host = activity
        val adapter = host?.let { NfcAdapter.getDefaultAdapter(it) }
        if (host == null || adapter == null) return@LifecycleResumeEffect onPauseOrDispose { }
        // Every technology is polled, so a card that is no FeliCa, as an early Aime or Banapassport
        // on MIFARE, is told it is not one rather than met with silence.
        val flags = NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        adapter.enableReaderMode(host, { tag ->
            val read = CardReader.read(tag)
            scope.launch(Dispatchers.Main) {
                result = read
                // Felt here rather than on a change of the result, which a second read of the same
                // card, or of another card that is no FeliCa either, would not make.
                if (read is ScanResult.Found) haptics.confirm() else haptics.reject()
            }
        }, flags, null)
        onPauseOrDispose { adapter.disableReaderMode(host) }
    }
    // A card read stays in view; otherwise NFC being off is what stands in the way.
    val stage: Any? = when {
        result is ScanResult.Found -> result
        !nfcOn -> NfcOff
        else -> result
    }

    ModalSheet(closer) {
        val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
        AnimatedContent(
            targetState = stage,
            transitionSpec = { (fadeIn(effects) togetherWith fadeOut(effects)).using(SizeTransform(clip = false) { _, _ -> spatial }) },
            contentKey = { (it as? ScanResult.Found)?.card ?: it?.javaClass },
            label = "scan",
            modifier = Modifier.padding(start = PAGE_SIDE, end = PAGE_SIDE, bottom = PAGE_BOTTOM).imePadding(),
        ) { shown ->
            when (shown) {
                is ScanResult.Found -> {
                    val scanned = shown.card
                    val card = remember(scanned) { scanned.toCard(store.newLook()) }
                    FoundCard(card, duplicate = store.withIdm(card.idm)) { named ->
                        if (adding) return@FoundCard
                        adding = true
                        val added = store.add(named, makeActive = true)
                        haptics.confirm()
                        onAdded(added)
                        closer.close()
                    }
                }
                NfcOff -> Waiting(problem = null, nfcOff = true)
                else -> Waiting(shown as ScanResult?, nfcOff = false)
            }
        }
    }
}

/** The sheet's stage while NFC is off and no card has been read. */
private object NfcOff

@Composable
private fun Waiting(problem: ScanResult?, nfcOff: Boolean) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
    ) {
        if (problem == null && !nfcOff) {
            LoadingIndicator(Modifier.size(56.dp))
        } else {
            Icon(painterResource(R.drawable.ic_error), null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(40.dp))
        }
        Text(stringResource(R.string.scan_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        val body = when {
            nfcOff -> R.string.scan_nfc_off
            problem == ScanResult.NotFelica -> R.string.scan_not_felica
            problem == ScanResult.Unsupported -> R.string.scan_unsupported
            else -> R.string.scan_body
        }
        Text(
            stringResource(body),
            style = MaterialTheme.typography.bodyMedium,
            color = if (problem == null && !nfcOff) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        if (nfcOff) {
            FilledTonalButton(
                onClick = {
                    haptics.tap()
                    context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                },
                shapes = ButtonDefaults.shapes(),
                colors = fixButtonColors(),
            ) {
                Text(stringResource(R.string.action_nfc_settings))
            }
        }
    }
}

@Composable
private fun FoundCard(card: Card, duplicate: Card?, onAdd: (Card) -> Unit) {
    val context = LocalContext.current
    // Left empty, the card is named by the rule every unnamed card follows, so its name follows its
    // numbers as they are filled in later; the placeholder shows that name meanwhile.
    val name = rememberTextFieldState()
    val named = card.copy(name = name.text.toString())
    Column(verticalArrangement = Arrangement.spacedBy(SECTION_GAP), modifier = Modifier.fillMaxWidth()) {
        CardFace(named, Modifier.fillMaxWidth())
        if (card.accessCode.isEmpty() && card.kind == CardKind.AIC) {
            SectionNote(stringResource(R.string.scan_no_access_code), Modifier.padding(horizontal = LIST_TEXT_INSET))
        }
        if (duplicate != null) {
            SectionNote(stringResource(R.string.scan_duplicate, displayName(context.resources, duplicate)), Modifier.padding(horizontal = LIST_TEXT_INSET))
        }
        OutlinedTextField(
            state = name,
            label = { Text(stringResource(R.string.field_name)) },
            placeholder = { Text(displayName(context.resources, card)) },
            lineLimits = TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { onAdd(named) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.align(Alignment.End)) {
            Text(stringResource(R.string.scan_add))
        }
    }
}
