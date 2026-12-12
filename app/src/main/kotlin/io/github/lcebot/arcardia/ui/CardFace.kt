@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package io.github.lcebot.arcardia.ui

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lcebot.arcardia.R
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardColor
import io.github.lcebot.arcardia.card.CardKind
import io.github.lcebot.arcardia.card.CardStamp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Width over height of an ID-1 card, the size of every Amusement IC card. */
private const val ID1_RATIO = 85.6f / 53.98f

/** The avatar's side, a list item's leading avatar, as FerryQR's rows have it. */
internal val CARD_AVATAR = 40.dp

internal val CARD_FACE_SHAPE = RoundedCornerShape(24.dp)

/** How far, in CIE L*, the face's shade moves the container at its far end. */
private const val FACE_SHADE = 8f

/** The decorative shape's side, as a share of the face's height. */
private const val FACE_SHAPE_SIZE = 0.95f

/** How far the decorative shape reaches past the face's top end corner, as a share of its side. */
private const val FACE_SHAPE_REACH = 0.35f

/** The decorative shape's ink: the content colour, faint enough to sit behind text. */
private const val FACE_SHAPE_ALPHA = 0.08f

/**
 * How fast the face's stamp turns while it spins, a turn in 20 seconds. Only about a quarter of the
 * stamp shows inside the face's corner, so a slower turn would hardly read as moving.
 */
private const val STAMP_DEGREES_PER_SECOND = 360f / 20f

/** The container and content colours a card is drawn in, roles of the current scheme. */
@Composable
internal fun cardColors(color: CardColor): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    return when (color) {
        CardColor.PRIMARY -> scheme.primaryContainer to scheme.onPrimaryContainer
        CardColor.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
        CardColor.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        CardColor.BOLD -> scheme.primary to scheme.onPrimary
        CardColor.INVERSE -> scheme.inverseSurface to scheme.inverseOnSurface
        CardColor.AMBER -> hue(dark, 0xFFE8C799, 0xFF291E0A, 0xFF59431E, 0xFFF4E6D5)
        CardColor.GREEN -> hue(dark, 0xFFB4D6A6, 0xFF162311, 0xFF324E29, 0xFFE0ECDA)
        CardColor.TEAL -> hue(dark, 0xFF81DBDD, 0xFF002425, 0xFF024F51, 0xFFD1EEEE)
        CardColor.BLUE -> hue(dark, 0xFF9AD2FE, 0xFF062232, 0xFF004C6D, 0xFFD9EAFA)
        CardColor.VIOLET -> hue(dark, 0xFFDBC2F4, 0xFF251C2E, 0xFF513F66, 0xFFEEE5F7)
    }
}

/**
 * A fixed hue's container and content colours for the theme. The hues sit at CIE LCh 80, 135, 200,
 * 255 and 310, clear of the reds that mean an error. Containers share one lightness and chroma (L*
 * 82 and C* 28 in light, L* 30 and C* 26 in dark, less where sRGB has no such colour), so no hue
 * outweighs another; that lightness keeps each container apart from the surfaces it sits on, much
 * as the scheme's own containers are, and the content colours keep text above 7:1 against them.
 */
private fun hue(dark: Boolean, light: Long, onLight: Long, dim: Long, onDim: Long): Pair<Color, Color> =
    if (dark) Color(dim) to Color(onDim) else Color(light) to Color(onLight)

/**
 * A card's name, or one made from its kind and the last digits of its number when it has none: an
 * Amusement IC card goes by its access code where it has one, and Mobile FeliCa by its IDm.
 */
internal fun displayName(resources: Resources, card: Card): String = card.name.ifBlank {
    val digits = cardNumber(card).takeLast(4)
    when {
        digits.length < 4 -> resources.getString(R.string.card_name_unnamed)
        card.kind == CardKind.AIC -> resources.getString(R.string.card_name_aic, digits)
        // A card of no known type is still a FeliCa card, known by its IDm.
        else -> resources.getString(R.string.card_name_felica, digits)
    }
}

@Composable
internal fun displayName(card: Card): String = displayName(LocalResources.current, card)

/** The number a card is known by: the Access Code printed on an Amusement IC card, or else the IDm. */
private fun cardNumber(card: Card): String =
    if (card.kind == CardKind.AIC && card.accessCode.isNotEmpty()) card.accessCode else card.idm

/** A kind's short name, as lists and the card show it. */
@StringRes
internal fun kindLabel(kind: CardKind?): Int = when (kind) {
    CardKind.AIC -> R.string.kind_aic
    CardKind.FELICA -> R.string.kind_felica
    null -> R.string.kind_unknown
}

/** A kind's full name, where it is named once and in full. */
@StringRes
internal fun kindName(kind: CardKind?): Int = when (kind) {
    CardKind.AIC -> R.string.kind_aic_full
    CardKind.FELICA -> R.string.kind_felica_full
    null -> R.string.kind_unknown
}

/** A kind's mark, outlined in the colour it is drawn on: the Amusement IC mark, or the FeliCa mark for Mobile FeliCa. */
@DrawableRes
internal fun kindMark(kind: CardKind?): Int = when (kind) {
    CardKind.FELICA -> R.drawable.ic_felica
    else -> R.drawable.ic_aic
}

/*
 * The marks as measured by build/tools/mark_metrics.py, in fractions of their viewport. The FeliCa
 * mark is an outline whose convex hull is 0.774 of the side, centred at (0.536, 0.518); the Amusement
 * IC mark is solid and fills its viewport, its hull 0.963 of the side, centred.
 */
private const val FELICA_MARK_HULL = 0.774f
private const val AIC_MARK_HULL = 0.963f
private const val FELICA_MARK_CENTRE_X = 0.536f
private const val FELICA_MARK_CENTRE_Y = 0.518f

/**
 * The mark of [kind] in a square of [size], drawn so the two marks look the same size, their convex
 * hulls alike, and each sits where it looks centred, its hull's centroid on the square's centre. The
 * FeliCa mark fills the square as it is; the Amusement IC mark, solid to its edges, is drawn smaller.
 */
@Composable
internal fun KindMark(kind: CardKind?, size: Dp, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val felica = kind == CardKind.FELICA
    val drawn = if (felica) size else size * (FELICA_MARK_HULL / AIC_MARK_HULL)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(kindMark(kind)),
            contentDescription,
            // Absolute, as the marks are not mirrored in a right to left layout.
            modifier = Modifier
                .size(drawn)
                .absoluteOffset(
                    x = if (felica) drawn * (0.5f - FELICA_MARK_CENTRE_X) else 0.dp,
                    y = if (felica) drawn * (0.5f - FELICA_MARK_CENTRE_Y) else 0.dp,
                ),
        )
    }
}

/**
 * The card as a card: its name at the top, its kind and the last digits of its number at the
 * bottom, as a printed card shows only part of its number, and the mark of its kind at the bottom
 * end, where a card carries its brand. Under them the container is shaded as if lit from the top
 * left, and the card's stamp, one of the expressive shapes, rises faintly out of the top end corner,
 * so two cards of one colour still look apart. While [spinning], the stamp turns slowly; when it
 * stops, it rests at the angle it reached and turns on from there the next time. The colours follow
 * a change on the effects motion.
 */
@Composable
internal fun CardFace(
    card: Card,
    modifier: Modifier = Modifier,
    spinning: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val (targetContainer, targetContent) = cardColors(card.color)
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(targetContainer, effects, label = "card-container")
    val content by animateColorAsState(targetContent, effects, label = "card-content")
    val shape = CARD_FACE_SHAPE
    val shade = remember(container, content) { faceShade(container, content) }
    val turn = rememberStampTurn(spinning)
    val body: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().drawBehind { drawRect(shade) }) {
            FaceShape(card.stamp, content) { turn.floatValue }
            Box(Modifier.fillMaxSize().padding(20.dp)) {
                // A step above the emphasized title, so the name leads the face over the kind label
                // and the number, as a card's printed name stands out from the rest.
                Text(
                    displayName(card),
                    style = MaterialTheme.typography.titleLargeEmphasized.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Column(
                    Modifier.align(Alignment.BottomStart).padding(end = 64.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(stringResource(kindLabel(card.kind)), style = MaterialTheme.typography.labelLarge)
                    val number = cardNumber(card)
                    if (number.length >= 4) {
                        Text(
                            "•••• " + number.takeLast(4),
                            style = MaterialTheme.typography.titleLarge.monospaced(),
                            maxLines = 1,
                        )
                    }
                }
                KindMark(card.kind, 48.dp, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
    val sized = modifier.aspectRatio(ID1_RATIO)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = sized,
            enabled = enabled,
            shape = shape,
            color = container,
            contentColor = content,
            content = body,
        )
    } else {
        Surface(modifier = sized, shape = shape, color = container, contentColor = content, content = body)
    }
}

/** How far apart, in CIE Lab, an avatar's colour and its backdrop must be for it to read as a shape. */
private const val AVATAR_MIN_DISTANCE = 12f

/** The distance between [a] and [b] in CIE Lab, roughly how different they look. */
private fun labDistance(a: Color, b: Color): Float {
    val p = a.convert(ColorSpaces.CieLab)
    val q = b.convert(ColorSpaces.CieLab)
    return sqrt((p.red - q.red).pow(2) + (p.green - q.green).pow(2) + (p.blue - q.blue).pow(2))
}

/**
 * The face's shade: the container at one corner and, at the other, the container moved [FACE_SHADE]
 * of CIE L* away from the content, so the shade only ever adds to the contrast of the text. A light
 * container brightens toward the top left and a dark one darkens toward the bottom right, both as if
 * lit from above. Only the lightness moves, in Lab, so the hue holds.
 */
private fun faceShade(container: Color, content: Color): Brush {
    val lab = container.convert(ColorSpaces.CieLab)
    val lighter = lab.red >= content.convert(ColorSpaces.CieLab).red
    val moved = (lab.red + if (lighter) FACE_SHADE else -FACE_SHADE).coerceIn(0f, 100f)
    val far = Color(moved, lab.green, lab.blue, container.alpha, ColorSpaces.CieLab).convert(ColorSpaces.Srgb)
    return Brush.linearGradient(if (lighter) listOf(far, container) else listOf(container, far))
}

/**
 * The outline of [stamp], one of the expressive shapes. Their outlines tell apart at an avatar's size
 * as well as on the face: a puffy square, a pentagon, a gem, a clover with its leaves up and down and
 * to the sides, an arch, a burst, a wavy circle and a tilted oval. None has sharp points, which keeps
 * it a backdrop on the face and a calm outline for the avatar. Each stands as Material draws it, save
 * the clover, turned an eighth so its leaves do not sit where the puffy square has its corners; an
 * arch or a pentagon turned at random would read as crooked rather than as another shape. Each is
 * balanced as [balancedStamps] tells.
 */
internal fun stampShape(stamp: CardStamp): Shape = STAMP_SHAPES[stamp.ordinal]

private val STAMP_SHAPES: List<Shape> by lazy { balancedStamps(CardStamp.entries.map(::stampPolygon)) }

/** The expressive shape of [stamp], and the turn it is drawn at. */
private fun stampPolygon(stamp: CardStamp): Pair<RoundedPolygon, Int> = when (stamp) {
    CardStamp.COOKIE -> MaterialShapes.Cookie4Sided to 0
    CardStamp.PENTAGON -> MaterialShapes.Pentagon to 0
    CardStamp.GEM -> MaterialShapes.Gem to 0
    CardStamp.CLOVER -> MaterialShapes.Clover4Leaf to 45
    CardStamp.ARCH -> MaterialShapes.Arch to 0
    CardStamp.BURST -> MaterialShapes.SoftBurst to 0
    CardStamp.SUNNY -> MaterialShapes.Sunny to 0
    CardStamp.OVAL -> MaterialShapes.Oval to 0
}

/** Points sampled along each cubic of a stamp's outline to measure it. */
private const val STAMP_SAMPLES = 32

/**
 * The stamps drawn so they look alike in size and sit where they look centred, rather than as their
 * bounds place them: each turned shape is moved so its centroid is the centre of its box, which is
 * where an avatar's mark goes and what a turning stamp turns about, and scaled to the median area of
 * the shapes fitted that way, the larger ones shrinking to it and none growing past its box.
 */
private fun balancedStamps(stamps: List<Pair<RoundedPolygon, Int>>): List<Shape> {
    val outlines = stamps.map { (polygon, turn) -> turnedCubics(polygon, turn) }
    val measured = outlines.map(::measureOutline)
    val fitted = measured.map { it.fit * it.fit * it.area }.sorted()
    val target = fitted[fitted.size / 2]
    return outlines.zip(measured) { cubics, m ->
        val scale = min(sqrt(target / m.area), m.fit)
        StampShape(FloatArray(cubics.size) { i -> (cubics[i] - if (i % 2 == 0) m.centreX else m.centreY) * scale + 0.5f })
    }
}

/** The cubics of [polygon], in its unit box, turned by [turn] degrees about the box's centre: eight values each, anchor, two controls, anchor. */
private fun turnedCubics(polygon: RoundedPolygon, turn: Int): FloatArray {
    val angle = Math.toRadians(turn.toDouble())
    val cos = cos(angle).toFloat()
    val sin = sin(angle).toFloat()
    val cubics = polygon.cubics
    val out = FloatArray(cubics.size * 8)
    cubics.forEachIndexed { i, cubic ->
        val points = floatArrayOf(
            cubic.anchor0X, cubic.anchor0Y, cubic.control0X, cubic.control0Y,
            cubic.control1X, cubic.control1Y, cubic.anchor1X, cubic.anchor1Y,
        )
        for (j in 0 until 4) {
            val x = points[2 * j] - 0.5f
            val y = points[2 * j + 1] - 0.5f
            out[i * 8 + 2 * j] = x * cos - y * sin + 0.5f
            out[i * 8 + 2 * j + 1] = x * sin + y * cos + 0.5f
        }
    }
    return out
}

/** A stamp's area and centroid in its unit box, and [fit], the scale that keeps it in the box about that centroid. */
private class OutlineMeasure(val area: Float, val centreX: Float, val centreY: Float, val fit: Float)

private fun measureOutline(cubics: FloatArray): OutlineMeasure {
    val xs = ArrayList<Float>()
    val ys = ArrayList<Float>()
    for (i in cubics.indices step 8) {
        for (step in 0 until STAMP_SAMPLES) {
            val t = step / STAMP_SAMPLES.toFloat()
            val u = 1 - t
            val a = u * u * u
            val b = 3 * u * u * t
            val c = 3 * u * t * t
            val d = t * t * t
            xs += a * cubics[i] + b * cubics[i + 2] + c * cubics[i + 4] + d * cubics[i + 6]
            ys += a * cubics[i + 1] + b * cubics[i + 3] + c * cubics[i + 5] + d * cubics[i + 7]
        }
    }
    var twiceArea = 0f
    var sumX = 0f
    var sumY = 0f
    for (k in xs.indices) {
        val n = (k + 1) % xs.size
        val cross = xs[k] * ys[n] - xs[n] * ys[k]
        twiceArea += cross
        sumX += (xs[k] + xs[n]) * cross
        sumY += (ys[k] + ys[n]) * cross
    }
    val centreX = sumX / (3 * twiceArea)
    val centreY = sumY / (3 * twiceArea)
    var reach = 0f
    for (k in xs.indices) reach = maxOf(reach, abs(xs[k] - centreX), abs(ys[k] - centreY))
    return OutlineMeasure(abs(twiceArea) / 2, centreX, centreY, 0.5f / reach)
}

/** A stamp's outline from its cubics in a unit box, stretched to the size it is drawn at. */
private class StampShape(private val cubics: FloatArray) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val path = Path()
        path.moveTo(cubics[0] * w, cubics[1] * h)
        for (i in cubics.indices step 8) {
            path.cubicTo(cubics[i + 2] * w, cubics[i + 3] * h, cubics[i + 4] * w, cubics[i + 5] * h, cubics[i + 6] * w, cubics[i + 7] * h)
        }
        path.close()
        return Outline.Generic(path)
    }
}

/**
 * The face stamp's angle in degrees, advancing while [spinning]. The pace eases up to full speed and
 * back down to still on the slow effects spring rather than starting and stopping dead, so a state
 * that leaves ready for a moment only slows the stamp a little. It runs on frames only while the stamp moves and its
 * page is resumed, so a face out of sight or behind another app costs no frames, and it keeps its
 * angle when it stops. It follows the system's animation scale, which slows it, and stays still
 * when animations are off.
 */
@Composable
private fun rememberStampTurn(spinning: Boolean): FloatState {
    val angle = remember { mutableFloatStateOf(0f) }
    val pace = remember { Animatable(0f) }
    val ease = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    LaunchedEffect(spinning) { pace.animateTo(if (spinning) 1f else 0f, ease) }
    val moving by remember { derivedStateOf { pace.targetValue > 0f || pace.value > 0f } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(moving, lifecycle) {
        if (!moving) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withFrameNanos { it }
            while (true) {
                // Read every frame, as the scale changes while the app is open.
                val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
                if (scale == 0f) break
                val now = withFrameNanos { it }
                val seconds = (now - last) / 1_000_000_000f
                angle.floatValue = (angle.floatValue + seconds * STAMP_DEGREES_PER_SECOND * pace.value / scale) % 360f
                last = now
            }
        }
    }
    return angle
}

/**
 * The card's stamp, large and faint at the top end corner of the face, whose own clip cuts it off.
 * It turns by [turn] about its centre, read in the layer alone so turning only redraws it; it turns
 * the other way in a right to left layout, as the stamp's corner is mirrored there.
 */
@Composable
private fun BoxScope.FaceShape(stamp: CardStamp, ink: Color, turn: () -> Float) {
    val shape = stampShape(stamp)
    val outward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    Box(
        Modifier
            .align(Alignment.TopEnd)
            .fillMaxHeight(FACE_SHAPE_SIZE)
            .aspectRatio(1f, matchHeightConstraintsFirst = true)
            .graphicsLayer {
                translationX = size.width * FACE_SHAPE_REACH * outward
                translationY = -size.height * FACE_SHAPE_REACH
                rotationZ = turn() * outward
            }
            .drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), ink.copy(alpha = FACE_SHAPE_ALPHA)) },
    )
}

/**
 * A card at list-row size, for the leading slot of a row: the mark of its kind on its colour, in the
 * shape of its stamp, over [backdrop], the colour of what holds it. The mark is the only sign of the
 * kind in the row, so it names the kind for screen readers.
 */
@Composable
internal fun CardAvatar(card: Card, backdrop: Color, modifier: Modifier = Modifier) {
    val (own, ownContent) = cardColors(card.color)
    // On a backdrop of nearly its own colour, as a secondary card on the selected tile, the avatar
    // would show as a bare mark; it swaps its two colours there instead.
    val swapped = labDistance(own, backdrop) < AVATAR_MIN_DISTANCE
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val container by animateColorAsState(if (swapped) ownContent else own, effects, label = "avatar-container")
    val content by animateColorAsState(if (swapped) own else ownContent, effects, label = "avatar-content")
    Surface(
        modifier = modifier.size(CARD_AVATAR),
        // The card's stamp as its outline, so a row and the face it opens to share one shape.
        shape = stampShape(card.stamp),
        color = container,
        contentColor = content,
    ) {
        Box(contentAlignment = Alignment.Center) {
            KindMark(card.kind, 24.dp, contentDescription = stringResource(kindLabel(card.kind)))
        }
    }
}
