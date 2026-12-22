package com.typebetter.personal

/**
 * The "whole word" rule of the dictation replacements (My fixes and the find-and-replace list).
 *
 * A letter, digit or combining mark next to the match means it is part of a longer word, and so does an
 * apostrophe joining it to one: the "d" of "they'd" and the "don" of "don't" are not words of their own.
 * Two things still end a word: the endings in [ENDINGS] ("Naya's" is Niah's), and the short articles and
 * pronouns of other languages in front of an apostrophe ("l'Ariane"). A quoted word ('hello') is matched.
 */
object WordEdges {
    private const val WORD = "[\\p{L}\\p{N}\\p{M}_]"
    private const val APOSTROPHE = "['\u2019\u2018\u02BC\uFF07]"

    /** What may follow a whole word after an apostrophe. Not "t": "can't" is not "can". */
    private const val ENDINGS = "(?i:s|d|ll|re|ve|m)"

    /** What may stand before an apostrophe in front of a whole word (French and Italian elision). */
    private const val ELISIONS = "(?i:l|d|j|m|t|s|n|c|qu|jusqu|lorsqu|puisqu|quelqu|un|all|dall|dell|nell|sull)"

    private const val START =
        "(?<!$WORD)(?:(?<!$WORD$APOSTROPHE)|(?<=(?:^|[^\\p{L}\\p{N}\\p{M}_'\u2019])$ELISIONS$APOSTROPHE))"

    private const val END = "(?!$WORD)(?!$APOSTROPHE(?!$ENDINGS(?!$WORD))$WORD)"

    /**
     * The pattern that matches [core], a pattern for the text [literal], only as a whole word. An end of
     * [literal] that is punctuation (".com", "n't", "%") is part of no word, so nothing is asked there.
     */
    fun whole(core: String, literal: String): String {
        val start = if (isWordChar(literal.firstOrNull())) START else ""
        val end = if (isWordChar(literal.lastOrNull())) END else ""
        return "$start(?:$core)$end"
    }

    private fun isWordChar(c: Char?): Boolean = c != null &&
        (c.isLetterOrDigit() || c.isSurrogate() || c == '_' || c.category == CharCategory.NON_SPACING_MARK ||
            c.category == CharCategory.COMBINING_SPACING_MARK)
}
