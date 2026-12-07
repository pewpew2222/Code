package com.chaptervoice.app.core

import org.junit.Test
import java.io.File

/**
 * An independent check of the tense fix on oddly written web-novel text: every case must
 * come out as expected. The results are also written to build/odd-text-eval.txt.
 */
class OddTextEval {

    private val dictionary by lazy {
        val assets = File("src/main/assets")
        TextCleaner.Dictionary.load(
            File(assets, "words_en.txt").readLines().asSequence(),
            File(assets, "acronyms_en.txt").readLines().asSequence(),
        )
    }

    private fun fix(paragraphs: List<String>): List<String> = TenseFixer.fix(paragraphs, dictionary::isWord)

    /** A past-tense chapter around the paragraph tested, with the names used mid-sentence. */
    private val before = listOf(
        "The dungeon was quiet when they entered.",
        "He looked around the hall and frowned. The air was cold, and the torches flickered on the walls.",
        "Behind him, Kim Jin drew his sword. He glanced at Seo-yeon, who nodded back.",
        "They had walked for hours. Lee Han-soo complained the whole way, but nobody listened to Lee Han-soo.",
    )
    private val after = listOf(
        "In the end, they reached the gate before nightfall.",
        "Seo-yeon sighed and sat down. The others joined her a moment later.",
    )

    private data class Case(val kind: String, val input: String, val expected: String)

    private fun fixCase(input: String, expected: String) = Case("fix", input, expected)
    private fun keep(input: String) = Case("keep", input, input)

    private val cases = listOf(
        // ---- ordinary slips, oddly written
        fixCase("He looked at her.She smiles.", "He looked at her.She smiled."),
        fixCase("he walks in. she looks up.", "he walked in. she looked up."),
        fixCase("Kwaaang! The wall collapses.", "Kwaaang! The wall collapsed."),
        fixCase("He... he smiles.", "He... he smiled."),
        fixCase("She turns—and freezes.", "She turned—and froze."),
        fixCase("Lee Han-soo nods.", "Lee Han-soo nodded."),
        fixCase("Seo-yeon's eyes widen.", "Seo-yeon's eyes widened."),
        fixCase("Kim Jin's sword glows.", "Kim Jin's sword glowed."),
        fixCase("The goblins charge.", "The goblins charged."),
        fixCase("Everyone stares at him.", "Everyone stared at him."),
        fixCase("Nobody moves.", "Nobody moved."),
        fixCase("Silence falls.", "Silence fell."),
        fixCase("Time passes.", "Time passed."),
        fixCase("He looked at her and smiles.", "He looked at her and smiled."),
        fixCase("He nods, then turns away.", "He nodded, then turned away."),
        fixCase("Smiling, he walks away.", "Smiling, he walked away."),
        fixCase("He doesn't know what to do.", "He didn't know what to do."),
        fixCase("She can't believe it.", "She couldn't believe it."),
        fixCase("There are three of them.", "There were three of them."),
        fixCase("He runs, she follows.", "He ran, she followed."),
        fixCase("His eyes widens.", "His eyes widened."),
        fixCase("They walks to the gate.", "They walked to the gate."),
        fixCase("The HP bar drops to 10%.", "The HP bar dropped to 10%."),
        fixCase("\"Hello,\" she says.", "\"Hello,\" she said."),
        fixCase("「I'm here」 she says.", "「I'm here」 she said."),
        fixCase("It's raining.", "It was raining."),
        fixCase("Now, he is a hunter.", "Now, he was a hunter."),
        fixCase("He thinks for a moment.", "He thought for a moment."),
        fixCase("Seo-yeon  smiles  softly.", "Seo-yeon  smiled  softly."),
        fixCase("The monster roars and charges at them.", "The monster roared and charged at them."),
        fixCase("He grits his teeth and endures.", "He gritted his teeth and endured."),
        fixCase("She sighs. He shrugs. They leave.", "She sighed. He shrugged. They left."),
        fixCase("He sits cross-legged and cultivates.", "He sat cross-legged and cultivated."),
        fixCase("Lee Han-soo meditates and refines his qi.", "Lee Han-soo meditated and refined his qi."),
        fixCase("Seo-yeon channels her mana and teleports behind him.", "Seo-yeon channeled her mana and teleported behind him."),
        fixCase("The beast evolves.", "The beast evolved."),
        fixCase("Kim Jin parries the blow and deflects the next one.", "Kim Jin parried the blow and deflected the next one."),
        // ---- must stay as written
        keep("(TL note: Oppa means older brother.)"),
        keep("Name: Kim Jin | Level: 5 | Class: Barbarian"),
        keep("<Quest: Kill 10 goblins. Reward is 50 gold.>"),
        keep("[Jin: where r u]"),
        keep("He said, \"She walks every day.\""),
        keep("In this world, mana is everything."),
        keep("A/N: Thanks for reading! Please vote and comment."),
        keep("You need to kill the boss first, the guide said."),
        keep("Why does he feel this way?"),
        keep("Damn it, this is bad."),
        keep("The sign read: \"Danger. Keep out.\""),
        keep("Her looks drew attention wherever she went."),
        keep("He wanted to walk away, but he would walk with them."),
        keep("Translator: Nyx    Editor: Rain"),
        keep("Chapter 12: The Gate Opens"),
        keep("***"),
        keep("Status: Poisoned. HP decreases by 1 per second."),
        keep("He knew that fire burns."),
        keep("I see."),
        keep("Ah, I see now."),
        keep("Hmm, I guess so."),
    )

    @Test
    fun report() {
        val lines = mutableListOf<String>()
        var fixOk = 0
        var keepOk = 0
        val fixTotal = cases.count { it.kind == "fix" }
        val keepTotal = cases.count { it.kind == "keep" }
        for (case in cases) {
            val out = fix(before + case.input + after)
            val got = out[before.size]
            val contextChanged = out.take(before.size) != before || out.drop(before.size + 1) != after
            val ok = got == case.expected && !contextChanged
            if (ok) if (case.kind == "fix") fixOk++ else keepOk++
            lines += (if (ok) "OK   " else "MISS ") + case.kind.padEnd(5) + case.input + (if (ok) "" else "   ->   " + got) +
                (if (contextChanged) "   (context changed!)" else "")
        }
        lines += "fix: $fixOk/$fixTotal   keep: $keepOk/$keepTotal"
        File("build/odd-text-eval.txt").writeText(lines.joinToString("\n"))
        println(lines.joinToString("\n"))
        org.junit.Assert.assertEquals(lines.filter { it.startsWith("MISS") }.joinToString("\n"), fixTotal + keepTotal, fixOk + keepOk)
    }
}
