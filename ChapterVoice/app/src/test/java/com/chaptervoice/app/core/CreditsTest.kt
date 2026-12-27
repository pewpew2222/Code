package com.chaptervoice.app.core

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class CreditsTest {
    @Test
    fun creditsAndTheRepeatedTitleAtTheStartGo() {
        val story = (1..12).joinToString("") { "<p>Story sentence number $it goes on for a while so that it counts as text.</p>" }
        val html = """
            <html><head><title>Chapter 25 : You’ve Found the Right Place</title></head><body>
            <h1>Chapter 25 : You’ve Found the Right Place</h1>
            <div class="chapter-content">
              <p>Translator: FenrirTL</p>
              <p>Editor : TheBattleSage</p>
              <p>Editor Notes/Quality Checker: Saphartlantis</p>
              <p>Murim Term Consultant: Kopke</p>
              <p>=========================</p>
              <p>&lt; Chapter 25: You’ve Found the Right Place &gt;</p>
              <p>“What is it with that guy?”</p>
              $story
            </div></body></html>
        """.trimIndent()
        val result = ContentExtractor.extract(Jsoup.parse(html, "https://s.com/novel/x/chapter-25"))
        assertEquals("“What is it with that guy?”", result.paragraphs.first())
    }
}
