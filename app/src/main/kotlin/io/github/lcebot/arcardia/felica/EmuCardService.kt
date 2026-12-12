package io.github.lcebot.arcardia.felica

import android.nfc.cardemulation.HostNfcFService
import android.os.Bundle
import android.util.Log
import io.github.lcebot.arcardia.card.Card
import io.github.lcebot.arcardia.emulation.Emulation
import io.github.lcebot.arcardia.emulation.ReaderResult

/**
 * The card the reader talks to. The NFC service routes frames here only while Arcardia has enabled
 * it for a resumed activity, so the app's process runs and [Emulation.emulated] names the card whose
 * IDm the reader polled for. That card answers even when the active card has changed since, until
 * the next registration takes its place.
 */
class EmuCardService : HostNfcFService() {
    private var card: Card? = null
    private var responder: LiteSResponder? = null

    /** Whether the reader of this session has read the card, which is reported once. */
    private var read = false

    /** Whether the reader of this session was answered with an error status. */
    private var refused = false

    override fun processNfcFPacket(commandPacket: ByteArray, extras: Bundle?): ByteArray? {
        val active = Emulation.emulated.value ?: return null
        // A new or edited card starts with fresh memory, as a different card would.
        val current = responder.takeIf { active == card } ?: LiteSResponder(active).also {
            card = active
            responder = it
        }
        val reply = try {
            current.respond(commandPacket)
        } catch (e: RuntimeException) {
            Log.w(TAG, "frame not answered", e)
            null
        }
        if (current.takeRefused()) refused = true
        if (current.takeServed() && !read) {
            read = true
            Emulation.report(ReaderResult.READ)
        }
        return reply
    }

    /**
     * The reader left. One that only met errors read nothing; a reader may well probe for blocks a
     * card lacks before reading those it has, so an error counts only when nothing was read.
     */
    override fun onDeactivated(reason: Int) {
        responder?.deactivated()
        if (refused && !read) Emulation.report(ReaderResult.REFUSED)
        read = false
        refused = false
    }

    private companion object {
        const val TAG = "Arcardia"
    }
}
