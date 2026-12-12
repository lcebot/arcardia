package io.github.lcebot.arcardia.felica

import android.nfc.Tag
import android.nfc.tech.NfcF
import android.util.Log
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.card.CardLook
import io.github.lcebot.arcardia.card.CardKind
import io.github.lcebot.arcardia.card.Spad0
import io.github.lcebot.arcardia.card.toHex
import java.io.IOException

/** What a card held, as far as it could be read. */
data class ScannedCard(
    val idm: String,
    val pmm: String,
    val systemCode: String,
    val kind: CardKind,
    val accessCode: String?,
    val dfc: String?,
) {
    /** A new card for the wallet with what was read, with [look]. */
    fun toCard(look: CardLook): Card = Card(
        idm = idm,
        pmm = pmm,
        systemCode = systemCode,
        dfc = dfc ?: Card.DFC_NONE,
        accessCode = accessCode.orEmpty(),
        color = look.color,
        stamp = look.stamp,
    )
}

sealed interface ScanResult {
    data class Found(val card: ScannedCard) : ScanResult

    /** The tag is not FeliCa. */
    data object NotFelica : ScanResult

    /** FeliCa, but with a PMm no arcade reader knows. */
    data object Unsupported : ScanResult
}

/**
 * Reads a card held to the phone in reader mode: IDm, PMm and system code from polling, then, from a
 * Amusement IC card, the access code in block 0 and the DFC in block 0x82. Those two reads are best
 * effort; a card taken away early still gives its identifiers.
 *
 * Runs on the binder thread reader mode calls back on, since transceive blocks.
 */
object CardReader {
    private const val TAG = "Arcardia"

    /** The read-only service of a Lite-S card, which holds every block read here. */
    private const val SERVICE_READ_ONLY = 0x000B

    fun read(tag: Tag): ScanResult {
        val nfcF = NfcF.get(tag) ?: return ScanResult.NotFelica
        val idm = tag.id.toHex()
        val pmm = nfcF.manufacturer.toHex()
        val systemCode = nfcF.systemCode.toHex()
        val kind = Card.kindOf(pmm) ?: return ScanResult.Unsupported
        var accessCode: String? = null
        var dfc: String? = null
        if (kind == CardKind.AIC) {
            try {
                nfcF.connect()
                accessCode = readBlock(nfcF, tag.id, LiteS.S_PAD0)?.let(::accessCodeOf)
                dfc = readBlock(nfcF, tag.id, LiteS.ID)?.copyOfRange(8, 10)?.toHex()
            } catch (e: IOException) {
                Log.w(TAG, "card read cut short", e)
            } catch (e: SecurityException) {
                // Thrown when the tag is already out of range.
                Log.w(TAG, "card gone before it was read", e)
            } finally {
                try {
                    nfcF.close()
                } catch (_: IOException) {
                }
            }
        }
        return ScanResult.Found(ScannedCard(idm, pmm, systemCode, kind, accessCode, dfc))
    }

    private fun accessCodeOf(block: ByteArray): String? =
        Spad0.decryptAccessCode(block).second.takeIf { Card.isValidAccessCode(it) }

    /** One block by Read Without Encryption, or null if the card refused it. */
    private fun readBlock(nfcF: NfcF, idm: ByteArray, block: Int): ByteArray? {
        val params = byteArrayOf(
            0x01, SERVICE_READ_ONLY.toByte(), (SERVICE_READ_ONLY shr 8).toByte(),
            0x01, 0x80.toByte(), block.toByte(),
        )
        val reply = nfcF.transceive(FelicaFrames.frame(FelicaFrames.READ, idm, params))
        // Length, 07, IDm, status 00 00, one block, 16 bytes of data.
        val ok = reply.size >= 13 + LiteS.BLOCK_SIZE && reply[1] == 0x07.toByte() &&
            reply[10] == 0.toByte() && reply[11] == 0.toByte()
        return if (ok) reply.copyOfRange(13, 13 + LiteS.BLOCK_SIZE) else null
    }
}
