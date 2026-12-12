@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/*
 * What shows and helps a card being moved among the wallet's: the zone that marks where it will
 * land, the list scrolling toward cards out of view while it is held near an edge, and the motion
 * the list's items move on meanwhile.
 */

/**
 * How close to the top or bottom of the visible list a card being dragged makes the list scroll
 * toward the cards out of view: 48dp, the edge zone of the Reorderable library for Compose and the
 * size of a touch target. Scrolling stops once the first or last card is as far inside the edge, so
 * the tile dragged to it rests outside the zone. Material leaves this to the app.
 */
private val REORDER_EDGE = 48.dp

/**
 * How fast the list scrolls per second with the tile at the edge or past it, slower in proportion
 * the less far into [REORDER_EDGE] it is: RecyclerView's ItemTouchHelper scrolls at most 20dp a
 * frame, which is this at 60 frames a second.
 */
private val REORDER_SCROLL_SPEED = 1200.dp

/**
 * Nearing where it stops, the list scrolls at most this many times the distance left each second,
 * so it eases into place instead of halting at full speed.
 */
private const val REORDER_SCROLL_EASE = 10f

/**
 * Where a card in hand will land, marked as a reorderable list marks it: a zone under the card in
 * hand, in its own colour and in the outline of a dragged list item. How far it is in view is
 * [alpha], and where it is drawn, in the coordinates of [T], follows the landing place through
 * [follow].
 */
@Stable
internal class DropZone<T, V : AnimationVector>(converter: TwoWayConverter<T, V>, initial: T) {
    val alpha = Animatable(0f)

    private val place = SpringFollower(Animatable(initial, converter))

    private val loop = FollowerLoop { listOf(place) }

    /**
     * How many times the zone was asked to start afresh, which [follow] watches together with the
     * landing place, so a fresh start is seen even when the place it starts in is the last one.
     */
    private var restarts by mutableIntStateOf(0)

    /** Where the zone is drawn, or null before it has been put anywhere. */
    val drawnAt: T? get() = place.takeIf { it.placed }?.value?.value

    /**
     * Has the zone start in the next landing place it is given rather than glide there, for a new
     * card picked up, whose place has nothing to do with the last one's.
     */
    fun restart() {
        restarts++
    }

    /**
     * Moves the zone to each landing place [target] gives, on [move], until cancelled. Appearing,
     * started afresh or followed anew, the zone starts in its place; still in view, it glides to the
     * next one, as the tiles around it slide to theirs.
     */
    suspend fun follow(target: () -> T?, move: () -> AnimationSpec<T>) {
        coroutineScope {
            launch { loop.run() }
            var started: Int? = null
            snapshotFlow { restarts to target() }.collect { (restart, to) ->
                if (to == null) return@collect
                if (alpha.value == 0f || restart != started) place.unplace()
                started = restart
                loop.moveTo(place, to, move())
            }
        }
    }
}

/**
 * Shows [zone] while [shown], fading it on the effects spec, as only the look of the place changes,
 * and moves it to each landing place [target] gives on the spatial spring the tiles move on.
 */
@Composable
internal fun <T> FollowDropZone(zone: DropZone<T, *>, shown: Boolean, target: () -> T?) {
    val motion = MaterialTheme.motionScheme
    val showSpec = motion.defaultEffectsSpec<Float>()
    val move by rememberUpdatedState(motion.defaultSpatialSpec<T>())
    val where by rememberUpdatedState(target)
    LaunchedEffect(zone, shown) { zone.alpha.animateTo(if (shown) 1f else 0f, showSpec) }
    LaunchedEffect(zone) { zone.follow({ where() }) { move } }
}

/** Draws [zone] behind the element's content, over the rect [at] gives in the element's own bounds, if any. */
@Composable
internal fun Modifier.dropZone(zone: DropZone<*, *>, at: DrawScope.() -> Rect?): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    val shape = ListItemDefaults.shapes().draggedShape
    return drawBehind {
        val alpha = zone.alpha.value
        if (alpha <= 0f) return@drawBehind
        val rect = at() ?: return@drawBehind
        translate(rect.left, rect.top) {
            drawOutline(shape.createOutline(rect.size, layoutDirection, this), color, alpha)
        }
    }
}

/**
 * While a card of [session] is held near the top or bottom of the visible list, and cards reach past
 * that edge, the list scrolls toward them. Only the list's content moves: the held tile stays under
 * the finger, taking each scroll off its drag, the top bar keeps its size since the scroll does not
 * pass through it, and the list goes no further than the first or last card plus [REORDER_EDGE]. It
 * stops as the finger lifts. The list is drawn behind the navigation bar, [bottomInset] tall, so its
 * edge for scrolling is the top of the bar.
 */
@Composable
internal fun ReorderAutoScroll(listState: LazyListState, session: CardDragSession, bottomInset: Dp) {
    val density = LocalDensity.current
    val edge = with(density) { REORDER_EDGE.toPx() }
    val fastest = with(density) { REORDER_SCROLL_SPEED.toPx() }
    val barHeight = with(density) { bottomInset.toPx() }
    val held = session.held
    LaunchedEffect(held, session, edge, fastest, barHeight) {
        if (held == null) return@LaunchedEffect
        // The way the list has been scrolling, which it keeps up until the margin even once the
        // cards no longer reach past the edge.
        var going = 0
        // Stepped as the springs are, so a pause, as while the page is hidden, does not scroll the
        // list by all of it at once.
        val frames = FrameSteps()
        while (true) {
            val seconds = frames.elapsed(withFrameNanos { it }) / 1_000_000_000f
            val info = listState.layoutInfo
            // Offset 0 is the top of the visible list, just below the top bar; the bottom is where
            // the navigation bar starts covering the list, which runs on behind it.
            val bottom = info.viewportEndOffset - barHeight
            val reach = session.reach(info, bottom)
            if (reach == null) {
                going = 0
                continue
            }
            val upDepth = (edge - reach.top) / edge
            val downDepth = (reach.bottom - (bottom - edge)) / edge
            val way = when {
                upDepth > 0f && (reach.above > 0f || (going < 0 && reach.above > -edge)) -> -1
                downDepth > 0f && (reach.below > 0f || (going > 0 && reach.below > -edge)) -> 1
                else -> 0
            }
            going = way
            if (way == 0 || seconds == 0f) continue
            val depth = (if (way < 0) upDepth else downDepth).coerceIn(0f, 1f)
            // Slows on the way to the margin rather than stopping at full speed.
            val left = (if (way < 0) reach.above else reach.below) + edge
            // Within half a pixel the list has arrived, so the easing does not creep on forever.
            if (left < 0.5f) continue
            val speed = min(fastest * depth, left * REORDER_SCROLL_EASE)
            if (speed <= 0f) continue
            session.onScrolled(listState.scrollBy(way * speed * seconds))
        }
    }
}

/**
 * Items of the wallet fade in and out and slide to their new places with the theme's motion while
 * they [move]; otherwise they take their places at once. The list holds an item that leaves the
 * view while still sliding at a spot fixed to the edge of the view until the slide settles, so
 * items move only while the list is not scrolled by a finger.
 *
 * An item that stops moving loses the whole modifier rather than only its placement spec: the list
 * carries a slide under way on with the spec it started with, and ends it only for an item left
 * with no motion at all.
 */
@Composable
internal fun LazyItemScope.animateRow(move: Boolean): Modifier = if (!move) {
    Modifier
} else {
    Modifier.animateItem(
        fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    )
}
