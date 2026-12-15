package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Letters a site cut out of every word are put back. */
class RemovedLettersTest {

    private val dictionary by lazy {
        val assets = File("src/main/assets")
        TextCleaner.Dictionary.load(
            File(assets, "words_en.txt").readLines().asSequence(),
            File(assets, "acronyms_en.txt").readLines().asSequence(),
        )
    }

    private val chapter = listOf(
        "Of course I could come with you, he said, but the company would never allow it.",
        "Couldn't you at least try? she asked. The cold wind made her shiver as she pulled her cloak closer.",
        "He discovered that the account had been emptied a second time. It would cost them everything.",
        "Come on, she said. We have to become stronger before the competition starts in a few seconds.",
        "The council members were coming back from the conference, their faces full of concern.",
        "Nobody could control the crowd. The commander shouted, but his voice was lost in the noise.",
        "It was common knowledge that the corridor led to the old courtyard behind the college.",
        "He looked at the cold coffee in his cup and sighed. Of course nothing was ever simple.",
        "She smiled and walked toward the window. The sun was setting behind the mountains, painting the sky red and gold.",
        "They had walked for hours through the forest without speaking a single word to each other.",
        "When they finally reached the village, the people stared at them with suspicion and fear.",
        "The old man at the gate raised his hand and told them to wait until the elder arrived.",
        "Hours passed. The night grew darker, and somewhere far away a wolf howled at the moon.",
        "In the end, the elder appeared, leaning on a wooden staff, and studied them for a long time.",
        "Welcome, he finally said. You may rest here tonight, but tomorrow you must continue your journey.",
    )

    private fun fix(paragraphs: List<String>) = RemovedLetters.fix(paragraphs, dictionary::isWord)

    @Test
    fun allCoAreRestored() {
        val damaged = chapter.map { it.replace("co", "") }
        val fixed = fix(damaged)
        assertEquals(chapter, fixed)
    }

    @Test
    fun anUntouchedChapterStaysAsItIs() {
        assertEquals(chapter, fix(chapter))
        // A chapter that just happens to lack a letter ("z", "q") is not changed either.
        val plain = chapter.map { it.replace("Of course", "Sure") }
        assertEquals(plain, fix(plain))
    }

    @Test
    fun otherMissingLettersToo() {
        // Some sites cut other letters; the same check finds them. Short words that become
        // other words ("e" for "the") cannot all be known, but long ones are put back.
        val damaged = chapter.map { it.replace("ou", "") }
        val fixed = fix(damaged).joinToString(" ")
        for (word in listOf("could", "course", "council", "Nobody", "courtyard", "hours", "without", "journey", "toward")) {
            assert(word in fixed) { "$word missing: $fixed" }
        }
    }
}
