package com.chaptervoice.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chaptervoice.app.R
import com.chaptervoice.app.data.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Event log" in the settings: what the reader did and why, to copy or share. */
@Composable
internal fun EventLogRow() {
    var open by remember { mutableStateOf(false) }
    ValueRow(stringResource(R.string.event_log), stringResource(R.string.event_log_hint), onClick = { open = true })
    if (open) EventLogDialog(onDismiss = { open = false })
}

@Composable
private fun EventLogDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { text = withContext(Dispatchers.IO) { EventLog.read(context) } }
    // Newest first, and not more than fits comfortably.
    val shown = text?.lines()?.filter { it.isNotBlank() }?.takeLast(400)?.asReversed()?.joinToString("\n")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.event_log)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(
                        when {
                            shown == null -> "…"
                            shown.isEmpty() -> stringResource(R.string.event_log_empty)
                            else -> shown
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        softWrap = false,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val all = text.orEmpty()
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "ChapterVoice event log")
                            .putExtra(Intent.EXTRA_TEXT, all),
                        null,
                    ),
                )
            }) { Text(stringResource(R.string.event_log_share)) }
        },
        dismissButton = {
            TextButton(onClick = {
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText("ChapterVoice event log", text.orEmpty()))
                Toast.makeText(context, R.string.event_log_copied, Toast.LENGTH_SHORT).show()
            }) { Text(stringResource(R.string.event_log_copy)) }
        },
    )
}
