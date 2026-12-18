package com.chaptervoice.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.chaptervoice.app.R
import com.chaptervoice.app.data.Backup
import com.chaptervoice.app.data.BackupException
import com.chaptervoice.app.service.ReaderService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Starts the app again from the start, so an imported backup is put in place. */
private fun restartApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
    context.startActivity(Intent.makeRestartActivityTask(launch.component))
    Runtime.getRuntime().exit(0)
}

/** "Export library" and "Import library" in the settings. */
@Composable
internal fun BackupGroup() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var toImport by remember { mutableStateOf<Uri?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            // Settings saved a moment ago are written to disk in the background: let them land.
            delay(300)
            val result = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { Backup.export(context, it) } }
            }
            Toast.makeText(
                context,
                result.fold({ context.getString(R.string.backup_exported, it) }, { context.getString(R.string.backup_export_failed) }),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> toImport = uri }

    SettingsGroup(stringResource(R.string.group_backup), R.drawable.ic_download) {
        ValueRow(stringResource(R.string.backup_export), stringResource(R.string.backup_export_hint), onClick = {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            exporter.launch("ChapterVoice-$date.zip")
        })
        RowDivider()
        ValueRow(stringResource(R.string.backup_import), stringResource(R.string.backup_import_hint), onClick = {
            importer.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        })
    }

    toImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { toImport = null },
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = { Text(stringResource(R.string.backup_import_text)) },
            confirmButton = {
                TextButton(onClick = {
                    toImport = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { context.contentResolver.openInputStream(uri)!!.use { Backup.prepareImport(context, it) } }
                        }
                        result.onSuccess {
                            ReaderService.send(context, ReaderService.ACTION_STOP)
                            delay(300)
                            restartApp(context)
                        }.onFailure { error ->
                            val message = if (error is BackupException && error.message == "not a backup") R.string.backup_not_backup else R.string.backup_import_failed
                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text(stringResource(R.string.backup_import_confirm)) }
            },
            dismissButton = { TextButton(onClick = { toImport = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
