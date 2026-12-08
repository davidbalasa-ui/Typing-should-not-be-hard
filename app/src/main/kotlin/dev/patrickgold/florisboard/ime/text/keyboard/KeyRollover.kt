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

/**
 * Rollover: when another finger lands, which key still held by an earlier finger is finished on the spot, so
 * keys are typed in the order they were touched, not the order they were let go.
 *
 * Letters and punctuation (the keys that show a popup) always were. Space and Backspace act on key-up, so with
 * a thumb resting on Space while the other thumb tapped `c`, the `c` landed first: `thec ` for `the c`, and a
 * letter tapped after Backspace was deleted by it (audit A2-15). They are finished too now — unless their
 * finger has already started something of its own (a space-bar or delete swipe, a long press, the delete
 * repeat), which only that finger may end. Shift and the layer keys stay held: holding them is their purpose.
 *
 * A second finger landing on the same Space or Backspace (both thumbs on the space bar, or one fat thumb read
 * as two contacts) does not finish the held one: that would type two spaces, which double-space-period turns
 * into `. `, or delete two characters. The dispatcher then sees the same key code still down and ignores the
 * second press, so the pair types one space or deletes one character, as before rollover. [landingCode] is the
 * code of the key under the landing finger, or null when it landed on no enabled key.
 */
internal object KeyRollover {
    fun releasesOnNextDown(code: Int, showsPopups: Boolean, gestureStarted: Boolean, landingCode: Int?): Boolean =
        when {
            showsPopups -> true
            code == KeyCode.SPACE || code == KeyCode.CJK_SPACE || code == KeyCode.DELETE ->
                !gestureStarted && landingCode != code
            else -> false
        }
}
