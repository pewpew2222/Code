package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ParagraphMatchTest {

    private val chapter = listOf(
        "Chapter 470: Cold Steel",
        "Sunny opened his eyes and looked at the grey sky above the ruined city.",
        "Nephis stood a few steps away, her sword already drawn and glowing faintly.",
        "\"We have to move,\" she said quietly. \"They are coming.\"",
        "He nodded and rose to his feet, ignoring the pain in his shoulder.",
        "The two of them ran toward the broken bridge as the first screams echoed behind them.",
    )

    @Test
    fun theSameParagraphIsFoundEvenWithOtherSplitsAndWording() {
        // Another site: no heading, an extra note first, slightly different words.
        val other = listOf(
            "Translator: Someone",
            "Sunny opened his eyes and looked at the gray sky above the ruined city.",
            "Nephis stood a few steps away, her sword already drawn, glowing faintly.",
            "\"We must move,\" she said quietly. \"They're coming.\"",
            "He nodded and rose to his feet, ignoring the pain in his shoulder.",
            "The two of them ran toward the broken bridge as the first screams echoed behind them.",
        )
        assertEquals(2, ParagraphMatch.indexIn(other, chapter[2], 2f / 5))
        assertEquals(4, ParagraphMatch.indexIn(other, chapter[4], 4f / 5))
    }

    @Test
    fun aDifferentTranslationFallsBackToTheShare() {
        val other = List(20) { "Completely different words number $it here." }
        assertEquals(10, ParagraphMatch.indexIn(other, chapter[3], 0.5f))
        assertEquals(19, ParagraphMatch.indexIn(other, "", 1f))
    }
}
