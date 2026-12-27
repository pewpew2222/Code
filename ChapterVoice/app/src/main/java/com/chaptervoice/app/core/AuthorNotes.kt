package com.chaptervoice.app.core

/**
 * Notes from the translator, editor or author that sites put into chapters: "Editor's
 * Notes:" sections, "A/N: ..." paragraphs, "(T/N: ...)" asides and "Thanks to X for
 * commissioning the chapter!". They are left out when reading aloud.
 */
object AuthorNotes {

    private const val WHO = "(?:editor|translator|author|proofreader|tl|t/l|tn|t/n|an|a/n|ed|pr)"

    /** "Editor's Notes:", "Translator's note", "TL Notes:", "Notes:" on a line of its own. */
    private val HEADER = Regex(
        "^\\s*[\\[(]?\\s*(?:$WHO(?:'s|s'|s)?\\s*notes?|notes?)\\s*[:：]?\\s*[\\])]?\\s*[:：]?\\s*$",
        RegexOption.IGNORE_CASE,
    )

    /** A paragraph that is a note: "A/N: Thanks for reading", "Translator's note - ...", "TL: ...". */
    private val NOTE_PARAGRAPH = Regex(
        "^\\s*[\\[(]?\\s*(?:(?:editor|translator|author|proofreader)(?:'s|s'|s)?\\s*notes?|tl\\s*notes?|a/n|t/n|e/n)\\s*[:：\\-–—]\\s*\\S",
        RegexOption.IGNORE_CASE,
    )

    /** Short codes only in capitals and with a colon, so "An arrow—" or "Ed: ..." in a story stay. */
    private val CODE_PARAGRAPH = Regex("^\\s*[\\[(]?\\s*(?:AN|TN|TL|ED|PR|EN)\\s*[:：]\\s*\\S")

    /** Thanks to sponsors and calls to support the site. */
    private val THANKS = Regex(
        "^\\s*(?:(?:special\\s+)?thanks?(?: you)?(?: so much)? to .{1,60}? for (?:commission|sponsor|support|donat|the (?:ko-?fi|coffee|donation)|reading)|" +
            "thanks? (?:you )?(?:so much )?for (?:reading|your support|the support)|" +
            "(?:this )?chapter (?:was |is )?(?:sponsored|commissioned) by|commissioned by|sponsored by|" +
            "(?:please )?(?:support|join) (?:us|me|our|the) (?:on|at|in) (?:patreon|ko-?fi|discord)|" +
            "check out (?:my|our) (?:patreon|ko-?fi|discord))",
        RegexOption.IGNORE_CASE,
    )

    /** Asides inside a paragraph: "(T/N: Oppa means older brother)", "[TL note: ...]", "(EN: Good old times)". */
    private val ASIDE = Regex(
        "\\s*[(\\[]\\s*(?:t/n|tn|tl|t/l|tl note|translator'?s? notes?|a/n|an|author'?s? notes?|editor'?s? notes?|e/n|en|ed|ed note|editor|p/n|pr|pr note|proofreader'?s? note|note|notes|n/t)\\s*[:：\\-–—][^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )

    /** The most paragraphs a notes heading takes with it. */
    private const val MAX_NOTE_PARAGRAPHS = 5

    private val SCENE_BREAK = Regex("^\\s*(?:[*~=#◇◆○●•·_\\-–—]\\s*){3,}$")
    private val DIALOGUE = Regex("^\\s*[\"“「『]")

    /** After a note, the story is clearly back: a scene break or a line of dialogue. */
    private fun storyGoesOn(paragraph: String) = SCENE_BREAK.matches(paragraph) || DIALOGUE.containsMatchIn(paragraph)

    /** A line that only separates parts: "***", "---", "<", "~~~". */
    private val SEPARATOR = Regex("^\\s*[<>＜＞〈〉《》⟨⟩*~=#◇◆○●•·_\\-–—]+\\s*$")

    /**
     * A separator the site put in front of the note's first line instead of on a line of
     * its own: "< No, the project isn't continuing." An angle bracket followed by a
     * space (not "<Quest: ...>", which is a game window), or a row of three or more
     * stars, dashes and the like.
     */
    private val LEADING_SEPARATOR = Regex("^\\s*(?:[<＜〈《⟨](?![^>＞〉》⟩]*[>＞〉》⟩])|[*~=#◇◆○●•·_\\-–—]{3,})\\s+(\\S.*)$")

    /** Words that only a note about the translation or the site uses. */
    private val META = Regex(
        "ko-?fi|patreon|discord|subscriber|advanced? chapters?|the project|this project|translat|\\braws?\\b|\\bmtl\\b|" +
            "hiatus|release schedule|releases?\\b|bonus chapter|donat|support (?:me|us)|chapters? (?:a|per) (?:day|week)",
        RegexOption.IGNORE_CASE,
    )

    /** Words only a note about the site or translation uses; one of them must be in an unmarked note. */
    private val STRONG_META = Regex(
        "ko-?fi|patreon|discord|subscribers?\\b|advanced? chapters?|\\braws\\b|\\bmtl\\b|hiatus|release schedule|donat",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A note at the very end without a separator (sites often drop the "<" or "***"):
     * paragraphs about the translation, maybe with a short sign-off after them ("Sorry
     * if some of you got your hopes up."). Walking back from the end, at most two short
     * sign-offs, then paragraphs that each talk about the site or translation; one of
     * them must clearly do so (Ko-fi, Patreon, subscribers, raws, ...).
     */
    private fun dropUnmarkedNote(paragraphs: List<String>): List<String> {
        var i = paragraphs.size - 1
        var signOffs = 0
        while (i >= 0 && signOffs < 2 && !META.containsMatchIn(paragraphs[i]) && paragraphs[i].length <= 80 &&
            !DIALOGUE.containsMatchIn(paragraphs[i])
        ) {
            i--
            signOffs++
        }
        var notes = 0
        var strong = false
        while (i >= paragraphs.size / 2 && notes < MAX_NOTE_PARAGRAPHS && META.containsMatchIn(paragraphs[i]) &&
            !DIALOGUE.containsMatchIn(paragraphs[i])
        ) {
            strong = strong || STRONG_META.containsMatchIn(paragraphs[i])
            i--
            notes++
        }
        return if (notes > 0 && strong) paragraphs.take(i + 1) else paragraphs
    }

    /**
     * A note after the last separator of the chapter: "<" or "***", then a few short
     * paragraphs about the translation ("This was the advanced chapter for the Ko-fi
     * subscribers."). Taken out with its separator.
     */
    private fun dropTrailingNote(paragraphs: List<String>): List<String> {
        val from = (paragraphs.size - 1 downTo maxOf(paragraphs.size - 1 - MAX_NOTE_PARAGRAPHS, paragraphs.size / 2))
            .firstOrNull { SEPARATOR.matches(paragraphs[it]) || LEADING_SEPARATOR.matches(paragraphs[it]) }
            ?: return dropUnmarkedNote(paragraphs)
        val leading = LEADING_SEPARATOR.find(paragraphs[from])?.groupValues?.get(1)
        val note = listOfNotNull(leading) + paragraphs.drop(from + 1)
        if (note.isEmpty() || note.any { DIALOGUE.containsMatchIn(it) } || !META.containsMatchIn(note.joinToString(" "))) return paragraphs
        return paragraphs.take(from)
    }

    // ------------------------------------------------------------ footnotes

    /** A footnote mark: "[1]", "[12]", "[*]", "[*2]", "[note 3]", "[n1]", "[TN1]". */
    private const val MARK = "\\[\\s*(?:\\d{1,3}|\\*{1,3}\\d{0,3}|(?:note|n|tn|tl|en|an|fn)\\s*\\.?\\s*\\d{1,3})\\s*\\]"

    /** A mark in the text (with the space before it), or superscript numbers after a word: "word¹". */
    private val INLINE_MARK = Regex("\\s?$MARK|(?<=[\\p{L}\\p{N}.,!?;:’'\"”)])[¹²³⁴⁵⁶⁷⁸⁹⁰]+", RegexOption.IGNORE_CASE)

    /** A footnote's own paragraph: "[1] Oppa means older brother.", "[1]: ...", "¹ ...", "1) ..." at the bottom. */
    private val FOOTNOTE = Regex("^\\s*(?:$MARK|[¹²³⁴⁵⁶⁷⁸⁹⁰]+)\\s*[:：.\\-–—]?\\s*", RegexOption.IGNORE_CASE)
    /** A note numbered without brackets: "1 : Lol, he ate everything", "2: Agreed." */
    private val BARE_NUMBER = Regex("^\\s*(\\d{1,3})\\s*[:：∶꞉﹕]\\s*\\p{L}")

    /** No-break, thin and zero-width spaces as plain ones, so "1:\u00A0Text" is seen as "1: Text". */
    private val ODD_SPACE = Regex("[\\p{Z}\\u200B-\\u200D\\uFEFF]")
    private fun plain(text: String) = ODD_SPACE.replace(text, " ")

    /** A plain number after a sentence: "…popularity...” 1", "…was no exception. 3 He left." */
    private val BARE_MARK = Regex("(?<=[.!?…”\"’'])[\\s\\u00A0]+(\\d{1,3})(?=[\\s\\u00A0]+[\\p{Lu}“\"‘']|[\\s\\u00A0]*$)")

    private val MARK_ONLY = Regex("^\\s*(?:$MARK\\s*)+$", RegexOption.IGNORE_CASE)

    /**
     * Footnotes: the marks in the text ("Oppa[1]") and the notes they point to, which
     * sites put at the bottom ("[1] Oppa means older brother"). A paragraph starting
     * with a mark goes when the same mark is in the text, or when it is in the last part
     * of the chapter.
     */
    private fun dropFootnotes(paragraphs: List<String>): List<String> {
        val marked = paragraphs.flatMap { p ->
            INLINE_MARK.findAll(p).filter { it.range.first > 0 }.map { key(it.value) }.toList()
        }.toSet()
        val bottom = paragraphs.size / 2
        val starts = paragraphs.map { p -> FOOTNOTE.find(plain(p))?.value?.takeIf { it.isNotBlank() } }
        val bare = bareNumberedNotes(paragraphs, starts)
        // The numbers that have a note, so a plain "1" after a sentence can be its mark.
        val noted = bare.mapNotNull { BARE_NUMBER.find(plain(paragraphs[it]))?.groupValues?.get(1) }.toSet()
        return paragraphs.withIndex().mapNotNull { (i, p) ->
            val start = starts[i]
            if (i in bare) return@mapNotNull null
            // A list of notes ("[2] : …", "[3] : …") is footnotes wherever it is.
            val inList = starts.getOrNull(i - 1) != null || starts.getOrNull(i + 1) != null
            when {
                MARK_ONLY.matches(plain(p)) -> null
                start != null && (i >= bottom || inList || key(start) in marked) -> null
                else -> INLINE_MARK.replace(p, "")
                    .let { text -> if (noted.isEmpty()) text else BARE_MARK.replace(text) { m -> if (m.groupValues[1] in noted) "" else m.value } }
                    .takeIf { it.isNotBlank() }
            }
        }
    }

    /**
     * Notes numbered without brackets ("1 : …", "2 : …") in the second half of the chapter:
     * a run of them numbered 1, 2, 3…, or the ones the chapter ends with. A single "3: …"
     * in the story is left alone.
     */
    private fun bareNumberedNotes(paragraphs: List<String>, starts: List<String?>): Set<Int> {
        val numbers = paragraphs.map { p -> BARE_NUMBER.find(plain(p))?.groupValues?.get(1)?.toInt() }
        val found = mutableSetOf<Int>()
        var i = paragraphs.size / 2
        while (i < paragraphs.size) {
            if (numbers[i] == null) { i++; continue }
            var end = i
            while (end + 1 < paragraphs.size && numbers[end + 1] == numbers[end]!! + 1) end++
            // Only notes after it: more numbered notes, "[1]:" stubs or lines without words.
            val atEnd = (end + 1 until paragraphs.size).all { j ->
                numbers[j] != null || starts[j] != null || paragraphs[j].none { it.isLetter() }
            }
            if (end > i || atEnd) (i..end).forEach { found += it }
            i = end + 1
        }
        return found
    }

    /** "[ 1 ]", " [1]:" and "¹" all name note 1. */
    private fun key(mark: String): String = mark.lowercase().filter { it.isLetterOrDigit() || it == '*' }
        .map { c -> SUPERSCRIPT.indexOf(c).let { if (it >= 0) '0' + it else c } }.joinToString("")
    private const val SUPERSCRIPT = "⁰¹²³⁴⁵⁶⁷⁸⁹"

    fun strip(paragraphs: List<String>): List<String> = stripNotes(dropFootnotes(paragraphs))

    private fun stripNotes(paragraphs: List<String>): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < paragraphs.size) {
            val p = paragraphs[i]
            when {
                HEADER.matches(p) -> {
                    // Near the start only the heading itself goes. Near the end the note under
                    // it goes too: at most MAX_NOTE_PARAGRAPHS, and never past the point where
                    // the story clearly goes on (a scene break or a line of dialogue).
                    i++
                    if (i >= paragraphs.size / 2) {
                        var taken = 0
                        while (i < paragraphs.size && taken < MAX_NOTE_PARAGRAPHS && !storyGoesOn(paragraphs[i])) {
                            i++
                            taken++
                        }
                    }
                    continue
                }
                NOTE_PARAGRAPH.containsMatchIn(p) || CODE_PARAGRAPH.containsMatchIn(p) -> Unit
                p.length < 300 && THANKS.containsMatchIn(p) -> Unit
                else -> ASIDE.replace(p, "").takeIf { it.isNotBlank() }?.let { result += it }
            }
            i++
        }
        return dropTrailingNote(result)
    }
}
