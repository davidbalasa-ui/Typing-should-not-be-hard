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
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Guards the invariant the GIF and sticker caches reuse files on: a file under its final name is
 * complete.
 *
 * Both caches take "exists and is not empty" to mean "staged before, send it". While the bytes were
 * written straight into the final name that was wrong in two ways: a second tap during a download
 * inserted the half-written file, and a download that failed half way was reused for good.
 */
class MediaStagingTest {
    private val dir: File = Files.createTempDirectory("media-staging").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun leftovers() = dir.listFiles().orEmpty().map { it.name }.sorted()

    @Test
    fun `a finished write lands under the final name and leaves no temporary file`() {
        val target = File(dir, "abc.gif")
        val staged = MediaStaging.stage(target) { it.write(byteArrayOf(1, 2, 3)) }
        assertEquals(target, staged)
        assertEquals(listOf<Byte>(1, 2, 3), target.readBytes().toList())
        assertEquals(listOf("abc.gif"), leftovers())
        assertTrue(MediaStaging.isComplete(target))
    }

    /** The second-tap case: while the first download is still writing, there is nothing to reuse. */
    @Test
    fun `the final name does not exist while the write is still running`() {
        val target = File(dir, "abc.gif")
        var seenDuringWrite: Boolean? = null
        MediaStaging.stage(target) { out ->
            out.write(ByteArray(4096))
            out.flush()
            seenDuringWrite = MediaStaging.isComplete(target)
        }
        assertEquals(false, seenDuringWrite)
        assertTrue(MediaStaging.isComplete(target))
    }

    /** The failed-download case: nothing is left that a later tap could mistake for the GIF. */
    @Test
    fun `a write that fails half way leaves neither a final nor a temporary file`() {
        val target = File(dir, "abc.gif")
        assertFailsWith<IOException> {
            MediaStaging.stage(target) { out ->
                out.write(ByteArray(1024))
                throw IOException("connection reset")
            }
        }
        assertFalse(target.exists())
        assertFalse(MediaStaging.isComplete(target))
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `a write that produces nothing is not a staged file`() {
        val target = File(dir, "abc.gif")
        assertNull(MediaStaging.stage(target) { })
        assertFalse(target.exists())
        assertEquals(emptyList(), leftovers())
    }

    @Test
    fun `a failed retry keeps the complete file that is already there`() {
        val target = File(dir, "abc.gif")
        target.writeBytes(byteArrayOf(9, 9))
        assertFailsWith<IOException> {
            MediaStaging.stage(target) { throw IOException("offline") }
        }
        assertEquals(listOf<Byte>(9, 9), target.readBytes().toList())
        assertEquals(listOf("abc.gif"), leftovers())
    }

    @Test
    fun `staging over an existing file replaces it`() {
        val target = File(dir, "abc.gif")
        target.writeBytes(byteArrayOf(9, 9))
        MediaStaging.stage(target) { it.write(byteArrayOf(4, 5, 6)) }
        assertEquals(listOf<Byte>(4, 5, 6), target.readBytes().toList())
        assertEquals(listOf("abc.gif"), leftovers())
    }

    @Test
    fun `an empty or missing file or a directory is not complete`() {
        assertFalse(MediaStaging.isComplete(File(dir, "missing.gif")))
        val empty = File(dir, "empty.gif").apply { createNewFile() }
        assertFalse(MediaStaging.isComplete(empty))
        val sub = File(dir, "sub").apply { mkdirs() }
        assertFalse(MediaStaging.isComplete(sub))
    }

    /** What versions before staging left behind: a download cut off under the final name. */
    @Test
    fun `a GIF is complete only if it ends with the trailer byte`() {
        val whole = File(dir, "whole.gif").apply {
            writeBytes("GIF89a".toByteArray(Charsets.US_ASCII) + byteArrayOf(1, 2, 3, 0x00, 0x3B))
        }
        assertTrue(MediaStaging.isCompleteGif(whole))

        val truncated = File(dir, "truncated.gif").apply {
            writeBytes("GIF89a".toByteArray(Charsets.US_ASCII) + byteArrayOf(1, 2, 3))
        }
        assertTrue(MediaStaging.isComplete(truncated))
        assertFalse(MediaStaging.isCompleteGif(truncated))

        // The trailer value earlier in the file does not count, only as the last byte.
        val trailerInside = File(dir, "inside.gif").apply { writeBytes(byteArrayOf(0x3B, 0x3B, 0x00)) }
        assertFalse(MediaStaging.isCompleteGif(trailerInside))

        val onlyTrailer = File(dir, "one.gif").apply { writeBytes(byteArrayOf(0x3B)) }
        assertTrue(MediaStaging.isCompleteGif(onlyTrailer))
    }

    @Test
    fun `an empty or missing file or a directory is not a complete GIF`() {
        assertFalse(MediaStaging.isCompleteGif(File(dir, "missing.gif")))
        val empty = File(dir, "empty.gif").apply { createNewFile() }
        assertFalse(MediaStaging.isCompleteGif(empty))
        val sub = File(dir, "sub.gif").apply { mkdirs() }
        assertFalse(MediaStaging.isCompleteGif(sub))
    }

    @Test
    fun `what the encoder writes and what staging stores is a complete GIF`() {
        val bytes = GifEncoder.encode(2, 2, listOf(GifEncoder.Frame(IntArray(4) { -0x10000 }, 100)))!!
        val target = File(dir, "encoded.gif")
        MediaStaging.stage(target) { it.write(bytes) }
        assertTrue(MediaStaging.isCompleteGif(target))
    }

    /** A process killed mid-download never reaches the clean-up in stage(). */
    @Test
    fun `temporary files older than the limit are deleted and nothing else is`() {
        val now = 1_700_000_000_000L
        val limit = MediaStaging.StaleTempAgeMs
        fun file(name: String, ageMs: Long) = File(dir, name).apply {
            writeBytes(byteArrayOf(1))
            assertTrue(setLastModified(now - ageMs))
        }
        file("old.gif.123${MediaStaging.TempSuffix}", limit + 60_000L)
        file("ancient.gif.9${MediaStaging.TempSuffix}", limit * 100)
        file("running.gif.456${MediaStaging.TempSuffix}", 10_000L)
        file("edge.gif.7${MediaStaging.TempSuffix}", limit)
        file("old.gif", limit * 100)
        file("new.gif", 0L)
        File(dir, "folder${MediaStaging.TempSuffix}").mkdirs()

        assertEquals(2, MediaStaging.deleteStaleTemps(dir, nowMs = now))
        assertEquals(
            listOf(
                "edge.gif.7${MediaStaging.TempSuffix}",
                "folder${MediaStaging.TempSuffix}",
                "new.gif",
                "old.gif",
                "running.gif.456${MediaStaging.TempSuffix}",
            ),
            leftovers(),
        )
        // Nothing left to do the second time.
        assertEquals(0, MediaStaging.deleteStaleTemps(dir, nowMs = now))
    }

    @Test
    fun `a temporary file from the future or a missing directory deletes nothing`() {
        val now = 1_700_000_000_000L
        val ahead = File(dir, "clock.gif.1${MediaStaging.TempSuffix}").apply {
            writeBytes(byteArrayOf(1))
            assertTrue(setLastModified(now + 3_600_000L))
        }
        assertEquals(0, MediaStaging.deleteStaleTemps(dir, nowMs = now))
        assertTrue(ahead.exists())
        assertEquals(0, MediaStaging.deleteStaleTemps(File(dir, "nowhere"), nowMs = now))
    }

    @Test
    fun `the directory is created when it is missing`() {
        val target = File(File(dir, "nested"), "abc.gif")
        val staged = MediaStaging.stage(target) { it.write(1) }
        assertEquals(target, staged)
        assertTrue(target.isFile)
    }
}
