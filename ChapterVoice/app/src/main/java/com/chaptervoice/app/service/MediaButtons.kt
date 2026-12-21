package com.chaptervoice.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.KeyEvent

/**
 * Media buttons (headphones, watch, car) while the reader is not running: Android
 * sends them here because ChapterVoice was the last app that played. Play starts
 * reading again where it stopped. While reading, the media session gets the buttons.
 */
class MediaButtons : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MEDIA_BUTTON) return
        val event = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        } ?: return
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return
        com.chaptervoice.app.data.EventLog.init(context)
        com.chaptervoice.app.data.EventLog.add("media button while reader stopped: ${KeyEvent.keyCodeToString(event.keyCode)}")
        if (!isPlayKey(event.keyCode)) return
        // Starting the reader from the background is allowed for media buttons; if the
        // phone refuses anyway, the press is simply ignored instead of crashing.
        runCatching { ReaderService.send(context, ReaderService.ACTION_RESUME_LAST) }
    }

    companion object {
        fun isPlayKey(code: Int) = code == KeyEvent.KEYCODE_MEDIA_PLAY ||
            code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK
    }
}
