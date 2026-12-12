package io.github.lcebot.arcardia.card

import java.math.BigInteger
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * The numbers other systems print for a FeliCa IDm. Each returns null for an IDm it cannot encode,
 * so a page simply leaves that row out.
 *
 * * minime: the IDm as a decimal number, 20 digits.
 * * zhousensor: 0200, then bytes 2 to 4 and bytes 5 to 7 of the IDm, each as 8 decimal digits.
 * * e-AMUSEMENT PASS: the CardCipher encoding, 16 characters.
 */
object Derivatives {
    fun minime(idm: String): String? {
        if (idm.length != 16 || !idm.isHex()) return null
        val dec = BigInteger(idm, 16).toString(10)
        if (dec.length > 20) return null
        return dec.padStart(20, '0')
    }

    fun zhousensor(idm: String): String? {
        if (idm.length != 16 || !idm.isHex()) return null
        val a = BigInteger(idm.substring(4, 10), 16).toString(10)
        val b = BigInteger(idm.substring(10, 16), 16).toString(10)
        return "0200" + a.padStart(8, '0') + b.padStart(8, '0')
    }

    fun epass(idm: String): String? = CardCipher.encodeOrNull(idm)
}

/**
 * The e-AMUSEMENT PASS encoder, ported from CardCipher (itself from epass.py): the IDm reversed,
 * encrypted with 3DES, cut into 5 bit groups, diffused with XOR, given the card type and a checksum,
 * and spelled in a 32 letter alphabet.
 */
private object CardCipher {
    private const val ALPHABET = "0123456789ABCDEFGHJKLMNPRSTUWXYZ"

    // Each byte doubled (low 8 bits) to form the 24-byte 3DES key, matching
    // the TS KEY_SEED.map(b => (b * 2) & 0xff) construction.
    private val KEY_SEED = intArrayOf(
        0x3f, 0x49, 0x27, 0x6c, 0x6c, 0x42, 0x32, 0x63,
        0x2e, 0x59, 0x6f, 0x75, 0x58, 0x58, 0x58, 0x65,
        0x4d, 0x65, 0x48, 0x61, 0x59, 0x70, 0x79, 0x21
    )

    private val DES_KEY: ByteArray = ByteArray(24) { i -> ((KEY_SEED[i] * 2) and 0xFF).toByte() }

    fun encodeOrNull(cardId: String): String? {
        val clean = cardId.trim()
        if (clean.length != 16 || !clean.isHex()) return null
        val type = typeFromCardId(clean) ?: return null

        val data = clean.hexToBytes().also { it.reverse() }
        val encrypted = des3Encrypt(data)

        val positions = IntArray(16)
        val groups = bytesToGroups(encrypted)
        for (i in 0 until 13) positions[i] = groups[i]
        positions[13] = 1

        positions[0] = positions[0] xor type
        for (i in 1 until 14) positions[i] = positions[i] xor positions[i - 1]

        positions[14] = type
        positions[15] = checksum(positions)

        val sb = StringBuilder(16)
        for (p in positions) sb.append(ALPHABET[p and 0x1F])
        return sb.toString()
    }

    private fun typeFromCardId(cardId: String): Int? {
        val upper = cardId.uppercase()
        return when {
            upper.startsWith("E0") -> 1 // MIFARE
            upper.startsWith("01") || upper.startsWith("02") || upper.startsWith("0BEF") -> 2 // FeliCa
            else -> null
        }
    }

    private fun checksum(positions: IntArray): Int {
        var s = 0
        var i = 0
        while (i < 15) { s += positions[i]; i += 3 }
        i = 1
        while (i < 15) { s += 2 * positions[i]; i += 3 }
        i = 2
        while (i < 15) { s += 3 * positions[i]; i += 3 }
        while (s >= 32) s = (s and 0x1F) + (s shr 5)
        return s
    }

    private fun bytesToGroups(data: ByteArray): IntArray {
        require(data.size == 8) { "bytesToGroups expects 8 bytes, got ${data.size}" }
        // Big-endian 64-bit view, then successive 5-bit slices from the top.
        var v = 0L
        for (b in data) v = (v shl 8) or (b.toLong() and 0xFF)
        val out = IntArray(13)
        for (i in 0 until 13) {
            val shift = 64 - 5 * (i + 1)
            out[i] = if (shift >= 0) {
                ((v ushr shift) and 0x1F).toInt()
            } else {
                // Last group straddles the low end; TS uses `(val << -shift) & 0x1f`
                // which, given shift = -1 for i=12, effectively pads a zero LSB.
                ((v shl -shift) and 0x1F).toInt()
            }
        }
        return out
    }

    private fun des3Encrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("DESede/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(DES_KEY, "DESede"))
        return cipher.doFinal(data)
    }
}
