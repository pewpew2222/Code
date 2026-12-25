package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class StutterTest {
    @Test
    fun aStammerBecomesTheWordRepeated() {
        assertEquals("\u201cYou... you did this?\u201d", Stutter.fix("\u201cY-you did this?\u201d"))
        assertEquals("You... you", Stutter.fix("Y...you"))
        assertEquals("You... you", Stutter.fix("Y…you"))
        assertEquals("You... you", Stutter.fix("Y... you"))
        assertEquals("What... what... what?", Stutter.fix("W-w-what?"))
        assertEquals("That's... that's it.", Stutter.fix("Th-that's it."))
        assertEquals("He said no... no.", Stutter.fix("He said n-no."))
        assertEquals("Jake... Jake!", Stutter.fix("J-Jake!"))
        assertEquals("YOU... YOU", Stutter.fix("Y-YOU"))
    }

    @Test
    fun otherHyphensAndDotsStay() {
        listOf(
            "She re-read the letter.",
            "A co-op and an e-mail.",
            "I-I am fine.",
            "He was well-known.",
            "T-shirt",
            "Wait... what?",
            "The x-ray showed nothing.",
            "So... so what.",
        ).forEach { assertEquals(it, Stutter.fix(it)) }
    }
}
