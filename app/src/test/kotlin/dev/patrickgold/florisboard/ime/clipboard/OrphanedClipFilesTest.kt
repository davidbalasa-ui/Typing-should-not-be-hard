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
import kotlin.test.assertEquals

/** The sweep of copied images and videos nothing points at any more (A6-04). */
class OrphanedClipFilesTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour
    // The sweep's cutoff: a file must be a day old before it can go.
    private val cutoff = now - 24 * hour

    @Test
    fun `a day-old file no history row, clip or system clipboard uses is an orphan`() {
        val files = mapOf(1L to now - 48 * hour, 2L to now - 48 * hour, 3L to now - 48 * hour)
        assertEquals(listOf(2L), orphanedClipFileIds(files, referenced = setOf(1L, 3L), olderThan = cutoff))
    }

    @Test
    fun `a file being cloned right now is left alone`() {
        val files = mapOf(1L to now - 1_000L)
        assertEquals(emptyList(), orphanedClipFileIds(files, referenced = emptySet(), olderThan = cutoff))
    }

    @Test
    fun `an image pasted an hour ago is kept, as the app it went to may still read it`() {
        val files = mapOf(7L to now - hour, 8L to now - 23 * hour)
        assertEquals(emptyList(), orphanedClipFileIds(files, referenced = emptySet(), olderThan = cutoff))
    }

    @Test
    fun `nothing in use is ever swept, however old`() {
        // 6: still on the system clipboard after a restart left the keyboard's own clip empty.
        val files = mapOf(5L to 0L, 6L to 0L)
        assertEquals(emptyList(), orphanedClipFileIds(files, referenced = setOf(5L, 6L), olderThan = cutoff))
    }
}
