package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lcebot.arcardia.card.Card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How near its stop, in cards, the face counts as there: well under a pixel. */
private const val FACE_STOP = 0.001f

/** How much longer a run takes for each card it passes beyond the next one. */
private const val RUN_STRETCH_PER_CARD = 0.15f

/** The longest a run takes, as a share of a swap to the next card. */
private const val RUN_STRETCH_MAX = 1.6f

/**
 * [spec] drawn out for a run of [cards] cards: a spring's stiffness divided by the square of the
 * stretch lasts that much longer with the same damping, so it keeps its curve and only slows. It
 * stops within [FACE_STOP], as a spring's own threshold, not the Animatable's, decides when it ends.
 */
private fun stretched(spec: FiniteAnimationSpec<Float>, cards: Float): FiniteAnimationSpec<Float> {
    if (spec !is SpringSpec<*>) return spec
    val stretch = (1f + RUN_STRETCH_PER_CARD * (cards - 1f)).coerceIn(1f, RUN_STRETCH_MAX)
    return spring(spec.dampingRatio, spec.stiffness / (stretch * stretch), visibilityThreshold = FACE_STOP)
}

/** The cards a run goes along, [items] under [ids], from the one at [start] to the one at [end]. */
internal class Lane<T>(val ids: List<String>, val items: List<T>, val start: Int, val end: Int)

/**
 * The lane a swap from [from] to [target] runs along: the first of [orders] that holds both, with
 * each card [resolve] still gives, or null where none holds both.
 */
internal fun <T : Any> planLane(
    from: String,
    target: String,
    orders: List<List<String>>,
    resolve: (String) -> T?,
): Lane<T>? {
    val order = orders.firstOrNull { from in it && target in it } ?: return null
    val resolved = order.mapNotNull { id -> resolve(id)?.let { id to it } }
    val start = resolved.indexOfFirst { it.first == from }
    val end = resolved.indexOfFirst { it.first == target }
    if (start < 0 || end < 0) return null
    return Lane(resolved.map { it.first }, resolved.map { it.second }, start, end)
}

/**
 * The places of a lane of [lastIndex] + 1 cards that show for a run to [end] from [position]. Only
 * the far side of the end is cut off, so a spring past its end shows no card beyond it, while a run
 * taking over that first carries on the other way, past where it began, still shows the cards it
 * passes there.
 */
internal fun laneSpan(end: Int, position: Float, lastIndex: Int): IntRange =
    if (end >= position) 0..end else end..lastIndex

/** How the faces go from one card of a lane to the next. */
internal enum class Passage {
    /** Along the lane, the faces between passing by. */
    Slide,

    /** Through a fade from the first to the last of a lane of two, for a card with no place to come from. */
    Fade,
}

/**
 * Where the faces of the card in use are: on a lane of cards, at a place along it, and how they go
 * along it. A swap sends them from the card they are on to another, along the list where both have
 * a place, and through a fade where they do not. Its springs run in [scope], so they outlast the
 * composition that asked for them only as long as the face does.
 */
@Stable
internal class FaceTrack(first: Card, private val scope: CoroutineScope) {
    /** The cards the faces go along. */
    var lane by mutableStateOf(listOf(first))
        private set

    var passage by mutableStateOf(Passage.Slide)
        private set

    /** Where along the lane the faces are: on a card at rest, between two while they move. */
    val at = Animatable(0f, FACE_STOP)

    /** The places of the lane that may show. */
    var span by mutableStateOf(0..0)
        private set

    /** The card the faces are headed for, set as a swap is asked for, before its run starts. */
    var aimed by mutableStateOf(first.id)
        private set

    /** The card the faces set off from, which with the card in use stays undimmed as the rest pass. */
    var departed by mutableStateOf(first.id)
        private set

    /**
     * Whether a run is under way: from the swap until it ends, through the frame a run that takes
     * over waits for the one before it to let go of the faces.
     */
    var busy by mutableStateOf(false)
        private set

    // The run under way, and a count of runs, so one taken over leaves [busy] to the one after it.
    private var job: Job? = null
    private var runs = 0

    /** The places of the lane in sight: those on either side of where the faces are, within the span. */
    val inSight: IntRange by derivedStateOf {
        max(floor(at.value).toInt(), span.first)..min(ceil(at.value).toInt(), span.last)
    }

    /** Whether the faces move, or are about to, while [active] is the card in use. */
    fun moving(active: String): Boolean = aimed != active || busy

    /**
     * Sends the faces to [target], along the first of [orders] that holds it and the card they are
     * on, with each card [resolve] gives, on [spec] drawn out by the distance. A swap made while the
     * faces slide along the same cards carries on from where they are, at their speed.
     */
    fun swapTo(target: Card, orders: List<List<String>>, resolve: (String) -> Card?, spec: FiniteAnimationSpec<Float>) {
        if (target.id == aimed) return
        aimed = target.id
        val from = lane[at.value.roundToInt().coerceIn(lane.indices)]
        val planned = planLane(from.id, target.id, orders, resolve)
        val next = when {
            planned != null -> planned
            from.id == target.id -> Lane(listOf(target.id), listOf(target), 0, 0)
            else -> Lane(listOf(from.id, target.id), listOf(from, target), 0, 1)
        }
        val slides = next.items.size == 1 || planned != null
        val carries = slides && passage == Passage.Slide && next.ids == lane.map { it.id }
        val position = if (carries) at.value else next.start.toFloat()
        // Read before the run it takes over stops.
        val speed = if (carries) at.velocity else 0f
        val run = ++runs
        job?.cancel()
        busy = true
        // Each run starts at once, and changes the lane only once it holds the spring, so no frame
        // shows a lane with a place along another.
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                at.snapTo(position)
                lane = next.items
                passage = if (slides) Passage.Slide else Passage.Fade
                if (!carries) departed = from.id
                span = laneSpan(next.end, position, next.items.lastIndex)
                at.animateTo(next.end.toFloat(), stretched(spec, abs(next.end - position)), initialVelocity = speed)
            } finally {
                if (run == runs) busy = false
            }
        }
    }
}
