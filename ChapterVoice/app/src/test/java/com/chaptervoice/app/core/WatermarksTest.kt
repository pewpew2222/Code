package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WatermarksTest {

    private fun strip(vararg p: String) = Watermarks.strip(p.toList())

    @Test
    fun aSitesMarkInsideASentence() {
        assertEquals(
            listOf("The bespectacled man next to the deputy chief."),
            strip("The bespectacled man next to the ◆ Novelight ◆ (Only on Novelight) deputy chief."),
        )
        assertEquals(listOf("He drew his sword and charged."), strip("He drew his sword (read on site.com) and charged."))
    }

    @Test
    fun sentencesSendingTheReaderToASite() {
        assertEquals(
            listOf("He smiled. Then he left."),
            strip("He smiled. Read the latest chapters at novelsite.com. Then he left."),
        )
        assertEquals(emptyList<String>(), strip("This chapter was stolen from novelight.net, please support the translator."))
    }

    @Test
    fun theStoryStaysAsWritten() {
        val story = listOf(
            "She read the letter on the table and frowned.",
            "★ Legendary ★ items were rare.",
            "\"Visit the shop on the corner,\" he said.",
            "He went to visit his mother.",
            "[Skill: Fireball]",
            "The novel lay on the desk.",
        )
        assertEquals(story, Watermarks.strip(story))
    }
}
