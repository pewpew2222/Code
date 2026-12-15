package com.chaptervoice.app.data

import androidx.test.core.app.ApplicationProvider
import com.chaptervoice.app.AppSettings
import com.chaptervoice.app.core.BookKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Moving a book in the library to another site and back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SiteSwitchTest {

    @Test
    fun movingKeepsTheBookAndRemembersTheSiteLeft() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = BookStore.get(context)
        val settings = AppSettings(context)
        val a = "https://site-a.com/novel/shadow/chapter-470"
        val keyA = BookKey.of(a)!!
        store.touch(keyA, "Shadow Slave", a, "Chapter 470", "https://site-a.com/cover.jpg")
        settings.setBookRulesEnabled(keyA, false)

        // To site B.
        val b = "https://site-b.net/book/shadow-slave/chapter-470"
        SiteSwitch.moveTo(context, store.get(keyA)!!, FoundChapter("site-b.net", b, "Chapter 470: Cold", 470, "https://site-b.net/book/shadow-slave"))
        val keyB = BookKey.of(b)!!
        assertNull(store.get(keyA))
        val moved = store.get(keyB)!!
        assertEquals("Shadow Slave", moved.name)
        assertEquals("https://site-a.com/cover.jpg", moved.coverUrl)
        assertEquals(b, moved.lastChapterUrl)
        assertEquals(SiteCopy("site-a.com", a, 470, ""), moved.copies.first { it.site == "site-a.com" })
        assertFalse(settings.bookRulesEnabled(keyB))

        // Reading on, then back to A: B is remembered, A is no longer a copy.
        val b471 = "https://site-b.net/book/shadow-slave/chapter-471"
        store.touch(keyB, "ignored", b471, "Chapter 471", null)
        val a471 = "https://site-a.com/novel/shadow/chapter-471"
        SiteSwitch.moveTo(context, store.get(keyB)!!, FoundChapter("site-a.com", a471, "Chapter 471", 471, ""))
        val back = store.get(keyA)!!
        assertEquals("Shadow Slave", back.name)
        assertEquals(SiteCopy("site-b.net", b471, 471, "https://site-b.net/book/shadow-slave"), back.copies.first { it.site == "site-b.net" })
        assertEquals(2, back.copies.size)
        assertEquals(1, store.items.value.count { it.name == "Shadow Slave" })

        // Kept over a restart.
        assertEquals(back.copies, BookStore::class.java.getDeclaredConstructor(android.content.Context::class.java)
            .apply { isAccessible = true }.newInstance(context).get(keyA)!!.copies)
    }
}
