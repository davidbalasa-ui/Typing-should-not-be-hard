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

/**
 * How long an on-device transcription may take (audit A3-07).
 *
 * It used to be the "Request timeout" setting alone (120 s by default), whatever the length of the audio.
 * That is a fair wait for a cloud request, which takes about as long for one minute as for ten, but the
 * phone decodes in proportion to the audio: Whisper Small on a mid-range phone needs well over two
 * minutes for a five-minute recording. A resend, a History re-transcribe or a continued interrupted
 * recording (none of which the early decoder helps with) then failed with the on-device timeout every
 * time, starting again from the beginning on each try.
 *
 * The setting stays the floor, so short dictations fail exactly as soon as before; a long one gets
 * [MILLIS_PER_AUDIO_SECOND] for every second of audio on top of nothing, capped at [CAP_MILLIS] so a
 * decode that is truly stuck still ends. A setting of 0 or less still means no limit.
 */
internal object OnDeviceBudget {
    /** Two seconds of decoding per second of audio: half real time, slower than any supported model needs. */
    const val MILLIS_PER_AUDIO_SECOND = 2_000L

    /** Three hours: past this a decode is stuck, not slow. A longer setting still wins. */
    const val CAP_MILLIS = 3L * 60 * 60 * 1000

    fun millis(settingMillis: Long, audioMillis: Long): Long {
        if (settingMillis <= 0L) return settingMillis
        val audio = audioMillis.coerceAtLeast(0L)
        // Rounded up, written so that no length can overflow.
        val audioSeconds = audio / 1000L + if (audio % 1000L > 0L) 1L else 0L
        val scaled = (audioSeconds.coerceAtMost(CAP_MILLIS / MILLIS_PER_AUDIO_SECOND) * MILLIS_PER_AUDIO_SECOND)
            .coerceAtMost(CAP_MILLIS)
        return maxOf(settingMillis, scaled)
    }
}
