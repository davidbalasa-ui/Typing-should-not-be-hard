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
    fun aShowPasswordToggleIsStillThatField() {
        // Text password (0x81) becomes visible password (0x91), and a web page's password field (0xe1).
        val hidden = DictationField.key("com.bank", 3, "pin", textType or 0x00000080)
        val shown = DictationField.key("com.bank", 3, "pin", textType or 0x00000090)
        val web = DictationField.key("com.bank", 3, "pin", textType or 0x000000e0)
        assertTrue(DictationField.mayWrite(hidden, shown))
        assertTrue(DictationField.mayWrite(shown, hidden))
        assertTrue(DictationField.mayWrite(web, shown))
        // A number PIN (number password, 0x12) is not a text password, nor a plain number field.
        val numberPin = DictationField.key("com.bank", 3, "pin", numberType or 0x00000010)
        assertFalse(DictationField.mayWrite(hidden, numberPin))
        assertFalse(DictationField.mayWrite(DictationField.key("com.bank", 3, "pin", numberType), numberPin))
    }

    @Test
    fun aFlagChangeOnTheSameFieldIsStillThatField() {
        // An app adding a flag (multi-line 0x20000, no suggestions 0x80000) to the same field.
        assertTrue(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "compose", messageType or 0x00020000)))
        assertTrue(DictationField.mayWrite(chat, DictationField.key("com.chat", 7, "compose", messageType or 0x00080000)))
        val password = DictationField.key("com.web", 1, null, textType or 0x000000e0)
        assertTrue(DictationField.mayWrite(password, DictationField.key("com.web", 1, null, textType or 0x000000e0 or 0x00080000)))
    }

    @Test
    fun fieldsSharingAHostViewAreToldApartByTheirVariation() {
        // Chrome, a WebView or a Compose app: every field has the host view's id and no name.
        val username = DictationField.key("com.android.chrome", 42, null, textType or 0x000000d0) // web email
        val password = DictationField.key("com.android.chrome", 42, null, textType or 0x000000e0) // web password
        assertNotEquals(username, password)
        assertFalse(DictationField.mayWrite(username, password))
        assertFalse(DictationField.mayWrite(password, username))
        // A plain text username next to a (visible) password.
        val plainUser = DictationField.key("com.android.chrome", 42, null, textType)
        assertFalse(DictationField.mayWrite(plainUser, DictationField.key("com.android.chrome", 42, null, textType or 0x00000090)))
        // A mail's subject (0x30) and its body (long message, 0x50).
        val subject = DictationField.key("com.mail", 9, null, textType or 0x00000030)
        val body = DictationField.key("com.mail", 9, null, textType or 0x00000050 or 0x00020000)
        assertFalse(DictationField.mayWrite(subject, body))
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
