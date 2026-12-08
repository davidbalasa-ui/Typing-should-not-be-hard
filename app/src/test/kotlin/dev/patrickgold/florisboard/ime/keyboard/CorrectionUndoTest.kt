/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.keyboard

import dev.patrickgold.florisboard.ime.text.key.KeyCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CorrectionUndoTest {

    @Test
    fun `shift and the layer keys keep the undo`() {
        listOf(
            KeyCode.SHIFT, KeyCode.CAPS_LOCK, KeyCode.VIEW_CHARACTERS, KeyCode.VIEW_SYMBOLS,
            KeyCode.VIEW_SYMBOLS2, KeyCode.VIEW_NUMERIC, KeyCode.VIEW_NUMERIC_ADVANCED,
            KeyCode.VIEW_PHONE, KeyCode.VIEW_PHONE2, KeyCode.TOGGLE_NUMBER_ROW,
        ).forEach { assertTrue(CorrectionUndo.keepsUndo(it), "key $it") }
    }

    @Test
    fun `keys that edit or move the cursor let the undo go`() {
        listOf(
            'a'.code, '?'.code, KeyCode.SPACE, KeyCode.ENTER, KeyCode.DELETE_WORD, KeyCode.FORWARD_DELETE,
            KeyCode.ARROW_LEFT, KeyCode.CLIPBOARD_PASTE, KeyCode.UNDO,
        ).forEach { assertFalse(CorrectionUndo.keepsUndo(it), "key $it") }
    }

    @Test
    fun `the space typed after the correction is found`() {
        assertEquals(" ", CorrectionUndo.boundaryAfter("I walked ", "walked", 120))
        assertEquals("", CorrectionUndo.boundaryAfter("I walked", "walked", 120))
        assertEquals(",", CorrectionUndo.boundaryAfter("I walked,", "walked", 120))
    }

    @Test
    fun `nothing is put back once the text moved on`() {
        assertNull(CorrectionUndo.boundaryAfter("I walked t", "walked", 120))
        assertNull(CorrectionUndo.boundaryAfter("I walked  ", "walked", 120))
        assertNull(CorrectionUndo.boundaryAfter("", "walked", 120))
    }

    @Test
    fun `only the tail is compared when the cache is shorter than the correction`() {
        assertEquals(" ", CorrectionUndo.boundaryAfter("ababxed ", "walked", 2))
    }

    // ── Backspace right after a glide ──────────────────────────────────────────────────────────────

    @Test
    fun `a glided word with an added ending goes back to the shorter word the decoder offered`() {
        assertEquals("need", CorrectionUndo.glideUndoTarget("needed", listOf("seeded", "need", "heeded")))
        assertEquals("succeed", CorrectionUndo.glideUndoTarget("succeeded", listOf("succeed", "succeeds")))
        assertEquals("Need", CorrectionUndo.glideUndoTarget("Needed", listOf("Need")))
    }

    @Test
    fun `the longest shorter word wins`() {
        assertEquals("need", CorrectionUndo.glideUndoTarget("needed", listOf("nee", "need", "ne")))
        assertEquals("seeds", CorrectionUndo.glideUndoTarget("seedses", listOf("seed", "seeds")))
    }

    @Test
    fun `no shorter choice means the backspace deletes as before`() {
        assertNull(CorrectionUndo.glideUndoTarget("needed", listOf("seeded", "heeded")))
        assertNull(CorrectionUndo.glideUndoTarget("needed", emptyList()))
        // Not the start of the glided word.
        assertNull(CorrectionUndo.glideUndoTarget("needed", listOf("seed")))
        // Same word, or a longer one, is never a target.
        assertNull(CorrectionUndo.glideUndoTarget("need", listOf("need", "needed")))
        assertNull(CorrectionUndo.glideUndoTarget("needed", listOf("", " ")))
    }

    @Test
    fun `only a word ending comes off`() {
        assertEquals("walk", CorrectionUndo.glideUndoTarget("walking", listOf("walk")))
        assertEquals("stop", CorrectionUndo.glideUndoTarget("stopped", listOf("stop")))
        assertEquals("box", CorrectionUndo.glideUndoTarget("boxes", listOf("box")))
        assertNull(CorrectionUndo.glideUndoTarget("therefore", listOf("the", "there")))
        assertNull(CorrectionUndo.glideUndoTarget("therein", listOf("there")))
        assertNull(CorrectionUndo.glideUndoTarget("walker", listOf("walk")))
    }

    @Test
    fun `a short word is never shortened into another word`() {
        assertNull(CorrectionUndo.glideUndoTarget("your", listOf("you")))
        assertNull(CorrectionUndo.glideUndoTarget("then", listOf("the")))
        assertNull(CorrectionUndo.glideUndoTarget("and", listOf("an")))
        // A bare d makes a different word, not a form of the same one.
        assertNull(CorrectionUndo.glideUndoTarget("card", listOf("car")))
        assertNull(CorrectionUndo.glideUndoTarget("seed", listOf("see")))
        assertNull(CorrectionUndo.glideUndoTarget("wind", listOf("win")))
    }
}

/** The ↶ chip acts only while the cursor stands right behind its correction ([CorrectionUndo.standsBehind]). */
class UndoChipStandsBehindTest {
    private fun ask(text: String, front: String, inserted: String) =
        text.takeLast(front.length + inserted.length + 2)

    @Test
    fun `right after Space, punctuation, or with nothing behind`() {
        val front = "I want to go to the web "
        assertTrue(CorrectionUndo.standsBehind(front, "can", ask("${front}can ", front, "can"), frontIsStart = false))
        assertTrue(CorrectionUndo.standsBehind(front, "can", ask("${front}can?", front, "can"), frontIsStart = false))
        assertTrue(CorrectionUndo.standsBehind(front, "can", ask("${front}can", front, "can"), frontIsStart = false))
    }

    @Test
    fun `at the start of the field`() {
        assertTrue(CorrectionUndo.standsBehind("", "The", ask("The ", "", "The"), frontIsStart = true))
        assertTrue(CorrectionUndo.standsBehind("Hi ", "can", ask("Hi can ", "Hi ", "can"), frontIsStart = true))
        // The same words after other text are not that correction any more.
        assertFalse(CorrectionUndo.standsBehind("Hi ", "can", ask("Oh Hi can", "Hi ", "can"), frontIsStart = true))
        assertFalse(CorrectionUndo.standsBehind("", "The", ask("Oh The ", "", "The"), frontIsStart = true))
    }

    @Test
    fun `a next-word fix spanning two words`() {
        val front = "and then "
        assertTrue(CorrectionUndo.standsBehind(front, "I'll do", ask("${front}I'll do ", front, "I'll do"), frontIsStart = false))
    }

    @Test
    fun `not after Send cleared the field, a jump elsewhere, or more typing`() {
        val front = "my web "
        assertFalse(CorrectionUndo.standsBehind(front, "can", "", frontIsStart = false))
        assertFalse(CorrectionUndo.standsBehind(front, "can", ask("other text can ", front, "can"), frontIsStart = false))
        assertFalse(CorrectionUndo.standsBehind(front, "can", ask("${front}can I", front, "can"), frontIsStart = false))
        assertFalse(CorrectionUndo.standsBehind(front, "can", ask("${front}can  ", front, "can"), frontIsStart = false))
    }
}

class UndoChipWordAtEndTest {
    @Test
    fun `the word the cursor stands at after the text`() {
        assertEquals("sister", CorrectionUndo.wordAtEnd("Niah's sister"))
        assertEquals("Niah's", CorrectionUndo.wordAtEnd("I met Niah's"))
        assertEquals("", CorrectionUndo.wordAtEnd("I met Niah."))
        assertEquals("", CorrectionUndo.wordAtEnd("the "))
        assertEquals("", CorrectionUndo.wordAtEnd(""))
    }

    @Test
    fun `a restored accent or apostrophe is told apart from a changed word`() {
        assertTrue(CorrectionUndo.isRestoration("czesc", "cześć"))
        assertTrue(CorrectionUndo.isRestoration("didnt", "didn't"))
        assertTrue(CorrectionUndo.isRestoration("Uber", "über"))
        assertTrue(CorrectionUndo.isRestoration("wlasnie", "właśnie"))
        assertTrue(CorrectionUndo.isRestoration("coeur", "cœur"))
        assertFalse(CorrectionUndo.isRestoration("Kasmyra", "Kashmir"))
        assertFalse(CorrectionUndo.isRestoration("cam", "can"))
        assertFalse(CorrectionUndo.isRestoration("same", "same"))
    }
}

/**
 * Backspace takes a correction back only where it was made: the same proof as the ↶ chip
 * ([CorrectionUndo.standsBehind]), asked of the editor. "The text ends in the corrected word" alone also held
 * after a tap behind some other word, which the backspace then rewrote.
 */
class BackspaceUndoAnchorTest {
    private fun ask(text: String, front: String, inserted: String) =
        text.takeLast(front.length + inserted.length + 2)

    /** `teh` Space became `the ` here; the cursor is then put somewhere else before Backspace. */
    private val front = "I read it and then "
    private val text = "I breathe. See the note. ${front}the "

    private fun behind(cursor: Int) =
        CorrectionUndo.standsBehind(front, "the", ask(text.substring(0, cursor), front, "the"), frontIsStart = false)

    @Test
    fun `right behind the correction it is taken back`() {
        assertTrue(behind(text.length))
        assertTrue(behind(text.length - 1))
    }

    @Test
    fun `behind an earlier occurrence of the same word it is not`() {
        assertFalse(behind(text.indexOf("the note") + "the".length))
        assertFalse(behind(text.indexOf("the note") + "the ".length))
    }

    @Test
    fun `behind a longer word that ends in it it is not`() {
        assertFalse(behind(text.indexOf("breathe") + "breathe".length))
        assertFalse(behind(text.indexOf("breathe") + "breathe.".length))
    }

    @Test
    fun `the capital I is taken back only behind its own I`() {
        val iFront = "so "
        val field = "I think so I "
        fun at(cursor: Int) =
            CorrectionUndo.standsBehind(iFront, "I", ask(field.substring(0, cursor), iFront, "I"), frontIsStart = false)
        assertTrue(at(field.length))
        assertFalse(at(1))
        assertFalse(at(2))
    }
}
