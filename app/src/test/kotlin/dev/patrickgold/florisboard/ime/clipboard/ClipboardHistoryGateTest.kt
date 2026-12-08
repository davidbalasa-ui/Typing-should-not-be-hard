/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.clipboard

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What goes into the clipboard history (A6-05): nothing private, nothing a password manager marked sensitive. */
class ClipboardHistoryGateTest {
    @Test
    fun `an ordinary clip is recorded while the history is on`() {
        assertTrue(shouldRecordClipInHistory(historyEnabled = true, isSensitive = false, isPrivateSession = false))
    }

    @Test
    fun `nothing is recorded with the history off`() {
        assertFalse(shouldRecordClipInHistory(historyEnabled = false, isSensitive = false, isPrivateSession = false))
    }

    @Test
    fun `a sensitive clip is never recorded`() {
        assertFalse(shouldRecordClipInHistory(historyEnabled = true, isSensitive = true, isPrivateSession = false))
    }

    @Test
    fun `nothing is recorded in a private session`() {
        assertFalse(shouldRecordClipInHistory(historyEnabled = true, isSensitive = false, isPrivateSession = true))
    }
}
