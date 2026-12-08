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

/**
 * Decides what a cut or a copy puts on the clipboard.
 *
 * Two sources know the selection: the editor content this keyboard caches, and the app itself, asked
 * through the input connection. The cache is preferred, since it costs nothing, and the app is asked
 * only when the cache holds no selection at all.
 *
 * Two rules, each of which was once broken:
 *
 * * **Whitespace is text.** A selection of three spaces or a line break is what the user marked. Only
 *   an *empty* cached selection sends the question on to the app; a blank one is used as it is.
 * * **Nothing is not a clip.** When neither source has any text the answer is null, never `""`: the
 *   caller then leaves the clipboard (and, for a cut, the field) exactly as it was.
 *
 * Free of Android types so it can be unit tested on the JVM.
 */
internal object ClipboardSelection {

    /**
     * @param cached The selection as the keyboard's own editor content has it, empty or null if none.
     * @param fromConnection Asks the app for its selected text. Called only when [cached] is empty.
     * @return The text to put on the clipboard, never empty, or null if there is nothing to take.
     */
    inline fun textToClip(cached: CharSequence?, fromConnection: () -> CharSequence?): CharSequence? {
        if (!cached.isNullOrEmpty()) return cached
        return fromConnection()?.takeIf { it.isNotEmpty() }
    }
}
