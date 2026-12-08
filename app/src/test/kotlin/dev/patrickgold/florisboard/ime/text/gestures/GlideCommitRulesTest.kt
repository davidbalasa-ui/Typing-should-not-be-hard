/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.text.gestures

import dev.patrickgold.florisboard.ime.text.gestures.GlideCommitRules.BeforeKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A glided word is written where it was made or not at all (A8-01 review): never behind or inside words tapped
 * after it, never in another field.
 */
class GlideCommitRulesTest {

    private fun beforeKey(
        decodeOver: Boolean = false,
        awaitingBuild: Boolean = false,
        alreadyWaited: Boolean = false,
        msLeft: Long = 300,
        keyWritesText: Boolean = true,
    ) = GlideCommitRules.beforeKey(decodeOver, awaitingBuild, alreadyWaited, msLeft, keyWritesText)

    @Test
    fun `a decoded glide is written before the key`() {
        assertEquals(BeforeKey.WRITE, beforeKey(decodeOver = true))
        assertEquals(BeforeKey.WRITE, beforeKey(decodeOver = true, alreadyWaited = true, msLeft = 0))
        assertEquals(BeforeKey.WRITE, beforeKey(decodeOver = true, keyWritesText = false))
    }

    @Test
    fun `a key waits once for a decode that is running`() {
        assertEquals(BeforeKey.WAIT, beforeKey())
        assertEquals(BeforeKey.WAIT, beforeKey(keyWritesText = false))
    }

    @Test
    fun `a decode still running after the wait is overtaken by a key that types`() {
        assertEquals(BeforeKey.OVERTAKE, beforeKey(alreadyWaited = true))
        assertEquals(BeforeKey.OVERTAKE, beforeKey(msLeft = 0))
    }

    @Test
    fun `a glide waiting for the index build is overtaken at once, without blocking the key`() {
        // Cold start or language switch: "hello" is glided, nothing appears, "w" of "world" is tapped. The word
        // must not turn up a second later behind or inside "world".
        assertEquals(BeforeKey.OVERTAKE, beforeKey(awaitingBuild = true))
    }

    @Test
    fun `a key that writes nothing lets the glide keep its place`() {
        assertEquals(BeforeKey.LEAVE, beforeKey(awaitingBuild = true, keyWritesText = false))
        assertEquals(BeforeKey.LEAVE, beforeKey(alreadyWaited = true, keyWritesText = false))
    }

    @Test
    fun `a settled glide is written only if not overtaken and in the field it was made in`() {
        assertTrue(GlideCommitRules.writesWhenSettled(overtaken = false, glideSession = 3, currentSession = 3))
        assertFalse(GlideCommitRules.writesWhenSettled(overtaken = true, glideSession = 3, currentSession = 3))
        assertFalse(
            GlideCommitRules.writesWhenSettled(overtaken = false, glideSession = 3, currentSession = 4),
            "glided in a chat box, then another field or app took the keyboard",
        )
    }
}
