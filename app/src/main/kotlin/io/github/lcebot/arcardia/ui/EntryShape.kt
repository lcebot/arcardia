package io.github.lcebot.arcardia.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.lerp

/**
 * Which corners of a tile are corners of the tiles' outline, and so take the large corner, where the
 * others take the small one.
 */
internal class SegmentCorners(val topStart: Boolean, val topEnd: Boolean, val bottomStart: Boolean, val bottomEnd: Boolean)

/**
 * The shape of a tile with [corners] large, each corner following as it becomes or stops being one
 * on the fast spatial motion the list item morphs its own shape on, and rounding further toward the
 * large corner as far as [magnet] rounds it while a tile nearby is swiped. It is one rounded shape
 * for as long as its tile is composed, whose corners are read as its outline is made: the list item
 * morphs between its shapes only when given rounded corners, and starts its morph over whenever it
 * is given a different shape.
 */
@Composable
internal fun rememberSegmentShape(corners: SegmentCorners, magnet: Magnet? = null): Shape {
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val topStartCorner = segmentCorner(corners.topStart, magnet?.topStart, spec, "segment-top-start")
    val topEndCorner = segmentCorner(corners.topEnd, magnet?.topEnd, spec, "segment-top-end")
    val bottomEndCorner = segmentCorner(corners.bottomEnd, magnet?.bottomEnd, spec, "segment-bottom-end")
    val bottomStartCorner = segmentCorner(corners.bottomStart, magnet?.bottomStart, spec, "segment-bottom-start")
    return remember(topStartCorner, topEndCorner, bottomEndCorner, bottomStartCorner) {
        RoundedCornerShape(topStartCorner, topEndCorner, bottomEndCorner, bottomStartCorner)
    }
}

/** A corner as large as [size] has it when the outline is made, so the shape follows it without being made again. */
private class StateCorner(private val size: State<Dp>) : CornerSize {
    override fun toPx(shapeSize: Size, density: Density): Float = with(density) { size.value.toPx() }
}

/** One corner of [rememberSegmentShape]: large while [outer], and at least as round as [rounding] has it. */
@Composable
private fun segmentCorner(
    outer: Boolean,
    rounding: SpringFollower<Float, AnimationVector1D>?,
    spec: AnimationSpec<Dp>,
    label: String,
): CornerSize {
    val base = animateDpAsState(if (outer) OUTER_CORNER else INNER_CORNER, spec, label = label)
    val round = rounding?.let { rememberRounding(it) }
    return remember(base, round) {
        StateCorner(derivedStateOf { maxOf(base.value, lerp(INNER_CORNER, OUTER_CORNER, round?.value ?: 0f)) })
    }
}
