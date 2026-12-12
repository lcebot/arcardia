@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import android.content.Intent
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.emulation.Headline
import io.github.lcebot.arcardia.emulation.Readiness
import io.github.lcebot.arcardia.emulation.Verdict
import io.github.lcebot.arcardia.module.Module
import io.github.lcebot.arcardia.module.ModulePhase

/**
 * The readiness the chip and the sheet show, the same that decides emulation. Emulation asks the
 * module again as each page resumes, so neither asks on its own.
 */
@Composable
private fun rememberReadiness(): Readiness = Emulation.readiness.collectAsStateWithLifecycle().value

@StringRes
private fun Headline.label(): Int = when (this) {
    Headline.NO_FELICA_EMULATION -> R.string.status_chip_no_felica_emulation
    Headline.NFC_OFF -> R.string.status_chip_nfc_off
    Headline.CHECKING -> R.string.status_chip_checking
    Headline.NO_MODULE -> R.string.status_chip_no_module
    Headline.OUT_OF_SCOPE -> R.string.status_chip_out_of_scope
    Headline.RESTART -> R.string.status_chip_restart
    Headline.OLD_CONTROLLER -> R.string.status_chip_old_controller
    Headline.READY -> R.string.status_chip_active
}

/** The chip's dot: grey while the module is still being checked, which settles within a moment. */
@Composable
private fun Verdict.color(): Color = when (this) {
    Verdict.CHECKING -> MaterialTheme.colorScheme.outline
    else -> iconColor()
}

/**
 * A row's icon in the sheet. A row still waiting on the module asks for attention as a warning does,
 * so each row's icon is either fine or needs a look, in one of two colours.
 */
@Composable
private fun Verdict.iconColor(): Color = when (this) {
    Verdict.GOOD -> MaterialTheme.colorScheme.primary
    Verdict.CHECKING, Verdict.ATTENTION -> MaterialTheme.colorScheme.tertiary
    Verdict.PROBLEM -> MaterialTheme.colorScheme.error
}

@DrawableRes
private fun Verdict.icon(): Int = when (this) {
    Verdict.CHECKING -> R.drawable.ic_info
    Verdict.GOOD -> R.drawable.ic_check_circle
    Verdict.ATTENTION -> R.drawable.ic_warning
    Verdict.PROBLEM -> R.drawable.ic_error
}

/**
 * The state of NFC and the module at a glance, in the top bar: a dot in the colour of the verdict
 * and a word or two. Tapping it opens the details. The dot changes colour and the label crossfades
 * as the chip springs to the new label's width; at the bar's end, it grows and shrinks at its start.
 * The chip's arrangement keeps 8dp after the label for a trailing icon it has none of, so the padding
 * at its end is 4dp less than at its start, which leaves 12dp of outline on either side of what it
 * shows.
 */
@Composable
internal fun StatusChip(onClick: () -> Unit) {
    val haptics = rememberHaptics()
    val headline = rememberReadiness().headline
    val label = headline.label()
    val verdict = headline.verdict
    val dot by animateColorAsState(verdict.color(), MaterialTheme.motionScheme.fastEffectsSpec(), label = "status-dot")
    AssistChip(
        onClick = {
            haptics.tap()
            onClick()
        },
        label = { StatusLabel(stringResource(label)) },
        leadingIcon = { Box(Modifier.size(8.dp).clip(CircleShape).background(dot)) },
        colors = AssistChipDefaults.assistChipColors(labelColor = MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(start = 12.dp, end = 4.dp),
        // The bar keeps 4dp at its end, and an action icon sits a further 12dp in, inside its 48dp
        // button: 12dp more puts the chip's outline on the same 16dp line as the icons and the page.
        modifier = Modifier.padding(end = 12.dp),
    )
}

/**
 * The chip's label on one line, in a box as wide as the label it is turning to, springing there from
 * the width it had. The chip sizes itself from its content's intrinsic width, and a box that is
 * resizing reports the width it has reached, so a label sized by its own content would wrap inside
 * a chip that has not caught up. Here the box gives the width outright and lets the label run past
 * it unbounded, cut at its edge while it grows or shrinks.
 */
@Composable
private fun StatusLabel(text: String) {
    val style = LocalTextStyle.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val target = remember(text, style, measurer, density) {
        with(density) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width.toDp() }
    }
    val width by animateDpAsState(target, MaterialTheme.motionScheme.fastSpatialSpec(), label = "status-width")
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = text,
        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) using null },
        contentAlignment = Alignment.CenterStart,
        label = "status-label",
        modifier = Modifier
            .width(width)
            .clipToBounds()
            .wrapContentWidth(Alignment.Start, unbounded = true),
    ) { shown ->
        Text(shown, maxLines = 1, softWrap = false)
    }
}

/**
 * The details behind the chip: one row each for NFC, card emulation, the module and the PMm, each
 * with what is wrong and, where the app can help, the way to fix it. A sheet rather than a page,
 * since it is something to glance at and dismiss. It opens in full, so every row is in view at
 * once; a row's icon and details crossfade as its state changes, and the row resizes with them.
 */
@Composable
internal fun StatusSheet(onDismiss: () -> Unit) {
    val readiness = rememberReadiness()
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val closer = rememberSheetCloser(onDismiss)
    ModalSheet(closer) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = PAGE_SIDE, end = PAGE_SIDE, bottom = PAGE_BOTTOM),
        ) {
            Text(
                stringResource(R.string.status_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = LIST_TEXT_INSET, end = LIST_TEXT_INSET, bottom = SECTION_GAP),
            )
            val rows = statusRows(readiness)
            rows.forEachIndexed { index, row ->
                if (index > 0) Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
                val action = row.action
                SegmentedListItem(
                    shapes = ListItemDefaults.shapes(shape = segmentShape(index, rows.size)),
                    colors = segmentColors(),
                    contentPadding = ROW_PADDING,
                    verticalAlignment = Alignment.CenterVertically,
                    leadingContent = {
                        CrossfadeLabel(row.verdict, label = "status-icon") { verdict ->
                            Icon(painterResource(verdict.icon()), contentDescription = null, tint = verdict.iconColor())
                        }
                    },
                    trailingContent = if (action == null) null else {
                        {
                            // In the colour of the row's icon, so the fix reads as part of what it fixes.
                            val fixColor by animateColorAsState(row.verdict.iconColor(), MaterialTheme.motionScheme.fastEffectsSpec(), label = "status-fix")
                            TextButton(
                                colors = ButtonDefaults.textButtonColors(contentColor = fixColor),
                                onClick = {
                                    haptics.tap()
                                    when (action) {
                                        R.string.action_nfc_settings -> context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                                        R.string.action_add_scope -> Module.requestScope { added ->
                                            if (added) haptics.confirm() else haptics.reject()
                                        }
                                    }
                                },
                                shapes = ButtonDefaults.shapes(),
                            ) {
                                Text(stringResource(action))
                            }
                        }
                    },
                    supportingContent = {
                        CrossfadeLabel(row.detail, alignment = Alignment.TopStart, label = "status-detail") { Text(it) }
                    },
                ) {
                    Text(stringResource(row.title))
                }
            }
            if (readiness.module.pixel) {
                SectionNote(
                    stringResource(R.string.status_pixel_note),
                    Modifier.padding(start = LIST_TEXT_INSET, end = LIST_TEXT_INSET, top = SECTION_GAP),
                )
            }
        }
    }
}

private class StatusRow(@StringRes val title: Int, val verdict: Verdict, val detail: String, @StringRes val action: Int? = null)

@Composable
private fun statusRows(s: Readiness): List<StatusRow> {
    val nfc = when (s.nfcOn) {
        null -> StatusRow(R.string.status_nfc, s.nfc, stringResource(R.string.status_nfc_checking))
        true -> StatusRow(R.string.status_nfc, s.nfc, stringResource(R.string.status_nfc_on))
        false -> StatusRow(R.string.status_nfc, s.nfc, stringResource(R.string.status_nfc_off), R.string.action_nfc_settings)
    }
    val felicaEmulation = if (s.felicaEmulation) {
        StatusRow(R.string.status_felica_emulation, Verdict.GOOD, stringResource(R.string.status_felica_emulation_supported))
    } else {
        StatusRow(R.string.status_felica_emulation, Verdict.PROBLEM, stringResource(R.string.status_felica_emulation_unsupported))
    }
    // The framework's name and version under the verdict, for telling LSPosed builds apart.
    val framework = s.module.framework?.let { "\n" + it }.orEmpty()
    val phase = s.module.phase
    val moduleDetail = when (phase) {
        ModulePhase.Unknown -> R.string.status_module_checking
        ModulePhase.Inactive -> R.string.status_module_not_detected
        ModulePhase.OutOfScope -> R.string.status_module_out_of_scope
        ModulePhase.Enabled -> R.string.status_module_restart
        ModulePhase.Outdated -> R.string.status_module_outdated
        ModulePhase.Loaded -> R.string.status_module_loaded
    }
    val shownFramework = if (phase == ModulePhase.Unknown || phase == ModulePhase.Inactive) "" else framework
    val module = StatusRow(
        R.string.status_module,
        s.moduleVerdict,
        stringResource(moduleDetail) + shownFramework,
        if (phase == ModulePhase.OutOfScope) R.string.action_add_scope else null,
    )
    val substituted = s.reports.substitutedPmm
    val pmmDetail = when {
        !s.hooked -> stringResource(R.string.status_pmm_needs_module)
        s.reports.oldController -> stringResource(R.string.status_pmm_old_controller)
        substituted != null -> stringResource(R.string.status_pmm_substituted, grouped(substituted))
        else -> stringResource(R.string.status_pmm_ready)
    }
    val pmm = StatusRow(R.string.status_pmm, s.pmmVerdict, pmmDetail)
    return listOf(nfc, felicaEmulation, module, pmm)
}
