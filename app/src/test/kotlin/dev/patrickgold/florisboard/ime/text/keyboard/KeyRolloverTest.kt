/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.text.keyboard

import dev.patrickgold.florisboard.ime.text.key.KeyCode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which held key a second finger finishes on its way down (audit A2-15). */
class KeyRolloverTest {

    @Test
    fun `letters and punctuation are finished as before, whatever their finger did`() {
        for (gestureStarted in listOf(false, true)) {
            assertTrue(KeyRollover.releasesOnNextDown('c'.code, showsPopups = true, gestureStarted = gestureStarted))
            assertTrue(KeyRollover.releasesOnNextDown('.'.code, showsPopups = true, gestureStarted = gestureStarted))
        }
    }

    @Test
    fun `a resting Space or Backspace is finished before the next key, so the space lands first`() {
        for (code in listOf(KeyCode.SPACE, KeyCode.CJK_SPACE, KeyCode.DELETE)) {
            assertTrue(KeyRollover.releasesOnNextDown(code, showsPopups = false, gestureStarted = false), "$code")
        }
    }

    @Test
    fun `a Space or Backspace already swiping, long-pressed or repeating stays with its finger`() {
        for (code in listOf(KeyCode.SPACE, KeyCode.CJK_SPACE, KeyCode.DELETE)) {
            assertFalse(KeyRollover.releasesOnNextDown(code, showsPopups = false, gestureStarted = true), "$code")
        }
    }

    @Test
    fun `Shift, layer keys and Enter stay held`() {
        for (code in listOf(KeyCode.SHIFT, KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS, KeyCode.ENTER)) {
            assertFalse(KeyRollover.releasesOnNextDown(code, showsPopups = false, gestureStarted = false), "$code")
        }
    }
}
