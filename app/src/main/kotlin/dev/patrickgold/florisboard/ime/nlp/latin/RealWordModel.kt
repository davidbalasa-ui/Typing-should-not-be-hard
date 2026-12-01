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

import kotlin.math.exp
import kotlin.math.ln

/**
 * How likely a word is right after another one, from the shipped word list and bigram table (TypeBetter,
 * 2026-12-01). Used to decide between two real words: the one typed and the one a slipped finger or a
 * missing apostrophe probably meant (`cam` → `can`, `ans` → `and`, `ill` → `I'll` after "I").
 *
 * Two sources, mixed the way a smoothed language model mixes them:
 *
 * - **The word list.** `en.json` stores each word's frequency on a log scale of 128–255, so one point is a
 *   fixed ratio. [SLOPE] is that ratio in natural-log units: 50 points (`cam` 204 against `can` 254) is
 *   e^5, about 150 times as common. Normalised over the whole list, that is a probability.
 * - **The bigram table.** The 150,000 commonest word pairs, so it is cut off: a pair it lacks may still be
 *   ordinary English. How much of a previous word's continuations fall below the cut-off is estimated from
 *   how many different continuations it has ([TAIL] per continuation, Witten–Bell style), and that share is
 *   spread over the word list. "the" has thousands of listed continuations and therefore a large tail, so
 *   `the deaf` missing from the table says little; "responsible" is followed by `for` almost always, so
 *   `responsible dor` missing says a lot.
 *
 * The constants were chosen on the measurements in `RealWordEvalTest`, against held-out pairs (each pair
 * taken out of the table before it is judged, so the table cannot vouch for itself).
 */
internal class RealWordModel(private val freq: Map<String, Int>) {

    companion object {
        /** Natural-log units per point of en.json frequency. */
        const val SLOPE = 0.1

        /**
         * Below-cut-off count assumed per listed continuation. Larger means the table's silence about a pair
         * counts for less. On held-out pairs, 400 against 5 cut wrong swaps from 0.53 % to 0.17 % of words while
         * fixing the same share of slips (57 %).
         */
        const val TAIL = 400.0

        /**
         * How often the table saw [word] after [prev]. The word list writes the apostrophe as `'`; the table
         * has both that and U+2019 (`so i'll`, `i don’t`), so a word with one is looked up both ways.
         */
        fun pairCount(bigramCount: (String) -> Long, prev: String, word: String): Long {
            var n = 0L
            for (p in spellings(prev)) for (w in spellings(word)) n += bigramCount("$p $w")
            return n
        }

        /** What the table knows about the words after [prev], over both apostrophe spellings of it. */
        fun after(continuations: (String) -> NgramIndex.Continuations, prev: String): NgramIndex.Continuations {
            val all = spellings(prev).map(continuations).filter { it.types > 0 }
            return when (all.size) {
                0 -> NgramIndex.Continuations.NONE
                1 -> all[0]
                else -> NgramIndex.Continuations(all.sumOf { it.total }, all.sumOf { it.types })
            }
        }

        private fun spellings(w: String): List<String> =
            if ('\'' in w) listOf(w, w.replace('\'', '’')) else listOf(w)
    }

    private val logZ: Double = run {
        var z = 0.0
        for (f in freq.values) z += exp(SLOPE * (f - 255))
        ln(z)
    }

    /** log P(word) from the word list alone, or null when the list does not have it. */
    fun logUnigram(word: String): Double? = freq[word]?.let { SLOPE * (it - 255) - logZ }

    /**
     * log P([word] | the previous word), where [pairCount] is how often the table saw the two together and
     * [after] is what it knows about everything that follows the previous word. With nothing known about
     * the previous word ([NgramIndex.Continuations.NONE], or no previous word at all) it is the word list's
     * own estimate. Negative infinity for a word the list does not have.
     */
    fun logP(word: String, pairCount: Long, after: NgramIndex.Continuations): Double {
        val lu = logUnigram(word) ?: return Double.NEGATIVE_INFINITY
        if (after.total <= 0L) return lu
        val tailMass = after.types * TAIL
        val tail = tailMass / (after.total + tailMass)
        return ln((1.0 - tail) * pairCount / after.total + tail * exp(lu))
    }
}
