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

import kotlin.test.Test
import kotlin.test.assertEquals

/** A3-10: the recorder's own buffer holds about a second, never less than it used to. */
class CaptureBufferTest {

    private val oneSecond = 16_000 * 2

    @Test
    fun aTypicalMinimumGetsAboutASecond() {
        // Common platform minimums at 16 kHz mono PCM16: a few kilobytes, well under 100 ms doubled.
        assertEquals(oneSecond, RecordingController.captureBufferBytes(1_280))
        assertEquals(oneSecond, RecordingController.captureBufferBytes(3_584))
    }

    @Test
    fun aLargeMinimumKeepsTwiceTheMinimum() {
        assertEquals(40_000, RecordingController.captureBufferBytes(20_000))
    }

    @Test
    fun alwaysWholeSamples() {
        assertEquals(0, RecordingController.captureBufferBytes(16_001) % 2)
        assertEquals(oneSecond, RecordingController.captureBufferBytes(0))
    }
}
