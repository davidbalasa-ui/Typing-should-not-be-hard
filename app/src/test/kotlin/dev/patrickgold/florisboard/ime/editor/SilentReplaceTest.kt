/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * When the keyboard has to correct its own copy of the text after a replacement, because the app will send
 * no selection update for it ([SilentReplace]). Taking back `Jon` → `Job` left the keyboard reading `Job`.
 */
class SilentReplaceTest {

    private fun after(
        before: String,
        deleteBefore: Int,
        text: String,
        cursor: Boolean = true,
        composing: Boolean = false,
    ) = SilentReplace.textBeforeCursor(before, deleteBefore, text, isCursor = cursor, isComposing = composing)

    @Test
    fun `taking back a same-length correction rewrites the cached text`() {
        assertEquals("Hi Jon ", after("Hi Job ", 4, "Jon "))
        assertEquals("teh ", after("the ", 4, "teh "))
        assertEquals("a form,", after("a from,", 5, "form,"))
        // The whole cached text may be what is replaced.
        assertEquals("Jon", after("Job", 3, "Jon"))
    }

    @Test
    fun `the trace of the bug ends in the word on screen`() {
        // Jon → Job on Space, Backspace takes it back, Backspace removes the space, "es" is typed.
        val undone = after("Job ", 4, "Jon ")
        assertEquals("Jon ", undone)
        assertEquals("Jones", undone!!.dropLast(1) + "es")
    }

    @Test
    fun `a replacement of another length is reported by the app and left to it`() {
        assertNull(after("so Ill do ", 7, "I'll do "))
        assertNull(after("dont ", 5, "don't "))
        assertNull(after("word", 4, ""))
        assertNull(after("word", 0, ""))
    }

    @Test
    fun `ending a composing word or a selection is reported by the app and left to it`() {
        assertNull(after("and i", 1, "I", composing = true))
        assertNull(after("Hi Job ", 4, "Jon ", cursor = false))
    }

    @Test
    fun `a replacement reaching past the cached text is left to the next update`() {
        assertNull(after("ob ", 4, "Jon "))
    }
}
