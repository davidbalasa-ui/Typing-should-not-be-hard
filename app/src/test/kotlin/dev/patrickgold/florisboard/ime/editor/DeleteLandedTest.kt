/*
 * Copyright (C) 2026 TypeBetter
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.editor

import dev.patrickgold.florisboard.ime.editor.DeleteLanded.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Whether a replacement in front of the cursor may write its new text (#39). An editor that ignored the
 * delete used to get the new text written after the old: `Ill do` became `Ill do I'll do`.
 */
class DeleteLandedTest {

    private val asked = 3 + 64

    @Test
    fun `a delete that happened in a short field lands`() {
        assertEquals(Verdict.LANDED, DeleteLanded.verdict("so Ill do", "so Ill", 3))
    }

    @Test
    fun `an ignored delete in a short field does not land`() {
        assertEquals(Verdict.NOT_LANDED, DeleteLanded.verdict("so Ill do", "so Ill do", 3))
    }

    @Test
    fun `a long field compares the end of the window`() {
        val before = "x".repeat(10) + "a".repeat(54) + " Ill do"
        val window = before.takeLast(asked)
        // After the delete the window starts earlier in the field, so it is not equal to the expected text,
        // it only ends in it.
        val after = (before.dropLast(3)).takeLast(asked)
        assertEquals(Verdict.LANDED, DeleteLanded.verdict(window, after, 3))
        assertEquals(Verdict.NOT_LANDED, DeleteLanded.verdict(window, window, 3))
    }

    @Test
    fun `text that repeats itself cannot be told apart and is left to the old behaviour`() {
        val window = "ab".repeat(40).takeLast(asked + 1).take(asked)
        assertEquals(Verdict.UNKNOWN, DeleteLanded.verdict(window, window, 2))
        // Also when the editor answers with less than was asked (#39 review): never a reason to drop text.
        assertEquals(Verdict.UNKNOWN, DeleteLanded.verdict("aaaa", "aaaa", 1))
    }

    @Test
    fun `an editor that cannot be asked is unknown, never a reason to drop the text`() {
        assertEquals(Verdict.UNKNOWN, DeleteLanded.verdict(null, "so Ill", 3))
        assertEquals(Verdict.UNKNOWN, DeleteLanded.verdict("so Ill do", null, 3))
    }

    @Test
    fun `something else changed in the field is unknown`() {
        assertEquals(Verdict.UNKNOWN, DeleteLanded.verdict("so Ill do", "so I", 3))
    }

    @Test
    fun `an empty field or nothing to delete has nothing to duplicate`() {
        assertEquals(Verdict.LANDED, DeleteLanded.verdict("", "", 3))
        assertEquals(Verdict.LANDED, DeleteLanded.verdict("abc", "abc", 0))
    }

    @Test
    fun `asking to delete more than the field holds lands once the field is empty`() {
        assertEquals(Verdict.LANDED, DeleteLanded.verdict("ab", "", 5))
        assertEquals(Verdict.NOT_LANDED, DeleteLanded.verdict("ab", "ab", 5))
    }
}
