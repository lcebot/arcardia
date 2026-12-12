package io.github.lcebot.arcardia.felica

import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardKind
import io.github.lcebot.arcardia.card.Spad0
import io.github.lcebot.arcardia.card.hexToBytes
import java.security.SecureRandom

/**
 * The memory of a FeliCa Lite-S card, as an Amusement IC card holds it, built from a [Card]. Every
 * block is 16 bytes; shorter values sit at the start of their block, and the bytes a block does not
 * use read as zeros, as on the card.
 *
 * What a reader may read and write follows the card's memory configuration ([MC]), the one real
 * Amusement IC cards carry, as read from them: S_PAD0 is read only, S_PAD1 to S_PAD4 are read only
 * after authentication, S_PAD0 to S_PAD8 and REG are written only after authentication and with a
 * MAC, STATE only with a MAC, and the system blocks are read only.
 *
 * Writes go to memory only and last as long as the emulator instance. RC, MAC_A and STATE are
 * volatile on the card and are cleared at [powerOff], as the reader's field leaves. Writing the
 * random challenge (RC) gives MAC_A random bytes: the real MAC needs the card key, which only the
 * issuer and the card hold, so readers that check it refuse the emulated card anyway. For the same
 * reason a write with a MAC is taken as authentic, and STATE written so marks the reader as
 * authenticated. RC and CK read as zeros whatever was written to them.
 */
class LiteS(card: Card, private val random: SecureRandom = SecureRandom()) {
    private val blocks = HashMap<Int, ByteArray>()
    private val config = MC_VALUE.hexToBytes()

    private val padReadWrite = bits(0)
    private val padReadAfterAuth = bits(6)
    private val padWriteAfterAuth = bits(8)
    private val padWriteWithMac = bits(10)
    private val keysWithMac = config[5].toInt() == 0x01
    private val stateWithMac = config[12].toInt() == 0x01

    /** Whether RC was written since the card last powered up, which reading MAC_A and writing with a MAC need. */
    var challenged = false
        private set

    init {
        for (b in S_PAD0..S_PAD13) put(b, ByteArray(0))
        put(REG, ByteArray(BLOCK_SIZE) { 0xFF.toByte() })
        put(RC, ByteArray(0))
        put(MAC, ByteArray(0))
        put(ID, card.idm.hexToBytes() + card.dfc.hexToBytes())
        put(D_ID, card.idm.hexToBytes() + card.pmm.hexToBytes())
        put(SER_C, ByteArray(0))
        // Fixed on a Lite-S card, whatever system code the card is registered with.
        put(SYS_C, Card.AIC_SYSTEM_CODE.hexToBytes())
        put(CKV, byteArrayOf(0x00, 0x01))
        put(CK, ByteArray(0))
        put(MC, config)
        put(WCNT, ByteArray(0))
        put(MAC_A, ByteArray(0))
        put(STATE, ByteArray(0))
        // All zeros: every block's CRC matched as the card powered up.
        put(CRC_CHECK, ByteArray(0))
        // A Mobile FeliCa card's access code is the one a game gave its IDm, kept only to be looked up.
        if (card.kind == CardKind.AIC && Card.isValidAccessCode(card.accessCode)) put(S_PAD0, Spad0.encryptAccessCode(0, card.accessCode))
    }

    /** The S_PAD and REG blocks whose bit is set in the two MC bytes from [at], bit 0 of the first for S_PAD0. */
    private fun bits(at: Int): Set<Int> {
        val value = (config[at].toInt() and 0xFF) or ((config[at + 1].toInt() and 0xFF) shl 8)
        return (S_PAD0..REG).filter { value shr it and 1 == 1 }.toSet()
    }

    private fun put(block: Int, value: ByteArray) {
        blocks[block] = value.copyOf(BLOCK_SIZE)
    }

    /** Whether the reader has authenticated by writing EXT_AUTH in STATE. */
    val authenticated: Boolean get() = blocks.getValue(STATE)[0].toInt() == 0x01

    fun has(block: Int): Boolean = block in blocks

    /** A copy of [block], or null if the card has no such block. */
    fun read(block: Int): ByteArray? = blocks[block]?.copyOf()

    /** Whether [block] has read and write access, which reading it through the read write service needs. */
    fun isReadWrite(block: Int): Boolean = when (block) {
        in S_PAD0..REG -> block in padReadWrite
        CKV, CK -> keysWithMac
        RC, STATE -> true
        else -> false
    }

    fun needsAuthToRead(block: Int): Boolean = block in padReadAfterAuth

    fun needsAuthToWrite(block: Int): Boolean = block in padWriteAfterAuth

    /** Whether [block] may be written on its own, without a MAC. */
    fun isWritable(block: Int): Boolean = when (block) {
        in S_PAD0..REG -> block in padReadWrite && block !in padWriteWithMac
        RC -> true
        STATE -> !stateWithMac
        else -> false
    }

    /** Whether [block] may be written with a MAC, as the first of two blocks whose second is MAC_A. */
    fun isWritableWithMac(block: Int): Boolean = when (block) {
        in S_PAD0..REG -> block in padReadWrite
        CKV, CK -> keysWithMac
        STATE -> true
        else -> false
    }

    /** Writes [data] (16 bytes) to [block]; false if the block cannot be written at all. */
    fun write(block: Int, data: ByteArray): Boolean {
        if (!(isWritable(block) || isWritableWithMac(block)) || data.size != BLOCK_SIZE) return false
        when (block) {
            RC -> {
                challenged = true
                put(MAC_A, ByteArray(8).also(random::nextBytes))
            }
            CK -> Unit
            else -> blocks[block] = keepValid(block, data)
        }
        return true
    }

    /** The reader's field left: the volatile blocks return to how the card powers up. */
    fun powerOff() {
        challenged = false
        put(MAC_A, ByteArray(0))
        put(STATE, ByteArray(0))
    }

    /** [data] with the bytes [block] does not use cleared, as the card reads them back as zeros. */
    private fun keepValid(block: Int, data: ByteArray): ByteArray {
        val kept = data.copyOf()
        val valid = VALID_BYTES[block] ?: return kept
        for (i in kept.indices) if (i !in valid) kept[i] = 0
        return kept
    }

    companion object {
        const val BLOCK_SIZE = 16

        const val S_PAD0 = 0x00
        const val S_PAD13 = 0x0D
        const val REG = 0x0E
        const val RC = 0x80
        const val MAC = 0x81
        const val ID = 0x82
        const val D_ID = 0x83
        const val SER_C = 0x84
        const val SYS_C = 0x85
        const val CKV = 0x86
        const val CK = 0x87
        const val MC = 0x88
        const val WCNT = 0x90
        const val MAC_A = 0x91
        const val STATE = 0x92
        const val CRC_CHECK = 0xA0

        /**
         * The memory configuration of Amusement IC cards, the same on every card read so far (SEGA,
         * DFC 0078) and in the reference app.
         */
        private const val MC_VALUE = "FE7F000007011E00FF41FF4101"

        /** The bytes a block uses, where it uses fewer than all 16; the others always read as zeros. */
        private val VALID_BYTES = mapOf(
            CKV to 0..1,
            MC to 0..12,
            STATE to setOf(0, 8),
        )
    }
}
