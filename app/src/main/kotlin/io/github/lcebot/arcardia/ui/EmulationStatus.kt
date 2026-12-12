@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.emulation.EmulationState
import io.github.lcebot.arcardia.emulation.Failure
import io.github.lcebot.arcardia.emulation.ReaderResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** How long a reader's result shows before the status returns to waiting for the next reader. */
private const val RESULT_SHOWN_MS = 2500L

/** A reader's result, for the card that was emulated as the reader met it. */
private class ShownResult(val result: ReaderResult, val cardId: String?)

/** What emulation is doing with a card, one of a few steady states. */
internal sealed interface EmulationLine {
    /** The card is not the one emulated. */
    data object Unused : EmulationLine

    /** The card is the active one, but no page that emulates it is in front. */
    data object Idle : EmulationLine
    data object Starting : EmulationLine
    data object Ready : EmulationLine

    /** A reader's field reaches the phone. */
    data object Near : EmulationLine
    data object Read : EmulationLine
    data object Refused : EmulationLine
    data class Failed(val failure: Failure) : EmulationLine
}

/**
 * What emulation is doing with [card]. A reader's result shows for a while with its haptic, which
 * plays only on the page in front, so a page left behind another does not buzz as well; a reader's
 * field coming near plays the light tap of a touch.
 */
@Composable
internal fun rememberEmulationLine(card: Card, active: Boolean): EmulationLine {
    val haptics = rememberHaptics()
    val state by Emulation.state.collectAsStateWithLifecycle()
    val near by Emulation.readerNear.collectAsStateWithLifecycle()
    var shown by remember { mutableStateOf<ShownResult?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            Emulation.results.collectLatest {
                if (it == ReaderResult.READ) haptics.confirm() else haptics.reject()
                // Cleared however the wait ends, so a page that pauses meanwhile comes back waiting
                // for the next reader rather than still showing this one's result.
                try {
                    shown = ShownResult(it, Emulation.emulated.value?.id)
                    delay(RESULT_SHOWN_MS)
                } finally {
                    shown = null
                }
            }
        }
    }
    val result = shown?.takeIf { it.cardId == card.id }?.result
    val ready = state.let { it is EmulationState.Ready && it.cardId == card.id }
    LaunchedEffect(near, ready) { if (near && ready) haptics.tap() }
    if (!active) return EmulationLine.Unused
    return when (val s = state) {
        is EmulationState.Ready -> when {
            s.cardId != card.id -> EmulationLine.Idle
            result == ReaderResult.READ -> EmulationLine.Read
            result == ReaderResult.REFUSED -> EmulationLine.Refused
            near -> EmulationLine.Near
            else -> EmulationLine.Ready
        }
        is EmulationState.Starting -> if (s.cardId == card.id) EmulationLine.Starting else EmulationLine.Idle
        is EmulationState.Failed -> if (s.cardId == card.id) EmulationLine.Failed(s.failure) else EmulationLine.Idle
        EmulationState.Idle -> EmulationLine.Idle
    }
}

/** How a line looks: its icon, words and, for a failure, the way to fix it. */
private class LineLook(
    val icon: Int?,
    val tone: Tone,
    @StringRes val title: Int?,
    @StringRes val body: Int? = null,
    @StringRes val action: Int? = null,
)

private enum class Tone { NEUTRAL, ACTIVE, GOOD, BAD }

private fun EmulationLine.look(): LineLook = when (this) {
    EmulationLine.Unused, EmulationLine.Idle -> LineLook(null, Tone.NEUTRAL, null)
    EmulationLine.Starting -> LineLook(null, Tone.NEUTRAL, R.string.emulation_starting)
    // Drawn as the waves of a contactless mark, lit in turn, by LineIcon.
    EmulationLine.Ready -> LineLook(null, Tone.ACTIVE, R.string.emulation_ready)
    EmulationLine.Near -> LineLook(null, Tone.ACTIVE, R.string.emulation_near)
    EmulationLine.Read -> LineLook(R.drawable.ic_check_circle, Tone.GOOD, R.string.emulation_read)
    EmulationLine.Refused -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.emulation_refused, R.string.emulation_refused_body)
    is EmulationLine.Failed -> when (failure) {
        Failure.NFC_OFF -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.failure_nfc_off, action = R.string.action_nfc_settings)
        Failure.NO_FELICA_EMULATION -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.failure_no_felica_emulation)
        Failure.INVALID_CARD -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.failure_invalid_card, R.string.failure_invalid_card_body)
        Failure.NEEDS_MODULE -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.failure_needs_module, action = R.string.action_show_status)
        Failure.REFUSED -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.failure_refused, action = R.string.action_retry)
        Failure.UNAVAILABLE -> LineLook(R.drawable.ic_error, Tone.BAD, R.string.failure_unavailable, action = R.string.action_retry)
    }
}

/** What a failure's action does. */
private fun EmulationLine.act(context: Context, onShowStatus: () -> Unit) {
    val failure = (this as? EmulationLine.Failed)?.failure ?: return
    when (failure) {
        Failure.NFC_OFF -> context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
        Failure.NEEDS_MODULE -> onShowStatus()
        else -> Emulation.retry()
    }
}

@Composable
private fun Tone.color(): Color = when (this) {
    Tone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.ACTIVE, Tone.GOOD -> MaterialTheme.colorScheme.primary
    Tone.BAD -> MaterialTheme.colorScheme.error
}

/**
 * The line's icon, in [tint]: the loading indicator while it waits for something, the contactless
 * mark's waves lighting while it waits for a reader.
 */
@Composable
private fun LineIcon(line: EmulationLine, look: LineLook, size: Dp, tint: Color = look.tone.color()) {
    when {
        line == EmulationLine.Starting || line == EmulationLine.Near -> LoadingIndicator(Modifier.size(size))
        // At a panel's size the waves sit on their disc, as a tap to pay screen shows them.
        line == EmulationLine.Ready -> ContactlessMark(Modifier.size(size), tint = tint, disc = size > 24.dp)
        look.icon != null -> Icon(painterResource(look.icon), null, tint = tint, modifier = Modifier.size(size))
    }
}

/**
 * The colours of a failure's fix on the page's surface: the error family's container, so the button
 * belongs with the error text above it rather than standing apart in the secondary colours.
 */
@Composable
internal fun fixButtonColors(): ButtonColors = ButtonDefaults.filledTonalButtonColors(
    containerColor = MaterialTheme.colorScheme.errorContainer,
    contentColor = MaterialTheme.colorScheme.onErrorContainer,
)

/**
 * The emulation of the active card in one line under it in the wallet: getting ready, waiting for
 * a reader, a reader near, its result, or why the card is not emulated with the way to fix it.
 * Each change crossfades, and the line resizes with it.
 */
@Composable
internal fun EmulationStatus(line: EmulationLine, onShowStatus: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<IntSize>()
    AnimatedContent(
        targetState = line,
        transitionSpec = { crossfadeResizing(effects, spatial) },
        contentAlignment = Alignment.Center,
        // Read out as it changes, since a reader's result is otherwise only felt as a haptic.
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        label = "emulation-line",
    ) { shown ->
        val look = shown.look()
        val title = look.title ?: return@AnimatedContent
        if (shown is EmulationLine.Failed) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SECTION_GAP),
                modifier = Modifier.fillMaxWidth().padding(horizontal = LIST_TEXT_INSET),
            ) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                if (look.action != null) {
                    FilledTonalButton(
                        onClick = { haptics.tap(); shown.act(context, onShowStatus) },
                        shapes = ButtonDefaults.shapes(),
                        colors = fixButtonColors(),
                    ) {
                        Text(stringResource(look.action))
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                LineIcon(shown, look, 24.dp)
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/**
 * The emulation of [card] at the top of its page, standing in for the card itself, which the
 * wallet shows: what emulation is doing with it, or, while another card is in use, the button that
 * puts this one in use. Its container turns to the colours of a reader's result, and its contents
 * crossfade and resize on each change.
 */
@Composable
internal fun EmulationPanel(card: Card, line: EmulationLine, onUse: () -> Unit, onShowStatus: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scheme = MaterialTheme.colorScheme
    val colorSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val tone = line.look().tone
    val container by animateColorAsState(
        when {
            line == EmulationLine.Read -> scheme.primaryContainer
            tone == Tone.BAD -> scheme.errorContainer
            else -> scheme.surfaceContainer
        },
        colorSpec,
        label = "panel-container",
    )
    val content by animateColorAsState(
        when {
            line == EmulationLine.Read -> scheme.onPrimaryContainer
            tone == Tone.BAD -> scheme.onErrorContainer
            else -> scheme.onSurface
        },
        colorSpec,
        label = "panel-content",
    )
    val motion = MaterialTheme.motionScheme
    val spatial = motion.defaultSpatialSpec<IntSize>()
    Surface(
        shape = RoundedCornerShape(OUTER_CORNER),
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth(),
    ) {
        AnimatedContent(
            targetState = line,
            transitionSpec = {
                fadeThrough(motion).using(SizeTransform(clip = false) { _, _ -> spatial })
            },
            contentAlignment = Alignment.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            label = "emulation-panel",
        ) { shown ->
            val look = shown.look()
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SECTION_GAP),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    // On the error or result container, the icon takes the container's content colour,
                    // as its tone's colour would be the container's own hue at a lower contrast.
                    val tint = if (shown == EmulationLine.Read || look.tone == Tone.BAD) content else look.tone.color()
                    when (shown) {
                        EmulationLine.Unused -> KindMark(card.kind, 48.dp)
                        // Idle only until the page's own run starts, which it reads as getting ready.
                        EmulationLine.Idle -> LineIcon(EmulationLine.Starting, look, 48.dp, tint)
                        else -> LineIcon(shown, look, 48.dp, tint)
                    }
                }
                val title = when (shown) {
                    EmulationLine.Unused -> R.string.panel_unused
                    EmulationLine.Idle -> R.string.emulation_starting
                    else -> look.title
                }
                if (title != null) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                }
                val body = look.body
                if (body != null) {
                    Text(stringResource(body), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                when {
                    shown == EmulationLine.Unused -> Button(onClick = onUse, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.card_use))
                    }
                    look.action != null -> Button(
                        onClick = { haptics.tap(); shown.act(context, onShowStatus) },
                        shapes = ButtonDefaults.shapes(),
                        // On the error container the fix is filled in the error colour, the panel's one
                        // strong colour, as a secondary button there would stand in another hue.
                        colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                    ) {
                        Text(stringResource(look.action))
                    }
                }
            }
        }
    }
}
