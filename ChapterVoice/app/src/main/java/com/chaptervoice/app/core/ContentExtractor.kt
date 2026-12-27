package com.chaptervoice.app.core

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/**
 * Pulls the readable chapter text out of a web page.
 *
 * Strategy:
 * 1. Strip obvious non-content (scripts, navigation, ads, comments...).
 * 2. Try selectors that common web novel sites use for the chapter body.
 * 3. Otherwise score every element by how much paragraph text it directly holds
 *    and pick the best one.
 */
object ContentExtractor {

    /** Selectors used by many web novel sites, tried in order. */
    private val KNOWN_SELECTORS = listOf(
        "#chapter-content", "#chr-content", "#chapter-container", "#chaptercontent",
        "#chapterContent", ".chapter-content", ".chapter-c", ".chr-c", ".chapter__content",
        ".reading-content", ".text-left", "#novel-content", ".novel-content",
        ".entry-content", "#content", ".content", "article",
    )

    private const val MIN_KNOWN_SELECTOR_CHARS = 400

    private val JUNK_SELECTORS = listOf(
        "script", "style", "noscript", "iframe", "svg", "canvas", "form", "button", "select",
        "input", "textarea", "nav", "header", "footer", "aside", "ins", "template",
        "[class*=comment]", "[id*=comment]", "[class*=advert]", "[id*=advert]",
        ".ad", ".ads", ".adsbygoogle", "[id^=ad-]", "[class^=ad-]",
        "[class*=share]", "[class*=social]", "[class*=breadcrumb]", "[style*=display:none]",
        "[style*=display: none]", "[hidden]", "[aria-hidden=true]",
    )

    private val BLOCK_TAGS = setOf(
        "p", "div", "br", "h1", "h2", "h3", "h4", "h5", "h6", "li", "blockquote",
        "section", "article", "tr", "pre", "hr", "dd", "dt",
    )

    /** Short lines that are site chrome rather than story text. */
    private const val NAV_SEPARATORS = "[\\s«»<>←→|/]*"
    private val JUNK_LINE = Regex(
        "^(?:$NAV_SEPARATORS(?:previous|prev|next|nästa|föregående|index|table of contents|" +
            "chapter list|report|bookmark|上一章|下一章|目录|返回)(?: chapter| page| kapitel| sida)?)+" +
            "$NAV_SEPARATORS$",
        RegexOption.IGNORE_CASE,
    )

    /** Short lines that are site boilerplate (share boxes, ad labels...). */
    private val JUNK_PHRASE = Regex(
        "^(share (this|to|with)( your)? (friends?|chapter|novel|story|book)|share this|" +
            "advertisements?|sponsored( content)?|annons|" +
            "report (this )?(chapter|error|problem)|" +
            "(please )?(rate|review|vote for) (this|the) (novel|story|book|chapter)|" +
            "tap the screen to use advanced tools.*|use arrow keys.*to (go|navigate).*)[.!:]*$",
        RegexOption.IGNORE_CASE,
    )

    /** Links that only exist in "share on social media" boxes. */
    private const val SHARE_LINKS =
        "a[href*=facebook.com/sharer], a[href*=facebook.com/dialog], a[href*=twitter.com/intent], " +
            "a[href*=x.com/intent], a[href*=x.com/share], a[href*=reddit.com/submit], a[href*=wa.me/], " +
            "a[href^=whatsapp:], a[href^=fb-messenger:], a[href*=pinterest.com/pin/create], " +
            "a[href*=t.me/share], a[href*=telegram.me/share], a[href*=tumblr.com/share]"

    private const val SHARE_BOX_MAX_CHARS = 120

    /**
     * Site-specific fixes. On a matching site, the first element whose own text matches
     * [cutFrom] marks the end of the chapter: it and everything after it is dropped.
     */
    private data class SiteRule(val host: String, val cutFrom: Regex)

    private val SITE_RULES = listOf(
        // Ends each chapter with a share box followed by two more paragraphs of site text.
        SiteRule("novelphoenix.com", Regex("^share to your friends$", RegexOption.IGNORE_CASE)),
    )

    /** [title] is the chapter heading ("Chapter 3: ..."), or empty if none was found. */
    data class Extracted(val title: String, val paragraphs: List<String>)

    fun extract(original: Document): Extracted {
        val doc = original.clone()
        val headingOnPage = findHeading(doc)

        val body = doc.body() ?: return Extracted(headingOnPage.orEmpty(), emptyList())
        applySiteRules(body, doc.location())
        removeShareBoxes(body)
        JUNK_SELECTORS.forEach { selector -> runCatching { body.select(selector).remove() } }

        val container = findByKnownSelector(body) ?: findByScore(body) ?: body
        val lines = toParagraphs(container).filterNot { isJunkLine(it) }
        // Many sites put the chapter heading as the first line of the text instead.
        val title = headingOnPage
            ?: lines.take(HEADING_SCAN_LINES).firstOrNull { looksLikeChapterHeading(it) }
            ?: ""
        // Credits first: the repeated title often comes after them ("Translator: X", "=====", "< Title >").
        val paragraphs = dropCredits(lines).let { dropLeadingTitle(it, title) }.let { stripGluedHead(it, title) }
            // A "=====" line left at the start once the credits above it are gone.
            .dropWhile { line -> line.none { it.isLetterOrDigit() } }

        return Extracted(title, paragraphs)
    }

    private fun applySiteRules(body: Element, url: String) {
        val host = runCatching { java.net.URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        for (rule in SITE_RULES) {
            if (host != rule.host && !host.endsWith("." + rule.host)) continue
            val marker = body.allElements.firstOrNull { rule.cutFrom.matches(it.ownText().trim()) } ?: continue
            removeFrom(marker, body)
        }
    }

    /** Removes [start] and every node after it in document order, up to [root]. */
    private fun removeFrom(start: Element, root: Element) {
        var node: Node = start
        while (node !== root) {
            val parent = node.parent() ?: break
            // Drop everything after this node on its level, then move up one level.
            while (true) {
                val next = node.nextSibling() ?: break
                next.remove()
            }
            node = parent
        }
        start.remove()
    }

    /**
     * Removes "share to your friends" boxes: the largest ancestor of a share link that
     * still holds only a little text (the heading plus button labels).
     */
    private fun removeShareBoxes(body: Element) {
        for (link in body.select(SHARE_LINKS)) {
            if (link.parent() == null) continue // already removed with an earlier box
            var box: Element = link
            var parent = link.parent()
            while (parent != null && parent !== body && parent.text().length <= SHARE_BOX_MAX_CHARS) {
                box = parent
                parent = parent.parent()
            }
            box.remove()
        }
    }

    /**
     * "Chapter 3: ...", "Ch. 12", "Episode 5", "Prologue", "第三章", "12. Title".
     * Used to tell the chapter heading apart from the book's name, which many sites
     * show in the first <h1>.
     */
    private val CHAPTER_HEADING = Regex(
        "^(?:(?:chapter|chap|ch|episode|ep|prologue|epilogue|interlude|side story|afterword|kapitel|" +
            "capítulo|capitulo|chapitre|глава)(?![\\p{L}])" +
            "|第\\s*[0-9一二三四五六七八九十百千零〇两]+\\s*[章话話回节節]" +
            "|\\d{1,5}\\s*[.:：\\-–—]\\s*\\S)",
        RegexOption.IGNORE_CASE,
    )
    private const val HEADING_MAX_LENGTH = 150
    private const val HEADING_SCAN_LINES = 3

    private fun looksLikeChapterHeading(text: String): Boolean =
        text.length <= HEADING_MAX_LENGTH && CHAPTER_HEADING.containsMatchIn(text.trim())

    private const val CHAPTER_TITLE_CLASSES = ".chapter-title, .chr-title, #chapter-title, .chapter__title, .chapter-name"

    /** The chapter heading on the page, or null (then the first lines of the text are checked). */
    private fun findHeading(doc: Document): String? {
        val candidates = doc.select("$CHAPTER_TITLE_CLASSES, h1, h2, h3, h4")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
        candidates.firstOrNull { looksLikeChapterHeading(it) }?.let { return it }
        // An element the site itself calls the chapter title, even without "Chapter N".
        return doc.select(CHAPTER_TITLE_CLASSES).map { it.text().trim() }
            .firstOrNull { it.isNotEmpty() && it.length <= HEADING_MAX_LENGTH }
    }

    private fun findByKnownSelector(body: Element): Element? {
        for (selector in KNOWN_SELECTORS) {
            val match = body.select(selector)
                .maxByOrNull { it.text().length }
                ?: continue
            if (match.text().length >= MIN_KNOWN_SELECTOR_CHARS && linkDensity(match) < 0.3) {
                return match
            }
        }
        return null
    }

    /**
     * Scores each element by the text held directly in it (its own text nodes and
     * direct `<p>` children). Story text usually sits in one container as a long run
     * of siblings, so the element with the most such text wins.
     */
    private fun findByScore(body: Element): Element? {
        var best: Element? = null
        var bestScore = 0.0
        for (element in body.allElements) {
            var chars = 0
            for (child in element.childNodes()) {
                when {
                    child is TextNode -> chars += child.text().trim().length
                    child is Element && child.normalName() == "p" -> chars += child.text().length
                }
            }
            if (chars == 0) continue
            val score = chars * (1.0 - linkDensity(element))
            if (score > bestScore) {
                bestScore = score
                best = element
            }
        }
        return best
    }

    private fun linkDensity(element: Element): Double {
        val total = element.text().length
        if (total == 0) return 1.0
        val linkChars = element.select("a").sumOf { it.text().length }
        return linkChars.toDouble() / total
    }

    /** Walks the container and splits its text on block elements and `<br>`. */
    private fun toParagraphs(container: Element): List<String> {
        val lines = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            val text = current.toString().replace(SPACES, " ").trim()
            if (text.isNotEmpty()) lines += text
            current.setLength(0)
        }

        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                when {
                    node is TextNode -> if (!insideLink(node)) current.append(node.wholeText)
                    node is Element && node.normalName() in BLOCK_TAGS -> flush()
                }
            }

            override fun tail(node: Node, depth: Int) {
                if (node is Element && node.normalName() in BLOCK_TAGS) flush()
            }
        }, container)
        flush()
        return lines
    }

    private fun insideLink(node: Node): Boolean {
        var parent = node.parent()
        while (parent != null) {
            if (parent is Element && parent.normalName() == "a") return true
            parent = parent.parent()
        }
        return false
    }

    private fun isJunkLine(line: String): Boolean =
        line.length <= 60 && (JUNK_LINE.matches(line) || JUNK_PHRASE.matches(line))

    /**
     * Translator/editor credits ("Translator: X Editor: Y", "TL: X", "Translated by X").
     * Only checked near the start and end of the chapter, where sites put them, so a
     * story line that happens to start with "Editor:" in the middle is kept.
     */
    private val CREDIT_LINE = Regex(
        "^[\\s\\[(【]*(?:" +
            // A role label followed by a colon or dash: "Translator: X", "TL - X", "编辑：X".
            "(?:translators?|translation|editors?|proofreaders?|proofreading|tl|tlc|tl check|ed|pr|qc|" +
            "raw provider|raws|cleaner|typesetter|翻译|翻譯|校对|校對|编辑|編輯)\\s*[:：\\-–—]" +
            // Or "Translated by X", "Edited by X".
            "|(?:translated|edited|proofread|translations?)\\s+by\\s" +
            // Or a longer role ending in one of these: "Editor Notes/Quality Checker: X",
            // "Murim Term Consultant: X", "Second Editor - X".
            "|[\\p{L}/&' ]{0,40}?(?:translators?|editors?|editor notes|proofreaders?|checkers?|consultants?|" +
            "typesetters?|cleaners?|redrawers?|tlc|qc)\\s*[:：\\-–—])",
        RegexOption.IGNORE_CASE,
    )
    private const val CREDIT_SCAN_START = 6
    private const val CREDIT_SCAN_END = 4
    private const val CREDIT_MAX_LENGTH = 160

    /** A lone number such as a comment counter next to the title ("6", "12 comments"). */
    private val COUNTER_LINE = Regex("^[\\d.,]{1,7}( (comments?|kommentarer|views?|likes?))?$", RegexOption.IGNORE_CASE)

    private fun dropCredits(paragraphs: List<String>): List<String> =
        paragraphs.filterIndexed { index, line ->
            val nearEdge = index < CREDIT_SCAN_START || index >= paragraphs.size - CREDIT_SCAN_END
            val junk = (line.length <= CREDIT_MAX_LENGTH && CREDIT_LINE.containsMatchIn(line)) ||
                COUNTER_LINE.matches(line.trim())
            !(nearEdge && junk)
        }

    /** A title with only its letters and digits: "< Chapter 25: You've >" -> "chapter25youve". */
    private fun titleKey(text: String) = text.lowercase().filter { it.isLetterOrDigit() }

    private fun dropLeadingTitle(paragraphs: List<String>, title: String): List<String> {
        if (title.isBlank()) return paragraphs
        // Also written differently: "< Chapter 25: The Place >" for "Chapter 25 : The Place".
        val wanted = titleKey(title)
        // The first few lines with words in them (a "=====" line in between does not count).
        val firstLines = paragraphs.withIndex().filter { (_, line) -> line.any { it.isLetterOrDigit() } }.take(HEADING_SCAN_LINES)
        val index = firstLines.firstOrNull { (_, line) ->
            line.equals(title, ignoreCase = true) || (wanted.length >= 6 && titleKey(line) == wanted)
        }?.index ?: -1
        return if (index < 0) paragraphs else paragraphs.filterIndexed { i, _ -> i != index }
    }

    // ------------------------------------------------------------ glued head

    /** Any run of spaces, including no-break and zero-width ones ("\u00A0", "\u200B"). */
    private val SPACES = Regex("[\\s\\p{Z}\\u200B-\\u200D\\uFEFF]+")

    private const val GLUED_SCAN = 3
    private const val SEP = "\\s*[:：.\\-–—|]?\\s*"

    /** "Chapter 12 - 3 " or "12: " in front of a chapter's name. */
    private const val NUMBERS = "(?:(?:(?:chapter|chap|ch|episode|ep)\\.?\\s*)?\\d+$SEP)*"
    private val NUMBER_PREFIX = Regex("^$NUMBERS", RegexOption.IGNORE_CASE)

    /** A credit at the start of a line, before the story goes on in the same line. */
    private val CREDIT_LABEL = Regex(
        "^(?:(?:translators?|editors?|proofreaders?|tl|ed|pr|tlc)\\s*[:：\\-–—]|(?:edited|translated) by\\s)\\s*",
        RegexOption.IGNORE_CASE,
    )

    /** Capitalised words that start a sentence rather than continue a name. */
    private val SENTENCE_STARTERS = setOf(
        "a", "an", "the", "at", "in", "on", "as", "after", "before", "when", "while", "suddenly", "meanwhile",
        "he", "she", "it", "they", "we", "i", "you", "his", "her", "their", "this", "that", "these", "those",
        "there", "here", "but", "and", "so", "then", "now", "what", "why", "how", "who", "where", "chapter",
        "translator", "translators", "editor", "editors", "proofreader", "tl", "ed", "pr",
    )

    /**
     * The first lines of some sites hold the chapter's name (sometimes twice) and the
     * credits glued to the first sentence: "1: Reincarnated as a Dragon 1: Reincarnated as
     * a Dragon Editor: Atlas Studios At night, Yang Jian was reading a novel."
     * Strips those from the start of the first lines and keeps the story.
     */
    internal fun stripGluedHead(paragraphs: List<String>, title: String): List<String> {
        val name = NUMBER_PREFIX.replace(title.trim(), "").trim().trimEnd(':', '.', '-', '–', '—').trim()
        val result = paragraphs.toMutableList()
        val titleWords = headingWords(title)
        for (i in 0 until minOf(GLUED_SCAN, result.size)) {
            var line = result[i].replace(SPACES, " ").trim()
            // The heading on its own line, numbered differently: "Chapter 218: Chapter 182-each
            // with their own plans" for "Chapter 218 - 182-each with their own plans".
            if (titleWords.isNotEmpty() && headingWords(line) == titleWords) {
                result[i] = ""
                continue
            }
            var changed = true
            while (changed) {
                val before = line
                if (name.length >= 3) line = stripName(line, name)
                line = stripFuzzyTitle(line, titleWords)
                line = stripRepeatedHeading(line)
                line = stripCredit(line)
                changed = line != before && line.isNotEmpty()
            }
            result[i] = line
        }
        return result.filter { it.isNotBlank() }
    }

    /** A heading's words without chapter numbers and labels, for comparing headings. */
    private fun headingWords(text: String): List<String> =
        TOKEN.findAll(text.lowercase()).map { it.value }
            .filter { it !in LABELS && !it.all(Char::isDigit) }.toList()

    private val TOKEN = Regex("[\\p{L}\\p{N}]+")
    private val LABELS = setOf("chapter", "chap", "ch", "episode", "ep", "vol", "volume", "book", "part")
    private val LEADING_PUNCT = Regex("^[\\s:：.,;!?！？\\-–—|)\\]】》>~]+")

    /**
     * The chapter's name at the start of a line when it is written a little differently
     * from the heading: other numbers or labels ("Chapter 218: Chapter 182-"), other
     * punctuation or quotes, a word missing or added, or a small typo. The words must come
     * in the heading's order from the very start of the line; only numbers and chapter
     * labels may come before them. Returns the line without it.
     */
    internal fun stripFuzzyTitle(line: String, titleWords: List<String>): String {
        if (titleWords.isEmpty()) return line
        var ti = 0
        var matched = 0
        var misses = 0
        var sawNumber = false
        var end = -1
        for (token in TOKEN.findAll(line)) {
            if (ti >= titleWords.size) break
            val word = token.value.lowercase()
            when {
                word.all(Char::isDigit) || word in LABELS -> {
                    // Numbers and labels before the name, or inside it ("182-each").
                    sawNumber = true
                    if (ti > 0 || matched == 0) end = token.range.last + 1
                }
                similar(word, titleWords[ti]) -> { ti++; matched++; end = token.range.last + 1 }
                // A word of the heading missing from the line.
                misses == 0 && ti + 1 < titleWords.size && similar(word, titleWords[ti + 1]) -> {
                    ti += 2; matched++; misses++; end = token.range.last + 1
                }
                // A word of the line missing from the heading ("the", an extra name).
                misses == 0 && ti > 0 && titleWords.size >= 4 -> misses++
                else -> break
            }
        }
        val complete = ti >= titleWords.size && matched >= titleWords.size - misses
        if (!complete || matched == 0 || end < 0) return line
        // A short name ("The Dragon") may also be how the story starts: only with its number.
        if (titleWords.size <= 2 && !sawNumber) return line
        if (matched < 2 && !sawNumber) return line
        // A closing quote or bracket right after the name belongs to it: "“A Dragon” At night".
        var rest = line.substring(end)
        if (rest.isNotEmpty() && rest.first() in "”’\")】]") rest = rest.drop(1)
        return LEADING_PUNCT.replace(rest, "")
    }

    /** Equal, or nearly: one letter off in longer words (typos, "colour"/"color"). */
    private fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        val shorter = minOf(a.length, b.length)
        if (shorter < 4 || kotlin.math.abs(a.length - b.length) > 2) return false
        val allowed = if (shorter >= 8) 2 else 1
        return editDistance(a, b) <= allowed
    }

    private fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            previous = current
        }
        return previous[b.length]
    }

    private fun stripName(line: String, name: String): String {
        val pattern = Regex("^$NUMBERS" + Regex.escape(name) + "(?![\\p{L}\\p{N}])$SEP", RegexOption.IGNORE_CASE)
        val match = pattern.find(line) ?: return line
        // A short name ("The Dragon") may also be how the story starts: only with its number.
        if (name.length < 15 && match.value.none(Char::isDigit)) return line
        return LEADING_PUNCT.replace(line.substring(match.range.last + 1), "")
    }

    /** The same heading written twice at the start: "Chapter 5: X Chapter 5: X ...". */
    private val REPEATED_HEAD = Regex("^(.{4,90}?)\\s+\\1(?![\\p{L}\\p{N}])\\s*")

    private fun stripRepeatedHeading(line: String): String {
        val match = REPEATED_HEAD.find(line) ?: return line
        val head = match.groupValues[1]
        return if (looksLikeChapterHeading(head) || head.first().isDigit()) line.substring(match.range.last + 1).trimStart() else line
    }

    private fun stripCredit(line: String): String {
        val label = CREDIT_LABEL.find(line) ?: return line
        val words = line.substring(label.range.last + 1).split(' ').filter { it.isNotEmpty() }
        var taken = 0
        for ((i, word) in words.withIndex()) {
            if (taken >= 4) break
            val bare = word.trim(',', '.', ':', ';', '!', '?', '"', '“', '”')
            val nameLike = bare.isNotEmpty() && (bare.first().isUpperCase() || bare.first().isDigit() || bare.contains('_'))
            if (!nameLike || (taken > 0 && bare.lowercase() in SENTENCE_STARTERS)) break
            // "Atlas Studios Hill was …": a capitalised word followed by a small one starts the sentence.
            val nextWord = words.getOrNull(i + 1)
            if (taken > 0 && nextWord != null && nextWord.first().isLowerCase()) break
            taken++
            // A name ends where its word ends a sentence or a clause.
            if (word.endsWith('.') || word.endsWith(',')) break
        }
        if (taken == 0) return line
        val rest = words.drop(taken).joinToString(" ")
        // A line that was only the credit is left empty and dropped.
        return rest
    }
}
