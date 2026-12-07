package com.chaptervoice.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TenseFixerTest {
    /** [paragraphs] read after ten paragraphs told in the past, as in a real chapter. */
    private fun fix(vararg paragraphs: String, words: Boolean = true): List<String> =
        TenseFixer.fix(PAST + paragraphs, if (words) IS_WORD else null).drop(PAST.size)

    private fun fixed(text: String, words: Boolean = true): String = fix(text, words = words).single()

    private fun chapter(paragraphs: List<String>, words: Boolean = true) = TenseFixer.fix(paragraphs, if (words) IS_WORD else null)

    @Test
    fun slipsInPastNarrationArePutInThePast() {
        assertEquals("He looked at her. She smiled.", fixed("He looked at her. She smiles."))
        assertEquals("He walked to the door and opened it.", fixed("He walks to the door and opens it."))
        assertEquals("The old man nodded slowly. His eyes widened.", fixed("The old man nods slowly. His eyes widen."))
        assertEquals("Lin Feng's expression turned cold.", fixed("Lin Feng's expression turns cold."))
        assertEquals("There was a long silence. Everyone was stunned.", fixed("There is a long silence. Everyone is stunned."))
        assertEquals("One of them nodded. The leader of the bandits laughed.", fixed("One of them nods. The leader of the bandits laughs."))
        assertEquals("Blood dripped from his chin. Silence fell over the hall.", fixed("Blood drips from his chin. Silence falls over the hall."))
        assertEquals("The man who stood at the gate was his father.", fixed("The man who stands at the gate is his father."))
        assertEquals("He knew that the sword was fake.", fixed("He knew that the sword is fake."))
    }

    @Test
    fun regularPastsAreSpelledRight() {
        assertEquals(
            "He tried, stopped, smiled, carried it and panicked. She admitted it and nodded.",
            fixed("He tries, stops, smiles, carries it and panics. She admits it and nods."),
        )
        // Without the word list the built-in verbs are still spelled right.
        assertEquals("He tried, stopped and panicked.", fixed("He tries, stops and panics.", words = false))
    }

    @Test
    fun irregularVerbsAndVerbsThatDependOnWhatFollows() {
        assertEquals("His heart sank. She bit her lip. He took a deep breath.", fixed("His heart sinks. She bites her lip. He takes a deep breath."))
        assertEquals("He lay down on the bed. He lied to her.", fixed("He lies down on the bed. He lies to her."))
        assertEquals("Her eyes teared up. The girl tore up the letter.", fixed("Her eyes tear up. The girl tears up the letter."))
        assertEquals("He set the cup down and put the sword away.", fixed("He sets the cup down and puts the sword away."))
    }

    @Test
    fun auxiliariesModalsAndContractions() {
        assertEquals("He didn't know. She had never seen it. They were surrounded.", fixed("He doesn't know. She has never seen it. They are surrounded."))
        assertEquals("He couldn't move. He would never forgive them. He could not stay.", fixed("He can't move. He will never forgive them. He cannot stay."))
        assertEquals("It was a trap. He was tired. They were here.", fixed("It's a trap. He's tired. They're here."))
        assertEquals("He'd been waiting. They'd already left. He'd be back soon.", fixed("He's been waiting. They've already left. He'll be back soon."))
        assertEquals("Only then did he realize the truth.", fixed("Only then does he realize the truth."))
        // "will" and "can" as nouns, and "It's" for "its".
        assertEquals("His iron will was unbreakable. It's eyes glowed red.", fixed("His iron will was unbreakable. It's eyes glowed red."))
    }

    @Test
    fun joinedVerbsFollowTheFirst() {
        assertEquals("He grabbed the sword, turned around, and left the room.", fixed("He grabs the sword, turns around, and leaves the room."))
        assertEquals("Kim Dokja shrugged and walked on.", fixed("Kim Dokja shrugs and walks on."))
        assertEquals("They looked at each other and laughed.", fixed("They look at each other and laugh."))
        // A verb after "will" or "to" joined with "and" is one more infinitive.
        assertEquals("They would kill him and take the treasure.", fixed("They will kill him and take the treasure."))
        assertEquals("They wanted to leave and find the exit.", fixed("They want to leave and find the exit."))
        // "and" between nouns.
        assertEquals("He bought swords and shields.", fixed("He bought swords and shields."))
        assertEquals("She nodded, and tears streamed down her face.", fixed("She nods, and tears stream down her face."))
    }

    @Test
    fun wordsThatMayBeNounsStay() {
        for (text in listOf(
            "He admired her looks.", "They went on long walks.", "Long walks on the beach were his favorite.",
            "The city walls were tall.", "The guard dogs barked.", "The palace guards at the gate were tired.",
            "The stone steps to the temple were steep.", "The sword blows rained down on him.",
        )) {
            assertEquals(text, fixed(text))
        }
        assertEquals("Her looks were stunning.", fixed("Her looks are stunning."))
        assertEquals("The dragon roars echoed through the valley.", fixed("The dragon roars echo through the valley."))
    }

    @Test
    fun infinitivesAndVerbsAfterModalsStay() {
        assertEquals("He wanted to walk.", fixed("He wanted to walk."))
        assertEquals("He would walk away. He watched the soldiers march past.", fixed("He will walk away. He watched the soldiers march past."))
        assertEquals("He let her go. They hit the ground.", fixed("He let her go. They hit the ground."))
    }

    @Test
    fun dialogueBracketsThoughtsAndQuestionsStay() {
        for (text in listOf(
            "\"He is here,\" she said.", "[Skill is activated]", "(T/N: Dantian is the energy center.)",
            "This is bad, he thought.", "'This is bad,' he thought.", "*This is bad.*", "He thinks it is fine.",
            "He wonders if she is safe.", "Who is he?", "Damn it! I am in trouble.", "You are late, he wanted to say.",
            "This guy is too arrogant!", "Haha, this is great!", "Ding! The host has obtained a new skill.",
            "He picked up the letter. It read: Meet me at midnight.",
        )) {
            assertEquals(text, fixed(text))
        }
        assertEquals("\"Let's go,\" he said.", fixed("\"Let's go,\" he says."))
    }

    @Test
    fun generalFactsStay() {
        for (text in listOf(
            "Water is wet.", "Spirit stones are the currency of the cultivation world.", "Cultivators seek the Dao.",
            "Every cultivator knows this rule.", "In this world, the strong are respected.",
            "As the saying goes, the early bird catches the worm.",
        )) {
            assertEquals(text, fixed(text))
        }
    }

    @Test
    fun chaptersNotClearlyToldInThePastStay() {
        val present = listOf(
            "She walks into the room and looks around. The windows are open.",
            "The man at the desk does not look up. He writes something in a notebook.",
            "\"Sit,\" he says. She sits. He finally looks at her.",
            "Years ago, he trained her. He taught her everything she knew. Now he wants her help.",
        )
        assertEquals(present, chapter(present))
        assertTrue(TenseFixer.narration(present, IS_WORD).first < 0.5)
        // Too few verbs to tell.
        assertEquals(listOf("He smiled. She laughs."), chapter(listOf("He smiled. She laughs.")))
        // Dialogue in single quotation marks: left alone, as by the contraction rule.
        val single = listOf("'I'm going,' he said. He walks to the door.", "'Wait,' she called. He stops.", "He turned. She looked at him.")
        assertEquals(single, chapter(single))
    }

    @Test
    fun storiesToldByIAreFixedButUnquotedIInThirdPersonStays() {
        val first = listOf(
            "I still remember that day. I looked at the screen. The message was still there.",
            "I sigh. My heart was pounding. I stood up and walked to the window.",
            "Outside, people were screaming. I swallowed. Someone called my name.",
            "I grab her hand and pulled her behind the counter. We hide there and waited.",
        )
        assertEquals(
            listOf(
                // The narrator's comment in the present stays.
                "I still remember that day. I looked at the screen. The message was still there.",
                "I sighed. My heart was pounding. I stood up and walked to the window.",
                "Outside, people were screaming. I swallowed. Someone called my name.",
                "I grabbed her hand and pulled her behind the counter. We hid there and waited.",
            ),
            chapter(first),
        )
        assertTrue(TenseFixer.narration(first, IS_WORD).second)
        // In a story told in the third person, "I" is unquoted speech or thought.
        assertEquals("I must hurry, he told himself. I am in trouble.", fixed("I must hurry, he told himself. I am in trouble."))
    }

    @Test
    fun notesAndHeadingsStay() {
        val heading = "Chapter 12: The Dragon Awakens Is Here"
        val note = "A/N: Thanks for reading! The next chapter comes out tomorrow."
        val out = chapter(listOf(heading) + PAST + listOf("He smiles.", note))
        assertEquals(listOf(heading) + PAST + listOf("He smiled.", note), out)
        assertEquals("The Hero Returns", fixed("The Hero Returns"))
    }

    @Test
    fun oddlyWrittenTextInAKoreanNovel() {
        // A name with a hyphen, owning something.
        assertEquals("Seo-yeon's eyes widened.", inParty("Seo-yeon's eyes widen."))
        assertEquals("Seo-yeon's been waiting for an hour. Let's go.", inParty("Seo-yeon's been waiting for an hour. Let's go."))
        // A plural subject with a verb in -s, a slip in the source; joined verbs follow it.
        assertEquals("His eyes widened.", inParty("His eyes widens."))
        assertEquals("They walked to the gate and opened it.", inParty("They walks to the gate and opens it."))
        // Thinking as an act is narration; a thought is not.
        assertEquals("He thought for a moment.", inParty("He thinks for a moment."))
        assertEquals("He thought it over and nodded.", inParty("He thinks it over and nods."))
        assertEquals("This is bad, he thinks. He thinks that she is lying.", inParty("This is bad, he thinks. He thinks that she is lying."))
        // A joined verb ending the clause after a body part; nouns joined after other plural nouns stay.
        assertEquals("He gritted his teeth and endured.", inParty("He grits his teeth and endures."))
        assertEquals("He gathered his weapons and supplies.", inParty("He gathers his weapons and supplies."))
        assertEquals("He ignored her hugs and kisses.", inParty("He ignores her hugs and kisses."))
        // A game window or chat line is read as written, to the end of its paragraph.
        for (text in listOf(
            "Status: Poisoned. HP decreases by 1 per second.", "Kim Jin: where r u", "Skill Name: Fireball. The fire burns everything.",
        )) {
            assertEquals(text, inParty(text))
        }
        assertEquals("He opened the window. Status: Poisoned. HP decreases by 1 per second.", inParty("He opens the window. Status: Poisoned. HP decreases by 1 per second."))
    }

    /** [text] read in a short chapter told in the past, with hyphenated names used mid-sentence. */
    private fun inParty(text: String): String {
        val before = listOf(
            "The cave was silent when the party arrived.",
            "Park Min-ho raised his torch and looked around. Water dripped from the ceiling, and the walls glittered faintly.",
            "Next to him, Kim Jin checked his bow. He nodded at Seo-yeon, who drew her dagger.",
            "They had fought three battles that day. Lee Han-soo was limping, but he did not complain.",
        )
        val after = listOf("By the time they rested, the torches had burned low.", "Seo-yeon leaned against the wall and closed her eyes.")
        val out = TenseFixer.fix(before + text + after, IS_WORD)
        assertEquals(before + after, out.take(before.size) + out.takeLast(after.size))
        return out[before.size]
    }

    @Test
    fun apostrophesAndCapitalsAreKept() {
        assertEquals("He’d been there. It was late. She didn’t care.", fixed("He’s been there. It’s late. She doesn’t care."))
        assertEquals("SHE SMILED. He smiled.", fixed("SHE SMILES. He smiles."))
        assertEquals("Suddenly, he stood up.", fixed("Suddenly, he stands up."))
    }

    @Test
    fun contractedResultsAreSpelledOutByTheContractionRuleAfterwards() {
        val tensed = fix("He's been waiting. She can't move. He doesn't care.")
        assertEquals(listOf("He'd been waiting. She couldn't move. He didn't care."), tensed)
        assertEquals(listOf("He had been waiting. She could not move. He did not care."), Contractions.expandOutsideQuotes(tensed))
        // The reader's order: apostrophes first, so "doesnt" is known as "doesn't" and becomes "didn't".
        val raw = Contractions.fixMissingApostrophes("He doesnt care. She cant move.")
        val read = Contractions.expandOutsideQuotes(fix(raw))
        assertEquals(listOf("He did not care. She could not move."), read)
    }

    @Test
    fun evaluationSet() {
        for (words in listOf(true, false)) {
            var right = 0
            var wrong = 0
            var missed = 0
            for (case in CASES) {
                val out = if (case.inPastChapter) fix(*case.input.toTypedArray(), words = words) else chapter(case.input, words)
                for (k in case.input.indices) {
                    val score = score(case.input[k], case.expected[k], out[k])
                    right += score[0]
                    wrong += score[1]
                    missed += score[2]
                }
            }
            val precision = right.toDouble() / (right + wrong)
            val recall = right.toDouble() / (right + missed)
            println(
                "TenseFixer, ${CASES.size} cases, word list ${if (words) "on" else "off"}: $right right changes, $wrong wrong, " +
                    "$missed missed; precision %.3f, recall %.3f".format(precision, recall),
            )
            // No more wrong changes or misses than when the set was last measured.
            assertTrue("$wrong wrong changes, precision $precision", wrong <= 2)
            assertTrue("$missed missed, recall $recall", missed <= if (words) 1 else 4)
        }
    }

    @Test
    fun aLongChapterIsQuick() {
        val text = (PAST + listOf("He smiles and walks away. The old man nods. \"Wait,\" she says. [Quest updated]")).joinToString(" ")
        val chapter = List(60) { text } // about 9000 words
        val start = System.nanoTime()
        val out = TenseFixer.fix(chapter, IS_WORD)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue(out.first().endsWith("He smiled and walked away. The old man nodded. \"Wait,\" she said. [Quest updated]"))
        assertTrue("took $ms ms", ms < 3000)
    }

    /** Right, wrong and missed changes, word by word (or by groups of words when their number changes). */
    private fun score(input: String, expected: String, actual: String): IntArray {
        val a = input.split(" ")
        val e = expected.split(" ")
        val o = actual.split(" ")
        val result = IntArray(3)
        if (a.size == e.size && a.size == o.size) {
            for (k in a.indices) {
                when {
                    o[k] != a[k] && o[k] == e[k] -> result[0]++
                    o[k] != a[k] -> {
                        result[1]++
                        if (e[k] != a[k]) result[2]++
                    }
                    e[k] != a[k] -> result[2]++
                }
            }
            return result
        }
        val want = changes(a, e)
        val got = changes(a, o)
        result[0] = got.count { it in want }
        result[1] = got.count { it !in want }
        result[2] = want.count { it !in got }
        return result
    }

    /** The groups of words replaced from [a] to [b]: (first word, how many, new words). */
    private fun changes(a: List<String>, b: List<String>): Set<Triple<Int, Int, List<String>>> {
        val common = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) {
            for (j in b.indices.reversed()) {
                common[i][j] = if (a[i] == b[j]) common[i + 1][j + 1] + 1 else maxOf(common[i + 1][j], common[i][j + 1])
            }
        }
        val out = HashSet<Triple<Int, Int, List<String>>>()
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            if (i < a.size && j < b.size && a[i] == b[j]) {
                i++
                j++
                continue
            }
            val si = i
            val sj = j
            while ((i < a.size || j < b.size) && !(i < a.size && j < b.size && a[i] == b[j])) {
                if (j < b.size && (i == a.size || common[i][j + 1] >= common[i + 1][j])) j++ else i++
            }
            out += Triple(si, i - si, b.subList(sj, j))
        }
        return out
    }

    private class Case(val input: List<String>, val expected: List<String>, val inPastChapter: Boolean)

    companion object {
        private val WORDS: Set<String> by lazy {
            val file = listOf("src/main/assets/words_en.txt", "app/src/main/assets/words_en.txt").map(::File).first { it.exists() }
            file.readLines().filterNot { it.startsWith("#") || it.isBlank() }.map { it.trim() }.toHashSet()
        }
        private val IS_WORD: (String) -> Boolean = { it in WORDS }

        private val PAST = listOf(
            "Lin Feng walked into the courtyard. The morning air was cold, and the disciples had already gathered.",
            "He looked around. Nobody spoke. The elder stood at the front of the hall, his hands behind his back.",
            "\"You are late,\" the elder said. Lin Feng bowed and apologized. He took his place in the last row.",
            "The training began. Lin Feng closed his eyes and circulated his qi. Time passed slowly.",
            "When he opened his eyes again, the sun had risen above the mountains. He stood up and stretched.",
            "Wang Hu walked over and slapped his shoulder. \"You were in deep meditation,\" he said. Lin Feng smiled.",
            "They left the hall together. The path down the mountain was narrow, and they walked in silence.",
            "At the foot of the mountain, they saw a crowd. Someone shouted his name. Lin Feng frowned and stopped.",
            "A young man in white pushed through the crowd. He looked at Lin Feng with open contempt.",
            "Lin Feng ignored him. He turned and continued down the path, and Wang Hu hurried after him.",
        )

        private fun slip(text: String, expected: String) = Case(listOf(text), listOf(expected), inPastChapter = true)

        private fun keep(text: String) = Case(listOf(text), listOf(text), inPastChapter = true)

        private fun chapter(paragraphs: List<String>, expected: List<String> = paragraphs) = Case(paragraphs, expected, inPastChapter = false)

        /** Realistic slips from machine-translated novels, and text that must stay as written. */
        private val CASES = listOf(
        // Slips that should be fixed (each read after ten paragraphs told in the past).
        slip("She smiles.", "She smiled."),
        slip("He walks to the door and opens it.", "He walked to the door and opened it."),
        slip("Lin Feng's expression turns cold.", "Lin Feng's expression turned cold."),
        slip("The old man nods slowly.", "The old man nodded slowly."),
        slip("Her eyes widen.", "Her eyes widened."),
        slip("He slowly raises his sword.", "He slowly raised his sword."),
        slip("There is a long silence.", "There was a long silence."),
        slip("Everyone is stunned.", "Everyone was stunned."),
        slip("He doesn't know what to do.", "He didn't know what to do."),
        slip("She has never seen such a thing.", "She had never seen such a thing."),
        slip("They are surrounded.", "They were surrounded."),
        slip("It's a trap.", "It was a trap."),
        slip("\"Let's go,\" he says.", "\"Let's go,\" he said."),
        slip("He tries to stand but stops.", "He tried to stand but stopped."),
        slip("She panics and carries the child outside.", "She panicked and carried the child outside."),
        slip("The crowd falls silent.", "The crowd fell silent."),
        slip("He can't move.", "He couldn't move."),
        slip("He will never forgive them.", "He would never forgive them."),
        slip("His heart sinks.", "His heart sank."),
        slip("He grabs the sword, turns around, and leaves the room.", "He grabbed the sword, turned around, and left the room."),
        slip("When he opens his eyes, he sees a white ceiling.", "When he opened his eyes, he saw a white ceiling."),
        slip("Blood drips from his chin.", "Blood dripped from his chin."),
        slip("They don't move.", "They didn't move."),
        slip("The man who stands at the gate is his father.", "The man who stood at the gate was his father."),
        slip("Several figures appear.", "Several figures appeared."),
        slip("He is about to leave when the door opens.", "He was about to leave when the door opened."),
        slip("Elder Zhang frowns and looks away.", "Elder Zhang frowned and looked away."),
        slip("He nods, then turns to leave.", "He nodded, then turned to leave."),
        slip("It has been three days.", "It had been three days."),
        slip("His sword skills improve rapidly.", "His sword skills improved rapidly."),
        slip("Her eyes tear up.", "Her eyes teared up."),
        slip("He lies down on the bed.", "He lay down on the bed."),
        slip("The battle cries echo through the valley.", "The battle cries echoed through the valley."),
        slip("One of them nods.", "One of them nodded."),
        slip("Inside, a girl sits on the bed and reads a book.", "Inside, a girl sat on the bed and read a book."),
        slip("\"I don't know,\" Kim Dokja replies, and turns away.", "\"I don't know,\" Kim Dokja replied, and turned away."),
        slip("The beast lets out a roar and charges at him.", "The beast let out a roar and charged at him."),
        slip("He doesn't say anything, but his fist tightens.", "He didn't say anything, but his fist tightened."),
        slip("There's nothing he can do.", "There was nothing he could do."),
        slip("He knew that the sword is fake.", "He knew that the sword was fake."),
        slip("The ground shakes violently.", "The ground shook violently."),
        slip("The wind blows. The leaves rustle.", "The wind blew. The leaves rustled."),
        slip("He opens his mouth, but no words come out.", "He opened his mouth, but no words came out."),
        slip("The girl tears up the letter.", "The girl tore up the letter."),
        slip("Kim Dokja shrugs and walks on.", "Kim Dokja shrugged and walked on."),
        slip("She nods, and tears stream down her face.", "She nodded, and tears streamed down her face."),
        slip("One by one, the disciples step through.", "One by one, the disciples stepped through."),
        slip("Night falls, and the stars come out.", "Night fell, and the stars came out."),
        slip("The man walks into a room filled with smoke.", "The man walked into a room filled with smoke."),
        slip("The Lin Family guards rush forward.", "The Lin Family guards rushed forward."),
        slip("None of them dares to move.", "None of them dared to move."),
        slip("A few people laugh.", "A few people laughed."),
        slip("He wants to say something, but stops.", "He wanted to say something, but stopped."),
        slip("Only then does he realize the truth.", "Only then did he realize the truth."),
        slip("It is not until midnight that he returns.", "It was not until midnight that he returned."),
        slip("Three days pass in the blink of an eye.", "Three days passed in the blink of an eye."),
        slip("He has no idea what she means.", "He had no idea what she meant."),
        slip("The two of them look at each other and laugh.", "The two of them looked at each other and laughed."),
        slip("Everyone's gaze falls on Lin Feng.", "Everyone's gaze fell on Lin Feng."),
        slip("All the disciples bow.", "All the disciples bowed."),
        slip("The guards, however, do not move.", "The guards, however, did not move."),
        slip("Lin Feng and Wang Hu look at each other.", "Lin Feng and Wang Hu looked at each other."),
        slip("The door slams shut behind him.", "The door slammed shut behind him."),
        slip("Little does he know, this is only the beginning.", "Little did he know, this was only the beginning."),
        slip("If he loses, he will die.", "If he lost, he would die."),
        slip("He sets the cup down and admits defeat.", "He set the cup down and admitted defeat."),
        slip("Her looks are stunning.", "Her looks were stunning."),
        slip("The sect master's voice echoes through the hall.", "The sect master's voice echoed through the hall."),
        slip("The young master's face turns red, then pale.", "The young master's face turned red, then pale."),
        slip("Lin Feng snorts coldly.", "Lin Feng snorted coldly."),
        slip("He stands up. His legs are weak.", "He stood up. His legs were weak."),
        slip("The pill dissolves in his mouth, and a warm current spreads through his body.", "The pill dissolved in his mouth, and a warm current spread through his body."),
        slip("Neither of them speaks.", "Neither of them spoke."),
        slip("The man flies backwards and crashes into the wall.", "The man flew backwards and crashed into the wall."),
        slip("Lin Feng doesn't answer. Instead, he takes out a pill and swallows it.", "Lin Feng didn't answer. Instead, he took out a pill and swallowed it."),
        slip("The dragon's roar shakes the heavens.", "The dragon's roar shook the heavens."),
        slip("Countless people gather around the stage.", "Countless people gathered around the stage."),
        slip("Dozens of disciples rush out.", "Dozens of disciples rushed out."),
        slip("None of the disciples dare to speak.", "None of the disciples dared to speak."),
        slip("Doubt creeps into his mind.", "Doubt crept into his mind."),
        slip("The wolves howl in the night.", "The wolves howled in the night."),
        slip("His words make everyone fall silent.", "His words made everyone fall silent."),
        slip("He hands her the box. She opens it.", "He handed her the box. She opened it."),
        slip("The man lets go of the rope.", "The man let go of the rope."),
        slip("Lin Feng helps carry the box.", "Lin Feng helped carry the box."),
        slip("The prisoner breaks free.", "The prisoner broke free."),
        slip("The dragon roars echo through the valley.", "The dragon roars echoed through the valley."),
        slip("They walk to the door and open it.", "They walked to the door and opened it."),
        slip("They will kill him and take the treasure.", "They would kill him and take the treasure."),
        slip("They want to leave and find the exit.", "They wanted to leave and find the exit."),
        slip("They make him kneel and beg.", "They made him kneel and beg."),
        slip("The door is locked. He knocks twice.", "The door was locked. He knocked twice."),
        slip("She is wearing a white dress.", "She was wearing a white dress."),
        slip("The black-robed man sneers.", "The black-robed man sneered."),
        slip("Seeing this scene, the crowd gasps.", "Seeing this scene, the crowd gasped."),
        slip("What he sees shocks him.", "What he saw shocked him."),
        slip("The guards stationed at the gate watch him.", "The guards stationed at the gate watched him."),
        slip("Lin Feng's eyes, which are usually calm, flash with anger.", "Lin Feng's eyes, which were usually calm, flashed with anger."),
        // Known misses: a thought word keeps the whole sentence as written; a subject cut off by a
        // participle phrase is not found.
        slip("The more he thinks about it, the angrier he gets.", "The more he thought about it, the angrier he got."),
        slip("The book, titled The Way of the Sword, is on the table.", "The book, titled The Way of the Sword, was on the table."),
        // Must stay as written (each read after ten paragraphs told in the past).
        keep("Water is wet."),
        keep("Spirit stones are the currency of the cultivation world."),
        keep("In the Tianyuan Continent, martial artists are divided into nine realms."),
        keep("Cultivators seek the Dao."),
        keep("Every cultivator knows this rule."),
        keep("This is bad, he thought."),
        keep("He thinks it is fine."),
        keep("He wonders if she is safe."),
        keep("I must hurry, he told himself."),
        keep("Damn it! I am in trouble."),
        keep("This guy is too arrogant!"),
        keep("Haha, this is great!"),
        keep("Who is he?"),
        keep("You are late, he wanted to say."),
        keep("He watched the soldiers march past."),
        keep("He let her go."),
        keep("He wanted to walk."),
        keep("He admired her looks."),
        keep("They went on long walks."),
        keep("Long walks on the beach were his favorite."),
        keep("Her long walks on the beach made her happy."),
        keep("The stone steps to the temple were steep."),
        keep("The city walls were tall."),
        keep("The guard dogs barked."),
        keep("The palace guards at the gate were tired."),
        keep("The sword blows rained down on him."),
        keep("The battle cries from the valley grew louder."),
        keep("He bought swords and shields."),
        keep("His iron will was unbreakable."),
        keep("[Skill is activated]"),
        keep("\"He is here,\" she said."),
        keep("'This is bad,' he thought."),
        keep("*This is bad.*"),
        keep("(T/N: Dantian is the energy center.)"),
        keep("Ding! The host has obtained a new skill."),
        keep("Host, please choose a reward."),
        keep("As the saying goes, the early bird catches the worm."),
        keep("That is, he had no choice."),
        keep("It's eyes glowed red."),
        keep("His hands free, he grabbed the rope."),
        keep("He picked up the book. The Hero Returns was its title."),
        keep("Chapter 12: The Dragon Awakens"),
        keep("Name: Lin Feng"),
        keep("They hit the ground."),
        keep("The two men shut the door."),
        keep("He knew that the earth revolves around the sun."),
        keep("In this world, the strong are respected."),
        // Known wrong changes: general facts whose subject looks like any other noun phrase.
        keep("The sun rises in the east."),
        keep("A cultivator's strength is determined by his realm."),
        // Whole chapters: stories told in the present and a chapter with dialogue in single quotation
        // marks stay; chapters told in the past (also by "I") are fixed.
        chapter(
            listOf(
                "I wake up to the sound of rain. My phone shows six in the morning. I groan and roll over.",
                "Yesterday was a disaster. I failed the exam, and Mom yelled at me for an hour. I don't want to think about it.",
                "I get up, take a shower, and head downstairs. Dad is already at the table. He looks up when I come in.",
                "\"Morning,\" he says. I nod and sit down. The toast is cold.",
                "He watches me eat. \"You okay?\" he asks. I shrug.",
                "Outside, the rain gets heavier. I grab my bag and leave.",
            ),
        ),
        chapter(
            listOf(
                "She walks into the room and looks around. The windows are open. A cold wind blows in.",
                "The man at the desk does not look up. He writes something in a notebook.",
                "\"Sit,\" he says. She sits. He finally looks at her.",
                "His eyes are grey and tired. He has seen too much, she thinks.",
                "Years ago, he trained her. He taught her everything she knew. Now he wants her help.",
                "She waits. He closes the notebook and stands.",
            ),
        ),
        chapter(
            listOf(
                "'I'm going,' he said. He walks to the door. 'Wait,' she called.",
                "He stops and turns. She looked at him for a long time.",
                "'Take this,' she said, and hands him a box.",
                "He opened it. Inside was a ring. He looked up, but she was gone.",
                "He put the ring on and walked out into the rain.",
            ),
        ),
        chapter(
            listOf(
                "I looked at the screen. The message was still there.",
                "[The scenario has begun.]",
                "I sigh. My heart was pounding. I stood up and walked to the window.",
                "Outside, people were screaming. A huge shadow covers the sky. I swallowed.",
                "\"Dokja-ssi!\" Someone called my name. I turned around. Yoo Sangah was running toward me.",
                "I grab her hand and pulled her behind the counter. We hide there and waited.",
            ),
            listOf(
                "I looked at the screen. The message was still there.",
                "[The scenario has begun.]",
                "I sighed. My heart was pounding. I stood up and walked to the window.",
                "Outside, people were screaming. A huge shadow covered the sky. I swallowed.",
                "\"Dokja-ssi!\" Someone called my name. I turned around. Yoo Sangah was running toward me.",
                "I grabbed her hand and pulled her behind the counter. We hid there and waited.",
            ),
        ),
        chapter(
            listOf(
                "Lin Feng returned to his room. He sat down on the bed and closed his eyes.",
                "The qi in his body flowed slowly. He frowned. Something is wrong.",
                "He opened his eyes. The room was dark. A figure stands by the window.",
                "\"Who are you?\" Lin Feng asked. The figure laughs.",
                "\"You don't need to know,\" the figure said. He raised his hand, and a black light flashes.",
                "Lin Feng dodged. The wall behind him explodes. He gritted his teeth and drew his sword.",
                "A/N: Thanks for reading! I am sorry this chapter is late. The next chapter comes out tomorrow.",
            ),
            listOf(
                "Lin Feng returned to his room. He sat down on the bed and closed his eyes.",
                "The qi in his body flowed slowly. He frowned. Something was wrong.",
                "He opened his eyes. The room was dark. A figure stood by the window.",
                "\"Who are you?\" Lin Feng asked. The figure laughed.",
                "\"You don't need to know,\" the figure said. He raised his hand, and a black light flashed.",
                "Lin Feng dodged. The wall behind him exploded. He gritted his teeth and drew his sword.",
                "A/N: Thanks for reading! I am sorry this chapter is late. The next chapter comes out tomorrow.",
            ),
        ),
        chapter(
            listOf(
                "The disciples gathered in the square. The elder looked at them coldly. \"Today, you will face your first trial.\"",
                "Nobody spoke. Lin Feng looked at the others. They were nervous. Some of them were trembling.",
                "\"The rules are simple,\" the elder said. \"Survive.\"",
                "He waved his hand. A gate opens in the air. One by one, the disciples step through.",
                "On the other side was a forest. The trees are tall and dark. Strange sounds echo in the distance.",
                "Lin Feng took a deep breath and walked forward.",
            ),
            listOf(
                "The disciples gathered in the square. The elder looked at them coldly. \"Today, you will face your first trial.\"",
                "Nobody spoke. Lin Feng looked at the others. They were nervous. Some of them were trembling.",
                "\"The rules are simple,\" the elder said. \"Survive.\"",
                "He waved his hand. A gate opened in the air. One by one, the disciples stepped through.",
                "On the other side was a forest. The trees were tall and dark. Strange sounds echoed in the distance.",
                "Lin Feng took a deep breath and walked forward.",
            ),
        ),
        chapter(
            listOf(
                "Kim Dokja looked at the sky. Three stars shine above the city.",
                "[Constellation 'Demon-like Judge of Fire' is watching you.]",
                "He laughed. \"So you're watching.\"",
                "The constellation does not answer. Kim Dokja shrugs and walks on. He knew it would answer eventually.",
                "Behind him, Yoo Joonghyuk stood silently. His eyes were cold.",
                "\"Where are we going?\" Yoo Joonghyuk asked.",
                "\"To the station,\" Kim Dokja said.",
            ),
            listOf(
                "Kim Dokja looked at the sky. Three stars shone above the city.",
                "[Constellation 'Demon-like Judge of Fire' is watching you.]",
                "He laughed. \"So you're watching.\"",
                "The constellation did not answer. Kim Dokja shrugged and walked on. He knew it would answer eventually.",
                "Behind him, Yoo Joonghyuk stood silently. His eyes were cold.",
                "\"Where are we going?\" Yoo Joonghyuk asked.",
                "\"To the station,\" Kim Dokja said.",
            ),
        ),
        chapter(
            listOf(
                "I still remember that day. I was seventeen, and the rain fell hard.",
                "I walked home alone. A man stood at the corner. He looked at me and smiles.",
                "I know now that he was waiting for me. I stopped. He walks toward me.",
                "My heart pounded. I turn and ran. I believe that was the moment everything changed.",
            ),
            listOf(
                "I still remember that day. I was seventeen, and the rain fell hard.",
                "I walked home alone. A man stood at the corner. He looked at me and smiled.",
                "I know now that he was waiting for me. I stopped. He walked toward me.",
                "My heart pounded. I turned and ran. I believe that was the moment everything changed.",
            ),
        ),
        // Written after the rules (held out); three of them showed problems that were then fixed.
        slip("Su Yang raises his head and glances at the old man.", "Su Yang raised his head and glanced at the old man."),
        slip("The young woman's lips tremble slightly.", "The young woman's lips trembled slightly."),
        slip("A trace of killing intent flashes across his face.", "A trace of killing intent flashed across his face."),
        slip("The hall falls into a deathly silence.", "The hall fell into a deathly silence."),
        slip("His fingers tap lightly on the table.", "His fingers tapped lightly on the table."),
        slip("Han Li hesitates for a moment, then nods.", "Han Li hesitated for a moment, then nodded."),
        slip("The figure in the sky waves his sleeve.", "The figure in the sky waved his sleeve."),
        slip("Everyone in the hall gasps in shock.", "Everyone in the hall gasped in shock."),
        slip("The elder's eyes narrow into slits.", "The elder's eyes narrowed into slits."),
        slip("A golden light bursts out from the formation.", "A golden light burst out from the formation."),
        slip("The surrounding disciples take a step back.", "The surrounding disciples took a step back."),
        slip("She bites her lower lip and says nothing.", "She bit her lower lip and said nothing."),
        slip("Ye Fan doesn't dare to be careless.", "Ye Fan didn't dare to be careless."),
        slip("The pressure on his body increases sharply.", "The pressure on his body increased sharply."),
        slip("They have no choice but to retreat.", "They had no choice but to retreat."),
        slip("The old man sighs deeply.", "The old man sighed deeply."),
        slip("The sword qi slices through the air.", "The sword qi sliced through the air."),
        slip("Several elders exchange glances.", "Several elders exchanged glances."),
        slip("The array begins to tremble.", "The array began to tremble."),
        slip("Lin Dong clenches his fist, and his eyes turn cold.", "Lin Dong clenched his fist, and his eyes turned cold."),
        slip("There are only three days left.", "There were only three days left."),
        slip("It seems that the rumors are true.", "It seemed that the rumors were true."),
        slip("The beast's eyes glow red in the darkness.", "The beast's eyes glowed red in the darkness."),
        slip("He can feel the power surging in his body.", "He could feel the power surging in his body."),
        slip("Nobody notices the figure in the corner.", "Nobody noticed the figure in the corner."),
        slip("\"Senior, please spare me!\" the man begs.", "\"Senior, please spare me!\" the man begged."),
        slip("Xiao Yan's expression changes slightly.", "Xiao Yan's expression changed slightly."),
        slip("The black cat jumps onto the roof and disappears.", "The black cat jumped onto the roof and disappeared."),
        slip("Her voice is soft, but everyone hears it.", "Her voice was soft, but everyone heard it."),
        slip("The candles flicker as the wind blows through the window.", "The candles flickered as the wind blew through the window."),
        keep("Cultivators are divided into nine realms."),
        keep("[Ding! Mission completed.]"),
        keep("This bastard is courting death!"),
        keep("Heh, so you are the one."),
        keep("He swore that he would never return."),
        keep("Every disciple knows the rule."),
        keep("His sword skills were average."),
        keep("He wanted to leave, but the door was locked."),
        keep("The palace guards stood at attention."),
        keep("She admired his looks and his long walks in the garden."),
        keep("To survive is the only goal, he told himself."),
        keep("Is this the legendary Azure Dragon Sword?"),
        keep("(Author's note: Sorry for the late chapter.)"),
        keep("'I must not fail,' she thought."),
        keep("The village elders were wise."),
        )
    }

    @Test
    fun theNarratorsReactionsStayInThePresent() {
        val chapter = listOf(
            "I walked into the guild hall and looked around. I found Erwen at the counter.",
            "She waved at me. I sat down next to her and ordered a drink. The bartender brought it quickly.",
            "\"What're you talking about? We need ten more surveys.\"",
            "I see.",
            "Ah, I get it now. Hmm, I guess so.",
            "I see a goblin behind the counter.",
            "I nodded and left the hall. I walked back to the inn and slept.",
        )
        val out = TenseFixer.fix(chapter)
        assertEquals("I see.", out[3])
        assertEquals("Ah, I get it now. Hmm, I guess so.", out[4])
        // Narration of what the narrator saw is still put in the past.
        assertEquals("I saw a goblin behind the counter.", out[5])
    }

    @Test
    fun theNarratorsCommentsStayInThePresent() {
        val chapter = listOf(
            "Bjorn swung his mace and struck Elisa in the head, thud!",
            "The healer fell. The others looked at him and froze. He grinned and raised his mace again.",
            "Doesn't matter which game it is, crushing the enemy healer's skull first is common sense.",
            "He walked forward. The enemies stepped back. Nobody dared to move.",
        )
        assertEquals(chapter[2], TenseFixer.fix(chapter)[2])
    }
}
