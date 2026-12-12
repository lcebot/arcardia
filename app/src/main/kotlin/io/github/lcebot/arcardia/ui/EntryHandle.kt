package io.github.lcebot.arcardia.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import io.github.lcebot.arcardia.card.Card
import kotlinx.coroutines.flow.first

/** What an entry's swipe did as it acted: deleted its card, or opened the card's page. */
internal enum class SwipeAction { Delete, Open }

/**
 * Where an entry is shown, a tile of the wallet, as the entry was last composed there: everything
 * about the entry's swipe, its magnet and its shape that depends on where it is. Made anew each
 * time the entry is composed, so it answers from what the entry was composed with, the tiles'
 * arrangement, rather than from a layout a frame behind.
 */
internal interface EntryContainer {
    /** Which corners of the entry take the large corner. */
    val corners: SegmentCorners

    /** Whether the entry takes swipes where it is, while no card glides into its place. */
    val takesSwipes: Boolean

    /**
     * Whether the entry is among the container's entries rather than only kept while it leaves. Undo
     * flies an entry back only once it is listed, and only a listed entry opens its menu.
     */
    val listed: Boolean

    /** How the entry stands to [pull], or null where it takes no part. */
    fun relation(pull: Pull): Relation?

    /**
     * Whether the entry's swipe doing [action] takes it out of the container, rather than leaving it
     * to slide back into its place.
     */
    fun takesAway(action: SwipeAction): Boolean

    /**
     * Fades the entry of [handle], taken away by its swipe and out of the window, out at its last
     * place once, as the entries around it close the gap, returning once it has faded.
     */
    suspend fun onTakenAway(handle: EntryHandle)
}

/**
 * One card as its tile shows it, made each time it is composed: the [swipe] it takes up from the
 * departures, the [magnet] it leans with, its [shape], the [touch] every gesture on it belongs
 * to, its [menu], the [grip] that picks it up while it may be picked up, and the [interactions] that
 * give its list item the dragged look while it is in hand. Everything about it that depends on where
 * it is comes from its [container].
 */
internal class EntryHandle(
    val card: Card,
    val container: EntryContainer,
    val swipe: EntrySwipe,
    val magnet: Magnet,
    val shape: Shape,
    val touch: PageTouch,
    val menu: EntryMenuState,
    val grip: CardGrip?,
    val interactions: MutableInteractionSource,
    val actions: EntryActions,
    private val list: MagneticList,
    private val session: CardDragSession,
    private val composed: State<Boolean>,
) {
    val key: String get() = card.id

    /** Whether the entry takes swipes: where its container lets it, and never while it glides into its place, which is the drag session's until it lands. */
    val swipeEnabled: Boolean get() = container.takesSwipes && !session.isMoving(key)

    /**
     * Whether the entry's tile is drawn above the other tiles: while its swipe holds it apart, and while it is in hand or gliding into its place, so its
     * raised shadow falls over what it passes rather than under it. Its raised look is set down as it
     * heads home, as [EntrySwipe.raised] and a card let go both tell, while it stays above until
     * it is back, so its shadow has settled before it is drawn among the others again.
     */
    val lifted: Boolean get() = swipe.engaged || session.isMoving(key)

    /**
     * Whether the entry comes into view at once rather than fading in: brought back by undo, it flies
     * back into its place in view, as one its swipe is acting on, flying off or back, is in view
     * already. Read as the entry is composed, since a tile's fade in is fixed as it starts.
     */
    val showsAtOnce: Boolean get() = list.departures.presenceOf(key) == Presence.Returning || swipe.acting

    /** Returns once the composition this handle was made in has left, at once if it has already. */
    suspend fun awaitLeft() {
        snapshotFlow { composed.value }.first { !it }
    }
}

/**
 * The [EntryHandle] of [card] in [container], swiped among [list]'s entries and moved by
 * [session], acting through [actions]; [grip] picks it up while it may be picked up. The swipe is
 * the one the list's departures hand it, so an entry composed again after it left takes up the swipe
 * it left with. Let go to act, the swipe flies it off out of the window, as [EntrySwipe.stop] tells,
 * and brought back by undo, it flies back into its place in its turn, once it is
 * [listed][EntryContainer.listed] again rather than only composed while it leaves.
 */
@Composable
internal fun rememberEntryHandle(
    card: Card,
    container: EntryContainer,
    list: MagneticList,
    session: CardDragSession,
    actions: EntryActions,
    grip: CardGrip?,
): EntryHandle {
    val key = card.id
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val swipeHaptics = remember(list) { list.haptics(context, haptics) }
    val density = LocalDensity.current
    val motion = MaterialTheme.motionScheme
    val detachAt = with(density) { DETACH_AT.toPx() }
    val swipe = remember(key) { list.departures.swipeFor(key) }
    val magnet = rememberMagnet(list, key, detachAt, NEAR_TILE_SHARE) { pull -> container.relation(pull) }
    // What a swipe shows behind the entry takes the entry's own shape, rounding with it as it is
    // pulled and comes loose, so it matches the corners of the neighbours that round toward it.
    val shape = rememberSegmentShape(container.corners, magnet)
    val touch = rememberPageTouch(list.operations)
    val menu = remember { EntryMenuState() }
    val composed = remember { mutableStateOf(false) }
    val handle = EntryHandle(
        card = card,
        container = container,
        swipe = swipe,
        magnet = magnet,
        shape = shape,
        touch = touch,
        menu = menu,
        grip = grip,
        // The dragged look, the reorder tokens' tertiary container, lasts from the long press until
        // the tile is set down or its menu closes, whichever is later. Ending it as the finger lifts
        // would flash the whole tile in that colour for a long press that only opens the menu.
        interactions = rememberLiftedInteraction(session.isHeld(key) || menu.expanded),
        actions = actions,
        list = list,
        session = session,
        composed = composed,
    )
    val setup = SwipeSetup(
        handle = handle,
        rtl = LocalLayoutDirection.current == LayoutDirection.Rtl,
        list = list,
        haptics = swipeHaptics,
        detachAt = detachAt,
        attachAt = with(density) { ATTACH_AT.toPx() },
        dismissVelocity = with(density) { DISMISS_VELOCITY.toPx() },
        minDismissVelocity = with(density) { MIN_DISMISS_VELOCITY.toPx() },
        settle = motion.defaultSpatialSpec<Float>(),
        // Coming loose, rejoining and being caught are short moves to keep up with the finger.
        quick = motion.fastSpatialSpec<Float>(),
        fade = motion.defaultEffectsSpec<Float>(),
        window = LocalWindowInfo.current,
        shadow = with(density) { RAISED_ELEVATION.toPx() },
    )
    // Handed to the swipe once the composition it comes from is kept, never while it is composed.
    SideEffect { swipe.configure(setup) }

    LaunchedEffect(swipe.pull) {
        swipe.pull?.let { swipe.follow(it) }
    }
    DisposableEffect(list) {
        composed.value = true
        onDispose {
            swipe.pull?.let { list.pulls.remove(it) }
            swipe.detach()
            composed.value = false
        }
    }
    // An entry swiped away and brought back by undo flies back from where it went, whether it is
    // composed again for that or was still composed, as a tile still fading out is.
    val back = container.listed && list.departures.presenceOf(key) == Presence.Returning
    LaunchedEffect(back) {
        if (back) list.departures.returnInTurn(key, swipe)
    }
    return handle
}
