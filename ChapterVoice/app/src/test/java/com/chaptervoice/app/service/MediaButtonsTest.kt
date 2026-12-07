package com.chaptervoice.app.service

import android.app.Application
import android.content.Intent
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Headphone buttons while the reader is stopped. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaButtonsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun press(code: Int, action: Int = KeyEvent.ACTION_DOWN) =
        MediaButtons().onReceive(app, Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(action, code)))

    @Test
    fun playStartsReadingAgain() {
        press(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(ReaderService.ACTION_RESUME_LAST, shadowOf(app).nextStartedService?.action)
    }

    @Test
    fun otherKeysAndKeyUpAreIgnored() {
        press(KeyEvent.KEYCODE_MEDIA_NEXT)
        press(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.ACTION_UP)
        assertNull(shadowOf(app).nextStartedService)
    }
}
