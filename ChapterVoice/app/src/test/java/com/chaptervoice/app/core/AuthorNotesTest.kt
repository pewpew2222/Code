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
    fun footnotesAreLeftOut() {
        val chapter = listOf(
            "\"Oppa[1]!\" she called, holding the jeon [2].",
            "He bowed to the sect leader¹ and left.",
        ) + story + listOf(
            "[1] Oppa means older brother.",
            "[2]: A savoury pancake.",
            "¹ The head of a martial sect.",
        )
        assertEquals(
            listOf("\"Oppa!\" she called, holding the jeon.", "He bowed to the sect leader and left.") + story,
            AuthorNotes.strip(chapter),
        )
        // A list of notes in the middle of the chapter, with no marks in the text (from novelphoenix).
        val middle = story + listOf(
            "[2] : Though it is indeed an important reason, I hope he will realize/accept that he now has more reasons than just that in this life. Totally shipping.",
            "[3] : I wish I could be physically present at their wedding to hug them. They’re so cute",
            "[4] : What a scene.",
        ) + story + story
        assertEquals(story + story + story, AuthorNotes.strip(middle))
        // Numbered without brackets, at the end of the chapter (also from novelphoenix).
        val bare = story + listOf(
            "It seems there’s a kind of compatibility even in relying on someone.",
            "1 : Lol, he ate everything XDXDXD",
            "2 : Agreed. Too many heroes were betrayed by their companions at the last moment.",
        )
        assertEquals(story + "It seems there’s a kind of compatibility even in relying on someone.", AuthorNotes.strip(bare))
        // One note at the very end, with a no-break space after the colon (chapter 92).
        val single = story + listOf("Far away, a golden light was walking towards the horizon.", "1:\u00A0That’s how you realize that your opinion was not needed.")
        assertEquals(story + "Far away, a golden light was walking towards the horizon.", AuthorNotes.strip(single))
        assertEquals(story + "Far away.", AuthorNotes.strip(story + listOf("Far away.", "\u200B1: That’s how.")))
        // As on the real chapter 92: the note, then an empty "[1]:" line last.
        assertEquals(story + "Far away.", AuthorNotes.strip(story + listOf("Far away.", "1: That’s how you realize it.", "[1]:")))
        // Plain numbers after a sentence point to the numbered notes (chapter 93).
        val plainMarks = listOf(
            "“Yet you have this much popularity...” 1",
            "“My life became just as rigid.” 2 He paused.",
            "Seo Daeryong was no exception. 3",
            "He counted to 4. 5 men came.",
        ) + story + listOf(
            "1: It’s natural to fear an unknown path.",
            "2: It reflects what Jeong Dae said.",
            "3: Soma is a great game.",
        )
        assertEquals(
            listOf("“Yet you have this much popularity...”", "“My life became just as rigid.” He paused.", "Seo Daeryong was no exception.", "He counted to 4. 5 men came.") + story,
            AuthorNotes.strip(plainMarks),
        )
        // A lone "3: ..." inside the story stays.
        val lone = story + listOf("3: the number of times he had died.") + story
        assertEquals(lone, AuthorNotes.strip(lone))
        // Square brackets of the story stay.
        val game = listOf("[Skill: Fireball] was ready.", "[Level 2] reached.", "He had 3 [silver] coins.")
        assertEquals(game, AuthorNotes.strip(game))
    }

    @Test
    fun editorAsidesInParenthesesAreLeftOut() {
        assertEquals(
            listOf("It seemed impossible to walk there.", "The walls were swaying.", "He nodded."),
            AuthorNotes.strip(listOf(
                "It seemed impossible to walk there. (EN: Oh, the Mirror Dimension from Dr Strange !!! Good old times, these days the MCU is growing worse on quality)",
                "The walls were swaying. [Ed: classic]",
                "He nodded. (PR note: fixed a typo)",
            )),
        )
        // Brackets that are part of the story stay.
        val story = listOf("He smiled (a rare thing) and left.", "[Skill: Fireball] was ready.", "(Enough: he had seen enough.)")
        assertEquals(story, AuthorNotes.strip(story))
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
    fun aNotesHeadingNearTheStartGoesAlone() {
        val chapter = listOf("Translator's Note", "Sorry for the delay.") + story
        assertEquals(listOf("Sorry for the delay.") + story, AuthorNotes.strip(chapter))
    }

    @Test
    fun aNoteNearTheEndTakesAtMostFiveParagraphsAndStopsWhereTheStoryGoesOn() {
        val note = List(7) { "Note line ${it + 1}." }
        assertEquals(story + note.drop(5), AuthorNotes.strip(story + "Editor's Notes:" + note))
        val more = listOf("Editor's note:", "The raws had a typo here.", "***", "The fight went on.", "\"Run!\" he shouted.")
        assertEquals(story + listOf("***", "The fight went on.", "\"Run!\" he shouted."), AuthorNotes.strip(story + more))
        val dialogue = listOf("TL Notes:", "Oppa means older brother.", "\"Wait,\" she said.", "He waited.")
        assertEquals(story + listOf("\"Wait,\" she said.", "He waited."), AuthorNotes.strip(story + dialogue))
    }

    @Test
    fun aNoteAfterTheLastSeparatorGoes() {
        val note = listOf(
            "<",
            "No, the project isn't continuing.",
            "This was the advanced chapter for the Ko-fi subscribers. As someone emailed asking about it, here it is.",
            "Sorry if some of you got your hopes up.",
        )
        assertEquals(story, AuthorNotes.strip(story + note))
        // A scene break before more story stays.
        val scene = listOf("***", "The next morning, they left the city.", "\"Let's go,\" he said.")
        assertEquals(story + scene, AuthorNotes.strip(story + scene))
    }

    @Test
    fun aNoteAtTheEndWithoutSeparatorGoesToo() {
        val note = listOf(
            "No, the project isn't continuing.",
            "This was the advanced chapter for the Ko-fi subscribers. As someone emailed asking about it, here it is.",
            "Sorry if some of you got your hopes up.",
        )
        assertEquals(story, AuthorNotes.strip(story + note))
        // Story about a project or a release stays when nothing clearly says it is a note.
        val plot = listOf("The project was his life's work.", "He smiled.")
        assertEquals(story + plot, AuthorNotes.strip(story + plot))
        val ending = listOf("He looked at the translator and sighed.", "Then he left.")
        assertEquals(story + ending, AuthorNotes.strip(story + ending))
    }

    @Test
    fun otherSeparatorsAndOneOnTheNotesFirstLine() {
        val note = listOf("No, the project isn't continuing.", "This was the advanced chapter for the Ko-fi subscribers.")
        for (mark in listOf("＜", "〈", "《", "<<<", "* * *".replace(" ", ""))) {
            assertEquals(mark, story, AuthorNotes.strip(story + mark + note))
        }
        val joined = listOf("< No, the project isn't continuing.", "This was the advanced chapter for the Ko-fi subscribers.")
        assertEquals(story, AuthorNotes.strip(story + joined))
        // A game window at the end is story, not a separator.
        val window = listOf("<Quest: Support the project. Reward: 50 gold.>", "He accepted.")
        assertEquals(story + window, AuthorNotes.strip(story + window))
    }
}
