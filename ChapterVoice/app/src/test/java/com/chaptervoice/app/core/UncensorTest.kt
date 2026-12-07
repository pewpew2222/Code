package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class UncensorTest {
    private fun u(text: String) = Uncensor.apply(text)

    @Test
    fun maskedWordsAreFilledIn() {
        assertEquals("What the fuck is this shit?", u("What the f*** is this sh*t?"))
        assertEquals("Fuck! You bitch, you fucking bastard.", u("F***! You b*tch, you f***ing b*st*rd."))
        assertEquals("That asshole. Damn it.", u("That a**hole. D*mn it."))
        assertEquals("SHIT", u("SH*T"))
        assertEquals("fuck", u("f*ck"))
    }

    @Test
    fun cutOffWordsAreFinished() {
        assertEquals("Motherfucker—", u("Motherf—"))
        assertEquals("You motherfucker...", u("You motherf..."))
        assertEquals("What the fuck—", u("What the f—"))
        assertEquals("Fuck—", u("Fu—"))
        assertEquals("Bitch-", u("Bitc-"))
    }

    @Test
    fun otherCutsAndStarsStay() {
        assertEquals("W-wait, Sh-she said. As— he— Wha— Mother—", u("W-wait, Sh-she said. As— he— Wha— Mother—"))
        assertEquals("It was *really* bad. ****. Rank #1. C++", u("It was *really* bad. ****. Rank #1. C++"))
    }
}
