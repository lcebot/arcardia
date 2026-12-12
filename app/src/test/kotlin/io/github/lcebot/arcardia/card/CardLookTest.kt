package io.github.lcebot.arcardia.card

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CardLookTest {
    private val gem = CardLook(CardColor.TERTIARY, CardStamp.GEM)

    @Test
    fun picksAgainWhileALookRepeatsANeighbour() {
        // Eleven draws all landing on the one look taken out of eighty would be a one in 10^20 chance.
        repeat(200) { seed -> assertNotEquals(gem, CardLook.pick(listOf(gem), random = Random(seed))) }
    }

    @Test
    fun keepsWhatItIsGiven() {
        repeat(50) { seed ->
            val look = CardLook.pick(listOf(gem), color = CardColor.TERTIARY, random = Random(seed))
            assertEquals(CardColor.TERTIARY, look.color)
            assertNotEquals(CardStamp.GEM, look.stamp)
        }
    }

    @Test
    fun endsWhenEveryLookIsTaken() {
        val all = CardColor.entries.flatMap { color -> CardStamp.entries.map { CardLook(color, it) } }
        CardLook.pick(all, random = Random(0))
    }

    @Test
    fun mendsOnlyTheHalfItCannotRead() {
        assertEquals(gem, CardLook.mend("TERTIARY", "GEM", emptyList()))
        repeat(50) { seed ->
            assertEquals(CardStamp.GEM, CardLook.mend("NOT_A_COLOUR", "GEM", emptyList(), Random(seed)).stamp)
            assertEquals(CardColor.TERTIARY, CardLook.mend("TERTIARY", "NOT_A_SHAPE", emptyList(), Random(seed)).color)
        }
    }
}
