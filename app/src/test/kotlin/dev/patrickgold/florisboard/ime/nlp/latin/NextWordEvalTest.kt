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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Measures [NextWordCheck]: a word judged again once the word after it is finished (TypeBetter, 2026-12-01,
 * from David's messages: "fox a letter", "its been typed", "Ill do that later").
 *
 * **Test set.** Every three-word run of the shipped trigram table (`en_trigrams.txt`, 100,000 runs), weighted
 * by how often it occurs. The check itself only reads the bigram table, and each run is judged with its own
 * occurrences taken out of both of its pairs first (`a b` and `b c` each lose the run's count), so the table
 * cannot vouch for the very sentence being tested.
 *
 * - **Harm:** the run as written. Any change to its middle word is a wrong swap.
 * - **Benefit:** the middle word replaced by each slip a finger makes onto another real word (one
 *   neighbouring key) and, for a word with an apostrophe, by the word without it. A fix is the original word
 *   coming back.
 */
class NextWordEvalTest {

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

        class Run(val a: String, val b: String, val c: String, val n: Int)

        fun plain(w: String) = w.isNotEmpty() && w.all { it in 'a'..'z' || it == '\'' }

        val runs: List<Run> by lazy {
            EvalKeyboard.dictFile("en_trigrams.txt").readLines().mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab < 0) return@mapNotNull null
                val parts = line.substring(0, tab).replace('’', '\'').split(' ')
                if (parts.size != 3 || !parts.all(::plain)) return@mapNotNull null
                Run(parts[0], parts[1], parts[2], line.substring(tab + 1).toInt())
            }
        }

        val contCache = HashMap<String, NgramIndex.Continuations>()
        fun after(p: String) = contCache.getOrPut(p) { bigrams.continuationsAfter(p) }

        fun sq(a: Char, b: Char): Float? {
            val layout = EvalKeyboard.layout
            val i = layout.indexOf(a)
            val j = layout.indexOf(b)
            if (i < 0 || j < 0) return null
            return layout.sqDistanceBetween(i, j)
        }

        /**
         * The bigram table as the check sees it while [held] is judged: on its own when null; with the run's
         * count taken out of its two pairs ([whole] false: the table still knows the pairs from elsewhere);
         * or with the two pairs taken out entirely ([whole] true: a sentence the table never saw).
         */
        class Table(val held: Run?, val whole: Boolean) {
            private val heldLeft = held?.let { "${it.a} ${it.b}" }
            private val heldRight = held?.let { "${it.b} ${it.c}" }
            private val n = held?.n?.toLong() ?: 0L
            private fun removed(raw: Long) = if (whole) raw else minOf(n, raw)
            fun count(k: String): Long {
                val raw = bigrams.countOf(k)
                val norm = k.replace('’', '\'')
                return if (norm == heldLeft || norm == heldRight) raw - removed(raw) else raw
            }
            fun cont(p: String): NgramIndex.Continuations {
                val base = after(p)
                if (held == null) return base
                val pair = when (p) {
                    held.a -> heldLeft
                    held.b -> heldRight
                    else -> null
                } ?: return base
                val raw = bigrams.countOf(pair)
                if (raw <= 0L) return base
                val gone = removed(raw)
                val total = base.total - gone
                val types = if (raw - gone <= 0L) base.types - 1 else base.types
                return if (types <= 0 || total <= 0L) NgramIndex.Continuations.NONE else NgramIndex.Continuations(total, types)
            }
        }

        fun judge(
            before: String?,
            typed: String,
            next: String,
            held: Run? = null,
            whole: Boolean = false,
            strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED,
        ): String? {
            val t = Table(held, whole)
            return NextWordCheck.judge(before, typed, next, freq, model, t::count, t::cont, ::sq, strength)
        }

        /** Whether Space already fixed [typed] (as [ContextualFixes] would, from the word before alone) to [meant]. */
        fun spaceFixed(before: String?, typed: String, meant: String, held: Run, whole: Boolean): Boolean {
            val t = Table(held, whole)
            return if ('\'' in meant) {
                ContextualFixes.mayRestoreContraction(typed, meant, before, freq, model, t::count, t::cont)
            } else {
                ContextualFixes.realWordFix(typed, before, freq, model, t::count, t::cont, ::sq, AutoCorrectStrength.BALANCED)
                    ?.let { it.autoCommit && it.word == meant } == true
            }
        }

        /** The slips of [w] that land on another real word, and its apostrophe-less spelling. */
        fun slipsOf(w: String): List<String> = buildList {
            if ('\'' in w) {
                val bare = w.replace("'", "")
                if (bare in freq) add(bare)
                return@buildList
            }
            for (i in w.indices) for (c in EvalKeyboard.neighbours[w[i]].orEmpty()) {
                val t = w.substring(0, i) + c + w.substring(i + 1)
                if (t in freq && !ContextualFixes.isVariant(t, w, i)) add(t)
            }
        }

        fun pct(a: Long, b: Long) = "%.2f %%".format(100.0 * a / b)

        class Tally(
            var total: Long = 0, var changed: Long = 0,
            var slips: Long = 0, var fixed: Long = 0, var wrong: Long = 0,
            /** Slips Space left standing, and how many of those this check then fixed. */
            var leftBySpace: Long = 0, var fixedAfterSpace: Long = 0,
            var apostropheSlips: Long = 0, var apostropheFixed: Long = 0,
            var apostropheLeft: Long = 0, var apostropheAfterSpace: Long = 0,
        ) {
            fun report(label: String) = "$label: correctly typed words changed ${pct(changed, total)} of $total; " +
                "slips fixed ${pct(fixed, slips)} of $slips (another wrong word ${pct(wrong, slips)}); " +
                "of the slips Space left, fixed ${pct(fixedAfterSpace, leftBySpace)}; apostrophes put back ${pct(apostropheFixed, apostropheSlips)} of $apostropheSlips, ${pct(apostropheAfterSpace, apostropheLeft)} of those Space left"
        }

        fun measure(
            withBefore: Boolean,
            whole: Boolean,
            strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED,
            sample: Int = 1,
        ): Tally {
            val t = Tally()
            runs.forEachIndexed { i, r ->
                if (i % sample != 0 || r.b !in freq) return@forEachIndexed
                val before = if (withBefore) r.a else null
                t.total += r.n
                if (judge(before, r.b, r.c, r, whole, strength) != null) t.changed += r.n
                if ((freq[r.b] ?: 0) < AutoCommitGate.MIN_FREQ) return@forEachIndexed
                for (s in slipsOf(r.b)) {
                    t.slips += r.n
                    val got = judge(before, s, r.c, r, whole, strength)
                    when (got) {
                        null -> {}
                        r.b -> t.fixed += r.n
                        else -> t.wrong += r.n
                    }
                    if ('\'' in r.b) {
                        t.apostropheSlips += r.n
                        if (got == r.b) t.apostropheFixed += r.n
                    }
                    if (!spaceFixed(before, s, r.b, r, whole)) {
                        t.leftBySpace += r.n
                        if (got == r.b) t.fixedAfterSpace += r.n
                        if ('\'' in r.b) {
                            t.apostropheLeft += r.n
                            if (got == r.b) t.apostropheAfterSpace += r.n
                        }
                    }
                }
            }
            return t
        }
    }

    // ── What David typed ─────────────────────────────────────────────────────────────────────────

    @Test
    fun davidsSlipsAreFixedOnceTheNextWordIsTyped() {
        assertEquals("i'll", judge(null, "ill", "do"), "Ill do that later")
        assertEquals("to", judge("have", "tk", "go"), "have tk go back")
        assertEquals("use", judge("won't", "ise", "again"), "won't ise again")
        // The first word of a sentence: Space has no word before it to go on, so only the next word can tell.
        for ((typed, next, meant) in listOf(
            Triple("jt", "is", "it"), Triple("wr", "are", "we"), Triple("od", "course", "of"),
            Triple("dp", "you", "do"), Triple("ans", "then", "and"),
        )) assertEquals(meant, judge(null, typed, next), "$typed $next")
    }

    /**
     * What one word either side cannot settle, kept as typed (the model's numbers are in the decision doc):
     * `and fox a` (fix is only 9× likelier), `its been` after an unknown word (7.3×, just under the bar),
     * `getting if the`, `bloat out token`, `your done` (everyday words both).
     */
    @Test
    fun whatOneWordEachSideCannotSettleStays() {
        assertNull(judge("and", "fox", "a"))
        assertNull(judge("getting", "if", "the"))
        assertNull(judge("bloat", "out", "token"))
        assertNull(judge("when", "your", "done"))
    }

    @Test
    fun ordinaryEnglishStays() {
        for ((b, w, n) in listOf(
            Triple("the", "fox", "jumped"), Triple("very", "ill", "and"), Triple("its", "own", "way"),
            Triple("of", "its", "own"), Triple("we", "were", "there"), Triple("as", "well", "as"),
            Triple("dash", "cam", "footage"), Triple("i", "said", "no"), Triple("the", "pope", "said"),
            Triple("we", "were", "going"), Triple("they", "were", "going"),
        )) assertNull(judge(b, w, n), "$b $w $n")
    }

    @Test
    fun writtenKeepsThePronounAndCapitals() {
        assertEquals("I'll", NextWordCheck.written("i'll", "Ill"))
        assertEquals("I'll", NextWordCheck.written("i'll", "ill"))
        assertEquals("Fix", NextWordCheck.written("fix", "Fox"))
        assertEquals("it's", NextWordCheck.written("it's", "its"))
    }

    @Test
    fun cautiousNeverSwaps() {
        assertNull(judge(null, "ill", "do", strength = AutoCorrectStrength.CAUTIOUS))
        assertNull(judge("have", "tk", "go", strength = AutoCorrectStrength.CAUTIOUS))
    }

    // ── Cost and benefit ─────────────────────────────────────────────────────────────────────────

    /** Sentences the table never saw: both pairs of each run taken out entirely. The pessimistic bound. */
    @Test
    fun runsTheTableNeverSaw() {
        val t = measure(withBefore = true, whole = true)
        println(t.report("next word, pairs removed"))
        assertTrue(t.total > 1_500_000 && t.slips > 5_000_000)
        assertTrue(100.0 * t.changed / t.total < 0.05, "changes ${pct(t.changed, t.total)} of correctly typed words")
        assertTrue(100.0 * t.apostropheFixed / t.apostropheSlips > 60.0, "apostrophes ${pct(t.apostropheFixed, t.apostropheSlips)}")
    }

    /** Each run's own count taken out of its pairs: the table still knows them from other sentences. */
    @Test
    fun runsWithTheirOwnCountTakenOut() {
        val t = measure(withBefore = true, whole = false)
        println(t.report("next word, own count removed"))
        assertTrue(100.0 * t.changed / t.total < 0.01, "changes ${pct(t.changed, t.total)} of correctly typed words")
        assertTrue(100.0 * t.fixed / t.slips > 70.0, "fixes only ${pct(t.fixed, t.slips)} of slips")
    }

    @Test
    fun atTheStartOfASentence() {
        val t = measure(withBefore = false, whole = true)
        println(t.report("next word, no word before, pairs removed"))
        assertTrue(100.0 * t.changed / t.total < 0.05, "changes ${pct(t.changed, t.total)} of correctly typed words")
        // Space has no word before to go on here, so this check is the only one that can fix a slip.
        assertTrue(100.0 * t.fixedAfterSpace / t.leftBySpace > 25.0, "fixes ${pct(t.fixedAfterSpace, t.leftBySpace)} of what Space left")
    }

    @Test
    fun aggressiveStaysUnderItsCeiling() {
        val t = measure(withBefore = true, whole = true, strength = AutoCorrectStrength.AGGRESSIVE, sample = 3)
        println(t.report("next word, Aggressive, pairs removed (every 3rd run)"))
        assertTrue(100.0 * t.changed / t.total < 0.1)
    }

    /** His starter-pack words are My words in the keyboard, which nothing changes; this lists what the model alone would take. */
    @Test
    fun davidsWordsBetweenCommonWords() {
        val mine = StarterPack.words.map { it.lowercase() }.filter { w -> w.all { it in 'a'..'z' } && w in freq }
        val changed = sortedSetOf<String>()
        for (w in mine) for (b in listOf("the", "a", "my", "i", "and")) for (n in listOf("is", "and", "the", "to")) {
            if (judge(b, w, n) != null) changed += w
        }
        println("David's words in the word list: ${mine.size}; the model alone would change $changed")
    }
}
