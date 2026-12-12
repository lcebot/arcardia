package io.github.lcebot.arcardia.card

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardTest {
    @Test
    fun readsTheKindFromTheIcType() {
        assertEquals(CardKind.AIC, Card.kindOf(Card.AIC_PMM))
        assertEquals(CardKind.FELICA, Card.kindOf(Card.FELICA_PMM))
        assertEquals(CardKind.AIC, Card.kindOf("0020000000000000"))
        assertEquals(CardKind.FELICA, Card.kindOf("0006000000000000"))
        assertNull(Card.kindOf("0001000000000000"))
        assertNull(Card.kindOf("00F10000000143"))
        assertNull(Card.kindOf("00F100000001430G"))
    }

    @Test
    fun fixesTheSystemCodeOfAmusementIcCards() {
        val felica = Card(idm = "012E001122334455", pmm = Card.FELICA_PMM, systemCode = "4abc", color = CardColor.PRIMARY, stamp = CardStamp.COOKIE)
        assertEquals("4ABC", felica.normalized().systemCode)
        assertEquals("88B4", felica.copy(pmm = Card.AIC_PMM).normalized().systemCode)
    }

    @Test
    fun validatesEveryField() {
        val card = Card(
            idm = "012E001122334455",
            pmm = Card.AIC_PMM,
            systemCode = "88B4",
            accessCode = "01234567890123456789",
            color = CardColor.PRIMARY,
            stamp = CardStamp.COOKIE,
        )
        assertTrue(card.isValid)
        assertFalse(card.copy(idm = "012E00112233445").isValid)
        assertFalse(card.copy(pmm = "0001000000000000").isValid)
        assertFalse(card.copy(systemCode = "88B").isValid)
        assertFalse(card.copy(dfc = "XX00").isValid)
        assertFalse(card.copy(accessCode = "0123456789012345678A").isValid)
        assertTrue(card.copy(accessCode = "").isValid)
    }

    @Test
    fun makesValidFelicaCards() {
        val card = Card.newFelica(CardLook(CardColor.TERTIARY, CardStamp.GEM))
        assertTrue(card.isValid)
        assertEquals(CardKind.FELICA, card.kind)
        assertTrue(card.idm.startsWith("012E"))
    }

    @Test
    fun normalizesToUpperCase() {
        val card = Card(name = "  Main ", idm = "012e00112233445a", pmm = "00f1000000014300", systemCode = "88b4", dfc = "007a", color = CardColor.PRIMARY, stamp = CardStamp.COOKIE)
        val n = card.normalized()
        assertEquals("Main", n.name)
        assertEquals("012E00112233445A", n.idm)
        assertEquals("00F1000000014300", n.pmm)
        assertEquals("88B4", n.systemCode)
        assertEquals("007A", n.dfc)
    }
}
