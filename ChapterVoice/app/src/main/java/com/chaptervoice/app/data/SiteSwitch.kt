package com.chaptervoice.app.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.chaptervoice.app.AppSettings
import com.chaptervoice.app.core.BookKey
import com.chaptervoice.app.core.Chapter
import com.chaptervoice.app.core.ChapterFetcher
import com.chaptervoice.app.core.ChapterLocator
import com.chaptervoice.app.core.NextMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

/** Chapter [number] found on another site, ready to switch to. */
data class FoundChapter(val site: String, val url: String, val title: String, val number: Int, val bookUrl: String)

/** Moves a book in the library to another site that has it, at the same chapter. */
object SiteSwitch {
    private const val TIMEOUT_MS = 25_000L

    fun siteOf(url: String): String = runCatching { URI(url).host.orEmpty().removePrefix("www.") }.getOrDefault("")

    private fun fetcher(context: Context): ChapterFetcher {
        val agent = runCatching { WebSettings.getDefaultUserAgent(context.applicationContext) }.getOrDefault("Mozilla/5.0")
        return ChapterFetcher(agent) { runCatching { CookieManager.getInstance().getCookie(it) }.getOrNull() }
    }

    private fun fetchChapter(fetcher: ChapterFetcher, url: String, number: Int): Chapter? =
        runCatching { fetcher.fetch(url, NextMode.AUTO) }.getOrNull()?.takeIf { ChapterLocator.isChapter(it, number) }

    /** Chapter [number] on the site of [copy], worked out from a chapter known there. */
    suspend fun findFromCopy(context: Context, copy: SiteCopy, number: Int): FoundChapter? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(TIMEOUT_MS) {
            val fetcher = fetcher(context)
            ChapterLocator.fromKnown(copy.chapterUrl, copy.chapterNumber, number)?.let { url ->
                fetchChapter(fetcher, url, number)?.let { return@withTimeoutOrNull FoundChapter(copy.site, it.url, it.title, number, copy.bookUrl) }
            }
            if (copy.bookUrl.isNotEmpty()) findOnBookPage(fetcher, copy.bookUrl, number) else null
        }
    }

    /** Chapter [number] of the book whose page on its site is [bookUrl]. */
    suspend fun findOnSite(context: Context, bookUrl: String, number: Int): FoundChapter? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(TIMEOUT_MS) { findOnBookPage(fetcher(context), bookUrl, number) }
    }

    private fun findOnBookPage(fetcher: ChapterFetcher, bookUrl: String, number: Int): FoundChapter? {
        val doc = runCatching { fetcher.fetchDocument(bookUrl) }.getOrNull() ?: return null
        val found = ChapterLocator.locate(doc, bookUrl, number) ?: return null
        val chapter = fetchChapter(fetcher, found.url, number) ?: return null
        return FoundChapter(siteOf(chapter.url), chapter.url, chapter.title, number, bookUrl)
    }

    /**
     * Moves [book] to [found] in the library, with its settings, and remembers the site
     * it leaves. Returns the address to play.
     */
    fun moveTo(context: Context, book: Book, found: FoundChapter): String {
        val newKey = BookKey.of(found.url) ?: return found.url
        val number = ChapterLocator.currentNumber(book.lastChapterTitle, book.lastChapterUrl)
        val leaving = number?.let {
            val site = siteOf(book.lastChapterUrl)
            val known = book.copies.firstOrNull { c -> c.site == site }
            SiteCopy(site, book.lastChapterUrl, it, known?.bookUrl.orEmpty())
        }
        BookStore.get(context).moveToSite(
            oldKey = book.key,
            newKey = newKey,
            chapterUrl = found.url,
            chapterTitle = found.title,
            leaving = leaving,
            arriving = SiteCopy(found.site, found.url, found.number, found.bookUrl),
        )
        AppSettings(context).moveBook(book.key, newKey)
        return found.url
    }
}
