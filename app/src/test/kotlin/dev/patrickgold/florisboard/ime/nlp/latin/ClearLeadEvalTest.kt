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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `tbe` was left as typed (TypeBetter, 2026-12-02): one whole-key slip on a three-letter word costs more
 * than the per-tap budget of [AutoCommitGate.allows] buys, so only a previous word could carry the fix,
 * and at the start of a message, after a comma or after a name there is none.
 *
 * Runs the real [CorrectionReaders.byTouch] over the shipped English list with no previous word, and
 * reports [AutoCommitGate.allowsClearLead] on the two populations that pull against each other:
 *
 *  - **must be fixed**: every one-key slip (dead-centre on a neighbouring key) of the 400 most common
 *    English words that is not itself a word;
 *  - **must not be touched**: German words absent from English, typed dead-centre, standing in for
 *    names and foreign words (see [EvalKeyboard.isForeignStandIn]).
 */
class ClearLeadEvalTest {

    private companion object {
        val ALPHABET = ('a'..'z').toSet()
        val en: Map<String, Int> by lazy { EvalKeyboard.readDict("en.json").filterKeys { EvalKeyboard.typeable(it) } }
        val de: Map<String, Int> by lazy { EvalKeyboard.readDict("de.json").filterKeys { EvalKeyboard.typeable(it) } }
        val bigrams: NgramIndex by lazy { NgramIndex.parse(EvalKeyboard.dictFile("en_bigrams.txt").readText()) }
        val COMMON_PREVIOUS = listOf(
            "the", "a", "to", "and", "of", "i", "you", "my", "it", "is",
            "in", "that", "for", "on", "with", "was", "this", "we", "be", "have",
        )
        val prefixIndex: TouchBeamDecoder.PrefixIndex by lazy {
            val words = en.keys.sorted().toTypedArray()
            TouchBeamDecoder.PrefixIndex(words, IntArray(words.size) { en.getValue(words[it]) })
        }
    }

    private data class Reading(val typed: String, val lead: String, val cost: Float?, val margin: Double?, val freq: Int)

    private fun read(typed: String): Reading? {
        val r = CorrectionReaders.byTouch(
            points = EvalKeyboard.tapsFor(typed), typed = typed, folded = typed, freq = en, alphabet = ALPHABET,
            prefixIndex = prefixIndex, layout = EvalKeyboard.layout, maxCount = CorrectionReaders.MAX_CORRECTIONS,
            contextScore = { 0.0 },
        ) ?: return null
        val lead = r.words.first()
        return Reading(typed, lead, r.topCost, r.topMargin, en[lead] ?: 0)
    }

    /** What Space does with no previous word, as `LatinLanguageProvider.suggest()` decides a touch reading. */
    private fun swaps(r: Reading, strength: AutoCorrectStrength, clearLead: Boolean = true): Boolean {
        val cost = r.cost ?: return false
        if (r.freq < AutoCommitGate.MIN_FREQ) return false
        return AutoCommitGate.allows(cost, r.typed.length, strength) ||
            clearLead && AutoCommitGate.allowsClearLead(cost, strength, r.freq, r.margin)
    }

    @Test
    fun tbeBecomesTheWithNoWordBefore() {
        for (typed in listOf("tbe", "tge", "rhe", "yhe", "thw")) {
            val r = read(typed)!!
            assertEquals("the", r.lead, "$typed should read as the")
            assertFalse(swaps(r, AutoCorrectStrength.BALANCED, clearLead = false), "$typed: the old rule already swapped it")
            assertTrue(swaps(r, AutoCorrectStrength.BALANCED), "$typed must become the ($r)")
            assertTrue(swaps(r, AutoCorrectStrength.AGGRESSIVE), "$typed must become the at Aggressive ($r)")
            assertFalse(swaps(r, AutoCorrectStrength.CAUTIOUS), "Cautious swaps nothing the taps alone do not support")
        }
    }

    /** A finger on the key diagonally above or below (`wdong` for wrong) costs 1.57, one key all the same. */
    @Test
    fun diagonalSlipsAreFixed() {
        for ((typed, meant) in listOf("wdong" to "wrong", "lifd" to "life", "knlw" to "know", "ffom" to "from", "sqme" to "same")) {
            val r = read(typed)!!
            assertEquals(meant, r.lead, "$typed should read as $meant")
            assertFalse(swaps(r, AutoCorrectStrength.BALANCED, clearLead = false), "$typed: the old rule already swapped it")
            assertTrue(swaps(r, AutoCorrectStrength.BALANCED), "$typed must become $meant ($r)")
        }
    }

    @Test
    fun closeCallsStayOffers() {
        // `abd` is `and` or `abs`, `fot` is `for` or `got`: the readings are too close to swap unasked.
        for (typed in listOf("abd", "fot")) {
            val r = read(typed)!!
            assertFalse(swaps(r, AutoCorrectStrength.BALANCED), "$typed is a close call and must only be offered ($r)")
        }
    }

    @Test
    fun commonWordSlipsFixedWithoutNewHarm() {
        val top = en.entries.sortedByDescending { it.value }.map { it.key }.take(400)
        var total = 0
        var fixedBefore = 0
        var fixedAfter = 0
        var newlyWrong = 0
        for (word in top) for (i in word.indices) for (n in EvalKeyboard.neighbours[word[i]].orEmpty()) {
            val typed = word.substring(0, i) + n + word.substring(i + 1)
            if (typed in en) continue
            val r = read(typed) ?: continue
            total++
            val before = swaps(r, AutoCorrectStrength.BALANCED, clearLead = false)
            val after = swaps(r, AutoCorrectStrength.BALANCED)
            if (before && r.lead == word) fixedBefore++
            if (after && r.lead == word) fixedAfter++
            if (after && !before && r.lead != word) newlyWrong++
        }
        val foreign = de.keys.filter { EvalKeyboard.isForeignStandIn(it, en) }.sorted()
        val foreignReadings = foreign.mapNotNull { read(it) }
        val newlyHarmed = foreignReadings.filter {
            swaps(it, AutoCorrectStrength.BALANCED) && !swaps(it, AutoCorrectStrength.BALANCED, clearLead = false)
        }
        println(
            "Clear lead (Balanced, no previous word): common-word slips fixed %.1f%% -> %.1f%% of %d, newly wrong %d; German stand-ins newly changed %d of %d: %s"
                .format(100.0 * fixedBefore / total, 100.0 * fixedAfter / total, total, newlyWrong,
                    newlyHarmed.size, foreignReadings.size, newlyHarmed.joinToString { "${it.typed}>${it.lead}" }),
        )
        // Measured 2026-12-03: 67.5 % -> 89.8 % of 6,772, 1 newly wrong (wgo, meant ago, read as who), and 4 of
        // 3,903 German stand-ins changed (offen, orten -> often; lese -> less; euch -> such). The bounds hold the
        // rule to that price: at least 20 points more, at most 0.1 % newly wrong and 0.15 % of stand-ins.
        assertTrue(fixedAfter >= fixedBefore + total * 20 / 100, "the rule should fix at least 20 points more")
        assertTrue(newlyWrong * 1000 <= total, "at most 0.1 % of common-word slips may newly be swapped wrong ($newlyWrong)")
        assertTrue(newlyHarmed.size * 10_000 <= foreignReadings.size * 15, "at most 0.15 % of German stand-ins may newly change: $newlyHarmed")
    }

    /**
     * After a previous word the provider already has the word-pair rule ([AutoCommitGate.allowsInContext]);
     * this rule only adds swaps it left alone, and only where the pair table has seen the lead follow
     * that word (or knows nothing after it). The context score is part of the margin, as in the provider.
     */
    @Test
    fun afterAPreviousWordNoNewHarm() {
        val strength = AutoCorrectStrength.BALANCED
        fun added(prev: String, typed: String): String? {
            val ctx: (String) -> Double = { c ->
                CorrectionReaders.CONTEXT_WEIGHT * kotlin.math.ln((bigrams.countOf("$prev $c") + 1L).toDouble())
            }
            val r = CorrectionReaders.byTouch(
                points = EvalKeyboard.tapsFor(typed), typed = typed, folded = typed, freq = en, alphabet = ALPHABET,
                prefixIndex = prefixIndex, layout = EvalKeyboard.layout, maxCount = CorrectionReaders.MAX_CORRECTIONS,
                contextScore = ctx,
            ) ?: return null
            val lead = r.words.first()
            val freq = en[lead] ?: 0
            val cost = r.topCost ?: return null
            if (freq < AutoCommitGate.MIN_FREQ) return null
            val before = AutoCommitGate.allows(cost, typed.length, strength) || AutoCommitGate.allowsInContext(
                cost, typed.length, strength, freq, { bigrams.countOf("$prev $lead") }, { bigrams.totalAfter(prev) }, r.topMargin,
            )
            val tableAllows = bigrams.countOf("$prev $lead") > 0 || bigrams.totalAfter(prev) == 0L
            return if (!before && tableAllows && AutoCommitGate.allowsClearLead(cost, strength, freq, r.topMargin)) lead else null
        }
        val foreign = de.keys.filter { EvalKeyboard.isForeignStandIn(it, en) }.sorted()
        val harmed = COMMON_PREVIOUS.flatMap { p -> foreign.mapNotNull { w -> added(p, w)?.let { "$p $w>$it" } } }
        var total = 0
        var right = 0
        var wrong = 0
        val top = en.entries.sortedByDescending { it.value }.map { it.key }.take(400)
        for (p in COMMON_PREVIOUS.take(8)) for (word in top) {
            if (bigrams.countOf("$p $word") == 0L) continue
            for (i in word.indices) for (n in EvalKeyboard.neighbours[word[i]].orEmpty()) {
                val typed = word.substring(0, i) + n + word.substring(i + 1)
                if (typed in en) continue
                total++
                val lead = added(p, typed) ?: continue
                if (lead == word) right++ else wrong++
            }
        }
        println("Clear lead after a previous word: adds $right right, $wrong wrong of $total slips; German stand-ins newly changed ${harmed.size}: $harmed")
        assertTrue(harmed.size * 10_000 <= COMMON_PREVIOUS.size * foreign.size * 15, "at most 0.15 % of German stand-ins may newly change after a common word: $harmed")
        assertTrue(wrong * 1000 <= total, "at most 0.1 % of slips may newly be swapped for the wrong word ($wrong of $total)")
        assertTrue(right > total / 50, "the rule should add fixes after a previous word too ($right of $total)")
    }
}
