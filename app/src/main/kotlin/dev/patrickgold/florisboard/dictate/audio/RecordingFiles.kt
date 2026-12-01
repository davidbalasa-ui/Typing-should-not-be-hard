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
 * With a name per recording a late cleanup can only delete its own file. Files nobody claimed (a process
 * killed mid-dictation) are swept by [sweep] once they are old.
 */
internal object RecordingFiles {
    const val PREFIX = "dictate_audio_"
    const val SUFFIX = ".wav"

    /** The single shared name of older versions; swept like any other leftover. */
    const val LEGACY_NAME = "dictate_audio.wav"

    /** A leftover recording older than this belongs to no dictation any more. */
    const val STALE_AFTER_MS = 6L * 60 * 60 * 1000

    private val sequence = AtomicLong(0L)

    /** A fresh file for the next recording in [dir]; never the name of an earlier one in this process. */
    fun next(dir: File, nowMillis: Long = System.currentTimeMillis()): File =
        File(dir, "$PREFIX${nowMillis}_${sequence.incrementAndGet()}$SUFFIX")

    /**
     * A fresh file for a long-form segment cut. Numbered process-wide rather than per recorder: a recorder
     * is built for every dictation, so a per-recorder count named the next dictation's first cut after the
     * previous one's, the same clash as above.
     */
    fun nextSegment(dir: File): File = File(dir, "dictate_seg_${sequence.incrementAndGet()}.wav")

    /** Whether [file] is a recording this object named (or the legacy shared one). */
    fun isRecording(file: File): Boolean = file.name == LEGACY_NAME ||
        (file.name.startsWith(PREFIX) && file.name.endsWith(SUFFIX))

    /**
     * Deletes recordings in [dir] last written more than [STALE_AFTER_MS] ago, except those in [keep]
     * (a recording a chip still offers to resend, for instance). Returns how many were deleted. Never
     * throws: a sweep that fails leaves files behind, it never blocks a recording.
     */
    fun sweep(dir: File, keep: Set<File> = emptySet(), nowMillis: Long = System.currentTimeMillis()): Int {
        val kept = keep.mapTo(HashSet()) { it.absoluteFile }
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return 0
        var deleted = 0
        for (file in files) {
            if (!file.isFile || !isRecording(file) || file.absoluteFile in kept) continue
            if (nowMillis - file.lastModified() < STALE_AFTER_MS) continue
            if (runCatching { file.delete() }.getOrDefault(false)) deleted++
        }
        return deleted
    }
}
