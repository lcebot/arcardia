package io.github.lcebot.arcardia.card

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardLinkTest {
    private val card = Card(
        name = "Main AIC",
        idm = "012E0011223344AA",
        pmm = Card.AIC_PMM,
        systemCode = "88B4",
        dfc = "0078",
        accessCode = "50123456789012345678",
        color = CardColor.TERTIARY,
        stamp = CardStamp.GEM,
    )

    @Test
    fun carriesEveryValueButTheId() {
        val link = CardLink.encode(card)
        assertTrue(link.startsWith("arcardia://card/1/"))
        val back = assertNotNull(decode(link))
        assertNotEquals(card.id, back.id)
        assertEquals(card, back.copy(id = card.id))
    }

    @Test
    fun staysShortEnoughForAQrCode() {
        val long = card.copy(name = "A name of thirty characters ab")
        assertTrue(CardLink.encode(long).length < 300)
    }

    @Test
    fun hidesTheValues() {
        val link = CardLink.encode(card)
        assertTrue(card.idm !in link && card.accessCode !in link)
        assertNotEquals(link, CardLink.encode(card), "every code has its own nonce")
    }

    @Test
    fun refusesAlteredOrForeignLinks() {
        val link = CardLink.encode(card)
        // A character inside the payload: every one of its six bits is data, unlike the last one's.
        val at = "arcardia://card/1/".length + 30
        val altered = link.substring(0, at) + (if (link[at] == 'A') 'B' else 'A') + link.substring(at + 1)
        assertNull(decode(altered))
        assertNull(decode(link.dropLast(4)))
        assertNull(decode("arcardia://card/1/"))
        assertNull(decode("arcardia://card/1/not*base64"))
        assertNull(decode("arcardia://card/2/" + link.substringAfterLast('/')))
        assertNull(decode("https://example.com/"))
    }

    private fun decode(link: String) = CardLink.decode(link, emptyList())
}
