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
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A long dictation came back as "No recording detected – please speak a little longer" (2026-12-01, on
 * Parakeet): the transcription before it had been stopped, finished its decode during the new recording,
 * and its cleanup deleted the one file every recording shared. These pin the per-recording file that
 * makes that impossible.
 */
class RecordingFilesTest {

    private val dir: File = Files.createTempDirectory("recording-files").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    /** What [RecordingController] does with a file between start and stop: header, then PCM, then header. */
    private fun record(file: File, seconds: Int, whileRecording: () -> Unit = {}): File? {
        val raf = RandomAccessFile(file, "rw")
        raf.setLength(0)
        raf.write(ByteArray(AudioWav.HEADER_SIZE))
        val second = ByteArray(16_000 * 2) { (it % 251).toByte() }
        var bytes = 0L
        for (s in 0 until seconds) {
            raf.write(second)
            bytes += second.size
            if (s == seconds / 2) whileRecording()
        }
        raf.seek(0)
        raf.write(AudioWav.header(16_000, 1, 16, bytes))
        raf.close()
        // The stop's own check, and the one in front of "No recording detected".
        return file.takeIf { it.exists() && it.length() > 0L }
    }

    @Test
    fun everyRecordingGetsAFileOfItsOwn() {
        val names = (1..50).map { RecordingFiles.next(dir, nowMillis = 1_000L).name }
        assertEquals(names.size, names.toSet().size)
        names.forEach { assertTrue(RecordingFiles.isRecording(File(dir, it)), it) }
    }

    @Test
    fun aLongRecordingSurvivesTheStoppedTranscriptionsLateCleanup() {
        // Dictation 1 is recorded, then its transcription is stopped while the decode still runs.
        val first = record(RecordingFiles.next(dir), seconds = 20)!!
        // Dictation 2: 25 s of speech. Halfway through, the stopped decode returns and its finally deletes
        // the recording it was given, exactly as DictateController.transcribe does.
        val second = record(RecordingFiles.next(dir), seconds = 25) { first.delete() }

        assertFalse(first.exists())
        assertNotNull(second, "the second recording must still be there to transcribe")
        assertEquals(AudioWav.HEADER_SIZE + 25L * 16_000 * 2, second.length())
    }

    @Test
    fun withOneSharedNameTheSameCleanupLosesTheNewRecording() {
        // The old behaviour, kept as the proof of what went wrong: same name for both recordings.
        val shared = File(dir, RecordingFiles.LEGACY_NAME)
        val first = record(shared, seconds = 20)!!
        val second = record(shared, seconds = 25) { first.delete() }

        assertEquals(null, second)
    }

    @Test
    fun theSweepRemovesOnlyOldUnclaimedRecordings() {
        val now = 10L * RecordingFiles.STALE_AFTER_MS
        fun file(name: String, ageMs: Long) = File(dir, name).apply {
            writeBytes(byteArrayOf(1))
            setLastModified(now - ageMs)
        }
        val oldOrphan = file("${RecordingFiles.PREFIX}1_1${RecordingFiles.SUFFIX}", RecordingFiles.STALE_AFTER_MS + 1)
        val legacy = file(RecordingFiles.LEGACY_NAME, RecordingFiles.STALE_AFTER_MS + 1)
        val oldButKept = file("${RecordingFiles.PREFIX}1_2${RecordingFiles.SUFFIX}", RecordingFiles.STALE_AFTER_MS + 1)
        val recent = file("${RecordingFiles.PREFIX}1_3${RecordingFiles.SUFFIX}", 60_000)
        val unrelated = file("dictate_trimmed.wav", RecordingFiles.STALE_AFTER_MS + 1)

        val deleted = RecordingFiles.sweep(dir, keep = setOf(oldButKept), nowMillis = now)

        assertEquals(2, deleted)
        assertFalse(oldOrphan.exists())
        assertFalse(legacy.exists())
        assertTrue(oldButKept.exists())
        assertTrue(recent.exists())
        assertTrue(unrelated.exists())
    }

    @Test
    fun segmentCutsNeverReuseAnEarlierDictationsName() {
        // One recorder per dictation used to restart its count, so dictation 2's first cut was named like
        // dictation 1's first cut.
        val names = (1..20).map { RecordingFiles.nextSegment(dir).name }
        assertEquals(names.size, names.toSet().size)
        names.forEach { assertFalse(RecordingFiles.isRecording(File(dir, it)), it) }
    }

    @Test
    fun aLostRecordingNamesWhyWithADistinctCode() {
        assertEquals("R1", RecordingLostReason.codeFor(null, recorderMissing = true, fileReturned = false))
        assertEquals("R6", RecordingLostReason.codeFor(RecordingLostReason.FILE_REMOVED, false, false))
        assertEquals("R8", RecordingLostReason.codeFor(null, recorderMissing = false, fileReturned = true))
        val codes = RecordingLostReason.entries.map { it.code } +
            listOf(RecordingLostReason.NO_RECORDER, RecordingLostReason.GONE_AFTER_STOP)
        assertEquals(codes.size, codes.toSet().size)
    }

    @Test
    fun aSweepOfAMissingFolderDoesNothing() {
        assertEquals(0, RecordingFiles.sweep(File(dir, "absent")))
        assertNotEquals(RecordingFiles.next(dir), RecordingFiles.next(dir))
    }
}
