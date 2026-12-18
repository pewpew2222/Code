package com.chaptervoice.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Exporting everything to a file and importing it again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val root get() = context.filesDir.parentFile!!

    @Test
    fun exportThenImportGivesBackEverything() {
        context.getSharedPreferences("books", Context.MODE_PRIVATE).edit().putString("items", "[the library]").commit()
        File(context.filesDir, "offline").mkdirs()
        File(context.filesDir, "offline/ch1.json").writeText("chapter text")
        File(context.filesDir, "history.json").writeText("[history]")

        val out = ByteArrayOutputStream()
        assertTrue(Backup.export(context, out) >= 3)

        // Reinstalled: everything gone, something new in its place.
        File(root, "shared_prefs/books.xml").delete()
        File(context.filesDir, "offline/ch1.json").delete()
        File(context.filesDir, "history.json").writeText("[new]")
        File(context.filesDir, "stray.txt").writeText("not in the backup")

        assertTrue(Backup.prepareImport(context, out.toByteArray().inputStream()) >= 3)
        Backup.applyPending(context)
        assertTrue(File(root, "shared_prefs/books.xml").readText().contains("[the library]"))
        assertEquals("chapter text", File(context.filesDir, "offline/ch1.json").readText())
        assertEquals("[history]", File(context.filesDir, "history.json").readText())
        assertFalse(File(context.filesDir, "stray.txt").exists())
        assertFalse(File(root, "restore_pending").exists())
    }

    @Test
    fun anyOtherZipIsRefusedAndNothingChanges() {
        File(context.filesDir, "history.json").writeText("[kept]")
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { z ->
            z.putNextEntry(ZipEntry("files/history.json")); z.write("[evil]".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("files/../../escape.txt")); z.write("x".toByteArray()); z.closeEntry()
        }
        val error = runCatching { Backup.prepareImport(context, zip.toByteArray().inputStream()) }.exceptionOrNull()
        assertTrue(error is BackupException)
        Backup.applyPending(context)
        assertEquals("[kept]", File(context.filesDir, "history.json").readText())
        assertFalse(File(root.parentFile, "escape.txt").exists())
    }
}
