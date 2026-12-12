@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package io.github.lcebot.arcardia.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardColor
import io.github.lcebot.arcardia.card.CardKind
import io.github.lcebot.arcardia.card.CardLook
import io.github.lcebot.arcardia.card.CardStamp
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.card.Presets

/**
 * Creates a card from typed values, or edits one ([cardId] not null). Every field says what it
 * takes and shows an error once it holds something that is not that; Save is enabled once every
 * field is valid. Leaving with unsaved changes asks first.
 *
 * The page follows FerryQR's: the name is a text field on the page as the text on its create page
 * is, the type, the colour and the stamp are choices in rows of one group as its settings are, and
 * the identifiers are text fields again under their header.
 */
@Composable
internal fun EditCardScreen(cardId: String?, onDone: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CardStore.of(context) }
    val found = remember { cardId?.let(store::card) }
    if (cardId != null && found == null) {
        // The card was deleted before its page opened, as from a back stack restored after it went.
        LaunchedEffect(Unit) { onDone() }
        return
    }
    // A new card's look is picked once and saved with the page, so the page has nothing to save
    // until the user changes something.
    val newLook = if (found == null) rememberSaveable(saver = LOOK_SAVER) { store.newLook() } else null
    val original = remember { found ?: Card.blank(CardKind.AIC, checkNotNull(newLook)) }
    val haptics = rememberHaptics()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val nameField = rememberTextFieldState(original.name)
    val idmField = rememberTextFieldState(original.idm)
    val pmmField = rememberTextFieldState(original.pmm)
    val systemCodeField = rememberTextFieldState(original.systemCode)
    val dfcField = rememberTextFieldState(original.dfc)
    val accessCodeField = rememberTextFieldState(original.accessCode)
    val pmm = pmmField.text.toString()
    val systemCode = systemCodeField.text.toString()
    val accessCode = accessCodeField.text.toString()
    var color by rememberSaveable { mutableStateOf(original.color) }
    var stamp by rememberSaveable { mutableStateOf(original.stamp) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    val kind = Card.kindOf(pmm)
    val draft = original.copy(
        name = nameField.text.toString(),
        idm = idmField.text.toString(),
        pmm = pmm,
        systemCode = systemCode,
        dfc = dfcField.text.toString(),
        accessCode = accessCode,
        color = color,
        stamp = stamp,
    ).normalized()
    val changed = draft != original.normalized()
    val valid = draft.isValid

    fun leave() {
        if (changed) confirmDiscard = true else onDone()
    }

    fun save() {
        if (!valid) {
            haptics.reject()
            return
        }
        haptics.confirm()
        if (cardId == null) AddedElsewhere.post(store.add(draft).id) else store.update(draft)
        onDone()
    }

    BackHandler(changed) { confirmDiscard = true }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(if (cardId == null) R.string.edit_new_title else R.string.edit_title)) },
                navigationIcon = {
                    IconButton(onClick = { haptics.tap(); leave() }, shapes = IconButtonDefaults.shapes()) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.cancel))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        // The scaffold keeps the button above the navigation bar; above the keyboard too, so the
        // card can be saved while a field is still being typed in.
        floatingActionButton = {
            SaveButton(
                enabled = valid,
                onClick = ::save,
                modifier = Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // The scaffold's padding already holds the navigation bar, which the keyboard's
                // inset includes as well.
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = PAGE_SIDE, end = PAGE_SIDE, top = PAGE_TOP, bottom = SAVE_CLEARANCE),
        ) {
            OutlinedTextField(
                state = nameField,
                label = { Text(stringResource(R.string.field_name)) },
                placeholder = { Text(displayName(draft.copy(name = ""))) },
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(SECTION_TOP))
            ChoiceRow(R.string.edit_type, segmentShape(0, 3)) {
                KindChoice(kind) { picked ->
                    haptics.step()
                    val other = Card.blank(if (picked == CardKind.AIC) CardKind.FELICA else CardKind.AIC, original.look)
                    val defaults = Card.blank(picked, original.look)
                    pmmField.setTextAndPlaceCursorAtEnd(defaults.pmm)
                    if (systemCode.isEmpty() || systemCode.equals(other.systemCode, ignoreCase = true)) {
                        systemCodeField.setTextAndPlaceCursorAtEnd(defaults.systemCode)
                    }
                }
                // A PMm no reader knows has no type to describe, which its field says, so the note
                // goes; while it goes it keeps describing the type it last did.
                var described by remember { mutableStateOf(kind ?: CardKind.AIC) }
                LaunchedEffect(kind) { if (kind != null) described = kind }
                AnimatedVisibility(
                    visible = kind != null,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(MaterialTheme.motionScheme.slowEffectsSpec()),
                    exit = shrinkVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    CrossfadeLabel(described, alignment = Alignment.TopStart, label = "type-note") { shown ->
                        Text(stringResource(if (shown == CardKind.FELICA) R.string.edit_type_felica_note else R.string.edit_type_aic_note))
                    }
                }
            }
            Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
            ChoiceRow(R.string.edit_color, segmentShape(1, 3)) {
                ColorChoice(color) {
                    haptics.step()
                    color = it
                }
            }
            Spacer(Modifier.height(ListItemDefaults.SegmentedGap))
            ChoiceRow(R.string.edit_stamp, segmentShape(2, 3)) {
                StampChoice(stamp, color) {
                    haptics.step()
                    stamp = it
                }
            }

            SectionHeader(stringResource(R.string.section_identifiers))
            val motion = MaterialTheme.motionScheme
            Column(verticalArrangement = Arrangement.spacedBy(SECTION_GAP)) {
                // Only a card being made up gets a random IDm: on a card that exists, above all a physical
                // card that is lost, it would replace the one number the readers know it by.
                HexField(
                    R.string.field_idm, idmField, 16,
                    hint = R.string.edit_idm_hint,
                    trailing = if (cardId != null) null else {
                        {
                            IconButton(
                                onClick = {
                                    haptics.tap()
                                    idmField.setTextAndPlaceCursorAtEnd(Card.randomFelicaIdm())
                                },
                                shapes = IconButtonDefaults.shapes(),
                            ) {
                                Icon(painterResource(R.drawable.ic_restart_alt), stringResource(R.string.edit_random_idm))
                            }
                        }
                    },
                )
                // An Amusement IC card's system code is fixed, so only other cards show the field. Its
                // gap above goes with it, which keeps the spacing even while it folds away.
                Column {
                    HexField(
                        R.string.field_pmm, pmmField, 16,
                        hint = R.string.edit_pmm_hint,
                        error = if (pmm.length == 16 && kind == null) R.string.edit_pmm_unknown else null,
                    )
                    AnimatedVisibility(
                        visible = kind != CardKind.AIC,
                        enter = expandVertically(motion.defaultSpatialSpec()) + fadeIn(motion.slowEffectsSpec()),
                        exit = shrinkVertically(motion.defaultSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        Box(Modifier.padding(top = SECTION_GAP)) {
                            HexField(
                                R.string.field_system_code, systemCodeField, 4,
                                hint = R.string.edit_system_code_hint,
                                presets = Presets.SYSTEM_CODES.map { it.value to context.getString(kindLabel(it.kind)) },
                            )
                        }
                    }
                }
                HexField(
                    R.string.field_dfc, dfcField, 4,
                    hint = R.string.edit_dfc_hint,
                    presets = Presets.DFCS.map { it.value to (it.vendor ?: context.getString(R.string.dfc_none)) },
                )
                // An Amusement IC card holds its access code; Mobile FeliCa's is the one a game gave its
                // IDm, kept here to be looked up.
                val invalid = accessCode.isNotEmpty() && !Card.isValidAccessCode(accessCode)
                OutlinedTextField(
                    state = accessCodeField,
                    inputTransformation = remember { keepOnly(20) { it in '0'..'9' } },
                    label = { Text(stringResource(R.string.field_access_code)) },
                    supportingText = {
                        val hint = if (kind == CardKind.FELICA) R.string.edit_access_code_felica_hint else R.string.edit_access_code_hint
                        CrossfadeLabel(hint, alignment = Alignment.TopStart, label = "access-code-hint") { Text(stringResource(it)) }
                    },
                    isError = invalid,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = MaterialTheme.typography.bodyLarge.monospaced(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (confirmDiscard) {
        TonedAlertDialog(
            onDismissRequest = { confirmDiscard = false },
            icon = R.drawable.ic_warning,
            title = stringResource(R.string.discard_title),
            body = stringResource(R.string.discard_body),
            confirmButton = {
                TextButton(onClick = { haptics.tap(); confirmDiscard = false; onDone() }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { haptics.tap(); confirmDiscard = false }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.keep_editing))
                }
            },
        )
    }
}

/**
 * Keeps the characters [keep] accepts, at most [max] of them, with hex letters in upper case. Each
 * character is changed in place, so the cursor stays where it was typed.
 */
private fun keepOnly(max: Int, keep: (Char) -> Boolean) = InputTransformation {
    var i = 0
    while (i < length) {
        val c = charAt(i)
        when {
            c in 'a'..'f' && keep(c.uppercaseChar()) -> {
                replace(i, i + 1, c.uppercaseChar().toString())
                i++
            }
            keep(c) -> i++
            else -> replace(i, i + 1, "")
        }
    }
    if (length > max) replace(max, length, "")
}

/** The save button with the margin the scaffold keeps around it, which the last field scrolls clear of. */
private val SAVE_CLEARANCE = 16.dp + 56.dp + 16.dp

/**
 * Saving, the page's one action, as its floating action button. A FAB has no disabled state of
 * its own, so until every field is valid it takes the disabled colours and a tap only buzzes, as
 * save does then; those colours are laid onto the page first, since fading from a translucent
 * colour would pass through a lighter one and the button's shadow would show through it. Its
 * label shows in a tooltip on long press.
 */
@Composable
private fun SaveButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val disabledContainer = scheme.onSurface.copy(alpha = 0.12f).compositeOver(scheme.surface)
    val disabledContent = scheme.onSurface.copy(alpha = 0.38f).compositeOver(disabledContainer)
    val container by animateColorAsState(if (enabled) scheme.primaryContainer else disabledContainer, effects, label = "save-container")
    val content by animateColorAsState(if (enabled) scheme.onPrimaryContainer else disabledContent, effects, label = "save-content")
    Labeled(R.string.save) {
        FloatingActionButton(
            onClick = onClick,
            modifier = modifier.semantics { if (!enabled) disabled() },
            containerColor = container,
            contentColor = content,
        ) {
            Icon(painterResource(R.drawable.ic_check), stringResource(R.string.save))
        }
    }
}

/**
 * A row of a choice, as FerryQR's setting rows hold theirs: the choice's name as the headline, and
 * under it the control and anything that explains it, each 12dp below what is above it.
 */
@Composable
private fun ChoiceRow(@StringRes title: Int, shape: Shape, content: @Composable ColumnScope.() -> Unit) {
    SegmentedListItem(
        shapes = ListItemDefaults.shapes(shape = shape),
        colors = segmentColors(),
        contentPadding = ROW_PADDING,
        supportingContent = {
            Column(
                modifier = Modifier.padding(top = SECTION_GAP),
                verticalArrangement = Arrangement.spacedBy(SECTION_GAP),
                content = content,
            )
        },
    ) {
        Text(stringResource(title))
    }
}

private val HEX_DIGIT: (Char) -> Boolean = { it in '0'..'9' || it in 'A'..'F' }

/**
 * A field of [length] hex digits. Typing keeps only hex digits, in upper case, up to the length.
 * [presets] offer well-known values in a menu, each with what it stands for.
 */
@Composable
private fun HexField(
    @StringRes label: Int,
    state: TextFieldState,
    length: Int,
    @StringRes hint: Int,
    @StringRes error: Int? = null,
    presets: List<Pair<String, String>> = emptyList(),
    trailing: (@Composable () -> Unit)? = null,
) {
    val haptics = rememberHaptics()
    val presetsLabel = stringResource(R.string.edit_presets)
    var menuOpen by remember { mutableStateOf(false) }
    val value = state.text
    val incomplete = value.isNotEmpty() && value.length != length
    val shownError = error ?: if (incomplete) hint else null
    // Presets make the field an editable exposed dropdown: typing stays the field's, and the icon at
    // its end opens the values, anchored under the field.
    ExposedDropdownMenuBox(
        expanded = menuOpen,
        onExpandedChange = { open ->
            if (open) haptics.tap()
            menuOpen = open
        },
    ) {
        val trailingIcon: (@Composable () -> Unit)? = when {
            trailing != null -> trailing
            presets.isNotEmpty() -> {
                {
                    ExposedDropdownMenuDefaults.TrailingIcon(
                        expanded = menuOpen,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable)
                            .semantics { contentDescription = presetsLabel },
                    )
                }
            }
            else -> null
        }
        OutlinedTextField(
            state = state,
            inputTransformation = remember(length) { keepOnly(length, HEX_DIGIT) },
            label = { Text(stringResource(label)) },
            supportingText = {
                CrossfadeLabel(shownError ?: hint, alignment = Alignment.TopStart, label = "hex-hint") { Text(stringResource(it)) }
            },
            isError = shownError != null,
            lineLimits = TextFieldLineLimits.SingleLine,
            trailingIcon = trailingIcon,
            textStyle = MaterialTheme.typography.bodyLarge.monospaced(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
            // The field anchors the menu and keeps the focus, but a tap on it only places the cursor.
            modifier = Modifier
                .fillMaxWidth()
                .then(if (presets.isEmpty()) Modifier else Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable, enabled = false)),
        )
        if (presets.isNotEmpty()) {
            // The menu is drawn as one standalone group of the expressive menus, its items shaped as
            // the group's.
            ExposedDropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = MenuDefaults.standaloneGroupShape,
                containerColor = MenuDefaults.groupStandardContainerColor,
            ) {
                presets.forEachIndexed { index, (preset, meaning) ->
                    DropdownMenuItem(
                        onClick = {
                            haptics.step()
                            menuOpen = false
                            state.setTextAndPlaceCursorAtEnd(preset)
                        },
                        text = { Text("$preset  $meaning") },
                        shape = MenuDefaults.itemShape(index, presets.size).shape,
                    )
                }
            }
        }
    }
}

/** Amusement IC card or Mobile FeliCa, as a connected button group; neither is chosen for an unknown PMm. */
@Composable
private fun KindChoice(selected: CardKind?, onSelect: (CardKind) -> Unit) {
    val options = listOf(CardKind.AIC, CardKind.FELICA)
    Row(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { if (it) onSelect(option) },
                shapes = if (index == 0) ButtonGroupDefaults.connectedLeadingButtonShapes() else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                // A step above the row, on whose colour the default container would vanish.
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
            ) {
                Text(stringResource(kindLabel(option)))
            }
        }
    }
}

/**
 * The card colours as swatches drawn in the card's own colours, the chosen one with a check. Five to
 * a row puts the scheme's colours on the first and the fixed hues on the second.
 */
@Composable
private fun ColorChoice(selected: CardColor, onSelect: (CardColor) -> Unit) {
    SwatchRow(COLORS_PER_ROW) {
        CardColor.entries.forEach { option ->
            val (container, content) = cardColors(option)
            Swatch(option == selected, CircleShape, container, content, stringResource(colorName(option))) { onSelect(option) }
        }
    }
}

/**
 * The stamps as swatches in their own outlines, filled with the colour chosen above so the row
 * previews the avatar, the chosen one with a check. Four to a row gives two even rows.
 */
@Composable
private fun StampChoice(selected: CardStamp, color: CardColor, onSelect: (CardStamp) -> Unit) {
    val (container, content) = cardColors(color)
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val fill by animateColorAsState(container, effects, label = "stamp-container")
    val ink by animateColorAsState(content, effects, label = "stamp-content")
    SwatchRow(STAMPS_PER_ROW) {
        CardStamp.entries.forEach { option ->
            Swatch(option == selected, stampShape(option), fill, ink, stringResource(stampName(option))) { onSelect(option) }
        }
    }
}

/**
 * A group of swatches to choose one from, [perRow] to a row, spread across the row so the first and
 * last swatches keep to its padding.
 */
@Composable
private fun SwatchRow(perRow: Int, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        maxItemsInEachRow = perRow,
        content = content,
    )
}

/**
 * One choice as a swatch of [shape] in [container], read out as [description]. Chosen, it is ringed
 * and checked; both fade in, the check growing as it does, and fade out from the swatch left, as
 * Material's selection controls mark their choice.
 */
@Composable
private fun Swatch(
    selected: Boolean,
    shape: Shape,
    container: Color,
    content: Color,
    description: String,
    onClick: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val ring = MaterialTheme.colorScheme.onSurface
    val outline by animateColorAsState(
        if (selected) ring else ring.copy(alpha = 0f),
        motion.fastEffectsSpec(),
        label = "swatch-ring",
    )
    // The selectable surface clips its ripple to the swatch's shape, which a modifier before it would not.
    Surface(
        selected = selected,
        onClick = onClick,
        shape = shape,
        color = container,
        contentColor = content,
        border = BorderStroke(2.dp, outline),
        modifier = Modifier
            .size(48.dp)
            .semantics {
                role = Role.RadioButton
                contentDescription = description
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            AnimatedVisibility(
                visible = selected,
                enter = fadeIn(motion.fastEffectsSpec()) + scaleIn(motion.fastSpatialSpec()),
                exit = fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastSpatialSpec()),
            ) {
                Icon(painterResource(R.drawable.ic_check), contentDescription = null)
            }
        }
    }
}

private fun stampName(stamp: CardStamp): Int = when (stamp) {
    CardStamp.COOKIE -> R.string.stamp_cookie
    CardStamp.PENTAGON -> R.string.stamp_pentagon
    CardStamp.GEM -> R.string.stamp_gem
    CardStamp.CLOVER -> R.string.stamp_clover
    CardStamp.ARCH -> R.string.stamp_arch
    CardStamp.BURST -> R.string.stamp_burst
    CardStamp.SUNNY -> R.string.stamp_sunny
    CardStamp.OVAL -> R.string.stamp_oval
}

private fun colorName(color: CardColor): Int = when (color) {
    CardColor.PRIMARY -> R.string.color_primary
    CardColor.SECONDARY -> R.string.color_secondary
    CardColor.TERTIARY -> R.string.color_tertiary
    CardColor.BOLD -> R.string.color_bold
    CardColor.INVERSE -> R.string.color_inverse
    CardColor.AMBER -> R.string.color_amber
    CardColor.GREEN -> R.string.color_green
    CardColor.TEAL -> R.string.color_teal
    CardColor.BLUE -> R.string.color_blue
    CardColor.VIOLET -> R.string.color_violet
}

private const val COLORS_PER_ROW = 5

/** A look kept in saved state by its colour's and its shape's names. */
private val LOOK_SAVER = listSaver<CardLook, String>(
    save = { listOf(it.color.name, it.stamp.name) },
    restore = { CardLook(CardColor.valueOf(it[0]), CardStamp.valueOf(it[1])) },
)
private const val STAMPS_PER_ROW = 4
