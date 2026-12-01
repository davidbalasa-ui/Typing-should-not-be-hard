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
 * The word after a word says what that word was (TypeBetter, 2026-12-01). From David's own messages: "go back
 * and fox a letter", "its been typed", "Ill do that later", "ans didn't". When Space ends `fox`, only the
 * word before it is known, and "and fox" is ordinary English. One word later the sentence has decided:
 * "fox a letter" is not English, "fix a letter" is. So once the next word is finished, the word before it is
 * judged again with both neighbours, and replaced when the other reading is far likelier.
 *
 * English only. The same model as [ContextualFixes.realWordFix] ([RealWordModel] over the shipped word list
 * and bigram table), asked about two pairs instead of one:
 *
 *     score(x) = log P(x | before) + log P(next | x)
 *
 * for the typed word and for every reading of it a finger could have meant:
 *
 * - **one neighbouring key** away (`fox` → fix, `tk` → to, `ans` → and), a dictionary word of frequency 170+,
 *   not just another spelling or ending of the same word ([ContextualFixes.isVariant]);
 * - **the apostrophe left out** (`its` → it's, `ill` → I'll, `were` → we're): the word with one apostrophe
 *   put back, when the word list has that form.
 *
 * The typed word is replaced when a reading beats it by that kind's margin ([APOSTROPHE_GAIN], [KEY_GAIN]).
 * A neighbouring-key reading is only considered for a typed word under frequency 230, as at Space: between
 * two everyday words (`if`/`of`, `out`/`our`) one word on each side is not enough, and on the measurements it
 * fixed nothing that the cost was worth. The margins were chosen on `NextWordEvalTest`, which judges every
 * three-word run of the shipped trigram table with that run's pairs taken out of the bigram table first.
 *
 * Never when the table has seen the typed word on both sides (`before word` and `word next`): two attested
 * pairs are English whatever the model's arithmetic says.
 */
internal object NextWordCheck {

    /** A neighbouring-key reading is only considered for a typed word rarer than this (as at Space). */
    const val KEY_TYPED_MAX_FREQ = ContextualFixes.COMMON_TYPED_FREQ

    /**
     * How many times likelier (natural log), over both pairs, a neighbouring-key reading must be than the
     * typed word: e^8 (about 3,000×) at Balanced, e^7 at Aggressive. Measured with each run's pairs taken out
     * of the table entirely, 0.22 % of correctly typed rare words were changed at e^8 (rare words are about a
     * ninth of all words), and 39 % of slips were fixed; where the table holds the pairs, 89 %.
     */
    const val KEY_GAIN = 8.0
    const val AGGRESSIVE_KEY_GAIN = 7.0

    /**
     * The same for an apostrophe put back (`its` → it's): e^2 (7×), the margin the Space rule uses for the
     * word before ([ContextualFixes.CONTRACTION_GAIN]), at Balanced and Aggressive.
     */
    const val APOSTROPHE_GAIN = ContextualFixes.CONTRACTION_GAIN

    /** A reading must be at least this common; rarer is corpus noise. */
    const val MIN_READING_FREQ = AutoCommitGate.MIN_FREQ

    /** The endings that make a contraction rather than a possessive. */
    private val CONTRACTION_ENDINGS = listOf("n't", "'re", "'ve", "'ll", "'m", "'d")

    class Reading(val word: String, val gain: Double, val apostrophe: Boolean)

    /**
     * The word [typed] (folded, lowercase, a dictionary word) should be, given [before] (the word in front
     * of it, null at the start of a sentence) and [next] (the word finished after it, folded), or null to
     * leave it. [bigramCount], [continuations] and [sqDistance] as in [ContextualFixes.realWordFix].
     */
    fun judge(
        before: String?,
        typed: String,
        next: String,
        freq: Map<String, Int>,
        model: RealWordModel,
        bigramCount: (String) -> Long,
        continuations: (String) -> NgramIndex.Continuations,
        sqDistance: (Char, Char) -> Float?,
        strength: AutoCorrectStrength,
    ): String? {
        if (strength == AutoCorrectStrength.CAUTIOUS) return null
        val keyGain = if (strength == AutoCorrectStrength.AGGRESSIVE) AGGRESSIVE_KEY_GAIN else KEY_GAIN
        return readings(before, typed, next, freq, model, bigramCount, continuations, sqDistance)
            .filter { it.gain >= if (it.apostrophe) APOSTROPHE_GAIN else keyGain }
            .maxByOrNull { it.gain }
            ?.word
    }

    /**
     * The best apostrophe reading and the best neighbouring-key reading of [typed] between [before] and
     * [next] (each when there is one), with how much (natural log) each beats what was typed. Empty when the
     * table has seen [typed] on both sides.
     */
    fun readings(
        before: String?,
        typed: String,
        next: String,
        freq: Map<String, Int>,
        model: RealWordModel,
        bigramCount: (String) -> Long,
        continuations: (String) -> NgramIndex.Continuations,
        sqDistance: (Char, Char) -> Float?,
    ): List<Reading> {
        if (typed.length < 2 || next.isEmpty() || !typed.all { it in 'a'..'z' }) return emptyList()
        if (!next.all { it.isLetter() || it == '\'' || it == '’' }) return emptyList()
        val typedFreq = freq[typed] ?: return emptyList()
        val seenBefore = before != null && RealWordModel.pairCount(bigramCount, before, typed) > 0L
        val seenAfter = RealWordModel.pairCount(bigramCount, typed, next) > 0L
        if (seenBefore && seenAfter) return emptyList()

        val afterBefore = if (before != null) RealWordModel.after(continuations, before) else NgramIndex.Continuations.NONE
        fun score(x: String): Double {
            val left = model.logP(x, if (before != null) RealWordModel.pairCount(bigramCount, before, x) else 0L, afterBefore)
            if (left == Double.NEGATIVE_INFINITY) return left
            val right = model.logP(next, RealWordModel.pairCount(bigramCount, x, next), RealWordModel.after(continuations, x))
            return left + right
        }
        val typedScore = score(typed)
        fun best(cands: Sequence<String>): Pair<String, Double>? {
            var word: String? = null
            var top = Double.NEGATIVE_INFINITY
            for (cand in cands) {
                if ((freq[cand] ?: 0) < MIN_READING_FREQ) continue
                val s = score(cand)
                if (s > top || (s == top && cand < (word ?: cand))) {
                    word = cand
                    top = s
                }
            }
            return word?.let { it to top - typedScore }
        }

        val out = ArrayList<Reading>(2)
        // The apostrophe put back. A `'s` form only when it is the commoner spelling (`thats`, not `peoples`
        // or `years`, which are plurals far more often than possessives), as at Space.
        best((1 until typed.length).asSequence()
            .map { typed.substring(0, it) + "'" + typed.substring(it) }
            .filter { form -> CONTRACTION_ENDINGS.any { form.endsWith(it) } || (freq[form] ?: 0) > typedFreq }
        )?.let { (w, g) -> out += Reading(w, g, apostrophe = true) }
        if (typedFreq < KEY_TYPED_MAX_FREQ) {
            best(sequence {
                val chars = typed.toCharArray()
                for (i in chars.indices) {
                    val original = chars[i]
                    for (c in 'a'..'z') {
                        if (c == original) continue
                        val d = sqDistance(original, c) ?: continue
                        if (d > ContextualFixes.NEIGHBOUR_SQ_DIST) continue
                        chars[i] = c
                        val cand = String(chars)
                        chars[i] = original
                        if (!ContextualFixes.isVariant(typed, cand, i)) yield(cand)
                    }
                }
            })?.let { (w, g) -> out += Reading(w, g, apostrophe = false) }
        }
        return out
    }

    /**
     * How [reading] is written in place of [typedAsWritten]: `I` for the pronoun (`ill` → I'll), otherwise a
     * capital where the typed word had one.
     */
    fun written(reading: String, typedAsWritten: String): String = when {
        reading.startsWith("i'") -> "I" + reading.substring(1)
        typedAsWritten.firstOrNull()?.isUpperCase() == true -> reading.replaceFirstChar { it.uppercaseChar() }
        else -> reading
    }

    /**
     * Where the check applies in [text] (what stands before the cursor, straight from the editor) right after
     * Space ended the word after [anchor]: the text must end in `anchor next` and one space, with nothing
     * else between them, and [anchor] must be a whole word. Null otherwise, which leaves the text alone.
     */
    fun locate(text: CharSequence, anchor: String): Located? {
        if (anchor.isEmpty() || !text.endsWith(" ")) return null
        val t = text.substring(0, text.length - 1)
        val next = t.takeLastWhile { isWordChar(it) }
        if (next.isEmpty() || !next.first().isLetter()) return null
        val rest = t.substring(0, t.length - next.length)
        if (!rest.endsWith(" ")) return null
        val withAnchor = rest.substring(0, rest.length - 1)
        if (!withAnchor.endsWith(anchor)) return null
        val head = withAnchor.substring(0, withAnchor.length - anchor.length)
        if (head.isNotEmpty() && isWordChar(head.last())) return null
        // The word in front, the way the provider reads its context: across spaces, but not across
        // punctuation, which starts a new sentence or clause as far as the tables are concerned.
        val trimmed = head.trimEnd()
        // A new line starts afresh too: the last word of the line above is not this sentence's.
        if ('\n' in head.substring(trimmed.length)) return Located(before = null, next = next, length = anchor.length + 1 + next.length + 1)
        val before = trimmed.takeLastWhile { isWordChar(it) }.replace('’', '\'').trimEnd('\'').takeIf { it.isNotEmpty() && it.first().isLetter() }
        return Located(before = before, next = next, length = anchor.length + 1 + next.length + 1)
    }

    /** What [locate] found: the word in front of the anchor (null at a sentence start), the next word, and how many characters at the end of the text the two span, with both spaces. */
    class Located(val before: String?, val next: String, val length: Int)

    private fun isWordChar(c: Char) = DictFold.isWordChar(c) || c == '\'' || c == '’'
}
