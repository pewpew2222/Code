package com.chaptervoice.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.webkit.CookieManager
import android.webkit.WebSettings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import com.chaptervoice.app.AppSettings
import com.chaptervoice.app.MainActivity
import com.chaptervoice.app.R
import com.chaptervoice.app.core.NextChapterResolver
import com.chaptervoice.app.core.ContentExtractor
import com.chaptervoice.app.core.BookKey
import com.chaptervoice.app.core.BookNames
import com.chaptervoice.app.core.CoverFinder
import com.chaptervoice.app.core.Chapter
import com.chaptervoice.app.core.Stutter
import com.chaptervoice.app.core.ChapterLocator
import com.chaptervoice.app.core.ChapterFetcher
import com.chaptervoice.app.core.AuthorNotes
import com.chaptervoice.app.core.Contractions
import com.chaptervoice.app.core.LocalBookException
import com.chaptervoice.app.core.LocalBookParser
import com.chaptervoice.app.data.LocalBooks
import com.chaptervoice.app.core.ChapterParser
import com.chaptervoice.app.core.TextChunker
import com.chaptervoice.app.core.TextCleaner
import com.chaptervoice.app.core.TenseFixer
import com.chaptervoice.app.core.Watermarks
import com.chaptervoice.app.core.RemovedLetters
import com.chaptervoice.app.data.BookStore
import com.chaptervoice.app.data.BookmarkStore
import com.chaptervoice.app.data.ImageCache
import com.chaptervoice.app.data.ListeningLog
import com.chaptervoice.app.data.QuickSites
import com.chaptervoice.app.data.SiteSwitch
import com.chaptervoice.app.core.ParagraphMatch
import com.chaptervoice.app.data.DownloadWorker
import com.chaptervoice.app.data.EventLog
import com.chaptervoice.app.data.OfflineStore
import com.chaptervoice.app.data.ReadingPositions
import com.chaptervoice.app.data.UpdateChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.HttpStatusException
import java.net.URI
import java.util.Locale

/**
 * Reads chapters aloud in the foreground and moves on to the next chapter by itself.
 *
 * All state is touched on the main thread; TTS callbacks are posted back to it.
 */
class ReaderService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_PLAY_URL = "com.chaptervoice.PLAY_URL"
        const val ACTION_PLAY_PENDING_PAGE = "com.chaptervoice.PLAY_PENDING_PAGE"
        const val ACTION_TOGGLE = "com.chaptervoice.TOGGLE"
        const val ACTION_RESUME_LAST = "com.chaptervoice.RESUME_LAST"
        const val ACTION_NEXT_PARAGRAPH = "com.chaptervoice.NEXT_PARAGRAPH"
        const val ACTION_PREV_PARAGRAPH = "com.chaptervoice.PREV_PARAGRAPH"
        const val ACTION_NEXT_CHAPTER = "com.chaptervoice.NEXT_CHAPTER"
        /** Pause (never play): e.g. when the reading mode opens. */
        const val ACTION_PAUSE = "com.chaptervoice.PAUSE"
        /** Next / previous chapter from the reading mode: reading stays paused if it was. */
        const val ACTION_READ_NEXT_CHAPTER = "com.chaptervoice.READ_NEXT_CHAPTER"
        const val ACTION_READ_PREVIOUS_CHAPTER = "com.chaptervoice.READ_PREVIOUS_CHAPTER"
        const val ACTION_RESTART_CHAPTER = "com.chaptervoice.RESTART_CHAPTER"
        const val ACTION_SEEK = "com.chaptervoice.SEEK"
        const val EXTRA_INDEX = "index"

        /** Jump to paragraph [index] (0-based) of the current chapter. */
        fun seek(context: Context, index: Int) {
            val intent = Intent(context, ReaderService::class.java).setAction(ACTION_SEEK).putExtra(EXTRA_INDEX, index)
            ContextCompat.startForegroundService(context, intent)
        }
        const val ACTION_SETTINGS_CHANGED = "com.chaptervoice.SETTINGS_CHANGED"
        const val ACTION_STOP = "com.chaptervoice.STOP"
        const val ACTION_RETRY = "com.chaptervoice.RETRY"
        const val EXTRA_URL = "url"
        private const val DEFAULT_LANGUAGE = "en"
        /** How long a paragraph that is only "…" stays silent. */
        private val RETRY_DELAYS_MS = longArrayOf(2_000, 6_000)
    private const val SILENCE_MS = 900L

        private const val CHANNEL_ID = "reader"
        private const val NOTIFICATION_ID = 1

        fun send(context: Context, action: String, url: String? = null) {
            val intent = Intent(context, ReaderService::class.java).setAction(action)
            url?.let { intent.putExtra(EXTRA_URL, it) }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var settings: AppSettings
    private lateinit var fetcher: ChapterFetcher
    private lateinit var tts: TextToSpeech
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private lateinit var wakeLock: PowerManager.WakeLock

    private var ttsReady = false
    private var afterTtsReady: (() -> Unit)? = null

    private var chapter: Chapter? = null
    private var pieces: List<String> = emptyList()
    private var index = 0
    private var playing = false

    /** Makes Android see ChapterVoice as the app playing, so media buttons come here. */
    private val silentAudio = SilentAudio()

    /** Increased whenever queued speech becomes stale, so old callbacks are ignored. */
    private var generation = 0
    private var loadJob: Job? = null
    private var prefetch: Pair<String, Deferred<Result<Chapter>>>? = null
    private var chaptersRead = 0

    /** Which chapters were read and when, and where the user last did something. */
    private lateinit var log: ListeningLog

    /** Set when a chapter ends and the next one is loaded on its own (not by the user). */
    private var autoAdvance = false

    /** Pauses reading when the sleep timer in minutes runs out; restarted by every press. */
    private var sleepJob: Job? = null
    private var sleepEndsAt = 0L

    /** The sleep timer ran out while the next chapter was loading: do not start it. */
    private var holdAfterLoad = false
    /** Pause was pressed while the next chapter was loading: it stays paused once loaded. */
    private var pausedWhileLoading = false
    /** The next load starts paused (the user is reading the text, not listening). */
    private var stayPausedAfterLoad = false

    /** Unlocking the phone counts as a sign the user is awake. */
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                ev("phone unlocked")
                userTouched()
            }
        }
    }

    /** A chapter that could not be loaded, to try again. */
    private var failedUrl: String? = null

    /** The address the current chapter was opened with (its key in the offline store). */
    private var requestedUrl: String? = null

    private var focusRequest: AudioFocusRequestCompat? = null
    private var resumeOnFocusGain = false
    private var noisyRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                ev("headphones unplugged -> pause")
                pause()
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        EventLog.add("reader service created")
        settings = AppSettings(this)
        log = ListeningLog.get(this)
        ContextCompat.registerReceiver(this, unlockReceiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        val userAgent = runCatching { WebSettings.getDefaultUserAgent(this) }
            .getOrDefault("Mozilla/5.0 (Linux; Android) Mobile")
        fetcher = ChapterFetcher(userAgent) { url -> CookieManager.getInstance().getCookie(url) }
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ChapterVoice:reader")
            .apply { setReferenceCounted(false) }

        if (TextCleaner.dictionary == null) {
            scope.launch(Dispatchers.IO) {
                TextCleaner.dictionary = runCatching {
                    val words = assets.open("words_en.txt").bufferedReader().useLines { it.toList() }
                    val acronyms = assets.open("acronyms_en.txt").bufferedReader().useLines { it.toList() }
                    TextCleaner.Dictionary.load(words.asSequence(), acronyms.asSequence())
                }.getOrNull()
            }
        }

        createChannel()
        mediaSession = MediaSessionCompat(this, "ChapterVoice").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
                    val key = if (Build.VERSION.SDK_INT >= 33) {
                        mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, android.view.KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION") mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (key?.action == android.view.KeyEvent.ACTION_DOWN) ev("media button ${android.view.KeyEvent.keyCodeToString(key.keyCode)}")
                    return super.onMediaButtonEvent(mediaButtonEvent)
                }
                override fun onPlay() {
                    ev("session: play (media player, watch or headphones)")
                    userTouched()
                    if (failedUrl != null) retry() else if (chapter == null && loadJob?.isActive != true) resumeLast() else resume()
                }
                override fun onPause() { ev("session: pause (media player, watch or headphones)"); userTouched(); pause() }
                override fun onStop() { ev("session: stop"); userTouched(); stopReading() }
                override fun onSkipToNext() { ev("session: next"); userTouched(); nextChapter() }
                override fun onSkipToPrevious() { ev("session: previous"); userTouched(); restartChapter() }
                override fun onFastForward() { userTouched(); skipParagraph(1) }
                override fun onRewind() { userTouched(); skipParagraph(-1) }
            })
            // Media buttons after the reader stopped reach MediaButtons, which starts it again.
            setMediaButtonReceiver(
                android.app.PendingIntent.getBroadcast(
                    this@ReaderService, 0,
                    Intent(Intent.ACTION_MEDIA_BUTTON).setClass(this@ReaderService, MediaButtons::class.java),
                    android.app.PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            isActive = true
        }

        createTts()
    }

    /** The engine package in use ("" = the phone's default engine). */
    private var currentEngine = ""

    /** Set when the engine was switched mid-chapter, to continue once the new one is ready. */
    private var resumeAfterEngineSwitch = false

    private fun createTts() {
        currentEngine = settings.ttsEngine
        tts = TextToSpeech(this, this, currentEngine.ifEmpty { null })
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                scope.launch { onPieceStarted(utteranceId) }
            }

            override fun onDone(utteranceId: String) {
                scope.launch { onPieceDone(utteranceId) }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) {
                scope.launch { ev("tts error on $utteranceId"); onPieceDone(utteranceId) }
            }

            override fun onError(utteranceId: String, errorCode: Int) {
                scope.launch { ev("tts error $errorCode on $utteranceId"); onPieceDone(utteranceId) }
            }
        })
    }

    override fun onInit(status: Int) {
        ev("tts ready status=$status engine=$currentEngine")
        if (status != TextToSpeech.SUCCESS) {
            showError(getString(R.string.error_tts_init))
            return
        }
        ttsReady = true
        applyVoiceSettings()
        if (resumeAfterEngineSwitch) {
            resumeAfterEngineSwitch = false
            applyLanguage(chapter)
            if (playing && pieces.isNotEmpty()) speakFrom(index)
        }
        afterTtsReady?.invoke()
        afterTtsReady = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (intent?.action != null) ev("command ${intent.action?.substringAfterLast('.')}")
        if (intent?.action != null) userTouched()
        when (intent?.action) {
            ACTION_PLAY_URL -> intent.getStringExtra(EXTRA_URL)?.let { url ->
                chaptersRead = 0
                whenTtsReady { load(url, html = null) }
            }
            ACTION_PLAY_PENDING_PAGE -> ReaderState.pendingPage?.let { (url, html) ->
                ReaderState.pendingPage = null
                chaptersRead = 0
                whenTtsReady { load(url, html) }
            }
            ACTION_TOGGLE -> when {
                playing -> pause()
                loadJob?.isActive == true -> if (pausedWhileLoading) resume() else pause()
                else -> playOrRetry()
            }
            ACTION_RETRY -> retry()
            ACTION_RESUME_LAST -> if (failedUrl != null) retry() else if (chapter == null && loadJob?.isActive != true) resumeLast() else if (!playing) resume()
            ACTION_NEXT_PARAGRAPH -> skipParagraph(1)
            ACTION_PREV_PARAGRAPH -> skipParagraph(-1)
            ACTION_NEXT_CHAPTER -> nextChapter()
            ACTION_PAUSE -> pause()
            ACTION_READ_NEXT_CHAPTER, ACTION_READ_PREVIOUS_CHAPTER -> {
                // Reading oneself: a paused reader stays paused in the new chapter.
                stayPausedAfterLoad = !playing && loadJob?.isActive != true
                chaptersRead = 0
                if (intent.action == ACTION_READ_NEXT_CHAPTER) nextChapter() else previousChapter()
            }
            ACTION_RESTART_CHAPTER -> restartChapter()
            ACTION_SEEK -> seekTo(intent.getIntExtra(EXTRA_INDEX, index))
            ACTION_SETTINGS_CHANGED -> onSettingsChanged()
            ACTION_STOP -> stopReading()
        }
        if (chapter == null && loadJob?.isActive != true && intent?.action !in setOf(ACTION_PLAY_URL, ACTION_PLAY_PENDING_PAGE, ACTION_RESUME_LAST, ACTION_RETRY)) {
            // Nothing to control (e.g. a stale notification button): shut down again.
            stopReading()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        ev("reader service destroyed")
        generation++
        scope.cancel()
        runCatching { unregisterReceiver(unlockReceiver) }
        tts.stop()
        tts.shutdown()
        abandonFocus()
        unregisterNoisy()
        if (wakeLock.isHeld) wakeLock.release()
        mediaSession.release()
        silentAudio.release()
        super.onDestroy()
    }

    private fun whenTtsReady(action: () -> Unit) {
        if (ttsReady) action() else afterTtsReady = action
    }

    // ---------------------------------------------------------------- loading chapters

    private fun load(url: String, html: String?) {
        ev("load ${url.takeLast(60)} page=${html != null} auto=$autoAdvance")
        generation++
        tts.stop()
        playing = false
        loadJob?.cancel()
        settings.lastUrl = url
        requestedUrl = url
        pausedWhileLoading = stayPausedAfterLoad
        stayPausedAfterLoad = false
        ReaderState.update {
            it.copy(status = ReaderStatus.LOADING, chapterUrl = url, message = null, currentText = "")
        }
        updateNotification()

        val previous = chapter
        val begin = startAt
        startAt = StartAt.SAVED
        loadJob = scope.launch {
            var result = if (html != null) {
                withContext(Dispatchers.Default) { runCatching { ChapterParser.parseHtml(html, url, settings.nextMode) } }
            } else {
                // A chapter fetched ahead long ago may have failed (the phone was asleep): fetch it again.
                takePrefetch(url)?.await()?.takeIf { it.isSuccess } ?: fetch(url, referrer = previous?.url)
            }
            // The network is often still waking up after a long pause: try a couple more times.
            var tries = 0
            while (html == null && result.isFailure && isTransient(result.exceptionOrNull()) && tries < RETRY_DELAYS_MS.size) {
                delay(RETRY_DELAYS_MS[tries++])
                result = fetch(url, referrer = previous?.url)
            }

            val autoNext = previous != null && previous.nextUrl == url
            val loaded = result.getOrElse { error ->
                // The next chapter does not exist (yet): the book is read up to date.
                if (autoNext && error is HttpStatusException && error.statusCode == 404) markCaughtUp(previous!!)
                failedUrl = url
                showError(describe(error))
                return@launch
            }
            if (loaded.paragraphs.isEmpty()) {
                if (autoNext) markCaughtUp(previous!!)
                failedUrl = url
                showError(getString(R.string.error_no_text))
                return@launch
            }
            fun sameAsPrevious(c: Chapter) = previous != null &&
                (c.url == previous.url || c.textFingerprint == previous.textFingerprint)
            var current = loaded
            if (html == null && sameAsPrevious(current)) {
                // A copy saved ahead of time while the chapter was not out yet (the site sent
                // back the chapter before it) would hide the chapter for good: ask the site again.
                val store = OfflineStore.get(this@ReaderService)
                if (store.get(url) != null) {
                    ev("saved copy of ${url.takeLast(60)} is the chapter before: asking the site again")
                    store.remove(url)
                    val again = fetch(url, referrer = previous?.url)
                    val fresh = again.getOrElse { error ->
                        // The site did not answer: that says nothing about whether the chapter exists.
                        failedUrl = url
                        showError(describe(error))
                        return@launch
                    }
                    if (fresh.paragraphs.isNotEmpty()) current = fresh
                }
            }
            if (html == null && sameAsPrevious(current)) {
                ev("no more chapters: asked ${url.takeLast(60)}, got ${current.url.takeLast(60)} '${current.title.take(40)}' sameText=${current.textFingerprint == previous?.textFingerprint}")
                // The site redirected back to the same page or to an index: the novel has ended.
                markCaughtUp(previous!!)
                finish(getString(R.string.message_no_more_chapters))
                // Play asks the site for the next chapter again, it may be out by then.
                chapterDone = true
                return@launch
            }
            failedUrl = null
            // Loaded: from here on nothing is loading any more (play and pause act on the chapter).
            if (loadJob === coroutineContext[Job]) loadJob = null
            start(current, begin)
        }
        // A site that never answers (or a fetch stuck after the phone slept) must not leave
        // the player loading for ever: give up, so play / retry can try again.
        val job = loadJob
        scope.launch {
            delay(LOAD_TIMEOUT_MS)
            if (loadJob === job && job?.isActive == true) {
                job.cancel()
                ev("load took too long, given up")
                failedUrl = url
                showError(getString(R.string.error_load_timeout))
            }
        }
    }

    /** Errors that often go away by themselves: no network yet, a slow or busy site. */
    private val LOAD_TIMEOUT_MS = 70_000L

    private fun isTransient(error: Throwable?): Boolean = when (error) {
        is HttpStatusException -> error.statusCode == 429 || error.statusCode >= 500
        is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException -> true
        is javax.net.ssl.SSLException -> true
        is java.io.IOException -> true
        else -> false
    }

    /** Play: or, after a chapter failed to load, try loading it again. */
    private fun playOrRetry() = if (failedUrl != null) retry() else resume()

    /**
     * Loads the chapter that failed again. Without one (the reader was restarted in the
     * background and forgot it), the book shown in the player continues where the
     * library has it: its last chapter, at the saved paragraph.
     */
    private fun retry() {
        ev("retry")
        val shown = ReaderState.state.value.chapterUrl?.let { BookKey.of(it) }?.let { BookStore.get(this).get(it) }
        val loadingUrl = ReaderState.state.value.takeIf { it.status == ReaderStatus.LOADING }?.chapterUrl
        val url = failedUrl ?: loadingUrl ?: shown?.lastChapterUrl ?: requestedUrl
        failedUrl = null
        if (url == null) {
            resumeLast()
            return
        }
        chaptersRead = 0
        whenTtsReady { load(url, html = null) }
    }

    /** Saved (offline) chapters are used first; otherwise the chapter is downloaded. */
    private suspend fun fetch(url: String, referrer: String?): Result<Chapter> =
        withContext(Dispatchers.IO) {
            if (LocalBookParser.isLocal(url)) {
                // A book opened from a file: its chapters are already on the phone.
                return@withContext LocalBooks.chapter(this@ReaderService, url)?.let { Result.success(it) }
                    ?: Result.failure(LocalBookException(getString(R.string.local_book_missing)))
            }
            OfflineStore.get(this@ReaderService).get(url)?.let { return@withContext Result.success(it) }
            runCatching { fetcher.fetch(url, settings.nextMode, referrer) }
        }

    private fun takePrefetch(url: String): Deferred<Result<Chapter>>? {
        val (prefetchUrl, deferred) = prefetch ?: return null
        prefetch = null
        return if (prefetchUrl == url) deferred else null.also { deferred.cancel() }
    }

    private fun prefetchNext(current: Chapter) {
        prefetch?.second?.cancel()
        val next = current.nextUrl ?: return
        prefetch = next to scope.async { fetch(next, referrer = current.url) }
    }

    private fun start(fresh: Chapter, begin: StartAt = StartAt.SAVED) {
        // Chapters saved before a text fix get it too.
        val loaded = fresh.copy(paragraphs = ContentExtractor.stripGluedHead(fresh.paragraphs, fresh.heading.ifBlank { fresh.title }))
        val previous = chapter
        chapter = loaded
        chapterDone = false
        applyLanguage(loaded)
        if (previous != null && previous.url != loaded.url) {
            // A bookmark on the previous chapter moves along to this one.
            BookmarkStore.get(this).advance(previous.url, loaded.url, loaded.pageTitle.ifBlank { loaded.title })
        }
        pieces = buildPieces(loaded)
        // Continue where reading stopped last time in this chapter, if it was started before.
        val saved = ReadingPositions.get(this).get(requestedUrl ?: loaded.url)
        // Just switched here from another site: the same paragraph as there.
        val switched = SiteSwitch.takeStart(requestedUrl ?: loaded.url)
        index = when {
            begin == StartAt.BEGINNING -> 0
            begin == StartAt.END -> pieces.lastIndex
            switched != null -> ParagraphMatch.indexIn(pieces, switched.text, switched.fraction)
            else -> saved?.index?.takeIf { it in 1..pieces.lastIndex } ?: 0
        }
        resumeMessage = if (index > 0) getString(R.string.resumed_from, index + 1) else null
        updateLibrary(loaded)
        updateMetadata(loaded, null)
        prefetchNext(loaded)
        val next = loaded.nextUrl
        if (next != null && settings.preloadCount > 0 && !LocalBookParser.isLocal(next)) DownloadWorker.preload(this, next, settings.preloadCount, from = loaded.url)
        val key = requestedUrl ?: loaded.url
        log.chapterStarted(BookKey.of(loaded.url) ?: key, key, loaded.title, automatic = autoAdvance, index = index, total = pieces.size)
        autoAdvance = false
        if (pausedWhileLoading) {
            pausedWhileLoading = false
            holdAfterLoad = false
            ev("loaded, stays paused (paused while loading)")
            publishState(ReaderStatus.PAUSED)
            return
        }
        if (holdAfterLoad) {
            ev("loaded, held by sleep timer")
            // The sleep timer ran out on the way here.
            holdAfterLoad = false
            publishState(ReaderStatus.PAUSED, getString(R.string.message_sleep_timer))
            return
        }
        ev("loaded, reading starts")
        resume()
    }

    /** Puts the book at the top of the library and finds its cover if it has none yet. */
    private fun updateLibrary(loaded: Chapter) {
        val key = BookKey.of(loaded.url) ?: return
        val books = BookStore.get(this)
        val local = LocalBookParser.isLocal(loaded.url)
        val name = if (local) loaded.pageTitle.ifBlank { key } else BookNames.guess(key, loaded.pageTitle)
        books.touch(key, name, requestedUrl ?: loaded.url, loaded.title, loaded.coverUrl)
        UpdateChecker.clear(this, key)
        val book = books.get(key) ?: return
        scope.launch {
            var cover = book.coverUrl
            if (cover == null && !book.coverChecked && !local) {
                // The book's own page (the chapter address without the chapter) nearly always shows the cover.
                val bookPage = loaded.url.substringBefore("://") + "://" + key
                cover = withContext(Dispatchers.IO) {
                    runCatching { CoverFinder.find(fetcher.fetchDocument(bookPage, referrer = loaded.url)) }.getOrNull()
                }
                books.setCover(key, cover)
            }
            if (cover != null && chapter === loaded) {
                val art = ImageCache.load(this@ReaderService, cover, referer = loaded.url)
                if (chapter === loaded) {
                    updateMetadata(loaded, art)
                    publishState(ReaderState.state.value.status, ReaderState.state.value.message)
                }
            }
        }
    }

    /** Title, book and cover for the notification, lock screen and Bluetooth displays. */
    private fun updateMetadata(loaded: Chapter, art: Bitmap?) {
        val book = BookKey.of(loaded.url)?.let { BookStore.get(this).get(it) }
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, loaded.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, book?.name ?: hostOf(loaded.url))
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, book?.name ?: "")
                .apply { if (art != null) putBitmap(MediaMetadataCompat.METADATA_KEY_ART, art) }
                .build(),
        )
    }

    private fun maxPieceLength(): Int =
        TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3000)

    // ---------------------------------------------------------------- playback

    /** Reading stopped because the chapter was read to its end: play goes on with the next one. */
    private var chapterDone = false

    private fun resume() {
        ev("resume")
        if (loadJob?.isActive == true) {
            // Play while the next chapter loads: it starts as soon as it is there.
            pausedWhileLoading = false
            holdAfterLoad = false
            publishState(ReaderStatus.LOADING)
            return
        }
        if (chapter == null || pieces.isEmpty()) return
        if (chapterDone) {
            chapterDone = false
            if (chapter?.nextUrl != null) {
                nextChapter()
                return
            }
        }
        if (!requestFocus()) {
            ev("resume refused: no audio focus")
            return
        }
        playing = true
        silentAudio.start()
        if (sleepJob?.isActive != true) armSleepTimer()
        if (!wakeLock.isHeld) wakeLock.acquire(6 * 60 * 60 * 1000L)
        registerNoisy()
        speakFrom(index)
    }

    private fun pause() {
        ev("pause")
        if (!playing) {
            // Between two chapters nothing is being read, but the next one would start
            // reading on its own once loaded.
            if (loadJob?.isActive == true && !pausedWhileLoading) {
                pausedWhileLoading = true
                cancelSleepTimer()
                publishState(ReaderStatus.PAUSED)
            }
            return
        }
        cancelSleepTimer()
        playing = false
        silentAudio.stop()
        generation++
        tts.stop()
        if (wakeLock.isHeld) wakeLock.release()
        unregisterNoisy()
        publishState(ReaderStatus.PAUSED)
    }

    /** Id of the last utterance of the chapter; when it is done, the chapter is done. */
    private var lastUtteranceId: String? = null

    /**
     * Queues the chapter from piece [start]. Each piece is spoken as its own utterance,
     * or sentence by sentence when a sentence pause is set, with silence in between
     * as configured. Utterance ids are "generation:piece:sentence".
     */
    private fun speakFrom(start: Int) {
        generation++
        index = start.coerceIn(0, pieces.lastIndex)
        val params = Bundle()
        val paragraphPause = settings.paragraphPauseMs.toLong()
        val sentencePause = settings.sentencePauseMs.toLong()
        var first = true
        for (i in index..pieces.lastIndex) {
            val parts = if (sentencePause > 0) TextChunker.sentences(pieces[i]).ifEmpty { listOf(pieces[i]) } else listOf(pieces[i])
            parts.forEachIndexed { k, part ->
                val id = "$generation:$i:$k"
                val mode = if (first) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                // A paragraph that is only "…" is a silence in the story, not something to say.
                if (TextCleaner.isSilence(part)) tts.playSilentUtterance(SILENCE_MS, mode, id) else tts.speak(part, mode, params, id)
                first = false
                lastUtteranceId = id
                if (k < parts.lastIndex) {
                    tts.playSilentUtterance(sentencePause, TextToSpeech.QUEUE_ADD, "pause")
                }
            }
            if (i < pieces.lastIndex && paragraphPause > 0) {
                tts.playSilentUtterance(paragraphPause, TextToSpeech.QUEUE_ADD, "pause")
            }
        }
        publishState(ReaderStatus.PLAYING)
    }

    /** The piece index from an utterance id of the current generation, or null. */
    private fun parseId(id: String): Int? {
        val parts = id.split(':').takeIf { it.size == 3 } ?: return null
        return if (parts[0].toIntOrNull() == generation) parts[1].toIntOrNull() else null
    }

    private fun onPieceStarted(id: String) {
        val i = parseId(id) ?: return
        val changed = i != index
        index = i
        publishState(ReaderStatus.PLAYING, if (changed) null else resumeMessage)
        if (changed) resumeMessage = null
        savePosition()
    }

    /** "Continuing from paragraph N", shown until the next paragraph starts. */
    private var resumeMessage: String? = null

    /** Remembers the paragraph reached, so reading can continue here after a restart. */
    private fun savePosition() {
        val current = chapter ?: return
        val key = requestedUrl ?: current.url
        ReadingPositions.get(this).save(key, current.title, index, pieces.size)
    }

    private fun onPieceDone(id: String) {
        parseId(id) ?: return
        if (playing && id == lastUtteranceId) onChapterFinished()
    }

    private fun onChapterFinished() {
        ev("chapter read to the end, chaptersRead=${chaptersRead + 1} limit=${settings.chapterLimit} auto=${settings.autoContinue}")
        chaptersRead++
        log.chapterFinished(requestedUrl ?: chapter?.url ?: "")
        listOfNotNull(requestedUrl, chapter?.url).forEach { ReadingPositions.get(this).remove(it) }
        if (settings.deleteAfterRead) {
            listOfNotNull(requestedUrl, chapter?.url).forEach { OfflineStore.get(this).remove(it) }
        }
        ReaderState.update { it.copy(chaptersRead = chaptersRead) }
        val limit = settings.chapterLimit
        when {
            !settings.autoContinue -> {
                finish(getString(R.string.message_chapter_done))
                chapterDone = true
            }
            limit in 1..chaptersRead -> {
                finish(getString(R.string.message_limit_reached, chaptersRead))
                chapterDone = true
            }
            mediaMuted() -> {
                // Nothing can be heard: going on would only read the book on in silence.
                finish(getString(R.string.message_muted))
                chapterDone = true
            }
            else -> {
                autoAdvance = true
                nextChapter()
            }
        }
    }

    // ---------------------------------------------------------------- sleep

    /**
     * The user did something (a press anywhere, or unlocking the phone): remembered for
     * the guess of where they fell asleep, and the sleep timer starts over.
     */
    private fun userTouched() {
        val current = chapter
        val key = current?.let { requestedUrl ?: it.url }
        log.touched(current?.let { BookKey.of(it.url) ?: key }, key, current?.title.orEmpty(), index, pieces.size)
        holdAfterLoad = false
        // The chapter limit also counts from the last press: after it stopped reading,
        // playing again gives the full number of chapters once more.
        if (chaptersRead != 0) {
            chaptersRead = 0
            ReaderState.update { it.copy(chaptersRead = 0) }
        }
        if (playing || loadJob?.isActive == true) armSleepTimer()
    }

    /** Starts the sleep timer in minutes from now, if one is set. */
    private fun armSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        val minutes = settings.sleepMinutes
        if (minutes <= 0) {
            sleepEndsAt = 0L
            ReaderState.update { it.copy(sleepEndsAt = 0L) }
            return
        }
        val ms = minutes * 60_000L
        sleepEndsAt = System.currentTimeMillis() + ms
        ReaderState.update { it.copy(sleepEndsAt = sleepEndsAt) }
        sleepJob = scope.launch {
            delay(ms)
            sleepJob = null
            sleepEndsAt = 0L
            ev("sleep timer ran out")
            if (playing) {
                pause()
                publishState(ReaderStatus.PAUSED, getString(R.string.message_sleep_timer))
            } else if (loadJob?.isActive == true) {
                holdAfterLoad = true
            }
            ReaderState.update { it.copy(sleepEndsAt = 0L) }
        }
    }

    private fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        sleepEndsAt = 0L
        ReaderState.update { it.copy(sleepEndsAt = 0L) }
    }

    /** Remember that [last] is the newest chapter, so new ones can be looked for later. */
    private fun markCaughtUp(last: Chapter) {
        if (LocalBookParser.isLocal(last.url)) return
        BookKey.of(last.url)?.let { BookStore.get(this).markCaughtUp(it) }
    }

    private fun nextChapter() {
        ev("next chapter")
        val current = chapter ?: return
        val next = current.nextUrl
        if (next == null) {
            stayPausedAfterLoad = false
            markCaughtUp(current)
            finish(getString(R.string.message_no_next_found))
            return
        }
        scope.launch {
            // A short pause between chapters sounds more natural.
            if (playing) delay(600)
            load(next, html = null)
        }
    }

    /** The chapter before [current]: its "previous" link, or the address with the number one lower. */
    private fun previousChapterUrl(current: Chapter): String? {
        current.previousUrl?.let { return it }
        if (LocalBookParser.isLocal(current.url)) return null
        val number = ChapterLocator.numberOf(current.title, current.url) ?: return null
        if (number <= 1) return null
        return NextChapterResolver.urlForChapter(requestedUrl ?: current.url, number - 1, number)
    }

    private fun previousChapter() {
        ev("previous chapter")
        val current = chapter ?: return
        val url = previousChapterUrl(current) ?: run {
            stayPausedAfterLoad = false
            return
        }
        load(url, html = null)
    }

    private fun seekTo(target: Int) {
        if (pieces.isEmpty()) return
        chapterDone = false
        index = target.coerceIn(0, pieces.lastIndex)
        if (playing) {
            speakFrom(index)
        } else {
            publishState(ReaderStatus.PAUSED)
            savePosition()
        }
    }

    /** Back to the first paragraph, and play. */
    private enum class StartAt { SAVED, BEGINNING, END }

    /** Where to start the next chapter that is loaded. */
    private var startAt = StartAt.SAVED

    /**
     * Goes back to the previous chapter: its start, or with [atEnd] its last paragraph.
     * Uses the page's "previous" link, or else the chapter number in the address.
     */
    private fun previousChapter(atEnd: Boolean) {
        val current = chapter ?: return
        val number = NextChapterResolver.chapterNumberIn(current.heading.ifBlank { current.title })
        val target = current.previousUrl
            ?: number?.takeIf { it > 1 && !LocalBookParser.isLocal(current.url) }?.let { NextChapterResolver.urlForChapter(current.url, it - 1, it) }
        if (target == null) {
            ReaderState.update { it.copy(message = getString(R.string.message_no_previous)) }
            return
        }
        startAt = if (atEnd) StartAt.END else StartAt.BEGINNING
        load(target, html = null)
    }

    private fun restartChapter() {
        ev("restart chapter")
        if (pieces.isEmpty()) return
        chapterDone = false
        // Already at the start: back to the previous chapter.
        if (index == 0) {
            previousChapter(atEnd = false)
            return
        }
        index = 0
        if (playing) speakFrom(0) else resume()
    }

    private fun skipParagraph(delta: Int) {
        if (pieces.isEmpty()) return
        chapterDone = false
        // Back from the first paragraph: the end of the previous chapter.
        if (delta < 0 && index == 0) {
            previousChapter(atEnd = true)
            return
        }
        val target = (index + delta).coerceIn(0, pieces.lastIndex)
        if (playing) {
            speakFrom(target)
        } else {
            index = target
            publishState(ReaderStatus.PAUSED)
        }
    }

    private fun onSettingsChanged() {
        if (settings.ttsEngine != currentEngine) {
            // A different engine (e.g. SherpaTTS): replace the TTS instance and continue.
            generation++
            ttsReady = false
            resumeAfterEngineSwitch = true
            runCatching { tts.stop(); tts.shutdown() }
            createTts()
            return
        }
        if (!ttsReady) return
        applyVoiceSettings()
        applyLanguage(chapter)
        // Pronunciation rules or "read the heading" may have changed: rebuild the text.
        chapter?.let { current ->
            val rebuilt = buildPieces(current)
            if (rebuilt != pieces && rebuilt.isNotEmpty()) {
                pieces = rebuilt
                index = index.coerceIn(0, pieces.lastIndex)
            }
        }
        ev("settings changed")
        if (playing) {
            speakFrom(index)
        } else if (chapter != null) {
            // Paused: still refresh the player (e.g. "text rules off").
            val shown = ReaderState.state.value
            publishState(shown.status, shown.message)
        }
    }

    /** The chapter as cleaned pieces of text, ready for the TTS engine. */
    private fun buildPieces(loaded: Chapter): List<String> {
        val bookKey = BookKey.of(loaded.url)
        val withHeading = settings.readTitle && loaded.heading.isNotBlank()
        var raw = buildList {
            if (withHeading) add(loaded.heading)
            addAll(loaded.paragraphs)
        }
        val english = loaded.language == null || loaded.language.startsWith("en")
        if (settings.rulesActive(bookKey) && english && settings.repairLetters) {
            // First, so the other rules see whole words.
            raw = RemovedLetters.fix(raw, TextCleaner.dictionary?.let { d -> { w: String -> d.isWord(w) } })
        }
        if (settings.rulesActive(bookKey) && settings.skipNotes) raw = AuthorNotes.strip(raw)
        if (settings.rulesActive(bookKey) && settings.stripWatermarks) {
            // The chapter's own site, the sites in the app and the sites of the books read.
            val sites = listOf(hostOf(loaded.url)) + QuickSites.groups.flatMap { it.sites } +
                BookStore.get(this).items.value.map { hostOf(it.lastChapterUrl) }
            raw = Watermarks.strip(raw, sites)
        }
        // "Y-you" read as "why you": spelled out as the word repeated instead.
        if (settings.rulesActive(bookKey) && settings.fixStutter) raw = Stutter.fix(raw)
        if (settings.rulesActive(bookKey) && english) {
            if (settings.apostropheRule) {
                raw = Contractions.fixMissingPossessives(raw.map { Contractions.fixMissingApostrophes(it) })
            }
            // Tense before expanding: apostrophes must be in place for "dont" -> "didn't", and the
            // "he'd been" / "didn't" this writes is then spelled out with the rest of the narration.
            if (settings.fixTense) {
                val skip = if (withHeading) 1 else 0
                val isWord = TextCleaner.dictionary?.let { d -> { w: String -> d.isWord(w) } }
                raw = raw.take(skip) + TenseFixer.fix(raw.drop(skip), isWord)
            }
            if (settings.expandContractions) raw = Contractions.expandOutsideQuotes(raw)
        }
        // With text rules switched off, the text is read exactly as written.
        val text = if (settings.rulesActive(bookKey)) {
            val pronunciation = settings.pronunciation(bookKey)
            raw.map { TextCleaner.clean(it, loaded.language, pronunciation) }
        } else {
            raw
        }.filter { it.isNotBlank() }
        return TextChunker.chunk(text, maxPieceLength())
    }

    private fun applyVoiceSettings() {
        tts.setSpeechRate(settings.speechRate)
        tts.setPitch(settings.pitch)
    }

    /** Shown in the player when no voice is installed for the chapter's language. */
    private var voiceWarning: String? = null

    /**
     * Picks the TTS language (the chosen one, or the chapter's own) and the chosen voice.
     * Without this, the engine speaks in its own default language, whatever the text is.
     */
    private fun applyLanguage(loaded: Chapter?) {
        val chosen = settings.ttsLanguage
        val tag = if (chosen == "auto") loaded?.language ?: DEFAULT_LANGUAGE else chosen
        val locale = Locale.forLanguageTag(tag)
        val result = tts.setLanguage(locale)
        voiceWarning = if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            getString(R.string.error_voice_missing, locale.getDisplayLanguage(Locale.getDefault()))
        } else {
            null
        }
        val voiceName = settings.ttsVoice(locale.language)
        if (voiceName.isNotEmpty()) {
            runCatching { tts.voices?.firstOrNull { it.name == voiceName } }.getOrNull()?.let { tts.voice = it }
        }
    }

    /** Stops after the current chapter but keeps the notification so the user can continue. */
    private fun finish(message: String) {
        ev("stopped: $message")
        cancelSleepTimer()
        playing = false
        silentAudio.stop()
        generation++
        tts.stop()
        if (wakeLock.isHeld) wakeLock.release()
        unregisterNoisy()
        if (pieces.isNotEmpty()) index = pieces.lastIndex
        publishState(ReaderStatus.FINISHED, message)
    }

    /** Reads on in the book read most recently, where it stopped (from a media button). */
    private fun resumeLast() {
        ev("resume last book")
        val url = BookStore.get(this).items.value.firstOrNull()?.lastChapterUrl
        if (url == null) {
            stopReading()
            return
        }
        chaptersRead = 0
        whenTtsReady { load(url, html = null) }
    }

    private fun stopReading() {
        ev("stop (reader closes)")
        failedUrl = null
        cancelSleepTimer()
        holdAfterLoad = false
        pausedWhileLoading = false
        playing = false
        silentAudio.stop()
        generation++
        loadJob?.cancel()
        prefetch?.second?.cancel()
        prefetch = null
        tts.stop()
        chapter = null
        pieces = emptyList()
        abandonFocus()
        unregisterNoisy()
        if (wakeLock.isHeld) wakeLock.release()
        ReaderState.update { ReaderUiState() }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun showError(message: String) {
        ev("error: $message")
        cancelSleepTimer()
        playing = false
        silentAudio.stop()
        generation++
        if (wakeLock.isHeld) wakeLock.release()
        unregisterNoisy()
        publishState(ReaderStatus.ERROR, message)
    }

    private fun describe(error: Throwable): String = when (error) {
        is HttpStatusException -> getString(R.string.error_http, error.statusCode)
        is java.net.UnknownHostException -> getString(R.string.error_offline)
        is java.net.SocketTimeoutException -> getString(R.string.error_timeout)
        is LocalBookException -> error.message.orEmpty()
        else -> getString(R.string.error_generic, error.message ?: error.javaClass.simpleName)
    }

    /** Rough time left in the chapter: about 900 characters a minute at normal speed. */
    private fun minutesLeft(): Int {
        if (pieces.isEmpty()) return 0
        val chars = pieces.drop(index).sumOf { it.length }
        return kotlin.math.ceil(chars / (900.0 * settings.speechRate.coerceAtLeast(0.3f))).toInt()
    }

    private fun publishState(status: ReaderStatus, message: String? = null) {
        val current = chapter
        val book = current?.let { BookKey.of(it.url) }?.let { BookStore.get(this).get(it) }
        ReaderState.update {
            it.copy(
                status = status,
                chapterUrl = current?.url ?: it.chapterUrl,
                warning = voiceWarning,
                rulesOff = current != null && !settings.rulesActive(BookKey.of(current.url)),
                chapterTitle = current?.title,
                position = if (pieces.isEmpty()) 0 else index + 1,
                total = pieces.size,
                currentText = pieces.getOrNull(index).orEmpty(),
                previousText = pieces.getOrNull(index - 1).orEmpty(),
                pieces = pieces,
                nextText = pieces.getOrNull(index + 1).orEmpty(),
                hasNext = current?.nextUrl != null,
                hasPrevious = current?.let { previousChapterUrl(it) } != null,
                minutesLeft = minutesLeft(),
                bookName = book?.name,
                coverUrl = book?.coverUrl,
                message = message,
                chaptersRead = chaptersRead,
            )
        }
        val state = when (status) {
            ReaderStatus.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            ReaderStatus.LOADING -> PlaybackStateCompat.STATE_BUFFERING
            ReaderStatus.ERROR -> PlaybackStateCompat.STATE_ERROR
            ReaderStatus.IDLE -> PlaybackStateCompat.STATE_NONE
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND,
                )
                .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )
        updateNotification()
    }

    // ---------------------------------------------------------------- audio focus

    private fun requestFocus(): Boolean {
        val request = focusRequest ?: AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributesCompat.Builder()
                    .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                    .setContentType(AudioAttributesCompat.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                ev("audio focus change=$change keepReading=${settings.keepReadingOverOtherAudio} inCall=${inCall()} mode=${audioManager.mode}")
                if (change != AudioManager.AUDIOFOCUS_GAIN && settings.keepReadingOverOtherAudio && !inCall()) {
                    // Another app's sound (often a muted video ad) is not a reason to stop.
                    // The focus is not taken back: that would pause music the user started.
                    return@setOnAudioFocusChangeListener
                }
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS -> {
                        resumeOnFocusGain = false
                        pause()
                    }
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                        resumeOnFocusGain = playing
                        pause()
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) {
                        resumeOnFocusGain = false
                        resume()
                    }
                }
            }
            .build()
            .also { focusRequest = it }
        return AudioManagerCompat.requestAudioFocus(audioManager, request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    /** One line in the event log, with what the reader is doing right now. */
    private fun ev(what: String) {
        val vol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
        val ch = chapter?.let { c -> ChapterLocator.numberOf(c.title, c.url)?.let { "ch$it" } ?: c.title.take(30) } ?: "-"
        EventLog.add(
            "$what | playing=$playing status=${ReaderState.state.value.status} $ch ${index + 1}/${pieces.size} " +
                "loading=${loadJob?.isActive == true} vol=$vol",
        )
    }

    /** The media volume is turned all the way down: nothing read aloud can be heard. */
    private fun mediaMuted(): Boolean =
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 || audioManager.isStreamMute(AudioManager.STREAM_MUSIC)

    /** A phone or video call is ringing or going on: then reading always pauses. */
    private fun inCall(): Boolean = audioManager.mode in setOf(
        AudioManager.MODE_IN_CALL,
        AudioManager.MODE_IN_COMMUNICATION,
        AudioManager.MODE_RINGTONE,
    )

    private fun abandonFocus() {
        focusRequest?.let { AudioManagerCompat.abandonAudioFocusRequest(audioManager, it) }
        focusRequest = null
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        unregisterReceiver(noisyReceiver)
        noisyRegistered = false
    }

    // ---------------------------------------------------------------- notification

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun goForeground() {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = ReaderState.state.value
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = when (state.status) {
            ReaderStatus.LOADING -> getString(R.string.status_loading)
            ReaderStatus.ERROR, ReaderStatus.FINISHED -> state.message.orEmpty()
            else -> getString(R.string.status_position, state.position, state.total)
        }
        val playPause = if (playing) {
            NotificationCompat.Action(R.drawable.ic_pause, getString(R.string.action_pause), actionIntent(ACTION_TOGGLE, 1))
        } else {
            NotificationCompat.Action(R.drawable.ic_play, getString(R.string.action_play), actionIntent(ACTION_TOGGLE, 1))
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(state.chapterTitle ?: getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openApp)
            .setDeleteIntent(actionIntent(ACTION_STOP, 5))
            .setOngoing(playing)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_rewind, getString(R.string.action_prev_paragraph), actionIntent(ACTION_PREV_PARAGRAPH, 2))
            .addAction(playPause)
            .addAction(R.drawable.ic_skip_next, getString(R.string.action_next_chapter), actionIntent(ACTION_NEXT_CHAPTER, 3))
            .addAction(R.drawable.ic_stop, getString(R.string.action_stop), actionIntent(ACTION_STOP, 4))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this, requestCode, Intent(this, ReaderService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun hostOf(url: String): String = runCatching { URI(url).host.removePrefix("www.") }.getOrDefault("")
}
