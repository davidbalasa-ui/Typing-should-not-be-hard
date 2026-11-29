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
 * A slip in one of the user's own words (TypeBetter, 2026-11-29): `xyloz` for Xylos, a name on My words.
 *
 * The keyboard already offered the user's own words one edit away, but Space could only take one under the
 * dictionary's rules, and those need a dictionary word one edit away too ([CorrectionReaders.StringReading.distance1Empty])
 * or taps that read as a dictionary word. A made-up name has neither: nothing in en.json is one letter from
 * `xyloz`, so the gate never opened and the slip stood, however clear it was. People added My corrections by
 * hand for what the keyboard should have known.
 *
 * Space takes the own word when all of this holds:
 * - it is on **My words** (the personal dictionary), not only learned from typing, and it is the **only**
 *   word of the user's own one edit away — two candidates mean the keyboard would be guessing;
 * - **no dictionary word** is one edit away either (otherwise the ordinary rules decide, as before);
 * - the typed word **starts nothing** but that own word — otherwise it may be half typed;
 * - both words are long enough to say something ([Limits.minLength]); and
 * - the typed word is not the own word plus an `s` (a plural is typed on purpose); and
 * - the slip is one a finger makes: a letter too many or too few, two letters swapped, or a neighbouring key
 *   ([ContextualFixes.NEIGHBOUR_SQ_DIST]). A changed letter far across the keyboard (`Shelton` for Sheldon)
 *   is more likely a different name and is only offered. At Aggressive any changed letter counts.
 *
 * Never at Cautious. The typed word has already been judged unknown in every keyboard language before this
 * is asked. Measured in `OwnWordSlipEvalTest`.
 */
internal object OwnWordSlipGate {

    data class Limits(
        /** Letters the typed word and the own word both need. */
        val minLength: Int,
        /** Whether a changed letter has to be a neighbouring key. */
        val substitutionMustNeighbour: Boolean,
    )

    val BALANCED = Limits(minLength = 4, substitutionMustNeighbour = true)
    val AGGRESSIVE = Limits(minLength = 4, substitutionMustNeighbour = false)

    fun limitsFor(strength: AutoCorrectStrength): Limits? = when (strength) {
        AutoCorrectStrength.CAUTIOUS -> null
        AutoCorrectStrength.BALANCED -> BALANCED
        AutoCorrectStrength.AGGRESSIVE -> AGGRESSIVE
    }

    /**
     * The own word Space may write for [typed], or null.
     *
     * @param typed the typed word, folded (lower case).
     * @param ownFixes the user's own words (My words and learned) one edit from [typed], folded.
     * @param isOnMyWords whether a folded word is on My words (not only learned).
     * @param dictionaryHasNear whether any dictionary word is one edit from [typed].
     * @param startsOthers whether [typed] starts any word other than the fix (dictionary or own).
     * @param sqDistance squared key distance in key widths, null when the layout does not know a key.
     */
    fun judge(
        typed: String,
        ownFixes: List<String>,
        isOnMyWords: (String) -> Boolean,
        dictionaryHasNear: Boolean,
        startsOthers: Boolean,
        strength: AutoCorrectStrength,
        sqDistance: (Char, Char) -> Float?,
    ): String? {
        val limits = limitsFor(strength) ?: return null
        if (dictionaryHasNear || startsOthers) return null
        val fix = ownFixes.distinct().singleOrNull() ?: return null
        if (fix == typed || !isOnMyWords(fix)) return null
        if (typed.length < limits.minLength || fix.length < limits.minLength) return null
        // The own word with an s on the end is its plural (Niahs, ChatGPTs), not a slip: offered, never swapped.
        if (typed == fix + "s") return null
        return fix.takeIf { isFingerSlip(typed, it, limits.substitutionMustNeighbour, sqDistance) }
    }

    /**
     * [typed] is [meant] with one finger slip: a letter added or left out, two neighbouring letters swapped,
     * or one letter changed — to a neighbouring key when [mustNeighbour]. False for anything else, so the
     * caller's distance-1 promise is checked here rather than trusted.
     */
    fun isFingerSlip(
        typed: String,
        meant: String,
        mustNeighbour: Boolean,
        sqDistance: (Char, Char) -> Float?,
    ): Boolean {
        if (typed == meant) return false
        val diff = typed.length - meant.length
        if (diff == 1) return isOneLetterMore(long = typed, short = meant)
        if (diff == -1) return isOneLetterMore(long = meant, short = typed)
        if (diff != 0) return false
        val at = typed.indices.filter { typed[it] != meant[it] }
        return when (at.size) {
            1 -> {
                val i = at[0]
                if (!mustNeighbour) return true
                val d = sqDistance(typed[i], meant[i]) ?: return false
                d <= ContextualFixes.NEIGHBOUR_SQ_DIST
            }
            2 -> at[1] == at[0] + 1 && typed[at[0]] == meant[at[1]] && typed[at[1]] == meant[at[0]]
            else -> false
        }
    }

    private fun isOneLetterMore(long: String, short: String): Boolean {
        var i = 0
        while (i < short.length && short[i] == long[i]) i++
        return short.substring(i) == long.substring(i + 1)
    }
}
