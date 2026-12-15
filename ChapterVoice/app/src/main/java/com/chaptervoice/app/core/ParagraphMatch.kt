package com.chaptervoice.app.core

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Finds the same place in another copy of a chapter (another site, maybe another
 * translation): the paragraph with the most words in common with the one being read,
 * near where it should be; or, when no paragraph is clearly the same, the same share
 * of the way through the chapter.
 */
object ParagraphMatch {

    private val WORD = Regex("[\\p{L}\\p{N}]+")

    /** Share of the words a paragraph must have in common to count as the same one. */
    private const val MIN_SIMILARITY = 0.5

    private fun words(text: String) = WORD.findAll(text.lowercase()).map { it.value }.toSet()

    /**
     * The index in [pieces] for the paragraph [text], which was at [fraction] (0..1) of
     * its own chapter. [text] may be empty when only the share is known.
     */
    fun indexIn(pieces: List<String>, text: String, fraction: Float): Int {
        if (pieces.isEmpty()) return 0
        val byShare = (fraction.coerceIn(0f, 1f) * pieces.lastIndex).roundToInt()
        val wanted = words(text)
        if (wanted.size < 3) return byShare
        var best = -1
        var bestScore = 0.0
        pieces.forEachIndexed { i, piece ->
            val have = words(piece)
            if (have.isEmpty()) return@forEachIndexed
            val common = wanted.count { it in have }
            val similarity = common.toDouble() / maxOf(wanted.size, have.size)
            // Equal matches: the one nearest the expected place.
            val score = similarity - abs(i - byShare) * 1e-6
            if (score > bestScore) {
                best = i
                bestScore = score
            }
        }
        return if (best >= 0 && bestScore >= MIN_SIMILARITY) best else byShare
    }
}
