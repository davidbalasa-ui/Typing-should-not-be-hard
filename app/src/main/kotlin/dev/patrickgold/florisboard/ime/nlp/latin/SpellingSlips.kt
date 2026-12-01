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

/**
 * Two kinds of misspelling the tap reader cannot fix on its own, both from David's messages (TypeBetter,
 * 2026-12-01), both English only.
 *
 * - [contractionSlip]: a contraction typed without its apostrophe *and* with one finger slip
 *   (`shpuldnt` → shouldn't, `dpnt` → don't, `didnr` → didn't). Two edits from the dictionary word, so the
 *   one-edit reader finds nothing, and the tap reader reads one letter per tap and has no apostrophe to
 *   put back. Matched against the dictionary's contractions with the apostrophe taken out, one finger slip
 *   away: a neighbouring key, a letter left out or doubled, a neighbour added, two letters swapped.
 * - [vowelSlip]: one vowel written for another, the way the word sounds (`sentance` → sentence,
 *   `seperate` → separate, `definately` → definitely), not in the last letter. One edit away, so it is offered, but the taps say the
 *   finger was nowhere near the right key (a and e are four keys apart), so the tap gate refuses to swap
 *   it. That gate is right about fingers and wrong about spelling: here the finger hit exactly the key
 *   the writer meant.
 *
 * Both are swapped on Space only when they are the one reading of their kind: [contractionSlip] when nothing
 * else is one edit away, [vowelSlip] when no other dictionary word is one vowel away and nothing else is
 * already being swapped in (another one-edit word the tap gate refused does not stop it). Measured in
 * `SpellingSlipEvalTest`, against German words the English list lacks (the stand-ins for names and jargon).
 */
internal object SpellingSlips {

    /** A contraction (or the replacement of a vowel slip) must be at least this common to be swapped in. */
    const val MIN_FREQ = AutoCommitGate.MIN_FREQ

    /** The bare spelling of a contraction must be at least this long: `im`, `id` are two letters of anything. */
    const val CONTRACTION_MIN_LEN = 4

    /** A vowel slip needs this many letters: shorter words are one vowel from too many others. */
    const val VOWEL_MIN_LEN = 5

    private const val VOWELS = "aeiouy"

    /**
     * A spelling without its apostrophe that the word list holds only because the corpus behind it wrote it
     * that way (`didnt` 209, `shouldnt` 164) is taken for the contraction when the contraction is at least
     * this much more common (on the list's log scale, 15 points ≈ 4.5×). `well`, `were`, `hell`, `shed` and
     * `shell` are words of their own and stay out.
     */
    const val ALIAS_MARGIN = 15

    /** The dictionary's contractions keyed by their spelling without the apostrophe. Build once per word list. */
    class ContractionIndex(freq: Map<String, Int>) {
        internal val byBare: Map<String, String>

        /** The spellings without an apostrophe that the word list holds but that stand for the contraction. */
        internal val aliases: Set<String>

        init {
            val m = HashMap<String, String>()
            val a = HashSet<String>()
            for ((w, f) in freq) {
                if (f < MIN_FREQ || w.count { it == '\'' } != 1) continue
                if (!w.all { it in 'a'..'z' || it == '\'' }) continue
                if (CONTRACTION_ENDINGS.none { w.endsWith(it) }) continue
                val bare = w.replace("'", "")
                if (bare.length < CONTRACTION_MIN_LEN) continue
                val bareFreq = freq[bare]
                if (bareFreq != null && f - bareFreq < ALIAS_MARGIN) continue
                val old = m[bare]
                if (old == null || (freq[old] ?: 0) < f) m[bare] = w
                if (bareFreq != null) a += bare
            }
            byBare = m
            aliases = a
        }
    }

    private val CONTRACTION_ENDINGS = listOf("n't", "'re", "'ve", "'ll", "'m", "'d")

    class Reading(val word: String, val autoCommit: Boolean)

    /**
     * The contraction [typed] (folded, lowercase, not a dictionary word, no apostrophe) is one finger slip
     * from with its apostrophe left out, or null. Swapped on Space (not at Cautious) when it is the only
     * one and [nearOtherWord] is false: no dictionary word one edit from what was typed, other than the
     * apostrophe-less [ContractionIndex.aliases] (`shpuldnt` is one edit from `shouldnt`, which is the word list's
     * spelling of shouldn't, not a word of its own).
     */
    fun contractionSlip(
        typed: String,
        index: ContractionIndex,
        sqDistance: (Char, Char) -> Float?,
        strength: AutoCorrectStrength,
        nearOtherWord: Boolean,
    ): Reading? {
        if (typed.length < CONTRACTION_MIN_LEN - 1 || !typed.all { it in 'a'..'z' }) return null
        if (typed in index.byBare) return null // the plain apostrophe case, handled where it always was
        val found = sortedSetOf<String>()
        for (bare in fingerSlipsBack(typed, sqDistance)) index.byBare[bare]?.let { found += it }
        if (found.isEmpty()) return null
        val auto = strength != AutoCorrectStrength.CAUTIOUS && !nearOtherWord && found.size == 1
        return Reading(found.first(), auto)
    }

    /**
     * Every word a finger could have meant when it typed [typed] with one slip: each letter put back on a
     * neighbouring key, a letter put back in (any letter), a letter taken out, two neighbours swapped back.
     */
    private fun fingerSlipsBack(typed: String, sqDistance: (Char, Char) -> Float?): Set<String> = buildSet {
        for (i in typed.indices) {
            val c = typed[i]
            for (k in 'a'..'z') {
                if (k == c) continue
                val d = sqDistance(c, k) ?: continue
                if (d <= ContextualFixes.NEIGHBOUR_SQ_DIST) add(typed.substring(0, i) + k + typed.substring(i + 1))
            }
            add(typed.removeRange(i, i + 1))
            if (i + 1 < typed.length) add(typed.substring(0, i) + typed[i + 1] + typed[i] + typed.substring(i + 2))
        }
        for (i in 0..typed.length) for (k in 'a'..'z') add(typed.substring(0, i) + k + typed.substring(i))
        remove(typed)
    }

    /**
     * The word [typed] (folded, lowercase, not a dictionary word) is with one vowel written for another, or
     * null. Swapped on Space (not at Cautious) when it is the only dictionary word one vowel away, at least
     * [MIN_FREQ] common, the typed word has [VOWEL_MIN_LEN]+ letters, and [othersWouldCommit] is false.
     * Offered otherwise. A word the typed one only starts (`sentanc` is not finished) is no slip: the caller
     * passes [isPrefixOfWord].
     */
    fun vowelSlip(
        typed: String,
        freq: Map<String, Int>,
        strength: AutoCorrectStrength,
        othersWouldCommit: Boolean,
        isPrefixOfWord: Boolean,
    ): Reading? {
        if (typed.length < VOWEL_MIN_LEN || !typed.all { it in 'a'..'z' }) return null
        val found = ArrayList<String>(2)
        val chars = typed.toCharArray()
        for (i in chars.indices) {
            val original = chars[i]
            if (original !in VOWELS) continue
            // Not the last letter: endings are where other languages differ from English most (`athene`,
            // `stola`, `seminare`); measured, the last letter added 0.09 % harm for 7 % more fixes.
            if (i == chars.lastIndex) continue
            for (v in VOWELS) {
                if (v == original) continue
                chars[i] = v
                val cand = String(chars)
                if (cand in freq) found += cand
            }
            chars[i] = original
        }
        if (found.isEmpty()) return null
        val best = found.maxWith(compareBy<String> { freq[it] ?: 0 }.thenByDescending { it })
        val auto = strength != AutoCorrectStrength.CAUTIOUS && !othersWouldCommit && !isPrefixOfWord &&
            found.size == 1 && (freq[best] ?: 0) >= MIN_FREQ
        return Reading(best, auto)
    }
}
