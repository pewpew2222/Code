package com.chaptervoice.app.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.net.URI

/** A book read from a file: its chapters as paragraphs, ready to be read aloud. */
data class ParsedBook(
    val title: String,
    val author: String,
    val chapters: List<ParsedChapter>,
    val cover: ByteArray? = null,
    val coverExtension: String = "jpg",
    /** The language the file declares, if any. */
    val language: String? = null,
)

data class ParsedChapter(val title: String, val paragraphs: List<String>)

class LocalBookException(message: String) : Exception(message)

/** Reads EPUB and plain text books. */
object LocalBookParser {

    // ---------------------------------------------------------------- EPUB

    /**
     * An EPUB from its files ([entries]: path in the zip -> bytes). Chapters follow the
     * book's reading order (spine); files the table of contents does not name (a chapter
     * split over several files) are joined to the chapter before them.
     */
    fun epub(entries: Map<String, ByteArray>, fallbackTitle: String): ParsedBook {
        if (entries.keys.any { it.equals("META-INF/rights.xml", ignoreCase = true) } || hasEncryptedText(entries)) {
            throw LocalBookException("drm")
        }
        val container = entries["META-INF/container.xml"]?.let { xml(String(it)) }
            ?: throw LocalBookException("not an epub")
        val opfPath = container.selectFirst("rootfile[full-path]")?.attr("full-path")
            ?: throw LocalBookException("not an epub")
        val opf = entries[opfPath]?.let { xml(String(it)) } ?: throw LocalBookException("not an epub")
        val base = opfPath.substringBeforeLast('/', "")

        val title = opf.selectFirst("metadata > dc|title, metadata > title")?.text()?.trim().orEmpty().ifEmpty { fallbackTitle }
        val author = opf.select("metadata > dc|creator, metadata > creator").joinToString(", ") { it.text().trim() }
        val language = opf.selectFirst("metadata > dc|language, metadata > language")?.text()?.trim()?.ifEmpty { null }

        data class Item(val id: String, val path: String, val type: String, val properties: String)
        val items = opf.select("manifest > item").map {
            Item(it.attr("id"), resolve(base, it.attr("href")), it.attr("media-type"), it.attr("properties"))
        }
        val byId = items.associateBy { it.id }

        // Table of contents: file -> chapter name (EPUB 3 nav, else EPUB 2 NCX).
        val toc = LinkedHashMap<String, String>()
        items.firstOrNull { "nav" in it.properties.split(' ') }?.let { nav ->
            entries[nav.path]?.let { bytes ->
                val doc = Jsoup.parse(String(bytes), "")
                val list = doc.selectFirst("nav[epub|type=toc], nav[epub:type=toc]") ?: doc.selectFirst("nav")
                list?.select("a[href]")?.forEach { a ->
                    val path = resolve(nav.path.substringBeforeLast('/', ""), a.attr("href").substringBefore('#'))
                    toc.putIfAbsent(path, a.text().trim())
                }
            }
        }
        if (toc.isEmpty()) {
            val ncxId = opf.selectFirst("spine")?.attr("toc").orEmpty()
            val ncx = byId[ncxId] ?: items.firstOrNull { it.type == "application/x-dtbncx+xml" }
            ncx?.let { item ->
                entries[item.path]?.let { bytes ->
                    xml(String(bytes)).select("navPoint").forEach { point ->
                        val src = point.selectFirst("content")?.attr("src") ?: return@forEach
                        val label = point.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                        toc.putIfAbsent(resolve(item.path.substringBeforeLast('/', ""), src.substringBefore('#')), label)
                    }
                }
            }
        }

        val chapters = mutableListOf<ParsedChapter>()
        opf.select("spine > itemref").forEach { ref ->
            val item = byId[ref.attr("idref")] ?: return@forEach
            if (!item.type.contains("html") && !item.path.endsWith("html", ignoreCase = true)) return@forEach
            val bytes = entries[item.path] ?: return@forEach
            val doc = Jsoup.parse(String(bytes), "file:///" + item.path)
            val extracted = ContentExtractor.extract(doc)
            val paragraphs = extracted.paragraphs.ifEmpty { plainParagraphs(doc) }
            val named = toc[item.path]?.takeIf { it.isNotBlank() }
            if (paragraphs.isEmpty()) return@forEach
            if (named == null && toc.isNotEmpty() && chapters.isNotEmpty() && item.path !in toc) {
                // The rest of the chapter before, in its own file.
                val last = chapters.removeAt(chapters.lastIndex)
                chapters += last.copy(paragraphs = last.paragraphs + paragraphs)
                return@forEach
            }
            val name = named ?: extracted.title.ifBlank { doc.title().trim() }.ifBlank { "Kapitel ${chapters.size + 1}" }
            chapters += ParsedChapter(name, paragraphs)
        }
        if (chapters.isEmpty()) throw LocalBookException("no text")

        // Cover: EPUB 3 "cover-image", else EPUB 2 <meta name="cover">, else an image named cover.
        val coverItem = items.firstOrNull { "cover-image" in it.properties.split(' ') }
            ?: opf.selectFirst("meta[name=cover]")?.attr("content")?.let { byId[it] }
            ?: items.firstOrNull { it.type.startsWith("image/") && it.path.contains("cover", ignoreCase = true) }
        val cover = coverItem?.let { entries[it.path] }
        val ext = coverItem?.path?.substringAfterLast('.', "jpg")?.lowercase() ?: "jpg"
        return ParsedBook(title, author, chapters, cover, ext, language)
    }

    /** Text files encrypted beyond font obfuscation: the book has DRM. */
    private fun hasEncryptedText(entries: Map<String, ByteArray>): Boolean {
        val encryption = entries["META-INF/encryption.xml"] ?: return false
        return xml(String(encryption)).select("CipherReference, enc|CipherReference").any {
            val uri = it.attr("URI").lowercase()
            uri.endsWith("html") || uri.endsWith(".htm") || uri.endsWith(".xml")
        }
    }

    private fun xml(text: String): Document = Jsoup.parse(text, "", Parser.xmlParser())

    private fun plainParagraphs(doc: Document): List<String> =
        doc.body()?.select("p, h1, h2, h3, li, div:not(:has(p, div))")?.map { it.text().trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    internal fun resolve(base: String, href: String): String {
        val decoded = runCatching { java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)
        if (base.isEmpty()) return normalize(decoded)
        return normalize("$base/$decoded")
    }

    private fun normalize(path: String): String {
        val parts = ArrayDeque<String>()
        path.split('/').forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }

    // ---------------------------------------------------------------- text

    private val TEXT_HEADING = Regex(
        "^\\s*(?:(?:chapter|kapitel|chap\\.?|ch\\.?|episode|prologue|epilogue|prolog|epilog)\\b.{0,80}|第[0-9零一二三四五六七八九十百千]+[章节回].{0,40}|\\d{1,4}[.:]\\s+\\S.{0,60})$",
        RegexOption.IGNORE_CASE,
    )
    private const val WORDS_PER_PART = 3000

    /**
     * A plain text book. Lines like "Chapter 12: …" start chapters; without them the
     * text is cut into parts of about [WORDS_PER_PART] words. Lines wrapped at a fixed
     * width are joined back into paragraphs.
     */
    fun text(content: String, fallbackTitle: String): ParsedBook {
        val lines = content.replace("\r\n", "\n").replace('\r', '\n').replace("﻿", "").split('\n')
        val paragraphs = joinWrapped(lines)
        if (paragraphs.isEmpty()) throw LocalBookException("no text")

        val chapters = mutableListOf<ParsedChapter>()
        var title: String? = null
        var current = mutableListOf<String>()
        val headings = paragraphs.count { TEXT_HEADING.matches(it) }
        if (headings >= 2) {
            paragraphs.forEach { p ->
                if (TEXT_HEADING.matches(p)) {
                    if (current.isNotEmpty()) chapters += ParsedChapter(title ?: "Början", current)
                    title = p.trim()
                    current = mutableListOf()
                } else {
                    current += p
                }
            }
            if (current.isNotEmpty()) chapters += ParsedChapter(title ?: "Början", current)
        } else {
            var words = 0
            paragraphs.forEach { p ->
                current += p
                words += p.count { it == ' ' } + 1
                if (words >= WORDS_PER_PART) {
                    chapters += ParsedChapter("Del ${chapters.size + 1}", current)
                    current = mutableListOf()
                    words = 0
                }
            }
            if (current.isNotEmpty()) chapters += ParsedChapter("Del ${chapters.size + 1}", current)
        }
        return ParsedBook(fallbackTitle, "", chapters)
    }

    /**
     * Paragraphs from lines. When blank lines separate paragraphs and most lines are
     * short (wrapped at a fixed width), the lines between blank lines are one paragraph;
     * otherwise every line is its own paragraph.
     */
    private fun joinWrapped(lines: List<String>): List<String> {
        val filled = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val blanks = lines.count { it.isBlank() }
        val shortLines = filled.count { it.length in 40..90 }
        val wrapped = blanks > 0 && filled.size > 20 && shortLines > filled.size * 0.6
        if (!wrapped) return filled
        val result = mutableListOf<String>()
        val block = StringBuilder()
        lines.forEach { line ->
            if (line.isBlank()) {
                if (block.isNotEmpty()) result += block.toString().trim()
                block.setLength(0)
            } else if (TEXT_HEADING.matches(line.trim())) {
                if (block.isNotEmpty()) result += block.toString().trim()
                block.setLength(0)
                result += line.trim()
            } else {
                block.append(line.trim()).append(' ')
            }
        }
        if (block.isNotEmpty()) result += block.toString().trim()
        return result
    }

    /** The scheme of addresses of chapters in imported books: localbook://<id>/<chapter>. */
    const val SCHEME = "localbook"

    fun chapterUrl(id: String, index: Int) = "$SCHEME://$id/$index"

    fun isLocal(url: String?) = url?.startsWith("$SCHEME://") == true

    /** (book id, chapter index) of a local chapter address, or null. */
    fun parseUrl(url: String): Pair<String, Int>? {
        if (!isLocal(url)) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val id = uri.host ?: return null
        val index = uri.path.orEmpty().trim('/').toIntOrNull() ?: 0
        return id to index
    }
}
