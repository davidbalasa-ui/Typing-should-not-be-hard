/*
 * TypeBetter. Licensed under the Apache License, Version 2.0.
 */

package dev.patrickgold.florisboard.ime.nlp.latin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [GlideTwins] over the shipped en.json and pair table (audit A2-07): `its` or `it's` for a glide, by the word
 * in front.
 *
 * The measurement weighs every sighting of the two in the table by how often it is written after each word. "Before" is the
 * glide decoder's own order: the commoner word, and the apostrophe form on a tie (`it's` stands in front of
 * `its` in the word list). The table judges its own pairs here, so the numbers show the size of the effect.
 */
class GlideTwinsEvalTest {

    private companion object {
        val freq: Map<String, Int> by lazy {
            val out = HashMap<String, Int>()
            for ((w, f) in EvalKeyboard.readDict("en.json")) {
                val k = w.lowercase()
                if ((out[k] ?: -1) < f) out[k] = f
            }
            out
        }
        val bigrams: NgramIndex by lazy { NgramIndex.parse(EvalKeyboard.dictFile("en_bigrams.txt").readText()) }
        val twins by lazy { GlideTwins.table(freq) }

        fun prefer(top: String, prev: String?) = GlideTwins.prefer(top, prev, twins) { bigrams.countOf(it) }

        /** What the decoder writes today for a group of twins. */
        fun decoderChoice(forms: List<String>): String =
            forms.maxWith(compareBy<String> { freq[it] ?: 0 }.thenBy { if ('\'' in it) 1 else 0 })
    }

    @Test
    fun `only its and it's are told apart`() {
        assertEquals(setOf("its", "it's"), twins["its"]?.toSet())
        assertEquals(1, twins.size)
        assertEquals("its", GlideTwins.bare("it’s"))
    }

    @Test
    fun `its after a word that takes it`() {
        for (prev in listOf("in", "of", "to", "for", "on", "with", "from", "at", "by")) {
            assertEquals("its", prefer("it's", prev), "after $prev")
        }
    }

    @Test
    fun `it's where it is what follows`() {
        for (prev in listOf("think", "that", "when", "but", "because", "if", "and", "know")) {
            assertNull(prefer("it's", prev), "after $prev")
        }
        // Where the decoder had `its` first (a user who writes it a lot), the same evidence turns it back.
        assertEquals("it's", prefer("its", "think"))
        assertEquals("it's", prefer("its", "know"))
    }

    @Test
    fun `a close call, thin evidence or no word in front keeps the decoder's choice`() {
        assertNull(prefer("its", "and"))
        assertNull(prefer("it's", null))
        assertNull(prefer("it's", ""))
        assertNull(prefer("it's", "zzzzqq"))
        // The table is cut off at 12 sightings, so its silence is not a zero.
        assertNull(prefer("it's", "which"))
        assertNull(prefer("it's", "see"))
        assertNull(prefer("it's", "be"))
    }

    @Test
    fun `after a word that can start a clause the decoder's choice stands`() {
        // `since it's raining`, `more trouble than it's worth`, `after it's done`, `after all it's fine`.
        for (prev in listOf("since", "than", "after", "all", "about", "given", "before", "as")) {
            assertNull(prefer("it's", prev), "after $prev")
            assertNull(prefer("its", prev), "after $prev")
        }
    }

    @Test
    fun `other words that differ by an apostrophe are left to the decoder`() {
        // The pair table would write `where we're you` and `the show's`: built, reviewed, taken back.
        assertNull(prefer("were", "where"))
        assertNull(prefer("were", "what"))
        assertNull(prefer("were", "if"))
        assertNull(prefer("well", "think"))
        assertNull(prefer("shows", "the"))
        assertNull(prefer("years", "this"))
        assertNull(prefer("the", "in"))
    }

    @Test
    fun `measured over every its and it's in the pair table`() {
        val formsOf = HashMap<String, List<String>>()
        for (forms in twins.values) for (w in forms) formsOf[w] = forms
        var all = 0L
        var rightBefore = 0L
        var rightNow = 0L
        var madeWrong = 0L
        for (line in EvalKeyboard.dictFile("en_bigrams.txt").readLines()) {
            val tab = line.indexOf('\t')
            val sp = line.indexOf(' ')
            if (tab < 0 || sp < 0 || sp > tab) continue
            val prev = line.substring(0, sp).replace('’', '\'')
            val word = line.substring(sp + 1, tab).replace('’', '\'')
            val forms = formsOf[word] ?: continue
            val count = line.substring(tab + 1).toLong()
            val before = decoderChoice(forms)
            val now = prefer(before, prev) ?: before
            all += count
            if (before == word) rightBefore += count
            if (now == word) rightNow += count
            if (before == word && now != word) madeWrong += count
        }
        val pctBefore = 100.0 * rightBefore / all
        val pctNow = 100.0 * rightNow / all
        val pctWrong = 100.0 * madeWrong / all
        println("GlideTwins: $all twin sightings; right before %.2f %%, now %.2f %%, made wrong %.3f %%".format(pctBefore, pctNow, pctWrong))
        assertTrue(all > 40_000, "sightings: $all")
        assertTrue(pctNow >= 70.0, "right now: $pctNow")
        assertTrue(pctNow - pctBefore >= 45.0, "gain: ${pctNow - pctBefore}")
        assertTrue(pctWrong <= 0.5, "made wrong: $pctWrong")
    }
}
