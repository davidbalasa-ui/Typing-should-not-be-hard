/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.audio

import java.io.File
import java.io.RandomAccessFile

/**
 * Concatenates several PCM **WAV** segments (as produced by [RecordingController]) into a single WAV
 * file by joining their raw PCM data under one fresh header — no re-encoding. Used to stitch a recording
 * that was interrupted by the keyboard closing together with the segment recorded after the user chose to
 * *continue* it (see [DictateController]): the two finalized segments are merged here before
 * transcription, yielding one coherent audio (and thus one transcription).
 *
 * All segments are expected to share the same format (they are all produced by [RecordingController] with
 * identical 16 kHz mono PCM16 settings), so the `fmt ` chunk of the first usable segment defines the
 * output. (Previously the segments were AAC/m4a and were remuxed via MediaMuxer; the switch to WAV for
 * issue #130 makes a plain PCM splice both correct and far simpler.)
 */
object AudioConcat {

    private class WavFmt(val sampleRate: Int, val channels: Int, val bitsPerSample: Int)

    /**
     * Merges [segments] (in order) into [output], returning true on success. On any failure the partial
     * [output] is removed and false is returned, so the caller can fall back to a single segment.
     */
    fun concat(segments: List<File>, output: File): Boolean {
        val usable = segments.filter { it.exists() && it.length() > AudioWav.HEADER_SIZE }
        if (usable.isEmpty()) return false
        output.delete()
        var fmt: WavFmt? = null
        var dataBytes = 0L
        try {
            RandomAccessFile(output, "rw").use { out ->
                out.setLength(0)
                out.write(ByteArray(AudioWav.HEADER_SIZE)) // placeholder; patched once totals are known
                for (segment in usable) {
                    val parsed = RandomAccessFile(segment, "r").use { input ->
                        parseWav(input)?.also {
                            if (fmt == null) fmt = it.fmt
                            input.seek(it.dataOffset)
                            dataBytes += copy(input, out, it.dataLength)
                        }
                    } ?: continue
                    if (fmt == null) fmt = parsed.fmt
                }
                val format = fmt
                if (format == null || dataBytes <= 0L) {
                    output.delete()
                    return false
                }
                out.seek(0)
                out.write(
                    AudioWav.header(format.sampleRate, format.channels, format.bitsPerSample, dataBytes),
                )
            }
        } catch (_: Throwable) {
            output.delete()
            return false
        }
        return output.exists() && output.length() > AudioWav.HEADER_SIZE
    }

    /**
     * Appends [segment]'s PCM onto the end of [target] in place and patches [target]'s header, returning
     * true on success (issue #39). This is the low-storage fallback for [concat]: a fresh merged file needs
     * room for both parts at once, while this needs room only for the part being added. On any failure
     * [target] is cut back to exactly what it was, header untouched (the header is only rewritten once all
     * of the new audio is on disk), so the first part of the dictation is never damaged. [segment] is
     * never changed. Only a WAV whose `data` chunk runs to the end of the file can be extended this way,
     * which is what [RecordingController] writes; anything else returns false untouched.
     */
    fun appendInPlace(target: File, segment: File): Boolean {
        if (!target.exists() || !segment.exists()) return false
        var originalLength = -1L
        try {
            RandomAccessFile(target, "rw").use { out ->
                val head = parseWav(out) ?: return false
                val length = out.length()
                if (head.dataOffset + head.dataLength != length) return false
                // A canonical header is 44 bytes with the data right after it. Rewrite only that layout, so a
                // header with extra chunks is never overwritten into one that points at the wrong bytes.
                if (head.dataOffset != AudioWav.HEADER_SIZE.toLong()) return false
                val added = RandomAccessFile(segment, "r").use { input ->
                    val tail = parseWav(input) ?: return false
                    if (!tail.fmt.sameAs(head.fmt)) return false
                    originalLength = length
                    out.seek(length)
                    input.seek(tail.dataOffset)
                    copy(input, out, tail.dataLength)
                }
                if (added <= 0L) {
                    out.setLength(length)
                    return false
                }
                out.seek(0)
                out.write(
                    AudioWav.header(head.fmt.sampleRate, head.fmt.channels, head.fmt.bitsPerSample, head.dataLength + added),
                )
            }
        } catch (_: Throwable) {
            if (originalLength >= 0L) {
                runCatching { RandomAccessFile(target, "rw").use { it.setLength(originalLength) } }
            }
            return false
        }
        return true
    }

    private fun WavFmt.sameAs(other: WavFmt): Boolean =
        sampleRate == other.sampleRate && channels == other.channels && bitsPerSample == other.bitsPerSample

    private class ParsedWav(val fmt: WavFmt, val dataOffset: Long, val dataLength: Long)

    /** Parses a PCM WAV's `fmt `/`data` chunks, or returns null if [input] is not a usable WAV. */
    private fun parseWav(input: RandomAccessFile): ParsedWav? {
        if (input.length() < AudioWav.HEADER_SIZE) return null
        val header = ByteArray(12)
        input.readFully(header)
        if (!header.hasTag(0, "RIFF") || !header.hasTag(8, "WAVE")) return null

        var fmt: WavFmt? = null
        val chunkHeader = ByteArray(8)
        while (input.filePointer + chunkHeader.size <= input.length()) {
            input.readFully(chunkHeader)
            val size = chunkHeader.le32(4).toLong() and 0xffff_ffffL
            val body = input.filePointer
            when {
                chunkHeader.hasTag(0, "fmt ") -> {
                    if (size >= 16L && body + 16L <= input.length()) {
                        val bytes = ByteArray(16)
                        input.readFully(bytes)
                        fmt = WavFmt(
                            sampleRate = bytes.le32(4),
                            channels = bytes.le16(2).coerceAtLeast(1),
                            bitsPerSample = bytes.le16(14),
                        )
                    }
                }
                chunkHeader.hasTag(0, "data") -> {
                    val f = fmt ?: return null
                    val len = size.coerceAtMost(input.length() - body)
                    if (len <= 0L) return null
                    return ParsedWav(f, body, len)
                }
            }
            val next = (body + size + (size and 1L)).coerceAtMost(input.length())
            input.seek(next)
        }
        return null
    }

    private fun copy(input: RandomAccessFile, output: RandomAccessFile, length: Long): Long {
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        var remaining = length
        var written = 0L
        while (remaining > 0L) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            output.write(buffer, 0, read)
            written += read
            remaining -= read
        }
        return written
    }

    private fun ByteArray.hasTag(offset: Int, tag: String): Boolean =
        this[offset] == tag[0].code.toByte() &&
            this[offset + 1] == tag[1].code.toByte() &&
            this[offset + 2] == tag[2].code.toByte() &&
            this[offset + 3] == tag[3].code.toByte()

    private fun ByteArray.le16(offset: Int): Int =
        (this[offset].toInt() and 0xff) or ((this[offset + 1].toInt() and 0xff) shl 8)

    private fun ByteArray.le32(offset: Int): Int =
        (this[offset].toInt() and 0xff) or
            ((this[offset + 1].toInt() and 0xff) shl 8) or
            ((this[offset + 2].toInt() and 0xff) shl 16) or
            ((this[offset + 3].toInt() and 0xff) shl 24)

    private const val COPY_BUFFER_SIZE = 64 * 1024
}
