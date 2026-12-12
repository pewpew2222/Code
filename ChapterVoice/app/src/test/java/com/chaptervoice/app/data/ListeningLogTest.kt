package com.chaptervoice.app.data

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The listening log and the guess of where the user fell asleep. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListeningLogTest {

    private var now = 1_000_000_000L
    private val minute = 60_000L
    private fun log() = ListeningLog(ApplicationProvider.getApplicationContext(), { now })

    @Test
    fun chaptersThatPlayOnAfterTheLastPressAreAGuess() {
        val log = log()
        log.chapterStarted("book", "u248", "Chapter 248", automatic = false)
        now += 10 * minute
        log.touched("book", "u248", "Chapter 248", 12, 80) // paused and played again, awake
        for (n in 249..265) {
            now += 20 * minute
            log.chapterFinished("u${n - 1}")
            log.chapterStarted("book", "u$n", "Chapter $n", automatic = true)
        }
        assertNull(log.currentGuess())
        now += 5 * minute
        log.touched("book", "u265", "Chapter 265", 30, 90) // woke up and pressed pause
        val guess = log.currentGuess()!!
        assertEquals("u248", guess.touch.url)
        assertEquals(12, guess.touch.index)
        assertEquals(17, guess.chapters)
        assertEquals(18, log.entries.value.size)
        assertEquals("u265", log.entries.value.first().url)
        assertEquals(0L, log.entries.value.first().finishedAt)

        // Kept over a restart of the app, until answered.
        assertEquals("u248", log().currentGuess()?.touch?.url)
        log.clearGuess()
        assertNull(log.currentGuess())
    }

    @Test
    fun listeningAwakeIsNoGuess() {
        val log = log()
        log.chapterStarted("book", "a1", "One", automatic = false)
        // One chapter on its own, then a press: too few to have slept.
        now += 20 * minute
        log.chapterStarted("book", "a2", "Two", automatic = true)
        now += 30 * minute
        log.touched("book", "a2", "Two", 3, 50)
        assertNull(log.currentGuess())
        // Two chapters on their own, but within a short while: not asleep either.
        now += minute
        log.chapterStarted("book", "a3", "Three", automatic = true)
        log.chapterStarted("book", "a4", "Four", automatic = true)
        now += 10 * minute
        log.touched("book", "a4", "Four", 1, 50)
        assertNull(log.currentGuess())
    }

    @Test
    fun restartingTheSameChapterKeepsOneEntry() {
        val log = log()
        log.chapterStarted("book", "x", "X", automatic = false)
        log.chapterStarted("book", "x", "X", automatic = false)
        assertEquals(1, log.entries.value.size)
        log.chapterFinished("x")
        log.chapterStarted("book", "x", "X", automatic = false)
        assertEquals(2, log.entries.value.size)
    }
}
