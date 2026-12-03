package com.chaptervoice.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Patterns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import com.chaptervoice.app.browser.TabManager
import com.chaptervoice.app.data.Shortcuts
import com.chaptervoice.app.ui.AppTheme
import com.chaptervoice.app.ui.AppRoot

class MainActivity : ComponentActivity() {

    private lateinit var tabs: TabManager

    /** A URL shared to the app from another app (e.g. a browser). */
    private val incomingUrl = mutableStateOf<String?>(null)

    /** A book file (EPUB, TXT) opened with or shared to the app. */
    private val incomingFile = mutableStateOf<android.net.Uri?>(null)

    /** A chapter to continue, from an app icon shortcut. */
    private val continueUrl = mutableStateOf<String?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* optional */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AdBlocker.start(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleIntent(intent)

        val settings = AppSettings(this)
        tabs = TabManager(this, settings)
        setContent {
            AppTheme(settings) {
                AppRoot(
                    settings = settings,
                    tabs = tabs,
                    incomingUrl = incomingUrl.value,
                    onIncomingUrlHandled = { incomingUrl.value = null },
                    continueUrl = continueUrl.value,
                    onContinueHandled = { continueUrl.value = null },
                    incomingFile = incomingFile.value,
                    onIncomingFileHandled = { incomingFile.value = null },
                )
            }
        }
    }

    override fun onPause() {
        super.onPause()
        tabs.save()
    }

    override fun onDestroy() {
        tabs.destroyAll()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Shortcuts.ACTION_CONTINUE) {
            continueUrl.value = intent.getStringExtra(Shortcuts.EXTRA_URL)
            return
        }
        val file = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" }
            Intent.ACTION_SEND -> @Suppress("DEPRECATION") (intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
            else -> null
        }
        if (file != null) {
            incomingFile.value = file
            return
        }
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        val matcher = Patterns.WEB_URL.matcher(text)
        if (matcher.find()) incomingUrl.value = matcher.group()
    }
}
