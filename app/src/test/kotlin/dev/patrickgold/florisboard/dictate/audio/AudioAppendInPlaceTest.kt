/*
 * Copyright (C) 2026 TypeBetter
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.audio

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The low-storage join for a continued dictation (#39): the second part is added onto the end of the first
 * in place, and a failed join leaves the first part exactly as it was.
 */
class AudioAppendInPlaceTest {

    private val dir = Files.createTempDirectory("dictate-append").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `the second part is added after the first under one header`() {
        val first = wav("first.wav", shortArrayOf(1, 2, 3))
        val second = wav("second.wav", shortArrayOf(4, 5))

        assertTrue(AudioConcat.appendInPlace(first, second))

        assertContentEquals(wavBytes(shortArrayOf(1, 2, 3, 4, 5)), first.readBytes())
        // The second part is the caller's to delete, never changed here.
        assertContentEquals(wavBytes(shortArrayOf(4, 5)), second.readBytes())
    }

    @Test
    fun `the result reads the same as a fresh merge`() {
        val first = wav("first.wav", shortArrayOf(10, -10, 300))
        val second = wav("second.wav", shortArrayOf(-300, 7))
        val merged = File(dir, "merged.wav")
        assertTrue(AudioConcat.concat(listOf(first, second), merged))

        assertTrue(AudioConcat.appendInPlace(first, second))

        assertContentEquals(merged.readBytes(), first.readBytes())
    }

    @Test
    fun `a second part in another format leaves the first untouched`() {
        val first = wav("first.wav", shortArrayOf(1, 2, 3))
        val original = first.readBytes()
        val second = wav("second.wav", shortArrayOf(4, 5), sampleRate = 44_100)

        assertFalse(AudioConcat.appendInPlace(first, second))

        assertContentEquals(original, first.readBytes())
    }

    @Test
    fun `a second part that is not audio leaves the first untouched`() {
        val first = wav("first.wav", shortArrayOf(1, 2, 3))
        val original = first.readBytes()
        val second = File(dir, "junk.wav").apply { writeBytes(ByteArray(80) { 7 }) }

        assertFalse(AudioConcat.appendInPlace(first, second))

        assertContentEquals(original, first.readBytes())
    }

    @Test
    fun `a first part with bytes after its audio is not extended`() {
        // Appending there would put the new audio after bytes the header does not count.
        val first = File(dir, "first.wav").apply { writeBytes(wavBytes(shortArrayOf(1, 2)) + byteArrayOf(9, 9)) }
        val original = first.readBytes()
        val second = wav("second.wav", shortArrayOf(4, 5))

        assertFalse(AudioConcat.appendInPlace(first, second))

        assertContentEquals(original, first.readBytes())
    }

    @Test
    fun `missing files are refused`() {
        val first = wav("first.wav", shortArrayOf(1))
        assertFalse(AudioConcat.appendInPlace(first, File(dir, "nope.wav")))
        assertFalse(AudioConcat.appendInPlace(File(dir, "nope.wav"), first))
        assertEquals(AudioWav.HEADER_SIZE + 2L, first.length())
    }

    private fun wav(name: String, samples: ShortArray, sampleRate: Int = 16_000): File =
        File(dir, name).apply { writeBytes(wavBytes(samples, sampleRate)) }

    private fun wavBytes(samples: ShortArray, sampleRate: Int = 16_000): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { data.putShort(it) }
        return AudioWav.header(sampleRate, 1, 16, samples.size * 2L) + data.array()
    }
}
