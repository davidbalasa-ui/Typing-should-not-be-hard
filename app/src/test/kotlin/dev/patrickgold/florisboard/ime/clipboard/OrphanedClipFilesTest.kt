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

/** The start-up sweep of copied images and videos nothing points at any more (A6-04). */
class OrphanedClipFilesTest {
    private val now = 10_000_000L
    private val cutoff = now - 60_000L

    @Test
    fun `a file no history row and not the current clip uses is an orphan`() {
        val files = mapOf(1L to now - 3_600_000L, 2L to now - 3_600_000L, 3L to now - 3_600_000L)
        assertEquals(listOf(2L), orphanedClipFileIds(files, referenced = setOf(1L, 3L), olderThan = cutoff))
    }

    @Test
    fun `a file being cloned right now is left alone`() {
        val files = mapOf(1L to now - 1_000L)
        assertEquals(emptyList(), orphanedClipFileIds(files, referenced = emptySet(), olderThan = cutoff))
    }

    @Test
    fun `nothing in use is ever swept`() {
        val files = mapOf(5L to 0L, 6L to 0L)
        assertEquals(emptyList(), orphanedClipFileIds(files, referenced = setOf(5L, 6L), olderThan = cutoff))
    }
}
