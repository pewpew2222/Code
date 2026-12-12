package com.chaptervoice.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One chapter read aloud: when it started, and when it was read to the end (0 = not). */
data class LogEntry(
    val book: String,
    val url: String,
    val title: String,
    val startedAt: Long,
    val finishedAt: Long = 0L,
)

/** Where the user last did something while listening: chapter, paragraph and time. */
data class Touch(
    val book: String,
    val url: String,
    val title: String,
    val index: Int,
    val total: Int,
    val at: Long,
)

/**
 * The user probably fell asleep: after [touch], [chapters] chapters started on their own
 * before the user did anything again (at [noticedAt]).
 */
data class SleepGuess(val touch: Touch, val chapters: Int, val noticedAt: Long)

/**
 * Which chapters were read aloud and when, and a guess of where the user fell asleep.
 *
 * Every press (in the app, in the notification, on headphones) and every unlock of the
 * phone is a sign the user is awake and is remembered as the last [Touch]. Chapters that
 * start on their own are counted after it. When the user does something again after
 * [ASLEEP_AFTER] or more such chapters, they were probably asleep in between, and the
 * chapter they last touched becomes a [SleepGuess] the app asks about.
 */
class ListeningLog internal constructor(context: Context, private val clock: () -> Long) {

    private val prefs = context.applicationContext.getSharedPreferences("listening_log", Context.MODE_PRIVATE)

    private val entriesFlow = MutableStateFlow(loadEntries())
    val entries: StateFlow<List<LogEntry>> = entriesFlow.asStateFlow()

    private var lastTouch: Touch? = prefs.getString(KEY_TOUCH, null)?.let { runCatching { touchFrom(JSONObject(it)) }.getOrNull() }
    private var autoStarts = prefs.getInt(KEY_AUTO, 0)

    private val guessFlow = MutableStateFlow(
        prefs.getString(KEY_GUESS, null)?.let { s ->
            runCatching {
                val o = JSONObject(s)
                SleepGuess(touchFrom(o.getJSONObject("t")), o.getInt("c"), o.getLong("n"))
            }.getOrNull()
        },
    )
    val guess: StateFlow<SleepGuess?> = guessFlow.asStateFlow()

    /** The last time the user did something, or null. */
    val touch: Touch? get() = lastTouch

    /** A chapter started: by the user ([automatic] false) or on its own after the one before. */
    @Synchronized
    fun chapterStarted(book: String, url: String, title: String, automatic: Boolean, index: Int = 0, total: Int = 0) {
        val now = clock()
        val list = entriesFlow.value
        val last = list.firstOrNull()
        // The same chapter again right after (a restart, a seek): keep one entry.
        val rest = if (last != null && last.url == url && last.finishedAt == 0L) list.drop(1) else list
        saveEntries((listOf(LogEntry(book, url, title, now)) + rest).take(MAX_ENTRIES))
        if (automatic) {
            autoStarts++
            prefs.edit().putInt(KEY_AUTO, autoStarts).apply()
        } else {
            touched(book, url, title, index, total)
        }
    }

    @Synchronized
    fun chapterFinished(url: String) {
        val list = entriesFlow.value
        val i = list.indexOfFirst { it.url == url && it.finishedAt == 0L }
        if (i < 0) return
        saveEntries(list.toMutableList().also { it[i] = it[i].copy(finishedAt = clock()) })
    }

    /** The user did something while [url] was read at paragraph [index] (null: nothing loaded). */
    @Synchronized
    fun touched(book: String?, url: String?, title: String, index: Int, total: Int) {
        val now = clock()
        val previous = lastTouch
        val gap = previous?.let { now - it.at } ?: 0L
        if (previous != null && autoStarts >= ASLEEP_AFTER && gap in MIN_GAP_MS until GUESS_MAX_AGE_MS) {
            val found = SleepGuess(previous, autoStarts, now)
            guessFlow.value = found
            prefs.edit().putString(
                KEY_GUESS,
                JSONObject().put("t", touchJson(previous)).put("c", found.chapters).put("n", found.noticedAt).toString(),
            ).apply()
        }
        autoStarts = 0
        val edit = prefs.edit().putInt(KEY_AUTO, 0)
        if (book != null && url != null) {
            lastTouch = Touch(book, url, title, index, total, now).also { edit.putString(KEY_TOUCH, touchJson(it).toString()) }
        }
        edit.apply()
    }

    /** The user answered the question about falling asleep. */
    @Synchronized
    fun clearGuess() {
        guessFlow.value = null
        prefs.edit().remove(KEY_GUESS).apply()
    }

    /** The guess, if it is not too old to ask about. */
    fun currentGuess(): SleepGuess? = guessFlow.value?.takeIf { clock() - it.noticedAt < GUESS_MAX_AGE_MS }

    private fun touchJson(t: Touch) = JSONObject().put("b", t.book).put("u", t.url).put("t", t.title)
        .put("i", t.index).put("n", t.total).put("a", t.at)

    private fun touchFrom(o: JSONObject) =
        Touch(o.getString("b"), o.getString("u"), o.optString("t"), o.optInt("i"), o.optInt("n"), o.getLong("a"))

    private fun saveEntries(list: List<LogEntry>) {
        entriesFlow.value = list
        val json = JSONArray()
        list.forEach {
            json.put(JSONObject().put("b", it.book).put("u", it.url).put("t", it.title).put("s", it.startedAt).put("f", it.finishedAt))
        }
        prefs.edit().putString(KEY_ENTRIES, json.toString()).apply()
    }

    private fun loadEntries(): List<LogEntry> = runCatching {
        val json = JSONArray(prefs.getString(KEY_ENTRIES, "[]"))
        (0 until json.length()).map { i ->
            val o = json.getJSONObject(i)
            LogEntry(o.getString("b"), o.getString("u"), o.optString("t"), o.getLong("s"), o.optLong("f"))
        }
    }.getOrDefault(emptyList())

    companion object {
        /** Chapters starting on their own in a row, untouched, before the user counts as asleep. */
        const val ASLEEP_AFTER = 2

        /** Less time than this since the last press is too short to have slept. */
        private const val MIN_GAP_MS = 40L * 60 * 1000

        /** A guess older than this is not asked about any more. */
        private const val GUESS_MAX_AGE_MS = 18L * 60 * 60 * 1000

        private const val MAX_ENTRIES = 400
        private const val KEY_ENTRIES = "entries"
        private const val KEY_TOUCH = "touch"
        private const val KEY_AUTO = "auto_starts"
        private const val KEY_GUESS = "guess"

        @Volatile
        private var instance: ListeningLog? = null

        fun get(context: Context): ListeningLog =
            instance ?: synchronized(this) { instance ?: ListeningLog(context, System::currentTimeMillis).also { instance = it } }
    }
}
