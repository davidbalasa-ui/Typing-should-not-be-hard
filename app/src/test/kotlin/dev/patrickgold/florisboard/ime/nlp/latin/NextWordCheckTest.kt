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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Where [NextWordCheck] may act in the text after Space: exactly `word next ` at the end, nothing else. */
class NextWordCheckTest {

    @Test
    fun findsTheWordBeforeAndAfter() {
        val at = NextWordCheck.locate("so I went back and fox a ", "fox")!!
        assertEquals("and", at.before)
        assertEquals("a", at.next)
        assertEquals("fox a ".length, at.length)
    }

    @Test
    fun aSentenceStartHasNoWordBefore() {
        assertNull(NextWordCheck.locate("Ill do ", "Ill")!!.before)
        assertNull(NextWordCheck.locate("Done. Ill do ", "Ill")!!.before)
        assertNull(NextWordCheck.locate("Ok, ill do ", "ill")!!.before)
        assertNull(NextWordCheck.locate("Thanks\nill do ", "ill")!!.before, "a new line")
    }

    @Test
    fun apostrophesBelongToTheWords() {
        val at = NextWordCheck.locate("cam ans didn’t ", "ans")!!
        assertEquals("cam", at.before)
        assertEquals("didn’t", at.next)
        assertEquals("can't", NextWordCheck.locate("i can’t ill do ", "ill")!!.before)
    }

    @Test
    fun anythingElseInBetweenLeavesTheTextAlone() {
        assertNull(NextWordCheck.locate("fox a", "fox"), "no space after the new word")
        assertNull(NextWordCheck.locate("fox. a ", "fox"), "punctuation between")
        assertNull(NextWordCheck.locate("fox  a ", "fox"), "two spaces between")
        assertNull(NextWordCheck.locate("foxes a ", "fox"), "not the same word")
        assertNull(NextWordCheck.locate("afox a ", "fox"), "part of a longer word")
        assertNull(NextWordCheck.locate("fox 2 ", "fox"), "a number is not a word")
        assertNull(NextWordCheck.locate("fox a ", ""), "no anchor")
    }
}
