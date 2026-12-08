/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A3-04: a dictation's text goes into the field it was dictated into, or nowhere. */
class DictationFieldTest {

    private val textType = 0x00000001
    private val messageType = textType or 0x00000040
    private val numberType = 0x00000002

    private val chat = DictationField.key("com.chat", 7, "compose", messageType)

    @Test
    fun theSameFieldMayBeWritten() {
        assertTrue(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "compose", messageType)))
    }

    @Test
    fun noFieldAnyMoreMeansNoWrite() {
        // The keyboard after the app's field went away: nothing bound.
        val gone = DictationField.key(null, 0, null, 0)
        assertNull(gone)
        assertFalse(DictationField.mayWrite(chat, gone))
    }

    @Test
    fun anotherFieldIsNeverWritten() {
        assertFalse(DictationField.mayWrite(chat, DictationField.key("com.browser", 7, "compose", messageType)))
        assertFalse(DictationField.mayWrite(chat, DictationField.key("com.chat", 8, "compose", messageType)))
        assertFalse(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "search", messageType)))
        assertFalse(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "compose", numberType)))
        // The keyboard's own translate bar opened over the same app field is not that field.
        val translate = DictationField.key("com.chat", 7, "compose", messageType, internalField = "TRANSLATE")
        assertNotEquals(chat, translate)
        assertFalse(DictationField.mayWrite(chat, translate))
    }

    @Test
    fun aVariationOrFlagChangeOnTheSameFieldIsStillThatField() {
        // A "show password" toggle: text password (0x81) becomes visible password (0x91), same class.
        val hidden = DictationField.key("com.bank", 3, "pin", textType or 0x00000080)
        val shown = DictationField.key("com.bank", 3, "pin", textType or 0x00000090)
        assertTrue(DictationField.mayWrite(hidden, shown))
        // An app adding a flag (multi-line, no suggestions) to the same field.
        assertTrue(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "compose", textType)))
        assertTrue(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "compose", messageType or 0x00080000)))
    }

    @Test
    fun aDictationWithNoKnownFieldWritesAsBefore() {
        assertTrue(DictationField.mayWrite(null, chat))
        assertTrue(DictationField.mayWrite(null, null))
    }

    @Test
    fun aFieldWithOnlyAPackageOrOnlyATypeIsStillAField() {
        assertEquals("com.chat|0||0", DictationField.key("com.chat", 0, null, 0))
        assertTrue(DictationField.key(null, 0, null, textType) != null)
    }
}
