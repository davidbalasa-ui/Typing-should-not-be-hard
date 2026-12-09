/*
 * TypeBetter. Licensed under the Apache License, Version 2.0.
 */

package dev.patrickgold.florisboard.ime.nlp.latin

/**
 * Which of two words that are glided the same way is meant, by the word in front (audit A2-07).
 *
 * A glide never passes through the apostrophe key, so `its` and `it's`, `were` and `we're`, `well` and
 * `we'll` are one path. The glide decoder ranks by shape and by how common a word is, which cannot tell them
 * apart: `it's` and `its` are exactly as common in the word list, so `its` could never be glided at all, and
 * `we're` and `we'll` always lost to `were` and `well`.
 *
 * The word in front can tell: `in its`, `of its`, `think it's`, `if we're`. The pair table says how often
 * each spelling was written after that word, and the decoder's choice is only overruled when the other
 * spelling was seen there clearly more often ([RATIO]). Anything else stays as the decoder had it: no word in
 * front, a pair the table never saw, a close call (`and its` 2,810 against `and it's` 2,097).
 *
 * The counts are compared directly, not through [RealWordModel]: that model mixes in how common each word is
 * on its own, which is the right caution before rewriting a typed word but the wrong one here, where both
 * spellings are equally what the finger drew (it leaves `if were` standing against 121 sightings of
 * `if we're` and none of `if were`).
 *
 * Only spellings that differ by apostrophes alone are ever compared, which is what keeps this apart from
 * re-ranking glide candidates by context in general (tried and rejected: it rewrote correct words).
 *
 * Measured in `GlideTwinsEvalTest` on every twin in the English pair table, weighted by how often each is
 * written after each word: the right spelling for 89.4 % before, 96.6 % with this, 0.24 % made wrong (the
 * rarer spelling after a word that mostly takes the other one). The table judges itself there, so read the
 * numbers as the size of the effect, not as a promise.
 *
 * Pure functions, no Android dependency.
 */
internal object GlideTwins {

    /**
     * How many times more often the other spelling has to have been seen after the word in front. On the pair
     * table, before [UNSEEN] was added: 2 gets 97.7 % right with 0.40 % made wrong, 3 gets 97.5 % with 0.24 %,
     * 5 gets 97.1 % with 0.13 %.
     */
    const val RATIO = 3L

    /**
     * The table holds only pairs seen 12 times or more, so a pair it lacks was seen up to 11 times, not never.
     * The spelling the decoder chose is given that benefit: 12 sightings of the other one against silence is
     * not 3 to 1 (`which its` 14, `which it's` absent), 33 are.
     */
    const val UNSEEN = 11L

    /** [word] without its apostrophes: what a glide of it passes through. */
    fun bare(word: String): String = word.filter { it != '\'' && it != '’' }

    /** Every group of words in [freq] that differ by apostrophes alone, by their [bare] spelling. */
    fun table(freq: Map<String, Int>): Map<String, List<String>> {
        val out = HashMap<String, MutableList<String>>()
        for (word in freq.keys) {
            if ('\'' !in word) continue
            val bare = bare(word)
            if (bare.isEmpty()) continue
            out.getOrPut(bare) { if (bare in freq) mutableListOf(bare) else mutableListOf() }.add(word)
        }
        out.values.removeAll { it.size < 2 }
        return out
    }

    /**
     * The spelling to write instead of [top], the decoder's choice, after [prev]; null to keep [top]. All
     * words folded as the word list has them; [twins] is [table] of that list; [bigramCount] is asked for
     * `prev word`.
     */
    fun prefer(top: String, prev: String?, twins: Map<String, List<String>>, bigramCount: (String) -> Long): String? {
        if (prev.isNullOrEmpty()) return null
        val forms = twins[bare(top)] ?: return null
        if (top !in forms) return null
        fun seen(w: String) = RealWordModel.pairCount(bigramCount, prev, w)
        val best = forms.filter { it != top }.maxByOrNull { seen(it) } ?: return null
        val bestSeen = seen(best)
        return best.takeIf { bestSeen > 0L && bestSeen >= RATIO * maxOf(seen(top), UNSEEN) }
    }
}
