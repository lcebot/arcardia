@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import io.github.lcebot.arcardia.R

/**
 * The ways to add a card, behind the floating action button. The menu keeps its own margin from the
 * window's edges, the page's side margin, so it sits over the page rather than in the scaffold's
 * slot for a button, which would add a margin of its own. It is [FabMenu], Material's menu with an
 * exit that shows the items collapsing back into the button. Its items are [MenuEntry]s, as the
 * tiles' menus are.
 */
@Composable
internal fun AddMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onScan: () -> Unit,
    onNewFelica: () -> Unit,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val entries = listOf(
        MenuEntry(R.string.add_scan, R.drawable.ic_contactless, run = onScan),
        MenuEntry(R.string.add_felica, R.drawable.ic_felica, run = onNewFelica),
        MenuEntry(R.string.add_enter, R.drawable.ic_edit_note, run = onEnter),
    )
    val label = stringResource(R.string.add_card)
    val state = stringResource(if (expanded) R.string.add_expanded else R.string.add_collapsed)
    FabMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = {
                    haptics.tap()
                    onExpandedChange(it)
                },
                // Named for the menu it toggles and with the state it is in, as Material's
                // accessibility guidance has the close button, which reads ahead of the items.
                modifier = Modifier.semantics {
                    traversalIndex = -1f
                    contentDescription = label
                    stateDescription = state
                },
            ) {
                val icon by remember { derivedStateOf { if (checkedProgress > 0.5f) R.drawable.ic_close else R.drawable.ic_add } }
                // The icon resizes and recolours with the button as it morphs into the close
                // button, on the same progress, as the toggle's own icon animation has it.
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    modifier = Modifier.animateIcon({ checkedProgress }),
                )
            }
        },
    ) {
        entries.forEach { entry ->
            FabMenuItem(
                onClick = {
                    haptics.tap()
                    onExpandedChange(false)
                    entry.run()
                },
                icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                text = { Text(stringResource(entry.label)) },
            )
        }
    }
}
