/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.nlp.latin

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Measures [ContextualFixes] against the shipped English dictionary and bigram table.
 *
 * The two reported words come first (`responsible dor siezers`), then the cost of each rule: how often
 * a correctly typed word would be changed, measured the same way as [AutocorrectEvalTest] measures harm.
 */
class ContextualFixesTest {

    private companion object {
        /** en.json folded the way the provider folds English: lowercase, the most frequent spelling wins. */
        val freq: Map<String, Int> by lazy {
            val out = HashMap<String, Int>()
            for ((w, f) in EvalKeyboard.readDict("en.json")) {
                val k = w.lowercase()
                if ((out[k] ?: -1) < f) out[k] = f
            }
            out
        }
        val bigrams: NgramIndex by lazy { NgramIndex.parse(EvalKeyboard.dictFile("en_bigrams.txt").readText()) }
        val sound: ContextualFixes.SoundIndex by lazy { ContextualFixes.SoundIndex(freq) }
        val model: RealWordModel by lazy { RealWordModel(freq) }

        fun sq(a: Char, b: Char): Float? {
            val layout = EvalKeyboard.layout
            val i = layout.indexOf(a)
            val j = layout.indexOf(b)
            if (i < 0 || j < 0) return null
            return layout.sqDistanceBetween(i, j)
        }

        fun fix(prev: String?, typed: String, strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED) =
            ContextualFixes.realWordFix(typed, prev, freq, model, { bigrams.countOf(it) }, { bigrams.continuationsAfter(it) }, ::sq, strength)

        fun sounds(typed: String, distance1Empty: Boolean = true, othersWouldCommit: Boolean = false,
                   strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED) =
            ContextualFixes.soundAlikes(typed, sound, freq, strength, othersWouldCommit, distance1Empty)

        val COMMON_PREVIOUS = listOf(
            "the", "a", "to", "and", "of", "i", "you", "my", "it", "is",
            "in", "that", "for", "on", "with", "was", "this", "we", "be", "have",
        )
    }

    // ── The report ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun responsibleDorBecomesFor() {
        val f = fix("responsible", "dor")
        assertEquals("for", f?.word)
        assertTrue(f!!.autoCommit, "dor after responsible should be swapped on Space at BALANCED")
    }

    @Test
    fun siezersBecomesSeizures() {
        val r = sounds("siezers")
        assertEquals("seizures", r.words.firstOrNull())
        assertTrue(r.autoCommit)
    }

    // ── Real-word fix: the rules ─────────────────────────────────────────────────────────────────

    @Test
    fun cautiousOnlyOffers() {
        val f = fix("responsible", "dor", AutoCorrectStrength.CAUTIOUS)
        assertEquals("for", f?.word)
        assertFalse(f!!.autoCommit)
    }

    @Test
    fun aWordTheContextHasSeenIsLeftAlone() {
        // "a seizure" is in the table, so whatever is rare about a word, the table vouching for it wins.
        val table = NgramIndex.parse("responsible dor\t1\nresponsible for\t1018\n")
        assertNull(ContextualFixes.realWordFix("dor", "responsible", freq, model, { table.countOf(it) },
            { table.continuationsAfter(it) }, ::sq, AutoCorrectStrength.AGGRESSIVE))
    }

    @Test
    fun noPreviousWordNoFix() {
        assertNull(fix(null, "dor"))
    }

    private fun offered(typed: String, before: String?, next: String?) = ContextualFixes.offer(
        typed, before, next, freq, model, { bigrams.countOf(it) }, { bigrams.continuationsAfter(it) }, ::sq,
    )

    @Test
    fun foeAtTheStartOfASentenceIsOfferedAsFor() {
        assertEquals("for", offered("foe", null, null))
        assertEquals("for", offered("foe", null, "example"))
        assertNull(offered("for", null, "example"), "a common word is never second-guessed")
    }

    @Test
    fun theWordsAroundTheCursor() {
        fun around(before: String, after: String) =
            ContextualFixes.around(before, after).let { Triple(it.before, it.next, it.inWord) }

        assertEquals(Triple(null, "example", false), around("Foe", " example..."))
        assertEquals(Triple(null, "example", true), around("Fo", "e example"))
        assertEquals(Triple("go", null, false), around("go foe", ""))
        assertEquals(Triple(null, null, false), around("Done. Foe", ""))
        assertEquals(Triple(null, null, false), around("one\nfoe", "\ntwo"))
        assertEquals(Triple(null, null, false), around("foe", ", or"))
    }

    @Test
    fun commonWordsAreNeverTouched() {
        // A word at or above COMMON_TYPED_FREQ is a word, however unlikely the pair.
        for (w in listOf("for", "the", "was", "not", "has", "had")) {
            assertTrue((freq[w] ?: 0) >= ContextualFixes.COMMON_TYPED_FREQ, w)
            assertNull(fix("responsible", w), w)
        }
    }

    @Test
    fun farKeysAreNotSlips() {
        // q and p are a keyboard apart: no finger lands on one for the other.
        val table = NgramIndex.parse("xx pat\t500\n")
        val f = mapOf("qat" to 100, "pat" to 250)
        assertNull(ContextualFixes.realWordFix("qat", "xx", f, RealWordModel(f), { table.countOf(it) },
            { table.continuationsAfter(it) }, ::sq, AutoCorrectStrength.AGGRESSIVE))
    }

    /**
     * Harm: every dictionary word the rule may judge, typed correctly after twenty common words. Most such
     * pairs are not English at all (`the alm`, `my phs`, `to ntc`), so this over-counts badly; it is a
     * ceiling, not an estimate. The estimate is the held-out measurement in RealWordEvalTest (0.19 % of
     * correctly typed words in pairs the table never saw, none in pairs it did).
     *
     * The ceiling rose on purpose on 2026-12-01 (1 % → under 5 %): the rule now judges words up to
     * COMMON_TYPED_FREQ, not only those under 170, because `cam` and `ans` were missed
     * (docs/decisions/2026-12-01-real-word-slips-and-apostrophes.md).
     */
    @Test
    fun harmStaysUnderBudget() {
        val rare = freq.filter { (w, f) -> f < ContextualFixes.COMMON_TYPED_FREQ && w.all { it in 'a'..'z' } }.keys
        var offered = 0
        var swapped = 0
        var total = 0
        for (w in rare) for (p in COMMON_PREVIOUS) {
            total++
            val f = fix(p, w) ?: continue
            offered++
            if (f.autoCommit) swapped++
        }
        val swapPct = 100.0 * swapped / total
        val offerPct = 100.0 * offered / total
        println("real-word fix: $total pairs, offered ${"%.2f".format(offerPct)} %, swapped ${"%.2f".format(swapPct)} %")
        assertTrue(swapPct < 5.0, "BALANCED swaps $swapPct % of correctly typed rare words")
        assertTrue(offerPct < 10.0, "offers on $offerPct % of correctly typed rare words")
    }

    /** Benefit: a common word after a word it often follows, with one key slipped onto a rare word. */
    @Test
    fun fixesASubstantialShareOfSlips() {
        var total = 0
        var fixed = 0
        for ((w, f) in freq) {
            if (f < 200 || !w.all { it in 'a'..'z' }) continue
            val prevs = COMMON_PREVIOUS.filter { bigrams.countOf("$it $w") >= 50L }
            if (prevs.isEmpty()) continue
            for (i in w.indices) for (c in EvalKeyboard.neighbours[w[i]].orEmpty()) {
                val typo = w.substring(0, i) + c + w.substring(i + 1)
                val tf = freq[typo] ?: continue
                if (tf >= ContextualFixes.COMMON_TYPED_FREQ) continue
                for (p in prevs) {
                    total++
                    val r = fix(p, typo)
                    if (r != null && r.word == w && r.autoCommit) fixed++
                }
            }
        }
        val pct = 100.0 * fixed / total
        println("real-word fix: $total slips onto rare words, swapped back ${"%.1f".format(pct)} %")
        assertTrue(total > 1000)
        assertTrue(pct > 20.0, "fixes only $pct % of slips")
    }

    // ── Sound-alikes ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun classicMisspellings() {
        val expected = mapOf(
            "siezure" to "seizure", "beleive" to "believe",
            "freind" to "friend", "tommorow" to "tomorrow",
            "accomodate" to "accommodate", "neccessary" to "necessary", "arguement" to "argument",
            "existance" to "existence", "independant" to "independent", "buisness" to "business",
            "becuase" to "because", "agressive" to "aggressive",
        )
        // Only words the dictionary lacks reach this rule in the keyboard (`mayCorrect`), so only they count.
        val known = expected.keys.filter { it in freq }
        assertTrue(known.isEmpty(), "in en.json, so never sound-alike corrected: $known")
        val missed = expected.filter { (typo, meant) -> sounds(typo).words.firstOrNull() != meant }
        assertTrue(missed.isEmpty(), "not first: $missed")
    }

    @Test
    fun neverSwappedWhenSomethingElseWouldBe() {
        assertFalse(sounds("siezers", othersWouldCommit = true).autoCommit)
        assertFalse(sounds("siezers", distance1Empty = false).autoCommit)
        assertFalse(sounds("siezers", strength = AutoCorrectStrength.CAUTIOUS).autoCommit)
        // …but still offered.
        assertEquals("seizures", sounds("siezers", othersWouldCommit = true).words.firstOrNull())
    }

    @Test
    fun shortAndOddWordsAreSkipped() {
        assertTrue(sounds("wich").words.isEmpty())
        assertTrue(sounds("s1ezers").words.isEmpty())
    }

    @Test
    fun ambiguousMatchesAreOfferedNotSwapped() {
        // weird, wired and word all share w-r-d: no single answer, so nothing is swapped in.
        val r = sounds("wierd")
        assertFalse(r.autoCommit)
        assertTrue("weird" in r.words, "${r.words}")
    }

    /**
     * Harm, the [AutocorrectEvalTest] way: German words English does not have, typed correctly into the
     * English keyboard. Counted only where nothing else would have swapped them (no dictionary word one
     * edit away), because those are the words this rule newly changes.
     */
    @Test
    fun soundAlikeHarmStaysUnderBudget() {
        val alphabet = ('a'..'z').toSet()
        val german = EvalKeyboard.readDict("de.json").keys.map { it.lowercase() }.toSet()
            .filter { it.length >= ContextualFixes.SOUND_MIN_LEN && it.all { c -> c in 'a'..'z' } && EvalKeyboard.isForeignStandIn(it, freq) }
        var total = 0
        var swapped = 0
        for (w in german) {
            val d1Empty = EditDistance.edits1(w, alphabet).none { it in freq }
            if (!d1Empty) continue
            total++
            if (sounds(w, distance1Empty = true).autoCommit) swapped++
        }
        val pct = 100.0 * swapped / german.size
        println("sound-alike: ${german.size} German words, $total with nothing one edit away, swapped $swapped (${"%.2f".format(pct)} %)")
        assertTrue(german.size > 20_000)
        assertTrue(pct < 1.0, "sound-alike swaps $pct % of correctly typed foreign words")
    }

    // ── Word-list cleanup and contractions ───────────────────────────────────────────────────────

    /**
     * Misspellings the upstream word list held as words (TypeBetter, 2026-11-24), so nothing ever corrected
     * them. Each one is gone, and what it means is one edit away or its sound-alike, so the ordinary
     * corrector now reaches it.
     */
    @Test
    fun removedMisspellingsStayRemovedAndAreReachable() {
        val removed = EvalKeyboard.ENGLISH_TYPOS
        val raw = EvalKeyboard.readDict("en.json").keys
        val stillThere = raw.filter { it.lowercase() in removed }
        assertTrue(stillThere.isEmpty(), "back in en.json: $stillThere")
        val alphabet = ('a'..'z').toSet() + '\''
        val unreachable = removed.filter { (typo, meant) ->
            meant !in freq || (meant !in EditDistance.edits1(typo, alphabet) && meant !in sounds(typo).words)
        }
        assertTrue(unreachable.isEmpty(), "not one edit or a sound-alike away: $unreachable")
    }

    @Test
    fun bareContractionsAreSwappedAnywhere() {
        // Not words anyone means: swapped with no context at all (the start of a sentence).
        for ((bare, form) in listOf("didnt" to "didn't", "dont" to "don't", "youre" to "you're", "thats" to "that's")) {
            assertTrue(contraction(bare, form, null), bare)
        }
    }

    @Test
    fun realWordsThatAreAlsoContractionsFollowTheContext() {
        assertTrue(contraction("ill", "i'll", "think"))
        assertFalse(contraction("ill", "i'll", "very"))
        assertFalse(contraction("were", "we're", "we"))
        assertFalse(contraction("well", "we'll", null))
        // A plural is a plural, whatever the possessive's context.
        assertFalse(contraction("states", "state's", "the"))
    }

    private fun contraction(bare: String, form: String, prev: String?) = ContextualFixes.mayRestoreContraction(
        bare, form, prev, freq, model, { bigrams.countOf(it) }, { bigrams.continuationsAfter(it) },
    )

    // ── Helpers ──────────────────────────────────────────────────────────────────────────────────

    @Test
    fun skeletonDropsVowelsAndDoubles() {
        assertEquals("szrs", ContextualFixes.skeleton("seizures"))
        assertEquals("szrs", ContextualFixes.skeleton("siezers"))
        assertEquals("cmdt", ContextualFixes.skeleton("accommodate"))
    }

    @Test
    fun distances() {
        assertEquals(3, ContextualFixes.osaDistance("siezers", "seizures"))
        assertEquals(1, ContextualFixes.osaDistance("ab", "ba"))
        assertEquals(1, ContextualFixes.letterDifference("siezers", "seizures"))
        assertEquals(0, ContextualFixes.letterDifference("listen", "silent"))
    }
}
