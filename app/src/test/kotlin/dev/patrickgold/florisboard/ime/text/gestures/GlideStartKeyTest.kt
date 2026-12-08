/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.text.gestures

import dev.patrickgold.florisboard.ime.text.key.KeyCode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which keys a glide may start on ([isGlideStartKey]). */
class GlideStartKeyTest {

    @Test
    fun `a glide starts on a letter in either case and in any script`() {
        listOf('a', 'Z', 'ñ', 'ß', 'я', 'ק').forEach { assertTrue(isGlideStartKey(it.code), "key $it") }
    }

    @Test
    fun `a press that began on no key may still become a glide`() {
        assertTrue(isGlideStartKey(null))
    }

    @Test
    fun `the apostrophe and combining marks may start one`() {
        assertTrue(isGlideStartKey('\''.code))
        assertTrue(isGlideStartKey(0x093E)) // Devanagari vowel sign aa, a key of its own on that layout
    }

    @Test
    fun `a letter key that types several code points may start one`() {
        // The Hindi and Bengali nukta and conjunct keys (ज़, ज्ञ, प्र) carry this code, not one character.
        assertTrue(isGlideStartKey(KeyCode.MULTIPLE_CODE_POINTS))
    }

    @Test
    fun `enter, punctuation, digits and tool keys never start a glide`() {
        listOf(
            KeyCode.ENTER, ','.code, '.'.code, '?'.code, '-'.code, '1'.code, KeyCode.SPACE,
            KeyCode.IME_UI_MODE_MEDIA, KeyCode.CLIPBOARD_PASTE, KeyCode.ARROW_LEFT, KeyCode.UNDO, KeyCode.DELETE,
        ).forEach { assertFalse(isGlideStartKey(it), "key $it") }
    }
}
