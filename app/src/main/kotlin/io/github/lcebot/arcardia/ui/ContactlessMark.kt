package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.sin

/**
 * One wave, in strokes: where the middle of its line is across the mark, half the height of its
 * line, and how far its ends fall back from its middle.
 */
private class Wave(val reach: Float, val half: Float, val sag: Float)

/*
 * The waves as a tap to pay screen draws them, measured from one: four thick, round capped arcs,
 * each about three quarters of a stroke apart from the next, the inner ones curved tighter and the
 * outer ones flatter, so the mark is nearly as wide as it is tall rather than a tall, thin fan.
 */
private val WAVES = listOf(
    Wave(reach = 0f, half = 1.25f, sag = 0.42f),
    Wave(reach = 1.72f, half = 2.2f, sag = 0.65f),
    Wave(reach = 3.44f, half = 2.8f, sag = 0.85f),
    Wave(reach = 5.16f, half = 3.55f, sag = 1f),
)

/** How tall the waves' ink is, caps included, in strokes. */
private const val INK_HEIGHT = 8.1f

/**
 * Where the waves look centred across, in strokes from the innermost wave's middle: the centroid of
 * their convex hull, as build/tools/mark_metrics.py measures marks. The outer waves are the longer,
 * so it lies a quarter of a stroke outward of the middle of their ink, which centred would look
 * pushed outward.
 */
private const val HULL_CENTRE_X = 2.63f

/** How much of the mark's height the waves take on their own, as an icon's ink does in its square. */
private const val WAVES_ALONE = 20f / 24f

/** How much of the disc's height the waves take on it, as on a tap to pay screen. */
private const val WAVES_ON_DISC = 0.45f

/** How strongly the disc shows, as a tonal backdrop rather than a filled badge. */
private const val DISC_ALPHA = 0.12f

/** One round of the waves lighting from the inside out. */
private const val WAVE_CYCLE_MS = 1600

/** How far into a round each wave lights after the one inside it. */
private const val WAVE_STAGGER = 0.15f

/** How much of a round a wave stays lit. */
private const val WAVE_LIT = 0.45f

/** How strongly an unlit wave shows. */
private const val WAVE_REST = 0.4f

/**
 * The contactless waves lighting one after another from the inside out, again and again, as a
 * phone's tap to pay screen shows them while it waits for a reader. With [disc], as at a panel's
 * size, they sit smaller on a faint disc of their own colour, which gives the mark its round outline
 * without a heavy ring. The round is read in drawing alone, so only the mark redraws as it runs.
 * With animations off the round stands still and every wave shows in full, as the static symbol
 * does, rather than all of them resting dimmed as if the mark were disabled.
 */
@Composable
internal fun ContactlessMark(
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    disc: Boolean = false,
) {
    var still by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Read again each time the page resumes, as the scale is changed in the system's settings.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            still = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
        }
    }
    val round = if (still) {
        null
    } else {
        rememberInfiniteTransition(label = "contactless").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(WAVE_CYCLE_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "contactless-round",
        )
    }
    Canvas(modifier) {
        val side = size.minDimension
        if (disc) drawCircle(tint.copy(alpha = tint.alpha * DISC_ALPHA), radius = side / 2)
        val stroke = side * (if (disc) WAVES_ON_DISC else WAVES_ALONE) / INK_HEIGHT
        // Not mirrored in a right to left layout, as the contactless symbol is not.
        val left = center.x - HULL_CENTRE_X * stroke
        val line = Stroke(stroke, cap = StrokeCap.Round)
        WAVES.forEachIndexed { index, wave ->
            val half = wave.half * stroke
            val sag = wave.sag * stroke
            val radius = (half * half + sag * sag) / (2 * sag)
            val sweep = Math.toDegrees(2.0 * asin(half / radius)).toFloat()
            val centreX = left + wave.reach * stroke - radius
            drawArc(
                color = tint.copy(alpha = tint.alpha * (round?.let { waveAlpha(it.value, index) } ?: 1f)),
                startAngle = -sweep / 2,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(centreX - radius, center.y - radius),
                size = Size(2 * radius, 2 * radius),
                style = line,
            )
        }
    }
}

/** How strongly wave [index] shows at [round], a share of the cycle: a smooth rise and fall while it is lit. */
private fun waveAlpha(round: Float, index: Int): Float {
    val into = (round - index * WAVE_STAGGER).mod(1f)
    val lit = if (into < WAVE_LIT) sin(PI * into / WAVE_LIT).toFloat() else 0f
    return WAVE_REST + (1f - WAVE_REST) * lit
}
