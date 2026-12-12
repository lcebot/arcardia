package io.github.lcebot.arcardia.felica

import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardKind
import io.github.lcebot.arcardia.card.hexToBytes

/**
 * Answers a reader's FeliCa commands as a Lite-S card holding [card] would. Commands addressed to
 * another IDm, commands the card does not know, and malformed frames get no reply, as a card stays
 * silent on them. A Lite-S card knows only polling, which the controller answers, and reading and
 * writing without encryption; Request Response and Request System Code are answered only for a
 * Mobile FeliCa card, whose chip knows them.
 *
 * Not thread safe; the card emulation service calls it from its main thread only.
 */
class LiteSResponder(card: Card, private val memory: LiteS = LiteS(card)) {
    private val systemCode = card.systemCode.hexToBytes()
    private val idm = card.idm.hexToBytes()
    private val answersRequests = card.kind != CardKind.AIC

    private var served = false
    private var refused = false

    /** Whether a Read Without Encryption was answered with data since this was last asked. */
    fun takeServed(): Boolean = served.also { served = false }

    /** Whether a read or write was answered with an error status since this was last asked. */
    fun takeRefused(): Boolean = refused.also { refused = false }

    fun respond(frame: ByteArray): ByteArray? = when (val command = FelicaFrames.parse(frame)?.takeIf { it.idm.contentEquals(idm) }) {
        null -> null
        is FelicaCommand.RequestResponse -> if (answersRequests) FelicaFrames.frame(0x05, command.idm, byteArrayOf(0x00)) else null
        is FelicaCommand.RequestSystemCode ->
            if (answersRequests) FelicaFrames.frame(0x0D, command.idm, byteArrayOf(0x01) + systemCode) else null
        is FelicaCommand.Read -> read(command)
        is FelicaCommand.Write -> write(command)
    }

    /** The reader's field left, so the card powers off and its volatile blocks start over. */
    fun deactivated() {
        memory.powerOff()
    }

    private fun read(command: FelicaCommand.Read): ByteArray {
        val error = firstError(command.services, command.blocks, READ_SERVICES, MAX_READ_BLOCKS) { index, block ->
            val partner = when (block) {
                LiteS.MAC -> LiteS.MAC_A
                LiteS.MAC_A -> LiteS.MAC
                else -> null
            }
            when {
                !memory.has(block) -> ILLEGAL_BLOCK_NUMBER
                // MAC and MAC_A cannot be read in one command; the second of them is at fault.
                partner != null && command.blocks.take(index).any { it.block == partner } -> MAC_MIXED
                block == LiteS.MAC_A && !memory.challenged -> MAC_FAILED
                memory.needsAuthToRead(block) && !memory.authenticated -> NEEDS_AUTHENTICATION
                command.services[0] == RW_SERVICE && !memory.isReadWrite(block) -> ILLEGAL_BLOCK_NUMBER
                else -> null
            }
        }
        if (error != null) {
            refused = true
            return FelicaFrames.frame(0x07, command.idm, error.flags)
        }
        var payload = byteArrayOf(0x00, 0x00, command.blocks.size.toByte())
        for (element in command.blocks) payload += memory.read(element.block)!!
        served = true
        return FelicaFrames.frame(0x07, command.idm, payload)
    }

    /**
     * A write changes one block, or two whose second is MAC_A, which carries the MAC of the first.
     * The MAC cannot be checked without the card key, so such a write is taken as authentic: it is
     * how a reader sets STATE to authenticate, and a refusal would stop it there. MAC_A itself is not
     * kept, as the card computes its own.
     */
    private fun write(command: FelicaCommand.Write): ByteArray {
        val withMac = command.blocks.size == 2
        val error = firstError(command.services, command.blocks, WRITE_SERVICES, MAX_WRITE_BLOCKS) { index, block ->
            val allowed = when {
                !withMac -> memory.isWritable(block)
                index == 0 -> memory.isWritableWithMac(block)
                else -> block == LiteS.MAC_A
            }
            when {
                !allowed -> ILLEGAL_BLOCK_NUMBER
                index == 0 && memory.needsAuthToWrite(block) && !memory.authenticated -> NEEDS_AUTHENTICATION
                else -> null
            }
        } ?: if (withMac && !memory.challenged) Status(0x02, MAC_FAILED) else null
        if (error != null) {
            refused = true
            return FelicaFrames.frame(0x09, command.idm, error.flags)
        }
        memory.write(command.blocks[0].block, command.data[0])
        return FelicaFrames.frame(0x09, command.idm, byteArrayOf(0x00, 0x00))
    }

    /**
     * An error status: status flag 2 says what went wrong, and status flag 1 where. Flag 1 is FFh for
     * an error of the command as a whole, 01h for a service the card lacks, and otherwise one bit for
     * the element at fault, bit 0 for the first.
     */
    private class Status(val flag1: Int, val flag2: Int) {
        val flags: ByteArray get() = byteArrayOf(flag1.toByte(), flag2.toByte())
    }

    /**
     * The first problem with a command's service and block lists, checked in the card's order, or
     * null if there is none. The card serves one service per command, so every element names the
     * first.
     */
    private inline fun firstError(
        services: IntArray,
        blocks: List<BlockElement>,
        allowed: Set<Int>,
        maxBlocks: Int,
        block: (index: Int, block: Int) -> Int?,
    ): Status? {
        if (services.size != 1) return Status(WHOLE_COMMAND, ILLEGAL_SERVICE_COUNT)
        if (blocks.size !in 1..maxBlocks) return Status(WHOLE_COMMAND, ILLEGAL_BLOCK_COUNT)
        if (services[0] !in allowed) return Status(SERVICE, ILLEGAL_SERVICE_CODE)
        blocks.forEachIndexed { index, element ->
            val at = 1 shl index
            if (element.accessMode != 0) return Status(at, ILLEGAL_ACCESS_MODE)
            if (element.serviceIndex != 0) return Status(at, ILLEGAL_BLOCK_LIST)
            block(index, element.block)?.let { return Status(at, it) }
        }
        return null
    }

    companion object {
        /** The Lite-S services: 0009 reads and writes, 000B only reads. */
        private const val RW_SERVICE = 0x0009
        private val READ_SERVICES = setOf(RW_SERVICE, 0x000B)
        private val WRITE_SERVICES = setOf(RW_SERVICE)

        private const val MAX_READ_BLOCKS = 4
        private const val MAX_WRITE_BLOCKS = 2

        private const val WHOLE_COMMAND = 0xFF
        private const val SERVICE = 0x01

        const val ILLEGAL_SERVICE_COUNT = 0xA1
        const val ILLEGAL_BLOCK_COUNT = 0xA2
        const val ILLEGAL_BLOCK_LIST = 0xA3
        const val ILLEGAL_SERVICE_CODE = 0xA6
        const val ILLEGAL_ACCESS_MODE = 0xA7
        const val ILLEGAL_BLOCK_NUMBER = 0xA8
        const val MAC_MIXED = 0xB0
        const val NEEDS_AUTHENTICATION = 0xB1

        /** MAC_A read, or a write with MAC, before RC was written. */
        const val MAC_FAILED = 0xB2
    }
}
