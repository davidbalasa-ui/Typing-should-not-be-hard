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
 * Measures [SpellingSlips] on the shipped en.json (TypeBetter, 2026-12-01, from David's messages:
 * `shpuldnt`, `sentance`, `apostrophy`).
 *
 * - **Contraction slips:** every contraction of the word list (frequency 170+) without its apostrophe and
 *   with each one-slip typo a finger makes (a neighbouring key in place of a letter or added, a letter
 *   left out or doubled, two letters swapped) that is not itself a word. Fixed = swapped in on Space.
 * - **Vowel slips:** every word of five letters or more (frequency 170+) with one vowel (not the last letter) written as
 *   another that is not itself a word.
 * - **Must stay:** German words absent from en.json ([EvalKeyboard.isForeignStandIn]), the stand-ins for
 *   names and jargon typed on purpose. Any swap is harm.
 */
class SpellingSlipEvalTest {

    private companion object {
        val en: Map<String, Int> by lazy {
            val out = HashMap<String, Int>()
            for ((w, f) in EvalKeyboard.readDict("en.json")) {
                val k = w.lowercase()
                if ((out[k] ?: -1) < f) out[k] = f
            }
            out
        }
        val enSorted by lazy { en.keys.sorted().toTypedArray() }
        val alphabet by lazy { en.keys.flatMapTo(HashSet()) { it.asIterable() } }
        val contractions by lazy { SpellingSlips.ContractionIndex(en) }

        val sq: (Char, Char) -> Float? = { a, b ->
            val l = EvalKeyboard.layout
            val i = l.indexOf(a)
            val j = l.indexOf(b)
            if (i < 0 || j < 0) null else l.sqDistanceBetween(i, j)
        }

        fun nearOtherWord(typed: String) =
            EditDistance.edits1(typed, alphabet).any { it != typed && it in en && it !in contractions.aliases }

        fun startsAWord(typed: String): Boolean {
            var i = enSorted.binarySearch(typed).let { if (it < 0) -it - 1 else it }
            while (i < enSorted.size && enSorted[i].startsWith(typed)) {
                if (enSorted[i] != typed) return true
                i++
            }
            return false
        }

        fun contraction(typed: String, strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED) =
            if (typed in en) null
            else SpellingSlips.contractionSlip(typed, contractions, sq, strength, nearOtherWord(typed))

        fun vowel(typed: String, strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED) =
            if (typed in en) null
            else SpellingSlips.vowelSlip(typed, en, strength, othersWouldCommit = false, isPrefixOfWord = startsAWord(typed))

        fun fingerSlips(w: String): Set<String> = buildSet {
            for (i in w.indices) {
                add(w.removeRange(i, i + 1))
                for (n in EvalKeyboard.neighbours[w[i]].orEmpty()) {
                    add(w.substring(0, i) + n + w.substring(i + 1))
                    add(w.substring(0, i) + n + w.substring(i))
                    add(w.substring(0, i + 1) + n + w.substring(i + 1))
                }
                add(w.substring(0, i + 1) + w[i] + w.substring(i + 1))
                if (i + 1 < w.length) add(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2))
            }
            remove(w)
        }

        val mustStay: List<String> by lazy {
            EvalKeyboard.readDict("de.json").keys.map { it.lowercase() }.distinct()
                .filter { EvalKeyboard.typeable(it) && EvalKeyboard.isForeignStandIn(it, en) }
        }

        fun pct(n: Int, of: Int) = "%.2f %%".format(100.0 * n / of)
    }

    // ── What David typed ─────────────────────────────────────────────────────────────────────────

    @Test
    fun davidsMisspellings() {
        assertEquals("shouldn't", contraction("shpuldnt")?.word)
        assertTrue(contraction("shpuldnt")!!.autoCommit)
        assertEquals("sentence", vowel("sentance")?.word)
        assertTrue(vowel("sentance")!!.autoCommit)
        assertEquals("separate", vowel("seperate")?.word)
        assertEquals("definitely", vowel("definately")?.word)
        // `apostrophy`: the last letter is left to the ordinary one-edit fix, which offers apostrophe.
        assertNull(vowel("apostrophy"))
    }

    @Test
    fun cautiousOnlyOffers() {
        assertFalse(contraction("shpuldnt", AutoCorrectStrength.CAUTIOUS)!!.autoCommit)
        assertFalse(vowel("sentance", AutoCorrectStrength.CAUTIOUS)!!.autoCommit)
    }

    @Test
    fun theOrdinaryApostropheCaseIsLeftWhereItWas() {
        assertNull(contraction("shouldnt"), "no slip: the apostrophe rule already has it")
        assertNull(contraction("dont"))
    }

    // ── Cost and benefit ─────────────────────────────────────────────────────────────────────────

    @Test
    fun contractionSlips() {
        var slips = 0
        var fixed = 0
        var wrong = 0
        for (form in contractions.byBare.values.toSortedSet()) {
            for (t in fingerSlips(form.replace("'", ""))) {
                if (t in en || t in contractions.byBare) continue
                slips++
                val r = contraction(t) ?: continue
                if (r.autoCommit) if (r.word == form) fixed++ else wrong++
            }
        }
        var harmed = 0
        val harm = ArrayList<String>()
        for (w in mustStay) contraction(w)?.takeIf { it.autoCommit }?.let { harmed++; if (harm.size < 12) harm += "$w→${it.word}" }
        println("contraction slips: ${contractions.byBare.size} contractions, $slips slips, fixed ${pct(fixed, slips)}, another contraction ${pct(wrong, slips)}; German stand-ins swapped $harmed of ${mustStay.size} (${pct(harmed, mustStay.size)}) $harm")
        assertTrue(slips > 2_000)
        assertTrue(100.0 * fixed / slips > 50.0)
        assertTrue(100.0 * harmed / mustStay.size < 0.1)
    }

    @Test
    fun vowelSlips() {
        var slips = 0
        var fixed = 0
        var wrong = 0
        for ((w, f) in en) {
            if (f < SpellingSlips.MIN_FREQ || w.length < SpellingSlips.VOWEL_MIN_LEN || !w.all { it in 'a'..'z' }) continue
            for (i in 0 until w.length - 1) {
                if (w[i] !in "aeiouy") continue
                for (v in "aeiouy") {
                    if (v == w[i]) continue
                    val t = w.substring(0, i) + v + w.substring(i + 1)
                    if (t in en) continue
                    slips++
                    val r = vowel(t) ?: continue
                    if (r.autoCommit) if (r.word == w) fixed++ else wrong++
                }
            }
        }
        var harmed = 0
        val harm = ArrayList<String>()
        for (w in mustStay) vowel(w)?.takeIf { it.autoCommit }?.let { harmed++; if (harm.size < 15) harm += "$w→${it.word}" }
        println("vowel slips: $slips slips, fixed ${pct(fixed, slips)}, another word ${pct(wrong, slips)}; German stand-ins swapped $harmed of ${mustStay.size} (${pct(harmed, mustStay.size)}) $harm")
        assertTrue(slips > 50_000)
        assertTrue(100.0 * fixed / slips > 40.0)
        assertTrue(100.0 * harmed / mustStay.size < 1.0)
    }

    /** David's starter-pack words are My words in the keyboard (never corrected); this lists what the rules alone would take. */
    @Test
    fun davidsWords() {
        val mine = StarterPack.words.map { it.lowercase() }.filter { w -> w.all { it in 'a'..'z' } && w !in en }
        val changed = mine.filter { contraction(it)?.autoCommit == true || vowel(it)?.autoCommit == true }
        println("David's words not in the word list: ${mine.size}; the rules alone would change $changed")
    }
}
