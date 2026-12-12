package io.github.lcebot.arcardia.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.rememberTextMeasurer

/**
 * How wide each card's tile is, by its content: its name, the one line it shows, with what the list
 * item adds beside it, by card id. [names] gives each card's name as its tile shows it. Each name is
 * measured once, so a card moved, renamed or added measures only itself again.
 */
@Composable
internal fun rememberTileWidths(names: Map<String, String>, chrome: Int): Map<String, Int> {
    val typography = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    val measured = remember(typography, measurer, chrome) { HashMap<String, Int>() }
    return remember(names, measured) {
        val widths = names.mapValues { (_, name) ->
            measured.getOrPut(name) {
                measurer.measure(name, typography.bodyLarge, maxLines = 1, softWrap = false).size.width + chrome
            }
        }
        // Only what is still shown stays measured.
        measured.keys.retainAll(names.values.toSet())
        widths
    }
}
