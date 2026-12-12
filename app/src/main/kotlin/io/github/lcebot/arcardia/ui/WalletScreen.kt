@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardStore
import io.github.lcebot.arcardia.card.UndoState

/**
 * The floating action button with the margin the menu keeps around it: the menu stands 16dp in
 * from the end and the bottom on its own, the page's side margin, and the button is 56dp tall.
 * The last tiles scroll clear of it, and a snackbar shows above it.
 */
private val FAB_CLEARANCE = 16.dp + 56.dp + 16.dp

private const val ACTIVE_KEY = "active"
private const val STATUS_KEY = "status"
private const val HEADER_KEY = "header"

/**
 * The wallet: the card in use large, with what emulation is doing under it, then every card as a
 * tile. Tapping a tile puts its card in use, a swipe toward the start deletes it, with the chance to
 * undo, and one toward the end opens its page, as does the card in use's face; a long press opens
 * its menu and lifts it, and dragging it then closes the menu and moves it. Cards are added from
 * the floating action button's menu.
 */
@Composable
internal fun WalletScreen(
    onOpenCard: (String) -> Unit,
    onEnterCard: () -> Unit,
    onEditCard: (String) -> Unit,
    onShowQrCard: (String) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { CardStore.of(context) }
    val wallet by store.wallet.collectAsStateWithLifecycle()
    val undo by store.undo.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var statusOpen by rememberSaveable { mutableStateOf(false) }
    var scanOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(menuOpen) { menuOpen = false }

    // Kept above the list, so a tile swiped away while it was the last still flies back once the
    // wallet shows its cards again.
    val magnetic = remember(scope) { MagneticList(scope) }
    val session = remember(scope, haptics, store) { CardDragSession(scope, haptics) { store.arrange(it) } }
    val board = remember(session) { TileBoard(session) }
    // A card added from anywhere while the wallet is shown takes a look unlike the tiles it joins.
    DisposableEffect(board) {
        val neighbours = board::neighboursOfNew
        NewTilePlace.neighbours = neighbours
        onDispose { if (NewTilePlace.neighbours === neighbours) NewTilePlace.neighbours = null }
    }
    val messages = remember { WalletMessages() }

    // The swipes that took cards away wait on the undo session they joined, to fly back or go.
    LaunchedEffect(magnetic, store) { magnetic.departures.follow(store.undo) }
    LaunchedEffect(messages, messages.waiting, undo) {
        messages.present(snackbar, context, undo, onUndo = {
            haptics.tap()
            store.undoDeletes()
        }, onDone = store::deletesDone)
    }

    fun added(card: Card) {
        messages.show(context.getString(R.string.wallet_added, displayName(context.resources, card)))
    }

    // Read only while the wallet is started, so a card added on a page above it is told of as the
    // wallet comes back to the front, where the snackbar is seen.
    val addedElsewhere by AddedElsewhere.card.collectAsStateWithLifecycle()
    LaunchedEffect(addedElsewhere) {
        val id = addedElsewhere ?: return@LaunchedEffect
        AddedElsewhere.take(id)
        store.card(id)?.let(::added)
    }

    val actions = remember(store, haptics, messages, onOpenCard, onEditCard, onShowQrCard) {
        EntryActions(
            onActivate = {
                haptics.step()
                store.setActive(it.id)
            },
            onOpen = {
                haptics.tap()
                onOpenCard(it.id)
            },
            onEdit = { onEditCard(it.id) },
            onShowQr = { onShowQrCard(it.id) },
            // Deleted at once, as the snackbar offers to undo it, so nothing asks first.
            onDelete = {
                haptics.confirm()
                messages.clear()
                store.deleteUndoably(it.id)
            },
        )
    }

    // The menu sits above the whole page, top bar included, so a touch anywhere outside it closes it.
    Box(Modifier.fillMaxSize()) {
        // The card in use's face is drawn in this layout's overlay while it moves, over the whole
        // page and the top bar, and under the menu.
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            val overlay = this
            Scaffold(
                modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                topBar = {
                    LargeFlexibleTopAppBar(
                        title = { Text(stringResource(R.string.app_name)) },
                        actions = { StatusChip(onClick = { statusOpen = true }) },
                        scrollBehavior = scrollBehavior,
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize()) {
                    // The whole page's content changes, so it fades on the slow effects spring.
                    val effects = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = wallet.cards.isEmpty(),
                        transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
                        label = "wallet",
                    ) { empty ->
                        if (empty) {
                            EmptyWallet(Modifier.padding(padding))
                        } else {
                            CardList(
                                cards = wallet.cards,
                                active = wallet.activeCard,
                                padding = padding,
                                board = board,
                                session = session,
                                magnetic = magnetic,
                                actions = actions,
                                overlay = overlay,
                                onShowStatus = { statusOpen = true },
                            )
                        }
                    }
                    SnackbarHost(
                        snackbar,
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = padding.calculateBottomPadding() + FAB_CLEARANCE - 16.dp),
                    )
                }
            }
        }
        if (menuOpen) OutsideTouch { menuOpen = false }
        AddMenu(
            expanded = menuOpen,
            onExpandedChange = { menuOpen = it },
            onScan = { scanOpen = true },
            onNewFelica = {
                val card = store.add(Card.newFelica(store.newLook()))
                haptics.confirm()
                added(card)
            },
            onEnter = onEnterCard,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Bottom)),
        )
    }

    if (statusOpen) StatusSheet(onDismiss = { statusOpen = false })
    if (scanOpen) ScanSheet(onDismiss = { scanOpen = false }, onAdded = ::added)
}

/** What the wallet tells in its snackbar: a message, or the offer to undo deletions. */
@Stable
private class WalletMessages {
    /** A message for the snackbar; each is its own, so the same message shown twice shows again. */
    private class Note(val text: String)

    private var note by mutableStateOf<Note?>(null)

    /** The message waiting to show, which the snackbar is shown again for whenever it changes. */
    val waiting: Any? get() = note

    fun show(text: String) {
        note = Note(text)
    }

    /** A deletion's offer to undo takes the place of a message still to show. */
    fun clear() {
        note = null
    }

    /**
     * Shows the message waiting, or else the offer to undo while [undo] is active, until it is gone.
     * Undoing calls [onUndo]; an offer closed otherwise calls [onDone], which lets the deletions go.
     * A newer message or offer cancels the one showing, which then neither undoes nor lets go, and
     * the offer comes back once a message has gone.
     */
    suspend fun present(snackbar: SnackbarHostState, context: Context, undo: UndoState, onUndo: () -> Unit, onDone: () -> Unit) {
        val shown = note
        if (shown != null) {
            snackbar.showLatest(shown.text)
            note = null
            return
        }
        val count = (undo as? UndoState.Active ?: return).count
        val result = snackbar.showLatest(
            message = if (count == 1) {
                context.getString(R.string.wallet_deleted)
            } else {
                context.resources.getQuantityString(R.plurals.wallet_deleted_count, count, count)
            },
            actionLabel = context.getString(R.string.undo),
            withDismissAction = true,
        )
        if (result == SnackbarResult.ActionPerformed) onUndo() else onDone()
    }
}

@Composable
private fun CardList(
    cards: List<Card>,
    active: Card?,
    padding: PaddingValues,
    board: TileBoard,
    session: CardDragSession,
    magnetic: MagneticList,
    actions: EntryActions,
    overlay: SharedTransitionScope,
    onShowStatus: () -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val resources = LocalResources.current
    val list = rememberLazyListState()
    // A card let go settles on the spring the tiles make way on and the drop zone moves on, a list
    // item's, so all three arrive together.
    val settle by rememberUpdatedState(MaterialTheme.motionScheme.defaultSpatialSpec<Rect>())
    val ids = cards.map { it.id }
    // Read here, so moving a card composes the tiles again in the order it reaches.
    val moved = if (session.engaged) session.order.toList() else null
    val order = moved?.let { syncOrder(it, ids) } ?: ids
    SideEffect { session.shown(order) }
    val byId = remember(cards) { cards.associateBy { it.id } }
    val names = remember(cards, resources) { cards.associate { it.id to displayName(resources, it) } }
    // A card held keeps the items moving as the list scrolls under it and the tiles make way.
    val itemsMove by remember(list, session) { derivedStateOf { !list.isScrollInProgress || session.held != null } }
    val activeLine = active?.let { rememberEmulationLine(it, active = true) }

    // A finger scrolling the list is an operation of the wallet, which the tiles' touches give way to.
    LaunchedEffect(magnetic, list) { magnetic.operations.follow(list.interactionSource) }
    val scrollFree by remember(magnetic) { derivedStateOf { magnetic.operations.mayScroll() } }
    ReorderAutoScroll(list, session, padding.calculateBottomPadding())

    val listPadding = PaddingValues(
        start = padding.calculateStartPadding(direction) + PAGE_SIDE,
        end = padding.calculateEndPadding(direction) + PAGE_SIDE,
        top = padding.calculateTopPadding() + PAGE_TOP,
        bottom = padding.calculateBottomPadding() + FAB_CLEARANCE,
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        // Tiles are as wide as their names, measured before they are laid out, and share out the
        // room between the page's margins.
        val available = constraints.maxWidth - with(density) {
            (listPadding.calculateStartPadding(direction) + listPadding.calculateEndPadding(direction)).roundToPx()
        }
        val widths = rememberTileWidths(names, with(density) { tileChrome(direction).roundToPx() })
        val gap = with(density) { ListItemDefaults.SegmentedGap.roundToPx() }
        val inputs = remember(order, widths, available, gap) { TileInputs(order, widths, available, gap) }
        val arrangement = remember(inputs) { inputs.arrange() }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding,
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            userScrollEnabled = scrollFree,
        ) {
            if (active != null && activeLine != null) {
                item(ACTIVE_KEY) {
                    ActiveCardFace(
                        active = active,
                        order = order,
                        cards = byId,
                        // The stamp turns while the card can be read, and while a reader is at it.
                        spinning = when (activeLine) {
                            EmulationLine.Ready, EmulationLine.Near, EmulationLine.Read, EmulationLine.Refused -> true
                            else -> false
                        },
                        overlay = overlay,
                        onOpen = actions.onOpen,
                        modifier = animateRow(itemsMove).zIndex(FACE_LAYER),
                    )
                }
                item(STATUS_KEY) {
                    EmulationStatus(activeLine, onShowStatus, animateRow(itemsMove).padding(top = SECTION_GAP))
                }
            }
            item(HEADER_KEY) {
                SectionHeader(
                    stringResource(R.string.wallet_cards),
                    animateRow(itemsMove),
                    top = if (active != null) SECTION_GAP else 0.dp,
                )
            }
            item(TILES_KEY) {
                CardTiles(
                    board = board,
                    session = session,
                    settleSpec = { settle },
                    cards = byId,
                    names = names,
                    active = active?.id,
                    inputs = inputs,
                    arrangement = arrangement,
                    list = magnetic,
                    actions = actions,
                    // Above the items around them, so a tile dragged or swiped past the tiles stays
                    // in sight over them, under the card in use's face alone.
                    modifier = animateRow(itemsMove).zIndex(TILES_LAYER),
                )
            }
        }
    }
}

/** The card in use's face is drawn over every other item of the wallet, the tiles included. */
private const val FACE_LAYER = 2f
private const val TILES_LAYER = 1f

@Composable
private fun EmptyWallet(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SECTION_GAP, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(R.drawable.ic_contactless_card),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Text(stringResource(R.string.wallet_empty_title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            stringResource(R.string.wallet_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Closes the open menu on a touch anywhere else, top bar included, and keeps that touch from
 * acting on what it lands on, as a popup menu does: Material's FAB menu leaves closing to the app,
 * which would otherwise keep it open over a page being scrolled and tapped. It draws nothing, since
 * the menu has no scrim.
 */
@Composable
private fun OutsideTouch(onTouch: () -> Unit) {
    val touch by rememberUpdatedState(onTouch)
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    touch()
                    // The rest of the gesture is the catcher's too, so a drag does not scroll the page.
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            },
    )
}
