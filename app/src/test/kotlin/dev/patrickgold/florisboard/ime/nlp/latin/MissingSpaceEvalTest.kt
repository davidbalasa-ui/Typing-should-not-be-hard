/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.nlp.latin

import com.typebetter.personal.StarterPack
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Two words typed without the space between them ([MissingSpaceGate]), measured on the shipped en.json and
 * en_bigrams.txt, with [EditDistance.nearestKnownFrequency] saying how common the nearest dictionary word is,
 * the way the keyboard asks it.
 *
 * Populations:
 * - **Run together**: every pair in the word-pair table whose two words joined are not a word in English or
 *   German (`is made` → `ismade`). Counted per pair and weighted by how often the pair is written.
 * - **Typos**: three random one-letter slips (dropped, added, changed letter) of each of the 20,000 most
 *   common English words, where the result is no word. Splitting one of these instead of fixing it is harm.
 * - **Must stay**: German words absent from en.json (the stand-in for names and jargon, as in the other
 *   stands, [EvalKeyboard.isForeignStandIn]), and David's starter pack of names and game words.
 */
class MissingSpaceEvalTest {

    private val en: Map<String, Int> by lazy {
        val out = HashMap<String, Int>()
        for ((w, f) in EvalKeyboard.readDict("en.json")) {
            val k = w.lowercase()
            out[k] = maxOf(out[k] ?: 0, f)
        }
        out
    }
    private val de: Set<String> by lazy { EvalKeyboard.readDict("de.json").keys.mapTo(HashSet()) { it.lowercase() } }
    private val sorted by lazy { en.keys.filter { EvalKeyboard.typeable(it) }.sorted().toTypedArray() }
    private val alphabet by lazy { en.keys.flatMapTo(HashSet()) { it.asIterable() } }
    private val bigramText by lazy { EvalKeyboard.dictFile("en_bigrams.txt").readText() }
    private val pairs by lazy { NgramIndex.parse(bigramText) }

    /** The most common longer dictionary word [typed] starts, 0 when none. */
    private fun topCompletionFreq(typed: String): Int {
        var i = sorted.binarySearch(typed).let { if (it < 0) -it - 1 else it }
        var best = 0
        while (i < sorted.size && sorted[i].startsWith(typed)) {
            if (sorted[i] != typed) best = maxOf(best, en.getValue(sorted[i]))
            i++
        }
        return best
    }

    /** The most common dictionary word one edit from [typed], 0 when none — as the provider reads it. */
    private fun nearWordFreq(typed: String): Int = EditDistance.nearestKnownFrequency(typed, alphabet, en)

    private fun decide(typed: String, strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED) =
        MissingSpaceGate.judge(
            typed = typed,
            freqOf = { en[it] },
            pairCount = { pairs.countOf(it) },
            nearWordFreq = nearWordFreq(typed),
            topCompletionFreq = topCompletionFreq(typed),
            strength = strength,
        )

    private fun swapped(typed: String, strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED) =
        decide(typed, strength)?.autoCommit == true

    @Test
    fun `everyday run-together words are split on Space`() {
        val cases = mapOf(
            "ismade" to "is made", "inthe" to "in the", "ofthe" to "of the", "tothe" to "to the",
            "wantto" to "want to", "canyou" to "can you", "didnot" to "did not", "willbe" to "will be",
            "thisis" to "this is", "itwas" to "it was", "havebeen" to "have been", "goingto" to "going to",
            "letme" to "let me", "atleast" to "at least", "wouldbe" to "would be", "doesnot" to "does not",
            "andthe" to "and the", "fromthe" to "from the", "isnot" to "is not", "weare" to "we are",
            "alot" to "a lot", "aswell" to "as well", "thankyou" to "thank you", "noone" to "no one",
            "eachother" to "each other", "infact" to "in fact", "ofcourse" to "of course", "iknow" to "i know",
        )
        // Reached in the app only when the word is unknown: en.json held some of these as words until
        // 2026-12-01 (see docs/decisions/2026-12-01-missing-space-split.md).
        val known = cases.keys.filter { it in en }
        assertTrue(known.isEmpty(), "in en.json, so never split: $known")
        val failed = cases.filter { (typed, meant) ->
            val v = decide(typed)
            v == null || v.split.text != meant || !v.autoCommit
        }.keys.map { it to decide(it) }
        assertTrue(failed.isEmpty(), "not split on Space: $failed")
    }

    @Test
    fun `a split that could also be a one-word fix is offered first and nothing is swapped`() {
        // `ineed` could be `indeed`: it stays as typed, "I need" offered first. "a lot" and "I know" are
        // written so often that they beat `slot` and `know`.
        for (typed in listOf("alot", "iknow")) assertTrue(decide(typed)?.autoCommit == true, typed)
        for (typed in listOf("ineed")) {
            val v = assertNotNull(decide(typed))
            assertTrue(v.split.left.length == 1, "$typed: $v")
            assertFalse(v.autoCommit, "$typed: $v")
            assertTrue(v.contested, "$typed: $v")
        }
    }

    @Test
    fun `a word that starts an everyday word is not split, not even offered`() {
        // therefor → therefore (one of the English typos taken out of en.json), not "there for"; a half-typed
        // `their`, `together` or `another` keeps its completions.
        for (typed in listOf("therefor", "thei", "toget", "anot", "befor")) assertNull(decide(typed), typed)
        // A rare longer word does not count: `weare` starts only `wearer`.
        assertEquals("we are", decide("weare")?.split?.text)
    }

    @Test
    fun `a weak split beside an everyday one-edit fix goes behind it`() {
        // `ofice`: office is one letter away, "of ice" is rare as a pair.
        val v = assertNotNull(decide("ofice"))
        assertFalse(v.autoCommit || v.contested, "ofice: $v")
        assertTrue(v.nearWordCompetes, "ofice: $v")
    }

    @Test
    fun `compound names and game words are not even offered`() {
        for (typed in listOf("silverquill", "twinhaven", "homebrew", "statblock", "shadowfell", "typebetter", "niah", "xylos")) {
            assertNull(decide(typed), typed)
        }
    }

    @Test
    fun `the run-togethers taken out of en_json are split`() {
        val stillWords = EvalKeyboard.RUN_TOGETHERS.filter { it in en }
        assertTrue(stillWords.isEmpty(), "still in en.json: $stillWords")
        // Those that start an everyday word (`bein` → being, `ina` → inability) are left to the completions.
        val notOffered = EvalKeyboard.RUN_TOGETHERS
            .filter { topCompletionFreq(it) < MissingSpaceGate.COMPETING_WORD_FREQ && decide(it) == null }
        assertTrue(notOffered.isEmpty(), "no split offered: $notOffered")
    }

    @Test
    fun `cautious only offers`() {
        val v = assertNotNull(decide("ismade", AutoCorrectStrength.CAUTIOUS))
        assertEquals("is made", v.split.text)
        assertFalse(v.autoCommit)
    }

    private val runTogether: List<Pair<String, Long>> by lazy {
        bigramText.lineSequence().mapNotNull { line ->
            val tab = line.indexOf('\t')
            if (tab < 0) return@mapNotNull null
            val pair = line.substring(0, tab)
            val parts = pair.split(' ')
            if (parts.size != 2 || !parts.all { p -> p.all { it in 'a'..'z' } }) return@mapNotNull null
            val joined = parts[0] + parts[1]
            if (joined in en || joined in de) return@mapNotNull null
            pair to line.substring(tab + 1).trim().toLong()
        }.toList()
    }

    private val typos: List<Pair<String, String>> by lazy {
        val rng = Random(1)
        val letters = "abcdefghijklmnopqrstuvwxyz"
        en.entries.filter { it.key.length >= 4 && it.key.all { c -> c in 'a'..'z' } }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(20_000).map { it.key }
            .flatMap { w ->
                (0 until 3).map {
                    val i = rng.nextInt(w.length)
                    when (rng.nextInt(3)) {
                        0 -> w.removeRange(i, i + 1)
                        1 -> w.substring(0, i) + letters[rng.nextInt(26)] + w.substring(i)
                        else -> w.substring(0, i) + letters[rng.nextInt(26)] + w.substring(i + 1)
                    } to w
                }
            }
            .filter { (t, _) -> t !in en && t !in de }
    }

    private val mustStay: List<String> by lazy {
        de.filter { it.all { c -> c in 'a'..'z' } && it.length >= 4 && EvalKeyboard.isForeignStandIn(it, en) }
    }

    private val starterPack: List<String> by lazy {
        StarterPack.words.map { it.lowercase() }.filter { it !in en && it.all { c -> c.isLetter() } }
    }

    private fun pct(n: Number, of: Number) = if (of.toDouble() == 0.0) 0.0 else 100.0 * n.toDouble() / of.toDouble()

    @Test
    fun `measured on the shipped word list`() {
        val rows = mutableListOf<String>()
        for (strength in AutoCorrectStrength.entries) {
            var fixed = 0
            var offered = 0
            var fixedUses = 0L
            var allUses = 0L
            for ((pair, count) in runTogether) {
                val v = decide(pair.replace(" ", ""), strength)
                allUses += count
                if (v?.split?.text == pair) {
                    offered++
                    if (v.autoCommit) { fixed++; fixedUses += count }
                }
            }
            val typoSwaps = typos.filter { (t, _) -> swapped(t, strength) }
            val typoBlocked = typos.filter { (t, _) -> decide(t, strength)?.contested == true }
            // Shown ahead of the one-word fix (strip slot 1, first in the spell-check menu).
            val typoLed = typos.filter { (t, _) ->
                decide(t, strength)?.let { it.autoCommit || it.contested || !it.nearWordCompetes } == true
            }
            val foreign = mustStay.filter { swapped(it, strength) }
            val pack = starterPack.filter { swapped(it, strength) }
            rows += ("%-10s run-together n=%d offered %.1f %% split on Space %.1f %% (%.1f %% of uses) | " +
                "typos n=%d split instead %.2f %% %s, held %.2f %%, split shown first %.2f %% %s | german n=%d split %.2f %% %s | starter pack n=%d split %d")
                .format(
                    strength, runTogether.size, pct(offered, runTogether.size), pct(fixed, runTogether.size),
                    pct(fixedUses, allUses), typos.size, pct(typoSwaps.size, typos.size), typoSwaps.take(6),
                    pct(typoBlocked.size, typos.size), pct(typoLed.size, typos.size), typoLed.take(6), mustStay.size, pct(foreign.size, mustStay.size), foreign.take(6),
                    starterPack.size, pack.size,
                )
            assertTrue(pack.isEmpty(), rows.last())
            when (strength) {
                AutoCorrectStrength.CAUTIOUS -> {
                    assertEquals(0, fixed + typoSwaps.size + foreign.size, rows.last())
                    assertTrue(pct(offered, runTogether.size) >= 95.0, rows.last())
                }
                AutoCorrectStrength.BALANCED -> {
                    assertTrue(pct(offered, runTogether.size) >= 95.0, rows.last())
                    assertTrue(pct(fixedUses, allUses) >= 65.0, rows.last())
                    assertTrue(pct(typoSwaps.size, typos.size) <= 0.1, rows.last())
                    assertTrue(pct(typoBlocked.size, typos.size) <= 0.1, rows.last())
                    assertTrue(pct(typoLed.size, typos.size) <= 0.3, rows.last())
                    assertTrue(pct(foreign.size, mustStay.size) <= 0.1, rows.last())
                }
                AutoCorrectStrength.AGGRESSIVE -> {
                    assertTrue(pct(fixedUses, allUses) >= 70.0, rows.last())
                    assertTrue(pct(typoSwaps.size, typos.size) <= 0.2, rows.last())
                    assertTrue(pct(foreign.size, mustStay.size) <= 0.2, rows.last())
                }
            }
        }
        println(rows.joinToString("\n"))
    }
}
