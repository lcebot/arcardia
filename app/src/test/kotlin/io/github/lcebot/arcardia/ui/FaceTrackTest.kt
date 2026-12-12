package io.github.lcebot.arcardia.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FaceTrackTest {
    private val before = listOf("a", "b", "c", "d")
    private val now = listOf("b", "c", "d")

    @Test
    fun runsAlongTheFirstOrderHoldingBoth() {
        val lane = assertNotNull(planLane("a", "d", listOf(before, now)) { it })
        assertEquals(before, lane.ids)
        assertEquals(0, lane.start)
        assertEquals(3, lane.end)
    }

    @Test
    fun fallsBackToTheLaterOrder() {
        val lane = assertNotNull(planLane("b", "d", listOf(listOf("x", "d"), now)) { it })
        assertEquals(now, lane.ids)
        assertEquals(0 to 2, lane.start to lane.end)
    }

    @Test
    fun countsPlacesAmongTheCardsItCanStillGive() {
        val lane = assertNotNull(planLane("a", "d", listOf(before)) { it.takeIf { id -> id != "b" } })
        assertEquals(listOf("a", "c", "d"), lane.ids)
        assertEquals(2, lane.end)
    }

    @Test
    fun hasNoLaneWithoutAnOrderHoldingBoth() {
        assertNull(planLane("a", "x", listOf(before, now)) { it })
        assertNull(planLane("a", "d", listOf(before)) { it.takeIf { id -> id != "a" } })
    }

    @Test
    fun cutsOffOnlyTheFarSideOfTheEnd() {
        assertEquals(0..3, laneSpan(end = 3, position = 0f, lastIndex = 5))
        // A run taking over that turns back still shows the cards past where it began.
        assertEquals(1..5, laneSpan(end = 1, position = 3.4f, lastIndex = 5))
    }
}
