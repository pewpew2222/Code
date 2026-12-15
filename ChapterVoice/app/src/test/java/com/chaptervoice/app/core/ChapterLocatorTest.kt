package com.chaptervoice.app.core

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Finding the chapter the reader is at on another site's book page. */
class ChapterLocatorTest {

    private fun page(body: String, url: String) = Jsoup.parse("<html><body>$body</body></html>", url)

    @Test
    fun aLinkNamingTheChapterIsUsed() {
        val book = "https://novelsite.com/book/shadow-slave"
        val doc = page(
            """<a href="/book/shadow-slave/chapter-1">Chapter 1 - Nightmare Begins</a>
               <a href="/book/shadow-slave/chapter-469">Chapter 469: Old Friends</a>
               <a href="/book/shadow-slave/chapter-470">Chapter 470: Cold Steel</a>
               <a href="https://other.com/book/x/chapter-470">Chapter 470 elsewhere</a>""",
            book,
        )
        assertEquals(ChapterLocator.Found("https://novelsite.com/book/shadow-slave/chapter-470", true), ChapterLocator.locate(doc, book, 470))
    }

    @Test
    fun otherwiseAnotherChaptersAddressWithTheNumberChanged() {
        // The list shows only the first and the latest chapters.
        val book = "https://site.net/novel/12345"
        val doc = page(
            """<a href="/novel/12345/read-first">Read first chapter</a>
               <a href="/novel/12345/c1001.html">Chapter 1001</a>""",
            book,
        )
        val found = ChapterLocator.locate(doc, book, 470)!!
        assertEquals("https://site.net/novel/12345/c470.html", found.url)
        assertFalse(found.certain)
    }

    @Test
    fun noChapterLinksNoGuess() {
        val book = "https://site.net/novel/abc"
        assertNull(ChapterLocator.locate(page("<a href='/about'>About</a>", book), book, 5))
    }

    @Test
    fun fromAKnownChapterOnTheSameSite() {
        assertEquals("https://a.com/b/chapter-470", ChapterLocator.fromKnown("https://a.com/b/chapter-12", 12, 470))
        assertEquals("https://a.com/b/123/chapter-470", ChapterLocator.fromKnown("https://a.com/b/123/chapter-12", 12, 470))
    }

    @Test
    fun thePageMustBeThatChapter() {
        val text = List(10) { "Paragraph $it of the chapter." }
        assertTrue(ChapterLocator.isChapter(Chapter("u", "Chapter 470: Cold Steel", text, null), 470))
        assertFalse(ChapterLocator.isChapter(Chapter("u", "Chapter 1: Start", text, null), 470))
        // No number shown: a page with the text of a chapter counts.
        assertTrue(ChapterLocator.isChapter(Chapter("u", "Cold Steel", text, null), 470))
        assertFalse(ChapterLocator.isChapter(Chapter("u", "Not found", listOf("Sorry."), null), 470))
    }

    @Test
    fun theCurrentChapterNumber() {
        assertEquals(470, ChapterLocator.currentNumber("Chapter 470 - Cold Steel", "https://x.com/b/abc"))
        assertEquals(88, ChapterLocator.currentNumber("Cold Steel", "https://x.com/b/chapter-88"))
    }
}
