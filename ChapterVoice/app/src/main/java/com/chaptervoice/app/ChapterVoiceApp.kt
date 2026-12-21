package com.chaptervoice.app

import android.app.Application
import com.chaptervoice.app.data.Backup

class ChapterVoiceApp : Application() {
    override fun onCreate() {
        // An imported backup goes in place before anything reads the app's data.
        Backup.applyPending(this)
        super.onCreate()
        com.chaptervoice.app.data.EventLog.init(this)
    }
}
