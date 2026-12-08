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
import kotlin.test.assertContentEquals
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

    // --- A3-02: a recording the process died in the middle of ---------------------------------------

    /** What a dead process leaves: the placeholder header, [bytes] of PCM, and no stop to patch it. */
    private fun orphan(name: String, bytes: Int, recoverable: Boolean = true, lastModified: Long? = null): File {
        val file = File(dir, name)
        file.writeBytes(ByteArray(AudioWav.HEADER_SIZE) + ByteArray(bytes) { (it % 97 + 1).toByte() })
        lastModified?.let { file.setLastModified(it) }
        if (recoverable) RecordingFiles.recoverableMarker(file).writeBytes(ByteArray(0))
        return file
    }

    private fun orphanName(n: Int) = "${RecordingFiles.PREFIX}1000_${900_000 + n}${RecordingFiles.SUFFIX}"

    private fun le32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xff) or ((bytes[at + 1].toLong() and 0xff) shl 8) or
            ((bytes[at + 2].toLong() and 0xff) shl 16) or ((bytes[at + 3].toLong() and 0xff) shl 24)

    @Test
    fun theDataLengthOfAnUnfinishedRecordingIsWhatFollowsTheHeaderInWholeSamples() {
        assertEquals(0L, RecordingFiles.orphanDataBytes(0L))
        assertEquals(0L, RecordingFiles.orphanDataBytes(AudioWav.HEADER_SIZE.toLong() - 1))
        assertEquals(0L, RecordingFiles.orphanDataBytes(AudioWav.HEADER_SIZE.toLong()))
        assertEquals(64_000L, RecordingFiles.orphanDataBytes(AudioWav.HEADER_SIZE + 64_000L))
        // A frame cut off half-way by the crash ends on a half sample, which is not audio.
        assertEquals(64_000L, RecordingFiles.orphanDataBytes(AudioWav.HEADER_SIZE + 64_001L))
        // Never more than a WAV header can say, and still whole samples.
        val huge = RecordingFiles.orphanDataBytes(Long.MAX_VALUE / 2)
        assertEquals(RecordingFiles.MAX_WAV_DATA_BYTES, huge)
        assertEquals(0L, huge % 2)
        assertTrue(36L + huge <= 0xFFFF_FFFFL)
    }

    @Test
    fun anUnfinishedRecordingIsOfferedWithItsHeaderRepaired() {
        val file = orphan(orphanName(1), bytes = 5 * 32_000 + 1)

        val found = RecordingFiles.collectOrphans(dir)

        assertEquals(1, found.size)
        assertEquals(file.absolutePath, found[0].file.absolutePath)
        assertEquals(5L * 32_000, found[0].dataBytes)
        assertEquals(5L, found[0].seconds)
        val bytes = file.readBytes()
        assertEquals(AudioWav.HEADER_SIZE + 5L * 32_000, bytes.size.toLong())
        assertContentEquals(AudioWav.header(16_000, 1, 16, 5L * 32_000), bytes.copyOfRange(0, AudioWav.HEADER_SIZE))
        assertEquals(5L * 32_000, le32(bytes, 40))
        assertEquals(36L + 5L * 32_000, le32(bytes, 4))
        // The repaired file is one the in-place join accepts, which is how it joins a waiting recording.
        val waiting = File(dir, "waiting.wav").apply {
            writeBytes(AudioWav.header(16_000, 1, 16, 4) + byteArrayOf(1, 0, 2, 0))
        }
        assertTrue(AudioConcat.appendInPlace(waiting, file))
        assertEquals(AudioWav.HEADER_SIZE + 4L + 5L * 32_000, waiting.length())

        RecordingFiles.release(found[0])
        assertFalse(file.exists())
        assertFalse(RecordingFiles.recoverableMarker(file).exists())
    }

    @Test
    fun aSensitiveOrUnknownFieldsRecordingIsDeletedNotOffered() {
        val unmarked = orphan(orphanName(2), bytes = 10 * 32_000, recoverable = false)

        assertTrue(RecordingFiles.collectOrphans(dir).isEmpty())
        assertFalse(unmarked.exists())
    }

    @Test
    fun anEmptyOrTooShortRecordingIsDeletedWithItsMarker() {
        val empty = orphan(orphanName(3), bytes = 0)
        val tap = orphan(orphanName(4), bytes = (RecordingFiles.MIN_ORPHAN_BYTES - 2).toInt())

        assertTrue(RecordingFiles.collectOrphans(dir).isEmpty())
        assertFalse(empty.exists())
        assertFalse(tap.exists())
        assertFalse(RecordingFiles.recoverableMarker(empty).exists())
        assertFalse(RecordingFiles.recoverableMarker(tap).exists())
    }

    @Test
    fun aRecordingStillBeingMadeInThisProcessIsLeftAlone() {
        val live = RecordingFiles.next(dir)
        live.writeBytes(ByteArray(AudioWav.HEADER_SIZE + 10 * 32_000))
        RecordingFiles.recoverableMarker(live).writeBytes(ByteArray(0))
        val before = live.readBytes()

        assertTrue(RecordingFiles.collectOrphans(dir).isEmpty())
        assertContentEquals(before, live.readBytes())
        assertTrue(RecordingFiles.recoverableMarker(live).exists())
        // A swept folder keeps it too, and a dead process's marked recording, however old: both are long
        // past the sweep's age here, so only their markers keep them. An unmarked one that old goes.
        live.setLastModified(1_000L)
        val old = orphan(orphanName(5), bytes = 32_000, lastModified = 1_000L)
        val unmarked = orphan(orphanName(9), bytes = 32_000, recoverable = false, lastModified = 1_000L)
        val now = 10L * RecordingFiles.STALE_AFTER_MS
        assertTrue(now - live.lastModified() >= RecordingFiles.STALE_AFTER_MS)
        assertEquals(1, RecordingFiles.sweep(dir, nowMillis = now))
        assertTrue(live.exists())
        assertTrue(old.exists())
        assertFalse(unmarked.exists())
    }

    // --- Review of A3-02: unmarked leftovers go at every start; the slot's file is the truth -------------

    @Test
    fun theStartupSweepDeletesUnmarkedLeftoversOnly() {
        val sensitive = orphan(orphanName(10), bytes = 4 * 32_000, recoverable = false)
        val segment = File(dir, "dictate_seg_88.wav").apply { writeBytes(ByteArray(100)) }
        val marked = orphan(orphanName(11), bytes = 4 * 32_000)
        // Being made in this process, and not marked yet: never touched.
        val live = RecordingFiles.next(dir).apply { writeBytes(ByteArray(AudioWav.HEADER_SIZE + 64)) }

        assertEquals(2, RecordingFiles.deleteUnmarked(dir))

        assertFalse(sensitive.exists())
        assertFalse(segment.exists())
        assertTrue(marked.exists())
        assertTrue(RecordingFiles.recoverableMarker(marked).exists())
        assertTrue(live.exists())
        // What is left is still offered.
        assertEquals(listOf(marked.absolutePath), RecordingFiles.collectOrphans(dir).map { it.file.absolutePath })
        assertEquals(0, RecordingFiles.deleteUnmarked(File(dir, "absent")))
    }

    @Test
    fun aSlotFileWithAudioIsHeldWhateverTheMarkerSays() {
        val slot = File(dir, "dictate_interrupted.wav")
        // No file, an empty one, or a header alone: nothing held, the slot may be written over.
        assertEquals(null, RecordingFiles.heldSlotSeconds(slot))
        slot.writeBytes(ByteArray(0))
        assertEquals(null, RecordingFiles.heldSlotSeconds(slot))
        slot.writeBytes(AudioWav.header(16_000, 1, 16, 0))
        assertEquals(null, RecordingFiles.heldSlotSeconds(slot))
        // A continuation's first part (its marker already cleared) is held, with its length from the file.
        slot.writeBytes(AudioWav.header(16_000, 1, 16, 3L * 32_000) + ByteArray(3 * 32_000))
        assertEquals(3L, RecordingFiles.heldSlotSeconds(slot))
        // Under a second of audio is still a recording.
        slot.writeBytes(AudioWav.header(16_000, 1, 16, 2) + ByteArray(2))
        assertEquals(0L, RecordingFiles.heldSlotSeconds(slot))
        assertEquals(null, RecordingFiles.heldSlotSeconds(dir))
    }

    @Test
    fun strayMarkersAndLeftoverSegmentsGoOrphansComeOldestFirst() {
        val stray = RecordingFiles.recoverableMarker(File(dir, orphanName(6)))
        stray.writeBytes(ByteArray(0))
        val segment = File(dir, "dictate_seg_77.wav").apply { writeBytes(ByteArray(100)) }
        val newer = orphan(orphanName(7), bytes = 2 * 32_000, lastModified = 2_000_000L)
        val older = orphan(orphanName(8), bytes = 3 * 32_000, lastModified = 1_000_000L)

        val found = RecordingFiles.collectOrphans(dir)

        assertEquals(listOf(older.absolutePath, newer.absolutePath), found.map { it.file.absolutePath })
        assertFalse(stray.exists())
        assertFalse(segment.exists())
    }

    @Test
    fun noLiveFolderMeansNothingToOffer() {
        assertTrue(RecordingFiles.collectOrphans(File(dir, "absent")).isEmpty())
    }
}
