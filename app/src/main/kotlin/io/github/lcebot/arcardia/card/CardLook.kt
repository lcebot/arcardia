package io.github.lcebot.arcardia.card

import kotlin.random.Random

/** How many times a look that repeats a neighbour's is picked again before the last pick is kept. */
private const val REPICKS = 10

/**
 * A card's colour and shape, the two things that tell it apart from the cards around it. Each card
 * is given one at random as it is made and keeps it until the user picks another.
 */
data class CardLook(val color: CardColor, val stamp: CardStamp) {
    companion object {
        /**
         * A look picked at random, keeping [color] or [stamp] where given, and picked again while some
         * look of [neighbours] has both its colour and its shape, up to [REPICKS] times; the last pick
         * is kept whatever it repeats, as neighbours that leave no look free would never let it end.
         */
        fun pick(
            neighbours: Collection<CardLook>,
            color: CardColor? = null,
            stamp: CardStamp? = null,
            random: Random = Random.Default,
        ): CardLook {
            fun draw() = CardLook(color ?: CardColor.entries.random(random), stamp ?: CardStamp.entries.random(random))
            var look = draw()
            repeat(REPICKS) {
                if (look !in neighbours) return look
                look = draw()
            }
            return look
        }

        /**
         * The look named by [colorName] and [stampName], as a stored card or a link carries it. A half
         * a later version added, which this one does not know, is picked as [pick] picks among
         * [neighbours], keeping the half that can be read.
         */
        fun mend(
            colorName: String,
            stampName: String,
            neighbours: Collection<CardLook>,
            random: Random = Random.Default,
        ): CardLook {
            val color = CardColor.entries.firstOrNull { it.name == colorName }
            val stamp = CardStamp.entries.firstOrNull { it.name == stampName }
            return if (color != null && stamp != null) CardLook(color, stamp) else pick(neighbours, color, stamp, random)
        }
    }
}
