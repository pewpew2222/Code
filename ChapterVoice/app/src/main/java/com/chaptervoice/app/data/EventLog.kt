package com.chaptervoice.app.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * A plain log of what the reader did and why: every start, pause, stop, press and
 * audio change, one line each with the time. For finding out afterwards why reading
 * went on or stopped. Kept short: the newest [MAX_LINES] lines.
 */
object EventLog {
    private const val MAX_LINES = 3000
    private const val TRIM_TO = 2000
    private const val FILE = "event_log.txt"

    private val writer = Executors.newSingleThreadExecutor()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    private var file: File? = null
    private var lines = -1

    fun init(context: Context) {
        if (file == null) file = File(context.applicationContext.filesDir, FILE)
    }

    fun add(message: String) {
        val target = file ?: return
        val line = synchronized(time) { time.format(Date()) } + "  " + message.replace('\n', ' ')
        writer.execute {
            runCatching {
                if (lines < 0) lines = if (target.exists()) target.useLines { it.count() } else 0
                target.appendText(line + "\n")
                lines++
                if (lines > MAX_LINES) {
                    val kept = target.readLines().takeLast(TRIM_TO)
                    target.writeText(kept.joinToString("\n", postfix = "\n"))
                    lines = kept.size
                }
            }
        }
    }

    /** The whole log, oldest line first. */
    fun read(context: Context): String {
        init(context)
        val done = java.util.concurrent.CountDownLatch(1)
        var text = ""
        writer.execute {
            text = runCatching { file?.takeIf { it.exists() }?.readText() }.getOrNull().orEmpty()
            done.countDown()
        }
        done.await()
        return text
    }

    fun clear(context: Context) {
        init(context)
        writer.execute {
            runCatching { file?.delete() }
            lines = 0
        }
    }
}
