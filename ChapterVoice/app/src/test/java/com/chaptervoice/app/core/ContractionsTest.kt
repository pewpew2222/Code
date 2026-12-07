package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class ContractionsTest {
    private fun fix(text: String) = Contractions.fixMissingApostrophes(text)
    private fun narration(vararg paragraphs: String) = Contractions.expandOutsideQuotes(paragraphs.toList())

    @Test
    fun missingApostrophesAreFixed() {
        assertEquals("I don't know. Don't go.", fix("I dont know. Dont go."))
        assertEquals("I'll go now. I'll just kill him.", fix("Ill go now. Ill just kill him."))
        assertEquals("it'd be fine, I'm sure", fix("itd be fine, Im sure"))
        assertEquals("I won't tell. You can't see.", fix("I wont tell. You cant see."))
        assertEquals("I'd rather stay.", fix("Id rather stay."))
        assertEquals("\"What're you talking about? You should've known.\"", fix("\"Whatre you talking about? You shouldve known.\""))
    }

    @Test
    fun realWordsStayWhenTheContextSaysSo() {
        assertEquals("He was ill. Ill fortune.", fix("He was ill. Ill fortune."))
        assertEquals("Show your ID. The IM arrived.", fix("Show your ID. The IM arrived."))
        assertEquals("well, shell, hell, were, its", fix("well, shell, hell, were, its"))
        assertEquals("As was his wont.", fix("As was his wont."))
    }

    @Test
    fun contractionsInNarrationAreSaidInFull() {
        assertEquals(
            listOf("It would be fine. He had gone. She is tall, it has been long. He did not care and cannot stay."),
            narration("It'd be fine. He'd gone. She's tall, it's been long. He didn't care and can't stay."),
        )
        assertEquals(listOf("I would rather not. You had better run. I am here and we will see."), narration("I'd rather not. You'd better run. I'm here and we'll see."))
        // Unclear and possessive stay.
        assertEquals(listOf("John's sword. He'd, too."), narration("John's sword. He'd, too."))
        assertEquals(listOf("It is fine, they are here."), narration("It’s fine, they’re here."))
    }

    @Test
    fun hasBeforeWhatWasDone() {
        assertEquals(
            listOf("He has eaten the bread. She has seen him. He has killed the guard. It has been long."),
            narration("He's eaten the bread. She's seen him. He's killed the guard. It's been long."),
        )
        assertEquals(listOf("It is gone. She is tired of it. It is covered in blood. He is tall."), narration("It's gone. She's tired of it. It's covered in blood. He's tall."))
        // Unclear: read as written.
        assertEquals(listOf("He's seen. She's known. He's come."), narration("He's seen. She's known. He's come."))
    }

    @Test
    fun verbsThatLookTheSameNeedAHint() {
        assertEquals(listOf("He'd come. She'd put it down. He'd read."), narration("He'd come. She'd put it down. He'd read."))
        assertEquals(listOf("He had already come. He would come if asked."), narration("He'd already come. He'd come if asked."))
        assertEquals(listOf("He would go. He had gone. She had already left."), narration("He'd go. He'd gone. She'd already left."))
    }

    @Test
    fun dialogueStaysAsWritten() {
        assertEquals(
            listOf("\"I'd go,\" he said. It would be late, \"but don't wait.\""),
            narration("\"I'd go,\" he said. It'd be late, \"but don't wait.\""),
        )
        assertEquals(listOf("“It's mine,” she said, and it is."), narration("“It's mine,” she said, and it's."))
    }

    @Test
    fun aMissingQuotationMarkStaysInItsParagraph() {
        // Never closed: the rest of that paragraph counts as dialogue, the next one is narration again.
        assertEquals(
            listOf("\"I'd go, he said. It'd rain.", "He did not wait."),
            narration("\"I'd go, he said. It'd rain.", "He didn't wait."),
        )
        // Never opened: what comes before the closing mark is the dialogue.
        assertEquals(listOf("I'd go,\" he said. It would be late."), narration("I'd go,\" he said. It'd be late."))
        // A quote going on over paragraphs opens again in each one.
        assertEquals(listOf("\"I'd go.", "\"And I'd stay.\" He did not."), narration("\"I'd go.", "\"And I'd stay.\" He didn't."))
    }

    @Test
    fun singleQuoteDialogueIsLeftAlone() {
        assertEquals(listOf("'I'd go,' he said. It'd rain."), narration("'I'd go,' he said. It'd rain."))
    }

    @Test
    fun missingPossessiveApostrophes() {
        val chapter = listOf(
            "Daria looked at him. He nodded to Daria and sat down.",
            "Darias mouth hardened into a line at those words.",
            "Marcus drew his sword. Marcus sword gleamed.",
            "The Darias were a famous family. Darias and Bjorn left. Darias quickly ran.",
            "Bjorn smiled.",
        )
        val out = Contractions.fixMissingPossessives(chapter)
        assertEquals("Daria's mouth hardened into a line at those words.", out[1])
        // "Marcus" is a name of its own; "Darias were/and/quickly" are no possessives.
        assertEquals(chapter.drop(2), out.drop(2))
        assertEquals(chapter[0], out[0])
    }
}
