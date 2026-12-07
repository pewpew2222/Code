package com.chaptervoice.app.core

/**
 * Machine-translated novels told in the past tense often slip into the present in the
 * narration: "He looked at her. She smiles. He walks to the door and opens it." This
 * puts such verbs back into the past tense ("She smiled. He walked to the door and
 * opened it.") before the text is read aloud.
 *
 * Only clear cases are changed; anything unclear is read as written:
 * - Only chapters whose narration is clearly told in the past tense, counted over the
 *   verbs that follow a clear subject ("he walked", "she smiles"), so a chapter full of
 *   slips still counts as long as most of its narration is in the past.
 * - Only the narration. Dialogue in quotation marks, text in brackets ("[Skill
 *   activated]") or parentheses, unquoted thoughts ("This is bad, he thought."; but
 *   "he thinks for a moment" is narration), questions, exclamations ("Haha, this is
 *   great!", "This bastard is courting death!"), author's notes and headings, game
 *   windows and chat lines ("Status: Poisoned. HP decreases by 1 per second."), and in
 *   stories told in the third person, sentences with "I" or "you" (unquoted speech)
 *   stay as written. In stories told by "I", comments such as "I think" or "I know"
 *   stay in the present.
 * - Only verbs right after a clear subject ("he walks", "the old man nods", "Seo-yeon's
 *   eyes widen", "there is", "everyone in the hall gasps", "what he sees shocks him",
 *   also with a slip in number: "they walks"), the verbs joined to them ("turns and
 *   walks away", "grits his teeth and endures") and "is"/"are"/"has" after a longer
 *   subject. Words that may be nouns ("her looks", "long walks", "the city walls") and
 *   verbs after "to" or a modal ("to walk", "will walk") are not touched; "will"
 *   itself becomes "would", "can" "could", "doesn't" "didn't".
 * - Bare subjects change only with verbs of events ("Blood drips from the wound.");
 *   general facts ("Water is wet.", "Cultivators are divided into nine realms.",
 *   "In this world, the strong rule.") stay.
 */
object TenseFixer {

    /**
     * The chapter's [paragraphs] with present-tense slips in the narration put in the
     * past tense, or the paragraphs unchanged when the narration is not clearly told in
     * the past tense. [isWord] looks up the English word list (lower case); it spells
     * verbs right ("stopped", "panicked") and lets less common verbs be changed after
     * "he"/"she"/"they". Without it, only verbs from the built-in lists are changed.
     */
    fun fix(paragraphs: List<String>, isWord: ((String) -> Boolean)? = null): List<String> {
        if (paragraphs.isEmpty() || Contractions.usesSingleQuoteDialogue(paragraphs)) return paragraphs
        val chapter = ChapterText(paragraphs, Lexicon(isWord))
        return if (chapter.toldInPast) chapter.fixed() else paragraphs
    }

    /** Past-tense share of the narration's verbs and whether "I" tells the story; for tests. */
    internal fun narration(paragraphs: List<String>, isWord: ((String) -> Boolean)? = null): Pair<Double, Boolean> {
        val chapter = ChapterText(paragraphs, Lexicon(isWord))
        return chapter.pastShare to chapter.firstPersonNarrator
    }

    /** At least this many verbs with a clear subject before the tense is decided. */
    private const val MIN_ANCHORS = 6

    /** Share of those verbs in the past tense for the narration to count as past. */
    private const val PAST_SHARE = 0.65

    // ---------------------------------------------------------------- the chapter

    private class Edit(val start: Int, val end: Int, val text: String)

    private class Anchor(val past: Boolean, val firstPerson: Boolean)

    private class Sentence(val paragraph: Int, val tokens: List<Tok>) {
        private val words = tokens.filter { it.isWord }.map { it.lower }
        val firstPerson = tokens.any { it.text == "I" || it.text == "i" } || words.any { w ->
            w in FIRST_PERSON || '\'' in w && FIRST_PERSON_CONTRACTION.matches(w)
        }
        val secondPerson = words.any { w -> w in SECOND_PERSON || '\'' in w && SECOND_PERSON_CONTRACTION.matches(w) }

        /**
         * Questions, unquoted thoughts and exclamations ("Haha, this is great!"), set phrases
         * and statements about the story's world ("In this world, the strong are respected.")
         * stay as written.
         */
        val skipped: Boolean = tokens.any { it.text == "?" } ||
            tokens.indices.any { k -> tokens[k].lower in THOUGHT_WORDS && !isPondering(tokens, k) } ||
            words.firstOrNull() in INTERJECTIONS || aboutTheWorld(tokens) ||
            tokens.lastOrNull()?.text == "!" && words.firstOrNull() in DEMONSTRATIVES || run {
            val joined = " " + words.joinToString(" ") + " "
            THOUGHT_PHRASES.any { joined.contains(" $it ") } || SET_PHRASES.any { joined.contains(" $it ") }
        } || isReaction(words)
        val anchors = mutableListOf<Anchor>()
        val edits = mutableListOf<Edit>()
    }

    /**
     * "Thinks" as an act rather than a thought: "he thinks for a moment", "she thinks it
     * over". Such sentences are narration like any other.
     */
    private fun isPondering(tokens: List<Tok>, v: Int): Boolean {
        val next = tokens.getOrNull(v + 1)?.lower ?: return false
        if (next in PONDER_AFTER) return true
        return (next == "it" || next == "this" || next == "that" || next == "things") && tokens.getOrNull(v + 2)?.lower == "over"
    }

    /** "In this world, ...", "On the Tianyuan Continent, ...": what follows is usually a general fact. */
    private fun aboutTheWorld(tokens: List<Tok>): Boolean {
        val comma = tokens.indexOfFirst { it.text == "," }
        if (comma < 2 || comma > 6) return false
        val opener = tokens.subList(0, comma)
        return (opener[0].lower == "in" || opener[0].lower == "on") && opener.any { it.lower in WORLD_WORDS }
    }

    private class ChapterText(private val paragraphs: List<String>, private val lex: Lexicon) {
        private val sentences = mutableListOf<Sentence>()
        val firstPersonNarrator: Boolean
        val pastShare: Double
        val toldInPast: Boolean

        init {
            val skippedFrom = notesStart()
            val names = learnNames()
            paragraphs.forEachIndexed { p, text ->
                if (p >= skippedFrom || isNoteOrHeading(text)) return@forEachIndexed
                for (tokens in sentencesOf(text)) {
                    val sentence = Sentence(p, tokens)
                    if (!sentence.skipped) Scanner(tokens, lex, names, sentence).run()
                    sentences += sentence
                }
            }
            // Verbs from sentences in the third person, and those whose subject is "I"/"we".
            val counted = sentences.filter { !it.skipped && !it.secondPerson }
            val third = counted.filter { !it.firstPerson }.flatMap { it.anchors }
            val first = counted.flatMap { s -> s.anchors.filter { it.firstPerson } }
            fun share(list: List<Anchor>) = if (list.isEmpty()) 0.0 else list.count { it.past }.toDouble() / list.size
            // "I" tells the story when it is common and mostly told in the past; in stories
            // told in the third person, "I" is mostly unquoted speech or thought, in the present.
            firstPersonNarrator = first.size >= 4 && first.size * 4 >= first.size + third.size && share(first) >= 0.5
            val pool = if (firstPersonNarrator) counted.flatMap { it.anchors } else third
            pastShare = share(pool)
            toldInPast = pool.size >= MIN_ANCHORS && pastShare >= PAST_SHARE
        }

        fun fixed(): List<String> {
            val edits = sentences.filter { s ->
                !s.skipped && !s.secondPerson && (firstPersonNarrator || !s.firstPerson)
            }.groupBy({ it.paragraph }, { it.edits })
            return paragraphs.mapIndexed { p, text ->
                val list = edits[p]?.flatten()?.sortedByDescending { it.start } ?: return@mapIndexed text
                val out = StringBuilder(text)
                var limit = text.length
                for (e in list) {
                    if (e.end > limit) continue // overlapping edits: keep the first
                    out.replace(e.start, e.end, e.text)
                    limit = e.start
                }
                out.toString()
            }
        }

        /** Author's or translator's notes near the end: everything from there on is left alone. */
        private fun notesStart(): Int {
            val at = paragraphs.indexOfFirst { NOTE_START.containsMatchIn(it) }
            return if (at >= 0 && at >= paragraphs.size / 2) at else paragraphs.size
        }

        /** Capitalised words seen inside sentences: names ("Long" in "said Long Aotian"). */
        private fun learnNames(): Set<String> {
            val names = HashSet<String>()
            for (text in paragraphs) {
                val tokens = tokenize(text, 0, text.length)
                for (i in 1 until tokens.size) {
                    val t = tokens[i]
                    val prev = tokens[i - 1]
                    if (t.isWord && t.cap && t.text != "I" && (prev.isWord || prev.text == ",") && t.lower !in FUNCTION_WORDS) {
                        names += t.lower.removeSuffix("'s")
                    }
                }
            }
            return names
        }
    }

    private fun isNoteOrHeading(paragraph: String): Boolean {
        val text = paragraph.trim()
        if (text.isEmpty() || NOTE_START.containsMatchIn(text) || SYSTEM_START.containsMatchIn(text)) return true
        if (text.none { it.isLowerCase() }) return true
        // A title: short, no sentence end, capitalised words ("The Hero Returns").
        val rest = text.split(SPACES).drop(1)
        if (rest.isNotEmpty() && rest.size < 10 && text.last() !in ".!?…\"”'’)") {
            val capitals = rest.count { w -> w.firstOrNull { it.isLetter() }?.isUpperCase() == true }
            if (capitals * 2 > rest.size) return true
        }
        return false
    }

    // ---------------------------------------------------------------- narration and sentences

    /** The sentences of a paragraph's narration, as tokens with positions in the paragraph. */
    private fun sentencesOf(paragraph: String): List<List<Tok>> {
        val result = mutableListOf<List<Tok>>()
        for (span in narrationSpans(paragraph)) {
            val tokens = tokenize(paragraph, span.first, span.last + 1)
            var current = mutableListOf<Tok>()
            var cut = false
            for ((i, tok) in tokens.withIndex()) {
                // "Status: Poisoned. HP decreases by 1 per second.", "Kim Jin: where r u": a game
                // window or chat line, read as written to the end of the paragraph.
                if ((current.isEmpty() || lineStart(paragraph, tok)) && labelAt(tokens, i)) {
                    if (current.isNotEmpty()) result += current
                    return result
                }
                // What follows a colon is often speech, a thought or a message: not narration.
                if (tok.text == ":") cut = true
                if (!cut) current += tok
                if (tok.text in END_MARKS && endsSentence(tokens, i)) {
                    if (current.isNotEmpty()) result += current
                    current = mutableListOf()
                    cut = false
                }
            }
            if (current.isNotEmpty()) result += current
        }
        return result
    }

    /** "Status:", "Skill Name:", "Kim Jin:", "Day 3:": up to three capitalised words and a colon. */
    private fun labelAt(tokens: List<Tok>, i: Int): Boolean {
        if (!tokens[i].isWord || !tokens[i].cap) return false
        var j = i
        while (j < tokens.size && j < i + 3 && tokens[j].isWord) {
            val w = tokens[j]
            if (!w.cap && !w.text.first().isDigit() || w.lower in FUNCTION_WORDS) return false
            j++
        }
        return tokens.getOrNull(j)?.text.let { it == ":" || it == "：" }
    }

    private fun lineStart(text: String, tok: Tok): Boolean {
        var k = tok.start - 1
        while (k >= 0 && (text[k] == ' ' || text[k] == '\t')) k--
        return k < 0 || text[k] == '\n'
    }

    private fun endsSentence(tokens: List<Tok>, i: Int): Boolean {
        val next = tokens.getOrNull(i + 1) ?: return true
        if (next.text in END_MARKS) return false
        val prev = tokens.getOrNull(i - 1)
        if (tokens[i].text == "." && prev != null && prev.isWord &&
            (prev.lower in ABBREVIATIONS || (prev.text.length == 1 && prev.cap))
        ) return false
        return !next.isWord || next.cap || next.text.first().isDigit()
    }

    /**
     * Parts of the paragraph that are narration: outside quotation marks (see
     * [Contractions.segments]), brackets, parentheses, single-quoted thoughts and
     * *starred* text. Something opened and never closed runs to the end of its part.
     */
    private fun narrationSpans(paragraph: String): List<IntRange> {
        val spans = mutableListOf<IntRange>()
        var offset = 0
        for ((part, quoted) in Contractions.segments(paragraph)) {
            if (!quoted) outsideBrackets(part, offset, spans)
            offset += part.length
        }
        return spans
    }

    private val BRACKETS = mapOf(
        '[' to ']', '【' to '】', '(' to ')', '「' to '」', '『' to '』', '《' to '》', '<' to '>', '〈' to '〉',
        '⟨' to '⟩', '{' to '}', '〔' to '〕',
    )

    private fun outsideBrackets(text: String, offset: Int, out: MutableList<IntRange>) {
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val close = when {
                c in BRACKETS -> closingBracket(text, i)
                c == '*' && (i == 0 || text[i - 1].isWhitespace()) && text.getOrNull(i + 1)?.isWhitespace() == false ->
                    closingStar(text, i)
                (c == '\'' || c == '‘') && singleQuoteOpens(text, i) -> closingSingleQuote(text, i)
                else -> null
            }
            if (close != null) {
                if (i > start) out += (offset + start)..(offset + i - 1)
                i = close + 1
                start = i
            } else {
                i++
            }
        }
        if (start < text.length) out += (offset + start)..(offset + text.length - 1)
    }

    private fun closingBracket(text: String, open: Int): Int {
        val o = text[open]
        val c = BRACKETS.getValue(o)
        var depth = 0
        for (i in open until text.length) {
            if (text[i] == o && o != c) depth++
            if (text[i] == c) {
                depth--
                if (depth <= 0) return i
            }
        }
        return text.length - 1
    }

    /** "*This is bad.*": the closing star, or null when there is none (a footnote mark). */
    private fun closingStar(text: String, open: Int): Int? {
        for (i in open + 2 until text.length) {
            if (text[i] == '*' && !text[i - 1].isWhitespace() && text.getOrNull(i + 1)?.isLetterOrDigit() != true) return i
        }
        return null
    }

    /** Elisions that start with an apostrophe and open no quotation: 'em, 'cause. */
    private val ELISIONS = setOf("em", "cause", "til", "tis", "twas", "round", "bout", "n", "s", "ll", "re", "ve", "d", "m")

    private fun singleQuoteOpens(text: String, i: Int): Boolean {
        val prev = text.getOrNull(i - 1)
        if (prev != null && !prev.isWhitespace() && prev !in "([{—–-\"“") return false
        val next = text.getOrNull(i + 1) ?: return false
        if (!next.isLetter()) return false
        val word = text.substring(i + 1).takeWhile { it.isLetter() }.lowercase()
        return word !in ELISIONS
    }

    /** A closing single quotation mark: after punctuation, or after a word not ending in s ("the boys' room"). */
    private fun closingSingleQuote(text: String, open: Int): Int {
        for (i in open + 2 until text.length) {
            val c = text[i]
            if (c != '\'' && c != '’') continue
            val prev = text[i - 1]
            val next = text.getOrNull(i + 1)
            if (next != null && next.isLetterOrDigit()) continue
            if (prev in ".,!?…—–-" || (prev.isLetter() && prev.lowercaseChar() != 's')) return i
        }
        return text.length - 1
    }

    // ---------------------------------------------------------------- tokens

    private class Tok(val text: String, val start: Int) {
        val end get() = start + text.length
        val lower: String = text.lowercase().replace('’', '\'')
        val isWord = text.first().isLetterOrDigit()
        val cap = text.first().isUpperCase()
        val curly get() = '’' in text
    }

    private val SPACES = Regex("\\s+")

    /** Words with their apostrophes and hyphens ("Seo-yeon's", "don't"), or single marks. */
    private val TOKEN = Regex("[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)*(?:-[\\p{L}\\p{N}]+(?:['’][\\p{L}]+)*)*|\\S")

    private fun tokenize(text: String, from: Int, to: Int): List<Tok> =
        TOKEN.findAll(text.substring(from, to)).map { Tok(it.value, from + it.range.first) }.toList()

    // ---------------------------------------------------------------- finding subjects and verbs

    private enum class Kind { PRONOUN, INDEF, THERE, RELATIVE, NAME, NP, BARE }

    /** Number of the subject: what the verb agrees with. */
    private enum class Num { SG, PL, ANY }

    private class Subject(val kind: Kind, val num: Num, val end: Int, val firstPerson: Boolean = false)

    /**
     * A verb found after a subject: past, or present with its past form (null: leave it).
     * [mismatched]: a verb in -s after a plural subject ("they walks"), a slip in the source.
     */
    private class Verb(val past: Boolean, val replacement: String? = null, val neutral: Boolean = false, val mismatched: Boolean = false)

    private class Scanner(
        private val t: List<Tok>,
        private val lex: Lexicon,
        private val names: Set<String>,
        private val sentence: Sentence,
    ) {
        /** Tokens already handled as verbs. */
        private val used = BooleanArray(t.size)

        fun run() {
            var i = 0
            while (i < t.size) {
                i = if (t[i].isWord) subjectAndVerb(i) else i + 1
            }
            looseAuxiliaries()
        }

        /** Looks for a subject at [i] and its verb; returns where to go on. */
        private fun subjectAndVerb(i: Int): Int {
            val tok = t[i]
            val low = tok.lower
            // "he's", "they're", "I'm", "it'll": the verb is part of the word.
            val apostrophe = low.indexOf('\'')
            // "everyone's", and a name's: "Seo-yeon's eyes widen".
            val possessive = low.endsWith("'s") && low.dropLast(2).let { owner ->
                owner in INDEFINITE || tok.cap && owner !in CONTRACTED_SUBJECTS && owner !in FUNCTION_WORDS && owner != "let"
            }
            if (apostrophe > 0 && !possessive) {
                val base = low.substring(0, apostrophe)
                if (base in CONTRACTED_SUBJECTS) contractedVerb(i, base, low.substring(apostrophe + 1))
                return i + 1
            }
            if (used[i]) return i + 1
            val subject = subjectAt(i) ?: return i + 1
            if (subject.end >= t.size) return t.size
            val v = skipAdverbs(subject.end) ?: return maxOf(i + 1, subject.end)
            // "I still remember that day": the narrator's comment, in the present.
            if (subject.firstPerson && t[v].lower in NARRATOR_PRESENT) return v + 1
            val verb = verbAt(v, subject.kind, subject.num) ?: return maxOf(i + 1, subject.end)
            record(v, verb, subject, anchor = true)
            // After "they walks", the joined verbs may be in either form: "and opens it", "and open it".
            val joinedTo = if (verb.mismatched) Subject(subject.kind, Num.ANY, subject.end, subject.firstPerson) else subject
            if (verb.past || verb.replacement != null) chain(v, joinedTo)
            return v + 1
        }

        private fun record(v: Int, verb: Verb, subject: Subject, anchor: Boolean) {
            if (used[v]) return
            used[v] = true
            if (verb.neutral) return
            if (anchor && subject.kind != Kind.BARE) sentence.anchors += Anchor(verb.past, subject.firstPerson)
            val rep = verb.replacement ?: return
            sentence.edits += Edit(t[v].start, t[v].end, matchCase(t[v].text, rep))
        }

        // ------------------------------------------------ subjects

        private fun subjectAt(i: Int): Subject? {
            val tok = t[i]
            val low = tok.lower
            val start = clauseStart(i)
            when {
                low in NOMINATIVE -> {
                    if (inverted(i)) {
                        invertedAux(i)
                        return null
                    }
                    // "it" after a verb or preposition is an object: "he took it".
                    if (low == "it" && !start) return null
                    val num = if (low == "he" || low == "she" || low == "it") Num.SG else Num.PL
                    return Subject(Kind.PRONOUN, num, i + 1, firstPerson = low == "i" || low == "we")
                }
                !start || low == "who" || low == "which" -> return relativeAt(i)
                low in INDEFINITE -> return indefinite(i)
                low == "what" && t.getOrNull(i + 1)?.lower in NOMINATIVE -> return whatClause(i)
                low.endsWith("'s") && low.dropLast(2) in INDEFINITE -> return nounPhrase(i + 1, fixedNum = null)
                low == "no" && t.getOrNull(i + 1)?.lower == "one" -> return Subject(Kind.INDEF, Num.SG, i + 2)
                low == "there" -> return Subject(Kind.THERE, Num.ANY, i + 1)
                (low == "this" || low == "that" || low == "these" || low == "those") && isAuxOrVerbNext(i + 1) -> {
                    // "That is," means "in other words".
                    if (low == "that" && t.getOrNull(i + 1)?.lower == "is" && t.getOrNull(i + 2)?.text == ",") return null
                    return Subject(Kind.INDEF, if (low == "these" || low == "those") Num.PL else Num.SG, i + 1)
                }
                low in QUANTIFIERS && t.getOrNull(i + 1)?.lower == "of" -> return quantifierOf(i + 1, numOfQuantifier(low))
                low == "a" && t.getOrNull(i + 1)?.lower == "few" -> return nounPhrase(i + 2, fixedNum = Num.PL)
                low in DETERMINERS -> {
                    // "All the disciples bow" is about these disciples; "All cultivators seek ..." is general.
                    if (low == "all" && t.getOrNull(i + 1)?.lower in SPECIFIC_DETERMINERS) return nounPhrase(i + 2, fixedNum = Num.PL)
                    if (low in GENERIC_DETERMINERS) return null
                    val fixed = when {
                        low in PLURAL_DETERMINERS -> Num.PL
                        low == "a" || low == "an" || low == "another" || low == "each" -> Num.SG
                        else -> null
                    }
                    return nounPhrase(i + 1, fixedNum = fixed)
                }
                tok.cap && low !in FUNCTION_WORDS -> return nameAt(i)
                // "..., and tears stream down her face", "until darkness falls"
                i > 0 && low !in FUNCTION_WORDS && t[i - 1].let { it.text == "," || it.lower in BARE_AFTER } -> return bareNoun(i)
                else -> return null
            }
        }

        /** "Everyone | is", "Everyone in the hall | gasps". */
        private fun indefinite(i: Int): Subject {
            if (t.getOrNull(i + 1)?.lower in NP_PREPOSITIONS) {
                var j = i + 2
                while (j < t.size && t[j].lower in DETERMINERS) j++
                var k = j
                while (k < t.size && k < j + 3 && t[k].isWord && t[k].lower !in FUNCTION_WORDS) {
                    if (k > j && verbAt(k, Kind.INDEF, Num.SG) != null) return Subject(Kind.INDEF, Num.SG, k)
                    k++
                }
            }
            return Subject(Kind.INDEF, Num.SG, i + 1)
        }

        /** "What he sees | shocks him": a clause as the subject; its own verb is handled here. */
        private fun whatClause(i: Int): Subject? {
            val pronoun = t[i + 1].lower
            val num = if (pronoun == "he" || pronoun == "she" || pronoun == "it") Num.SG else Num.PL
            val inner = Subject(Kind.PRONOUN, num, i + 2, firstPerson = pronoun == "i" || pronoun == "we")
            val verb = verbAt(i + 2, Kind.PRONOUN, num) ?: return null
            record(i + 2, verb, inner, anchor = true)
            return Subject(Kind.NP, Num.SG, i + 3)
        }

        /** "Only then does he realize", "Not only is he strong", "Little does he know": the verb is before [i]. */
        private fun invertedAux(i: Int) {
            val a = i - 1
            val aux = t[a]
            val rep = AUX_PRESENT[aux.lower] ?: return
            if (used[a] || aux.lower in MODAL_AUX && !baseVerbFollows(i + 1)) return
            val trigger = when (t.getOrNull(a - 1)?.lower) {
                "then", "now" -> t.getOrNull(a - 2)?.lower == "only"
                "only" -> t.getOrNull(a - 2)?.lower == "not"
                "never", "rarely", "seldom", "little", "nor" -> true
                else -> false
            }
            if (!trigger) return
            used[a] = true
            sentence.anchors += Anchor(false, firstPerson = t[i].lower == "i" || t[i].lower == "we")
            sentence.edits += Edit(aux.start, aux.end, matchCase(aux.text, withApostrophe(rep, aux)))
        }

        /** "One of them | nods", "Both of the guards | nod", "Dozens of disciples | rush"; [of] is where "of" is. */
        private fun quantifierOf(of: Int, num: Num): Subject? {
            val after = t.getOrNull(of + 1)?.lower ?: return null
            return when {
                after == "them" || after == "us" || after == "these" || after == "those" -> Subject(Kind.NP, num, of + 2)
                after in DETERMINERS -> nounPhrase(of + 2, fixedNum = num)
                after !in FUNCTION_WORDS && lex.isPluralNoun(after) -> nounPhrase(of + 1, fixedNum = num)
                else -> null
            }
        }

        /** "None of them" takes either number: "none of them dares", "none of them dare". */
        private fun numOfQuantifier(word: String): Num = when (word) {
            "none" -> Num.ANY
            in SINGULAR_QUANTIFIERS -> Num.SG
            else -> Num.PL
        }

        /** "who", "which" and "that" after a noun: "the man who stands at the gate". */
        private fun relativeAt(i: Int): Subject? {
            val low = t[i].lower
            if (low != "who" && low != "which" && low != "that") return null
            val prev = t.getOrNull(i - 1) ?: return null
            if (prev.isWord) {
                // After a noun: "the man who", not "he knew who", "so that".
                if (prev.lower in FUNCTION_WORDS || lex.isCuratedVerbForm(prev.lower)) return null
            } else if (prev.text != "," || low == "that") {
                return null
            }
            return Subject(Kind.RELATIVE, Num.ANY, i + 1)
        }

        /** A name at the start of a clause: "Lin Feng", "Elder Zhang"; "Lin Feng's face" is a noun phrase. */
        private fun nameAt(i: Int): Subject? {
            var j = i
            while (j < t.size && t[j].isWord && t[j].cap && t[j].lower !in FUNCTION_WORDS && t[j].text != "I") {
                if (t[j].lower.endsWith("'s")) return nounPhrase(j + 1, fixedNum = null)
                j++
            }
            if (j == i) return null
            if (j - i == 1 && sentenceStart(i)) {
                // One capitalised word starting the sentence: a name only if it is one ("Xiao"),
                // otherwise a common word ("Blood drips", "Long walks").
                val low = t[i].lower
                if (low !in names && lex.isKnownWord(low) != false) return bareNoun(i)
            }
            // "Lin Feng and Wang Hu | look": two names starting the sentence.
            if (sentenceStart(i) && t.getOrNull(j)?.lower == "and") {
                var k = j + 1
                while (k < t.size && t[k].isWord && t[k].cap && t[k].lower !in FUNCTION_WORDS && !t[k].lower.endsWith("'s")) k++
                if (k > j + 1) return Subject(Kind.NAME, Num.PL, k)
            }
            // "The Lin Family guards ...": a group's name is used like a noun.
            return Subject(if (t[j - 1].lower in GROUP_NAMES) Kind.NP else Kind.NAME, Num.SG, j)
        }

        /**
         * A sentence starting with a noun and no article: "Blood drips from his chin.",
         * "Cold sweat drips down his back." Such subjects are often general facts ("Water
         * is wet."), so only clear events with them are changed.
         */
        private fun bareNoun(i: Int): Subject? {
            val low = t[i].lower
            if (low.endsWith("ly") || low.endsWith("ing") || lex.isPastForm(low) && !lex.isBase(low)) return null
            // "Little does he know": the verb comes before its subject.
            if (t.getOrNull(i + 2)?.lower in NOMINATIVE && t.getOrNull(i + 1)?.lower.let { it in AUX_PRESENT || it in AUX_PAST }) return null
            val num = if (lex.isPluralNoun(low)) Num.PL else Num.SG
            val v = skipAdverbs(i + 1)
            if (v != null && verbAt(v, Kind.BARE, num) != null) return Subject(Kind.BARE, num, i + 1)
            // One more word of the noun: "Cold sweat | drips".
            val next = t.getOrNull(i + 1) ?: return null
            if (!next.isWord || next.cap || next.lower in FUNCTION_WORDS) return null
            val num2 = if (lex.isPluralNoun(next.lower)) Num.PL else Num.SG
            return Subject(Kind.BARE, num2, i + 2)
        }

        /**
         * A noun phrase starting at [from] (after its article or possessive), up to the
         * word that is its verb: "the old man | nods", "his eyes | widen", "the city
         * walls | were", "the leader of the bandits | laughs".
         */
        private fun nounPhrase(from: Int, fixedNum: Num?): Subject? {
            var j = from
            var head: Tok? = null
            var prepositionDone = false
            var needNoun = true // the word after an article or possessive is part of the phrase
            var count = 0
            while (j < t.size && count < 7) {
                val w = t[j]
                if (!w.isWord && (w.text != "," || needNoun || head == null)) return null
                val low = w.lower
                if (!needNoun && head != null) {
                    if (low in NP_PREPOSITIONS && !prepositionDone) {
                        // "the leader of the bandits", "the man in black", "the wall behind him"
                        prepositionDone = true
                        j++
                        val obj = t.getOrNull(j)?.lower
                        if (obj in OBJECT_PRONOUNS && (obj != "her" || verbAt(j + 1, Kind.NP, fixedNum ?: numOf(head)) != null)) {
                            j++
                            needNoun = false
                            continue
                        }
                        while (j < t.size && t[j].lower in DETERMINERS) j++
                        needNoun = true
                        continue
                    }
                    val num = fixedNum ?: numOf(head)
                    if (verbAt(j, Kind.NP, num) != null) return Subject(Kind.NP, num, j)
                    if (w.text == "," && skipAdverbs(j).let { it != null && it > j && verbAt(it, Kind.NP, num) != null }) {
                        // "The guards, however, do not move."
                        return Subject(Kind.NP, num, j)
                    }
                    if (w.text == "," && t.getOrNull(j + 1)?.lower.let { it == "who" || it == "which" }) {
                        // "His eyes, which are usually calm, | flash with anger": the main verb
                        // is changed here and the clause between the commas is read next.
                        val close = (j + 2 until minOf(t.size, j + 14)).firstOrNull { t[it].text == "," || t[it].text in END_MARKS }
                        if (close != null && t[close].text == ",") {
                            val v = skipAdverbs(close + 1)
                            val verb = v?.let { verbAt(it, Kind.NP, num) }
                            if (v != null && verb != null) {
                                record(v, verb, Subject(Kind.NP, num, close + 1), anchor = true)
                                if (verb.past || verb.replacement != null) chain(v, Subject(Kind.NP, num, close + 1))
                            }
                        }
                        return null
                    }
                    if (!w.isWord) return null
                    if (isAdverb(w)) {
                        val v = skipAdverbs(j) ?: return null
                        return if (verbAt(v, Kind.NP, num) != null) Subject(Kind.NP, num, j) else null
                    }
                }
                if (low in NUMBERS && needNoun) {
                    // "the two of them"
                    if (t.getOrNull(j + 1)?.lower == "of") return quantifierOf(j + 1, numOfQuantifier(low))
                    j++
                    continue
                }
                if (low in FUNCTION_WORDS || low in AUX_PRESENT || low in AUX_PAST || low in MODALS) return null
                if ('\'' in low && !low.endsWith("'s")) return null
                // "the guards stationed at the gate": the participle is not the head.
                if (!prepositionDone && (head == null || !lex.isPastForm(low))) head = w
                needNoun = low.endsWith("'s")
                j++
                count++
            }
            return null
        }

        private fun numOf(head: Tok): Num = if (lex.isPluralNoun(head.lower)) Num.PL else Num.SG

        // ------------------------------------------------ verbs

        /** The verb at [v] for a subject of [kind] and [num], if it is one and clear. */
        private fun verbAt(v: Int, kind: Kind, num: Num): Verb? {
            val w = t.getOrNull(v) ?: return null
            if (!w.isWord) return null
            val low = w.lower
            AUX_PRESENT[low]?.let { rep ->
                if (low in MODAL_AUX && !baseVerbFollows(v + 1)) return null
                if (num == Num.SG && (low == "have" || low == "haven't") && kind != Kind.PRONOUN) return null
                if (num == Num.PL && (low == "has" || low == "is" || low == "does") && kind != Kind.PRONOUN) return null
                // General facts: "Water is wet." "Cultivators are divided into nine realms."
                if (kind == Kind.BARE) return Verb(past = false)
                if (low == "is" && isSaidThat(v)) return Verb(past = false)
                return Verb(past = false, replacement = withApostrophe(rep, w))
            }
            if (low in AUX_PAST) return Verb(past = true)
            if (low in MODALS) return Verb(past = false, neutral = true)
            // Lexical verbs.
            if (num != Num.PL && low.length > 2 && low.endsWith("s")) {
                val base = lex.baseOf3sg(low)
                if (base != null && (base !in NEVER_CHANGED || pondering(v))) {
                    if (!clearVerb(v, base, kind, presentS = true)) return null
                    val past = pastFor(base, v) ?: return null
                    return Verb(past = false, replacement = past)
                }
            }
            if (lex.isPastForm(low)) {
                // "He put" is past; "they put" could be either.
                if (low in SAME_FORM && num != Num.SG) return Verb(past = false, neutral = true)
                return if (kind == Kind.BARE || kind == Kind.NP && !clearVerb(v, lex.baseOfPast(low) ?: low, kind, presentS = false)) {
                    null
                } else {
                    Verb(past = true)
                }
            }
            if (num != Num.SG && kind != Kind.RELATIVE && lex.isBase(low) && (low !in NEVER_CHANGED || pondering(v))) {
                if (!clearVerb(v, low, kind, presentS = false)) return null
                val past = pastFor(low, v) ?: return null
                return Verb(past = false, replacement = past)
            }
            if (num == Num.PL && kind != Kind.BARE && low.length > 3 && low.endsWith("s")) return mismatchedVerb(v, kind)
            return null
        }

        /**
         * "They walks to the gate.", "His eyes widens.": a plural subject with a verb in -s.
         * After a noun the word may still be a noun ("the enemies attacks rain down"), so a
         * verb right after it rules it out.
         */
        private fun mismatchedVerb(v: Int, kind: Kind): Verb? {
            val base = lex.baseOf3sg(t[v].lower) ?: return null
            if ((base in NEVER_CHANGED && !pondering(v)) || auxNext(v)) return null
            if (kind != Kind.PRONOUN) {
                val next = t.getOrNull(v + 1)
                if (next != null && next.isWord && next.lower !in FUNCTION_WORDS && next.lower !in PARTICLES && lex.isVerbForm(next.lower)) return null
                if (!clearVerb(v, base, kind, presentS = true)) return null
            }
            val past = pastFor(base, v) ?: return null
            return Verb(past = false, replacement = past, mismatched = true)
        }

        /**
         * "He thinks for a moment", "she ponders over it": thinking as an act, which is told
         * like any other, unlike a thought ("This is bad, he thinks.").
         */
        private fun pondering(v: Int): Boolean = isPondering(t, v)

        /** "It is said that ..." stays. */
        private fun isSaidThat(v: Int): Boolean =
            t.getOrNull(v - 1)?.lower == "it" && t.getOrNull(v + 1)?.lower in SAID_WORDS

        /** The past tense of [base] at [v], with the few verbs whose past depends on what follows. */
        private fun pastFor(base: String, v: Int): String? {
            val next = t.getOrNull(v + 1)?.lower
            return when (base) {
                // "lies down" -> "lay down", "lies to her" -> "lied".
                "lie" -> when {
                    next == "to" || next == "about" -> "lied"
                    next in LIE_DOWN -> "lay"
                    else -> null
                }
                // "her eyes tear up" (cry) -> "teared up"; "he tears up the letter" -> "tore up".
                "tear" -> if (next == "up" && t.getOrNull(v + 2)?.let { !it.isWord || it.lower == "and" } != false) "teared" else "tore"
                else -> lex.past(base)
            }
        }

        /**
         * Whether the word at [v] (a form of [base]) is clearly a verb here and not a noun.
         * After "he"/"she"/"they" it always is; after a noun phrase a word that is often a
         * noun ("the city walls", "the palace guards at the gate") needs clear signs of a
         * verb after it, like an object ("guards the gate") or "up"/"away".
         */
        private fun clearVerb(v: Int, base: String, kind: Kind, presentS: Boolean): Boolean {
            if (kind == Kind.PRONOUN) return true
            if (auxNext(v)) return false
            val strong = strongAfter(v, base)
            // Only after a noun can the word still be part of the subject: "the stone steps to the hall | were".
            if ((kind == Kind.NP || kind == Kind.NAME || kind == Kind.BARE) && laterVerb(v, base, strict = strong)) return false
            val curated = lex.isCurated(base)
            val nouny = base in NOUNY
            return when (kind) {
                // "Blood drips from his chin", "Darkness falls.", but not "Cultivators seek the Dao".
                Kind.BARE -> base in EVENT_VERBS && (strong || t.getOrNull(v + 1).let { it == null || it.lower in PREPOSITIONS || it.text in END_MARKS || it.text == "," || it.text == ";" })
                Kind.NAME -> curated || strong
                else -> {
                    if (!presentS && base in ADJECTIVE_VERBS && t.getOrNull(v + 1)?.text == ",") return false
                    (curated && !nouny) || strong
                }
            }
        }

        /**
         * A verb later in the clause shows that this word belongs to the subject: "the long
         * walks on the beach | were", "the battle cries from the valley | grew louder", "the
         * sword blows | rained down". When the word looks like a verb ([strict]), only a
         * certain verb counts, not a participle: "walks into a room | filled with smoke".
         */
        private fun laterVerb(v: Int, base: String, strict: Boolean): Boolean {
            val next = t.getOrNull(v + 1)
            if (!strict && next != null && next.isWord && base !in LINKING && base !in STANCE && lex.isPastForm(next.lower)) return true
            // "the dragon roars | echo through the valley"
            if (!strict && base in SOUNDS && next != null && next.isWord && next.lower !in FUNCTION_WORDS && next.lower !in PARTICLES &&
                lex.isCurated(next.lower) && next.lower !in NOUNY
            ) return true
            var j = v + 1
            while (j < t.size && j <= v + 8) {
                val w = t[j]
                val low = w.lower
                if (!w.isWord || low in CLAUSE_OPENERS || low in CLAUSE_BREAKERS || low in NOMINATIVE || w.cap) return false
                // "walks to the table to have a drink"
                val infinitive = t[j - 1].lower == "to"
                if (!infinitive && (low in AUX_PRESENT || low in AUX_PAST || low in MODALS || low in SIMPLE_PASTS)) return true
                if (!strict && base in NOUNY && lex.isPastForm(low) && lex.isCuratedVerbForm(low)) return true
                j++
            }
            return false
        }

        /** Signs that a word is used as a verb: an object, "up"/"away", an adverb, "to go". */
        private fun strongAfter(v: Int, base: String): Boolean {
            val next = t.getOrNull(v + 1) ?: return false
            if (!next.isWord) return false
            val low = next.lower
            return when {
                low in OBJECT_PRONOUNS || low in STRONG_DETERMINERS || low in PARTICLES -> true
                low == "at" -> base in GAZE_VERBS || base in MOTION
                low == "like" -> base in LINKING
                low == "shut" -> true
                low == "open" -> base in OPENING_VERBS
                low in DIRECTIONS && base in MOTION -> true
                low == "in" && base in MOTION -> t.getOrNull(v + 2).let { it == null || !it.isWord || it.lower == "and" }
                (low == "around" || low == "over" || low == "about") && base in GAZE_VERBS -> true
                (low == "to" || low == "with" || low == "about") && base in SPEECH_VERBS -> true
                base in LINKING && (low in STATE_WORDS || low.endsWith("ed") && lex.isPastForm(low)) -> true
                low == "into" || low == "onto" || low == "toward" || low == "towards" -> true
                low == "to" -> t.getOrNull(v + 2)?.let { lex.isBase(it.lower) } == true
                isAdverb(next) -> !(t.getOrNull(v + 2)?.let { it.isWord && (it.lower in AUX_PRESENT || it.lower in AUX_PAST || lex.isVerbForm(it.lower)) } ?: false)
                else -> false
            }
        }

        private fun auxNext(v: Int): Boolean {
            val next = t.getOrNull(v + 1)?.lower ?: return false
            return next in AUX_PRESENT || next in AUX_PAST || next in MODALS
        }

        /** "will"/"can" are verbs when a verb follows: "his iron will was" is a noun. */
        private fun baseVerbFollows(from: Int): Boolean {
            var j = from
            while (j < t.size && (t[j].lower == "not" || isAdverb(t[j]))) j++
            val w = t.getOrNull(j) ?: return false
            return w.isWord && (w.lower == "be" || w.lower == "have" || lex.isBase(w.lower))
        }

        private fun isAuxOrVerbNext(i: Int): Boolean {
            val w = t.getOrNull(i) ?: return false
            if (!w.isWord) return false
            val low = w.lower
            return low in AUX_PRESENT || low in AUX_PAST || (low.endsWith("s") && lex.baseOf3sg(low)?.let { lex.isCurated(it) } == true)
        }

        private fun skipAdverbs(from: Int): Int? {
            var j = from
            var skipped = 0
            while (j < t.size && skipped < 3) {
                val w = t[j]
                when {
                    w.isWord && (w.lower in INTENSIFIERS || isAdverb(w)) -> j++
                    // ", however," / ", too,": a word between commas.
                    w.text == "," && t.getOrNull(j + 2)?.text == "," && t.getOrNull(j + 1)?.let { isAdverb(it) || it.lower in INTENSIFIERS } == true -> j += 3
                    else -> return if (j < t.size) j else null
                }
                skipped++
            }
            return if (j < t.size && skipped < 3) j else null
        }

        private fun isAdverb(w: Tok): Boolean {
            val low = w.lower
            if (!w.isWord) return false
            if (low in ADVERBS) return true
            return low.length > 4 && low.endsWith("ly") && low !in LY_NOT_ADVERBS && !lex.isVerbForm(low)
        }

        /** "Did he", "can they": the pronoun follows its verb (a question, or "only then did he"). */
        private fun inverted(i: Int): Boolean {
            val prev = t.getOrNull(i - 1)?.lower ?: return false
            return prev in AUX_PRESENT || prev in AUX_PAST || prev in MODALS
        }

        private fun sentenceStart(i: Int): Boolean = i == 0 || t[i - 1].let { !it.isWord && it.text !in ",;" }

        private fun clauseStart(i: Int): Boolean {
            if (i == 0) return true
            val p = t[i - 1]
            if (!p.isWord) return p.text in CLAUSE_PUNCTUATION
            if (p.lower in CLAUSE_OPENERS) return true
            return (p.lower in SENTENCE_ADVERBS || isAdverb(p) && p.cap) && clauseStart(i - 1)
        }

        // ------------------------------------------------ "he's", "they're", "I'm"

        private fun contractedVerb(i: Int, base: String, suffix: String) {
            val tok = t[i]
            val start = clauseStart(i)
            if (inverted(i)) return
            if ((base == "it" || base == "that" || base == "there") && !start) return
            val firstPerson = base == "i" || base == "we"
            val num = if (base in SINGULAR_CONTRACTED) Num.SG else Num.PL
            val subject = Subject(if (base == "there") Kind.THERE else Kind.PRONOUN, num, i + 1, firstPerson)
            if (suffix == "d") {
                // "he'd" is already past ("had" or "would").
                sentence.anchors += Anchor(true, firstPerson)
                return
            }
            val pronoun = tok.text.substring(0, base.length)
            val apostrophe = if (tok.curly) '’' else '\''
            val rep = when (suffix) {
                "s" -> {
                    // "It's eyes glowed": a misspelt "its".
                    if (base == "it" && t.getOrNull(i + 2)?.lower?.let { it in AUX_PRESENT || it in AUX_PAST || lex.isPastForm(it) } == true &&
                        t.getOrNull(i + 1)?.let { it.isWord && !isAdverb(it) && it.lower !in FUNCTION_WORDS } == true
                    ) return
                    val words = followingWords(i + 1)
                    if (words.firstOrNull() == "got") null
                    else when (Contractions.isOrHas(words)) {
                        "is" -> "$pronoun was"
                        "has" -> "$pronoun${apostrophe}d"
                        else -> null
                    }
                }
                "re" -> "$pronoun were"
                "m" -> "$pronoun was"
                "ve", "ll" -> "$pronoun${apostrophe}d"
                else -> return
            }
            sentence.anchors += Anchor(false, firstPerson)
            used[i] = true
            if (rep != null) sentence.edits += Edit(tok.start, tok.end, rep)
            chain(i, subject)
        }

        private fun followingWords(from: Int): List<String> {
            val words = mutableListOf<String>()
            var j = from
            while (j < t.size && words.size < 5 && t[j].isWord) {
                words += t[j].lower
                j++
            }
            return words
        }

        // ------------------------------------------------ joined verbs

        /**
         * Verbs joined to the one at [v] with the same subject: "he turns and walks away",
         * "he walked over, picks it up and leaves".
         */
        private fun chain(v: Int, subject: Subject) {
            // After "will", "didn't" or "to", a plain verb joined with "and" is one more
            // infinitive: "they will kill him and take the treasure", "they want to leave and find it".
            val first = t[v].lower
            var infinitive = first in DO_AND_MODALS || first.endsWith("'ll")
            var k = v + 1
            while (k < t.size && k - v < 30) {
                val tok = t[k]
                if (tok.text in END_MARKS || tok.lower in CLAUSE_BREAKERS) return
                if (tok.lower == "to" && t.getOrNull(k + 1)?.let { it.isWord && it.lower !in FUNCTION_WORDS && lex.isBase(it.lower) } == true) {
                    infinitive = true
                }
                val joins = tok.lower == "and" || tok.lower == "then" || tok.lower == "but" || tok.lower == "or" || tok.text == ","
                if (!joins) {
                    k++
                    continue
                }
                var m = k + 1
                while (m < t.size && (t[m].lower in JOINERS || t[m].text == ",")) m++
                val w = skipAdverbs(m) ?: return
                if (startsSubject(w)) return
                val verb = joinedVerb(w, k, subject, infinitive)
                if (verb == null) {
                    if (tok.text == "," && t.getOrNull(k + 1)?.lower !in JOINERS) return
                    k = m
                    continue
                }
                record(w, verb, subject, anchor = false)
                k = w + 1
            }
        }

        private fun startsSubject(i: Int): Boolean {
            val low = t[i].lower
            return low in NOMINATIVE || low in DETERMINERS || low in INDEFINITE || low == "there" ||
                (t[i].cap && low !in FUNCTION_WORDS) || '\'' in low && low.substringBefore('\'') in CONTRACTED_SUBJECTS
        }

        /** A verb joined with "and", "then" or a comma, agreeing with the subject. */
        private fun joinedVerb(w: Int, joint: Int, subject: Subject, infinitive: Boolean): Verb? {
            val tok = t[w]
            if (!tok.isWord) return null
            val low = tok.lower
            AUX_PRESENT[low]?.let { rep ->
                if ((low == "will" || low == "can") && !baseVerbFollows(w + 1)) return null
                if (low == "have" || low == "do") return null
                return Verb(past = false, replacement = withApostrophe(rep, tok))
            }
            if (low in AUX_PAST) return Verb(past = true)
            if (lex.isPastForm(low) && low !in SAME_FORM) {
                val base = lex.baseOfPast(low) ?: return null
                return if (lex.isCurated(base)) Verb(past = true) else null
            }
            // After a plural noun, "and" more likely joins nouns: "swords and shields", "his
            // weapons and supplies". Not after a body part, with the clause ending: "grits his
            // teeth and endures.", "rubs his hands and laughs."
            val before = t.getOrNull(joint - 1)
            val nounList = before != null && before.isWord && !used[joint - 1] && lex.isPluralNoun(before.lower) &&
                !(t[joint].lower == "and" && clauseEndsAfter(w) && ownBodyParts(joint - 1))
            if (subject.num != Num.PL && low.endsWith("s")) {
                val base = lex.baseOf3sg(low) ?: return null
                if ((base in NEVER_CHANGED && !pondering(w)) || auxNext(w)) return null
                // Right after the first verb and ending the clause: "smiles and waves.", "shrugs and
                // walks on" (but not "nods, and tears stream down", "and tears in her eyes").
                val after = t.getOrNull(w + 1)
                val afterVerb = before != null && used[joint - 1] && lex.isCurated(base) &&
                    (after == null || !after.isWord || base in MOTION && after.lower == "on")
                val clear = if (lex.isCurated(base) && base !in NOUNY && !nounList) true else afterVerb || strongAfter(w, base)
                if (!clear) return null
                return pastFor(base, w)?.let { Verb(past = false, replacement = it) }
            }
            // "They make him kneel and beg": joined to a verb that is itself an infinitive.
            val afterInfinitive = before != null && before.isWord && !used[joint - 1] && lex.isCurated(before.lower) && before.lower !in NOUNY
            if (subject.num != Num.SG && !infinitive && !afterInfinitive && lex.isCurated(low) &&
                (low !in NEVER_CHANGED || pondering(w)) && !nounList
            ) {
                // "They look at each other and laugh.", but not "fought for honor and love".
                val last = t[joint].lower == "and" && low !in NOUNY && low !in STATIVE && clauseEndsAfter(w)
                if (last || strongAfter(w, low)) return pastFor(low, w)?.let { Verb(past = false, replacement = it) }
            }
            return null
        }

        private fun clauseEndsAfter(w: Int): Boolean = t.getOrNull(w + 1).let { it == null || it.text in END_MARKS }

        /** Someone's own body parts: "his teeth", "her trembling hands". */
        private fun ownBodyParts(n: Int): Boolean {
            if (t[n].lower !in BODY_PARTS) return false
            for (j in n - 1 downTo maxOf(0, n - 3)) {
                if (!t[j].isWord) return false
                if (t[j].lower in POSSESSIVES) return true
            }
            return false
        }

        // ------------------------------------------------ "is" after a longer subject

        /**
         * "The man standing at the door is his father": "is", "are" and "has" whose subject
         * was not found are still verbs; they change unless the clause starts with a bare
         * noun ("Water is wet", "Spirit stones of the highest grade are rare").
         */
        private fun looseAuxiliaries() {
            for (k in 1 until t.size) {
                if (used[k]) continue
                val low = t[k].lower
                val rep = LOOSE_AUX[low] ?: continue
                val prev = t[k - 1]
                if (!prev.isWord || prev.lower in LOOSE_AUX_NOT_AFTER) continue
                if (prev.lower == "that" && t.getOrNull(k + 1)?.text == ",") continue
                val next = t.getOrNull(k + 1)
                if (next != null && (next.lower in NOMINATIVE || next.lower == "there")) continue
                if (low == "is" && isSaidThat(k)) continue
                if (genericClause(k)) continue
                used[k] = true
                sentence.edits += Edit(t[k].start, t[k].end, matchCase(t[k].text, withApostrophe(rep, t[k])))
            }
        }

        private fun genericClause(k: Int): Boolean {
            var s = k - 1
            while (s > 0) {
                val p = t[s - 1]
                if (!p.isWord && p.text in CLAUSE_PUNCTUATION || p.isWord && (p.lower in CLAUSE_OPENERS || p.lower == "that")) break
                s--
            }
            val first = t[s]
            if (!first.isWord) return true
            val low = first.lower
            return when {
                low in GENERIC_DETERMINERS -> t.getOrNull(s + 1)?.lower != "of"
                low == "to" -> true
                low in FUNCTION_WORDS || low in NOMINATIVE || low in INDEFINITE -> false
                low.endsWith("ing") -> false
                first.cap && (s > 0 && !sentenceStart(s) || low in names || lex.isKnownWord(low) == false) -> false
                else -> true
            }
        }
    }

    private fun withApostrophe(rep: String, original: Tok): String = if (original.curly) rep.replace('\'', '’') else rep

    private fun matchCase(original: String, rep: String): String = when {
        original.length > 1 && original.all { !it.isLetter() || it.isUpperCase() } -> rep.uppercase()
        original.first().isUpperCase() -> rep.replaceFirstChar { it.uppercase() }
        else -> rep
    }

    // ---------------------------------------------------------------- verb forms

    /** Verb forms from the built-in lists, and from the app's word list when there is one. */
    private class Lexicon(private val isWord: ((String) -> Boolean)?) {
        private val cache = HashMap<String, Boolean>()

        /** True/false from the word list; null without one. */
        fun isKnownWord(word: String): Boolean? = isWord?.invoke(word)

        fun isCurated(base: String) = base in IRREGULAR || base in REGULAR

        /** A verb in its base form: "walk", "stop", "go". */
        fun isBase(word: String): Boolean {
            if (isCurated(word)) return true
            val dictionary = isWord ?: return false
            if (word.length < 3 || word in FUNCTION_WORDS || word in NOT_VERBS) return false
            return cache.getOrPut(word) {
                dictionary(word) && regularPastCandidates(word).any(dictionary) && ingCandidates(word).any(dictionary)
            }
        }

        /** "walks" -> "walk", "tries" -> "try", "watches" -> "watch", "goes" -> "go". */
        fun baseOf3sg(word: String): String? {
            IRREGULAR_3SG[word]?.let { return it }
            if (word.endsWith("ss") || word.endsWith("us") || word.endsWith("'s") || word.length < 3) return null
            val candidates = mutableListOf<String>()
            if (word.endsWith("ies")) candidates += if (word.length == 4) word.dropLast(1) else word.dropLast(3) + "y"
            if (word.endsWith("es")) {
                val stem = word.dropLast(2)
                if (stem.endsWith("s") || stem.endsWith("sh") || stem.endsWith("ch") || stem.endsWith("x") ||
                    stem.endsWith("z") || stem.endsWith("o")
                ) candidates += stem
            }
            candidates += word.dropLast(1)
            return candidates.firstOrNull { isBase(it) }
        }

        fun past(base: String): String? {
            IRREGULAR[base]?.let { return it }
            val candidates = regularPastCandidates(base)
            val dictionary = isWord
            if (dictionary != null) candidates.firstOrNull(dictionary)?.let { return it }
            return if (base in REGULAR) candidates.first() else null
        }

        fun isPastForm(word: String): Boolean = word in IRREGULAR_PASTS || baseOfPast(word) != null

        /** "walked" -> "walk", "stopped" -> "stop", "tried" -> "try", "went" -> "go". */
        fun baseOfPast(word: String): String? {
            IRREGULAR_BASES[word]?.let { return it }
            if (!word.endsWith("ed") || word.length < 4) return null
            val candidates = mutableListOf(word.dropLast(1), word.dropLast(2))
            if (word.endsWith("ied")) candidates += word.dropLast(3) + "y"
            if (word.length > 5 && word[word.length - 3] == word[word.length - 4]) candidates += word.dropLast(3)
            if (word.endsWith("cked")) candidates += word.dropLast(3)
            return candidates.firstOrNull { it.length > 1 && isBase(it) && past(it) == word }
        }

        /** A form of a built-in verb that is rarely a noun: "knew", "said", "realizes". */
        fun isCuratedVerbForm(word: String): Boolean {
            val base = when {
                isCurated(word) -> word
                word.endsWith("s") -> baseOf3sg(word)
                else -> baseOfPast(word)
            } ?: return false
            return isCurated(base) && base !in NOUNY
        }

        /** Any form of a verb (for telling verbs from nouns and names). */
        fun isVerbForm(word: String): Boolean =
            isBase(word) || isPastForm(word) || (word.endsWith("s") && baseOf3sg(word) != null) ||
                (word.endsWith("ing") && word.length > 5)

        /** "eyes", "men", "guards"; not "boss", "princess", "chaos". */
        fun isPluralNoun(word: String): Boolean {
            if (word in IRREGULAR_PLURALS) return true
            if (!word.endsWith("s") || word.endsWith("ss") || word.endsWith("us") || word.endsWith("is") ||
                word.endsWith("'s") || word in SINGULAR_S || word.length < 3
            ) return false
            val dictionary = isWord ?: return true
            val singulars = mutableListOf(word.dropLast(1))
            if (word.endsWith("es")) singulars += word.dropLast(2)
            if (word.endsWith("ies")) singulars += word.dropLast(3) + "y"
            if (word.endsWith("ves")) {
                singulars += word.dropLast(3) + "f"
                singulars += word.dropLast(3) + "fe"
            }
            return singulars.any(dictionary)
        }

        private fun regularPastCandidates(base: String): List<String> {
            val last = base.last()
            return when {
                base.endsWith("e") -> listOf(base + "d")
                last == 'y' && base.length > 1 && base[base.length - 2] !in VOWELS -> listOf(base.dropLast(1) + "ied")
                last == 'c' -> listOf(base + "ked", base + "ed")
                doubles(base) -> listOf(base + last + "ed", base + "ed")
                else -> listOf(base + "ed", base + last + "ed")
            }
        }

        private fun ingCandidates(base: String): List<String> = buildList {
            add(base + "ing")
            if (base.endsWith("ie")) add(base.dropLast(2) + "ying")
            if (base.endsWith("e")) add(base.dropLast(1) + "ing")
            add(base + base.last() + "ing")
            if (base.endsWith("c")) add(base + "king")
        }

        /** "stop" -> "stopped", "admit" -> "admitted"; not "visit", "open", "look". */
        private fun doubles(base: String): Boolean {
            if (base in FINAL_STRESS) return true
            val b = base.replace("qu", "qw")
            val n = b.length
            if (n < 3) return false
            val last = b[n - 1]
            if (last in VOWELS || last in "wxy") return false
            if (b[n - 2] !in VOWELS || b[n - 3] in VOWELS) return false
            return b.substring(0, n - 2).none { it in VOWELS }
        }
    }

    private const val VOWELS = "aeiou"

    private fun wordSet(text: String): Set<String> = text.trim().split(Regex("\\s+")).toHashSet()

    /** Irregular verbs: base form and past tense. */
    private val IRREGULAR: Map<String, String> = """
        arise arose awake awoke bear bore beat beat become became befall befell begin began behold beheld
        bend bent bet bet bind bound bite bit bleed bled blow blew break broke breed bred bring brought
        build built burst burst buy bought cast cast catch caught choose chose cling clung come came
        cost cost creep crept cut cut deal dealt dig dug dive dived do did draw drew drink drank drive drove
        dwell dwelt eat ate fall fell feed fed feel felt fight fought find found flee fled fling flung fly flew
        forbid forbade foresee foresaw foretell foretold forget forgot forgive forgave forsake forsook
        freeze froze get got give gave go went grind ground grow grew hang hung have had hear heard hide hid
        hit hit hold held hurt hurt keep kept kneel knelt know knew lay laid lead led leave left lend lent
        let let light lit lose lost make made mean meant meet met mislead misled mistake mistook
        misunderstand misunderstood outrun outran overcome overcame overhear overheard oversee oversaw
        overtake overtook overthrow overthrew partake partook pay paid put put quit quit read read
        rebuild rebuilt redo redid remake remade retake retook retell retold rewrite rewrote rid rid
        ride rode ring rang rise rose run ran say said see saw seek sought sell sold send sent set set
        shake shook shed shed shine shone shoot shot shrink shrank shut shut sing sang sink sank sit sat
        slay slew sleep slept slide slid sling slung slit slit speak spoke speed sped spend spent spin spun
        spit spat split split spread spread spring sprang stand stood steal stole stick stuck sting stung
        stink stank stride strode strike struck string strung strive strove swear swore sweep swept
        swim swam swing swung take took teach taught tear tore tell told think thought throw threw
        thrust thrust tread trod undergo underwent understand understood undertake undertook undo undid
        uphold upheld upset upset wake woke wear wore weave wove weep wept win won wind wound
        withdraw withdrew withhold withheld withstand withstood wring wrung write wrote lie lay
    """.trim().split(Regex("\\s+")).chunked(2).associate { it[0] to it[1] }

    private val IRREGULAR_PASTS: Set<String> = IRREGULAR.values.toHashSet() + setOf("was", "were", "had", "did", "lied")

    private val IRREGULAR_BASES: Map<String, String> = IRREGULAR.entries.associate { it.value to it.key } + mapOf("lied" to "lie")

    /** Past tense and base form are the same: "he put" is past, "they put" may be either. */
    private val SAME_FORM: Set<String> = IRREGULAR.filter { it.key == it.value }.keys

    private val IRREGULAR_3SG = mapOf("has" to "have", "does" to "do", "goes" to "go")

    /** Common regular verbs of narration; with these, a noun subject is enough. */
    private val REGULAR: Set<String> = wordSet(
        """
        absorb accept accompany accuse ache achieve acknowledge act activate add address adjust admire admit adopt
        advance advise affect agree aim alarm allow alter amaze amuse announce annoy answer apologize appear applaud
        apply appoint appreciate approach approve argue arrange arrest arrive ascend ask assemble assess assign assist
        assume assure attach attack attempt attend attract avoid await awaken bang bark bathe battle beam beckon beg
        behave believe belong bellow blink block bloom blossom blush boast boil bolt boom bother bounce bow brace
        brag breathe brighten bristle brush bubble buckle bump burn bury buzz calculate call calm cancel care carry
        carve cause cease celebrate challenge change charge chase chat cheat check cheer chew chill chirp choke chop
        chuckle circle circulate claim clap clash clasp clean clear clench click climb close clutch coil collapse
        collect comb combine comfort command comment commit compare compete complain complete comply compose
        comprehend concentrate conclude condense confess confirm confront confuse congratulate connect conquer
        consider console consume contain continue control convey convince cook cool copy correct cough count cover
        crack crash crawl create croak cross crouch crumble crumple crush cry cultivate cup curl curse dance dare
        darken dart dash decide declare decline decrease deepen defeat defend delay deliver demand deny depart depend
        descend describe deserve desire destroy detect determine develop devour die dim disagree disappear discover
        discuss dismiss display disperse dissipate disturb divide dodge doubt drag drain dread dress drift drip drop
        drown drum dry duck earn ease echo embrace emerge emit empty encircle encounter encourage end endure engulf
        enjoy enter envelop erupt escape evade evaporate examine exchange excite exclaim exhale exist expand expect
        explain explode explore expose express extend extract face fade fail faint fasten fear fetch fill finish fire
        fix flap flare flash flatten flick flicker flinch flip float flood flow flush flutter focus fold follow force
        form frown furrow gain gape gasp gather gaze giggle glance glare gleam glide glimpse glint glisten glitter
        glow glower grab grasp greet grimace grin grip grit groan growl grumble grunt guard guess guide gulp gush
        halt hammer hand handle happen harden hate haul head heal heat heave help hesitate hiss hop hope hover howl
        huddle hug hum hunt hurl hurry ignite ignore imagine improve increase indicate inform inhale inquire insist
        inspect intend interrupt introduce invade invite jerk join joke judge jump kick kill kiss knock kowtow land
        last laugh launch lean leap learn lick lift like limp linger listen live load lock long look loom loosen love
        lower lunge manage march mark marry match measure melt mention miss moan mock motion mount mourn move mumble
        murder murmur mutter nag narrow need nod notice nudge obey observe obtain occupy occur offer open order owe
        own pace pack pale pant part pass pat pause peek peel peer perform persuade pick pierce pinch place plan plant
        play plead please plunge point poke pop pour pout practice praise pray prepare present press pretend prevent
        proceed produce promise pronounce protect protest provide provoke pull pump punch punish purse pursue push
        quiver race radiate rage rain raise reach react realize recall receive recite recognize recover reduce
        refine reflect refuse regain regard regret reject relax release relieve remain remark remember remind remove
        repair repeat replace reply report request require rescue resemble resist resolve respond rest retort
        retreat retrieve return reveal roar roam roll rub ruin rumble rush sacrifice salute save scan scare scatter
        scoff scold scoop scowl scrape scratch scream screech search seem seize sense separate serve settle shatter
        shift shiver shout shove shriek shrug shudder shuffle sigh signal sip skip slam slap slash slice slip slow
        slump smash smell smile smirk snap snarl snatch sneer sneeze snicker sniff snort sob soar soften solve sound
        spare spark sparkle spill splash spot spray sprint squat squeeze squint stab stagger stamp stare start
        startle stay steady step stiffen stir stomp stop storm straighten strain stretch stroll struggle stumble stun
        submit succeed suck suffer suggest summon supply support suppose suppress surge surprise surrender surround
        survey survive suspect swallow sway sweat switch tackle talk tap taste tease tense terrify test thank
        threaten throb tickle tie tighten tilt tip toss touch tower trace track trail train transform trap travel
        treat tremble trigger trip trot trudge trust try tuck tug tumble turn twist twitch unfold unleash unlock
        unseal urge use utter vanish visit vomit wail wait walk wander want warn wash watch wave weaken welcome
        whimper whine whip whirl whisper whistle widen wield wince wink wipe wish work worry wrap wrestle yawn yell
        yelp yield panic mimic frolic rustle creak crackle shimmer glimmer resound reverberate thunder splinter blaze smolder swirl twirl
        ripple swell plummet seep ooze leak trickle spurt stammer stutter falter waver dangle sag droop slouch perch
        nestle snuggle cuddle stroke caress smack jab trample rip hack impale behead slaughter massacre assassinate
        execute stabilize nourish imprint engrave inscribe conjure chant invoke manifest materialize dissolve
        disintegrate reappear surface wobble quake retch gag jeer taunt ridicule rebuke reprimand instruct recount
        resume halt wheeze sputter sulk huff puff tire
        meditate evolve loot channel temper forge consolidate enlighten transcend reincarnate transmigrate regress
        inherit exterminate annihilate obliterate decapitate parry deflect ambush teleport emanate detonate resonate
        grovel humiliate chide flatter upgrade enhance craft brew enchant smelt tame mutate regenerate revive resurrect
        """,
    )

    /**
     * Verbs whose forms are often nouns, so that after a noun they may be part of it ("the
     * palace guards", "the battle cries", "her looks", "long walks"); there they need an
     * object or "up"/"away" after them to count as verbs.
     */
    private val NOUNY: Set<String> = wordSet(
        """
        look walk talk plan step kick punch strike wave call cry tear use need question order request demand offer
        promise sign signal mark point note record report face hand arm head eye book file line name aim hope dream
        fear doubt wish thank cheer seal spark plant train track trail trap trip ship spot plot rest rank round place
        space form guard shield pack crowd water rock stone drum slip bar peak ground field scale branch root cut bite
        scratch wound bruise scar shot bomb ring link chain rope wall floor roof part piece object matter case drink
        leave light fire rain storm sound color shade shadow battle race chase hunt search catch match touch limit
        cost gain count figure feature force gate horn lip help test smell taste visit print copy cover display
        experience house land bolt ball
        """,
    )

    /** Verbs of moving: "walks to the door", "charges at him" are verbs even if the word is often a noun. */
    private val MOTION = wordSet(
        """
        walk step move run rush dash race charge march stroll wander head go come climb crawl jump leap fly float
        drift turn hurry stride stagger stumble retreat advance approach return lunge
        """,
    )

    private val SPEECH_VERBS = wordSet("talk speak say whisper shout yell mutter explain reply answer complain chat call cry scream")

    /** What may happen to things without an article: "Blood drips", "Footsteps echo", "Silence falls". */
    private val EVENT_VERBS = wordSet(
        """
        echo ring sound resound reverberate rumble roar crash boom thunder howl whistle hiss crackle creak rustle drip
        flow stream pour spill spread burst explode erupt rise fall drop sink float drift fly soar shine glow gleam
        glitter sparkle shimmer glimmer flash flicker flare blaze burn appear emerge vanish disappear fade gather
        swirl surge shake tremble quake crack split shatter crumble collapse fill flood envelop engulf descend ascend
        blow sweep spray splash ripple swell seep ooze leak trickle gush spurt rush throb pulse pound pass creep
        """,
    )

    private val JOINERS = wordSet("and then but")

    /** "The gate swings open." */
    private val OPENING_VERBS = wordSet("swing burst fly slide creak crack spring pop slam snap click bang split rip tear break")

    private val DEMONSTRATIVES = wordSet("this that these those")

    private val MODAL_AUX = wordSet("will can won't can't cannot")

    private val DO_AND_MODALS = wordSet(
        """
        do does did don't doesn't didn't will would can could shall should may might must won't wouldn't can't
        couldn't cannot shouldn't mustn't
        """,
    )

    private val SPECIFIC_DETERMINERS = wordSet("the these those his her their my our")

    private val POSSESSIVES = wordSet("his her their its my our your")

    private val BODY_PARTS = wordSet(
        "teeth eyes fists hands arms lips shoulders legs feet fingers brows eyebrows knees ears cheeks palms wings fangs claws",
    )

    /** Words that start unquoted speech or thoughts: "Haha, this is great!" */
    private val INTERJECTIONS = wordSet(
        """
        haha hahaha hehe hehehe heh hah hmph humph hmm hm damn dammit tsk tch ugh huh oh ohh ah ahh aah wow alas phew
        whew argh gosh geez jeez yikes oops ouch bah pfft pah aiya aiyo aiyaa
        """,
    )

    /** Words after which a clause may start with a noun without an article. */
    private val BARE_AFTER = wordSet("and but as while when until before after")

    /** Verbs of position, which may be followed by a participle: "the old man sits hunched over". */
    private val STANCE = wordSet("stand sit lie kneel crouch hang lean")

    /** Names of groups and places: "the Lin Family guards" is a noun phrase. */
    private val GROUP_NAMES = wordSet(
        """
        family clan sect palace hall empire kingdom city valley mountain mountains peak pavilion manor academy school
        guild tribe army guard guards corps house court temple tower village dynasty continent realm province country
        nation alliance association society church order league legion squad team division company
        """,
    )

    /** Past tense forms that are never anything else: "the cries from the valley grew louder". */
    private val SIMPLE_PASTS = wordSet(
        """
        went came saw grew rose fell ran began broke chose drove ate flew froze gave knew rode rang sang sank spoke
        stole swam took threw woke wore wrote drew blew shook tore swore became forgot forgave hid bit did was were
        """,
    )

    private val DIRECTIONS = wordSet(
        "to toward towards into onto over past through across along around out up down away back off forward inside outside",
    )

    /** How someone looks or feels: "looks pale", "seems tired". */
    private val STATE_WORDS = wordSet(
        """
        pale tired angry worried calm cold serious solemn gloomy grim ugly strange happy sad confused surprised
        shocked excited nervous uneasy unhappy displeased satisfied embarrassed awkward helpless relieved dazed
        stunned furious anxious puzzled thoughtful bitter sour dark red white green weak strong exhausted terrified
        frightened scared afraid amused curious bored annoyed impatient hesitant reluctant uncomfortable unwell ill
        sick troubled grave stern blank sharp fierce gentle soft hard heavy tense better worse different familiar
        good bad nice terrible awful sweet fresh rotten delicious fragrant beautiful young old
        """,
    )

    /** Verbs that state rather than happen: a bare noun with them is a general fact. */
    private val STATIVE = wordSet(
        """
        be have need contain require mean belong consist depend differ exist resemble know understand believe like
        love hate want prefer own possess include involve matter cost weigh equal represent symbolize seem appear
        remain deserve lack hold rule
        """,
    )

    /** "look", "seem", "turn": followed by how something is ("looks tired", "turns pale"). */
    private val LINKING = wordSet("look seem appear feel sound smell taste become remain stay get grow turn go fall prove keep")

    private val GAZE_VERBS = wordSet(
        "look stare glance glare gaze peer smile grin laugh point nod frown wink sneer scowl yell shout scream snap bark aim sniff whistle",
    )

    /** Base forms that are also adjectives: "his hands free, he ..." is no verb. */
    private val ADJECTIVE_VERBS = wordSet("free open empty clear clean dry wet warm calm still close ready steady level")

    /** Verbs that mean thinking: never changed, except as an act ("he thinks for a moment"). */
    private val NEVER_CHANGED = wordSet("think wonder ponder muse rethink")

    /** After "thinks", what makes it an act of thinking rather than a thought. */
    private val PONDER_AFTER = wordSet("for about of over hard deeply back carefully twice")

    private val WORLD_WORDS = wordSet("world worlds continent continents realm realms jianghu universe era age")

    /** What a narrator telling his story says in the present: "I still remember that day." */
    private val NARRATOR_PRESENT = wordSet(
        "know remember recall believe suppose guess admit understand hope wish doubt bet swear mean think wonder ponder",
    )

    /** Sounds that are often nouns before a verb: "the wolf howls | fill the night". */
    private val SOUNDS = wordSet(
        "roar howl cheer shout scream laugh sigh groan moan whisper clap bark growl hiss crash boom chirp chime rumble cry wail shriek yell snarl",
    )

    /** Words ending in -s that are no plural nouns. */
    private val SINGULAR_S = wordSet(
        """
        news series species means lens physics mathematics politics ethics tactics chaos gas bias canvas atlas
        always perhaps sometimes towards afterwards besides nevertheless thus yes this his its hers ours yours theirs
        whereas unless less various previous serious nervous famous anxious obvious curious furious precious
        """,
    )

    private val IRREGULAR_PLURALS = wordSet("people men women children feet teeth mice geese police cattle folk")

    /** Words that the word list knows as verbs but are hardly ever verbs in a story. */
    private val NOT_VERBS = wordSet("his hers its ours yours theirs this thus yes")

    private val FINAL_STRESS = wordSet(
        """
        admit commit permit submit omit emit transmit remit regret prefer refer confer defer infer deter occur
        recur incur concur control patrol compel expel propel repel excel rebel dispel equip acquit allot abet
        outwit embed unwrap kidnap overlap handicap format befit annul distil instil extol unpin unplug unzip
        """,
    )

    // ---------------------------------------------------------------- word classes

    private val AUX_PRESENT = mapOf(
        "is" to "was", "are" to "were", "am" to "was", "has" to "had", "have" to "had", "does" to "did",
        "do" to "did", "can" to "could", "cannot" to "could not", "will" to "would",
        "isn't" to "wasn't", "aren't" to "weren't", "hasn't" to "hadn't", "haven't" to "hadn't",
        "doesn't" to "didn't", "don't" to "didn't", "can't" to "couldn't", "won't" to "wouldn't",
    )

    private val AUX_PAST = wordSet("was were had did could wasn't weren't hadn't didn't couldn't")

    private val MODALS = wordSet("would should might must may shall wouldn't shouldn't mustn't mightn't needn't ought")

    /** Changed after any subject, even one that was not found: "The man at the door is ...". */
    private val LOOSE_AUX = mapOf(
        "is" to "was", "are" to "were", "am" to "was", "isn't" to "wasn't", "aren't" to "weren't",
        "has" to "had", "hasn't" to "hadn't",
    )

    /** "Here is", "what is", "how is": rather questions and dialogue-like. */
    private val LOOSE_AUX_NOT_AFTER = wordSet("here what how why where who when which whom whose this these those")

    private val SAID_WORDS = wordSet("said rumored rumoured believed known told reported thought")

    private val LIE_DOWN = wordSet(
        """
        down on in there back motionless still flat face beside under across asleep dead unconscious awake quietly
        silently upon against near on
        """,
    )

    private val NOMINATIVE = wordSet("he she it they we i you")

    private val CONTRACTED_SUBJECTS = wordSet("he she it they we i you that there")

    private val SINGULAR_CONTRACTED = wordSet("he she it that there")

    private val NUMBERS = wordSet("one two three four five six seven eight nine ten first second third last other same")

    private val INDEFINITE = wordSet(
        "everyone everybody someone somebody anyone anybody nobody everything something anything nothing",
    )

    private val OBJECT_PRONOUNS = wordSet(
        "him her them me us it you himself herself itself themselves myself ourselves yourself yourselves",
    )

    private val DETERMINERS = wordSet(
        """
        the a an this that these those his her its their my your our every each another some several many few both
        all no any either neither one two three four five six seven eight nine ten dozens hundreds thousands
        countless numerous most
        """,
    )

    private val PLURAL_DETERMINERS = wordSet(
        "these those several many few both two three four five six seven eight nine ten dozens hundreds thousands countless numerous",
    )

    /** "Every cultivator knows", "All humans are": general statements. */
    private val GENERIC_DETERMINERS = wordSet("every all any most")

    private val QUANTIFIERS = wordSet(
        """
        one each either neither none both all some most many few several two three four five six seven eight nine ten
        dozens hundreds thousands tens millions
        """,
    )

    private val SINGULAR_QUANTIFIERS = wordSet("one each either neither none")

    private val STRONG_DETERMINERS = wordSet(
        "the a an his her their its my your our this these those every each another some several no",
    )

    private val PARTICLES = wordSet("up down out off away back aside apart forward forwards backward backwards together")

    private val NP_PREPOSITIONS = wordSet("of in on at from with behind beside near under above inside outside beneath around")

    private val PREPOSITIONS = wordSet(
        """
        about above across after against along among around at before behind below beneath beside between beyond
        by down during for from in inside into near of off on onto out outside over past through throughout to
        toward towards under underneath until up upon with within without
        """,
    )

    private val ADVERBS = wordSet(
        """
        also still just only even then now already always never often sometimes usually suddenly finally
        immediately soon later once again too merely simply really actually certainly clearly obviously naturally
        apparently probably almost nearly barely hardly instinctively gradually eventually slowly quickly quietly
        silently slightly gently softly calmly coldly faintly instantly abruptly rather quite somehow indeed
        nonetheless nevertheless meanwhile thus therefore hence instead not yet however moreover furthermore
        besides anyway perhaps maybe
        """,
    )

    /** Words that can stand between a subject and its verb: "they all nod", "he himself is". */
    private val INTENSIFIERS = wordSet("himself herself itself themselves ourselves myself alone both all each too")

    private val LY_NOT_ADVERBS = wordSet(
        """
        family belly jelly holy ugly silly early likely lonely lovely friendly deadly elderly orderly costly curly
        burly surly chilly hilly jolly wily oily july italy assembly anomaly monopoly bully ally rally tally sully
        reply apply supply rely comply imply multiply fly ply
        """,
    )

    private val SENTENCE_ADVERBS = wordSet(
        """
        then suddenly soon finally now meanwhile immediately instantly afterwards later still again slowly quickly
        gradually eventually abruptly also thus therefore hence instead otherwise next first
        """,
    )

    private val CLAUSE_OPENERS = wordSet(
        """
        and but or nor so yet then because although though while whereas if unless once since as when whenever
        where wherever until till before after that now
        """,
    )

    /** Words after which a joined verb belongs to another subject. */
    private val CLAUSE_BREAKERS = wordSet(
        "who which that when while because as if though although since after before until where whether unless so whom whose",
    )

    private val CLAUSE_PUNCTUATION = setOf(",", ";", "—", "–", "-", "(", "\"", "“", "”", "*", "…")

    private val END_MARKS = setOf(".", "!", "?", "…")

    private val ABBREVIATIONS = wordSet("mr mrs ms dr st jr sr prof gen lt col capt sgt vs etc no vol ch")

    private val FUNCTION_WORDS: Set<String> = DETERMINERS + PREPOSITIONS + ADVERBS + CLAUSE_OPENERS + wordSet(
        """
        i me my mine myself we us our ours ourselves you your yours yourself yourselves he him his himself she her
        hers herself it its itself they them their theirs themselves who whom whose which what whatever how why
        here there not no yes oh ah hmm huh wow alas ding boom bang well like than whether
        is are am was were be been being has have had do does did can could will would shall should may might must
        chapter
        """,
    )

    private val FIRST_PERSON = wordSet("me my mine myself we us our ours ourselves let's")

    private val FIRST_PERSON_CONTRACTION = Regex("(i|we)'(m|ve|ll|d|re)")

    private val SECOND_PERSON = wordSet("you your yours yourself yourselves")

    private val SECOND_PERSON_CONTRACTION = Regex("you'(re|ve|ll|d)")

    /** Thinking: "This is bad, he thought." "He thinks it is fine." */
    private val THOUGHT_WORDS = wordSet(
        "think thinks thought thinking wonder wonders wondered wondering ponder ponders pondered pondering mused muses musing",
    )

    private val THOUGHT_PHRASES = listOf(
        "to himself", "to herself", "to themselves", "to myself", "to ourselves", "to yourself", "in his heart",
        "in her heart", "in their hearts", "in my heart", "in his mind", "in her mind", "in their minds", "in my mind",
        "inwardly", "mentally", "internally", "inner voice", "his heart said", "her heart said", "told himself",
        "told herself", "told themselves", "told myself", "reminded himself", "reminded herself",
    )

    /**
     * A short reaction of the narrator, said in the present even in a past-tense story:
     * "I see.", "Ah, I get it now.", "I guess so." ("I saw." would change its meaning.)
     */
    private fun isReaction(words: List<String>): Boolean {
        val rest = words.dropWhile { it in REACTION_LEAD }.joinToString(" ")
        return REACTION.matches(rest)
    }

    private val REACTION_LEAD = wordSet("ah aah oh ohh hmm hm um uh well right okay ok yes yeah no so huh")

    private val REACTION = Regex(
        "i (?:see|get it|get that|understand|know|guess|suppose|agree|wonder|bet|mean|think so|hope so|believe so|doubt it|admit it)" +
            "(?: now| so| then| that| it| though| already)?",
    )

    /** Fixed phrases in the present: "as the saying goes", "who knows". */
    private val SET_PHRASES = listOf(
        "the saying goes", "as they say", "as follows", "goes without saying", "so to speak", "that is to say",
        "who knows", "heaven knows", "god knows", "lord knows", "as it were", "come what may", "be that as it may",
        "needless to say", "it is said", "it is rumored", "it is rumoured", "it is believed", "it is known",
        // The narrator's own comments: "Doesn't matter which game it is, ... is common sense."
        "doesn't matter", "does not matter", "doesnt matter", "don't care", "common sense", "goes to show",
        "no matter which", "no matter what game",
    )

    /** Notes from the author or translator, chapter headings. */
    private val NOTE_START = Regex(
        "^\\s*\\(?\\s*(?:a/n\\b|an:|a\\.n\\.|t/n\\b|tn:|tl:|tl note|t/l\\b|translator|author'?s? note|editor|ed:|pr:|" +
            "proofread|notes?:|p\\.s\\.|ps:|thanks for|thank you for|please (?:support|read|consider|rate|vote|comment|share|check|visit|leave)|" +
            "support (?:me|us|the)|patreon|discord|ko-fi|join (?:our|my|the)|check out|sponsored|bonus chapter|" +
            "previous chapter|next chapter|chapter\\s+\\d|ch\\.\\s*\\d|volume\\s+\\d|vol\\.\\s*\\d|episode\\s+\\d|" +
            "prologue\\b|epilogue\\b|side story|afterword|foreword)",
        RegexOption.IGNORE_CASE,
    )

    /** Game system messages without brackets: "Ding! The host has ...". */
    private val SYSTEM_START = Regex(
        "^\\s*(?:ding\\b|dong\\b|beep\\b|system\\s*[:!]|congratulations|warning\\s*[:!]|notice\\s*[:!]|quest\\b|mission\\s*[:!]|reward\\s*[:!]|level up)",
        RegexOption.IGNORE_CASE,
    )
}
