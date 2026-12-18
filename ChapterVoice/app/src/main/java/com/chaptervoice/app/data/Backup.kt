package com.chaptervoice.app.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A backup file that is not one of ChapterVoice's. */
class BackupException(message: String) : Exception(message)

/**
 * Exports everything the app keeps (library, reading positions, settings, text rules,
 * bookmarks, history, listening log, downloaded chapters, books from files) to one zip
 * file, and imports it again, e.g. after reinstalling.
 *
 * An import is unpacked next to the app's data and put in place when the app starts
 * next ([applyPending]), before anything has read its settings, so nothing still in
 * memory can write over it.
 */
object Backup {

    private const val MARKER = "chaptervoice-backup.json"
    private const val FORMAT = 1
    private const val PENDING = "restore_pending"

    /** The folders that are backed up, inside the app's data folder. */
    private val FOLDERS = listOf("shared_prefs", "files")

    private fun dataDir(context: Context): File = context.filesDir.parentFile!!

    /** Writes the backup to [out]; returns the number of files in it. */
    fun export(context: Context, out: OutputStream): Int {
        val root = dataDir(context)
        var count = 0
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MARKER))
            zip.write(
                JSONObject().put("format", FORMAT).put("app", context.packageName)
                    .put("created", System.currentTimeMillis()).toString().toByteArray(),
            )
            zip.closeEntry()
            for (folder in FOLDERS) {
                val dir = File(root, folder)
                dir.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { file ->
                    zip.putNextEntry(ZipEntry(folder + "/" + file.relativeTo(dir).invariantSeparatorsPath))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                    count++
                }
            }
        }
        return count
    }

    /**
     * Unpacks a backup from [input], to be put in place at the next start of the app.
     * Returns the number of files. Throws [BackupException] if it is not a backup.
     */
    fun prepareImport(context: Context, input: InputStream): Int {
        val root = dataDir(context)
        val pending = File(root, PENDING).apply { deleteRecursively(); mkdirs() }
        var marker = false
        var count = 0
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    if (entry.isDirectory) continue
                    if (name == MARKER) {
                        marker = runCatching { JSONObject(String(zip.readBytes())).optInt("format") in 1..FORMAT }.getOrDefault(false)
                        continue
                    }
                    if (FOLDERS.none { name.startsWith("$it/") }) continue
                    val target = File(pending, name)
                    // Nothing may land outside the folder ("../" in a crafted file).
                    if (!target.canonicalPath.startsWith(pending.canonicalPath + File.separator)) continue
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                    count++
                }
            }
        } catch (e: Exception) {
            pending.deleteRecursively()
            throw BackupException("unreadable")
        }
        if (!marker) {
            pending.deleteRecursively()
            throw BackupException("not a backup")
        }
        return count
    }

    /**
     * Puts an import prepared by [prepareImport] in place, replacing what the app had.
     * Called first thing when the app starts.
     */
    fun applyPending(context: Context) {
        val root = dataDir(context)
        val pending = File(root, PENDING)
        if (!pending.isDirectory) return
        for (folder in FOLDERS) {
            val incoming = File(pending, folder)
            if (!incoming.isDirectory) continue
            val current = File(root, folder)
            current.deleteRecursively()
            if (!incoming.renameTo(current)) {
                incoming.copyRecursively(current, overwrite = true)
            }
        }
        pending.deleteRecursively()
    }
}
