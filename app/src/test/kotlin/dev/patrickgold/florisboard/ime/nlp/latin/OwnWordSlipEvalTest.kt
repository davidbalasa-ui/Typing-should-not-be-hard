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

import com.typebetter.personal.StarterPack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A finger slip in one of the user's own words: `xyloz` for Xylos ([OwnWordSlipGate]). Measured with the
 * starter pack as My words (the real list on David's phone) against the shipped en.json, asking the gate
 * exactly what the keyboard asks it.
 *
 * Two populations:
 * - **Slips**: every one-slip typo of a starter-pack word of 4+ letters a finger makes (a letter left out,
 *   a neighbouring key added or put in its place, two letters swapped) that is not itself an English word.
 * - **Must stay**: German words absent from en.json, the stand-in for names and jargon the user types on
 *   purpose ([EvalKeyboard.isForeignStandIn]). Turning one into a My word is harm.
 */
class OwnWordSlipEvalTest {

    private val en: Map<String, Int> by lazy {
        val out = HashMap<String, Int>()
        for ((w, f) in EvalKeyboard.readDict("en.json")) {
            val k = w.lowercase()
            if (EvalKeyboard.typeable(k)) out[k] = maxOf(out[k] ?: 0, f)
        }
        out
    }
    private val enSorted by lazy { en.keys.sorted().toTypedArray() }
    private val alphabet by lazy { en.keys.flatMapTo(HashSet()) { it.asIterable() } }

    /** My words, folded, as the keyboard keeps them. */
    private val mine: Set<String> = StarterPack.words.map { it.lowercase() }.toSet()
    private val mineSorted = mine.sorted().toTypedArray()

    private val layout = EvalKeyboard.layout
    private val sqDistance: (Char, Char) -> Float? = { a, b ->
        if (a == b) 0f else {
            val ia = layout.indexOf(a)
            val ib = layout.indexOf(b)
            if (ia < 0 || ib < 0) null else layout.sqDistanceBetween(ia, ib)
        }
    }

    private fun startsOther(sorted: Array<String>, typed: String, except: String?): Boolean {
        var i = sorted.binarySearch(typed).let { if (it < 0) -it - 1 else it }
        while (i < sorted.size && sorted[i].startsWith(typed)) {
            if (sorted[i] != typed && sorted[i] != except) return true
            i++
        }
        return false
    }

    /** What the keyboard decides for [typed], the way `LatinLanguageProvider` asks the gate. */
    private fun decide(typed: String, strength: AutoCorrectStrength): String? {
        if (typed in en || typed in mine) return null // a known word is never corrected
        val edits = EditDistance.edits1(typed, alphabet + mine.flatMap { it.asIterable() })
        val ownFixes = edits.filter { it in mine && it != typed }.sorted()
        if (ownFixes.isEmpty()) return null
        val only = ownFixes.singleOrNull()
        return OwnWordSlipGate.judge(
            typed = typed,
            ownFixes = ownFixes,
            isOnMyWords = { it in mine },
            dictionaryHasNear = edits.any { it != typed && it in en },
            startsOthers = startsOther(enSorted, typed, null) || startsOther(mineSorted, typed, only),
            strength = strength,
            sqDistance = sqDistance,
        )
    }

    private fun fingerSlips(w: String): Set<String> = buildSet {
        for (i in w.indices) {
            add(w.removeRange(i, i + 1))
            for (n in EvalKeyboard.neighbours[w[i]].orEmpty()) {
                add(w.substring(0, i) + n + w.substring(i + 1))
                add(w.substring(0, i) + n + w.substring(i))
                add(w.substring(0, i + 1) + n + w.substring(i + 1))
            }
            add(w.substring(0, i + 1) + w[i] + w.substring(i + 1)) // a doubled letter
            if (i + 1 < w.length) add(w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2))
        }
        remove(w)
    }

    private val slips: List<Pair<String, String>> by lazy {
        mine.filter { it.length >= 4 && EvalKeyboard.typeable(it) }.sorted().flatMap { w ->
            fingerSlips(w).filter { it !in en && it !in mine }.map { it to w }
        }
    }

    private val mustStay: List<String> by lazy {
        EvalKeyboard.readDict("de.json").keys.map { it.lowercase() }.distinct()
            .filter { EvalKeyboard.typeable(it) && EvalKeyboard.isForeignStandIn(it, en) && it !in mine }
    }

    private fun pct(n: Int, of: Int) = if (of == 0) 0.0 else 100.0 * n / of

    @Test
    fun `xyloz becomes Xylos`() {
        assertEquals("xylos", decide("xyloz", AutoCorrectStrength.BALANCED))
        assertEquals("xylos", decide("xyloz", AutoCorrectStrength.AGGRESSIVE))
        assertNull(decide("xyloz", AutoCorrectStrength.CAUTIOUS))
        // Two letters swapped, one left out, one too many.
        assertEquals("kasmyra", decide("kasmyar", AutoCorrectStrength.BALANCED))
        assertEquals("zephaniah", decide("zephanih", AutoCorrectStrength.BALANCED))
        assertEquals("nephryon", decide("nephryonn", AutoCorrectStrength.BALANCED))
    }

    @Test
    fun `measured on the starter pack`() {
        val rows = mutableListOf<String>()
        for (strength in AutoCorrectStrength.entries) {
            var fixed = 0
            var wrong = 0
            for ((typed, meant) in slips) {
                val got = decide(typed, strength) ?: continue
                if (got == meant) fixed++ else wrong++
            }
            val swapped = mustStay.filter { decide(it, strength) != null }
            // A plural of a My word is typed on purpose (review of PR #33: niahs → Niah).
            val plurals = mine.filter { EvalKeyboard.typeable(it) }.map { it + "s" }.filter { it !in en && it !in mine }
            val pluralsSwapped = plurals.filter { decide(it, strength) != null }
            assertEquals(emptyList<String>(), pluralsSwapped, "$strength swapped plurals of My words")
            rows += "%-10s slips n=%d fixed %.1f %% wrong word %.2f %%   must-stay n=%d swapped %d (%.3f %%) %s"
                .format(strength, slips.size, pct(fixed, slips.size), pct(wrong, slips.size), mustStay.size,
                    swapped.size, pct(swapped.size, mustStay.size), swapped.take(10).map { it to decide(it, strength) })
            when (strength) {
                AutoCorrectStrength.CAUTIOUS -> assertEquals(0, fixed + wrong + swapped.size)
                AutoCorrectStrength.BALANCED -> {
                    assertTrue(pct(fixed, slips.size) >= 70.0, rows.last())
                    assertEquals(0, wrong, rows.last())
                    assertTrue(pct(swapped.size, mustStay.size) <= 0.05, rows.last())
                }
                AutoCorrectStrength.AGGRESSIVE -> {
                    assertTrue(pct(fixed, slips.size) >= 70.0, rows.last())
                    assertEquals(0, wrong, rows.last())
                    assertTrue(pct(swapped.size, mustStay.size) <= 0.1, rows.last())
                }
            }
        }
        println(rows.joinToString("\n"))
    }
}
