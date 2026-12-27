package com.chaptervoice.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingLookTest {
    @Test
    fun theLookIsKeptAsSaved() {
        val look = ReadingLook(fontSize = 23, lineSpacing = 1.9f, colors = "sepia", width = "narrow", font = "sans", justify = true)
        assertEquals(look, ReadingLook.decode(look.encode()))
        assertEquals(ReadingLook(), ReadingLook.decode(null))
        assertEquals(ReadingLook(), ReadingLook.decode("broken"))
    }
}
