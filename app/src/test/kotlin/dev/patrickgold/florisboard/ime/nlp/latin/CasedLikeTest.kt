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

import dev.patrickgold.florisboard.lib.FlorisLocale
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The case a correction or completion is written in ([LatinLanguageProvider.casedLike]): the case of the
 * word it replaces. A word typed in capitals used to come back in Title case (`RAED` → `Read`).
 */
class CasedLikeTest {

    private fun cased(typed: String, dictWord: String) = LatinLanguageProvider.casedLike(typed, dictWord)

    @Test
    fun `a word typed in capitals is corrected and completed in capitals`() {
        assertEquals("READ", cased("RAED", "read"))
        assertEquals("DON'T", cased("DONT", "don't"))
        assertEquals("HELLO", cased("HEL", "hello"))
        assertEquals("I'M", cased("IM", "I'm"))
        // Two letters are enough, and what is not a letter does not count against it.
        assertEquals("OKAY", cased("OK", "okay"))
        assertEquals("CAN'T", cased("CAN'", "can't"))
    }

    @Test
    fun `a capital first letter is carried over, as before`() {
        assertEquals("Read", cased("Raed", "read"))
        assertEquals("Hello", cased("H", "hello"))
        assertEquals("Hello", cased("He", "hello"))
        // One capital letter is how a sentence starts: it never shouts.
        assertEquals("Am", cased("A", "am"))
        assertEquals("I'm", cased("I", "I'm"))
    }

    @Test
    fun `lower case and mixed case leave the dictionary's spelling alone`() {
        assertEquals("read", cased("raed", "read"))
        assertEquals("iPhone", cased("iphon", "iPhone"))
        assertEquals("Berlin", cased("berln", "Berlin"))
        assertEquals("The", cased("THe", "the"))
        assertEquals("McDonald", cased("Mcdonal", "McDonald"))
    }

    @Test
    fun `capitals follow the keyboard language`() {
        val turkish = FlorisLocale.from("tr")
        assertEquals("GELİN", LatinLanguageProvider.casedLike("GELN", "gelin", turkish))
        assertEquals("İyi", LatinLanguageProvider.casedLike("Iy", "iyi", turkish))
        assertEquals("GELIN", LatinLanguageProvider.casedLike("GELN", "gelin", FlorisLocale.ENGLISH))
    }

    @Test
    fun `a script without capitals is never shouted`() {
        assertEquals("שלום", cased("שלו", "שלום"))
        assertEquals("नमस्ते", cased("नमस", "नमस्ते"))
    }
}
