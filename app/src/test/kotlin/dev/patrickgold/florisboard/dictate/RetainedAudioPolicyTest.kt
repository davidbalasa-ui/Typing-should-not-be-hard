/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Audit A3-01: tapping the mic while the "recording interrupted" chip was offered deleted that recording
 * for good, although it had never been sent and nothing else held its audio.
 */
class RetainedAudioPolicyTest {

    @Test
    fun aFreshRecordingNeverDeletesAnInterruptedOne() {
        assertEquals(
            RetainedAudioPolicy.FreshStart.SET_ASIDE,
            RetainedAudioPolicy.onFreshRecording(DictateController.RetainReason.INTERRUPTED),
        )
    }

    @Test
    fun aFreshRecordingStillReplacesAFailedRetry() {
        assertEquals(
            RetainedAudioPolicy.FreshStart.DISCARD,
            RetainedAudioPolicy.onFreshRecording(DictateController.RetainReason.FAILED),
        )
    }

    @Test
    fun aFreshRecordingWithNothingKeptHasNothingToSetAside() {
        assertEquals(RetainedAudioPolicy.FreshStart.DISCARD, RetainedAudioPolicy.onFreshRecording(null))
    }

    @Test
    fun everyKindOfKeptAudioHasARule() {
        for (reason in DictateController.RetainReason.values()) {
            RetainedAudioPolicy.onFreshRecording(reason) // must not throw for a kind added later
        }
    }

    @Test
    fun onlyDroppingTheInterruptedRecordingClearsItsMarker() {
        assertTrue(RetainedAudioPolicy.clearsInterruptedMarker(DictateController.RetainReason.INTERRUPTED))
        // A failed retry coming and going must leave a set-aside interrupted recording findable.
        assertFalse(RetainedAudioPolicy.clearsInterruptedMarker(DictateController.RetainReason.FAILED))
        assertFalse(RetainedAudioPolicy.clearsInterruptedMarker(null))
    }
}
