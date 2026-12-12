@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemElevation
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import java.text.BreakIterator

/*
 * The parts of a card's tile that FerryQR's history rows and favorites' tiles share there: its name,
 * its swipe with what it shows behind the tile, its long-press menu, and how far it flies to leave.
 * What a card's tile holds and how the tiles bear on it are in [EntryHandle].
 */

/** A card's [title] on two lines at most, broken anywhere when it has no spaces to break at. */
@Composable
internal fun EntryTitle(title: String) {
    val anywhere = remember(title) { breakAnywhere(title) }
    Text(
        anywhere ?: title,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        // Greedy, so the first line fills before the second starts.
        style = if (anywhere != null) LocalTextStyle.current.copy(lineBreak = LineBreak.Simple) else LocalTextStyle.current,
    )
}

/**
 * What a card's tile does: [onActivate] puts the card in use, [onOpen] opens its page, [onEdit] and
 * [onShowQr] open its editor and its QR code, and [onDelete] deletes it, returning the id of
 * the undo session that holds it deleted, or 0 when none does.
 */
internal class EntryActions(
    val onActivate: (Card) -> Unit,
    val onOpen: (Card) -> Unit,
    val onEdit: (Card) -> Unit,
    val onShowQr: (Card) -> Unit,
    val onDelete: (Card) -> Long,
)

/**
 * The elevation a tile takes while swiped, a list item's dragged elevation, and so how far past the
 * window's edge a tile flying off goes on: as far as the shadow of a raised tile reaches out from
 * it, so no rim of that shadow is left at the edge while what the swipe showed behind it fades.
 */
internal val RAISED_ELEVATION: Dp get() = ListItemDefaults.elevation().draggedElevation

/**
 * The elevation of a tile's list item. While [raised], as its swipe tells [EntrySwipe.raised], it
 * takes [RAISED_ELEVATION], so its shadow keeps it apart from the tiles of the same colour it passes
 * over. A lifted tile takes the dragged elevation, which is the same, so a swipe and a lift never
 * pull it two ways; the list item moves between its elevations on its own spatial motion.
 */
internal fun entryElevation(raised: Boolean): ListItemElevation =
    ListItemDefaults.elevation(elevation = if (raised) RAISED_ELEVATION else 0.dp)

/**
 * How far a tile laid out at [place] travels toward [side], right when positive, to leave [window]:
 * from where it is laid out to the window's edge on that side, which covers the list's margins and
 * any system bar beside the list, and on by [shadow]. A tile that is not laid out has nowhere to fly
 * from, and goes nowhere.
 */
internal fun flyDistance(place: LayoutCoordinates?, side: Float, window: WindowInfo, shadow: Float): Float {
    if (place == null || !place.isAttached) return 0f
    val left = place.positionInWindow().x
    val toEdge = if (side > 0f) window.containerSize.width - left else left + place.size.width
    return toEdge.coerceAtLeast(0f) + shadow
}

/**
 * A tile's long-press menu: whether it is [expanded], and [at] where the latest touch on the tile
 * went down, which the menu reads only as it opens, so a touch, as each scroll starts with, composes
 * nothing again.
 */
@Stable
internal class EntryMenuState {
    var expanded by mutableStateOf(false)
        private set
    var at = Offset.Zero

    fun open() {
        expanded = true
    }

    fun close() {
        expanded = false
    }
}

/** A card's actions in its tile's menu, the ones its page's toolbar has. */
internal fun cardMenu(card: Card, actions: EntryActions): List<List<MenuEntry>> = listOf(
    listOf(
        MenuEntry(R.string.card_edit, R.drawable.ic_edit) { actions.onEdit(card) },
        MenuEntry(R.string.card_qr_code, R.drawable.ic_qr_code_2) { actions.onShowQr(card) },
    ),
    listOf(
        MenuEntry(R.string.card_delete, R.drawable.ic_delete, destructive = true) {
            // The undo session it returns is for a swiped tile to fly back with; a tile deleted from
            // its menu has no swipe to bring back.
            val _ = actions.onDelete(card)
        },
    ),
)

/**
 * A tile that swipes as a notification does, drawn as [handle] gives it, with the tile's own
 * [content]. Behind the content, what the swipe shows takes the tile's shape, leans as far as its
 * magnet leans it, and fades as the swipe's backdrop does; the content moves by the swipe's shift
 * and the tile's lean, on whole pixels. Once its swipe holds it [hidden][EntrySwipe.hidden], the
 * tile keeps its room but is not placed, so it neither shows nor takes a touch, its gestures
 * included. Every touch on the tile is held as the handle's touch, the one operation of the wallet
 * the tile's tap, long press, swipe and pick-up all belong to. The tile's menu opens where the touch
 * went down, while the tile is listed, and closes as the tile is dragged. [modifier] comes before
 * the swipe's gestures and the pick-up after them, so the tile's own gestures see each touch before
 * the swipe does. The tile swipes while [EntryHandle.swipeEnabled]; a swipe the wallet's other
 * operations refuse is refused as its drag starts, as [entrySwipe] weighs it.
 */
@Composable
internal fun SwipeableEntry(handle: EntryHandle, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val swipe = handle.swipe
    val magnet = handle.magnet
    val menu = handle.menu
    Box(
        modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                // Read as it is placed, so hiding and showing the tile places it again without
                // measuring or composing it again.
                layout(placeable.width, placeable.height) { if (!swipe.hidden) placeable.place(0, 0) }
            }
            .trackTouch(handle.touch) { menu.at = it }
            .entrySwipe(swipe, handle.touch, handle.swipeEnabled)
            .cardHold(handle.grip, onDragged = { menu.close() }),
    ) {
        SwipeBackground(
            swipe.direction,
            swipe.armed,
            handle.shape,
            Modifier.matchParentSize().graphicsLayer {
                translationX = onWholePixels(magnet.backdrop.value.value)
                alpha = swipe.backdrop.value
            },
        )
        Box(
            Modifier.graphicsLayer {
                translationX = onWholePixels(swipe.shift.value.value + magnet.lean.value.value)
            },
        ) {
            content()
        }
        val shown = menu.expanded && handle.container.listed
        GroupedMenu(
            expanded = shown,
            onDismiss = { menu.close() },
            groups = cardMenu(handle.card, handle.actions),
            at = { menu.at },
        )
    }
}

/**
 * Shown behind a tile being swiped. Once letting go would act, the icon grows and the colours turn
 * to those of the result: the error colours for deleting, and the primary colours for opening the
 * card's page.
 */
@Composable
private fun SwipeBackground(
    direction: SwipeToDismissBoxValue,
    armed: Boolean,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (armedContainer, armedContent) = when (direction) {
        SwipeToDismissBoxValue.EndToStart -> colors.errorContainer to colors.onErrorContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    val container by animateColorAsState(
        if (armed) armedContainer else colors.surfaceContainerHighest,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "swipe-container",
    )
    val content by animateColorAsState(
        if (armed) armedContent else colors.onSurfaceVariant,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "swipe-icon",
    )
    val scale by animateFloatAsState(
        if (armed) 1.25f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "swipe-scale",
    )
    val (alignment, icon) = when (direction) {
        SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart to R.drawable.ic_info
        SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd to R.drawable.ic_delete
        SwipeToDismissBoxValue.Settled -> null to null
    }
    Box(
        modifier = modifier
            // Drawn rather than clipped: the tile's corners change as its neighbours and magnet round
            // them, which the outline made in drawing follows, while a clip keeps the outline it was
            // first made with and can leave square corners behind the tile.
            .drawBehind {
                if (alignment != null) drawOutline(shape.createOutline(size, layoutDirection, this), container)
            }
            .padding(horizontal = 24.dp),
        contentAlignment = alignment ?: Alignment.Center,
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.scale(scale),
            )
        }
    }
}

/**
 * [text] with a break allowed between neighbouring characters that a line breaker would otherwise
 * keep together, or null when it breaks well as it is. Text without spaces, such as a long name
 * typed as one word, can otherwise break only at the few places a line breaker finds in it, which
 * leaves a short piece alone on the first line and pushes the rest to the second, where it is cut
 * off. The break is allowed only between two characters that are both ASCII or Latin, Greek or
 * Cyrillic letters, since those make up such text. Chinese, Japanese and Korean text breaks between
 * characters already, keeping its rules for punctuation and small kana; Thai, Lao, Khmer and Myanmar
 * break between words found by dictionary; so these, emoji and anything else, along with every place
 * where one meets the characters above, are left to the system's line breaker. Text with spaces
 * breaks between its words and is left alone.
 */
internal fun breakAnywhere(text: String): String? {
    if (text.any { it.isWhitespace() }) return null
    val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
    var inserted = false
    val broken = buildString {
        var start = characters.first()
        var end = characters.next()
        var previousBreakable = false
        while (end != BreakIterator.DONE) {
            val breakable = breaksAnywhere(text, start, end)
            if (previousBreakable && breakable) {
                append(ZERO_WIDTH_SPACE)
                inserted = true
            }
            append(text, start, end)
            previousBreakable = breakable
            start = end
            end = characters.next()
        }
    }
    return broken.takeIf { inserted }
}

/** The scripts whose letters [breakAnywhere] may break between, besides ASCII. */
private val BREAKABLE_SCRIPTS = setOf(
    Character.UnicodeScript.LATIN,
    Character.UnicodeScript.GREEK,
    Character.UnicodeScript.CYRILLIC,
)

/**
 * Whether the character from [start] to [end] of [text], one grapheme cluster, is made only of ASCII,
 * letters of [BREAKABLE_SCRIPTS] and the combining marks on them, so a break beside it does no harm.
 */
private fun breaksAnywhere(text: String, start: Int, end: Int): Boolean =
    text.substring(start, end).codePoints().allMatch { point ->
        val script = Character.UnicodeScript.of(point)
        when {
            point < 0x80 -> true
            Character.getType(point).toByte() in COMBINING_MARKS ->
                script == Character.UnicodeScript.INHERITED || script in BREAKABLE_SCRIPTS
            else -> Character.isLetter(point) && script in BREAKABLE_SCRIPTS
        }
    }

/** The kinds of character that combine with the one before them, as accents do. */
private val COMBINING_MARKS = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK)

private const val ZERO_WIDTH_SPACE = '\u200B'
