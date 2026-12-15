package com.chaptervoice.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * The same book on another site: a chapter there and its number, so the address of any
 * chapter on that site can be worked out, and the book's page there if known.
 */
data class SiteCopy(val site: String, val chapterUrl: String, val chapterNumber: Int, val bookUrl: String = "")

/** A book in the library: the last chapter listened to, and its cover if one was found. */
data class Book(
    val key: String,
    val name: String,
    val coverUrl: String?,
    /** True once a cover was looked for, found or not, so the site is not asked again. */
    val coverChecked: Boolean,
    val lastChapterUrl: String,
    val lastChapterTitle: String,
    val updatedAt: Long,
    /** Reading reached the newest chapter (there was no next one): watch for new ones. */
    val caughtUp: Boolean = false,
    /** Sites the book was read on (the current one too), to switch back and forth. */
    val copies: List<SiteCopy> = emptyList(),
)

/** Books you have listened to, most recent first. Updated by the reader as chapters start. */
class BookStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("books", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(load())
    val items: StateFlow<List<Book>> = mutable.asStateFlow()

    fun get(key: String): Book? = mutable.value.firstOrNull { it.key == key }

    /** The reader started [chapterUrl] of book [key]: move the book to the top. */
    @Synchronized
    fun touch(key: String, name: String, chapterUrl: String, chapterTitle: String, coverUrl: String?) {
        val old = get(key)
        val book = Book(
            key = key,
            name = old?.name?.takeIf { it.isNotBlank() } ?: name,
            coverUrl = old?.coverUrl ?: coverUrl,
            coverChecked = old?.coverChecked == true || coverUrl != null,
            lastChapterUrl = chapterUrl,
            lastChapterTitle = chapterTitle,
            updatedAt = System.currentTimeMillis(),
            caughtUp = false,
            copies = old?.copies.orEmpty(),
        )
        save(listOf(book) + mutable.value.filterNot { it.key == key })
    }

    /** Adds a book found elsewhere (older reading positions, downloads) unless it is known. */
    @Synchronized
    fun addIfMissing(key: String, name: String, chapterUrl: String, chapterTitle: String, readAt: Long) {
        if (get(key) != null) return
        val book = Book(key, name, null, false, chapterUrl, chapterTitle, readAt)
        save((mutable.value + book).sortedByDescending { it.updatedAt })
    }

    @Synchronized
    fun setCover(key: String, coverUrl: String?) {
        save(mutable.value.map { if (it.key == key) it.copy(coverUrl = coverUrl ?: it.coverUrl, coverChecked = true) else it })
    }

    /** No chapter after the last one read: the book is up to date. */
    @Synchronized
    fun markCaughtUp(key: String) {
        save(mutable.value.map { if (it.key == key) it.copy(caughtUp = true) else it })
    }

    /**
     * The book [oldKey] continues on another site at [chapterUrl] (book [newKey]): it keeps
     * its name, cover and place in the library, and the site it leaves is remembered so
     * it is quick to switch back. Returns the moved book.
     */
    @Synchronized
    fun moveToSite(
        oldKey: String,
        newKey: String,
        chapterUrl: String,
        chapterTitle: String,
        leaving: SiteCopy?,
        arriving: SiteCopy,
    ): Book? {
        val old = get(oldKey) ?: return null
        // The site arrived at is kept too, so its book page is known when leaving it again.
        val copies = (listOfNotNull(leaving, arriving) + old.copies)
            .distinctBy { it.site }
            .take(MAX_COPIES)
        val moved = old.copy(
            key = newKey,
            lastChapterUrl = chapterUrl,
            lastChapterTitle = chapterTitle,
            updatedAt = System.currentTimeMillis(),
            caughtUp = false,
            coverChecked = old.coverUrl != null,
            copies = copies,
        )
        save(listOf(moved) + mutable.value.filterNot { it.key == oldKey || it.key == newKey })
        return moved
    }

    @Synchronized
    fun remove(key: String) = save(mutable.value.filterNot { it.key == key })

    private fun save(list: List<Book>) {
        mutable.value = list.take(MAX_BOOKS)
        val json = JSONArray()
        mutable.value.forEach {
            json.put(
                JSONObject().put("k", it.key).put("n", it.name).put("c", it.coverUrl ?: "").put("cc", it.coverChecked)
                    .put("u", it.lastChapterUrl).put("t", it.lastChapterTitle).put("v", it.updatedAt)
                    .put("up", it.caughtUp)
                    .put("s", JSONArray(it.copies.map { c -> JSONObject().put("s", c.site).put("u", c.chapterUrl).put("n", c.chapterNumber).put("b", c.bookUrl) })),
            )
        }
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    private fun load(): List<Book> = runCatching {
        val json = JSONArray(prefs.getString(KEY, "[]"))
        (0 until json.length()).map { i ->
            val o = json.getJSONObject(i)
            Book(
                o.getString("k"), o.optString("n"), o.optString("c").ifEmpty { null }, o.optBoolean("cc"),
                o.optString("u"), o.optString("t"), o.optLong("v"), o.optBoolean("up"),
                copies = o.optJSONArray("s")?.let { a ->
                    (0 until a.length()).map { j ->
                        val c = a.getJSONObject(j)
                        SiteCopy(c.getString("s"), c.getString("u"), c.optInt("n"), c.optString("b"))
                    }
                }.orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    companion object {
        private const val KEY = "items"
        private const val MAX_BOOKS = 100
        private const val MAX_COPIES = 12

        @Volatile
        private var instance: BookStore? = null

        fun get(context: Context): BookStore =
            instance ?: synchronized(this) { instance ?: BookStore(context).also { instance = it } }
    }
}
