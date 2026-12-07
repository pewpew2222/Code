package com.chaptervoice.app.service

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * A silent sound that plays while the reader reads. The voice itself is played by the
 * TTS app, so to Android ChapterVoice looks silent, and Android sends headphone and
 * watch buttons to the last app that did play (a music app). With this track playing,
 * ChapterVoice is the app playing, and its buttons reach the reader like a music app's.
 */
internal class SilentAudio {
    private var track: AudioTrack? = null

    fun start() {
        runCatching {
            val track = track ?: create().also { track = it }
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
        }
    }

    fun stop() {
        runCatching { track?.pause() }
    }

    fun release() {
        runCatching { track?.release() }
        track = null
    }

    private fun create(): AudioTrack {
        val rate = 8000
        val frames = rate // one second of silence, looped
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(frames * 2)
            .build()
        track.write(ShortArray(frames), 0, frames)
        track.setLoopPoints(0, frames, -1)
        return track
    }
}
