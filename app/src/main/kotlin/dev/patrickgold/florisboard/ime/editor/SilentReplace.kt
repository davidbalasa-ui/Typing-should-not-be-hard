/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.editor

/**
 * A replacement in front of the cursor that the app will never tell the keyboard about.
 *
 * [EditorInstance.replaceTextBeforeCursor] writes straight to the editor and leaves the cached content to
 * catch up on the selection update that follows. Android sends that update only when the selection or the
 * composing region differs from what was last reported. A replacement of the same length, with a plain
 * cursor and nothing composing, changes neither — so no update came, and the cache went on holding the old
 * text. That is what taking back a same-length correction is: `Jon` → `Job`, Backspace puts `Jon` back, and
 * the keyboard still read `Job`. Backspace once more, type `es`, and Space judged `Jobes` and wrote its
 * correction over the `Jones` on screen.
 *
 * Every other replacement is followed by an update and is left to it, exactly as before.
 */
object SilentReplace {

    /**
     * The text before the cursor after [deleteBefore] characters of [before] were replaced by [text], or
     * null when the app will report the change itself (or there is nothing to keep right).
     *
     * [isCursor]: the selection was a plain cursor (replacing over a selected range collapses it, which is
     * reported). [isComposing]: a composing region stood (the replacement ends it, which is reported).
     * [before] is the cached text before the cursor, which may be capped: a replacement reaching further
     * back than the cache does is left to the next update.
     */
    fun textBeforeCursor(
        before: String,
        deleteBefore: Int,
        text: String,
        isCursor: Boolean,
        isComposing: Boolean,
    ): String? = when {
        deleteBefore <= 0 || deleteBefore != text.length -> null
        !isCursor || isComposing -> null
        before.length < deleteBefore -> null
        else -> before.dropLast(deleteBefore) + text
    }
}
