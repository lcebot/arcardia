package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/*
 * Moving the wallet's cards by a long press and a drag, as FerryQR moves its favorites: the tile in
 * hand takes the dragged look of the expressive list's reorder tokens and the place of the tile it
 * is held over, the tiles slide to make way, a drop zone marks where it will land, and once let go
 * it glides home on the same spring the zone and the tiles move on. This file holds the order and
 * the session that moves cards through it, as FerryQR's FavoriteDragSession does; CardGrip.kt
 * holds a card under a finger, and Reorder.kt the drop zone, the scrolling and the list's motion.
 */

/**
 * The cards' ids in the order they are shown, which a drag moves on ahead of the wallet until the
 * order it reaches is kept and the wallet shows it.
 */
@Stable
internal class CardOrder private constructor(private val keys: SnapshotStateList<String>) : List<String> by keys {
    constructor() : this(mutableStateListOf())

    /** Whether the order is [order] already. */
    fun isSameAs(order: List<String>): Boolean = keys.size == order.size && keys.indices.all { keys[it] == order[it] }

    fun reset(order: List<String>) {
        keys.clear()
        keys.addAll(order)
    }

    /** Moves [key] to [to]; false when it is not there, [to] is outside the order, or it is already there. */
    fun move(key: String, to: Int): Boolean {
        val from = keys.indexOf(key)
        if (from < 0 || to !in keys.indices || to == from) return false
        keys.add(to, keys.removeAt(from))
        return true
    }
}

/**
 * [order] brought in line with [current], the cards' ids as the wallet holds them: one added
 * meanwhile joins at the end, where the wallet adds it, and one removed leaves. Worked out where the
 * tiles are composed, so a change to the wallet shows in the same frame.
 */
internal fun syncOrder(order: List<String>, current: List<String>): List<String> {
    val present = current.toHashSet()
    val known = order.toHashSet()
    return order.filter { it in present } + current.filter { it !in known }
}

/**
 * Where a step of the card in hand takes it: [to], its place in the order, and [shift], how far that
 * moves the place it is drawn from, which comes off where it is drawn, so it stays under the finger.
 * [passed] gives, by id, how far the step moves the places other cards are drawn from, in a layout
 * that draws each card from its place; a card gliding into its place takes that off where it is
 * drawn too, so it glides on from where it is rather than jumping with its place.
 */
internal class HeldMove(val to: Int, val shift: Offset = Offset.Zero, val passed: Map<String, Offset> = emptyMap())

/**
 * Where a card being dragged is drawn and how far the cards reach past the top and bottom edges of
 * the visible list, in the list's pixels.
 */
internal class HeldReach(val top: Float, val bottom: Float, val above: Float, val below: Float)

/**
 * How the cards are laid out as one is moved. Where a card is drawn is a rect in the layout's own
 * measure: for a tile, where it is drawn among the tiles.
 */
internal interface CardDragLayout {
    /** Where [key] is drawn in its place among [order], or null where it has none. */
    fun place(key: String, order: List<String>): Rect?

    /**
     * Where [key] is drawn while it is neither in hand nor gliding into its place, as while it
     * slides to a new one, or null where the layout keeps no such position.
     */
    fun drawnAt(key: String): Rect?

    /** [key] has been picked up, [fresh] unless it was caught gliding into its place. */
    fun pickedUp(key: String, fresh: Boolean)

    /**
     * Where [key], drawn at [at] and held [grab] from its top-left, goes among [order] for where it
     * is held, or null where it stays.
     */
    fun hover(key: String, at: Rect, grab: Offset, order: List<String>): HeldMove?

    /**
     * Where [key], drawn at [at], is and how far the cards of [order] reach past the edges of the
     * list laid out as [info], whose bottom is [bottom].
     */
    fun reach(key: String, at: Rect, order: List<String>, info: LazyListLayoutInfo, bottom: Float): HeldReach?
}

/**
 * Moving the wallet's cards, which their layout shows through a [CardDragLayout]. It holds the order
 * they are shown in, which the wallet hands it as composed through [shown] and a drag moves on ahead
 * of the wallet, the card in hand, and each card gliding into its place once let go. Every order
 * reached is kept through [commit]: a drag's as it ends, and a move for screen readers at once.
 * Cards glide into their places in [scope], the wallet's, so a card whose tiles leave the view
 * meanwhile still lands, and each glides on its own, so one picked up while another lands leaves
 * that one to land from where it is. A gliding card follows its place as a later move changes the
 * order, so it lands wherever its place is by then. A card in hand is a drag in progress among the
 * wallet's operations through the touch holding it; a glide is not, as a swipe's release is not, so
 * the wallet takes other touches meanwhile and a gliding card may be caught again.
 */
@Stable
internal class CardDragSession(
    private val scope: CoroutineScope,
    private val haptics: Haptics,
    private val commit: (List<String>) -> Unit,
) {
    /** The cards' ids in the order shown. */
    val order = CardOrder()

    /** The card in hand, or null. */
    var hand by mutableStateOf<String?>(null)
        private set

    /** Whether the card in hand has moved far enough to be dragged rather than only held. */
    var moved by mutableStateOf(false)
        private set

    /** The card last picked up, whose landing place the drop zone marks, kept while the zone fades after it is set down. */
    var marked by mutableStateOf<String?>(null)
        private set

    /**
     * Where each card in hand or gliding into its place is drawn. The map changes only as one is
     * picked up or lands, so what reads only which cards move is not composed again on every frame.
     */
    private val moving = mutableStateMapOf<String, MutableState<Rect>>()

    /** The glide of each card let go and not yet in its place. */
    private val settles = HashMap<String, Glide>()

    /** The layout the card in hand is moved in. */
    private var layout: CardDragLayout? = null
    private var grab = Offset.Zero
    private var travel = Offset.Zero

    /** Whether the card in hand was caught on its way into place, so it glides home even unmoved. */
    private var caught = false

    /** The order last kept, so a drag that moved nothing keeps nothing. */
    private var kept: List<String> = emptyList()

    /** Whether the cards follow [order] rather than the wallet: while any card moves. */
    val engaged: Boolean get() = moving.isNotEmpty()

    /**
     * Whether a card may be picked up by [touch]: only while nothing else on the wallet is in
     * progress, so a second finger takes nothing over from a card in hand, and a card picked up
     * mid-swipe never leaves the swipe going on, and acting, under it.
     */
    fun canPickUp(touch: PageTouch): Boolean = touch.mayAct()

    /** Whether [key] is in hand or gliding into its place. */
    fun isMoving(key: String): Boolean = key in moving

    /**
     * Whether [key] is in hand, which its tile shows with the dragged look of the expressive list's
     * reorder tokens, set down as the finger lets go while it glides into place.
     */
    fun isHeld(key: String): Boolean = hand == key

    /** Where [key] is drawn while it is in hand or gliding into its place, in its layout's measure. */
    fun positionOf(key: String): Rect? = moving[key]?.value

    /** Whether the drop zone of [layout] shows: once the card in hand there has moved, until it is let go. */
    fun zoneShown(layout: CardDragLayout): Boolean = hand != null && moved && this.layout === layout

    /** The card held and being dragged, which the list scrolls for, or null. */
    val held: String? get() = hand?.takeIf { moved }

    /** Where the card in hand is and how far the cards reach past the edges of the list, whose bottom is [bottom]. */
    fun reach(info: LazyListLayoutInfo, bottom: Float): HeldReach? {
        val key = hand ?: return null
        val at = positionOf(key) ?: return null
        return layout?.reach(key, at, order, info, bottom)
    }

    /**
     * Takes [order], the cards' ids in the order the wallet last composed them, which every move
     * after it starts from. A card drawn apart from its place with neither a finger nor a glide to
     * bring it back, as when its glide was cut off before it began, is let go.
     */
    fun shown(order: List<String>) {
        if (!this.order.isSameAs(order)) this.order.reset(order)
        moving.keys.filter { it != hand && settles[it]?.job?.isActive != true }.forEach {
            land(it)
            settles.remove(it)
        }
    }

    /**
     * Picks up [key] in [layout], held [grab] from the top-left of where it is drawn, or says it is
     * refused: while a card is in hand, a second finger on another takes nothing over. One caught on
     * its way into place goes on from where it is, as does one caught sliding to a new place, and any
     * other on its way lands meanwhile.
     */
    fun pickUp(key: String, layout: CardDragLayout, grab: Offset = Offset.Zero): Boolean {
        if (hand != null) return false
        val at = positionOf(key) ?: layout.drawnAt(key) ?: layout.place(key, order) ?: return false
        val caughtAgain = key in moving
        settles.remove(key)?.job?.cancel()
        if (!engaged) kept = order.toList()
        if (key !in moving) moving[key] = mutableStateOf(at)
        this.layout = layout
        hand = key
        moved = false
        caught = caughtAgain
        travel = Offset.Zero
        this.grab = grab
        marked = key
        layout.pickedUp(key, fresh = !caughtAgain)
        return true
    }

    /** Moves the card in hand by [delta]; past [slop] it is being dragged. */
    fun drag(delta: Offset, slop: Float = 0f) {
        val key = hand ?: return
        val at = moving[key] ?: return
        at.value = at.value.translate(delta)
        travel += delta
        if (!moved && travel.getDistance() > slop) moved = true
        if (moved) follow(key)
    }

    /** The list scrolled the cards by [distance] under the finger, which stays where it is. */
    fun onScrolled(distance: Float) {
        val key = hand ?: return
        val at = moving[key] ?: return
        at.value = at.value.translate(0f, distance)
        follow(key)
    }

    /** Moves the card in hand into the place its layout finds it held over. */
    private fun follow(key: String) {
        val at = moving[key] ?: return
        val step = layout?.hover(key, at.value, grab, order) ?: return
        if (!order.move(key, step.to)) return
        at.value = at.value.translate(-step.shift)
        step.passed.forEach { (other, shift) ->
            val glide = settles[other] ?: return@forEach
            glide.moved += shift
            moving[other]?.let { it.value = it.value.translate(-shift) }
        }
        haptics.step()
    }

    /**
     * Lets go of [key], if it is in hand. One held and never moved stays where it is. Any other glides
     * into its place on [spec], one that drifted short of the slop included, since it was drawn under
     * the finger and would jump back otherwise; the order reached is kept at once, so leaving the
     * wallet meanwhile loses nothing.
     */
    fun drop(key: String, spec: FiniteAnimationSpec<Rect>) {
        if (hand != key) return
        hand = null
        val at = moving[key] ?: return
        if (!moved && !caught && travel == Offset.Zero) {
            land(key)
            return
        }
        keep()
        val layout = this.layout
        val glide = Glide()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (layout != null) settle(key, at, layout, glide, spec)
            } finally {
                // A card caught again meanwhile belongs to the finger or a later glide, which sets it down.
                if (settles[key] === glide) {
                    settles.remove(key)
                    land(key)
                }
            }
        }
        glide.job = job
        settles[key] = glide
        job.start()
    }

    /**
     * Moves [key], drawn at [at], into its place in [layout] on [spec], one frame at a time. The place
     * is asked for again on every frame, so as a later drag rearranges the cards, the card glides on
     * toward wherever its place has moved, on the same spring and at the speed it has. The spring runs
     * in the measure the place was in when it was let go, which [glide] says how far the place has
     * moved from since, so a place that moves under the card does not move it.
     */
    private suspend fun settle(key: String, at: MutableState<Rect>, layout: CardDragLayout, glide: Glide, spec: FiniteAnimationSpec<Rect>) {
        val follower = SpringFollower(Animatable(at.value, Rect.VectorConverter))
        follower.animateWith(spec)
        do {
            val home = layout.place(key, order) ?: return
            follower.aim(home.translate(glide.moved))
            val going = follower.step(withFrameNanos { it })
            at.value = follower.value.value.translate(-glide.moved)
        } while (going)
    }

    /**
     * Moves [key] [by] places in the order and keeps the new order at once, for screen readers, which
     * move a card a place at a time with no drop to wait for.
     */
    fun move(key: String, by: Int) {
        if (!order.move(key, order.indexOf(key) + by)) return
        haptics.step()
        kept = order.toList()
        commit(kept)
    }

    /**
     * A card let go and gliding into its place: its [job], and how far the place it is drawn from
     * has [moved] since it was let go, in a layout that draws each card from its place.
     */
    private class Glide {
        var job: Job? = null
        var moved = Offset.Zero
    }

    /** Takes [key] out of the cards in hand or gliding. */
    private fun land(key: String) {
        moving.remove(key)
    }

    /** Keeps the order reached, unless it is kept already. */
    private fun keep() {
        val reached = order.toList()
        if (reached == kept) return
        kept = reached
        commit(reached)
    }
}
