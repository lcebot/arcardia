package io.github.lcebot.arcardia.ui

import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.lcebot.arcardia.card.Card
import kotlin.math.abs
import kotlin.math.min

/** The space between two cards as they pass. */
private val FACE_SLIDE_GAP = 12.dp

/** How strongly the faces passed between the two ends of a run are dimmed, as a scrim's share. */
private const val PASSING_DIM = 0.4f

/** The list as the wallet last showed it. */
private class Shown(var order: List<String> = emptyList(), var cards: Map<String, Card> = emptyMap())

/**
 * The face of [active], the card in use, at the top of the wallet, whose stamp turns while
 * [spinning]. Tapping it opens the card's page through [onOpen], once it has settled.
 *
 * Another card put in use moves in along the list, by where the cards stand in [order]: the faces
 * run on a [FaceTrack] of the cards in that order, one from higher up coming down from above as the
 * last goes down and away, one from lower down coming up, and every card between the two passing
 * through on the way. The whole run takes one default spatial spring from the face shown to the face
 * put in use, so a far card makes the faces between race by while the first and the last still
 * leave and arrive slowly. A spring's pace scales with its distance, which would keep the run as
 * long as a swap to the next card, so the track lets a longer run take a little longer and the faces
 * passing can still be told apart. Each face grows in and shrinks away by the fade through scale and
 * fades as it nears and leaves the middle, and the faces between the two ends pass under a scrim. A
 * card with no place to come from fades through. A swap made while the faces run carries on from
 * where they are, at their speed.
 *
 * Nothing clips the faces, and while they move they are drawn in the overlay of [overlay], over the
 * whole page, top bar included, so they pass over the status line, the header, the tiles and the bar
 * whole. A face on its way takes no tap: it passes over the tiles, where a quick second tap meant for
 * a tile would otherwise open the card's page.
 */
@Composable
internal fun ActiveCardFace(
    active: Card,
    order: List<String>,
    cards: Map<String, Card>,
    spinning: Boolean,
    overlay: SharedTransitionScope,
    onOpen: (Card) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val gapPx = with(LocalDensity.current) { FACE_SLIDE_GAP.toPx() }
    val scope = rememberCoroutineScope()
    val track = remember { FaceTrack(active, scope) }
    val shown = remember { Shown() }
    SideEffect {
        shown.order = order
        shown.cards = cards
    }
    // Read before this composition brings [shown] up to date, so a card deleted while in use still
    // has its place, and the card taking over moves from where the face stood.
    val before = remember(active.id) { Shown(shown.order, shown.cards) }
    LaunchedEffect(active.id) {
        track.swapTo(
            target = active,
            orders = listOf(before.order, order),
            resolve = { id -> cards[id] ?: before.cards[id] ?: track.lane.find { it.id == id } },
            spec = motion.defaultSpatialSpec(),
        )
    }

    val moving = track.moving(active.id)
    val inOverlay = with(overlay) {
        // From the frame the new card is set, before its run starts.
        Modifier.renderInSharedTransitionScopeOverlay(renderInOverlay = { moving })
    }
    Box(modifier.then(inOverlay)) {
        // The faces in sight are found before any is composed, so each face's key sits directly in
        // this box. A key inside a branch of its own is matched only by its place, so a face moving
        // from second to first in sight, as the card put in use does when a run down the list ends,
        // would be composed anew and its stamp would start turning over again.
        val lane = track.lane
        val inSight = track.inSight.mapNotNull { index ->
            lane.getOrNull(index)?.let { passing ->
                index to (if (passing.id == active.id) active else cards[passing.id] ?: passing)
            }
        }
        for ((index, card) in inSight) {
            key(card.id) {
                // The cards passed on the way are dimmed, so the eye follows the two ends rather
                // than every face racing by.
                val dim by animateFloatAsState(
                    targetValue = if (card.id != active.id && card.id != track.departed) PASSING_DIM else 0f,
                    animationSpec = motion.fastEffectsSpec(),
                    label = "passing-dim",
                )
                val scrim = MaterialTheme.colorScheme.scrim
                val arrives = index == lane.lastIndex
                CardFace(
                    card,
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val at = track.at.value
                            when (track.passage) {
                                Passage.Slide -> {
                                    val offset = index - at
                                    val away = min(abs(offset), 1f)
                                    translationY = offset * (size.height + gapPx)
                                    scaleX = 1f + (SWAP_SCALE - 1f) * away
                                    alpha = 1f - away
                                }
                                // The face leaving is gone in about half the time, as on the fast
                                // effects spring, so the two are never both seen half drawn over
                                // each other.
                                Passage.Fade -> if (arrives) {
                                    scaleX = SWAP_SCALE + (1f - SWAP_SCALE) * at
                                    alpha = at.coerceIn(0f, 1f)
                                } else {
                                    scaleX = 1f + (SWAP_SCALE - 1f) * at
                                    alpha = (1f - 2f * at).coerceIn(0f, 1f)
                                }
                            }
                            scaleY = scaleX
                        }
                        .drawWithContent {
                            drawContent()
                            if (dim > 0f) drawOutline(CARD_FACE_SHAPE.createOutline(size, layoutDirection, this), scrim, alpha = dim)
                        },
                    spinning = spinning && card.id == active.id,
                    // A face still moving takes no tap and shows no ripple.
                    enabled = !moving,
                    onClick = { onOpen(card) },
                )
            }
        }
    }
}
