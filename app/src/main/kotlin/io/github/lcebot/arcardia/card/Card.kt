package io.github.lcebot.arcardia.card

import java.security.SecureRandom
import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * What a card's PMm says it is: an Amusement IC card, a FeliCa Lite-S card the readers also read
 * block data from, or Mobile FeliCa, FeliCa on a phone, which the readers know by its IDm alone.
 */
enum class CardKind { AIC, FELICA }

/**
 * The colour a card is drawn in. The first five are roles of the current colour scheme and follow
 * dynamic colour; the rest are fixed hues, for cards that should look the same on every phone.
 * Each is stored by name, so entries can be added but not renamed.
 */
enum class CardColor { PRIMARY, SECONDARY, TERTIARY, BOLD, INVERSE, AMBER, GREEN, TEAL, BLUE, VIOLET }

/**
 * The shape a card carries as the stamp on its face and as the outline of its avatar, one of the
 * expressive shapes, stored by name.
 */
enum class CardStamp { COOKIE, PENTAGON, GEM, CLOVER, ARCH, BURST, SUNNY, OVAL }

/**
 * One card of the wallet. Every field is upper-case hex except [accessCode] (20 digits or empty)
 * and [name] (free text, possibly blank). [id] is stable for the card's life, so pages and the
 * active card refer to it rather than to a place in the list.
 */
@Serializable
data class Card(
    val id: String = newId(),
    val name: String = "",
    val idm: String,
    val pmm: String,
    val systemCode: String,
    val dfc: String = DFC_NONE,
    val accessCode: String = "",
    val color: CardColor,
    val stamp: CardStamp,
) {
    val kind: CardKind? get() = kindOf(pmm)

    val look: CardLook get() = CardLook(color, stamp)

    /** Whether every field holds a value the emulator can serve. */
    val isValid: Boolean
        get() = isValidIdm(idm) && kind != null && isValidSystemCode(systemCode) && isValidDfc(dfc) &&
            (accessCode.isEmpty() || isValidAccessCode(accessCode))

    /**
     * The card as stored: trimmed and upper case. An Amusement IC card is a FeliCa Lite-S card, whose
     * system code is fixed at 88B4, so its own is that whatever was typed or read.
     */
    fun normalized(): Card = copy(
        name = name.trim(),
        idm = idm.uppercase(),
        pmm = pmm.uppercase(),
        systemCode = if (kind == CardKind.AIC) AIC_SYSTEM_CODE else systemCode.uppercase(),
        dfc = dfc.uppercase(),
    )

    companion object {
        /** The PMm of a FeliCa Lite-S card, which every Amusement IC card is. */
        const val AIC_PMM = "00F1000000014300"

        /** A PMm as an Osaifu-Keitai phone reports it. */
        const val FELICA_PMM = "01188B868FBECBFF"

        const val AIC_SYSTEM_CODE = "88B4"
        const val FELICA_SYSTEM_CODE = "FE00"
        const val DFC_NONE = "0000"

        private val random = SecureRandom()

        fun newId(): String = UUID.randomUUID().toString()

        fun isValidIdm(s: String) = s.length == 16 && s.isHex()
        fun isValidPmm(s: String) = s.length == 16 && s.isHex() && kindOf(s) != null
        fun isValidSystemCode(s: String) = s.length == 4 && s.isHex()
        fun isValidDfc(s: String) = s.length == 4 && s.isHex()
        fun isValidAccessCode(s: String) = s.length == 20 && s.all { it in '0'..'9' }

        /**
         * Reads the IC type, the PMm's second byte. 06 to 08 and 10 to 18 are Mobile FeliCa chips,
         * 20 and F0 to F7 cards (F1 is FeliCa Lite-S); anything else is not a card the
         * readers know.
         */
        fun kindOf(pmm: String): CardKind? {
            if (pmm.length != 16 || !pmm.isHex()) return null
            return when (pmm.substring(2, 4).toInt(16)) {
                in 0x06..0x08, in 0x10..0x18 -> CardKind.FELICA
                0x20, in 0xF0..0xF7 -> CardKind.AIC
                else -> null
            }
        }

        /** A random IDm with the manufacturer code of Mobile FeliCa chips. */
        fun randomFelicaIdm(): String = "012E" + ByteArray(6).also(random::nextBytes).toHex()

        /** A new Mobile FeliCa card with a random IDm. */
        fun newFelica(look: CardLook): Card = Card(
            idm = randomFelicaIdm(),
            pmm = FELICA_PMM,
            systemCode = FELICA_SYSTEM_CODE,
            color = look.color,
            stamp = look.stamp,
        )

        /** The defaults of a new card of [kind], before anything is typed in. */
        fun blank(kind: CardKind, look: CardLook): Card = when (kind) {
            CardKind.AIC -> Card(
                idm = "",
                pmm = AIC_PMM,
                systemCode = AIC_SYSTEM_CODE,
                color = look.color,
                stamp = look.stamp,
            )
            CardKind.FELICA -> newFelica(look)
        }
    }
}

/** A vendor's DFC, the two bytes after the IDm in a Lite-S card's ID block. */
data class DfcPreset(val value: String, val vendor: String?)

/** A well-known system code. */
data class SystemCodePreset(val value: String, val kind: CardKind)

object Presets {
    /** A null vendor is plain FeliCa, with no vendor code. */
    val DFCS = listOf(
        DfcPreset(Card.DFC_NONE, null),
        DfcPreset("0078", "SEGA"),
        DfcPreset("0068", "KONAMI"),
        DfcPreset("002A", "Bandai Namco"),
        DfcPreset("003A", "Bandai Namco (FeliCa Lite)"),
        DfcPreset("0079", "NESiCA"),
    )

    /** Only Mobile FeliCa cards take a system code; an Amusement IC card's is fixed. */
    val SYSTEM_CODES = listOf(
        SystemCodePreset(Card.FELICA_SYSTEM_CODE, CardKind.FELICA),
    )

    fun dfc(value: String): DfcPreset? = DFCS.firstOrNull { it.value.equals(value, ignoreCase = true) }
}
