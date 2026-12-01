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

import com.typebetter.personal.StarterPack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Measures the two corrections that change a word the dictionary knows (TypeBetter, 2026-12-01: "It didnt
 * catch can when typed cam, ans didn't auto add an apostrophe"): a slipped key that lands on another real
 * word ([ContextualFixes.realWordFix]) and a contraction typed without its apostrophe
 * ([ContextualFixes.mayRestoreContraction]). Both are the shipping functions over the shipped en.json and
 * bigram table; only the keyboard is synthetic ([EvalKeyboard]).
 *
 * **Held out.** Each word pair is judged with that pair taken out of the table first, so the table cannot
 * vouch for the very pair being tested. That is what typing something the table never saw looks like, and
 * it is pessimistic: a pair the table does hold is never touched at all. Only pairs seen 30 times or fewer
 * are used, the tail where that situation is real. Counts are weighted by how often each pair occurs.
 */
class RealWordEvalTest {

    private companion object {
        val freq: Map<String, Int> by lazy {
            val out = HashMap<String, Int>()
            for ((w, f) in EvalKeyboard.readDict("en.json")) {
                val k = w.lowercase()
                if ((out[k] ?: -1) < f) out[k] = f
            }
            out
        }
        val model by lazy { RealWordModel(freq) }
        val bigrams: NgramIndex by lazy { NgramIndex.parse(EvalKeyboard.dictFile("en_bigrams.txt").readText()) }

        /** Every pair of two plain words in the table, as (previous, word, count). */
        val pairs: List<Triple<String, String, Int>> by lazy {
            EvalKeyboard.dictFile("en_bigrams.txt").readLines().mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab < 0) return@mapNotNull null
                val key = line.substring(0, tab)
                val sp = key.indexOf(' ')
                if (sp < 0) return@mapNotNull null
                Triple(key.substring(0, sp), key.substring(sp + 1), line.substring(tab + 1).toInt())
            }
        }
        val plainPairs by lazy { pairs.filter { (p, w, _) -> p.all { it in 'a'..'z' } && w.all { it in 'a'..'z' } } }
        val tail by lazy { plainPairs.filter { it.third <= 30 } }

        fun sq(a: Char, b: Char): Float? {
            val layout = EvalKeyboard.layout
            val i = layout.indexOf(a)
            val j = layout.indexOf(b)
            if (i < 0 || j < 0) return null
            return layout.sqDistanceBetween(i, j)
        }

        val continuationCache = HashMap<String, NgramIndex.Continuations>()
        fun after(prev: String) = continuationCache.getOrPut(prev) { bigrams.continuationsAfter(prev) }

        /** The fix with the pair ([heldPrev], [heldWord]) taken out of the table, or with no table at all. */
        fun fix(
            prev: String?,
            typed: String,
            heldPrev: String? = null,
            heldWord: String? = null,
            noTable: Boolean = false,
            strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED,
        ): ContextualFixes.Fix? {
            val heldKey = if (heldPrev != null && heldWord != null) "$heldPrev $heldWord" else null
            val heldCount = if (heldPrev != null && heldWord != null) RealWordModel.pairCount({ bigrams.countOf(it) }, heldPrev, heldWord) else 0L
            return ContextualFixes.realWordFix(
                typed, prev, freq, model,
                bigramCount = { k -> if (noTable || k.replace('’', '\'') == heldKey) 0L else bigrams.countOf(k) },
                continuations = { p ->
                    when {
                        noTable -> NgramIndex.Continuations.NONE
                        p == heldPrev && heldCount > 0L -> after(p).let {
                            if (it.types <= 1) NgramIndex.Continuations.NONE
                            else NgramIndex.Continuations(it.total - heldCount, it.types - 1)
                        }
                        else -> after(p)
                    }
                },
                sqDistance = ::sq,
                strength = strength,
            )
        }

        /** Dictionary words one neighbouring key away from [w]: the real words a slip of it lands on. */
        fun slipsOnto(w: String): List<String> = buildList {
            for (i in w.indices) for (c in EvalKeyboard.neighbours[w[i]].orEmpty()) {
                val t = w.substring(0, i) + c + w.substring(i + 1)
                if (t in freq) add(t)
            }
        }

        val COMMON_PREVIOUS = listOf(
            "the", "a", "to", "and", "of", "i", "you", "my", "it", "is",
            "in", "that", "for", "on", "with", "was", "this", "we", "be", "have",
        )

        /** The apostrophe form the keyboard offers for [bare], as the provider finds it, or null. */
        fun contractionOf(bare: String): String? {
            val bareFreq = freq[bare] ?: 0
            return (1 until bare.length)
                .map { bare.substring(0, it) + "'" + bare.substring(it) }
                .filter { (freq[it] ?: 0) > bareFreq }
                .singleOrNull()
        }

        fun restores(bare: String, prev: String?, heldPrev: String? = null, heldWord: String? = null): Boolean {
            val form = contractionOf(bare) ?: return false
            val heldKey = if (heldPrev != null && heldWord != null) "$heldPrev $heldWord" else null
            val heldCount = if (heldPrev != null && heldWord != null) RealWordModel.pairCount({ bigrams.countOf(it) }, heldPrev, heldWord) else 0L
            return ContextualFixes.mayRestoreContraction(
                bare, form, prev, freq, model,
                bigramCount = { k -> if (k.replace('’', '\'') == heldKey) 0L else bigrams.countOf(k) },
                continuations = { p ->
                    if (p == heldPrev && heldCount > 0L) after(p).let {
                        if (it.types <= 1) NgramIndex.Continuations.NONE
                        else NgramIndex.Continuations(it.total - heldCount, it.types - 1)
                    } else after(p)
                },
            )
        }

        fun pct(a: Long, b: Long) = "%.2f %%".format(100.0 * a / b)
    }

    // ── What David reported ──────────────────────────────────────────────────────────────────────

    @Test
    fun camBecomesCan() {
        // "typed" has no entries in the table, so only the word list speaks: can is ~150× as common as cam.
        assertEquals("can", fix("typed", "cam")?.word)
        assertTrue(fix("typed", "cam")!!.autoCommit)
        // …and where the table does know the previous word, it decides.
        assertEquals("can", fix("you", "cam")?.word)
        assertTrue(fix("you", "cam")!!.autoCommit)
        assertNull(fix("dash", "cam"), "dash cam is a thing")
    }

    @Test
    fun ansBecomesAnd() {
        for (prev in listOf("typed", "cats", "salt", "black", "you")) {
            val f = fix(prev, "ans")
            assertEquals("and", f?.word, prev)
            assertTrue(f!!.autoCommit, prev)
        }
    }

    @Test
    fun didntGetsItsApostropheAnywhere() {
        for (prev in listOf(null, "it", "i", "typed", "they", "really")) {
            assertTrue(restores("didnt", prev), "didnt after $prev")
        }
    }

    @Test
    fun everyContractionTheOldListSwappedIsStillSwapped() {
        // The hand-kept list this rule replaces; at the start of a sentence, the hardest place (no context).
        val old = listOf(
            "im", "ive", "dont", "doesnt", "didnt", "isnt", "wasnt", "arent", "werent", "hasnt", "havent",
            "hadnt", "couldnt", "wouldnt", "shouldnt", "mustnt", "neednt", "cant", "wont", "aint",
            "youre", "theyre", "youve", "theyve", "weve", "youll", "theyll", "shouldve", "wouldve", "couldve",
            "thats", "whats", "theres", "heres", "wheres", "whos", "hows", "hes", "shes",
        ).filter { contractionOf(it) != null }
        val missed = old.filterNot { restores(it, null) }
        assertTrue(missed.isEmpty(), "no longer swapped: $missed")
    }

    @Test
    fun ambiguousContractionsFollowTheContext() {
        assertTrue(restores("ill", "think"), "think ill → think I'll")
        assertTrue(restores("ill", "so"), "so ill → so I'll")
        for ((prev, bare) in listOf("very" to "ill", "mentally" to "ill", "we" to "were", "they" to "were",
            "as" to "well", "very" to "well", null to "well", "the" to "shell", "my" to "id")) {
            assertFalse(restores(bare, prev), "$prev $bare must stay")
        }
        assertFalse(restores("states", "the"), "a plural is not a possessive")
    }

    // ── Real-word slips: cost and benefit ────────────────────────────────────────────────────────

    @Test
    fun realWordSlipsHeldOut() {
        var total = 0L
        var swapped = 0L
        var offered = 0L
        for ((p, w, c) in tail) {
            if (w !in freq) continue
            total += c
            val f = fix(p, w, heldPrev = p, heldWord = w) ?: continue
            offered += c
            if (f.autoCommit) swapped += c
        }
        var slips = 0L
        var fixed = 0L
        for ((p, w, c) in tail) {
            if ((freq[w] ?: 0) < AutoCommitGate.MIN_FREQ) continue
            for (t in slipsOnto(w)) {
                slips += c
                val f = fix(p, t, heldPrev = p, heldWord = w)
                if (f != null && f.word == w && f.autoCommit) fixed += c
            }
        }
        println("real-word, held out: correctly typed words swapped ${pct(swapped, total)}, offered ${pct(offered, total)}; slips onto real words swapped back ${pct(fixed, slips)} ($total words, $slips slips)")
        assertTrue(total > 500_000 && slips > 500_000)
        assertTrue(100.0 * swapped / total < 0.25, "swaps ${pct(swapped, total)} of correctly typed words")
        assertTrue(100.0 * fixed / slips > 50.0, "fixes only ${pct(fixed, slips)} of slips")
    }

    @Test
    fun realWordSlipsWithAnUnknownPreviousWord() {
        var total = 0L
        var swapped = 0L
        var slips = 0L
        var fixed = 0L
        for ((p, w, c) in tail) {
            if (w !in freq) continue
            total += c
            if (fix(p, w, noTable = true)?.autoCommit == true) swapped += c
            if ((freq[w] ?: 0) < AutoCommitGate.MIN_FREQ) continue
            for (t in slipsOnto(w)) {
                slips += c
                val f = fix(p, t, noTable = true)
                if (f != null && f.word == w && f.autoCommit) fixed += c
            }
        }
        println("real-word, previous word unknown: correctly typed swapped ${pct(swapped, total)}; slips swapped back ${pct(fixed, slips)}")
        assertTrue(100.0 * swapped / total < 0.4, "swaps ${pct(swapped, total)} of correctly typed words")
        assertTrue(100.0 * fixed / slips > 60.0, "fixes only ${pct(fixed, slips)} of slips")
    }

    /**
     * The previous word is unknown to the table mostly after rarer words (adjectives, names, nouns), where
     * the next word is far more varied than after "the". Measured there on its own: pairs whose previous
     * word is below frequency 225, judged with no table at all (the word list alone decides). The reviewer's
     * `sour lime` → like is one of these wrong swaps; this says how many there are.
     */
    @Test
    fun realWordSlipsAfterRarerWordsWithNoTable() {
        var total = 0L
        var swapped = 0L
        var slips = 0L
        var fixed = 0L
        for ((p, w, c) in plainPairs) {
            if ((freq[p] ?: 0) >= 225 || w !in freq) continue
            total += c
            if (fix(p, w, noTable = true)?.autoCommit == true) swapped += c
            if ((freq[w] ?: 0) < AutoCommitGate.MIN_FREQ) continue
            for (t in slipsOnto(w)) {
                slips += c
                val f = fix(p, t, noTable = true)
                if (f != null && f.word == w && f.autoCommit) fixed += c
            }
        }
        println("real-word, after rarer words, no table: correctly typed swapped ${pct(swapped, total)}; slips swapped back ${pct(fixed, slips)}")
        assertTrue(total > 100_000)
        assertTrue(100.0 * swapped / total < 0.25, "swaps ${pct(swapped, total)} of correctly typed words")
        assertTrue(100.0 * fixed / slips > 65.0, "fixes only ${pct(fixed, slips)} of slips")
    }

    @Test
    fun curlyApostrophesCountAsTheSameWord() {
        // The table spells "i'm" both ways; the pair guard and the totals must see both halves.
        val both = RealWordModel.pairCount({ bigrams.countOf(it) }, "i'm", "not")
        val plain = bigrams.countOf("i'm not")
        val curly = bigrams.countOf("i’m not")
        assertEquals(plain + curly, both)
        assertTrue(curly > 0L || plain > 0L)
        val after = RealWordModel.after({ bigrams.continuationsAfter(it) }, "i'm")
        assertEquals(bigrams.continuationsAfter("i'm").total + bigrams.continuationsAfter("i’m").total, after.total)
    }

    @Test
    fun wordsTheTableHasSeenAreNeverTouched() {
        var touched = 0
        for ((p, w, _) in plainPairs) if (w in freq && fix(p, w) != null) touched++
        assertEquals(0, touched)
    }

    @Test
    fun commonWordsAreNeverTouched() {
        for (w in listOf("has", "had", "it", "if", "in", "on", "the", "was", "not", "for")) {
            for (p in COMMON_PREVIOUS) assertNull(fix(p, w), "$p $w")
        }
    }

    @Test
    fun spellingsAndEndingsAreNotSlips() {
        assertNull(fix("he", "apologised", noTable = true))
        assertNull(fix("he", "denies", noTable = true))
        assertNull(fix("their", "employers", noTable = true))
    }

    @Test
    fun cautiousOnlyOffers() {
        val f = fix("typed", "cam", strength = AutoCorrectStrength.CAUTIOUS)
        assertEquals("can", f?.word)
        assertFalse(f!!.autoCommit)
    }

    // ── Contractions: cost and benefit ───────────────────────────────────────────────────────────

    @Test
    fun contractionsHeldOut() {
        // Benefit: every contraction in the table, typed without its apostrophe.
        var forms = 0L
        var restored = 0L
        val missed = HashMap<String, Long>()
        for ((p, w, c) in pairs) {
            if (!p.all { it in 'a'..'z' } || w.count { it == '’' || it == '\'' } != 1) continue
            val form = w.replace('’', '\'')
            val bare = form.replace("'", "")
            if (contractionOf(bare) != form) continue
            forms += c
            if (restores(bare, p, heldPrev = p, heldWord = form)) restored += c else missed.merge(form, c.toLong(), Long::plus)
        }
        // Cost: every real word that is also a contraction without its apostrophe (ill, well, wed, id, hell,
        // cant…), as the table has it written on purpose.
        val endings = listOf("n't", "'re", "'ve", "'ll", "'m", "'d")
        var bares = 0L
        var harmed = 0L
        val harm = HashMap<String, Long>()
        // Possessives written without the apostrophe (`the worlds`, `st pauls`) are reported, not counted as
        // harm: the table's own text left the apostrophe out, and restoring it is mostly right.
        var possessives = 0L
        var possessivesChanged = 0L
        for ((p, w, c) in plainPairs) {
            val form = contractionOf(w) ?: continue
            val changed = restores(w, p, heldPrev = p, heldWord = w)
            if (endings.any { form.endsWith(it) }) {
                bares += c
                if (changed) { harmed += c; harm.merge("$p $w", c.toLong(), Long::plus) }
            } else {
                possessives += c
                if (changed) possessivesChanged += c
            }
        }
        println("contractions, held out: restored ${pct(restored, forms)} of $forms; real words changed ${pct(harmed, bares)} of $bares; bare possessives given an apostrophe ${pct(possessivesChanged, possessives)} of $possessives")
        println("  most missed: ${missed.entries.sortedByDescending { it.value }.take(8)}")
        println("  most changed: ${harm.entries.sortedByDescending { it.value }.take(8)}")
        assertTrue(bares > 200)
        assertTrue(100.0 * restored / forms > 60.0)
        assertTrue(100.0 * harmed / bares < 0.5)
    }

    // ── David's own words ────────────────────────────────────────────────────────────────────────

    /**
     * His starter-pack words (the names and terms from his games and projects). In the keyboard they are My
     * words, which no correction ever touches (the provider's `isUsersOwn` check, and the user dictionary in
     * `isKnownWord`), so none of them can be changed there. This measures the model on its own, as if they
     * were not his: after any of twenty common words, with and without the table. The few it would take for
     * slips are listed, so a change in that list is noticed; each is a real English word only by accident
     * (`eben` → even, `grog` → frog), which is exactly why My words are exempt.
     */
    @Test
    fun davidsWordsAreNeverChanged() {
        val mine = StarterPack.words.map { it.lowercase() }.filter { w -> w.all { it.isLetter() } }
        val changed = sortedSetOf<String>()
        for (w in mine) {
            for (p in COMMON_PREVIOUS) {
                if (fix(p, w)?.autoCommit == true) changed += w
                if (fix(p, w, noTable = true)?.autoCommit == true) changed += w
            }
            if (contractionOf(w) != null && restores(w, null)) changed += "$w (apostrophe)"
        }
        println("David's words: ${mine.size}; the model alone would change $changed")
        assertTrue(mine.size > 140, "${mine.size} words")
        assertEquals(sortedSetOf("eben", "grog", "hp", "mcp", "tsx"), changed)
    }
}
