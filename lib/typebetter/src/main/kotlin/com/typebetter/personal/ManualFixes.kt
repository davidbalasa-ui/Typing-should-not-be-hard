package com.typebetter.personal

/**
 * The user's own fixes, learned (TypeBetter, 2026-12-03).
 *
 * When a finished word is changed by hand into another word — backspaced into and retyped, or replaced by a
 * tap on the suggestion strip — that is the user saying what they meant. The same change twice becomes a
 * learned My correction ([Source.LEARNED]), which every input path applies: Space while typing, a glided
 * word, and dictation transcripts, because they all read the same list.
 *
 * Only a slip is learned, never a rewrite: editing `cat` into `dog` is a change of mind, and `trav` into
 * `travel` is finishing a word. A pair counts only when [isLearnablePair] says it looks like the same word
 * with a slip in it.
 */
object ManualFixes {
    /** How many times the same hand fix has to happen before it is learned. */
    const val LEARN_AFTER = 2

    /** A hand fix older than this is forgotten before the next one is counted: two slips months apart are chance. */
    const val FORGET_AFTER_MS = 30L * 24 * 60 * 60 * 1000

    /** Shortest word either side of a learned pair. */
    const val MIN_LENGTH = 2

    /**
     * True when [fixed] looks like [typed] with a slip taken out: single words of letters (and an inner
     * apostrophe or hyphen), different once case is ignored, at most one letter longer or shorter, and close
     * — one edit (a letter changed, added, dropped, or two swapped) for words up to four letters, two edits
     * from five letters on. A fix that only extends what was typed is a completion, and one that only cuts its
     * end off (`cats` → cat) a choice; neither is a slip.
     */
    fun isLearnablePair(typed: String, fixed: String): Boolean {
        val a = keyOf(typed)
        val b = keyOf(fixed)
        if (a == b || a.length < MIN_LENGTH || b.length < MIN_LENGTH) return false
        if (!isWord(a) || !isWord(b)) return false
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        if (b.length > a.length && b.startsWith(a)) return false // finishing a word, not fixing one
        if (a.length > b.length && a.startsWith(b)) return false // cutting an ending off (cats → cat): a choice
        val limit = if (minOf(a.length, b.length) >= 5) 2 else 1
        return distance(a, b) <= limit
    }

    /**
     * True when [fixed] sounds like the dictated word [heard] ([SoundKey]): what a speech model writes for a
     * name it does not know is often several letters away (`Naya` for Niah, `Zephania` for Zephaniah), too far
     * for [isLearnablePair], but it is the same word to the ear. Single words of at least
     * [HeardNameFixer.MIN_HEARD_LENGTH] letters, no further apart in length than the name fixer allows. Only
     * asked for a word a dictation wrote: for a typed word, sounding alike is no sign of a slip.
     */
    fun isHeardPair(heard: String, fixed: String): Boolean {
        val a = keyOf(heard)
        val b = keyOf(fixed)
        if (a == b || a.length < HeardNameFixer.MIN_HEARD_LENGTH || b.length < HeardNameFixer.MIN_HEARD_LENGTH) return false
        if (!isWord(a) || !isWord(b)) return false
        if (kotlin.math.abs(a.length - b.length) > HeardNameFixer.MAX_LENGTH_DIFFERENCE) return false
        val key = SoundKey.of(a) ?: return false
        return key == SoundKey.of(b)
    }

    /** [isLearnablePair], or for a word a dictation wrote ([heard]) also [isHeardPair]. */
    fun isLearnable(typed: String, fixed: String, heard: Boolean): Boolean =
        isLearnablePair(typed, fixed) || (heard && isHeardPair(typed, fixed))

    private fun isWord(w: String): Boolean =
        w.first().isLetter() && w.last().isLetter() && w.all { it.isLetter() || it == '\'' || it == '-' }

    /** Optimal string alignment distance: insertions, deletions, substitutions and adjacent swaps. */
    internal fun distance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
            d[i][j] = v
        }
        return d[a.length][b.length]
    }
}
