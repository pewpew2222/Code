package com.chaptervoice.app.core

/**
 * English contractions: putting back apostrophes that were left out ("dont", "Ill go"),
 * and, if wanted, saying contractions in full in the narration ("it'd be" -> "it would
 * be") while dialogue in quotation marks is read as written.
 */
object Contractions {

    private const val APOS = "['’]"

    // ---------------------------------------------------------------- missing apostrophes

    /** Words that are no English words without their apostrophe: always fixed. */
    private val ALWAYS = mapOf(
        "dont" to "don't", "doesnt" to "doesn't", "didnt" to "didn't", "isnt" to "isn't", "arent" to "aren't",
        "wasnt" to "wasn't", "werent" to "weren't", "couldnt" to "couldn't", "wouldnt" to "wouldn't",
        "shouldnt" to "shouldn't", "havent" to "haven't", "hasnt" to "hasn't", "hadnt" to "hadn't",
        "mustnt" to "mustn't", "neednt" to "needn't", "mightnt" to "mightn't",
        "im" to "I'm", "ive" to "I've", "youre" to "you're", "theyre" to "they're", "youve" to "you've",
        "theyve" to "they've", "weve" to "we've", "youll" to "you'll", "theyll" to "they'll", "itll" to "it'll",
        "thatll" to "that'll", "youd" to "you'd", "theyd" to "they'd", "itd" to "it'd", "thatd" to "that'd",
        "hed" to "he'd", "whod" to "who'd", "hes" to "he's", "shes" to "she's", "thats" to "that's",
        "whats" to "what's", "whatre" to "what're", "whatll" to "what'll", "howre" to "how're",
        "whove" to "who've", "wholl" to "who'll", "couldve" to "could've", "wouldve" to "would've",
        "shouldve" to "should've", "mustve" to "must've", "mightve" to "might've", "theres" to "there's", "wheres" to "where's", "whos" to "who's",
    )

    /** Common verbs in their base form: "Ill go", "I wont tell", "I cant see". */
    private val BASE_VERBS = """
        be have do go get make take see come know think look want give use find tell ask work seem feel try leave
        call keep let begin help show hear play run move live believe bring happen write sit stand lose pay meet
        include continue set learn change lead understand watch follow stop create speak read spend grow open walk
        win offer remember love consider appear buy wait serve die send expect build stay fall cut reach kill
        remain suggest raise pass sell require report decide pull return explain hope carry break drop eat fight
        protect save catch kick hit hold need put say talk die forget forgive face finish handle check deal teach
        accept answer agree allow avoid beat bet burn clean close cook count cover cry dance destroy drink drive
        enjoy enter escape fix fly guess hate hide hunt hurry join jump kiss knock laugh lie listen lift miss
        mind order pick pray prepare promise prove punish push rest ride ring rise rule scream search share shoot
        shut sing sleep smile solve start steal study survive swear swim take throw touch train travel trust turn
        visit wake warn wash wear win wish worry marry admit attack arrest borrow bury chase choose collect crush
        defeat defend deliver earn feed fill gather grab greet guard heal hunt ignore kneel lend lock name obey
        own pack rescue ruin seal seek slay spare strike summon swap treat use vote
    """.trim().split(Regex("\\s+")).toSet()

    /** Words that may stand between the contraction and its verb: "Ill just go", "Id never". */
    private val ADVERBS = setOf(
        "just", "never", "also", "definitely", "probably", "really", "still", "always", "certainly", "surely",
        "only", "even", "rather", "better", "gladly", "happily", "personally", "not", "soon", "simply", "already",
        "actually", "absolutely", "totally", "immediately", "quickly", "first",
    )

    private val PRONOUN_BEFORE = setOf("i", "you", "he", "she", "it", "we", "they", "that", "this", "who", "one", "which")

    private val WORD = Regex("[\\p{L}]+")

    /** The next word after [end] in [text] that is not one of [ADVERBS], lower case. */
    private fun verbAfter(text: String, end: Int): String? {
        var pos = end
        repeat(3) {
            val m = WORD.find(text, pos) ?: return null
            // Only the words right after, in the same sentence.
            if (text.substring(pos, m.range.first).any { it !in " , " }) return null
            val word = m.value.lowercase()
            if (word !in ADVERBS) return word
            pos = m.range.last + 1
        }
        return null
    }

    private fun wordBefore(text: String, start: Int): String? {
        val before = text.substring(0, start).trimEnd()
        return Regex("([\\p{L}]+)$").find(before)?.groupValues?.get(1)?.lowercase()
    }

    private val CANDIDATE = Regex("(?<![\\p{L}\\p{N}'’])[\\p{L}]+(?![\\p{L}\\p{N}'’])")

    /** "dont" -> "don't", "Ill go" -> "I'll go", "I cant see" -> "I can't see". */
    fun fixMissingApostrophes(text: String): String = CANDIDATE.replace(text) { m ->
        val word = m.value
        val lower = word.lowercase()
        if (word.length > 1 && word.all { it.isUpperCase() }) return@replace word // "IM", "ID", shouting
        val fixed = ALWAYS[lower]
            ?: when {
                word == "Ill" -> "I'll".takeIf { verbAfter(text, m.range.last + 1) in BASE_VERBS }
                word == "Id" -> "I'd".takeIf {
                    val next = verbAfter(text, m.range.last + 1)
                    next in BASE_VERBS || next in setOf("rather", "better", "like", "love", "been", "had", "never")
                }
                lower == "wont" || lower == "cant" -> (if (lower == "wont") "won't" else "can't").takeIf {
                    wordBefore(text, m.range.first) in PRONOUN_BEFORE || verbAfter(text, m.range.last + 1) in BASE_VERBS
                }
                else -> null
            }
            ?: return@replace word
        // Keep a capital at the start of a sentence: "Dont" -> "Don't" ("I" is always capital).
        if (word.first().isUpperCase() && !fixed.startsWith("I'")) fixed.replaceFirstChar { it.uppercase() } else fixed
    }

    // ---------------------------------------------------------------- possessives

    private val CAPITALIZED = Regex("(?<![\\p{L}'’])\\p{Lu}[\\p{L}-]*(?![\\p{L}'’])")

    /** "Darias mouth": a capitalized word ending in "s", then a lower-case word. */
    private val NAME_S_WORD = Regex("(?<![\\p{L}'’])(\\p{Lu}[\\p{L}-]+)s(?= +(\\p{Ll}+))")

    /** Words after "Xs" that show it is not a possessive: "the Darias were", "Thomas and". */
    private val NOT_OWNED = setOf(
        "and", "or", "but", "nor", "were", "are", "was", "is", "had", "have", "has", "will", "would", "could", "should",
        "can", "did", "do", "does", "to", "of", "in", "on", "at", "by", "for", "with", "from", "into", "onto", "who",
        "which", "that", "as", "than", "said", "asked", "replied", "too", "also", "then", "so", "if", "when", "while",
    )

    /**
     * "Darias mouth" -> "Daria's mouth", where "Daria" is a name in the chapter (written
     * as is, with a capital, elsewhere). Names that end in "s"
     * themselves ("Marcus", "James") have no such shorter name and stay.
     */
    fun fixMissingPossessives(paragraphs: List<String>): List<String> {
        val counts = HashMap<String, Int>()
        paragraphs.forEach { p -> CAPITALIZED.findAll(p).forEach { counts.merge(it.value, 1, Int::plus) } }
        return paragraphs.map { p ->
            NAME_S_WORD.replace(p) { m ->
                val name = m.groupValues[1]
                val next = m.groupValues[2]
                val known = (counts[name] ?: 0) >= 2
                if (known && next !in NOT_OWNED && !next.endsWith("ly")) "$name's" else m.value
            }
        }
    }

    // ---------------------------------------------------------------- saying them in full

    private val IRREGULAR_PARTICIPLES = setOf(
        "been", "gone", "done", "seen", "taken", "given", "known", "come", "become", "eaten", "fallen", "forgotten",
        "gotten", "got", "had", "made", "said", "told", "thought", "found", "left", "lost", "heard", "felt", "kept",
        "brought", "bought", "caught", "taught", "fought", "sought", "written", "spoken", "broken", "chosen",
        "driven", "ridden", "risen", "stolen", "woken", "worn", "torn", "sworn", "shown", "grown", "thrown",
        "flown", "drawn", "begun", "won", "slept", "met", "sent", "spent", "built", "held", "stood",
        "understood", "hidden", "beaten", "bitten", "forgiven", "frozen", "shaken", "fed", "led", "paid",
    )

    /** Verbs whose past participle looks like the base form: "he'd come" is "would" or "had". */
    private val SAME_FORM = setOf(
        "come", "become", "overcome", "run", "put", "cut", "hit", "let", "set", "read", "hurt", "shut", "quit",
        "spread", "cost", "burst", "split", "bet", "cast", "upset",
    )

    /** Participles after "'s" that describe a state: "it's gone", "he's lost" read as "is". */
    private val STATE_PARTICIPLES = setOf("gone", "done", "lost", "broken", "hidden", "worn", "torn", "frozen", "shaken", "beaten")

    /** Words that start the object of a verb: "she's seen *him*", "he's taken *the* sword". */
    private val OBJECTS = setOf(
        "him", "her", "it", "them", "me", "us", "you", "the", "a", "an", "his", "my", "your", "their", "our", "its",
        "someone", "something", "everything", "nothing", "everyone", "anyone", "anything", "myself", "himself",
        "herself", "themselves", "yourself", "itself", "ourselves", "some", "many", "enough", "two", "three",
    )

    /** Words after an "-ed" word that make it describe a state: "she's tired of", "it's covered in". */
    private val STATE_PREPOSITIONS = setOf("by", "of", "about", "with", "at", "in", "from", "to", "for", "into", "on")

    private val ORDINARY = listOf(
        Regex("(?i)\\b(won)${APOS}t\\b") to "will not",
        Regex("(?i)\\b(can)${APOS}t\\b") to "cannot",
        Regex("(?i)\\b(shan)${APOS}t\\b") to "shall not",
        Regex("(?i)\\b(do|does|did|is|are|was|were|could|would|should|have|has|had|must|need|might)n${APOS}t\\b") to "$1 not",
        Regex("\\b(I)${APOS}m\\b") to "$1 am",
        Regex("(?i)\\b(you|we|they|who|what)${APOS}re\\b") to "$1 are",
        Regex("(?i)\\b(I|you|we|they|who|could|would|should|might|must)${APOS}ve\\b") to "$1 have",
        Regex("(?i)\\b(I|you|he|she|it|we|they|that|who|there|this)${APOS}ll\\b") to "$1 will",
    )

    private val WOULD_HAD = Regex("(?i)\\b(I|you|he|she|it|we|they|that|who|there)${APOS}d\\b")
    private val IS_HAS = Regex("(?i)\\b(he|she|it|that|what|who|there|here|where|how)${APOS}s\\b")

    /** Contractions in one stretch of narration, in full. Unclear ones stay as written. */
    internal fun expand(text: String): String {
        var result = text
        for ((regex, to) in ORDINARY) {
            result = regex.replace(result) { m -> keepCase(m.value, to.replace("$1", m.groupValues[1])) }
        }
        result = WOULD_HAD.replace(result) { m ->
            val words = following(result, m.range.last + 1)
            val first = words.firstOrNull()
            val at = words.indexOfFirst { it !in ADVERBS }
            val verb = words.getOrNull(at)
            val before = if (at > 0) words.subList(0, at) else emptyList()
            val after = words.getOrNull(at + 1)
            val full = when {
                // "I'd rather", "you'd better" decide by the very next word.
                first == "rather" -> "would"
                first == "better" -> "had"
                verb == null -> null
                // "he'd come" can be "would come" or "had come": only a hint decides.
                verb in SAME_FORM -> when {
                    "already" in before || after == "already" -> "had"
                    after == "if" || after == "unless" -> "would"
                    else -> null
                }
                verb in IRREGULAR_PARTICIPLES || isRegularPast(verb) -> "had"
                verb in BASE_VERBS || verb in setOf("like", "love", "prefer", "imagine", "hate") -> "would"
                else -> null
            } ?: return@replace m.value
            m.groupValues[1] + " " + full
        }
        result = IS_HAS.replace(result) { m ->
            val full = isOrHas(following(result, m.range.last + 1)) ?: return@replace m.value
            m.groupValues[1] + " " + full
        }
        return result
    }

    /**
     * Whether "'s" right before [words] (lower case, up to five, ending at punctuation)
     * means "is" or "has"; null when it is unclear.
     */
    internal fun isOrHas(words: List<String>): String? {
        val at = words.indexOfFirst { it !in ADVERBS }
        val verb = words.getOrNull(at)
        val after = words.getOrNull(at + 1)
        return when {
            verb == null -> "is"
            verb == "been" || verb == "got" || verb == "gotten" -> "has"
            // "she's seen him", "he's killed the guard": something was done to something.
            (verb in IRREGULAR_PARTICIPLES || verb in SAME_FORM || isRegularPast(verb)) && after in OBJECTS -> "has"
            // "it's gone", "he's lost": a state.
            verb in STATE_PARTICIPLES -> "is"
            // "he's seen", "she's known", "he's come": unclear, read as written.
            verb in IRREGULAR_PARTICIPLES || verb in SAME_FORM -> null
            // "she's tired of it", "it's covered in blood"; a bare "-ed" word stays unclear.
            isRegularPast(verb) -> if (after in STATE_PREPOSITIONS || verb in STATE_ADJECTIVES) "is" else null
            else -> "is"
        }
    }

    private val STATE_ADJECTIVES = setOf(
        "tired", "scared", "worried", "excited", "surprised", "interested", "married", "annoyed", "bored",
        "confused", "shocked", "pleased", "embarrassed", "exhausted", "terrified", "frightened", "amazed",
        "satisfied", "disappointed", "relieved", "injured", "wounded", "dead", "naked", "stunned", "trapped",
    )

    private fun isRegularPast(word: String) =
        word.length > 4 && word.endsWith("ed") && !word.endsWith("eed") && word !in BASE_VERBS

    /** Up to five words right after [end], lower case, until punctuation ends the clause. */
    private fun following(text: String, end: Int): List<String> {
        val words = mutableListOf<String>()
        var pos = end
        while (words.size < 5) {
            val m = WORD.find(text, pos) ?: break
            if (text.substring(pos, m.range.first).any { !it.isWhitespace() }) break
            words += m.value.lowercase()
            pos = m.range.last + 1
        }
        return words
    }

    private fun keepCase(original: String, full: String): String =
        if (original.first().isUpperCase()) full.replaceFirstChar { it.uppercase() } else full

    /**
     * Paragraphs with the contractions in narration said in full and dialogue left as
     * written. Every paragraph starts as narration: a quotation mark that is never closed
     * ends at the end of its paragraph (a quote that goes on in the next paragraph opens
     * again there). Where it is unclear what is quoted, the text counts as quoted and
     * stays as it is. Chapters with dialogue in single quotation marks are left alone.
     */
    fun expandOutsideQuotes(paragraphs: List<String>): List<String> {
        if (usesSingleQuoteDialogue(paragraphs)) return paragraphs
        return paragraphs.map { p -> segments(p).joinToString("") { (part, quoted) -> if (quoted) part else expand(part) } }
    }

    /**
     * Dialogue in single quotation marks ('Go,' he said) cannot be told apart from
     * apostrophes reliably, so such chapters are left alone by the narration rules.
     */
    internal fun usesSingleQuoteDialogue(paragraphs: List<String>): Boolean {
        val doubleQuotes = paragraphs.any { p -> p.any { it == '"' || it == '“' || it == '”' } }
        return !doubleQuotes && paragraphs.any { SINGLE_QUOTE_OPEN.containsMatchIn(it) }
    }

    /** A single quotation mark opening a quote: at the start of a paragraph or after a space. */
    private val SINGLE_QUOTE_OPEN = Regex("(^|\\s)['‘]\\p{L}")

    /** The paragraph cut into (text, inside a quote) parts. */
    internal fun segments(paragraph: String): List<Pair<String, Boolean>> {
        val parts = mutableListOf<Pair<String, Boolean>>()
        var quoted = false
        var start = 0
        fun cut(end: Int, wasQuoted: Boolean) {
            if (end > start) parts += paragraph.substring(start, end) to wasQuoted
            start = end
        }
        paragraph.forEachIndexed { i, c ->
            when (c) {
                '“' -> if (!quoted) { cut(i, false); quoted = true }
                '”' -> if (quoted) {
                    cut(i + 1, true); quoted = false
                } else {
                    // Closing mark without an opening one: everything before was the quote.
                    parts.replaceAll { it.first to true }; cut(i + 1, true)
                }
                '"' -> {
                    val prev = paragraph.getOrNull(i - 1)
                    val next = paragraph.getOrNull(i + 1)
                    val opens = (prev == null || prev.isWhitespace() || prev in "([{—–-") && next != null && !next.isWhitespace()
                    val closes = (next == null || next.isWhitespace() || next in ".,;:!?)]}—–-") && prev != null && !prev.isWhitespace()
                    when {
                        !quoted && closes && !opens -> { parts.replaceAll { it.first to true }; cut(i + 1, true) }
                        !quoted -> { cut(i, false); quoted = true }
                        quoted && opens && !closes -> Unit // a new quote opened before this one closed: unclear, stay quoted
                        else -> { cut(i + 1, true); quoted = false }
                    }
                }
            }
        }
        // An open quote that is never closed runs to the end of the paragraph.
        if (start < paragraph.length) parts += paragraph.substring(start) to quoted
        return parts
    }
}
