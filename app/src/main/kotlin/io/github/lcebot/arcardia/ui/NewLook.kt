package io.github.lcebot.arcardia.ui

import io.github.lcebot.arcardia.card.CardColor
import io.github.lcebot.arcardia.card.CardLook
import io.github.lcebot.arcardia.card.CardStamp
import io.github.lcebot.arcardia.card.CardStore

/**
 * Where a card added now would sit among the wallet's tiles, lent by the wallet while it is
 * composed, so a card added from any page takes a look unlike the tiles it joins. Read and written
 * on the main thread only, as composition and the pages that add cards run there.
 */
internal object NewTilePlace {
    /** The ids of the tiles a card added now would share an edge with, or null with no wallet composed. */
    var neighbours: (() -> List<String>)? = null
}

/** The looks of the cards a card added now would sit beside, as [NewTilePlace] tells. */
internal fun CardStore.looksBesideNew(): List<CardLook> = looksBeside(NewTilePlace.neighbours?.invoke())

/** A look for a card about to be added, keeping [color] or [stamp] where given, unlike its neighbours'. */
internal fun CardStore.newLook(color: CardColor? = null, stamp: CardStamp? = null): CardLook =
    CardLook.pick(looksBesideNew(), color, stamp)
