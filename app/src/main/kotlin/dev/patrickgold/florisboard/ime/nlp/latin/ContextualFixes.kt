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
 * Two corrections the edit-distance readers cannot make, both English only (TypeBetter, 2026-11-24:
 * "dor siezers" was left alone — `dor` is in the word list, `siezers` is three edits from `seizures`).
 *
 * - [realWordFix]: a word the dictionary knows, but only barely, one neighbouring key away from a much
 *   more common word that the previous word is constantly followed by (`responsible dor` → `for`). The
 *   corpus behind `en.json` is film subtitles, so it holds thousands of rare strings (`dor`, `thar`,
 *   `yiu`, `tet`) that are far more often a slip than a word. The typed word is never touched when the
 *   bigram table has *ever* seen it after the previous word.
 * - [soundAlikes]: a word spelled the way it sounds, with the consonants right and the vowels wrong
 *   (`siezers`, `definately`, `seperate`). Matched on the consonant skeleton, so the distance does not
 *   matter, only that the consonants agree.
 *
 * Pure functions over the dictionary, the bigram counts and the key geometry, so the rules are measured
 * in `ContextualFixesTest` from the shipped files, not from a copy.
 */
internal object ContextualFixes {

    /** The one language whose bigram table and vowel set these rules were measured on. */
    const val LANG = "en"

    // ── Real-word fix ────────────────────────────────────────────────────────────────────────────

    /**
     * A typed word this common or more is taken as meant, whatever the context says. Below it, a word is
     * judged against its one-key neighbours by [RealWordModel] (TypeBetter, 2026-12-01: `cam` 204 and
     * `ans` 175 were left alone under the old cap of 170). `has`/`had`, `it`/`if`, `in`/`on` sit above it:
     * both readings are everyday words and one previous word cannot tell them apart.
     */
    const val COMMON_TYPED_FREQ = 230

    /** A replacement must be at least this common to be offered or swapped in; rarer is corpus noise. */
    const val MIN_REPLACEMENT_FREQ = AutoCommitGate.MIN_FREQ

    /**
     * How many times likelier (as a natural log) the neighbour must be than the typed word, after the
     * previous word, before it is offered in the strip (e^3 ≈ 20×).
     */
    const val OFFER_GAIN = 3.0

    /**
     * The bar for swapping it in on Space at [AutoCorrectStrength.BALANCED]: e^6 ≈ 400× when the table
     * knows the previous word, e^4.5 ≈ 90× when it does not (only the word list speaks then, and it can
     * only say how common each word is: `typed cam` → `can`, 150× as common). Measured in RealWordEvalTest.
     */
    const val AUTO_GAIN_KNOWN = 6.0
    const val AUTO_GAIN_UNKNOWN = 4.5

    /** The same at [AutoCorrectStrength.AGGRESSIVE]. */
    const val AGGRESSIVE_GAIN_KNOWN = 4.5
    const val AGGRESSIVE_GAIN_UNKNOWN = 3.5

    /**
     * Squared key-width distance within which two keys count as neighbours. KeyProximityInfo divides both
     * axes by the key width, so on a phone a key one row up is ~1.4–1.6 widths away (squared ~2.0–2.5)
     * and a diagonal neighbour a little more; 2.6 takes in the row above and below, not two keys across.
     */
    const val NEIGHBOUR_SQ_DIST = 2.6f

    class Fix(val word: String, val autoCommit: Boolean)

    /**
     * The more likely word [typed] (folded, lowercase, a dictionary word) was meant to be after [prev], or
     * null. A noisy-channel choice: every word one neighbouring key away is scored by [model] after [prev],
     * and the best one wins only when it beats the typed word by [OFFER_GAIN] (shown) or the strength's
     * auto gain (swapped on Space).
     *
     * [bigramCount] is the raw count of a pair key (see [RealWordModel.pairCount]), [continuations] what the
     * table knows about [prev]'s followers, [sqDistance] the key geometry (null when a key is unknown, which
     * rules the substitution out). The typed word is never touched when the table has *ever* seen it after
     * [prev], or when it and the neighbour are two spellings or two endings of one word (see [isVariant]).
     */
    fun realWordFix(
        typed: String,
        prev: String?,
        freq: Map<String, Int>,
        model: RealWordModel,
        bigramCount: (String) -> Long,
        continuations: (String) -> NgramIndex.Continuations,
        sqDistance: (Char, Char) -> Float?,
        strength: AutoCorrectStrength,
    ): Fix? {
        if (prev == null) return null
        val (word, gain) = bestNeighbour(typed, prev, freq, model, bigramCount, continuations, sqDistance) ?: return null
        if (gain < OFFER_GAIN) return null
        val known = RealWordModel.after(continuations, prev).total > 0L
        val auto = when (strength) {
            AutoCorrectStrength.CAUTIOUS -> false
            AutoCorrectStrength.BALANCED -> gain >= if (known) AUTO_GAIN_KNOWN else AUTO_GAIN_UNKNOWN
            AutoCorrectStrength.AGGRESSIVE -> gain >= if (known) AGGRESSIVE_GAIN_KNOWN else AGGRESSIVE_GAIN_UNKNOWN
        }
        return Fix(word, auto)
    }

    /**
     * The best one-key neighbour of [typed] after [prev] (null: how common the words are, nothing else) and how
     * much (natural log) it beats [typed]; null when [typed] is not a candidate or nothing is near it.
     */
    private fun bestNeighbour(
        typed: String,
        prev: String?,
        freq: Map<String, Int>,
        model: RealWordModel,
        bigramCount: (String) -> Long,
        continuations: (String) -> NgramIndex.Continuations,
        sqDistance: (Char, Char) -> Float?,
    ): Pair<String, Double>? {
        if (typed.length < 2 || typed.any { !it.isLetter() }) return null
        val typedFreq = freq[typed] ?: return null
        if (typedFreq >= COMMON_TYPED_FREQ) return null
        fun pairs(word: String) = if (prev != null) RealWordModel.pairCount(bigramCount, prev, word) else 0L
        if (pairs(typed) > 0L) return null

        val after = if (prev != null) RealWordModel.after(continuations, prev) else NgramIndex.Continuations.NONE
        val typedScore = model.logP(typed, 0L, after)
        var best: String? = null
        var bestScore = Double.NEGATIVE_INFINITY
        val chars = typed.toCharArray()
        for (i in chars.indices) {
            val original = chars[i]
            for (c in 'a'..'z') {
                if (c == original) continue
                val d = sqDistance(original, c) ?: continue
                if (d > NEIGHBOUR_SQ_DIST) continue
                chars[i] = c
                val cand = String(chars)
                chars[i] = original
                if ((freq[cand] ?: 0) < MIN_REPLACEMENT_FREQ) continue
                if (isVariant(typed, cand, i)) continue
                val score = model.logP(cand, pairs(cand), after)
                if (score > bestScore || (score == bestScore && cand < (best ?: cand))) {
                    best = cand
                    bestScore = score
                }
            }
        }
        return best?.let { it to bestScore - typedScore }
    }

    // ── Offers while editing, or with no word in front ───────────────────────────────────────────

    /** The words around the one being written: [inWord] when the cursor stands inside it. */
    class Around(val before: String?, val next: String?, val inWord: Boolean)

    /**
     * What stands around the word at the cursor, from the text on both sides of it. [Around.before] is null at
     * the start of a sentence, clause or line; [Around.next] is the word after it, when only spaces part them.
     */
    fun around(textBefore: CharSequence, textAfter: CharSequence): Around {
        fun isPart(c: Char) = DictFold.isWordChar(c) || c == '\'' || c == '’'
        fun bare(word: CharSequence): String? =
            word.toString().replace('’', '\'').trim('\'').takeIf { it.isNotEmpty() && it.first().isLetter() }

        val head = textBefore.toString().dropLastWhile { isPart(it) }
        val trimmed = head.trimEnd()
        val before = if ('\n' in head.substring(trimmed.length)) null else bare(trimmed.takeLastWhile { isPart(it) })
        val inWord = textAfter.isNotEmpty() && isPart(textAfter.first())
        val tail = textAfter.toString().dropWhile { isPart(it) }
        val rest = tail.trimStart(' ')
        val next = if (rest.length < tail.length) bare(rest.takeWhile { isPart(it) }) else null
        return Around(before, next, inWord)
    }

    /**
     * A word to offer, never to swap in, where [realWordFix] cannot speak: at the start of a sentence, or on
     * going back into a word that has another one after it (`Foe| example` → for). With a [next] word both
     * sides are asked ([NextWordCheck.readings]); without one, only what is in front.
     */
    fun offer(
        typed: String,
        before: String?,
        next: String?,
        freq: Map<String, Int>,
        model: RealWordModel,
        bigramCount: (String) -> Long,
        continuations: (String) -> NgramIndex.Continuations,
        sqDistance: (Char, Char) -> Float?,
    ): String? {
        if ((freq[typed] ?: return null) >= COMMON_TYPED_FREQ) return null
        if (next != null) {
            return NextWordCheck.readings(before, typed, next, freq, model, bigramCount, continuations, sqDistance)
                .filter { it.gain >= OFFER_GAIN }
                .maxByOrNull { it.gain }
                ?.word
        }
        return bestNeighbour(typed, before, freq, model, bigramCount, continuations, sqDistance)
            ?.takeIf { it.second >= OFFER_GAIN }
            ?.first
    }

    /**
     * Two words that differ at [at] only as two spellings or two forms of one word: `s`/`z`
     * (`apologised`/`apologized`) or a different ending on a stem of four letters or more (`denies`/`denied`,
     * `employers`/`employees`). Both are written on purpose, and one previous word cannot say which.
     */
    fun isVariant(typed: String, cand: String, at: Int): Boolean {
        val a = typed[at]
        val b = cand[at]
        if ((a == 's' && b == 'z') || (a == 'z' && b == 's')) return true
        return at >= 4 && at >= typed.length - 2
    }

    // ── Contractions ─────────────────────────────────────────────────────────────────────────────

    /** The endings that make a contraction rather than a possessive. */
    private val CONTRACTION_ENDINGS = listOf("n't", "'re", "'ve", "'ll", "'m", "'d")

    /**
     * How many times likelier (natural log) the apostrophe form must be than the bare spelling, after the
     * previous word, to be swapped in on Space (e^2 ≈ 7×), at every strength, as the hand-kept list was:
     * leaving the apostrophe out is the commonest way to type a contraction on a phone, and Cautious
     * should not leave `Dont` at the start of a sentence. Measured in RealWordEvalTest.
     */
    const val CONTRACTION_GAIN = 2.0

    /**
     * Whether [bare] (folded, typed without an apostrophe) may be swapped for [form] (folded, from the
     * dictionary, one apostrophe added) on Space, English only.
     *
     * Every contraction qualifies (`didnt`, `youre`, `ill`, `were`, …), and a `'s` form when it is
     * the more common spelling of the two (`thats`, `todays`, not `states` or `years`, which are plurals far
     * more often than possessives). A bare spelling the dictionary does not have is always swapped. One that
     * it has is swapped only when [model] finds the apostrophe form clearly likelier after [prev] (null at
     * the start of a sentence, which leaves the word list to decide): `think ill` → `think I'll`, but `very ill`,
     * `we were` and a sentence opening `Well` stay as typed. (`its`/`it's` are equally common, so the
     * keyboard only offers that one.)
     */
    fun mayRestoreContraction(
        bare: String,
        form: String,
        prev: String?,
        freq: Map<String, Int>,
        model: RealWordModel,
        bigramCount: (String) -> Long,
        continuations: (String) -> NgramIndex.Continuations,
    ): Boolean {
        val formFreq = freq[form] ?: return false
        val bareFreq = freq[bare] ?: return true
        if (CONTRACTION_ENDINGS.none { form.endsWith(it) } && formFreq < bareFreq) return false
        val after = if (prev != null) RealWordModel.after(continuations, prev) else NgramIndex.Continuations.NONE
        fun score(w: String) = model.logP(w, if (prev != null) RealWordModel.pairCount(bigramCount, prev, w) else 0L, after)
        val gain = score(form) - score(bare)
        return gain >= CONTRACTION_GAIN
    }

    // ── Sound-alike fallback ─────────────────────────────────────────────────────────────────────

    /** Shorter words have too few consonants for the skeleton to say anything. */
    const val SOUND_MIN_LEN = 5

    /** Most letters the typed word and the match may differ by, transpositions counting once. */
    const val SOUND_MAX_EDITS = 3

    /** How many sound-alikes the strip is offered. */
    const val SOUND_MAX_OFFERS = 2

    /** Only words this common are offered at all; rarer ones are mostly corpus noise. */
    const val SOUND_MIN_FREQ = 120

    /** Most letters (as a multiset) the typed word and an auto-committed match may differ by. */
    const val SOUND_AUTO_MAX_LETTER_DIFF = 2

    private const val VOWELS = "aeiouy"

    /** [word] without its vowels and with doubled letters collapsed: `seizures` and `siezers` → `szrs`. */
    fun skeleton(word: String): String {
        val sb = StringBuilder(word.length)
        for (ch in word) {
            if (ch in VOWELS) continue
            if (sb.isNotEmpty() && sb[sb.length - 1] == ch) continue
            sb.append(ch)
        }
        return sb.toString()
    }

    private fun keyOf(word: String): String = word[0] + "|" + skeleton(word)

    /** Dictionary words grouped by first letter and [skeleton]. Build once per dictionary. */
    class SoundIndex(freq: Map<String, Int>) {
        internal val groups: Map<String, List<String>> = HashMap<String, MutableList<String>>().also { m ->
            for ((w, f) in freq) {
                if (f < SOUND_MIN_FREQ || w.length < SOUND_MIN_LEN - 1 || !w.all { it in 'a'..'z' }) continue
                m.getOrPut(keyOf(w)) { ArrayList(2) }.add(w)
            }
        }
    }

    class SoundReading(val words: List<String>, val autoCommit: Boolean)

    /**
     * Words [typed] (folded, lowercase, not itself a dictionary word) may be a sound-alike spelling of,
     * best first, and whether the first may be swapped in on Space.
     *
     * Auto-commit is for the case where nothing else would be: the caller passes [othersWouldCommit] and
     * [distance1Empty]. Then it needs exactly one common match, at most one letter longer or shorter, that
     * differs from the typed word by at most [SOUND_AUTO_MAX_LETTER_DIFF] letters as a multiset. Measured
     * on German words the English dictionary lacks, the rule changes about 0.6 % that nothing else would
     * have (asserted under 1 % in `ContextualFixesTest`).
     */
    fun soundAlikes(
        typed: String,
        index: SoundIndex,
        freq: Map<String, Int>,
        strength: AutoCorrectStrength,
        othersWouldCommit: Boolean,
        distance1Empty: Boolean,
    ): SoundReading {
        if (typed.length < SOUND_MIN_LEN || !typed.all { it in 'a'..'z' }) return SoundReading(emptyList(), false)
        val group = index.groups[keyOf(typed)] ?: return SoundReading(emptyList(), false)
        val scored = group
            .filter { it != typed && kotlin.math.abs(it.length - typed.length) <= 2 }
            .map { it to osaDistance(typed, it) }
            .filter { it.second <= SOUND_MAX_EDITS }
            .sortedWith(compareBy<Pair<String, Int>> { it.second }.thenByDescending { freq[it.first] ?: 0 }.thenBy { it.first })
        if (scored.isEmpty()) return SoundReading(emptyList(), false)
        val words = scored.map { it.first }
        val strong = words.filter { w ->
            (freq[w] ?: 0) >= AutoCommitGate.MIN_FREQ &&
                kotlin.math.abs(w.length - typed.length) <= 1 &&
                letterDifference(typed, w) <= SOUND_AUTO_MAX_LETTER_DIFF
        }
        val auto = strength != AutoCorrectStrength.CAUTIOUS && !othersWouldCommit && distance1Empty &&
            strong.size == 1
        val ordered = if (auto) listOf(strong[0]) + (words - strong[0]) else words
        return SoundReading(ordered.take(SOUND_MAX_OFFERS), auto)
    }

    /** Optimal-string-alignment distance: insert, delete, substitute, swap two neighbours. */
    fun osaDistance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
                d[i][j] = v
            }
        }
        return d[a.length][b.length]
    }

    /** Size of the symmetric difference of the two words' letter multisets. */
    fun letterDifference(a: String, b: String): Int {
        val counts = IntArray(26)
        for (ch in a) if (ch in 'a'..'z') counts[ch - 'a']++
        for (ch in b) if (ch in 'a'..'z') counts[ch - 'a']--
        return counts.sumOf { kotlin.math.abs(it) }
    }
}
