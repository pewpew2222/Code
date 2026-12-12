package com.chaptervoice.app.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chaptervoice.app.AppSettings
import com.chaptervoice.app.R
import com.chaptervoice.app.core.BookKey
import com.chaptervoice.app.data.ListeningLog
import com.chaptervoice.app.data.LogEntry
import com.chaptervoice.app.data.ReadingPositions
import com.chaptervoice.app.service.ReaderService
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal val SLEEP_MINUTES = listOf(0, 15, 30, 45, 60, 90, 120)
internal val SLEEP_CHAPTER_OPTIONS = listOf(0, 1, 2, 3, 5, 10)

/** Plays [url] from paragraph [index] (0 = where it stopped, or the start). */
internal fun playFrom(context: Context, url: String, title: String, index: Int, total: Int) {
    if (index > 0 && total > index) ReadingPositions.get(context).save(url, title, index, total)
    ReaderService.send(context, ReaderService.ACTION_PLAY_URL, url)
}

/** "i dag 23:41", "i går 06:10", "3 dec. 22:15". */
@Composable
internal fun whenText(ms: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    val time = SimpleDateFormat("HH:mm", Locale("sv")).format(Date(ms))
    return when {
        same(day, today) -> stringResource(R.string.when_today, time)
        same(day, yesterday) -> stringResource(R.string.when_yesterday, time)
        else -> SimpleDateFormat("d MMM HH:mm", Locale("sv")).format(Date(ms))
    }
}

/** The text of the sleep chip: "Sömn: 23 min · 2 kap.", or off. */
@Composable
internal fun sleepChipText(minutes: Int, chapters: Int, endsAt: Long): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) {
        while (endsAt > 0) {
            now = System.currentTimeMillis()
            delay(15_000)
        }
    }
    val parts = buildList {
        if (minutes > 0) {
            val left = if (endsAt > now) ((endsAt - now + 59_999) / 60_000).toInt() else minutes
            add(stringResource(R.string.sleep_minutes_short, left))
        }
        if (chapters > 0) add(stringResource(R.string.sleep_chapters_short, chapters))
    }
    return if (parts.isEmpty()) stringResource(R.string.chip_sleep_off) else stringResource(R.string.chip_sleep, parts.joinToString(" · "))
}

/** The sleep timer: after a time since the last press, and/or after a number of chapters. */
@Composable
internal fun SleepSheet(settings: AppSettings, onChanged: () -> Unit, onDismiss: () -> Unit) {
    var minutes by remember { mutableIntStateOf(settings.sleepMinutes) }
    var chapters by remember { mutableIntStateOf(settings.chapterLimit) }
    Sheet(stringResource(R.string.label_sleep), onDismiss) {
        Text(stringResource(R.string.sleep_by_time), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            stringResource(R.string.sleep_by_time_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SLEEP_MINUTES.forEach { option ->
                FilterChip(
                    selected = minutes == option,
                    onClick = { minutes = option; settings.sleepMinutes = option; onChanged() },
                    label = { Text(if (option == 0) stringResource(R.string.value_off) else stringResource(R.string.sleep_minutes_short, option)) },
                )
            }
        }
        Text(
            stringResource(R.string.sleep_by_chapters),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 18.dp),
        )
        Text(
            stringResource(R.string.sleep_by_chapters_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SLEEP_CHAPTER_OPTIONS.forEach { option ->
                FilterChip(
                    selected = chapters == option,
                    onClick = { chapters = option; settings.chapterLimit = option },
                    label = { Text(if (option == 0) stringResource(R.string.value_off) else stringResource(R.string.sleep_chapters_short, option)) },
                )
            }
        }
    }
}

/**
 * The chapters read aloud in the book now playing, newest first, with the time each
 * started. The chapter where the user last pressed something is marked; tapping a
 * chapter reads it (from that press, for the marked one).
 */
@Composable
internal fun ListeningHistorySheet(chapterUrl: String?, onPlayed: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val log = remember { ListeningLog.get(context) }
    val entries by log.entries.collectAsState()
    val guess by log.guess.collectAsState()
    val book = chapterUrl?.let { BookKey.of(it) }
    val shown = remember(entries, book) { entries.filter { book == null || it.book == book }.take(150) }
    val touch = guess?.touch ?: log.touch
    fun isTouched(entry: LogEntry, next: LogEntry?) = touch != null && touch.url == entry.url &&
        touch.at >= entry.startedAt - 1_000 && (next == null || touch.at < next.startedAt)

    Sheet(stringResource(R.string.listen_title), onDismiss) {
        if (shown.isEmpty()) {
            Text(stringResource(R.string.listen_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp)) {
            Column {
                shown.forEachIndexed { i, entry ->
                    val newer = shown.getOrNull(i - 1)
                    val marked = isTouched(entry, newer)
                    val playingNow = i == 0 && entry.finishedAt == 0L && chapterUrl != null
                    if (i > 0) RowDivider()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (marked) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable {
                                if (marked && touch != null) playFrom(context, entry.url, entry.title, touch.index, touch.total)
                                else playFrom(context, entry.url, entry.title, 0, 0)
                                onPlayed()
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            entry.title.ifBlank { entry.url },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (marked) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val status = when {
                            playingNow -> stringResource(R.string.listen_now)
                            entry.finishedAt > 0 -> stringResource(R.string.listen_done)
                            else -> stringResource(R.string.listen_stopped)
                        }
                        Text(
                            whenText(entry.startedAt) + " · " + status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (marked && touch != null) {
                            Text(
                                stringResource(
                                    if (guess != null) R.string.listen_asleep_here else R.string.listen_last_touch,
                                    whenText(touch.at),
                                    touch.index + 1,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Asks once whether the user fell asleep, when chapters went on playing for a long while
 * after their last press, and offers to go back to where they last pressed.
 */
@Composable
internal fun SleepGuessDialog(onPlayed: () -> Unit) {
    val context = LocalContext.current
    val log = remember { ListeningLog.get(context) }
    val guess by log.guess.collectAsState()
    val current = guess?.takeIf { log.currentGuess() != null } ?: return
    val touch = current.touch
    AlertDialog(
        onDismissRequest = { log.clearGuess() },
        title = { Text(stringResource(R.string.sleep_guess_title)) },
        text = {
            Text(stringResource(R.string.sleep_guess_text, whenText(touch.at), touch.title.ifBlank { touch.url }, touch.index + 1, current.chapters))
        },
        confirmButton = {
            TextButton(onClick = {
                log.clearGuess()
                playFrom(context, touch.url, touch.title, touch.index, touch.total)
                onPlayed()
            }) { Text(stringResource(R.string.sleep_guess_go_back)) }
        },
        dismissButton = {
            TextButton(onClick = { log.clearGuess() }) { Text(stringResource(R.string.sleep_guess_no)) }
        },
    )
}
