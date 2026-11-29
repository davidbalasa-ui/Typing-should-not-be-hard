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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OwnWordSlipGateTest {

    private val layout = EvalKeyboard.layout
    private val sq: (Char, Char) -> Float? = { a, b ->
        if (a == b) 0f else {
            val ia = layout.indexOf(a)
            val ib = layout.indexOf(b)
            if (ia < 0 || ib < 0) null else layout.sqDistanceBetween(ia, ib)
        }
    }

    private fun judge(
        typed: String,
        own: List<String> = listOf("xylos"),
        myWords: Set<String> = setOf("xylos", "sheldon", "kasmyra", "lorelei"),
        dictionaryHasNear: Boolean = false,
        startsOthers: Boolean = false,
        strength: AutoCorrectStrength = AutoCorrectStrength.BALANCED,
    ) = OwnWordSlipGate.judge(typed, own, { it in myWords }, dictionaryHasNear, startsOthers, strength, sq)

    @Test
    fun `a neighbouring key in a My word is fixed`() {
        assertEquals("xylos", judge("xyloz"))
        assertEquals("xylos", judge("xyloz", strength = AutoCorrectStrength.AGGRESSIVE))
    }

    @Test
    fun `never at Cautious`() {
        assertNull(judge("xyloz", strength = AutoCorrectStrength.CAUTIOUS))
    }

    @Test
    fun `a dictionary word one edit away leaves it to the ordinary rules`() {
        assertNull(judge("xyloz", dictionaryHasNear = true))
    }

    @Test
    fun `a typed word that starts other words may be half typed`() {
        assertNull(judge("xyloz", startsOthers = true))
    }

    @Test
    fun `two own words one edit away is a guess`() {
        assertNull(judge("xyloz", own = listOf("xylos", "xyloa"), myWords = setOf("xylos", "xyloa")))
    }

    @Test
    fun `a word only learned from typing is offered, not swapped`() {
        assertNull(judge("xyloz", myWords = emptySet()))
    }

    @Test
    fun `short words say too little`() {
        assertNull(judge("kaz", own = listOf("kas"), myWords = setOf("kas")))
        assertNull(judge("kaz", own = listOf("kas"), myWords = setOf("kas"), strength = AutoCorrectStrength.AGGRESSIVE))
        assertNull(judge("nia", own = listOf("niah"), myWords = setOf("niah")))
    }

    @Test
    fun `four letters are enough`() {
        // David, 2026-11-29: "why not 4 letter words too?"
        assertEquals("garth", judge("garh", own = listOf("garth"), myWords = setOf("garth")))
        assertEquals("niah", judge("niag", own = listOf("niah"), myWords = setOf("niah")))
        assertEquals("niah", judge("niag", own = listOf("niah"), myWords = setOf("niah"), strength = AutoCorrectStrength.AGGRESSIVE))
    }

    @Test
    fun `a plural of a My word is kept`() {
        for (strength in listOf(AutoCorrectStrength.BALANCED, AutoCorrectStrength.AGGRESSIVE)) {
            assertNull(judge("niahs", own = listOf("niah"), myWords = setOf("niah"), strength = strength))
            assertNull(judge("lylas", own = listOf("lyla"), myWords = setOf("lyla"), strength = strength))
            assertNull(judge("xyloss", own = listOf("xylos"), strength = strength))
        }
        // Any other letter on the end is still a slip.
        assertEquals("niah", judge("niahj", own = listOf("niah"), myWords = setOf("niah")))
    }

    @Test
    fun `a far key is a different name at Balanced`() {
        // t is nowhere near d: Shelton is a name of its own.
        assertNull(judge("shelton", own = listOf("sheldon")))
        assertEquals("sheldon", judge("shelton", own = listOf("sheldon"), strength = AutoCorrectStrength.AGGRESSIVE))
        // s is next to d.
        assertEquals("sheldon", judge("shelson", own = listOf("sheldon")))
    }

    @Test
    fun `finger slips`() {
        fun slip(typed: String, meant: String, near: Boolean = true) = OwnWordSlipGate.isFingerSlip(typed, meant, near, sq)
        assertTrue(slip("xyloz", "xylos"))
        assertTrue(slip("kasmyar", "kasmyra"))
        assertTrue(slip("kasmya", "kasmyra"))
        assertTrue(slip("kasmyyra", "kasmyra"))
        assertFalse(slip("xylop", "xylos"))
        assertTrue(slip("xylop", "xylos", near = false))
        assertTrue(slip("xylso", "xylos"))
        assertFalse(slip("xylos", "xylos"))
        assertFalse(slip("xyl", "xylos"))
        assertFalse(slip("xzlop", "xylos", near = false))
        assertFalse(slip("ysxlo", "xylos", near = false))
    }
}
