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

    fun strip(paragraphs: List<String>): List<String> {
        // A name between marks that comes back, or that names a site, is the site's mark.
        val names = paragraphs.flatMap { p -> BETWEEN_MARKS.findAll(p).map { it.groupValues[1].trim().lowercase() } }
        val repeated = names.groupingBy { it }.eachCount().filterValues { it >= 2 }.keys
        return paragraphs.map { p -> clean(p, repeated) }.filter { it.isNotBlank() }
    }

    private fun clean(paragraph: String, repeated: Set<String>): String {
        var text = BETWEEN_MARKS.replace(paragraph) { m ->
            val name = m.groupValues[1].trim()
            if (name.lowercase() in repeated || SITE.containsMatchIn(name) || ONLY_ON.containsMatchIn(paragraph.substring(m.range.last + 1))) " " else m.value
        }
        text = ONLY_ON.replace(text, " ")
        text = SITE_SENTENCE.replace(text) { m -> if (SITE.containsMatchIn(m.value) && !hasDialogue(m.value)) "" else m.value }
        if (text == paragraph) return paragraph
        return text.replace(Regex("[ \\t]{2,}"), " ").replace(Regex(" +([,.;:!?…])"), "$1").trim()
    }

    private fun hasDialogue(text: String) = text.any { it == '"' || it == '“' || it == '”' || it == '「' }
}
