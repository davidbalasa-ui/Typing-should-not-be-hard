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
import kotlin.test.assertNull

/**
 * The English pronoun "I" (issue #333), and — the actual point of the tests — every language in which
 * the same letter must be left exactly as it was typed.
 *
 * A rule this small does not need guarding against being wrong; it needs guarding against being
 * *widened*. `i` is an ordinary, extremely common word in at least two of the languages this keyboard
 * ships layouts for, so the language check is not a refinement of the feature, it is the feature. Any
 * future edit that reaches this file should have to delete one of the tests below on purpose.
 */
class StandaloneCapitalizationTest {

    private fun cap(word: String, language: String) =
        LatinLanguageProvider.standaloneCapitalizationIn(word, language)

    @Test
    fun `English capitalises a lone i`() {
        assertEquals("I", cap("i", "en"))
        // The language tag arrives from the subtype's locale, whatever case it happens to carry.
        assertEquals("I", cap("i", "EN"))
    }

    @Test
    fun `Polish i means and, and is left alone`() {
        // "chleb i masło". Capitalising the conjunction would be wrong in every sentence it appears in,
        // and it appears in a great many of them.
        assertNull(cap("i", "pl"))
    }

    @Test
    fun `Italian i is a plural article, and is left alone`() {
        // "i libri".
        assertNull(cap("i", "it"))
    }

    @Test
    fun `no other language is touched`() {
        for (language in listOf("de", "fr", "es", "pt", "nl", "cs", "tr", "hu", "ru", "hi")) {
            assertNull(cap("i", language), "$language must not capitalise a lone i")
        }
    }

    @Test
    fun `no other word is touched`() {
        // Notably `a`, the other English one-letter word, which is not capitalised — and anything the
        // dictionary is already responsible for.
        for (word in listOf("a", "is", "it", "in", "hello", "iphone")) {
            assertNull(cap(word, "en"), "$word must be left to the dictionary")
        }
    }

    @Test
    fun `English capitalises the contractions of I`() {
        // Typed with the apostrophe mid-sentence, or glided (the dictionary spells them in lower case).
        assertEquals("I'm", cap("i'm", "en"))
        assertEquals("I'll", cap("i'll", "en"))
        assertEquals("I've", cap("i've", "en"))
        assertEquals("I'd", cap("i'd", "en"))
        // The typographic apostrophe some layouts type is kept as it is.
        assertEquals("I\u2019m", cap("i\u2019m", "en"))
    }

    @Test
    fun `only the four contractions, only in English, and only from lower case`() {
        for (word in listOf("i's", "i't", "i'", "i'mm", "i'll's", "it's", "is", "im", "ill", "id", "i-m")) {
            assertNull(cap(word, "en"), "$word is not a contraction of I")
        }
        // Italian elides before a vowel and Polish has no such word: neither may be touched.
        for (language in listOf("it", "pl", "fr", "de")) {
            assertNull(cap("i'm", language), "$language must not capitalise i'm")
            assertNull(cap("i'd", language), "$language must not capitalise i'd")
        }
        assertNull(cap("I'm", "en"))
        assertNull(cap("I'M", "en"))
    }

    @Test
    fun `English capitalises days, months, names and places typed in lower case`() {
        // Audit A1-03: en.json stores all of these in lower case, so nothing else capitalises them.
        assertEquals("Monday", cap("monday", "en"))
        assertEquals("January", cap("january", "en"))
        assertEquals("London", cap("london", "en"))
        assertEquals("David", cap("david", "en"))
        assertEquals("English", cap("english", "en"))
        assertEquals("David's", cap("david's", "en"))
        // Typed with a capital already: nothing to do, so no undo is armed for a keystroke that changes nothing.
        assertNull(cap("London", "en"))
        assertNull(cap("LONDON", "en"))
    }

    @Test
    fun `names that are also everyday words, and other languages, are left alone`() {
        for (word in listOf("may", "march", "will", "mark", "bill", "rose", "turkey", "polish", "nice", "reading")) {
            assertNull(cap(word, "en"), "$word is an everyday English word")
        }
        // Names too often meant as another word, or a one-key slip of one: recognised, never capitalised alone.
        for (word in listOf("china", "amy", "tim", "luke", "paris", "finnish", "usa", "vegas")) {
            assertNull(cap(word, "en"), "$word is too often another word")
        }
        for (language in listOf("de", "fr", "es", "it", "pl")) {
            assertNull(cap("london", language), "$language has its own rules for names")
            assertNull(cap("monday", language))
        }
    }

    @Test
    fun `an already capital I is not rewritten`() {
        // Nothing to do, and returning "I" here would arm a backspace-undo that restores what is already
        // on screen — a keystroke that appears to do nothing.
        assertNull(cap("I", "en"))
    }
}
