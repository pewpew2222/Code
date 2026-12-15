package com.chaptervoice.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.chaptervoice.app.R
import com.chaptervoice.app.core.ChapterLocator
import com.chaptervoice.app.core.SiteSearch
import com.chaptervoice.app.data.Book
import com.chaptervoice.app.data.BookStore
import com.chaptervoice.app.data.FoundChapter
import com.chaptervoice.app.data.HistoryStore
import com.chaptervoice.app.data.MultiSearch
import com.chaptervoice.app.data.QuickSites
import com.chaptervoice.app.data.SiteSwitch
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** How far a site has come in finding the chapter. */
private enum class SiteState { SEARCHING, CHECKING, FOUND, NO_CHAPTER, NO_BOOK, FAILED }

private data class SiteRow(
    val site: String,
    val state: SiteState,
    /** The book's page on the site, once found. */
    val bookUrl: String? = null,
    val bookTitle: String? = null,
    val found: FoundChapter? = null,
    /** A site the book was read on before. */
    val saved: Boolean = false,
)

/** A book's title found on a site matches the book well enough to be the same book. */
private const val MIN_SCORE = 0.6

/** How many sites are searched for the book at once. */
private const val MAX_SITES = 20

/**
 * Shows which sites have [book] and whether they have the chapter the reader is at;
 * one press on a site moves the book there and plays that chapter. Sites the book was
 * read on before are checked first, so switching back and forth is quick.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SwitchSiteScreen(book: Book, onDismiss: () -> Unit, onSwitched: (String) -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val current = remember(book) { SiteSwitch.siteOf(book.lastChapterUrl) }
    val number = remember(book) { ChapterLocator.currentNumber(book.lastChapterTitle, book.lastChapterUrl) }
    val history by HistoryStore.get(context).items.collectAsState()
    val books by BookStore.get(context).items.collectAsState()
    val sites = remember(book) {
        val visited = history.groupingBy { SiteSwitch.siteOf(it.url) }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        searchableSites(
            books.map { SiteSwitch.siteOf(it.lastChapterUrl) },
            visited,
            QuickSites.groups.first().sites,
            SiteSearch.KNOWN.keys.toList(),
            limit = MAX_SITES + 1,
        ).filter { it != current && book.copies.none { c -> c.site == it } }.take(MAX_SITES)
    }
    val rows = remember(book) {
        mutableStateMapOf<String, SiteRow>().apply {
            book.copies.filter { it.site != current }.forEach { put(it.site, SiteRow(it.site, SiteState.CHECKING, it.bookUrl.ifEmpty { null }, saved = true)) }
            sites.forEach { put(it, SiteRow(it, SiteState.SEARCHING)) }
        }
    }
    var switching by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(book) {
        if (number == null) return@LaunchedEffect
        val checks = Semaphore(6)
        book.copies.filter { it.site != current }.forEach { copy ->
            launch {
                val found = checks.withPermit { SiteSwitch.findFromCopy(context, copy, number) }
                rows[copy.site] = rows.getValue(copy.site).copy(state = if (found != null) SiteState.FOUND else SiteState.NO_CHAPTER, found = found)
            }
        }
        sites.forEach { site ->
            launch {
                val result = MultiSearch.search(context, site, book.name)
                val best = result.items.map { it to SiteSearch.score(it.title, book.name) }
                    .filter { it.second >= MIN_SCORE }.maxByOrNull { it.second }?.first
                if (best == null) {
                    rows[site] = SiteRow(site, if (result.failed) SiteState.FAILED else SiteState.NO_BOOK)
                    return@launch
                }
                rows[site] = SiteRow(site, SiteState.CHECKING, best.url, best.title)
                val found = checks.withPermit { SiteSwitch.findOnSite(context, best.url, number) }
                rows[site] = rows.getValue(site).copy(state = if (found != null) SiteState.FOUND else SiteState.NO_CHAPTER, found = found)
            }
        }
    }

    fun switchTo(found: FoundChapter) {
        switching = found.site
        val url = SiteSwitch.moveTo(context, book, found)
        onSwitched(url)
    }

    val all = rows.values.toList()
    val order = listOf(SiteState.FOUND, SiteState.CHECKING, SiteState.SEARCHING, SiteState.NO_CHAPTER)
    val shown = all.filter { it.state in order }.sortedWith(compareBy<SiteRow>({ order.indexOf(it.state) }, { !it.saved }, { it.site }))
    val missing = all.filter { it.state == SiteState.NO_BOOK || it.state == SiteState.FAILED }.sortedBy { it.site }
    val busy = all.count { it.state == SiteState.SEARCHING || it.state == SiteState.CHECKING }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close)) }
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(stringResource(R.string.switch_site_title), style = MaterialTheme.typography.titleLarge)
                        Text(
                            if (number != null) stringResource(R.string.switch_site_where, book.name, number, current) else book.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (busy > 0 && number != null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (number == null) {
                        item { Text(stringResource(R.string.switch_site_no_number), style = MaterialTheme.typography.bodyLarge) }
                        return@LazyColumn
                    }
                    items(shown, key = { it.site }) { row ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.animateItem(),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                SiteIcon(row.site, size = 22.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(row.site, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    val title = row.found?.title ?: row.bookTitle
                                    if (title != null) {
                                        Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        when (row.state) {
                                            SiteState.FOUND -> stringResource(R.string.switch_site_found, number)
                                            SiteState.CHECKING -> stringResource(R.string.switch_site_checking, number)
                                            SiteState.SEARCHING -> stringResource(R.string.switch_site_searching)
                                            else -> stringResource(R.string.switch_site_no_chapter, number)
                                        } + if (row.saved) " · " + stringResource(R.string.switch_site_saved) else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (row.state == SiteState.FOUND) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                when {
                                    row.found != null -> Button(onClick = { switchTo(row.found) }, enabled = switching == null) {
                                        if (switching == row.site) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                        else Text(stringResource(R.string.switch_site_go))
                                    }
                                    row.state == SiteState.NO_CHAPTER && row.bookUrl != null -> TextButton(onClick = { onOpen(row.bookUrl) }) {
                                        Text(stringResource(R.string.search_all_open_site))
                                    }
                                    row.state == SiteState.CHECKING || row.state == SiteState.SEARCHING ->
                                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }
                    if (missing.isNotEmpty()) {
                        item(key = "missing") {
                            Column(Modifier.animateItem().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    stringResource(R.string.switch_site_missing).uppercase(),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    missing.forEach { r ->
                                        AssistChip(
                                            onClick = { onOpen(SiteSearch.browserUrl(r.site, book.name)) },
                                            label = { Text(r.site) },
                                            leadingIcon = { SiteIcon(r.site, size = 16.dp) },
                                        )
                                    }
                                }
                                Text(
                                    stringResource(R.string.switch_site_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
