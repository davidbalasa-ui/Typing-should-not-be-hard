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

    /**
     * A key naming a field, or null when there is no field (the keyboard is not attached to one, which is
     * what it looks like after the app's field has gone: no package, no input type). [internalField] is
     * one of the keyboard's own fields that has the keys (the translate bar, a search), which is a
     * different field from the app's even in the same app. The editor action is left out on purpose: some
     * apps change it on the same field as its text changes, and that must not cost a dictation its field.
     * So are the input type's variation and flags (only its class counts): a "show password" toggle or an
     * app adding a flag restarts the same field with another variation, which is still that field.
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
        return "$packageName|$fieldId|${fieldName.orEmpty()}|${inputType and TYPE_MASK_CLASS}"
    }

    /**
     * Whether a dictation started in [dictatedInto] may be written to the field [now] holds. Only the same
     * field, and never no field. A dictation that started with no field known (a sink that cannot name
     * one, such as the floating button's, which checks its own writes) writes as before.
     */
    fun mayWrite(dictatedInto: String?, now: String?): Boolean =
        dictatedInto == null || (now != null && now == dictatedInto)
}
