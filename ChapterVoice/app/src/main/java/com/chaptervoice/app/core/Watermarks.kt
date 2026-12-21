package com.chaptervoice.app.core

/**
 * Removes the marks sites put inside the story to tag copied text:
 * "the ◆ Novelight ◆ (Only on Novelight) deputy chief" → "the deputy chief",
 * and sentences like "Read the latest chapters at site.com".
 */
object Watermarks {

    private const val MARKS = "◆◇♦❖★☆✦✧◈♢■□▪"

    /** A short name between two marks: "◆ Novelight ◆". */
    private val BETWEEN_MARKS = Regex("[$MARKS]\\s*([\\p{L}\\p{N}][\\p{L}\\p{N} .'’_-]{0,30}?)\\s*[$MARKS]")

    /** "(Only on Novelight)", "[Read at site.com]", "(exclusive to X)". */
    private val ONLY_ON = Regex(
        "\\s*[(\\[]\\s*(?:only|exclusively|exclusive|read(?: it)?|available|first published|originally published|translated|hosted)" +
            "\\s+(?:on|at|to|by)\\s+[^()\\[\\]]{2,40}[)\\]]",
        RegexOption.IGNORE_CASE,
    )

    /** A web address or a site's name. */
    private val SITE = Regex(
        "\\b[\\p{L}\\p{N}-]+\\.(?:com|net|org|io|co|me|xyz|site|online|info|cc|tv)\\b|novel\\w*|\\blight\\s*novel|translations?\\b|\\bscans?\\b|\\btl\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Part of a sentence: anything but its end ("site.com" has a dot inside, not an end). */
    private const val IN = "(?:[^.!?…]|[.!?](?=\\w))"

    /** A sentence that only sends the reader to a site, or says the text was taken. */
    private val SITE_SENTENCE = Regex(
        "(?i)(?:^|(?<=[.!?…]\\s))$IN*?(?:" +
            "\\b(?:read|find|enjoy|continue reading|support)\\b$IN{0,50}\\b(?:at|on)\\b|" +
            "\\b(?:visit|go to)\\b|" +
            "\\b(?:stolen|pirated|taken|copied) from\\b|" +
            "\\bif you(?:'re| are) (?:reading|not reading) this\\b|" +
            "\\b(?:source|original) (?:of this (?:chapter|content)|site|website)\\b" +
            ")$IN*[.!?…]+\\s*",
    )

    /**
     * Names of novel sites that tag text with their name, besides the ones whose names
     * the [SITE] pattern already knows (with "novel" or a web address in them).
     */
    private val KNOWN_SITES = listOf(
        "novelight", "wuxiaworld", "webnovel", "royalroad", "scribblehub", "novelupdates", "lightnovelworld", "lightnovelpub",
        "novelbin", "novelfull", "readnovelfull", "boxnovel", "mtlnovel", "novelfire", "freewebnovel", "novelhall", "noveldex",
        "wtrlab", "fenrirealm", "fenrirrealm", "relibrary", "asianovel", "chrysanthemumgarden", "skythewood", "volarenovels",
        "gravitytales", "foxaholic", "zinnovel", "readlightnovel", "novelpia", "lnreader", "wattpad", "inkitt", "ranobes",
        "fanmtl", "novelarrow", "novelbuddy", "novelnext", "novellunar", "novelphoenix", "novgo", "empirenovel", "akknovel",
        "wetriedtls", "shanghaifantasy", "dreamytranslations", "mattreadingtranslations", "azurechronicles", "curspe",
    )

    /** One word, maybe with hyphens or dots: "Novelight", "WTR-LAB", "novelight.com". */
    private val SITE_TOKEN = Regex("(?<![\\p{L}\\p{N}])[\\p{L}\\p{N}]+(?:[-.][\\p{L}\\p{N}]+)*(?![\\p{L}\\p{N}])")

    /** A name spelled out letter by letter: "N O V E L I G H T", "n.o.v.e.l.i.g.h.t". */
    private val SPACED_TOKEN = Regex("(?<![\\p{L}\\p{N}])[\\p{L}\\p{N}](?:[ ._*·-]{1,2}[\\p{L}\\p{N}]){3,}(?![\\p{L}\\p{N}])")

    private fun spacedName(spelled: String, known: Set<String>): Boolean {
        val letters = spelled.lowercase().filter { it.isLetterOrDigit() }
        return letters.length >= 5 && (letters in known || letters.removeSuffix("com").removeSuffix("net").removeSuffix("org") in known)
    }

    /** What a removed name leaves behind: "( )", "[ ]", "◆ ◆". */
    private val EMPTY_LEFTOVER = Regex("[(\\[]\\s*[)\\]]|[$MARKS]\\s*[$MARKS]")

    /** "Novel Light", "WTR-LAB", "site.com" → "novellight", "wtrlab", "site". */
    private fun squeeze(name: String) = name.lowercase().substringBeforeLast('.').filter { it.isLetterOrDigit() }

    /**
     * [paragraphs] without sites' marks. [sites] are further site names or addresses to
     * know, e.g. the site of the chapter itself and the sites in the app.
     */
    fun strip(paragraphs: List<String>, sites: Collection<String> = emptyList()): List<String> {
        val known = (KNOWN_SITES + sites.map { squeeze(it.removePrefix("www.")) }).filter { it.length >= 4 }.toSet()
        // A name between marks that comes back, or that names a site, is the site's mark.
        val names = paragraphs.flatMap { p -> BETWEEN_MARKS.findAll(p).map { it.groupValues[1].trim().lowercase() } }
        val repeated = names.groupingBy { it }.eachCount().filterValues { it >= 2 }.keys
        return paragraphs.map { p -> clean(p, repeated, known) }.filter { it.isNotBlank() }
    }

    /** Whether [text] names a site: a web address, a "novel…" name, or a known site. */
    private fun namesSite(text: String, known: Set<String>): Boolean {
        if (SITE.containsMatchIn(text)) return true
        val words = Regex("[\\p{L}\\p{N}]+(?:[-. ][\\p{L}\\p{N}]+){0,2}").findAll(text).map { squeeze(it.value) }
        return words.any { w -> w in known } || squeeze(text) in known
    }

    private fun clean(paragraph: String, repeated: Set<String>, known: Set<String>): String {
        var text = BETWEEN_MARKS.replace(paragraph) { m ->
            val name = m.groupValues[1].trim()
            if (name.lowercase() in repeated || namesSite(name, known) || ONLY_ON.containsMatchIn(paragraph.substring(m.range.last + 1))) " " else m.value
        }
        text = ONLY_ON.replace(text, " ")
        text = SITE_SENTENCE.replace(text) { m -> if (namesSite(m.value, known) && !hasDialogue(m.value)) "" else m.value }
        // A site's own name is never a word of the story: it goes wherever it stands,
        // with the marks or brackets it leaves empty.
        val withoutSpaced = SPACED_TOKEN.replace(text) { m -> if (spacedName(m.value, known)) " " else m.value }
        val withoutNames = SITE_TOKEN.replace(withoutSpaced) { m -> if (squeeze(m.value).let { it.length >= 5 && it in known }) " " else m.value }
        if (withoutNames != text) text = EMPTY_LEFTOVER.replace(withoutNames, " ")
        if (text == paragraph) return paragraph
        return text.replace(Regex("[ \\t]{2,}"), " ").replace(Regex(" +([,.;:!?…])"), "$1").trim()
    }

    private fun hasDialogue(text: String) = text.any { it == '"' || it == '“' || it == '”' || it == '「' }
}
