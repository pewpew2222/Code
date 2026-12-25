package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class HideParagraphTest {
    @Test
    fun aHiddenParagraphIsNotRead() {
        // Hidden as shown in the player, i.e. after the rules ran; a general rule runs after it.
        val shown = "\u201cTranslator: Robert. Support us on Ko-fi!\u201d"
        val rules = TextCleaner.Pronunciation(
            listOf(TextCleaner.Replacement(shown, ""), TextCleaner.Replacement("Bob", "Robert")),
            numberRule = false,
        )
        assertEquals("", TextCleaner.clean("\u201cTranslator: Bob. Support us on Ko-fi!\u201d", "en", rules).trim())
        assertEquals("", TextCleaner.clean(shown, "en", rules).trim())
        assertEquals("He met Robert.", TextCleaner.clean("He met Bob.", "en", rules))
    }
}
