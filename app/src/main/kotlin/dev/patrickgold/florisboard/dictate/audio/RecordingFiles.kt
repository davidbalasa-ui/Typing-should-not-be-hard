/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.audio

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Where each recording is written: a file of its own, never one name shared by every dictation.
 *
 * Every recording used to go to `dictate_audio.wav`, and every transcription deletes its recording when it
 * ends. A transcription that was stopped keeps running until its native decode returns, which cannot be
 * interrupted, and only then runs that cleanup. If the next recording had started in the meantime, the
 * cleanup deleted *that* file: the new recording went on writing into a file nobody could open any more,
 * and its stop found nothing and said "No recording detected – please speak a little longer". The longer
 * the stopped decode took, the wider the window, which is why it showed up with Parakeet: below two
 * minutes it decodes the whole recording after the stop instead of while it is spoken, so a long
 * dictation spends seconds in "Transcribing…", where tapping the mic stops it.
 *
 * With a name per recording a late cleanup can only delete its own file. Files nobody claimed are swept by
 * [sweep] once they are old; a recording a killed process was still making is offered again instead
 * ([collectOrphans], A3-02).
 */
internal object RecordingFiles {
    const val PREFIX = "dictate_audio_"
    const val SUFFIX = ".wav"

    /** The single shared name of older versions; swept like any other leftover. */
    const val LEGACY_NAME = "dictate_audio.wav"

    /** A leftover recording older than this belongs to no dictation any more. */
    const val STALE_AFTER_MS = 6L * 60 * 60 * 1000

    private val sequence = AtomicLong(0L)

    /**
     * Folder (under `noBackupFilesDir`) that holds a recording **while it is being made** (audit A3-02). The
     * app empties its cache folder on every process start, so a recording written there was gone after a
     * crash or a kill mid-dictation. Here it survives, and the next process offers it ([collectOrphans]).
     * A stopped recording is moved back to the cache folder, where everything after the stop expects it.
     */
    const val LIVE_DIR = "dictate_recording"

    /**
     * Name added to a live recording's own name for its "may be recovered" marker. Only a recording whose
     * field is known not to be a password or incognito field (#383, A3-08) gets one, so a recording left
     * behind without it is deleted rather than offered: not knowing counts as sensitive.
     */
    const val RECOVERABLE_SUFFIX = ".recoverable"

    /** The 16 kHz mono PCM16 format [RecordingController] records in, in bytes per second. */
    const val BYTES_PER_SECOND = 16_000L * 2

    /** A leftover shorter than this is a tap, not a dictation, and is deleted instead of offered. */
    const val MIN_ORPHAN_BYTES = BYTES_PER_SECOND

    /** Files [next] and [nextSegment] named in this process, which [collectOrphans] must never take. */
    private val namedHere: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** The live-recording folder inside [noBackupDir] (see [LIVE_DIR]). */
    fun liveDir(noBackupDir: File): File = File(noBackupDir, LIVE_DIR)

    /** The "may be recovered" marker of [recording] (see [RECOVERABLE_SUFFIX]). */
    fun recoverableMarker(recording: File): File = File(recording.parentFile, recording.name + RECOVERABLE_SUFFIX)

    /** A fresh file for the next recording in [dir]; never the name of an earlier one in this process. */
    fun next(dir: File, nowMillis: Long = System.currentTimeMillis()): File =
        File(dir, "$PREFIX${nowMillis}_${sequence.incrementAndGet()}$SUFFIX")
            .also { namedHere.add(it.absolutePath) }

    /**
     * How many bytes of PCM a recording file of [fileLength] bytes holds, for a header that was never
     * written (the process died before the stop): everything after the header, in whole 16-bit samples,
     * and never more than a WAV header can state.
     */
    fun orphanDataBytes(fileLength: Long): Long {
        val data = (fileLength - AudioWav.HEADER_SIZE).coerceAtLeast(0L)
        return (data - data % 2).coerceAtMost(MAX_WAV_DATA_BYTES)
    }

    /** The most data bytes a WAV header can state (its RIFF size is an unsigned 32-bit 36 + data), kept even. */
    const val MAX_WAV_DATA_BYTES = 0xFFFF_FFFFL - 36L - 1L

    /** A recording a process that died left behind, its header repaired: [dataBytes] of PCM. */
    class Orphan(val file: File, val dataBytes: Long) {
        val seconds: Long get() = dataBytes / BYTES_PER_SECOND
    }

    /**
     * The recordings in [liveDir] that a process which died mid-recording left behind (audit A3-02), oldest
     * first, each with its WAV header rewritten from its length so it plays and transcribes like any other.
     *
     * Deleted instead of returned: one without its "may be recovered" marker (a password or incognito field,
     * or one whose field was never known, A3-08), one shorter than [minDataBytes], and one whose header
     * cannot be repaired; markers and other files with no recording of their own. Files named in this
     * process are left alone, since they are recordings still being made. Never throws.
     */
    fun collectOrphans(liveDir: File, minDataBytes: Long = MIN_ORPHAN_BYTES): List<Orphan> {
        val files = runCatching { liveDir.listFiles() }.getOrNull() ?: return emptyList()
        // Repairing a header rewrites the file, so the order is taken from when it was last written first.
        val orphans = ArrayList<Pair<Long, Orphan>>()
        for (file in files.sortedBy { it.name }) {
            if (!file.isFile || file.absolutePath in namedHere) continue
            if (file.name.endsWith(RECOVERABLE_SUFFIX)) {
                // A marker whose recording is gone (or still being made in this process) is left with it.
                val recording = File(liveDir, file.name.removeSuffix(RECOVERABLE_SUFFIX))
                if (!recording.exists()) runCatching { file.delete() }
                continue
            }
            val marker = recoverableMarker(file)
            val keep = isRecording(file) && marker.exists()
            val data = if (keep) orphanDataBytes(file.length()) else 0L
            val written = file.lastModified()
            val repaired = keep && data >= minDataBytes && runCatching {
                java.io.RandomAccessFile(file, "rw").use { raf ->
                    raf.setLength(AudioWav.HEADER_SIZE + data)
                    raf.seek(0)
                    raf.write(AudioWav.header(16_000, 1, 16, data))
                }
            }.isSuccess
            if (repaired) {
                orphans.add(written to Orphan(file, data))
            } else {
                runCatching { file.delete() }
                runCatching { marker.delete() }
            }
        }
        return orphans.sortedBy { it.first }.map { it.second }
    }

    /**
     * Deletes every file in [liveDir] that no recovery marker vouches for (review of A3-02), at each process
     * start, as the cache wipe did before recordings were made outside the cache: a password or incognito
     * field's recording, or one whose field was never known, must not outlive the process that made it
     * until the keyboard is next used. Marked recordings and their markers stay for [collectOrphans]; a file
     * named in this process (a recording being made now, marked or not yet) is never touched, so this may
     * run on any thread while a recording starts. Returns how many were deleted. Never throws.
     */
    fun deleteUnmarked(liveDir: File): Int {
        val files = runCatching { liveDir.listFiles() }.getOrNull() ?: return 0
        var deleted = 0
        for (file in files) {
            if (!file.isFile || file.name.endsWith(RECOVERABLE_SUFFIX)) continue
            if (file.absolutePath in namedHere || recoverableMarker(file).exists()) continue
            if (runCatching { file.delete() }.getOrDefault(false)) deleted++
        }
        return deleted
    }

    /**
     * Whether the interrupted-recording slot [slot] already holds a recording, and if so its length in whole
     * seconds; null when it holds none (no file, or nothing after the header). The file is the truth here,
     * never the persisted "pending" marker: that is cleared while the slot still holds a continuation's
     * first part, and written only in the background after a stash (review of A3-02). Never throws.
     */
    fun heldSlotSeconds(slot: File): Long? {
        val length = runCatching { if (slot.isFile) slot.length() else 0L }.getOrDefault(0L)
        if (length <= AudioWav.HEADER_SIZE) return null
        return orphanDataBytes(length) / BYTES_PER_SECOND
    }

    /** Lets go of an [Orphan] once its audio is safe elsewhere: the file (if still there) and its marker. */
    fun release(orphan: Orphan) {
        runCatching { orphan.file.delete() }
        runCatching { recoverableMarker(orphan.file).delete() }
    }

    /**
     * A fresh file for a long-form segment cut. Numbered process-wide rather than per recorder: a recorder
     * is built for every dictation, so a per-recorder count named the next dictation's first cut after the
     * previous one's, the same clash as above.
     */
    fun nextSegment(dir: File): File = File(dir, "dictate_seg_${sequence.incrementAndGet()}.wav")
        .also { namedHere.add(it.absolutePath) }

    /** Whether [file] is a recording this object named (or the legacy shared one). */
    fun isRecording(file: File): Boolean = file.name == LEGACY_NAME ||
        (file.name.startsWith(PREFIX) && file.name.endsWith(SUFFIX))

    /**
     * Deletes recordings in [dir] last written more than [STALE_AFTER_MS] ago, except those in [keep]
     * (a recording a chip still offers to resend, for instance) and those marked as recoverable, which are a
     * dead process's recording waiting for [collectOrphans] (A3-02). Returns how many were deleted. Never
     * throws: a sweep that fails leaves files behind, it never blocks a recording.
     */
    fun sweep(dir: File, keep: Set<File> = emptySet(), nowMillis: Long = System.currentTimeMillis()): Int {
        val kept = keep.mapTo(HashSet()) { it.absoluteFile }
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return 0
        var deleted = 0
        for (file in files) {
            if (!file.isFile || !isRecording(file) || file.absoluteFile in kept) continue
            if (recoverableMarker(file).exists()) continue
            if (nowMillis - file.lastModified() < STALE_AFTER_MS) continue
            if (runCatching { file.delete() }.getOrDefault(false)) deleted++
        }
        return deleted
    }
}

/** What a stop found instead of a recording. [code] is what the user sees and can report. */
internal enum class RecordingLostReason(val code: String) {
    /** Stop came after the recording had already ended (or never started). */
    NOT_RECORDING("R2"),
    /** The WAV was never opened, or a long-form cut could not reopen it. */
    NO_FILE("R3"),
    /** The microphone delivered no frames at all (or only while paused). */
    NOTHING_CAPTURED("R4"),
    /** Frames arrived but none could be written: storage full or unwritable. */
    WRITE_FAILED("R5"),
    /** The file was there to write, but something deleted it before the stop. */
    FILE_REMOVED("R6"),
    /** Writing the WAV header at the stop failed. */
    FINISH_FAILED("R7");

    companion object {
        /** No recorder at the stop: the dictation had lost it before the stop arrived. */
        const val NO_RECORDER = "R1"
        /** The recorder handed back a file that was gone by the time it was checked. */
        const val GONE_AFTER_STOP = "R8"

        /** The code for a stop that found no usable recording. */
        fun codeFor(reason: RecordingLostReason?, recorderMissing: Boolean, fileReturned: Boolean): String = when {
            recorderMissing -> NO_RECORDER
            reason != null -> reason.code
            fileReturned -> GONE_AFTER_STOP
            else -> "R0"
        }
    }
}
