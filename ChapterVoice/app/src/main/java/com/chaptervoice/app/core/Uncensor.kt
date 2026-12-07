package com.chaptervoice.app.core

/**
 * Swear words the site censored, said in full: "f***" -> "fuck", "sh*t" -> "shit",
 * "Motherf—" -> "Motherfucker". Voices otherwise read "eff star star star" or "Mother eff".
 */
object Uncensor {

    /** Most likely word first, where several fit. */
    private val WORDS = listOf(
        "fuck", "fucking", "fucked", "fucker", "fucks", "motherfucker", "motherfucking", "motherfuckers",
        "shit", "shitty", "shits", "bullshit", "bitch", "bitches", "bitching", "bastard", "bastards",
        "damn", "dammit", "damnit", "goddamn", "goddammit", "ass", "asshole", "assholes", "dick", "dickhead",
        "cunt", "piss", "pissed", "crap", "cock", "whore", "slut", "prick", "twat", "wanker", "bollocks",
        "bugger", "hell", "jackass", "dumbass", "badass",
    )

    /** Characters sites put in place of letters. */
    private const val MASK = "*#"

    /** A word with masked letters: "f***", "sh*t", "f**king", "a**hole". */
    private val MASKED = Regex("(?<![\\p{L}\\p{N}*#])[\\p{L}*#]*[*#][\\p{L}*#]*(?![\\p{L}\\p{N}*#])")

    /** A word cut off by a dash or dots, with nothing but a space or punctuation after: "Motherf—". */
    private val CUT = Regex("(?<![\\p{L}\\p{N}])(\\p{L}+)(?=(?:—|–|-{1,2}|…|\\.{3})(?![\\p{L}\\p{N}]))")

    /** Real words that start like a swear word; cut off, they are just interrupted ("as—", "he—"). */
    private val COMMON_PREFIXES = setOf(
        "as", "ass", "he", "hel", "bi", "bit", "da", "dam", "di", "co", "cu", "pi", "sh", "mo", "mot", "moth",
        "mother", "go", "god", "bu", "bul", "bull", "wa", "wan", "tw", "sl", "pr", "cr", "ba", "bas", "bat", "jack",
        "dumb", "bad", "do", "pis", "cra", "whor", "who",
    )

    fun apply(text: String, isWord: ((String) -> Boolean)? = null): String {
        var result = MASKED.replace(text) { m -> unmask(m.value) ?: m.value }
        result = CUT.replace(result) { m ->
            val part = m.groupValues[1]
            val lower = part.lowercase()
            val before = result.substring(0, m.range.first).trimEnd().substringAfterLast(' ').lowercase()
            val fits = when {
                // "What the f—": a lone "f" only after "the".
                lower == "f" -> before == "the"
                lower.length < 2 || lower in COMMON_PREFIXES -> false
                isWord?.invoke(lower) == true && lower !in WORDS -> false
                else -> true
            }
            val full = if (fits) WORDS.firstOrNull { it.startsWith(lower) && it != lower } ?: return@replace part else return@replace part
            keepCase(part, full)
        }
        return result
    }

    private fun unmask(token: String): String? {
        if (token.none { it.isLetter() }) return null // "****", "#1"
        val lower = token.lowercase()
        // The same length first ("f**k" = fuck), then any number of hidden letters ("f*ck" = fuck, "f***ing").
        val exact = WORDS.firstOrNull { w -> w.length == lower.length && w.indices.all { i -> lower[i] in MASK || lower[i] == w[i] } }
        val loose = exact ?: run {
            val pattern = Regex(lower.split(Regex("[*#]+")).joinToString("\\p{L}+") { Regex.escape(it) })
            WORDS.firstOrNull { pattern.matches(it) }
        }
        return loose?.let { keepCase(token, it) }
    }

    /** "F***" -> "Fuck", "SH*T" -> "SHIT". */
    private fun keepCase(original: String, word: String): String {
        val letters = original.filter { it.isLetter() }
        return when {
            letters.length > 1 && letters.all { it.isUpperCase() } -> word.uppercase()
            original.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }
    }
}
