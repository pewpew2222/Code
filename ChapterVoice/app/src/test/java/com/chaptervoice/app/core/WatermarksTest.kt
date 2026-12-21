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
    fun namesOfKnownSites() {
        assertEquals(listOf("He nodded."), strip("He ◇ Wuxiaworld ◇ nodded."))
        assertEquals(listOf("He nodded."), strip("He ★ WTR-LAB ★ nodded."))
        assertEquals(listOf("He smiled. Then he left."), strip("He smiled. Support us on Royal Road! Then he left."))
        // A site given by the app (the chapter's own site, the sites listed in it).
        assertEquals(listOf("He nodded."), Watermarks.strip(listOf("He ◆ Moonlit Tales ◆ nodded."), listOf("moonlittales.com")))
    }

    @Test
    fun aSitesNameGoesWhereverItStands() {
        assertEquals(listOf("The deputy chief nodded."), strip("The Novelight deputy chief nodded."))
        assertEquals(listOf("He drew his sword."), strip("He drew his sword. novelight.com"))
        assertEquals(listOf("He looked up."), strip("He looked up. ◆ WTR-LAB ◆"))
        // Two ordinary words stay: "Royal Road" can be a place in the story.
        assertEquals(listOf("They rode down the Royal Road."), strip("They rode down the Royal Road."))
    }

    @Test
    fun aNameSpelledOutLetterByLetterGoes() {
        assertEquals(
            listOf("\u201cDoes that mean\u2026 you know nothing about it?\u201d", "He read n o v e l s."),
            Watermarks.strip(listOf(
                "\u201cDoes [N O V E L I G H T] that mean\u2026 you know nothing about it?\u201d",
                "He read n o v e l s.",
            )),
        )
        assertEquals(listOf("She nodded."), Watermarks.strip(listOf("She n.o.v.e.l.i.g.h.t nodded.")))
        assertEquals(listOf("The sign said H E L L O W O R L D."), Watermarks.strip(listOf("The sign said H E L L O W O R L D.")))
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
