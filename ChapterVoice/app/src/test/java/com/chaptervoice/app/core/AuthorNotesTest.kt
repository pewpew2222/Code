package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AuthorNotesTest {
    private val story = List(8) { "The story went on, paragraph ${it + 1}." }

    @Test
    fun editorsNotesAtTheEndAreLeftOut() {
        val chapter = story + listOf(
            "It would be worth it in the end.",
            "Editor's Notes:",
            " This seems to be a typo in the raws as the chapter where Bjorn got the essence showed it at +40.",
            "Thanks to ThatCoolGuy for commissioning the chapter!",
        )
        assertEquals(story + "It would be worth it in the end.", AuthorNotes.strip(chapter))
    }

    @Test
    fun noteParagraphsAndAsidesAreLeftOut() {
        val chapter = listOf(
            "TL Note: Oppa means older brother.",
            "\"Oppa!\" she called. (T/N: Oppa means older brother.) He turned.",
            "A/N: Sorry for the late chapter!",
            "TN: raws were unclear here.",
        ) + story + listOf("Thanks for reading!", "Please support us on Patreon for advance chapters.")
        assertEquals(listOf("\"Oppa!\" she called. He turned.") + story, AuthorNotes.strip(chapter))
    }

    @Test
    fun theStoryStays() {
        val chapter = listOf(
            "An arrow—no, a spear—flew past him.",
            "Ed: he was called Ed by his friends.",
            "Thanks to the barrier, they survived the blast.",
            "Thanks to you for saving me, she said.",
            "He read the notes on the table.",
            "The editor of the newspaper frowned (he always did).",
        ) + story
        assertEquals(chapter, AuthorNotes.strip(chapter))
    }

    @Test
    fun aNotesHeaderNearTheStartTakesOnlyItsNote() {
        val chapter = listOf("Translator's Note", "Sorry for the delay.") + story
        assertEquals(story, AuthorNotes.strip(chapter))
    }
}
