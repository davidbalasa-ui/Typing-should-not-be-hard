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

/**
 * When a dictation starts being transcribed while it is spoken (David, 2026-12-01: "why is Parakeet not
 * transcribing as I talk"). Parakeet used to wait for its two-minute limit, so a 20–60 s dictation was
 * decoded whole after the stop.
 */
class EarlyDecodeStartTest {

    @Test
    fun parakeetStartsAfterOneWindowNotAfterTwoMinutes() {
        val parakeet = LocalModelCatalog.byId("parakeet-tdt-110m-en")!!
        assertEquals(120, parakeet.maxSegmentSeconds)
        assertEquals(
            LocalEarlyDecoder.TARGET_SECONDS,
            LocalEarlyDecoder.earlyAfterSeconds(parakeet.kind, parakeet.maxSegmentSeconds),
        )
    }

    @Test
    fun whisperKeepsItsSinglePassUpToItsOwnLimit() {
        val whisper = LocalModelCatalog.byId("whisper-base")!!
        assertEquals(28, LocalEarlyDecoder.earlyAfterSeconds(whisper.kind, whisper.maxSegmentSeconds))
    }

    @Test
    fun aTransducerWithAShortLimitNeverWaitsPastIt() {
        assertEquals(8, LocalEarlyDecoder.earlyAfterSeconds(LocalModelKind.NEMO_TRANSDUCER, 8))
    }
}
