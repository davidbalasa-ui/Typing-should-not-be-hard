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

/**
 * What happens to a recording the bar is holding when something else comes along (audit A3-01). Kept
 * apart from [DictateController] so the rule can be tested without a keyboard.
 *
 * The two kinds of kept audio are not equally replaceable. A failed transcription was sent: with the
 * history on it has a row with its own copy of the audio, and its chip is a retry of something the user
 * has already seen fail. An interrupted recording was never sent and has no row, so the kept file is the
 * only copy there is.
 */
internal object RetainedAudioPolicy {

    /** What a fresh recording does with the audio that was being offered. */
    enum class FreshStart {
        /** Take the offer off the bar but keep the recording, to be offered again. */
        SET_ASIDE,

        /** Drop the kept audio (or there was none). */
        DISCARD,
    }

    /**
     * A tap on the mic while kept audio of [reason] is on offer (null: nothing is kept). An interrupted
     * recording is set aside, never deleted: the mic key says nothing about it, and the user never chose
     * to discard it.
     */
    fun onFreshRecording(reason: DictateController.RetainReason?): FreshStart = when (reason) {
        DictateController.RetainReason.INTERRUPTED -> FreshStart.SET_ASIDE
        DictateController.RetainReason.FAILED, null -> FreshStart.DISCARD
    }

    /**
     * Whether dropping kept audio of [reason] also clears the persisted "an interrupted recording is
     * waiting" marker. Only when the interrupted recording itself is what is dropped: while a failed
     * retry is held, or nothing is, the marker may stand for an interrupted recording that was set aside,
     * and clearing it would leave that file with no way back to it.
     */
    fun clearsInterruptedMarker(reason: DictateController.RetainReason?): Boolean =
        reason == DictateController.RetainReason.INTERRUPTED
}
