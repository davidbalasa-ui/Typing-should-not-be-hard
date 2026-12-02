/*
 * Copyright (C) 2026 TypeBetter
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.editor

/**
 * Whether a delete in front of the cursor actually happened, judged from the text before the cursor as the
 * editor reported it just before and just after the delete (#39).
 *
 * An editor can accept a delete request and then ignore it. [EditorInstance.replaceTextBeforeCursor] used to
 * write its replacement anyway, so the old text stayed and the new text landed after it: a fix such as
 * `Ill do` → `I'll do` came out as `Ill do I'll do`. The answer here decides whether the replacement is
 * written. When it cannot be told, the answer is [Verdict.UNKNOWN] and the replacement is written as before:
 * holding it back when the delete did land would lose the user's text, which is worse than a duplicate.
 */
object DeleteLanded {

    enum class Verdict { LANDED, NOT_LANDED, UNKNOWN }

    /**
     * [before] and [after] are what the editor returned when asked for the same number of characters before
     * the cursor, before and after deleting [deleteBefore] of them; null when it could not be asked.
     */
    fun verdict(before: String?, after: String?, deleteBefore: Int): Verdict {
        if (before == null || after == null) return Verdict.UNKNOWN
        // Nothing there to delete: nothing can be left behind to duplicate.
        if (deleteBefore <= 0 || before.isEmpty()) return Verdict.LANDED
        val expected = before.dropLast(deleteBefore)
        // An editor may answer with less than was asked, so a short answer does not prove the field's start
        // was seen. Text that repeats itself (`hahaha…`, `aaaa`) can look the same deleted or not, so only an
        // unchanged window that could not also be the deleted one counts as not landed; that stays unknown.
        val looksUnchanged = after == before
        // After a delete the window may start earlier in the field, so only its end can be compared.
        val looksDeleted = after.endsWith(expected)
        if (expected.isEmpty()) {
            return if (after.isEmpty()) Verdict.LANDED else if (looksUnchanged) Verdict.NOT_LANDED else Verdict.UNKNOWN
        }
        return when {
            looksUnchanged && !looksDeleted -> Verdict.NOT_LANDED
            looksDeleted && !looksUnchanged -> Verdict.LANDED
            else -> Verdict.UNKNOWN
        }
    }
}
