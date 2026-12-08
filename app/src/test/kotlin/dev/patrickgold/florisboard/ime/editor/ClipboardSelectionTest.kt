/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * What a cut or a copy takes: the cached selection if there is one, else what the app reports, and
 * null (leave the clipboard and the field alone) when neither has any text.
 */
class ClipboardSelectionTest {
    private val fromConnection = listOf<CharSequence?>(null, "", " \n", "hello")
    private val whitespace = listOf(" ", "   ", "\n", "\t", " \n ")

    private fun clip(cached: CharSequence?, connection: CharSequence?): String? =
        ClipboardSelection.textToClip(cached) { connection }?.toString()

    @Test
    fun `a cached selection is used whatever the app would say`() {
        for (connection in fromConnection) {
            assertEquals("word", clip("word", connection))
            assertEquals(" padded \n", clip(" padded \n", connection))
        }
    }

    /** The bug: a cached " " was thrown away for being blank, and the cut then failed or cut nothing. */
    @Test
    fun `a cached selection of only whitespace is used as it is`() {
        for (cached in whitespace) {
            for (connection in fromConnection) {
                assertEquals(cached, clip(cached, connection))
            }
        }
    }

    @Test
    fun `the app is not asked when the cache has the selection`() {
        var asked = 0
        ClipboardSelection.textToClip("word") { asked++; "other" }
        ClipboardSelection.textToClip(" ") { asked++; "other" }
        assertEquals(0, asked)
    }

    @Test
    fun `with no cached selection the app's text is used`() {
        for (cached in listOf<CharSequence?>(null, "")) {
            assertEquals("hello", clip(cached, "hello"))
            assertEquals(" hello ", clip(cached, " hello "))
        }
    }

    @Test
    fun `with no cached selection the app's whitespace-only text is used as it is`() {
        for (cached in listOf<CharSequence?>(null, "")) {
            for (connection in whitespace) {
                assertEquals(connection, clip(cached, connection))
            }
        }
    }

    @Test
    fun `the app is asked exactly once when the cache has no selection`() {
        for (cached in listOf<CharSequence?>(null, "")) {
            var asked = 0
            ClipboardSelection.textToClip(cached) { asked++; "hello" }
            assertEquals(1, asked)
        }
    }

    /** The other bug: an empty string from the app replaced the clip the user already had. */
    @Test
    fun `nothing from either side is null, never an empty clip`() {
        for (cached in listOf<CharSequence?>(null, "")) {
            assertNull(clip(cached, null))
            assertNull(clip(cached, ""))
        }
    }
}
