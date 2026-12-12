package io.github.lcebot.arcardia.felica

import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardColor
import io.github.lcebot.arcardia.card.CardStamp
import io.github.lcebot.arcardia.card.Spad0
import io.github.lcebot.arcardia.card.hexToBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiteSResponderTest {
    private val card = Card(
        idm = "012E0011223344AA",
        pmm = Card.AIC_PMM,
        systemCode = "88B4",
        dfc = "0078",
        accessCode = "50123456789012345678",
        color = CardColor.PRIMARY,
        stamp = CardStamp.COOKIE,
    )
    private val idm = card.idm.hexToBytes()

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun read(vararg params: Int) = FelicaFrames.frame(FelicaFrames.READ, idm, bytes(*params))

    private fun write(block: Int, data: ByteArray, service: Int = 0x09) =
        FelicaFrames.frame(FelicaFrames.WRITE, idm, bytes(1, service, 0, 1, 0x80, block) + data)

    private fun data(reply: ByteArray, index: Int = 0) = reply.copyOfRange(13 + 16 * index, 29 + 16 * index)

    private fun status(reply: ByteArray) = (reply[10].toInt() and 0xFF) to (reply[11].toInt() and 0xFF)

    @Test
    fun readsTheIdBlockWithBothElementForms() {
        val responder = LiteSResponder(card)
        for (frame in listOf(read(1, 0x0B, 0, 1, 0x80, 0x82), read(1, 0x0B, 0, 1, 0x00, 0x82, 0x00))) {
            val reply = responder.respond(frame)!!
            assertEquals(29, reply.size)
            assertEquals(29, reply[0].toInt())
            assertEquals(0x07, reply[1].toInt())
            assertContentEquals(idm, reply.copyOfRange(2, 10))
            assertEquals(0 to 0, status(reply))
            assertEquals(1, reply[12].toInt())
            assertContentEquals(idm + "0078".hexToBytes() + ByteArray(6), data(reply))
        }
    }

    @Test
    fun servesTheAccessCodeAndTheIdentifiers() {
        val reply = LiteSResponder(card).respond(read(1, 0x0B, 0, 3, 0x80, 0x00, 0x80, 0x83, 0x80, 0x85))!!
        assertEquals(13 + 48, reply.size)
        assertEquals(card.accessCode, Spad0.decryptAccessCode(data(reply, 0)).second)
        assertContentEquals(idm + card.pmm.hexToBytes(), data(reply, 1))
        assertContentEquals("88B4".hexToBytes() + ByteArray(14), data(reply, 2))
    }

    @Test
    fun reportsAReadOnce() {
        val responder = LiteSResponder(card)
        responder.respond(FelicaFrames.frame(FelicaFrames.REQUEST_RESPONSE, idm, ByteArray(0)))
        assertFalse(responder.takeServed())
        responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x00))
        assertTrue(responder.takeServed())
        assertFalse(responder.takeServed())
    }

    @Test
    fun answersErrorsWithStatusFlags() {
        val responder = LiteSResponder(card)
        fun error(frame: ByteArray): Pair<Int, Int> {
            val reply = responder.respond(frame)!!
            assertEquals(12, reply.size)
            return status(reply)
        }
        assertEquals(1 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, error(read(1, 0x0B, 0, 1, 0x80, 0x50)))
        assertEquals(1 to LiteSResponder.ILLEGAL_SERVICE_CODE, error(read(1, 0x8B, 0x10, 1, 0x80, 0x00)))
        assertEquals(0xFF to LiteSResponder.ILLEGAL_BLOCK_COUNT, error(read(1, 0x0B, 0, 0)))
        assertEquals(0xFF to LiteSResponder.ILLEGAL_BLOCK_COUNT, error(read(1, 0x0B, 0, 5, 0x80, 0, 0x80, 1, 0x80, 2, 0x80, 3, 0x80, 4)))
        assertEquals(1 to LiteSResponder.ILLEGAL_BLOCK_LIST, error(read(1, 0x0B, 0, 1, 0x81, 0x00)))
        assertEquals(1 to LiteSResponder.ILLEGAL_ACCESS_MODE, error(read(1, 0x0B, 0, 1, 0x90, 0x00)))
        assertEquals(0xFF to LiteSResponder.ILLEGAL_SERVICE_COUNT, error(read(0, 1, 0x80, 0x00)))
        assertEquals(0xFF to LiteSResponder.ILLEGAL_SERVICE_COUNT, error(read(2, 0x0B, 0, 0x09, 0, 1, 0x80, 0x00)))
    }

    @Test
    fun marksTheFirstElementAtFault() {
        val responder = LiteSResponder(card)
        val reply = responder.respond(read(1, 0x0B, 0, 3, 0x80, 0x82, 0x80, 0x50, 0x80, 0x51))!!
        assertEquals(12, reply.size)
        assertEquals(0x02 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, status(reply))
        val fourth = responder.respond(read(1, 0x0B, 0, 4, 0x80, 0, 0x80, 5, 0x80, 6, 0x00, 0x03, 0x01))!!
        assertEquals(0x08 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, status(fourth))
    }

    @Test
    fun staysSilentForAnotherIdm() {
        val responder = LiteSResponder(card)
        val other = idm.copyOf().also { it[7] = (it[7] + 1).toByte() }
        assertNull(responder.respond(FelicaFrames.frame(FelicaFrames.READ, other, bytes(1, 0x0B, 0, 1, 0x80, 0x82))))
        assertNull(responder.respond(FelicaFrames.frame(FelicaFrames.REQUEST_RESPONSE, other, ByteArray(0))))
    }

    /** A write with MAC: [block] with [data], then MAC_A with a MAC the card cannot check. */
    private fun withMac(block: Int, data: ByteArray, second: Int = LiteS.MAC_A) =
        FelicaFrames.frame(FelicaFrames.WRITE, idm, bytes(1, 0x09, 0, 2, 0x80, block, 0x80, second) + data + ByteArray(16) { 0x5A })

    /** Writes RC, which a write with MAC needs first, as a reader authenticating does. */
    private fun challenge(responder: LiteSResponder) =
        assertEquals(0 to 0, status(responder.respond(write(LiteS.RC, ByteArray(16) { 7 }))!!))

    private fun authenticate(responder: LiteSResponder) {
        challenge(responder)
        assertEquals(0 to 0, status(responder.respond(withMac(LiteS.STATE, ByteArray(16).also { it[0] = 1 }))!!))
    }

    @Test
    fun readsUnusedBytesAsZeros() {
        val responder = LiteSResponder(card)
        val ones = ByteArray(16) { 0xFF.toByte() }
        challenge(responder)
        assertEquals(0 to 0, status(responder.respond(withMac(LiteS.CKV, ones))!!))
        assertContentEquals(bytes(0xFF, 0xFF) + ByteArray(14), data(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.CKV))!!))
        assertEquals(0 to 0, status(responder.respond(withMac(LiteS.STATE, ones))!!))
        val state = data(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.STATE))!!)
        assertContentEquals(ByteArray(16).also { it[0] = 0xFF.toByte(); it[8] = 0xFF.toByte() }, state)
        val sys = card.copy(pmm = Card.FELICA_PMM, systemCode = "FE00")
        assertContentEquals("88B4".hexToBytes() + ByteArray(14), data(LiteSResponder(sys).respond(read(1, 0x0B, 0, 1, 0x80, LiteS.SYS_C))!!))
    }

    @Test
    fun readsTheCrcCheckBlockAsZeros() {
        val reply = LiteSResponder(card).respond(read(1, 0x0B, 0, 1, 0x80, LiteS.CRC_CHECK))!!
        assertEquals(0 to 0, status(reply))
        assertContentEquals(ByteArray(16), data(reply))
    }

    @Test
    fun readsThroughTheReadWriteServiceOnlyWhatItMayWrite() {
        val responder = LiteSResponder(card)
        fun rw(block: Int) = status(responder.respond(read(1, 0x09, 0, 1, 0x80, block))!!)
        for (block in listOf(0x00, LiteS.MAC, LiteS.ID, LiteS.D_ID, LiteS.SER_C, LiteS.SYS_C, LiteS.MC, LiteS.WCNT, LiteS.CRC_CHECK)) {
            assertEquals(1 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, rw(block), "block $block")
        }
        for (block in listOf(0x05, 0x0D, LiteS.REG, LiteS.RC, LiteS.CKV, LiteS.CK, LiteS.STATE)) {
            assertEquals(0 to 0, rw(block), "block $block")
        }
    }

    @Test
    fun guardsTheBlocksBehindAuthentication() {
        val responder = LiteSResponder(card)
        assertEquals(1 to LiteSResponder.NEEDS_AUTHENTICATION, status(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x01))!!))
        assertEquals(2 to LiteSResponder.NEEDS_AUTHENTICATION, status(responder.respond(read(1, 0x0B, 0, 2, 0x80, 0x05, 0x80, 0x04))!!))
        assertEquals(1 to LiteSResponder.MAC_FAILED, status(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.MAC_A))!!))
        assertEquals(2 to LiteSResponder.MAC_MIXED, status(responder.respond(read(1, 0x0B, 0, 2, 0x80, LiteS.MAC, 0x80, LiteS.MAC_A))!!))
        assertEquals(2 to LiteSResponder.MAC_FAILED, status(responder.respond(withMac(0x09, ByteArray(16)))!!))
        challenge(responder)
        assertEquals(1 to LiteSResponder.NEEDS_AUTHENTICATION, status(responder.respond(withMac(0x01, ByteArray(16)))!!))

        authenticate(responder)
        assertEquals(0 to 0, status(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x01))!!))
        val payload = ByteArray(16) { 3 }
        assertEquals(0 to 0, status(responder.respond(withMac(0x01, payload))!!))
        assertContentEquals(payload, data(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x01))!!))

        // The field leaving powers the card off: authentication and the challenge go, written blocks stay.
        responder.deactivated()
        assertEquals(1 to LiteSResponder.NEEDS_AUTHENTICATION, status(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x01))!!))
        assertEquals(1 to LiteSResponder.MAC_FAILED, status(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.MAC_A))!!))
    }

    @Test
    fun staysSilentOnMalformedFrames() {
        val responder = LiteSResponder(card)
        val good = read(1, 0x0B, 0, 1, 0x80, 0x82)
        assertNull(responder.respond(good.copyOf(good.size - 1)))
        assertNull(responder.respond(good.copyOf(good.size + 1).also { it[0] = (good.size + 1).toByte() }))
        assertNull(responder.respond(good.copyOf().also { it[0] = 3 }))
        assertNull(responder.respond(FelicaFrames.frame(0x0A, idm, ByteArray(0))))
        assertNull(responder.respond(ByteArray(0)))
        assertNull(responder.respond(read(1, 0x0B, 0, 2, 0x80, 0x82)))
        assertNull(responder.respond(write(0x09, ByteArray(15))))
    }

    @Test
    fun keepsWritesAndRefreshesMacA() {
        val responder = LiteSResponder(card)
        val payload = ByteArray(16) { it.toByte() }
        val reply = responder.respond(write(0x09, payload))!!
        assertEquals(12, reply.size)
        assertEquals(0x09, reply[1].toInt())
        assertEquals(0 to 0, status(reply))
        assertContentEquals(payload, data(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x09))!!))

        assertEquals(0 to 0, status(responder.respond(write(LiteS.RC, payload))!!))
        val macA = data(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x91))!!)
        assertFalse(macA.copyOf(8).all { it == 0.toByte() })
        assertTrue(macA.copyOfRange(8, 16).all { it == 0.toByte() })
        assertContentEquals(ByteArray(16), data(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.RC))!!))

        assertEquals(0 to 0, status(responder.respond(withMac(LiteS.CK, payload))!!))
        assertContentEquals(ByteArray(16), data(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.CK))!!))
    }

    @Test
    fun writesThroughThreeByteElements() {
        val responder = LiteSResponder(card)
        val payload = ByteArray(16) { (it + 1).toByte() }
        val frame = FelicaFrames.frame(FelicaFrames.WRITE, idm, bytes(1, 0x09, 0, 1, 0x00, 0x0A, 0x00) + payload)
        assertEquals(0 to 0, status(responder.respond(frame)!!))
        assertContentEquals(payload, data(responder.respond(read(1, 0x0B, 0, 1, 0x80, 0x0A))!!))
    }

    @Test
    fun takesAWriteWithMacOnlyThroughMacA() {
        val responder = LiteSResponder(card)
        challenge(responder)
        val state = ByteArray(16).also { it[0] = 1 }
        assertEquals(0 to 0, status(responder.respond(withMac(LiteS.STATE, state))!!))
        assertContentEquals(state, data(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.STATE))!!))
        assertFalse(data(responder.respond(read(1, 0x0B, 0, 1, 0x80, LiteS.MAC_A))!!).contentEquals(ByteArray(16) { 0x5A }))
        assertEquals(0x02 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, status(responder.respond(withMac(0x09, state, second = 0x0A))!!))
        assertEquals(0x01 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, status(responder.respond(withMac(LiteS.RC, state))!!))
        assertEquals(0x01 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, status(responder.respond(write(LiteS.MAC_A, state))!!))
    }

    @Test
    fun refusesWritesTheMemoryConfigurationForbids() {
        val responder = LiteSResponder(card)
        fun simple(block: Int) = status(responder.respond(write(block, ByteArray(16)))!!)
        // Read only, or written only with a MAC.
        for (block in listOf(0x00, 0x01, 0x08, LiteS.REG, LiteS.ID, LiteS.MC, LiteS.CKV, LiteS.CK, LiteS.STATE, LiteS.CRC_CHECK)) {
            assertEquals(1 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, simple(block), "block $block")
        }
        for (block in listOf(0x09, 0x0D, LiteS.RC)) assertEquals(0 to 0, simple(block), "block $block")
        assertEquals(1 to LiteSResponder.ILLEGAL_SERVICE_CODE, status(responder.respond(write(0x09, ByteArray(16), service = 0x0B))!!))
        challenge(responder)
        assertEquals(1 to LiteSResponder.ILLEGAL_BLOCK_NUMBER, status(responder.respond(withMac(0x00, ByteArray(16)))!!))
    }

    @Test
    fun answersRequestsOnlyAsMobileFelica() {
        val aic = LiteSResponder(card)
        assertNull(aic.respond(FelicaFrames.frame(FelicaFrames.REQUEST_SYSTEM_CODE, idm, ByteArray(0))))
        assertNull(aic.respond(FelicaFrames.frame(FelicaFrames.REQUEST_RESPONSE, idm, ByteArray(0))))

        val felica = LiteSResponder(card.copy(pmm = Card.FELICA_PMM, systemCode = "FE00"))
        val sys = felica.respond(FelicaFrames.frame(FelicaFrames.REQUEST_SYSTEM_CODE, idm, ByteArray(0)))
        assertContentEquals(bytes(13, 0x0D) + idm + bytes(1, 0xFE, 0x00), sys)
        val mode = felica.respond(FelicaFrames.frame(FelicaFrames.REQUEST_RESPONSE, idm, ByteArray(0)))
        assertContentEquals(bytes(11, 0x05) + idm + bytes(0), mode)
    }
}
