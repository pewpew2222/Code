package com.chaptervoice.app.core

/**
 * Stammering written as a cut-off start of the word: "Y-you", "Y...you", "W-w-what",
 * "Th…that". Read as written it sounds like "why you"; spelled out as the whole word
 * repeated ("You... you", "What... what... what") it sounds like a stammer.
 */
object Stutter {
    /** "-", "..." or "…" after a stammered start, maybe followed by a space. */
    private const val SEP = "(?:-|\\.{2,}|…)\\s?"

    /** One to three letters, again and again, then the whole word. */
    private val STAMMER = Regex(
        "(?<![\\p{L}\\p{N}'’-])((?:\\p{L}{1,3}$SEP)+)(\\p{L}[\\p{L}'’]*)",
    )
    private val PART = Regex("(\\p{L}{1,3})(-|\\.{2,}|…)\\s?")

    /** Real words that are written with a short start and a hyphen: "re-read", "co-op". */
    private val WORD_PREFIXES = setOf("re", "co", "de", "un", "pre", "non", "bi", "ex", "in", "anti", "mid", "sub", "pro", "e")

    fun fix(paragraphs: List<String>): List<String> = paragraphs.map { fix(it) }

    fun fix(text: String): String = STAMMER.replace(text) { m ->
        val word = m.groupValues[2]
        val parts = PART.findAll(m.groupValues[1]).toList()
        val starts = parts.map { it.groupValues[1] }
        // Every start must begin the word, and be shorter than it ("I-I" stays as it is).
        val stammered = starts.all { s -> s.length < word.length && word.startsWith(s, ignoreCase = true) }
        val wordLike = parts.size == 1 && parts[0].groupValues[2] == "-" && starts[0].lowercase() in WORD_PREFIXES
        if (!stammered || wordLike) return@replace m.value
        // The first one starts like the stammer did ("Y-you" -> "You"), the rest as written.
        val first = if (starts[0][0].isUpperCase()) word.replaceFirstChar { it.uppercaseChar() } else word
        (listOf(first) + List(starts.size) { word }).joinToString("... ")
    }
}
