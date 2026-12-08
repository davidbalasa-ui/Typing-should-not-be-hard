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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which memory signals free the on-device speech model (audit A8-18). The levels are written as the
 * platform's numbers on purpose: the bug was a comparison that read them as one scale.
 */
class SpeechModelTrimPolicyTest {

    @Test
    fun hidingTheAppsScreenDoesNotUnloadTheModel() {
        assertFalse(shouldUnloadSpeechModelOnTrim(20)) // TRIM_MEMORY_UI_HIDDEN
    }

    @Test
    fun moderatePressureWhileRunningKeepsTheModel() {
        assertFalse(shouldUnloadSpeechModelOnTrim(5)) // TRIM_MEMORY_RUNNING_MODERATE
    }

    @Test
    fun realPressureWhileRunningUnloadsTheModel() {
        assertTrue(shouldUnloadSpeechModelOnTrim(10)) // TRIM_MEMORY_RUNNING_LOW
        assertTrue(shouldUnloadSpeechModelOnTrim(15)) // TRIM_MEMORY_RUNNING_CRITICAL
    }

    @Test
    fun everyBackgroundLevelUnloadsTheModel() {
        assertTrue(shouldUnloadSpeechModelOnTrim(40)) // TRIM_MEMORY_BACKGROUND
        assertTrue(shouldUnloadSpeechModelOnTrim(60)) // TRIM_MEMORY_MODERATE
        assertTrue(shouldUnloadSpeechModelOnTrim(80)) // TRIM_MEMORY_COMPLETE
    }
}
