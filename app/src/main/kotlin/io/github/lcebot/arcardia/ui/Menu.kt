@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.collection.intListOf
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

internal class MenuEntry(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val destructive: Boolean = false,
    val run: () -> Unit,
)

/**
 * A menu in the grouped expressive style, one group for each of [groups], with a destructive item
 * drawn in the error colour. Picking an item closes the menu. It opens at the element it is placed
 * beside, or, given [at], where a touch went down on that element, as a list item's long press menu
 * opens under the finger.
 */
@Composable
internal fun GroupedMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    groups: List<List<MenuEntry>>,
    at: (() -> Offset)? = null,
) {
    val haptics = rememberHaptics()
    // The touch is read through the latest lambda, so the position, and the popup placed by it, stay
    // the same across recompositions rather than being made anew with each new lambda.
    val touch by rememberUpdatedState(at)
    val anchored = at != null
    val position = remember(anchored) {
        if (!anchored) {
            null
        } else {
            MenuAnchorPosition.Custom(
                xCandidates = {
                    val x = anchorBounds.left + (touch?.invoke()?.x ?: 0f).roundToInt()
                    if (layoutDirection == LayoutDirection.Ltr) intListOf(x, x - menuSize.width) else intListOf(x - menuSize.width, x)
                },
                yCandidates = {
                    val y = anchorBounds.top + (touch?.invoke()?.y ?: 0f).roundToInt()
                    intListOf(y, y - menuSize.height)
                },
            )
        }
    }
    val content: @Composable () -> Unit = {
        groups.forEachIndexed { g, entries ->
            if (g > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
            DropdownMenuGroup(shapes = MenuDefaults.groupShape(g, groups.size)) {
                entries.forEachIndexed { index, entry ->
                    val colors = if (entry.destructive) {
                        MenuDefaults.itemColors(
                            textColor = MaterialTheme.colorScheme.error,
                            leadingIconColor = MaterialTheme.colorScheme.error,
                        )
                    } else {
                        MenuDefaults.itemColors()
                    }
                    DropdownMenuItem(
                        onClick = {
                            haptics.tap()
                            onDismiss()
                            entry.run()
                        },
                        text = { Text(stringResource(entry.label)) },
                        shape = MenuDefaults.itemShape(index, entries.size).shape,
                        leadingIcon = {
                            Icon(painterResource(entry.icon), contentDescription = null, modifier = Modifier.size(MenuDefaults.LeadingIconSize))
                        },
                        colors = colors,
                    )
                }
            }
        }
    }
    if (position == null) {
        MenuPopup(expanded = expanded, onDismissRequest = onDismiss) { content() }
    } else {
        val placed = MenuDefaults.rememberDropdownMenuPopupPositionProvider(position)
        val pinned = remember(placed) { PinnedPosition(placed) }
        SideEffect { pinned.track(expanded) }
        MenuPopup(
            expanded = expanded,
            onDismissRequest = onDismiss,
            popupPositionProvider = pinned,
        ) { content() }
    }
}

/**
 * Keeps a menu opened at a touch where it first opened, until it opens again. The element it opens
 * on may move under it: a tile lifted by the long press follows the finger's small movements, settles
 * back as the finger lifts, and is dragged away as the menu closes. A popup is a window of its own,
 * placed a frame after the page moves, so following the element it would trail and shake.
 */
private class PinnedPosition(private val placed: DropdownMenuPopupPositionProvider) : DropdownMenuPopupPositionProvider {
    // The origin the menu grows from, which the placement worked out with the place it keeps.
    override val transformOrigin: TransformOrigin get() = placed.transformOrigin

    private var pinned: IntOffset? = null
    private var pinnedSize = IntSize.Zero
    private var open = false

    /** A menu opening anew is placed anew; one open, or still closing, keeps its place. */
    fun track(expanded: Boolean) {
        if (expanded && !open) pinned = null
        open = expanded
    }

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        // Placed again only if its own size changes, as it does once its content is first measured.
        pinned?.let { if (popupContentSize == pinnedSize) return it }
        return placed.calculatePosition(anchorBounds, windowSize, layoutDirection, popupContentSize).also {
            pinned = it
            pinnedSize = popupContentSize
        }
    }
}
