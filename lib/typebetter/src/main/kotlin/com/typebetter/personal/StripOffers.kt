package com.typebetter.personal

/**
 * One-tap offers in the suggestion strip, shown at the moment a word goes wrong:
 *
 * - [AddWord] — "+ Kasmyra": after a word the keyboard does not know, and after an automatic correction
 *   was taken back with Backspace. One tap puts the word on My words, which also stops it ever being
 *   corrected again.
 * - [StopChanging] — after the same correction was taken back twice: one tap saves it as Never change,
 *   so only that one bad correction stops while the rest of autocorrect keeps working.
 * - [Learned] — right after the user's own fix was learned as a My correction ([ManualFixes]): says so,
 *   and one tap takes it back. Only the learned fix goes (a stray tap costs nothing else); it can be learned
 *   again from two more hand fixes.
 * - [Undo] — right after the keyboard corrected a word by itself: "↶ tbe". One tap puts the word back as it
 *   was typed and stops that correction after the same word in front ([ContextBlock]). It lasts as long as
 *   Backspace could take the correction back: until the next key that changes the text.
 * - [Stopped] — right after the third kept undo of one correction switched it off everywhere
 *   ([PersonalRules.confirmUndo]): says so, and one tap takes that back.
 */
sealed interface StripOffer {
    data class AddWord(val word: String) : StripOffer
    data class StopChanging(val typed: String, val corrected: String) : StripOffer
    data class Learned(val typed: String, val meant: String) : StripOffer
    /** [typed] was corrected to [corrected]; [wordBefore] is the spot ([ContextBlocks.wordBefore]). */
    data class Undo(val typed: String, val corrected: String, val wordBefore: String) : StripOffer
    data class Stopped(val typed: String, val corrected: String) : StripOffer
    /**
     * The keyboard learned from the user's hand fixes that the real word [typed] often means [meant] and now
     * offers it. A tap makes it change it every time ([PersonalRules.withLearnedFixAlways]).
     */
    data class AlwaysChange(val typed: String, val meant: String) : StripOffer
    /**
     * The answer to [AlwaysChange] was yes: says so, and one tap takes the answer back (offered only again,
     * [PersonalRules.withLearnedFixOffered]); the learned correction itself stays.
     */
    data class ChangesAlways(val typed: String, val meant: String) : StripOffer
}

/** The word the offer is about: the one to add, or the one that keeps being corrected. */
val StripOffer.word: String
    get() = when (this) {
        is StripOffer.AddWord -> word
        is StripOffer.StopChanging -> typed
        // The word in the editor by then: the strip drops an offer about any other word as stale.
        is StripOffer.Learned -> meant
        // The corrected word stands in the editor (a glided one is still the word being composed).
        is StripOffer.Undo -> corrected
        is StripOffer.Stopped -> typed
        // Shown where the hand fix was just made: the meant word stands in the editor.
        is StripOffer.AlwaysChange -> meant
        is StripOffer.ChangesAlways -> meant
    }

object StripOffers {
    /**
     * Backspace just put [typed] back where autocorrect had written [corrected].
     *
     * @return the rules with the undo counted, and the offers to show (the question first, when asked).
     */
    fun afterUndo(
        rules: PersonalRules,
        typed: String,
        corrected: String,
        isMyWord: Boolean,
    ): Pair<PersonalRules, List<StripOffer>> {
        val (updated, ask) = rules.recordRevert(typed.trim(), corrected.trim())
        return updated to offersAfterUndo(typed, corrected, ask, isMyWord)
    }

    /**
     * The offers of [afterUndo] alone, for a caller that counted the undo itself ([PersonalRules.recordRevert],
     * whose answer is [ask]) before it could look up whether the word is one of My words.
     */
    fun offersAfterUndo(typed: String, corrected: String, ask: Boolean, isMyWord: Boolean): List<StripOffer> {
        val word = typed.trim()
        return buildList {
            if (ask) add(StripOffer.StopChanging(word, corrected.trim()))
            if (!isMyWord && looksAddable(word)) add(StripOffer.AddWord(word))
        }
    }

    /**
     * The ↶ chip just put [typed] back where autocorrect had written [corrected], after [wordBefore]. A tap on
     * the chip is a plainer statement than a Backspace (which may only be the start of deleting the word), so
     * besides counting the undo as [afterUndo] does, it counts as kept at once ([PersonalRules.confirmUndo]): the
     * correction is blocked in that spot, and enough of them stop it everywhere ([StripOffer.Stopped]).
     */
    fun afterChipUndo(
        rules: PersonalRules,
        typed: String,
        corrected: String,
        wordBefore: String,
        isMyWord: Boolean,
        now: Long = 0L,
    ): Pair<PersonalRules, List<StripOffer>> {
        val (counted, offers) = afterUndo(rules, typed, corrected, isMyWord)
        val confirmed = counted.confirmUndo(typed.trim(), corrected.trim(), wordBefore, now)
        // A learned correction just forgotten leaves nothing to ask about.
        val stop = confirmed.stopped
            ?: return confirmed.rules to if (confirmed.forgot != null) offers.filterNot { it is StripOffer.StopChanging } else offers
        // Switched off for good just now: that answers the question, so it is said instead of asked.
        return confirmed.rules to
            listOf(StripOffer.Stopped(stop.typed, stop.blocked)) + offers.filterNot { it is StripOffer.StopChanging }
    }

    /**
     * Backspace put [typed] back where autocorrect had written [corrected], after [wordBefore], and the user
     * then typed on: the word was kept, which says what a tap on the ↶ chip says. The undo itself was already
     * counted ([afterUndo]); this adds what only a kept undo earns ([PersonalRules.confirmUndo]). No offer:
     * the user is in the next word by now.
     */
    fun afterUndoKept(rules: PersonalRules, typed: String, corrected: String, wordBefore: String, now: Long = 0L): PersonalRules =
        rules.confirmUndo(typed.trim(), corrected.trim(), wordBefore, now).rules

    /**
     * What to show when hand fixes have just taught [fix]: that it was learned, where a tap takes it back. For a
     * real word, which is only offered from now on, the question whether to change it every time comes first.
     * Not with [autoCorrect] off: nothing is changed by itself then, so there is nothing to ask.
     */
    fun afterLearned(fix: Fix, autoCorrect: Boolean = true): List<StripOffer> = buildList {
        if (fix.mode == FixMode.SUGGEST && autoCorrect) add(StripOffer.AlwaysChange(fix.typed, fix.meant))
        add(StripOffer.Learned(fix.typed, fix.meant))
    }

    /** A word was finished as typed. Offers it when the keyboard does not know it. */
    fun afterWord(word: String, isKnown: Boolean, isMyWord: Boolean): StripOffer? {
        val trimmed = word.trim()
        return if (!isKnown && !isMyWord && looksAddable(trimmed)) StripOffer.AddWord(trimmed) else null
    }

    /** A word worth offering: letters, no spaces, not a link or an address, not a stray letter or two. */
    fun looksAddable(word: String): Boolean {
        if (word.isEmpty() || word.length > MAX_LENGTH) return false
        if (word.any { it.isWhitespace() || it == '@' || it == '/' || it == '\\' }) return false
        // Invisible characters (zero-width joiners and spaces, direction marks) and emoji would make a
        // look-alike of a real word, or something that is not a word at all.
        // Joiners (ZWNJ, ZWJ) stay allowed: Persian half-spaces and Indic conjuncts need them.
        if (word.any { it in INVISIBLE }) return false
        var i = 0
        while (i < word.length) {
            val cp = word.codePointAt(i)
            if (Character.getType(cp) == Character.OTHER_SYMBOL.toInt()) return false
            i += Character.charCount(cp)
        }
        val letters = word.count { it.isLetter() }
        if (letters < 2) return false
        // Two letters only as an acronym (DM, PC); short lower-case scraps are usually typos.
        if (word.length < 3 && !word.all { it.isUpperCase() }) return false
        // A word may end in a combining mark (an accent typed as its own character, Hindi vowel signs).
        val last = word.last()
        return word.first().isLetterOrDigit() &&
            (last.isLetterOrDigit() || Character.getType(last) in COMBINING_MARKS)
    }

    private const val MAX_LENGTH = 40
    /** Zero-width space, direction marks and embeddings, word joiner and invisible operators, byte-order mark. */
    private val INVISIBLE: Set<Char> = buildSet {
        add('\u200B'); add('\u200E'); add('\u200F'); add('\uFEFF')
        for (c in '\u202A'..'\u202E') add(c)
        for (c in '\u2060'..'\u2064') add(c)
    }
    private val COMBINING_MARKS = setOf(
        Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(),
    )
}
