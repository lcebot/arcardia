package io.github.lcebot.arcardia.felica

/**
 * One element of a block list: the block's place in the command's service list, its access mode
 * (000b for the plain access every Lite-S block has), and its number.
 */
class BlockElement(val serviceIndex: Int, val block: Int, val accessMode: Int = 0)

/** A FeliCa command the emulator answers, parsed from the frame the reader sent. */
sealed interface FelicaCommand {
    val idm: ByteArray

    class RequestResponse(override val idm: ByteArray) : FelicaCommand

    class RequestSystemCode(override val idm: ByteArray) : FelicaCommand

    class Read(override val idm: ByteArray, val services: IntArray, val blocks: List<BlockElement>) : FelicaCommand

    class Write(
        override val idm: ByteArray,
        val services: IntArray,
        val blocks: List<BlockElement>,
        val data: List<ByteArray>,
    ) : FelicaCommand
}

/**
 * Parsing and building FeliCa frames. A frame is its own length, a command code, the IDm, then the
 * command's parameters. Every index is checked against the frame, so a malformed frame parses to
 * null instead of throwing inside the card emulation service.
 */
object FelicaFrames {
    const val REQUEST_RESPONSE = 0x04
    const val READ = 0x06
    const val WRITE = 0x08
    const val REQUEST_SYSTEM_CODE = 0x0C

    private const val HEADER = 10

    fun parse(frame: ByteArray): FelicaCommand? {
        if (frame.size < HEADER || frame.u8(0) != frame.size) return null
        val idm = frame.copyOfRange(2, HEADER)
        return when (frame.u8(1)) {
            REQUEST_RESPONSE -> FelicaCommand.RequestResponse(idm)
            REQUEST_SYSTEM_CODE -> FelicaCommand.RequestSystemCode(idm)
            READ -> Reader(frame).run {
                val services = services() ?: return null
                val blocks = blocks() ?: return null
                if (!atEnd) return null
                FelicaCommand.Read(idm, services, blocks)
            }
            WRITE -> Reader(frame).run {
                val services = services() ?: return null
                val blocks = blocks() ?: return null
                val data = List(blocks.size) { take(LiteS.BLOCK_SIZE) ?: return null }
                if (!atEnd) return null
                FelicaCommand.Write(idm, services, blocks, data)
            }
            else -> null
        }
    }

    /** A frame, command or reply: its length, [code], [idm], then [payload]. */
    fun frame(code: Int, idm: ByteArray, payload: ByteArray): ByteArray {
        val size = 2 + idm.size + payload.size
        require(size <= 0xFF) { "frame too long" }
        return byteArrayOf(size.toByte(), code.toByte()) + idm + payload
    }

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF

    /** Reads the parameters after the header, returning null for anything past the frame's end. */
    private class Reader(private val frame: ByteArray) {
        private var at = HEADER

        val atEnd: Boolean get() = at == frame.size

        fun u8(): Int? = if (at < frame.size) frame.u8(at++) else null

        fun take(n: Int): ByteArray? = if (at + n <= frame.size) frame.copyOfRange(at, at + n).also { at += n } else null

        /** The service list, each code two bytes little-endian. */
        fun services(): IntArray? {
            val count = u8() ?: return null
            return List(count) {
                val lo = u8() ?: return null
                val hi = u8() ?: return null
                (hi shl 8) or lo
            }.toIntArray()
        }

        /**
         * The block list. An element whose first byte has bit 7 set is two bytes, [1AAASSSS][block];
         * otherwise three, [0AAASSSS][block low][block high]. SSSS is the place in the service list.
         */
        fun blocks(): List<BlockElement>? {
            val count = u8() ?: return null
            return List(count) {
                val head = u8() ?: return null
                val low = u8() ?: return null
                val block = if (head and 0x80 != 0) low else ((u8() ?: return null) shl 8) or low
                BlockElement(head and 0x0F, block, (head ushr 4) and 0x07)
            }
        }
    }
}
