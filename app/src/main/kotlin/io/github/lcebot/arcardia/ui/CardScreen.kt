@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.card.Derivatives
import io.github.lcebot.arcardia.card.Presets
import kotlinx.coroutines.launch

/**
 * The floating toolbar with its margin: it is 64dp tall and stands 16dp above the navigation bar,
 * and the last row scrolls 16dp clear of it.
 */
private val TOOLBAR_CLEARANCE = 16.dp + 64.dp + 16.dp

/** Elevation level 3, the floating toolbar's in its tokens. */
private val TOOLBAR_ELEVATION = 6.dp

/**
 * One card: what emulation is doing with it, or the button that puts it in use, then every
 * identifier and number it has or that other systems derive from it. The card itself is the
 * wallet's to show. Identifiers stay masked until revealed; a row copies its value when tapped,
 * masked or not. The card's actions are in a floating toolbar at the bottom, in reach of the thumb
 * and in sight below the rows, with the toggle that reveals the identifiers first.
 */
@Composable
internal fun CardScreen(cardId: String, onBack: () -> Unit, onEdit: () -> Unit, onShowQr: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CardStore.of(context) }
    val wallet by store.wallet.collectAsStateWithLifecycle()
    val current = wallet.card(cardId)
    // Deleted here or elsewhere: the page leaves, and while it slides away it keeps showing the card
    // as it last was rather than going blank. A plain holder is enough, since the wallet's own state
    // already recomposes the page whenever the card changes.
    val last = remember { LastCard() }
    if (current != null) last.card = current
    val card = current ?: last.card
    LaunchedEffect(current == null) { if (current == null) onBack() }
    if (card == null) return

    val haptics = rememberHaptics()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var revealed by rememberSaveable { mutableStateOf(false) }
    var statusOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val copied = stringResource(R.string.card_copied)
    val onCopied: () -> Unit = { scope.launch { snackbar.showLatest(copied) } }
    val line = rememberEmulationLine(card, active = wallet.active == card.id)
    val name = displayName(card)

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            // The bar composes the title twice, large in its expanded row and small once collapsed,
            // and keeps the same height whatever the title. The large one wraps to a second line and
            // the bar grows by that line, so the title keeps its padding above and the subtitle below;
            // the small one keeps to one line. The growth is measured here from the bar's width, so
            // the bar has its height in the same frame as the title.
            BoxWithConstraints {
                val growth = expandedTitleGrowth(name, maxWidth)
                LargeFlexibleTopAppBar(
                    title = {
                        val expanded = LocalTextStyle.current.fontSize > MaterialTheme.typography.titleLarge.fontSize
                        Text(name, maxLines = if (expanded) 2 else 1, overflow = TextOverflow.Ellipsis)
                    },
                    expandedHeight = TopAppBarDefaults.LargeFlexibleAppBarWithSubtitleExpandedHeight + growth,
                    subtitle = { Text(stringResource(kindName(card.kind))) },
                    navigationIcon = {
                        IconButton(onClick = { haptics.tap(); onBack() }, shapes = IconButtonDefaults.shapes()) {
                            Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(direction) + PAGE_SIDE,
                    end = padding.calculateEndPadding(direction) + PAGE_SIDE,
                    top = padding.calculateTopPadding() + PAGE_TOP,
                    bottom = padding.calculateBottomPadding() + TOOLBAR_CLEARANCE,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item("panel") {
                    EmulationPanel(
                        card = card,
                        line = line,
                        onUse = {
                            haptics.confirm()
                            store.setActive(card.id)
                        },
                        onShowStatus = { statusOpen = true },
                    )
                }
                identifiers(card, revealed, context, onCopied)
                numbers(card, revealed, context, onCopied)
            }
            CardToolbar(
                revealed = revealed,
                onReveal = {
                    haptics.toggle(it)
                    revealed = it
                },
                onEdit = onEdit,
                onShowQr = onShowQr,
                // Deleted at once, as the wallet the page goes back to offers to undo it. Undone, the
                // card comes back among the tiles there, and its page stays closed.
                onDelete = {
                    haptics.confirm()
                    store.deleteUndoably(card.id)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = padding.calculateBottomPadding() + 16.dp),
            )
            SnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = padding.calculateBottomPadding() + TOOLBAR_CLEARANCE - 16.dp),
            )
        }
    }

    if (statusOpen) StatusSheet(onDismiss = { statusOpen = false })
}

/** Holds the card the page showed last, outside of any state, for [CardScreen] to show while it leaves. */
private class LastCard {
    var card: Card? = null
}

/**
 * The large flexible bar's expanded row gives its title the bar's width less 24dp: a 12dp title inset
 * and 4dp of padding at the start, 4dp of padding and the empty actions' 4dp at the end.
 */
private val EXPANDED_TITLE_INSET = 24.dp

/**
 * How much taller [title] is in the bar's expanded row than one line of it, measured as that row
 * lays it out in a bar [barWidth] wide: in its display style, in at most two lines, inside the bar's
 * horizontal window insets.
 */
@Composable
private fun expandedTitleGrowth(title: String, barWidth: Dp): Dp {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.displaySmall
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = TopAppBarDefaults.windowInsets
    val sides = insets.getLeft(density, direction) + insets.getRight(density, direction)
    val width = with(density) { (barWidth - EXPANDED_TITLE_INSET).roundToPx() } - sides
    return remember(title, width, style, measurer, density) {
        val layout = measurer.measure(
            title,
            style,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            constraints = Constraints(maxWidth = width.coerceAtLeast(0)),
        )
        with(density) { (layout.getLineBottom(layout.lineCount - 1) - layout.getLineBottom(0)).toDp() }
    }
}

/** The card's actions: the toggle that reveals its identifiers, editing, its QR code and deleting. */
@Composable
private fun CardToolbar(
    revealed: Boolean,
    onReveal: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onShowQr: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
        // The standard toolbar is the surface container colour, the rows' own, so over them only a
        // shadow tells it apart. The toolbar tokens give it elevation level 3, 6dp, which Compose
        // does not read yet and leaves at none.
        expandedShadowElevation = TOOLBAR_ELEVATION,
    ) {
        val label = if (revealed) R.string.card_hide else R.string.card_reveal
        Labeled(label) {
            IconToggleButton(
                checked = revealed,
                onCheckedChange = onReveal,
                shapes = IconButtonDefaults.toggleableShapes(),
                colors = IconButtonDefaults.iconToggleButtonColors(
                    checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                CrossfadeLabel(revealed, label = "reveal-icon") { shown ->
                    Icon(painterResource(if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility), stringResource(label))
                }
            }
        }
        ToolbarButton(R.string.card_edit, R.drawable.ic_edit) { haptics.tap(); onEdit() }
        ToolbarButton(R.string.card_qr_code, R.drawable.ic_qr_code_2) { haptics.tap(); onShowQr() }
        ToolbarButton(R.string.card_delete, R.drawable.ic_delete, onDelete)
    }
}

@Composable
private fun ToolbarButton(@StringRes label: Int, icon: Int, onClick: () -> Unit) {
    Labeled(label) {
        IconButton(onClick = onClick, shapes = IconButtonDefaults.shapes()) {
            Icon(painterResource(icon), stringResource(label))
        }
    }
}

private class Field(@StringRes val label: Int, val value: String, val note: String? = null)

private fun LazyListScope.identifiers(card: Card, revealed: Boolean, context: Context, onCopied: () -> Unit) {
    val dfc = Presets.dfc(card.dfc)
    val dfcNote = when {
        dfc == null -> null
        dfc.vendor == null -> context.getString(R.string.dfc_none)
        else -> dfc.vendor
    }
    fields(
        R.string.section_identifiers,
        listOf(
            Field(R.string.field_idm, card.idm),
            Field(R.string.field_pmm, card.pmm),
            Field(R.string.field_system_code, card.systemCode),
            Field(R.string.field_dfc, card.dfc, dfcNote),
        ),
        revealed,
        context,
        onCopied,
    )
}

private fun LazyListScope.numbers(card: Card, revealed: Boolean, context: Context, onCopied: () -> Unit) {
    val list = listOfNotNull(
        card.accessCode.takeIf { it.isNotEmpty() }?.let { Field(R.string.field_access_code, it) },
        Derivatives.minime(card.idm)?.let { Field(R.string.field_minime, it) },
        Derivatives.zhousensor(card.idm)?.let { Field(R.string.field_zhousensor, it) },
        Derivatives.epass(card.idm)?.let { Field(R.string.field_epass, it) },
    )
    if (list.isNotEmpty()) fields(R.string.section_numbers, list, revealed, context, onCopied)
}

/**
 * A section of values, one row each, with the value under its label, masked until revealed. A note
 * on a value stands at the row's end rather than on the value's line: words in a script with taller
 * lines, as Chinese, would make that line taller than the others and the row with it. A row copies
 * its value when tapped and calls [onCopied] to say so.
 */
private fun LazyListScope.fields(
    @StringRes title: Int,
    list: List<Field>,
    revealed: Boolean,
    context: Context,
    onCopied: () -> Unit,
) {
    item("header-$title") { SectionHeader(stringResource(title)) }
    list.forEachIndexed { index, field ->
        item("field-${field.label}") {
            val haptics = rememberHaptics()
            val label = stringResource(field.label)
            SegmentedListItem(
                onClick = {
                    copy(context, label, field.value)
                    haptics.confirm()
                    onCopied()
                },
                shapes = ListItemDefaults.shapes(shape = segmentShape(index, list.size)),
                colors = segmentColors(),
                contentPadding = LINE_PADDING,
                supportingContent = { MaskedValue(field.value, revealed) },
                trailingContent = field.note?.let { note -> { Text(note, style = MaterialTheme.typography.bodyMedium, maxLines = 1) } },
            ) {
                Text(label)
            }
        }
    }
}

/**
 * How far, as a share of the reveal, the characters of a value start one after another, the first
 * at once and the last this much later, so revealing runs from the first character to the last and
 * hiding from the last to the first.
 */
private const val REVEAL_STAGGER = 0.5f

/**
 * [value] grouped in fours, every character but the last four shown as a bullet until [revealed].
 * Each character sits in a cell one figure wide, so a bullet and the figure it stands for take the
 * same place: the value keeps its width either way, and revealing or hiding crossfades each hidden
 * character in its place, one after another, rather than swapping text of another width. It is one
 * node that draws every glyph itself, so the reveal only redraws it, and the code reads left to right
 * in either layout direction. Screen readers read it as shown.
 */
@Composable
private fun MaskedValue(value: String, revealed: Boolean) {
    val style = MaterialTheme.typography.bodyLarge.monospaced()
    val color = LocalContentColor.current
    val measurer = rememberTextMeasurer()
    val glyphs = remember(value, style, measurer) { Glyphs(measurer, value, style) }
    val progress = animateFloatAsState(if (revealed) 1f else 0f, MaterialTheme.motionScheme.slowEffectsSpec(), label = "reveal")
    val hidden = (value.length - 4).coerceAtLeast(0)
    val spoken = if (revealed) grouped(value) else grouped("•".repeat(hidden) + value.takeLast(4))
    val size = with(LocalDensity.current) { DpSize(glyphs.width.toDp(), glyphs.height.toDp()) }
    Spacer(
        Modifier
            .size(size)
            .clearAndSetSemantics { contentDescription = spoken }
            .drawBehind {
                val reveal = progress.value
                glyphs.chars.forEachIndexed { index, glyph ->
                    val left = glyphs.left(index)
                    if (index < hidden) {
                        // This character's own share of the reveal, starting a little after the one before.
                        val start = REVEAL_STAGGER * index / hidden.coerceAtLeast(1)
                        val share = (reveal * (1f + REVEAL_STAGGER) - start).coerceIn(0f, 1f)
                        if (share < 1f) drawGlyph(glyphs.bullet, left, glyphs.cell, color, 1f - share)
                        if (share > 0f) drawGlyph(glyph, left, glyphs.cell, color, share)
                    } else {
                        drawGlyph(glyph, left, glyphs.cell, color, 1f)
                    }
                }
            },
    )
}

/** The laid out glyphs of a value and of its bullet, and where each of the value's cells starts. */
private class Glyphs(measurer: TextMeasurer, value: String, style: TextStyle) {
    val bullet = measurer.measure("•", style)
    val chars = value.map { measurer.measure(it.toString(), style) }
    private val figure = measurer.measure("0", style)
    val cell = figure.size.width
    val height = figure.size.height

    /** Every group of four after the first starts a space later, a space being one cell in a monospace family. */
    fun left(index: Int) = (index + index / 4) * cell

    val width = if (value.isEmpty()) 0 else left(value.length - 1) + cell
}

private fun DrawScope.drawGlyph(glyph: TextLayoutResult, left: Int, cell: Int, color: Color, alpha: Float) {
    drawText(glyph, color, topLeft = Offset(left + (cell - glyph.size.width) / 2f, 0f), alpha = alpha)
}

/** Long values in groups of four, as card numbers are printed; short ones as they are. */
internal fun grouped(value: String): String = if (value.length <= 4) value else value.chunked(4).joinToString(" ")

/** Copies [value] marked as sensitive, so the system does not show it in its copy preview. */
private fun copy(context: Context, label: String, value: String) {
    val clip = ClipData.newPlainText(label, value)
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}
