package io.github.lcebot.arcardia.card

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class Spad0Test {
    @Test
    fun decryptUndoesEncrypt() {
        val random = Random(17)
        repeat(200) {
            val block = random.nextBytes(16)
            val encrypted = Spad0.encrypt(block)
            assertFalse(encrypted.contentEquals(block))
            assertContentEquals(block, Spad0.decrypt(encrypted))
        }
    }

    @Test
    fun carriesTheAccessCodeAndVersion() {
        val code = "50123456789012345678"
        val (version, decoded) = Spad0.decryptAccessCode(Spad0.encryptAccessCode(0, code))
        assertEquals(0, version)
        assertEquals(code, decoded)
        assertEquals(3 to code, Spad0.decryptAccessCode(Spad0.encryptAccessCode(3, code)))
    }
}
