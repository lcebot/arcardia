package io.github.lcebot.arcardia.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The card last added on a page above the wallet, as by entering it or from a QR code, which
 * the wallet tells of once it is in front again, as it does a card added on the wallet itself.
 */
internal object AddedElsewhere {
    private val latest = MutableStateFlow<String?>(null)

    /** The id of the card added and not yet told of, or null. */
    val card: StateFlow<String?> = latest.asStateFlow()

    fun post(id: String) {
        latest.value = id
    }

    /** The card [id] has been told of, unless another was added since. */
    fun take(id: String) {
        latest.compareAndSet(id, null)
    }
}
