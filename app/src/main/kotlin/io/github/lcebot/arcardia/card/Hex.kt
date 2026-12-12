package io.github.lcebot.arcardia.card

private const val DIGITS = "0123456789ABCDEF"

/** Upper-case hex, two digits a byte, as identifiers are shown and stored. */
fun ByteArray.toHex(): String = buildString(size * 2) {
    for (b in this@toHex) {
        val v = b.toInt() and 0xFF
        append(DIGITS[v ushr 4])
        append(DIGITS[v and 0x0F])
    }
}

/** Whether every character is a hex digit, in either case. Empty strings are not hex. */
fun String.isHex(): Boolean = isNotEmpty() && all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

/** The bytes of an even-length hex string; callers check [isHex] first. */
fun String.hexToBytes(): ByteArray {
    require(length % 2 == 0) { "odd hex length" }
    return ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}
