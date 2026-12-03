package com.chaptervoice.app.core

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class GluedHeadTest {
    private fun strip(title: String, vararg lines: String) = ContentExtractor.stripGluedHead(lines.toList(), title)

    @Test fun titleTwiceAndEditorGluedToFirstSentence() {
        assertEquals(
            listOf("At night, Yang Jian was reading a novel.", "He was lying on the bed."),
            strip(
                "Chapter 1 - 1 Reincarnated as a Dragon",
                "1: Reincarnated as a Dragon 1: Reincarnated as a Dragon Editor: Atlas Studios At night, Yang Jian was reading a novel.",
                "He was lying on the bed.",
            ),
        )
    }

    @Test fun withoutKnownTitle() {
        assertEquals(
            listOf("At night, Yang Jian was reading a novel."),
            strip("", "Chapter 3: The Egg Chapter 3: The Egg Translator: Nyoi_Bo Editor: Atlas Studios At night, Yang Jian was reading a novel."),
        )
    }

    @Test fun onlyTheHeadingAndCreditGoesAway() {
        assertEquals(listOf("Story."), strip("Chapter 2: Dawn", "2: Dawn Editor: Atlas Studios", "Story."))
    }

    @Test fun storyIsKept() {
        // A short chapter name without its number may be how the story starts.
        assertEquals(listOf("The Dragon woke up."), strip("Chapter 4: The Dragon", "The Dragon woke up."))
        // A character called Ed is no credit.
        assertEquals(listOf("Ed Smith said hello."), strip("Chapter 5: X", "Ed Smith said hello."))
        // Lines further down are not touched.
        val lines = arrayOf("a", "b", "c", "Editor: Atlas Studios said nothing.")
        assertEquals(lines.toList(), strip("Chapter 6: Y", *lines))
    }

    @Test fun throughTheExtractor() {
        val html = """
            <h1>Chapter 1 - 1 Reincarnated as a Dragon</h1>
            <div class="chapter-content"><p><span>1: Reincarnated as a Dragon</span> <span>1: Reincarnated as a Dragon</span>
            <span>Editor: Atlas Studios</span> At night, Yang Jian was reading a novel.</p>
            <p>He was lying on the bed, leaning on the pillow with his phone still charging.</p>
            <p>Suddenly, the surroundings dimmed and his vision immediately fell into endless darkness.</p></div>
        """.trimIndent()
        val result = ContentExtractor.extract(Jsoup.parse(html, "https://novelphoenix.com/book/dragon/chapter-1"))
        assertEquals("At night, Yang Jian was reading a novel.", result.paragraphs.first())
        assertEquals(3, result.paragraphs.size)
    }

    @Test fun nameFollowedByTheStory() {
        assertEquals(
            listOf("Hill was only half the size of Garen."),
            strip(
                "Chapter 2 - 2 Discovered Beautiful Eyes",
                "2: Discovered Beautiful Eyes 2: Discovered Beautiful Eyes Editor: Atlas Studios Hill was only half the size of Garen.",
            ),
        )
    }

    @Test fun noBreakSpaces() {
        assertEquals(
            listOf("Hill was only half the size of Garen."),
            strip("", "2:\u00A0Discovered Beautiful Eyes\u00A02: Discovered\u00A0Beautiful Eyes Editor:\u00A0Atlas Studios Hill was only half the size of Garen."),
        )
    }

    @Test fun headingNumberedTwice() {
        assertEquals(
            listOf("Similarly, as the strength of the fire giant spirit increased."),
            strip(
                "Chapter 218 - 182-each with their own plans",
                "Chapter 218: Chapter 182-each with their own plans",
                "Similarly, as the strength of the fire giant spirit increased.",
            ),
        )
        assertEquals(
            listOf("Story."),
            strip("Chapter 218 - 182-each with their own plans", "Chapter 218: Chapter 182-each with their own plans Editor: Atlas Studios", "Story."),
        )
    }

    @Test fun nameWrittenALittleDifferently() {
        val title = "Chapter 218 - 182-each with their own plans"
        // Other numbering, punctuation and case, glued to the story.
        assertEquals(
            listOf("Similarly, the fire giant grew."),
            strip(title, "Chapter 182: Each With Their Own Plans! Similarly, the fire giant grew."),
        )
        // In quotes, with a typo and a missing word.
        assertEquals(
            listOf("At night, he read."),
            strip(title, "182 “Each with their own plan” At night, he read."),
        )
        assertEquals(
            listOf("At night, he read."),
            strip(title, "Ch.182 - each with own plans At night, he read."),
        )
        // Name, then credit, then story.
        assertEquals(
            listOf("Hill was small."),
            strip("Chapter 2 - 2 Discovered Beautiful Eyes", "Chapter 2 – Discovered beautiful eyes. Editor: Atlas Studios Hill was small."),
        )
    }

    @Test fun storyThatOnlyResemblesTheNameIsKept() {
        // The words are there, but not at the start.
        assertEquals(listOf("He said each with their own plans would fail."), strip("Chapter 9 - Each With Their Own Plans", "He said each with their own plans would fail."))
        // Short name without number.
        assertEquals(listOf("Dawn came early."), strip("Chapter 3 - Dawn", "Dawn came early."))
        // Dialogue right after the name keeps its opening quote.
        assertEquals(listOf("“Hello,” he said."), strip("Chapter 4 - The Meeting", "4 The Meeting “Hello,” he said."))
    }
}
