package io.github.lcebot.arcardia.card

import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A card as a link, `arcardia://card/1/<payload>`, which the card's QR code holds and any QR
 * scanner opens in Arcardia on another phone. The payload is a random nonce and the card, as
 * compact JSON, sealed with AES-GCM.
 *
 * The key is built into the app and is no secret: a card's values can be copied by hand anyway, so
 * the code only keeps them from being read off it at a glance. GCM also turns away a code that was
 * cut short or altered, rather than adding a card with wrong values.
 */
object CardLink {
    const val SCHEME = "arcardia"
    const val HOST = "card"
    private const val VERSION = "1"
    private const val PREFIX = "$SCHEME://$HOST/$VERSION/"

    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128

    private val KEY = SecretKeySpec(
        byteArrayOf(
            0x41, 0x72, 0x63, 0x61, 0x72, 0x64, 0x69, 0x61, 0x2E, 0x63, 0x61, 0x72, 0x64, 0x2E, 0x76, 0x31,
        ),
        "AES",
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** Only what makes the card; the receiving wallet gives it a new id. */
    @Serializable
    private data class Payload(
        @SerialName("n") val name: String = "",
        @SerialName("i") val idm: String,
        @SerialName("p") val pmm: String,
        @SerialName("s") val systemCode: String,
        @SerialName("d") val dfc: String = Card.DFC_NONE,
        @SerialName("a") val accessCode: String = "",
        // By name, so a colour or shape a later version adds is mended rather than failing the link.
        @SerialName("c") val color: String,
        @SerialName("t") val stamp: String,
    )

    fun encode(card: Card, random: SecureRandom = SecureRandom()): String {
        val payload = Payload(card.name, card.idm, card.pmm, card.systemCode, card.dfc, card.accessCode, card.color.name, card.stamp.name)
        val plain = json.encodeToString(Payload.serializer(), payload).encodeToByteArray()
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, KEY, GCMParameterSpec(TAG_BITS, nonce))
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce + cipher.doFinal(plain))
    }

    /**
     * The card a link holds, with a new id, or null if the link is not one Arcardia can read. It keeps
     * the sender's colour and shape; a half a later version added, which this one does not know, is
     * picked among [neighbours] by [random], as [CardLook.mend] picks it.
     */
    fun decode(link: String, neighbours: Collection<CardLook>, random: Random = Random.Default): Card? {
        if (!link.startsWith(PREFIX)) return null
        return try {
            val sealed = Base64.getUrlDecoder().decode(link.removePrefix(PREFIX))
            if (sealed.size <= NONCE_SIZE) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, KEY, GCMParameterSpec(TAG_BITS, sealed, 0, NONCE_SIZE))
            val plain = cipher.doFinal(sealed, NONCE_SIZE, sealed.size - NONCE_SIZE)
            val p = json.decodeFromString(Payload.serializer(), plain.decodeToString())
            val look = CardLook.mend(p.color, p.stamp, neighbours, random)
            Card(
                name = p.name,
                idm = p.idm,
                pmm = p.pmm,
                systemCode = p.systemCode,
                dfc = p.dfc,
                accessCode = p.accessCode,
                color = look.color,
                stamp = look.stamp,
            ).normalized().takeIf { it.isValid }
        } catch (e: IllegalArgumentException) {
            // Not base64, or not the JSON a card is written as.
            null
        } catch (e: GeneralSecurityException) {
            // Altered, cut short or sealed with another key.
            null
        }
    }
}
