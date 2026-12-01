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

/**
 * Two words typed without the space between them (TypeBetter, 2026-12-01): `ismade` for "is made".
 *
 * The space bar is the widest key, yet a thumb that lands on the bottom edge of `c`, `v`, `b` or `n`
 * leaves it out. What remains is not a word, and every reader the keyboard had looks for *one* word near
 * it: `ismade` is two letters from `made`, `image` and `shade`, so those were offered and nothing was
 * swapped. The right reading is obvious to a person and cheap to find: cut the typed word in two where
 * both halves are dictionary words, and ask the English word-pair table (`en_bigrams.txt`) whether people
 * actually write that pair.
 *
 * **Offered** (right behind the typed word, or behind the first fix when an everyday word is one edit away
 * and the split is not swapped or held) whenever the pair is in the table and the typed word does not start
 * an everyday word. A cut the table has never seen (`silver quill`, `twin haven`, `ni ah`) is not offered
 * at all: most of those are names and compound words the user meant as one, and the rest are noise.
 *
 * **Swapped in on Space** only when all of this holds ([Limits]):
 * - the typed word has at least four letters and does not start an everyday word (a half-typed word, or a
 *   word missing its last letters, `therefor` for therefore, is not two words; a rare one, `wearer` behind
 *   `weare`, does not count, [COMPETING_WORD_FREQ]);
 * - one half is an everyday word ([Limits.commonPartFreq]: `is`, `the`, `to`, `you`): a missed space
 *   almost always sits next to one, while compound words people write as one (`workaround`, `homebrew`)
 *   are two content words;
 * - the best cut is well ahead of the next ([RUNNER_UP_RATIO]), so the keyboard is not guessing;
 * - when an everyday word is also one edit away (`tothe` is one letter from `tithe`, `canyou` from
 *   `canyon`), the pair has to be very common ([Limits.pairCountWithNearWord]); and
 * - a one-letter half (`a`, `i`) needs a common pair, and a very common one when an everyday word is one
 *   edit away ([Limits.pairCountSingleLetterWithNearWord]): `alot` is "a lot", not `slot`, but `ineed`
 *   could be `indeed`, so that one is offered, not swapped.
 *
 * Never swapped at Cautious. English only: the pair table is English. The typed word has already been
 * judged unknown in every keyboard language and in the user's own words before this is asked. Measured in
 * `MissingSpaceEvalTest`.
 */
internal object MissingSpaceGate {

    /** A cut of the typed word into [left] and [right] (both folded), seen [count] times as a pair. */
    data class Split(val left: String, val right: String, val count: Long) {
        val text: String get() = "$left $right"
    }

    /**
     * [autoCommit]: Space writes the split. [contested]: not swapped, but the pair is common enough that no
     * other fix may be swapped in either (`iwant` is "I want" or `want`; `ineed` is "I need" or `indeed`):
     * both are offered, the split first, and the word stands as typed until the user picks.
     */
    data class Verdict(
        val split: Split,
        val autoCommit: Boolean,
        val contested: Boolean = false,
        /** An everyday word is one edit away: a split not swapped or held goes behind that fix. */
        val nearWordCompetes: Boolean = false,
    )

    data class Limits(
        /** The more common half needs at least this dictionary frequency. */
        val commonPartFreq: Int,
        /** Pair count needed when a dictionary word is one edit from the typed word. */
        val pairCountWithNearWord: Long,
        /** Pair count needed when one half is a single letter. */
        val pairCountSingleLetter: Long,
        /**
         * Pair count needed when one half is a single letter *and* an everyday word is one edit away: only
         * pairs written all the time ("a lot", "I know", "I want") beat `slot`, `know` and `want` there.
         */
        val pairCountSingleLetterWithNearWord: Long,
    ) {
        /** A pair this common is never beaten by a one-word fix: if it is not swapped, nothing is. */
        val contestedPairCount: Long get() = minOf(pairCountWithNearWord, pairCountSingleLetter)
    }

    val BALANCED = Limits(
        commonPartFreq = 252, pairCountWithNearWord = 500, pairCountSingleLetter = 300,
        pairCountSingleLetterWithNearWord = 1500,
    )
    val AGGRESSIVE = Limits(
        commonPartFreq = 250, pairCountWithNearWord = 300, pairCountSingleLetter = 200,
        pairCountSingleLetterWithNearWord = 1000,
    )

    fun limitsFor(strength: AutoCorrectStrength): Limits? = when (strength) {
        AutoCorrectStrength.CAUTIOUS -> null
        AutoCorrectStrength.BALANCED -> BALANCED
        AutoCorrectStrength.AGGRESSIVE -> AGGRESSIVE
    }

    /**
     * A word the taps read cleanly (within the tap budget, [AutoCommitGate.allows]) wins over the split when
     * it is at least this common (`without` for `withour`, `today` for `tosay`); a rarer one (`tithe` for
     * `tothe`, `canyon` for `canyou`) does not.
     */
    const val TAP_READING_FREQ = 230

    /** Shortest typed word Space may split. */
    const val MIN_AUTO_LENGTH = 4

    /** Shortest typed word that is looked at at all (`isa` → "is a" is offered). */
    const val MIN_LENGTH = 3

    /** Longer than this is a pasted run, not a word with a space missing. */
    const val MAX_LENGTH = 24

    /**
     * A dictionary word one edit away, or a longer word the typed one starts, competes with the split only
     * from this frequency up (everyday words); rarer ones (`lemme`, `wearer`) are ignored.
     */
    const val COMPETING_WORD_FREQ = 170

    /** The best cut has to be seen this many times more often than the next best. */
    const val RUNNER_UP_RATIO = 4

    /** The only one-letter words a cut may produce. */
    private val SINGLE_LETTER_WORDS = setOf("a", "i")

    /**
     * Every cut of [typed] into two dictionary words that the pair table has seen, most common first.
     *
     * @param typed the typed word, folded (lower case).
     * @param freqOf the dictionary frequency of a folded word, null when it is not a word.
     * @param pairCount how often the pair table saw `"left right"`, 0 when never.
     */
    fun splits(typed: String, freqOf: (String) -> Int?, pairCount: (String) -> Long): List<Split> {
        if (typed.length !in MIN_LENGTH..MAX_LENGTH || !typed.all { it.isLetter() }) return emptyList()
        val out = ArrayList<Split>(2)
        for (cut in 1 until typed.length) {
            val left = typed.substring(0, cut)
            val right = typed.substring(cut)
            if (!isPart(left, freqOf) || !isPart(right, freqOf)) continue
            val count = pairCount("$left $right")
            if (count > 0) out += Split(left, right, count)
        }
        // Most common pair first; on a tie, the cut whose rarer half is more common.
        out.sortWith(
            compareByDescending<Split> { it.count }
                .thenByDescending { minOf(freqOf(it.left) ?: 0, freqOf(it.right) ?: 0) },
        )
        return out
    }

    private fun isPart(part: String, freqOf: (String) -> Int?): Boolean =
        freqOf(part) != null && (part.length > 1 || part in SINGLE_LETTER_WORDS)

    /**
     * The cut to offer for [typed], and whether Space may write it; null when there is none.
     *
     * @param typed the typed word, folded (lower case).
     * @param nearWordFreq the frequency of the most common dictionary word one edit from [typed], 0 when none.
     * @param topCompletionFreq the frequency of the most common longer word [typed] starts, 0 when none
     *  ([Int.MAX_VALUE] for a word of the user's own).
     */
    fun judge(
        typed: String,
        freqOf: (String) -> Int?,
        pairCount: (String) -> Long,
        nearWordFreq: Int,
        topCompletionFreq: Int,
        strength: AutoCorrectStrength,
    ): Verdict? {
        // A rare word one edit away (`lemme` for `letme`) or a rare longer word (`wearer` for `weare`) says
        // little against a pair as common as "let me" or "we are"; an everyday one (`therefore` for
        // `therefor`, `indeed` for `ineed`) does.
        val hasNearWord = nearWordFreq >= COMPETING_WORD_FREQ
        // A word that starts an everyday word is most likely that word, half typed (`thei` → their, `toget`
        // → together) or missing its end (`therefor`): no split is offered at all, so the completions and
        // the fix keep their places.
        if (topCompletionFreq >= COMPETING_WORD_FREQ) return null
        val all = splits(typed, freqOf, pairCount)
        val best = all.firstOrNull() ?: return null
        val limits = limitsFor(strength) ?: return Verdict(
            best, autoCommit = false, contested = best.count >= BALANCED.contestedPairCount,
            nearWordCompetes = hasNearWord,
        )
        val runnerUp = all.getOrNull(1)?.count ?: 0L
        val leftFreq = freqOf(best.left) ?: 0
        val rightFreq = freqOf(best.right) ?: 0
        val singleLetter = best.left.length == 1 || best.right.length == 1
        val auto = typed.length >= MIN_AUTO_LENGTH &&
            maxOf(leftFreq, rightFreq) >= limits.commonPartFreq &&
            runnerUp * RUNNER_UP_RATIO <= best.count &&
            (!hasNearWord || best.count >= limits.pairCountWithNearWord) &&
            (
                !singleLetter ||
                    best.count >= if (hasNearWord) limits.pairCountSingleLetterWithNearWord else limits.pairCountSingleLetter
                )
        return Verdict(
            best, auto, contested = !auto && best.count >= limits.contestedPairCount, nearWordCompetes = hasNearWord,
        )
    }
}
