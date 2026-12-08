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
            for (landingCode in listOf('c'.code, '.'.code, KeyCode.SPACE, null)) {
                assertTrue(KeyRollover.releasesOnNextDown('c'.code, true, gestureStarted, landingCode))
                assertTrue(KeyRollover.releasesOnNextDown('.'.code, true, gestureStarted, landingCode))
            }
        }
    }

    @Test
    fun `a resting Space or Backspace is finished before the next key, so the space lands first`() {
        for (code in listOf(KeyCode.SPACE, KeyCode.CJK_SPACE, KeyCode.DELETE)) {
            for (landingCode in listOf('c'.code, KeyCode.ENTER, null)) {
                assertTrue(KeyRollover.releasesOnNextDown(code, false, false, landingCode), "$code on $landingCode")
            }
        }
    }

    @Test
    fun `a second finger on the same Space or Backspace does not finish the first, so it types one space`() {
        // Finishing it would type two spaces (double-space-period: `hello. `) or delete two characters; held, the
        // dispatcher ignores the second press of the same code and the pair acts once, as before rollover.
        for (code in listOf(KeyCode.SPACE, KeyCode.CJK_SPACE, KeyCode.DELETE)) {
            assertFalse(KeyRollover.releasesOnNextDown(code, false, false, landingCode = code), "$code")
        }
        // A different one of them still is: a held Space before Backspace is typed before the delete.
        assertTrue(KeyRollover.releasesOnNextDown(KeyCode.SPACE, false, false, landingCode = KeyCode.DELETE))
        assertTrue(KeyRollover.releasesOnNextDown(KeyCode.DELETE, false, false, landingCode = KeyCode.SPACE))
    }

    @Test
    fun `a Space or Backspace already swiping, long-pressed or repeating stays with its finger`() {
        for (code in listOf(KeyCode.SPACE, KeyCode.CJK_SPACE, KeyCode.DELETE)) {
            assertFalse(KeyRollover.releasesOnNextDown(code, false, true, landingCode = 'c'.code), "$code")
        }
    }

    @Test
    fun `Shift, layer keys and Enter stay held`() {
        for (code in listOf(KeyCode.SHIFT, KeyCode.VIEW_SYMBOLS, KeyCode.VIEW_CHARACTERS, KeyCode.ENTER)) {
            assertFalse(KeyRollover.releasesOnNextDown(code, false, false, landingCode = 'c'.code), "$code")
        }
    }
}
