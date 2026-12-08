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
 */
internal object KeyRollover {
    fun releasesOnNextDown(code: Int, showsPopups: Boolean, gestureStarted: Boolean): Boolean = when {
        showsPopups -> true
        code == KeyCode.SPACE || code == KeyCode.CJK_SPACE || code == KeyCode.DELETE -> !gestureStarted
        else -> false
    }
}
