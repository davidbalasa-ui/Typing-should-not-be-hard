/*
 * TypeBetter. Licensed under the Apache License, Version 2.0.
 */

package dev.patrickgold.florisboard.ime.nlp.latin

/**
 * `its` or `it's` for a glide, by the word in front (audit A2-07).
 *
 * A glide never passes through the apostrophe key, so `its` and `it's` are one path. The glide decoder ranks
 * by shape and by how common a word is, and the two are exactly as common in the word list (253 each) with
 * `it's` standing first: `its` could never be glided at all.
 *
 * The word in front can tell: `in its`, `of its`, `to its`. The pair table says how often each spelling was
 * written after that word, and the decoder's choice is only overruled when the other spelling was seen there
 * clearly more often ([RATIO], and [UNSEEN] for a pair the table lacks). Anything else stays as the decoder
 * had it: no word in front, thin evidence, a close call (`and its` 2,810 against `and it's` 2,097).
 *
 * **Only this pair** ([PAIRS]). The same rule over every pair of words that differ by apostrophes alone was
 * built and taken back after review: the table is web text, short on questions and long on headlines, so it
 * wrote `where we're you` (72 `where we're` to 14 `where were`) and `the show's` for `the shows`. For those
 * pairs the decoder does have a basis, the commoner word, and it is usually right. For `its` and `it's` it
 * has none, so the table can only help.
 *
 * The counts are compared directly, not through [RealWordModel]: that model mixes in how common each word is
 * on its own, which is the right caution before rewriting a typed word and says nothing here, where the two
 * are equally common.
 *
 * Measured in `GlideTwinsEvalTest` on every sighting of the two in the English pair table: the right spelling
 * for 26 % before (every `its` was wrong), 77 % with this, 0.22 % made wrong. The table judges its
 * own pairs there, so read the numbers as the size of the effect, not as a promise.
 *
 * Pure functions, no Android dependency.
 */
internal object GlideTwins {

    /** The [bare] spellings whose twins are told apart: see the class comment for why it is one. */
    val PAIRS: Set<String> = setOf("its")

    /**
     * How many times more often the other spelling has to have been seen after the word in front. On the pair
     * table, before [UNSEEN] was added: 2 gets 97.7 % right with 0.40 % made wrong, 3 gets 97.5 % with 0.24 %,
     * 5 gets 97.1 % with 0.13 %.
     */
    const val RATIO = 3L

    /**
     * The table holds only pairs seen 12 times or more, and writes the apostrophe two ways (`it's`, `it’s`),
     * each cut off on its own: a spelling it lacks after a word was seen up to 22 times, not never. The
     * decoder's choice is given that benefit, so the other spelling needs 66 sightings against silence
     * (`which its` 14 and `be its` 35 change nothing).
     */
    const val UNSEEN = 22L

    /**
     * Words in front that often start a clause (`since it's raining`, `more trouble than it's worth`, `after
     * it's done`, `after all it's fine`). The table is headline-heavy and says `its` after them (`since its`
     * 299 to 49, `after its` 216 to none); in everyday writing either may follow, so the decoder's choice
     * stands after these.
     */
    val CLAUSE_STARTERS: Set<String> = setOf(
        "since", "than", "after", "all", "about", "given", "before", "once", "until", "while", "as", "though",
        "although", "because", "if", "when", "whether", "unless", "where", "that", "but", "and", "or", "so",
    )

    /** [word] without its apostrophes: what a glide of it passes through. */
    fun bare(word: String): String = word.filter { it != '\'' && it != '’' }

    /** The words in [freq] that differ by apostrophes alone, by their [bare] spelling, for [PAIRS]. */
    fun table(freq: Map<String, Int>): Map<String, List<String>> {
        val out = HashMap<String, MutableList<String>>()
        for (word in freq.keys) {
            if ('\'' !in word) continue
            val bare = bare(word)
            if (bare !in PAIRS) continue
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
        if (prev.isNullOrEmpty() || prev in CLAUSE_STARTERS) return null
        val forms = twins[bare(top)] ?: return null
        if (top !in forms) return null
        fun seen(w: String) = RealWordModel.pairCount(bigramCount, prev, w)
        val best = forms.filter { it != top }.maxByOrNull { seen(it) } ?: return null
        val bestSeen = seen(best)
        return best.takeIf { bestSeen > 0L && bestSeen >= RATIO * maxOf(seen(top), UNSEEN) }
    }
}
