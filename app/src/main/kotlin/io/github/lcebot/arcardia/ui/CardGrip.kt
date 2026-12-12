package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * What picks up the card [key] of [session] in [layout], moves it with the finger that holds it, and
 * sets it down gliding on the spec [settleSpec] gives then. Each card keeps one for as long as its
 * tile is composed, as [rememberCardGrip] keeps it, so one whose pick-up has not changed is given
 * the same one and is not composed again.
 */
@Stable
internal class CardGrip(
    val key: String,
    private val session: CardDragSession,
    private val layout: CardDragLayout,
    private val settleSpec: () -> FiniteAnimationSpec<Rect>,
) {
    /**
     * Where a finger is on the card's tile, from the top-left of where it is drawn, while [cardHold]
     * follows one there, or null while none is down.
     */
    private var finger: Offset? = null

    /** Whether this grip picked the card up and has not set it down yet. */
    var holding = false
        private set

    /**
     * Picks the card up by [touch], held where the finger on its tile is, turning the touch into a
     * drag, or says it is refused, as [CardDragSession.canPickUp] tells for the touch and
     * [CardDragSession.pickUp] tells. It is refused too while the grip still holds it, and with no
     * finger down on the tile, as for a long press a screen reader gives, since only a finger lifting
     * sets it down again.
     */
    fun pickUp(touch: PageTouch): Boolean {
        val at = finger ?: return false
        if (holding || !session.canPickUp(touch) || !session.pickUp(key, layout, at)) return false
        touch.turn(Operation.Drag)
        holding = true
        return true
    }

    /** A finger on the tile is at [at]. */
    fun fingerAt(at: Offset) {
        finger = at
    }

    /**
     * Moves the card the grip holds by [amount], dragged once past [slop], since the finger of a long
     * press rests where it pressed; true for the step that starts dragging it.
     */
    fun drag(amount: Offset, slop: Float): Boolean {
        if (!holding) return false
        val before = session.moved
        session.drag(amount, slop)
        return !before && session.moved
    }

    /** No finger is down on the tile any more, so what the grip holds is set down. */
    fun letGo() {
        finger = null
        if (!holding) return
        holding = false
        session.drop(key, settleSpec())
    }
}

/**
 * The [CardGrip] of the card [key] of [session] in [layout], kept for as long as the tile that calls
 * this is composed, so it goes with that tile and needs no pruning. It sets the card down on the spec
 * [settle] gives as it is let go, the latest one composed.
 */
@Composable
internal fun rememberCardGrip(
    key: String,
    session: CardDragSession,
    layout: CardDragLayout,
    settle: () -> FiniteAnimationSpec<Rect>,
): CardGrip {
    val spec by rememberUpdatedState(settle)
    return remember(key, session, layout) { CardGrip(key, session, layout) { spec() } }
}

/**
 * Moves the card of [grip] with the finger on this element, its tile, once the grip holds it. The
 * grip picks it up through the tile's own long press, which the tile's clickable recognises; with no
 * [grip], nothing is picked up or moved here. The finger is followed, or another still down once it
 * lifts, until the last one lifts or the gesture is cut off, as when the tile leaves, and what the
 * grip holds is always set down then. Only the grip that picked the card up moves it, so a second
 * finger on another card while one is held takes nothing over. [onDragged] runs as the card starts
 * being dragged rather than only held.
 */
@Composable
internal fun Modifier.cardHold(grip: CardGrip?, onDragged: () -> Unit = {}): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dragged by rememberUpdatedState(onDragged)
    return pointerInput(grip, rtl) {
        if (grip == null) return@pointerInput
        // Places are laid out from the right in a right-to-left layout, so the finger is too.
        fun mirrored(at: Offset) = if (rtl) Offset(size.width - at.x, at.y) else at
        awaitEachGesture {
            // Seen even once consumed: the tile's clickable consumes the press, and every event
            // after its long press.
            val down = awaitFirstDown(requireUnconsumed = false)
            var pointer = down.id
            grip.fingerAt(mirrored(down.position))
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == pointer && it.pressed }
                        ?: event.changes.firstOrNull { it.pressed }
                    if (change == null) break
                    pointer = change.id
                    grip.fingerAt(mirrored(change.position))
                    if (grip.holding) {
                        change.consume()
                        val amount = change.positionChangeIgnoreConsumed()
                        val slop = max(viewConfiguration.touchSlop, HOLD_SLOP.toPx())
                        if (grip.drag(if (rtl) Offset(-amount.x, amount.y) else amount, slop)) dragged()
                    }
                }
            } finally {
                // Also as the gesture is cut off, so nothing picked up outlives its finger.
                grip.letGo()
            }
        }
    }
}

/**
 * How far a card held by a long press travels before it is dragged rather than only held, and its
 * menu closes: Launcher's threshold for an icon with its shortcuts popup open. A finger resting
 * after a long press glides on as the press is felt, past the touch slop, and a drag meant to move
 * the card goes this far at once; any further and the tiles would be slow to make way.
 */
private val HOLD_SLOP = 16.dp

/**
 * Interactions that give a list item its dragged look, from the expressive list's reorder tokens,
 * while [lifted], as a drag interaction does.
 */
@Composable
internal fun rememberLiftedInteraction(lifted: Boolean): MutableInteractionSource {
    val interactions = remember { MutableInteractionSource() }
    var start by remember { mutableStateOf<DragInteraction.Start?>(null) }
    LaunchedEffect(lifted) {
        if (lifted && start == null) {
            start = DragInteraction.Start().also { interactions.emit(it) }
        } else if (!lifted) {
            start?.let { interactions.emit(DragInteraction.Stop(it)) }
            start = null
        }
    }
    return interactions
}
