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
     * [before] and [after] are what the editor returned when asked for the [asked] characters before the
     * cursor, before and after deleting [deleteBefore] of them; null when it could not be asked.
     */
    fun verdict(before: String?, after: String?, deleteBefore: Int, asked: Int): Verdict {
        if (before == null || after == null) return Verdict.UNKNOWN
        // Nothing there to delete: nothing can be left behind to duplicate.
        if (deleteBefore <= 0 || before.isEmpty()) return Verdict.LANDED
        val expected = before.dropLast(deleteBefore)
        // The window reached the start of the field, so lengths alone tell the two apart.
        val sawWholeField = before.length < asked
        if (sawWholeField) {
            return when (after) {
                expected -> Verdict.LANDED
                before -> Verdict.NOT_LANDED
                else -> Verdict.UNKNOWN
            }
        }
        // A longer field: the window after a delete shows earlier text at its start, so only its end can be
        // compared. Text that repeats itself (`hahaha…`) can look the same either way; that stays unknown.
        val looksUnchanged = after == before
        val looksDeleted = after.endsWith(expected)
        return when {
            looksUnchanged && !looksDeleted -> Verdict.NOT_LANDED
            looksDeleted && !looksUnchanged -> Verdict.LANDED
            else -> Verdict.UNKNOWN
        }
    }
}
