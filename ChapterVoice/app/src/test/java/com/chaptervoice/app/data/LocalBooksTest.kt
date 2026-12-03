package com.chaptervoice.app.data

import androidx.test.core.app.ApplicationProvider
import com.chaptervoice.app.core.BookKey
import com.chaptervoice.app.core.LocalBookException
import com.chaptervoice.app.core.LocalBookParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Books opened from EPUB and text files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalBooksTest {

    private fun page(title: String, vararg paragraphs: String) =
        "<?xml version=\"1.0\"?><html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>$title</title></head><body>" +
            paragraphs.joinToString("") { "<p>$it</p>" } + "</body></html>"

    private val long = "This is a sentence that makes the paragraph long enough to count as real text in a chapter."

    private fun epub3(): Map<String, ByteArray> = mapOf(
        "mimetype" to "application/epub+zip",
        "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
            <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
        "OEBPS/content.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0">
            <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>The Kept Man</dc:title><dc:creator>A. Writer</dc:creator><dc:language>en</dc:language></metadata>
            <manifest>
              <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
              <item id="cover" href="images/cover.png" media-type="image/png" properties="cover-image"/>
              <item id="c0" href="text/titlepage.xhtml" media-type="application/xhtml+xml"/>
              <item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
              <item id="c1b" href="text/ch1b.xhtml" media-type="application/xhtml+xml"/>
              <item id="c2" href="text/ch%202.xhtml" media-type="application/xhtml+xml"/>
            </manifest>
            <spine><itemref idref="c0"/><itemref idref="c1"/><itemref idref="c1b"/><itemref idref="c2"/></spine></package>""",
        "OEBPS/nav.xhtml" to """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
            <nav epub:type="toc"><ol><li><a href="text/ch1.xhtml">Chapter 1: Arrival</a></li><li><a href="text/ch%202.xhtml#start">Chapter 2: The Deal</a></li></ol></nav></body></html>""",
        "OEBPS/text/titlepage.xhtml" to page("Title", "The Kept Man", "A. Writer"),
        "OEBPS/text/ch1.xhtml" to page("Ch1", "First part one. $long", "First part two. $long"),
        "OEBPS/text/ch1b.xhtml" to page("Ch1b", "First part three. $long"),
        "OEBPS/text/ch 2.xhtml" to page("Ch2", "Second one. $long", "Second two. $long"),
    ).mapValues { (k, v) -> if (k.endsWith(".png")) byteArrayOf(1, 2, 3) else v.toByteArray() } +
        ("OEBPS/images/cover.png" to byteArrayOf(1, 2, 3))

    @Test
    fun epub3FollowsSpineAndTableOfContents() {
        val book = LocalBookParser.epub(epub3(), "file")
        assertEquals("The Kept Man", book.title)
        assertEquals("A. Writer", book.author)
        assertEquals("en", book.language)
        // The title page has no entry in the contents but comes first, so it is its own chapter.
        assertEquals(3, book.chapters.size)
        assertEquals(listOf("Chapter 1: Arrival", "Chapter 2: The Deal"), book.chapters.drop(1).map { it.title })
        val first = book.chapters[1]
        assertEquals(3, first.paragraphs.size)
        assertTrue(first.paragraphs.last().startsWith("First part three"))
        assertTrue(book.chapters[2].paragraphs.first().startsWith("Second one"))
        assertEquals(3, book.cover?.size)
        assertEquals("png", book.coverExtension)
    }

    @Test
    fun epub2UsesNcx() {
        val files = mapOf(
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>""",
            "content.opf" to """<package version="2.0"><metadata><dc:title>Old Book</dc:title><meta name="cover" content="img"/></metadata>
                <manifest><item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                <item id="img" href="c.jpg" media-type="image/jpeg"/>
                <item id="a" href="a.html" media-type="application/xhtml+xml"/><item id="b" href="b.html" media-type="application/xhtml+xml"/></manifest>
                <spine toc="ncx"><itemref idref="a"/><itemref idref="b"/></spine></package>""",
            "toc.ncx" to """<ncx><navMap><navPoint><navLabel><text>One</text></navLabel><content src="a.html"/></navPoint>
                <navPoint><navLabel><text>Two</text></navLabel><content src="b.html#x"/></navPoint></navMap></ncx>""",
            "a.html" to page("a", "Alpha. $long"),
            "b.html" to page("b", "Beta. $long"),
            "c.jpg" to "jpg",
        ).mapValues { it.value.toByteArray() }
        val book = LocalBookParser.epub(files, "file")
        assertEquals("Old Book", book.title)
        assertEquals(listOf("One", "Two"), book.chapters.map { it.title })
        assertEquals("jpg", book.coverExtension)
    }

    @Test
    fun drmIsRefused() {
        val files = epub3() + ("META-INF/encryption.xml" to
            """<encryption><EncryptedData><CipherData><CipherReference URI="OEBPS/text/ch1.xhtml"/></CipherData></EncryptedData></encryption>""".toByteArray())
        val error = runCatching { LocalBookParser.epub(files, "f") }.exceptionOrNull()
        assertTrue(error is LocalBookException && error.message == "drm")
    }

    @Test
    fun textSplitsAtChapterHeadings() {
        val text = "My Novel\n\nChapter 1: Start\nHe woke.\nShe left.\n\nChapter 2 - Middle\nThey met.\n\nKapitel 3\nSlut."
        val book = LocalBookParser.text(text, "novel")
        assertEquals(listOf("Början", "Chapter 1: Start", "Chapter 2 - Middle", "Kapitel 3"), book.chapters.map { it.title })
        assertEquals(listOf("He woke.", "She left."), book.chapters[1].paragraphs)
    }

    @Test
    fun textWithoutHeadingsIsCutIntoParts() {
        val paragraph = (1..100).joinToString(" ") { "word$it" }
        val book = LocalBookParser.text(List(70) { paragraph }.joinToString("\n"), "novel")
        assertEquals(listOf("Del 1", "Del 2", "Del 3"), book.chapters.map { it.title })
        assertEquals(70, book.chapters.sumOf { it.paragraphs.size })
    }

    @Test
    fun wrappedLinesAreJoined() {
        val line = "this line was wrapped at a fixed width by the program"
        val block = List(3) { line }.joinToString("\n")
        val book = LocalBookParser.text(List(10) { block }.joinToString("\n\n"), "novel")
        assertEquals(10, book.chapters.single().paragraphs.size)
        assertEquals(List(3) { line }.joinToString(" "), book.chapters.single().paragraphs.first())
    }

    @Test
    fun importedBookReadsLikeChapters() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            epub3().forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
        val url = LocalBooks.import(context, out.toByteArray(), "kept.epub")
        val (id, index) = LocalBookParser.parseUrl(url)!!
        assertEquals(0, index)
        assertEquals(id, BookKey.of(url))
        assertEquals(id, BookKey.of(LocalBookParser.chapterUrl(id, 12)))

        val second = LocalBooks.chapter(context, LocalBookParser.chapterUrl(id, 1))!!
        assertEquals("Chapter 1: Arrival", second.title)
        assertEquals("The Kept Man", second.pageTitle)
        assertEquals(LocalBookParser.chapterUrl(id, 2), second.nextUrl)
        assertEquals(LocalBookParser.chapterUrl(id, 0), second.previousUrl)
        assertEquals(3, second.paragraphs.size)
        assertEquals("en", second.language)
        assertNotNull(second.coverUrl)
        assertNull(LocalBooks.chapter(context, LocalBookParser.chapterUrl(id, 2))!!.nextUrl)
        assertNull(LocalBooks.chapter(context, LocalBookParser.chapterUrl(id, 9)))

        // The same file again opens the same book.
        assertEquals(url, LocalBooks.import(context, out.toByteArray(), "kept.epub"))
        LocalBooks.delete(context, id)
        assertNull(LocalBooks.load(context, id))
    }

    @Test
    fun textEncodings() {
        assertEquals("åäö", LocalBooks.decodeText("åäö".toByteArray()))
        assertEquals("åäö", LocalBooks.decodeText("åäö".toByteArray(Charsets.ISO_8859_1)))
    }
}
