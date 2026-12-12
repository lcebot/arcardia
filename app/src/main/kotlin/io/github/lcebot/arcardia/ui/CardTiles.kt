@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card

/** The list item's own space between its leading content and its text. */
private val TILE_ICON_GAP = 12.dp

/**
 * How tall a tile stands at least: a two-line list item, the expressive list's ItemTwoLineContainerHeight
 * token, as tall as FerryQR's tiles with their kind under the name. A tile shows only the avatar and
 * the name, which this leaves an easy target and room for a name on two lines.
 */
private val TILE_MIN_HEIGHT = 72.dp

/**
 * What a tile adds beside its name: the list item's padding at both ends, the card's avatar and the
 * space after it, with a pixel to spare so rounding never cuts the name short.
 */
internal fun tileChrome(layoutDirection: LayoutDirection): Dp {
    val padding = ListItemDefaults.ContentPadding
    return padding.calculateStartPadding(layoutDirection) + CARD_AVATAR + TILE_ICON_GAP +
        padding.calculateEndPadding(layoutDirection) + 1.dp
}

/** The key of the wallet's list item that holds the tiles. */
internal const val TILES_KEY = "tiles"

/**
 * The wallet's cards as tiles, as FerryQR lays out its favorites: each as wide as its name, packed
 * into rows that are stretched alike, not lined up in columns. A tap puts a card in use, a swipe
 * toward the start deletes it and one toward the end opens its page, the tiles around it leaning
 * with it. A long press lifts a tile and opens its menu, and dragging it then closes the menu and
 * moves it into the place of the tile it is held over, [session] keeping the order once it is let
 * go. Tiles slide into their new places, and come and go fading and growing or shrinking, on the
 * theme's motion. [cards] gives the cards by id, [names] their names as their tiles show them, and
 * [active] the id of the card in use. A tile let go glides into its place on the spec [settleSpec]
 * gives then.
 */
@Composable
internal fun CardTiles(
    board: TileBoard,
    session: CardDragSession,
    settleSpec: () -> FiniteAnimationSpec<Rect>,
    cards: Map<String, Card>,
    names: Map<String, String>,
    active: String?,
    inputs: TileInputs,
    arrangement: TileArrangement,
    list: MagneticList,
    actions: EntryActions,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val heightSpec = motion.defaultSpatialSpec<Size>()
    val move by rememberUpdatedState(motion.defaultSpatialSpec<Rect>())
    // Where each tile is in the order, for the actions that move it a place at a time.
    val places = remember(inputs.keys) { inputs.keys.withIndex().associate { (index, key) -> key to index } }
    val present = remember(inputs.keys, cards) { inputs.keys.mapNotNull { cards[it] } }
    val tiles = board.tiles(present) { tileVisible(it, gone = false, session, arrangement) }
    SideEffect { board.composed(tiles, inputs, arrangement) }
    DisposableEffect(board) { onDispose { board.left() } }

    FollowDropZone(board.zone, shown = session.zoneShown(board)) { board.zoneTarget }
    LaunchedEffect(board) { board.follow { move } }

    Layout(
        content = {
            tiles.forEach { tile ->
                // Each tile composes on its own, so a change to one tile leaves the others be.
                key(tile.record) {
                    TileSlot(
                        record = tile.record,
                        card = tile.entry,
                        gone = tile.gone,
                        active = tile.record.key == active,
                        board = board,
                        session = session,
                        settleSpec = settleSpec,
                        list = list,
                        arrangement = arrangement,
                        index = places[tile.record.key] ?: -1,
                        last = inputs.keys.lastIndex,
                        // Kept with the tile, so one fading out still shows its name.
                        name = names[tile.record.key] ?: displayName(tile.entry),
                        actions = actions,
                    )
                }
            }
            Box(Modifier.dropZone(board.zone) { size.toRect() })
        },
        // The list moves what is below the tiles along with them as they gain or lose a row. The
        // board learns how much of the tiles that shows, which a tile at rest is cut off at, from
        // the pass that lays them out rather than the lookahead, which finds the height they end at.
        modifier = modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                if (!isLookingAhead) board.shownHeight = placeable.height
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .animateSize(heightSpec),
        measurePolicy = { measurables, constraints -> board.measure(this, measurables, constraints, tiles) },
    )
}

/**
 * One tile of the wallet, [record], showing [card], or the card it was last listed as while [gone],
 * by [name], and as the card in use while [active]. It is [index] in the order, of which [last] is
 * the last place. It comes and goes fading and growing or shrinking, and once gone it is let go of
 * the board.
 */
@Composable
private fun TileSlot(
    record: TileRecord,
    card: Card,
    gone: Boolean,
    active: Boolean,
    board: TileBoard,
    session: CardDragSession,
    settleSpec: () -> FiniteAnimationSpec<Rect>,
    list: MagneticList,
    arrangement: TileArrangement,
    index: Int,
    last: Int,
    name: String,
    actions: EntryActions,
) {
    val tile = record.key
    val motion = MaterialTheme.motionScheme
    // The fade goes with the tile growing or shrinking on the spatial spring, so it takes the slow
    // effects spring to keep pace with it, as the face's fade through does.
    val showSpec = motion.slowEffectsSpec<Float>()
    val growSpec = motion.defaultSpatialSpec<Float>()
    val grip = rememberCardGrip(tile, session, board, settle = settleSpec)
    val visible = tileVisible(tile, gone, session, arrangement)
    val handle = rememberEntryHandle(
        card = card,
        container = TileContainer(board, tile, gone, visible, active, arrangement),
        list = list,
        session = session,
        actions = actions,
        // Only a tile in view is picked up, since only one in view has a finger followed on it.
        grip = grip.takeIf { visible },
    )
    // The board places the tile by how its handle lifts it.
    SideEffect { record.handle = handle }
    val swipe = handle.swipe
    val presence = list.departures.presenceOf(tile)
    val hidden = swipe.hidden
    LaunchedEffect(visible, gone, presence, hidden) {
        when {
            // One swiped away has left the screen, and its swipe hides it once what it showed
            // behind it has faded at its last place, the only fade it takes, as the tiles around it
            // close the gap. Deleted, it waits there while undoing can bring it back.
            gone && swipe.acting && presence != Presence.Returning ->
                if (hidden && presence == Presence.Normal) board.forget(record)
            // Brought back by undo, it flies back into its place in its turn, in view at once rather
            // than fading in, as is one still flying off.
            handle.showsAtOnce -> record.show.snap(visible)
            else -> {
                record.show.show(visible, showSpec, growSpec)
                if (gone) board.forget(record)
            }
        }
    }
    val moreLabel = stringResource(R.string.more)
    val previous = stringResource(R.string.card_swap_previous)
    val next = stringResource(R.string.card_swap_next)
    val use = stringResource(R.string.card_use)
    val details = stringResource(R.string.card_details)
    val kind = stringResource(kindLabel(card.kind))
    val touch = handle.touch
    val menu = handle.menu
    // Without a finger to drag or swipe with, the order changes a tile at a time, the card's page
    // opens from an action of its own, and a long press opens the menu alone, as there is no finger
    // to carry the tile.
    val gestures: SemanticsPropertyReceiver.() -> Unit = {
        onLongClick(moreLabel) {
            menu.open()
            true
        }
        customActions = listOfNotNull(
            CustomAccessibilityAction(details) { actions.onOpen(card); true },
            CustomAccessibilityAction(previous) { session.move(tile, -1); true }.takeIf { index > 0 },
            CustomAccessibilityAction(next) { session.move(tile, 1); true }.takeIf { index in 0 until last },
        )
    }
    val activate = touch.unlessBusy { if (visible && !active) actions.onActivate(card) }
    SwipeableEntry(
        handle,
        Modifier.graphicsLayer {
            alpha = record.show.alpha.value
            scaleX = record.show.scale.value
            scaleY = record.show.scale.value
        },
    ) {
        CardTile(
            card = card,
            name = name,
            active = active,
            shape = handle.shape,
            interactions = handle.interactions,
            raised = swipe.raised,
            // While another tile is in hand, a tap does nothing; the card in use stays in use.
            onClick = activate,
            // Its menu, which it opens as it is lifted, closes as it is dragged.
            onLongClick = touch.unlessBusy {
                if (handle.grip?.pickUp(touch) == true) menu.open()
            },
            // A tap on the card in use does nothing, so a screen reader is offered no click there:
            // the list item's own click action is cleared, with the name, the selected state and
            // the other actions set again in its place.
            modifier = if (active) {
                Modifier.clearAndSetSemantics {
                    // The kind the avatar's mark names on every other tile.
                    contentDescription = "$name, $kind"
                    selected = true
                    gestures()
                }
            } else {
                // The tap's action is named for what it does, putting the card in use.
                Modifier.semantics {
                    gestures()
                    onClick(use) { activate(); true }
                }
            },
        )
    }
}

private val ALL_INNER = SegmentCorners(topStart = false, topEnd = false, bottomStart = false, bottomEnd = false)
private val ALL_OUTER = SegmentCorners(topStart = true, topEnd = true, bottomStart = true, bottomEnd = true)

/**
 * A tile among the wallet's, [key], as composed with [arrangement]: [gone] once its card has left
 * the wallet and it is only kept while it leaves, and taking swipes while [visible]. The tiles all
 * lean and round with a pull on any of them, as [TileBoard.relation] relates them, and a tile takes
 * the large corners along the outline of the tiles, and all round while its card is [active], the selected shape of an expressive list
 * item, which the swipe's backdrop then takes too. A tile swiped toward the start leaves with its
 * card deleted, and the tiles keep it in place while what its swipe showed behind it, all that is
 * left of it there, fades out; one swiped toward the end comes back into its place.
 */
private class TileContainer(
    private val board: TileBoard,
    private val key: String,
    gone: Boolean,
    visible: Boolean,
    active: Boolean,
    private val arrangement: TileArrangement,
) : EntryContainer {
    override val corners = when {
        gone -> ALL_INNER
        active -> ALL_OUTER
        else -> arrangement.byKey[key]?.let { arrangement.cornersOf(it) } ?: ALL_INNER
    }
    override val takesSwipes = visible
    override val listed = !gone

    override fun relation(pull: Pull): Relation? = board.relation(pull, key, arrangement)

    override fun takesAway(action: SwipeAction): Boolean = action == SwipeAction.Delete

    override suspend fun onTakenAway(handle: EntryHandle) = handle.swipe.fadeOutBackdrop()
}

/**
 * One card as a tile: its avatar, and its name, which only a name too long for a whole row takes a
 * second line for, standing as tall as [TILE_MIN_HEIGHT] whether on one line or two, in the list
 * item's own padding, colours, press shape and dragged look, which [interactions] give it while it
 * is in hand. While [active], in use, it takes the expressive list
 * item's selected colours. While [raised], held by a finger or flying off, it takes the raised
 * elevation. Its long press, [onLongClick], is the list item's own.
 */
@Composable
private fun CardTile(
    card: Card,
    name: String,
    active: Boolean,
    shape: Shape,
    interactions: MutableInteractionSource,
    raised: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        selected = active,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.heightIn(min = TILE_MIN_HEIGHT),
        interactionSource = interactions,
        verticalAlignment = Alignment.CenterVertically,
        // The tile's own container behind the avatar: the selected one while in use.
        leadingContent = {
            val scheme = MaterialTheme.colorScheme
            CardAvatar(card, backdrop = if (active) scheme.secondaryContainer else scheme.surfaceContainer)
        },
        // The shape follows the tiles' outline, and rounds all round for the card in use, as the
        // container tells, so the selected shape is the same one.
        shapes = ListItemDefaults.shapes(shape = shape, selectedShape = shape),
        colors = segmentColors(),
        elevation = entryElevation(raised),
    ) {
        EntryTitle(name)
    }
}
