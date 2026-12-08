/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.media

import java.io.File
import java.io.OutputStream

/**
 * Writes a staged media file so that its final name only ever holds complete content.
 *
 * The GIF and sticker caches treat "the file exists and is not empty" as "this was staged before, use
 * it". Writing straight into the final name made that a lie twice over: a second tap during a download
 * found the half-written file and inserted it, and a download that died half way left a broken file
 * that was then reused for good. Here the bytes go to a temporary file next to the target, which is
 * renamed onto it only once the write has finished; on any failure the temporary file is removed and
 * the target is left as it was.
 *
 * Deliberately free of Android types so it can be unit tested on the JVM.
 */
internal object MediaStaging {
    /** Suffix of the temporary files. Nothing with this suffix is ever handed to another app. */
    const val TempSuffix = ".part"

    /** True if [file] is a finished staged file that can be handed out again. */
    fun isComplete(file: File): Boolean = file.isFile && file.length() > 0L

    /**
     * Runs [write] into a temporary file in [target]'s directory and renames the result to [target].
     *
     * @return [target] on success, or null if [write] produced no bytes or the rename failed.
     * @throws Exception whatever [write] threw, after the temporary file has been deleted.
     */
    fun stage(target: File, write: (OutputStream) -> Unit): File? {
        val directory = target.absoluteFile.parentFile ?: return null
        directory.mkdirs()
        val temp = File.createTempFile("${target.name}.", TempSuffix, directory)
        var renamed = false
        try {
            temp.outputStream().use { output -> write(output) }
            if (temp.length() <= 0L) return null
            renamed = temp.renameTo(target)
            return if (renamed) target else null
        } finally {
            if (!renamed) temp.delete()
        }
    }
}
