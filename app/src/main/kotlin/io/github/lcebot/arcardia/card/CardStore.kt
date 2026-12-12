package io.github.lcebot.arcardia.card

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** The wallet as saved: its cards in the user's order and the id of the active one. */
@Serializable
data class Wallet(
    val schema: Int = SCHEMA,
    val active: String? = null,
    val cards: List<Card> = emptyList(),
) {
    val activeCard: Card? get() = cards.firstOrNull { it.id == active }

    fun card(id: String): Card? = cards.firstOrNull { it.id == id }

    /** The card with [idm], if the wallet holds one. */
    fun withIdm(idm: String): Card? = cards.firstOrNull { it.idm.equals(idm, ignoreCase = true) }

    companion object {
        const val SCHEMA = 1
    }
}

/**
 * Where undoing deletions from the wallet stands. Cards deleted one after another join one session,
 * which one undo brings back together; its [id] tells sessions apart, counting up from 1.
 */
sealed interface UndoState {
    val id: Long

    /** Session [id] holds [count] cards deleted, which one undo can still bring back. */
    data class Active(override val id: Long, val count: Int) : UndoState

    /** Undoing session [id] brought back the cards [ids], in the order they were deleted. */
    data class Restored(override val id: Long, val ids: List<String>) : UndoState

    /** The deletions of session [id] were let go for good, or [id] is 0 before any session. */
    data class Ended(override val id: Long) : UndoState
}

/**
 * The cards on this phone. The file is a few KB, so it is read once, synchronously, when the
 * process first needs it: the card emulation service may be bound by a reader in a process that
 * has nothing else running, and must answer with the active card at once. Every change is a new [Wallet] in
 * [wallet]; saving follows on one IO thread, through an [AtomicFile], and a quick run of changes
 * (as while dragging a card) is saved once with the latest state.
 */
class CardStore private constructor(file: File) {
    private val file = AtomicFile(file)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val state = MutableStateFlow(load())

    val wallet: StateFlow<Wallet> = state.asStateFlow()

    /** A card deleted in the current undo session: the card, where it stood, and whether it was in use. */
    private class Removed(val card: Card, val index: Int, val wasActive: Boolean)

    private var sessions = 0L

    /** The cards the current session holds, by id, in the order they were deleted. */
    private val deleted = LinkedHashMap<String, Removed>()

    private val _undo = MutableStateFlow<UndoState>(UndoState.Ended(0L))

    /**
     * Where undoing the wallet's deletions stands. It outlives the wallet's composition, so a wallet
     * composed again offers the undo again. A tile swiped away waits out of sight where it flew to
     * until its session is undone or ends, so undoing flies it back into its place. Read and changed
     * on the main thread, as the wallet deletes and undoes there.
     */
    val undo: StateFlow<UndoState> = _undo.asStateFlow()

    init {
        // A StateFlow hands a slow collector only the latest value, which is all that needs saving.
        // Subscribing at once makes the value dropped the loaded one, whenever the first change comes.
        io.launch(start = CoroutineStart.UNDISPATCHED) { state.drop(1).collect { save(it) } }
    }

    fun card(id: String): Card? = state.value.card(id)

    /** The card with [idm], if the wallet holds one. */
    fun withIdm(idm: String): Card? = state.value.withIdm(idm)

    /**
     * Adds [card] at the end, making it active if [makeActive] is set or no card is. A card whose id
     * the wallet already holds is not added again, so a second tap on a page's add button changes
     * nothing; the card the wallet holds is returned either way.
     */
    fun add(card: Card, makeActive: Boolean = false): Card {
        val added = card.normalized()
        state.update { w ->
            val cards = if (w.card(added.id) == null) w.cards + added else w.cards
            w.copy(cards = cards, active = if (makeActive) added.id else w.active ?: added.id)
        }
        return state.value.card(added.id) ?: added
    }

    /** Replaces the card with [card]'s id. */
    fun update(card: Card) {
        val updated = card.normalized()
        state.update { w -> w.copy(cards = w.cards.map { if (it.id == updated.id) updated else it }) }
    }

    /** Removes a card; if it was active, the first remaining card becomes active. */
    fun delete(id: String) {
        state.update { w ->
            val rest = w.cards.filterNot { it.id == id }
            w.copy(cards = rest, active = if (w.active == id) rest.firstOrNull()?.id else w.active)
        }
    }

    /**
     * Deletes the card [id] as [delete] does, joining the deletions the current undo would bring
     * back, which starts a session when none is active. Returns the id of the session that holds the
     * card deleted, or 0 when none does, as for a card already gone.
     */
    fun deleteUndoably(id: String): Long {
        val before = state.value
        val index = before.cards.indexOfFirst { it.id == id }
        if (index >= 0) {
            delete(id)
            val session = (_undo.value as? UndoState.Active)?.id ?: ++sessions
            deleted[id] = Removed(before.cards[index], index, before.active == id)
            _undo.value = UndoState.Active(session, deleted.size)
        }
        val session = _undo.value as? UndoState.Active ?: return 0L
        return if (id in deleted) session.id else 0L
    }

    /**
     * Brings back every card deleted since the chance to undo last passed, each to the place it was
     * deleted from, and the one in use first among them back in use, and tells [undo] which came
     * back. Put back in the reverse of the order they were deleted, each place is the one it left;
     * a card the wallet holds again by then, as one added again, is left as it is.
     */
    fun undoDeletes() {
        val active = _undo.value as? UndoState.Active ?: return
        val removed = deleted.values.toList()
        deleted.clear()
        val restored = ArrayList<String>()
        state.update { w ->
            val cards = w.cards.toMutableList()
            removed.asReversed().forEach { gone ->
                if (cards.any { it.id == gone.card.id }) return@forEach
                cards.add(gone.index.coerceAtMost(cards.size), gone.card)
                restored += gone.card.id
            }
            val inUse = removed.firstOrNull { it.wasActive && it.card.id in restored }?.card?.id
            w.copy(cards = cards, active = inUse ?: w.active ?: cards.firstOrNull()?.id)
        }
        _undo.value = UndoState.Restored(active.id, removed.map { it.card.id }.filter { it in restored })
    }

    /** The chance to undo the deletions so far has passed. */
    fun deletesDone() {
        val active = _undo.value as? UndoState.Active ?: return
        deleted.clear()
        _undo.value = UndoState.Ended(active.id)
    }

    fun setActive(id: String) {
        state.update { w -> if (w.card(id) == null) w else w.copy(active = id) }
    }

    /**
     * Puts the cards in the order of [ids]. A card the order leaves out, as one added while it was
     * reached, keeps its place after the others.
     */
    fun arrange(ids: List<String>) {
        state.update { w ->
            val place = ids.withIndex().associate { (index, id) -> id to index }
            w.copy(cards = w.cards.sortedBy { place[it.id] ?: Int.MAX_VALUE })
        }
    }

    /**
     * The looks of the cards a card added now would sit beside: those of [ids], as the wallet's tiles
     * would be arranged with it, or, where that layout is not known, the last few in the list.
     */
    fun looksBeside(ids: List<String>?): List<CardLook> {
        val cards = state.value.cards
        val beside = ids?.mapNotNull { id -> cards.firstOrNull { it.id == id } } ?: cards.takeLast(LISTED_NEIGHBOURS)
        return beside.map { it.look }
    }

    private fun load(): Wallet {
        if (!file.baseFile.exists()) return Wallet()
        return try {
            val tree = json.parseToJsonElement(file.readFully().decodeToString()).jsonObject
            val stored = tree["cards"] as? JsonArray ?: JsonArray(emptyList())
            val mended = mendLooks(stored)
            val wallet = json.decodeFromJsonElement(Wallet.serializer(), JsonObject(tree + ("cards" to mended)))
            // Cards that fail validation are kept: the user can still open, fix or delete them.
            wallet.copy(active = wallet.active?.takeIf { id -> wallet.cards.any { it.id == id } })
                .also { if (mended != stored) io.launch { save(it) } }
        } catch (e: IOException) {
            // Kept aside like a damaged one, as the next change would otherwise save over it.
            Log.e(TAG, "wallet unreadable, kept as ${file.baseFile.name}.unreadable", e)
            file.baseFile.renameTo(File(file.baseFile.path + ".unreadable"))
            Wallet()
        } catch (e: IllegalArgumentException) {
            // SerializationException is one of these. The file is kept aside rather than
            // overwritten, so a damaged wallet can still be recovered by hand.
            Log.e(TAG, "wallet damaged, kept as ${file.baseFile.name}.damaged", e)
            file.baseFile.renameTo(File(file.baseFile.path + ".damaged"))
            Wallet()
        }
    }

    /**
     * [cards] as stored, each whose colour or shape is one a later version added, as after going back
     * to this version, given one as a new card is, among the cards before it, keeping the half it can
     * read. Only such a look is mended: a card without one, or anything else a card cannot be read
     * without, still fails the whole wallet.
     */
    private fun mendLooks(cards: JsonArray): JsonArray {
        val looks = ArrayList<CardLook>()
        return JsonArray(
            cards.map { element ->
                val card = element as? JsonObject ?: return@map element
                val colorName = card.string("color") ?: return@map element
                val stampName = card.string("stamp") ?: return@map element
                val look = CardLook.mend(colorName, stampName, looks.takeLast(LISTED_NEIGHBOURS))
                looks += look
                if (look.color.name == colorName && look.stamp.name == stampName) {
                    card
                } else {
                    JsonObject(card + mapOf("color" to JsonPrimitive(look.color.name), "stamp" to JsonPrimitive(look.stamp.name)))
                }
            },
        )
    }

    private fun save(wallet: Wallet) {
        val out = try {
            file.startWrite()
        } catch (e: IOException) {
            Log.e(TAG, "wallet not saved", e)
            return
        }
        try {
            out.write(json.encodeToString(Wallet.serializer(), wallet).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            Log.e(TAG, "wallet not saved", e)
        }
    }

    companion object {
        private const val TAG = "Arcardia"
        private const val FILE = "cards.json"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        @Volatile
        private var instance: CardStore? = null

        fun of(context: Context): CardStore = instance ?: synchronized(this) {
            instance ?: CardStore(File(context.applicationContext.filesDir, FILE)).also { instance = it }
        }
    }
}

/**
 * How many cards before a new one count as beside it where the tiles' layout is not known: about a
 * row's worth, the card before it in its row and those above it.
 */
private const val LISTED_NEIGHBOURS = 3

/** The string under [key], or null if there is none. */
private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
