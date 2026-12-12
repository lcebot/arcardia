package io.github.lcebot.arcardia.card

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DerivativesTest {
    // 0x0123456789ABCDEF is 81985529216486895; 0x456789 is 4548489 and 0xABCDEF is 11259375.
    @Test
    fun minimeIsTheIdmInDecimal() {
        assertEquals("00081985529216486895", Derivatives.minime("0123456789ABCDEF"))
        assertEquals("18446744073709551615", Derivatives.minime("FFFFFFFFFFFFFFFF"))
        assertNull(Derivatives.minime("0123"))
    }

    @Test
    fun zhousensorSplitsTheSerial() {
        assertEquals("02000454848911259375", Derivatives.zhousensor("0123456789ABCDEF"))
        assertNull(Derivatives.zhousensor("0123456789ABCDEG"))
    }

    @Test
    fun epassSpellsTheCardTypeAndAChecksum() {
        val alphabet = "0123456789ABCDEFGHJKLMNPRSTUWXYZ"
        val felica = Derivatives.epass("012E0011223344AA")!!
        assertEquals(16, felica.length)
        assertTrue(felica.all { it in alphabet })
        assertEquals('2', felica[14])
        assertEquals(felica, Derivatives.epass("012e0011223344aa"))
        assertEquals('1', Derivatives.epass("E004010011223344")!![14])
        assertNull(Derivatives.epass("3100112233445566"))
    }
}
