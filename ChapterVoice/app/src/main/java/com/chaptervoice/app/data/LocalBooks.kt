package com.chaptervoice.app.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.chaptervoice.app.core.Chapter
import com.chaptervoice.app.core.LanguageDetector
import com.chaptervoice.app.core.LocalBookException
import com.chaptervoice.app.core.LocalBookParser
import com.chaptervoice.app.core.ParsedBook
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** A book imported from a file, as stored by the app. */
data class LocalBook(
    val id: String,
    val title: String,
    val author: String,
    val chapterTitles: List<String>,
    val coverFile: String?,
    val language: String?,
)

/**
 * Books opened from files on the phone (EPUB, TXT). They are converted once into
 * chapters of plain paragraphs under the app's own files, so they read like any web
 * chapter: localbook://<id>/<n>, with next and previous chapter, offline.
 */
object LocalBooks {

    /** Larger files are refused rather than filling the memory. */
    private const val MAX_BYTES = 80L * 1024 * 1024

    private fun root(context: Context) = File(context.filesDir, "books")
    private fun dir(context: Context, id: String) = File(root(context), id)

    /**
     * Imports the file at [uri] (blocking; call off the main thread) and returns the
     * address of the chapter to start with: the first one, or where reading stopped if
     * the same file was opened before.
     */
    fun import(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Bok"
        val type = resolver.getType(uri).orEmpty()
        val bytes = resolver.openInputStream(uri)?.use { readLimited(it) } ?: throw LocalBookException("unreadable")
        return import(context, bytes, name, type)
    }

    internal fun import(context: Context, bytes: ByteArray, fileName: String, mimeType: String = ""): String {
        val id = "b" + MessageDigest.getInstance("SHA-1").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        if (load(context, id) != null) {
            // Opened before: continue in the library where it stopped.
            val known = BookStore.get(context).get(id)?.lastChapterUrl
            return known ?: LocalBookParser.chapterUrl(id, 0)
        }
        val fallbackTitle = fileName.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "Bok" }
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        val parsed = when {
            isZip || mimeType == "application/epub+zip" || fileName.endsWith(".epub", true) ->
                LocalBookParser.epub(unzip(bytes), fallbackTitle)
            else -> LocalBookParser.text(decodeText(bytes), fallbackTitle)
        }
        save(context, id, parsed)
        return LocalBookParser.chapterUrl(id, 0)
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw LocalBookException("too large")
        }
        return out.toByteArray()
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val data = zip.readBytes()
                    total += data.size
                    if (total > MAX_BYTES * 3) throw LocalBookException("too large")
                    entries[entry.name.trimStart('/')] = data
                }
            }
        }
        return entries
    }

    /** UTF-8 (with or without a byte order mark), UTF-16 with a mark, else Windows-1252. */
    internal fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE).drop(1)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE).drop(1)
        val decoder = Charsets.UTF_8.newDecoder()
        return runCatching { decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
            .getOrElse { String(bytes, Charset.forName("windows-1252")) }
    }

    private fun save(context: Context, id: String, book: ParsedBook) {
        val dir = dir(context, id)
        val tmp = File(root(context), "$id.tmp").apply { deleteRecursively(); mkdirs() }
        val chapters = File(tmp, "chapters").apply { mkdirs() }
        book.chapters.forEachIndexed { i, chapter ->
            File(chapters, "$i.txt").writeText(chapter.paragraphs.joinToString("\n") { it.replace('\n', ' ') })
        }
        val coverName = book.cover?.let { bytes ->
            "cover.${book.coverExtension.take(4)}".also { File(tmp, it).writeBytes(bytes) }
        }
        val language = LanguageDetector.detect(book.language, book.chapters.take(3).flatMap { it.paragraphs })
        val json = JSONObject()
            .put("title", book.title)
            .put("author", book.author)
            .put("cover", coverName ?: "")
            .put("language", language ?: "")
            .put("chapters", JSONArray(book.chapters.map { it.title }))
        File(tmp, "book.json").writeText(json.toString())
        dir.deleteRecursively()
        if (!tmp.renameTo(dir)) throw LocalBookException("could not save")
    }

    fun load(context: Context, id: String): LocalBook? = runCatching {
        val json = JSONObject(File(dir(context, id), "book.json").readText())
        val titles = json.getJSONArray("chapters").let { a -> List(a.length()) { a.getString(it) } }
        LocalBook(
            id = id,
            title = json.optString("title"),
            author = json.optString("author"),
            chapterTitles = titles,
            coverFile = json.optString("cover").ifEmpty { null },
            language = json.optString("language").ifEmpty { null },
        )
    }.getOrNull()

    /** The cover as a file: address for the image loader, or null. */
    fun coverUrl(context: Context, book: LocalBook): String? =
        book.coverFile?.let { File(dir(context, book.id), it) }?.takeIf { it.exists() }?.let { "file://" + it.absolutePath }

    /** The chapter at a localbook:// address, or null if the book or chapter is missing. */
    fun chapter(context: Context, url: String): Chapter? {
        val (id, index) = LocalBookParser.parseUrl(url) ?: return null
        val book = load(context, id) ?: return null
        if (index !in book.chapterTitles.indices) return null
        val paragraphs = runCatching { File(dir(context, id), "chapters/$index.txt").readText() }.getOrNull()
            ?.split('\n')?.filter { it.isNotBlank() } ?: return null
        val title = book.chapterTitles[index]
        return Chapter(
            url = LocalBookParser.chapterUrl(id, index),
            title = title,
            paragraphs = paragraphs,
            nextUrl = if (index < book.chapterTitles.lastIndex) LocalBookParser.chapterUrl(id, index + 1) else null,
            pageTitle = book.title,
            heading = title,
            language = book.language,
            coverUrl = coverUrl(context, book),
            previousUrl = if (index > 0) LocalBookParser.chapterUrl(id, index - 1) else null,
        )
    }

    /** Removes an imported book's files. */
    fun delete(context: Context, id: String) {
        dir(context, id).deleteRecursively()
    }
}
