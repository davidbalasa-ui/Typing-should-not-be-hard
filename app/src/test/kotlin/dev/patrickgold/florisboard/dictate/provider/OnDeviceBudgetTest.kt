/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A3-07: the on-device time limit grows with the audio, never below the setting. */
class OnDeviceBudgetTest {

    private val setting = 120_000L

    @Test
    fun aShortDictationKeepsTheSetting() {
        assertEquals(setting, OnDeviceBudget.millis(setting, audioMillis = 0L))
        assertEquals(setting, OnDeviceBudget.millis(setting, audioMillis = 15_000L))
        // Exactly where the two meet.
        assertEquals(setting, OnDeviceBudget.millis(setting, audioMillis = 60_000L))
    }

    @Test
    fun aLongRecordingGetsTimeInProportionToItsLength() {
        // Five minutes of audio: ten minutes to decode it, not two.
        assertEquals(600_000L, OnDeviceBudget.millis(setting, audioMillis = 5 * 60_000L))
        // Ten minutes: twice that.
        assertEquals(1_200_000L, OnDeviceBudget.millis(setting, audioMillis = 10 * 60_000L))
        // A part second counts as a second.
        assertEquals(122_000L, OnDeviceBudget.millis(setting, audioMillis = 60_001L))
    }

    @Test
    fun theBudgetIsCappedButALongerSettingStillWins() {
        assertEquals(OnDeviceBudget.CAP_MILLIS, OnDeviceBudget.millis(setting, audioMillis = 100L * 60 * 60 * 1000))
        assertEquals(OnDeviceBudget.CAP_MILLIS, OnDeviceBudget.millis(setting, audioMillis = Long.MAX_VALUE))
        val huge = OnDeviceBudget.CAP_MILLIS * 2
        assertEquals(huge, OnDeviceBudget.millis(huge, audioMillis = Long.MAX_VALUE))
    }

    @Test
    fun noLimitStaysNoLimit() {
        assertEquals(0L, OnDeviceBudget.millis(0L, audioMillis = 10 * 60_000L))
        assertTrue(OnDeviceBudget.millis(-1L, audioMillis = 10 * 60_000L) <= 0L)
        // A negative length (unknown) is no audio.
        assertEquals(setting, OnDeviceBudget.millis(setting, audioMillis = -5L))
    }
}
