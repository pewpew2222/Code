package com.chaptervoice.app.core

import org.jsoup.nodes.Document
import java.net.URI

/**
 * Finds chapter N of a book on a site, from the book's page there: a link that names
 * the chapter, or else the address of another chapter with its number changed.
 */
object ChapterLocator {

    /** A chapter in the address: "chapter-470", "ch_12", "/c470". */
    private val NUMBER_IN_URL = Regex("(?:chapter|chap|ch|episode|ep|c)[-_/]?(\\d+)(?!\\d)", RegexOption.IGNORE_CASE)

    /** "Read first chapter", "Start reading", "Read now": the first chapter. */
    private val FIRST = Regex("^\\s*(?:read|start reading|begin|read now|first chapter|read first|read chapter 1|start)\\b", RegexOption.IGNORE_CASE)

    /** The chapter of a link: from its text ("Chapter 470: …"), else from its address. */
    fun numberOf(text: String, url: String): Int? =
        NextChapterResolver.chapterNumberIn(text)
            ?: text.trim().takeIf { it.matches(Regex("\\d{1,5}(?:[.:)\\s].*)?")) }?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }
            ?: NUMBER_IN_URL.findAll(path(url)).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()

    private fun path(url: String) = runCatching { URI(url).path.orEmpty() }.getOrDefault("")

    private fun host(url: String) = runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

    /** Links on the book's page to its chapters, with their numbers. */
    fun chapterLinks(doc: Document, bookUrl: String): List<Pair<Int, String>> {
        val site = host(bookUrl)
        val bookPath = path(bookUrl).trimEnd('/')
        return doc.select("a[href]").mapNotNull { a ->
            val url = a.absUrl("href").substringBefore('#')
            if (!url.startsWith("http") || host(url) != site || url.trimEnd('/') == bookUrl.trimEnd('/')) return@mapNotNull null
            val text = a.text().ifBlank { a.attr("title") }
            val number = numberOf(text, url)
                ?: if (FIRST.containsMatchIn(text) && path(url).length > bookPath.length) 1 else null
            number?.takeIf { it in 0..99_999 }?.let { it to url }
        }.distinctBy { it.second }
    }

    /** Where chapter [number] probably is: the link naming it, else a guess, else null. */
    data class Found(val url: String, val certain: Boolean)

    fun locate(doc: Document, bookUrl: String, number: Int): Found? {
        val links = chapterLinks(doc, bookUrl)
        links.firstOrNull { it.first == number }?.let { return Found(it.second, certain = true) }
        // Another chapter's address with the number changed. Prefer a chapter whose number
        // appears in its address, so the right number is replaced.
        val sample = links.firstOrNull { (n, url) -> Regex("(?<!\\d)$n(?!\\d)").containsMatchIn(path(url)) } ?: return null
        val guess = NextChapterResolver.urlForChapter(sample.second, number, sample.first) ?: return null
        return Found(guess, certain = false)
    }

    /** A chapter address from one of the same site: [known] is chapter [knownNumber]. */
    fun fromKnown(known: String, knownNumber: Int, number: Int): String? =
        if (knownNumber == number) known else NextChapterResolver.urlForChapter(known, number, knownNumber)

    /**
     * Whether a fetched page is chapter [number]: its heading or title names that
     * chapter, or it names none but has the text of a chapter.
     */
    fun isChapter(chapter: Chapter, number: Int): Boolean {
        val named = listOf(chapter.heading, chapter.title, chapter.pageTitle)
            .firstNotNullOfOrNull { NextChapterResolver.chapterNumberIn(it) }
        return if (named != null) named == number else chapter.paragraphs.size >= 8
    }

    /** The chapter number the reader is at in a book, from its title or address. */
    fun currentNumber(title: String, url: String): Int? =
        NextChapterResolver.chapterNumberIn(title) ?: numberOf("", url)
}
