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

import com.typebetter.personal.WordUsage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Usage ranking (TypeBetter, 2026-12-03, stage 2): the words this user writes most get a small, capped lead
 * ([WordUsage.boostFor]) in the touch reading, so a close call (`fot`: for or got?) leans their way.
 *
 * Runs the real [CorrectionReaders.byTouch] over the shipped English list with no previous word, with the
 * lead added to the context score exactly as `LatinLanguageProvider.suggest()` adds it, and the same Space
 * rule as [ClearLeadEvalTest].
 */
class UsageRankingEvalTest {

    private companion object {
        val ALPHABET = ('a'..'z').toSet()
        val en: Map<String, Int> by lazy { EvalKeyboard.readDict("en.json").filterKeys { EvalKeyboard.typeable(it) } }
        val de: Map<String, Int> by lazy { EvalKeyboard.readDict("de.json").filterKeys { EvalKeyboard.typeable(it) } }
        val ranked: List<String> by lazy { en.entries.sortedByDescending { it.value }.map { it.key } }
        val prefixIndex: TouchBeamDecoder.PrefixIndex by lazy {
            val words = en.keys.sorted().toTypedArray()
            TouchBeamDecoder.PrefixIndex(words, IntArray(words.size) { en.getValue(words[it]) })
        }

        /**
         * An ordinary writer after two months: Zipf-shaped uses of the common words (the most common one 400
         * times, the 130th about 3), which gives about the 130 most common words a lead.
         */
        val everyday: (String) -> Double by lazy {
            val boosts = ranked.take(1000).withIndex()
                .associate { (i, w) -> w to WordUsage.boostFor(400.0 / (i + 1)) }
                .filterValues { it > 0.0 }
            val f: (String) -> Double = { w -> boosts[w] ?: 0.0 }
            f
        }
    }

    private data class Reading(val typed: String, val lead: String, val cost: Float?, val margin: Double?, val freq: Int)

    private fun read(typed: String, usage: (String) -> Double): Reading? {
        val r = CorrectionReaders.byTouch(
            points = EvalKeyboard.tapsFor(typed), typed = typed, folded = typed, freq = en, alphabet = ALPHABET,
            prefixIndex = prefixIndex, layout = EvalKeyboard.layout, maxCount = CorrectionReaders.MAX_CORRECTIONS,
            contextScore = usage,
        ) ?: return null
        val lead = r.words.first()
        return Reading(typed, lead, r.topCost, r.topMargin, en[lead] ?: 0)
    }

    private fun swaps(r: Reading, strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED): Boolean {
        val cost = r.cost ?: return false
        if (r.freq < AutoCommitGate.MIN_FREQ) return false
        return AutoCommitGate.allows(cost, r.typed.length, strength) ||
            AutoCommitGate.allowsClearLead(cost, strength, r.freq, r.margin)
    }

    private fun uses(vararg words: Pair<String, Int>): (String) -> Double {
        val m = words.associate { (w, n) -> w to WordUsage.boostFor(n.toDouble()) }
        return { w -> m[w] ?: 0.0 }
    }

    @Test
    fun closeCallsLeanTowardTheWordsTheUserWrites() {
        val none = WordUsage.NO_BOOST
        for ((typed, a, b) in listOf(Triple("fot", "for", "got"), Triple("abd", "and", "abs"))) {
            assertFalse(swaps(read(typed, none)!!), "$typed is a close call without usage")
        }
        val gotWriter = read("fot", uses("got" to 30))!!
        assertEquals("got", gotWriter.lead, "someone who writes got all day meant got")
        val andWriter = read("abd", uses("and" to 30))!!
        assertEquals("and", andWriter.lead)
        assertTrue(swaps(andWriter), "abd becomes and for someone who writes and all day ($andWriter)")
        // Two or three uses are chance and change nothing.
        assertEquals(read("fot", none)!!.lead, read("fot", uses("got" to 2))!!.lead)
    }

    @Test
    fun clearTapEvidenceIsNeverOutvoted() {
        // A word typed exactly is read as itself however much the user writes a neighbour.
        for ((typed, other) in listOf("got" to "for", "fit" to "for", "abs" to "and", "now" to "not")) {
            val r = read(typed, uses(other to 10_000))!!
            assertEquals(typed, r.lead, "$typed typed dead-centre must stay $typed")
        }
    }

    /**
     * The whole population of one-key slips on the 400 most common words, for an ordinary writer
     * ([everyday]): what usage adds, what it gets wrong, and what it does to foreign words.
     */
    @Test
    fun everydayWriterGetsMoreFixesWithoutNewHarm() {
        var total = 0
        var fixedBefore = 0
        var fixedAfter = 0
        var newlyWrong = 0
        val wrongs = ArrayList<String>()
        for (word in ranked.take(400)) for (i in word.indices) for (n in EvalKeyboard.neighbours[word[i]].orEmpty()) {
            val typed = word.substring(0, i) + n + word.substring(i + 1)
            if (typed in en) continue
            val before = read(typed, WordUsage.NO_BOOST) ?: continue
            val after = read(typed, everyday) ?: continue
            total++
            val sb = swaps(before)
            val sa = swaps(after)
            if (sb && before.lead == word) fixedBefore++
            if (sa && after.lead == word) fixedAfter++
            if (sa && after.lead != word && !(sb && before.lead == after.lead)) {
                newlyWrong++
                wrongs += "$typed>${after.lead}"
            }
        }
        val foreign = de.keys.filter { EvalKeyboard.isForeignStandIn(it, en) }.sorted()
        val harmed = foreign.mapNotNull { w ->
            val b = read(w, WordUsage.NO_BOOST) ?: return@mapNotNull null
            val a = read(w, everyday) ?: return@mapNotNull null
            "$w>${a.lead}".takeIf { swaps(a) && !(swaps(b) && b.lead == a.lead) }
        }
        println(
            "Usage ranking (Balanced, no previous word, everyday writer): common-word slips fixed %.1f%% -> %.1f%% of %d, newly wrong %d %s; German stand-ins newly changed %d of %d: %s"
                .format(100.0 * fixedBefore / total, 100.0 * fixedAfter / total, total, newlyWrong, wrongs.take(20),
                    harmed.size, foreign.size, harmed.take(20)),
        )
        // Measured 2026-12-03 (WEIGHT 0.45, cap 1.5): 89.8 % -> 91.3 % of 6,772, 0 newly wrong, and 2 of 25,381
        // German stand-ins changed (ehe > she, hie > his, both after the user's own most-used words).
        assertTrue(fixedAfter >= fixedBefore + total / 100, "usage should add at least a point of fixes")
        assertEquals(0, newlyWrong, "usage swapped slips to a wrong word: $wrongs")
        val accepted = setOf("ehe>she", "hie>his")
        assertTrue(harmed.all { it in accepted }, "a new foreign word is changed: $harmed")
    }
}
