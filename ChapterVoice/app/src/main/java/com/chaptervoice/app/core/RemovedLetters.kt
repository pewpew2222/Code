package com.chaptervoice.app.core

/**
 * Puts back letters a site cut out of every word, e.g. all "co": "Of urse I uld me"
 * → "Of course I could come".
 *
 * A chapter counts as damaged when a common pair of letters (or a single letter) is
 * missing from the whole text, and putting it back into several of the words that are
 * not English turns them into English words. Only then is anything changed, and only
 * that pair is put back: in words that are not English, and in a few short words the
 * cut left as other English words ("me" for "come", "send" for "second").
 */
object RemovedLetters {

    /** Shorter chapters say too little about which letters are missing. */
    private const val MIN_LETTERS = 800

    /** Words the missing letters must repair before the chapter counts as damaged. */
    private const val MIN_REPAIRED = 4

    private val WORD = Regex("[A-Za-z]+(?:['’][A-Za-z]+)?")

    /** Short words the dictionary leaves out (it has no words under three letters). */
    private val SHORT = setOf(
        "a", "i", "o", "ah", "am", "an", "as", "at", "aw", "ax", "be", "by", "da", "do", "eh", "er", "ex", "go", "ha", "he",
        "hi", "hm", "id", "if", "in", "is", "it", "ma", "me", "mm", "mr", "ms", "my", "no", "of", "oh", "ok", "on", "or",
        "ow", "ox", "pa", "re", "so", "to", "uh", "um", "up", "us", "vs", "we", "ye", "yo",
    )

    private val SUFFIXES = listOf("n't", "'s", "'ll", "'re", "'ve", "'d", "'m")

    /** The letters to try: every letter and every pair of letters. */
    private val CANDIDATES: List<String> by lazy {
        val letters = ('a'..'z').map { it.toString() }
        letters + letters.flatMap { a -> letters.map { b -> a + b } }
    }

    fun fix(paragraphs: List<String>, isWord: ((String) -> Boolean)?): List<String> {
        if (isWord == null) return paragraphs
        val text = paragraphs.joinToString("\n")
        if (text.count { it in 'a'..'z' || it in 'A'..'Z' } < MIN_LETTERS) return paragraphs
        fun known(w: String) = w.lowercase() in SHORT || isWord(w)

        val strange = WORD.findAll(text).map { stem(it.value.replace('’', '\'')).first.lowercase() }
            .filter { it.isNotEmpty() && !known(it) }.toSet()
        if (strange.size < MIN_REPAIRED) return paragraphs

        // The missing letters: absent from the whole chapter, and repairing the most words.
        var best: String? = null
        var bestCount = 0
        for (missing in CANDIDATES) {
            if (text.contains(missing)) continue
            val count = strange.count { repair(it, missing, ::known, twice = false) != null }
            if (count > bestCount) {
                best = missing
                bestCount = count
            }
        }
        val missing = best ?: return paragraphs
        if (bestCount < MIN_REPAIRED || bestCount * 4 < strange.size) return paragraphs

        return paragraphs.map { paragraph ->
            val repaired = WORD.replace(paragraph) { m ->
                val (stem, suffix) = stem(m.value)
                if (stem.isEmpty() || known(stem)) return@replace m.value
                repair(stem, missing, ::known)?.let { it + suffix } ?: m.value
            }
            if (missing == "co") inContext(repaired) else repaired
        }
    }

    /** "uldn't" → ("uld", "n't"): the word without a contraction ending. */
    private fun stem(word: String): Pair<String, String> {
        val plain = word.replace('’', '\'')
        val suffix = SUFFIXES.firstOrNull { plain.endsWith(it, ignoreCase = true) && plain.length > it.length } ?: return word to ""
        return word.substring(0, word.length - suffix.length) to word.substring(word.length - suffix.length)
    }

    /**
     * [word] with [missing] put back once (or twice, "nct" → "concoct") so it becomes a
     * known word, or null. A capital first letter stays at the front: "Uld" → "Could".
     */
    private fun repair(word: String, missing: String, known: (String) -> Boolean, twice: Boolean = true): String? {
        val lower = word.lowercase()
        if (lower.length < 2 && lower !in setOf("s", "t")) return null
        fun insertions(w: String) = (0..w.length).map { w.substring(0, it) + missing + w.substring(it) }
        val found = insertions(lower).firstOrNull { known(it) }
            ?: lower.takeIf { twice && it.length <= 10 }?.let { insertions(it).flatMap(::insertions).firstOrNull { w -> known(w) } }
            ?: return null
        return when {
            word.length > 1 && word.all { it.isUpperCase() } -> found.uppercase()
            word.first().isUpperCase() -> found.replaceFirstChar { it.uppercase() }
            else -> found
        }
    }

    // ---------------------------------------------------------------- "co" in context

    /** "I me back", "will me", "Me on!" → come. */
    private val COME = Regex(
        "\\b(I|you|we|they|will|would|could|can|can['’]t|cannot|won['’]t|wouldn['’]t|couldn['’]t|must|should|might|may|let['’]s|please|['’]ll|to)" +
            "(\\s+)me(?=\\s+(?:back|here|on|out|in|over|with|along|up|down|closer|forward|true|from|and|to|at|for|across|inside|home)\\b|[.,!?])",
        RegexOption.IGNORE_CASE,
    )
    private val COME_ON = Regex("(^|[.!?\"“]\\s*)([Mm])e on\\b")
    private val SECOND = Regex("\\b(a|the|one|every|this|that|split|first)(\\s+)send(s?)\\b(?!\\s+(?:him|her|them|it|you|me|us|word|out|back|for)\\b)", RegexOption.IGNORE_CASE)
    private val SECONDS = Regex("\\b(few|several|two|three|four|five|ten|twenty|thirty|\\d+)(\\s+)sends\\b", RegexOption.IGNORE_CASE)

    private fun inContext(text: String): String {
        var out = COME.replace(text) { m ->
            // "to me." and "to me," are ordinary; only "to me back/here/…" is "to come".
            val next = text.getOrNull(m.range.last + 1)
            if (m.groupValues[1].equals("to", true) && next != null && next in ".,!?") m.value
            else m.groupValues[1] + m.groupValues[2] + "come"
        }
        out = COME_ON.replace(out) { m -> m.groupValues[1] + (if (m.groupValues[2] == "M") "Come" else "come") + " on" }
        out = SECOND.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + "second" + m.groupValues[3] }
        out = SECONDS.replace(out) { m -> m.groupValues[1] + m.groupValues[2] + "seconds" }
        return out
    }
}
