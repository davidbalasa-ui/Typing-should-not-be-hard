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
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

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

    /**
     * How long a temporary file may sit before [deleteStaleTemps] takes it for abandoned. A download
     * gives up after 30 s, so anything this old belongs to a process that was killed mid-write.
     */
    const val StaleTempAgeMs = 5L * 60L * 1000L

    /** The last byte of every GIF: the trailer block, `;`. */
    private const val GifTrailer = 0x3B

    /** True if [file] is a finished staged file that can be handed out again. */
    fun isComplete(file: File): Boolean = file.isFile && file.length() > 0L

    /**
     * True if [file] is a finished staged file whose last byte is the GIF trailer.
     *
     * [isComplete] is enough for anything written through [stage]. It is not enough for what versions
     * before [stage] left in the cache: they wrote straight into the final name, so a download that
     * died half way is still lying there under a name that says "whole". Such a file ends wherever
     * the connection dropped, which is the trailer byte only by a 1-in-256 accident.
     */
    fun isCompleteGif(file: File): Boolean {
        if (!isComplete(file)) return false
        return try {
            RandomAccessFile(file, "r").use { input ->
                val length = input.length()
                if (length <= 0L) return false
                input.seek(length - 1)
                input.read() == GifTrailer
            }
        } catch (e: IOException) {
            false
        }
    }

    /**
     * Deletes the temporary files in [directory] that were last written more than [olderThanMs]
     * before [nowMs]. [stage] removes its own temporary file on every way out it has; what is left is
     * from a process that died in the middle, and nothing would otherwise ever remove it.
     *
     * Younger ones are left alone: they may be a write that is running right now.
     *
     * @return How many files were deleted.
     */
    fun deleteStaleTemps(
        directory: File,
        nowMs: Long = System.currentTimeMillis(),
        olderThanMs: Long = StaleTempAgeMs,
    ): Int {
        val files = directory.listFiles() ?: return 0
        var deleted = 0
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(TempSuffix)) continue
            if (nowMs - file.lastModified() <= olderThanMs) continue
            if (file.delete()) deleted++
        }
        return deleted
    }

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
