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

/**
 * Which field a keyboard dictation is for, so its text is written there or nowhere (audit A3-04).
 *
 * A transcription keeps running when the keyboard goes away, and the keyboard used to write its result
 * through whatever input connection it had by then: none (the text vanished, and the bar showed the
 * green check), or the connection to a different field, which got text never meant for it. The field is
 * now noted when the transcription starts and asked again right before the write.
 */
internal object DictationField {
    /** `android.text.InputType.TYPE_MASK_CLASS`, written out so the tests stay pure JVM. */
    const val TYPE_MASK_CLASS = 0x0000000f

    /** `android.text.InputType.TYPE_MASK_VARIATION`. */
    const val TYPE_MASK_VARIATION = 0x00000ff0

    /** `TYPE_CLASS_TEXT` and its three password variations (`PASSWORD`, `VISIBLE_PASSWORD`, `WEB_PASSWORD`). */
    private const val TYPE_CLASS_TEXT = 0x00000001
    private const val TEXT_PASSWORD = 0x00000080
    private const val TEXT_VISIBLE_PASSWORD = 0x00000090
    private const val TEXT_WEB_PASSWORD = 0x000000e0

    /**
     * A key naming a field, or null when there is no field (the keyboard is not attached to one, which is
     * what it looks like after the app's field has gone: no package, no input type). [internalField] is
     * one of the keyboard's own fields that has the keys (the translate bar, a search), which is a
     * different field from the app's even in the same app. The editor action is left out on purpose: some
     * apps change it on the same field as its text changes, and that must not cost a dictation its field.
     * So are the input type's flags (multi-line, no suggestions): an app adding one restarts the same field.
     * The class and variation stay in: in Chrome, WebViews and Compose apps every field shares the host
     * view's id and has no name, so they are what tells a username field from a password field, or a mail's
     * subject from its body. The text password variations count as one, so a "show password" toggle
     * (password to visible password) is still the same field.
     */
    fun key(
        packageName: String?,
        fieldId: Int,
        fieldName: String?,
        inputType: Int,
        internalField: String? = null,
    ): String? {
        if (internalField != null) return "internal:$internalField"
        if (packageName.isNullOrEmpty() && inputType == 0) return null
        return "$packageName|$fieldId|${fieldName.orEmpty()}|${fieldKind(inputType)}"
    }

    /** The input type's class and variation, with the text password variations made one. */
    private fun fieldKind(inputType: Int): Int {
        val typeClass = inputType and TYPE_MASK_CLASS
        val variation = inputType and TYPE_MASK_VARIATION
        val isTextPassword = typeClass == TYPE_CLASS_TEXT &&
            (variation == TEXT_PASSWORD || variation == TEXT_VISIBLE_PASSWORD || variation == TEXT_WEB_PASSWORD)
        return typeClass or (if (isTextPassword) TEXT_PASSWORD else variation)
    }

    /**
     * Whether a dictation started in [dictatedInto] may be written to the field [now] holds. Only the same
     * field, and never no field. A dictation that started with no field known (a sink that cannot name
     * one, such as the floating button's, which checks its own writes) writes as before.
     */
    fun mayWrite(dictatedInto: String?, now: String?): Boolean =
        dictatedInto == null || (now != null && now == dictatedInto)
}
