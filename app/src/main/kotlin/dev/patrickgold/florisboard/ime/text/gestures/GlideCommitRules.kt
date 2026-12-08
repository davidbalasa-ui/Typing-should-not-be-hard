/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.text.gestures

/**
 * When a lifted glide's word may still be written (A8-01 review). [GlideTypingManager] queues the glides whose
 * decode is still running, or waiting for the word index to be built; these rules decide, without touching the
 * editor, what happens to the oldest of them when a key comes in and when its decode is over.
 */
internal object GlideCommitRules {

    /** What [GlideTypingManager.flushPendingCommit] does with the oldest queued glide before a key is handled. */
    enum class BeforeKey {
        /** Its decode is over: write its word now, ahead of the key, and look at the next one. */
        WRITE,

        /** Block the key for the decode, which is running and normally takes a few milliseconds. */
        WAIT,

        /**
         * The key goes first and writes text, so this glide and every one queued after it would land behind or
         * inside what the key types: none of them is written any more.
         */
        OVERTAKE,

        /** The key writes no text (Shift, a layer key): it goes first, and the glide keeps its place. */
        LEAVE,
    }

    /**
     * @param decodeOver the decode has finished, failed or been given up.
     * @param awaitingBuild the decode is waiting for the word index to be built; it cannot finish in time, so
     *   the key is not made to wait for it.
     * @param alreadyWaited an earlier key has blocked on this decode already: a slow or hung decode must not
     *   lag every following key.
     * @param msLeft what is left of the key's wait for all the queued glides together.
     * @param keyWritesText the key changes the text (or moves the cursor), so a glide written after it would
     *   land in the wrong place.
     */
    fun beforeKey(
        decodeOver: Boolean,
        awaitingBuild: Boolean,
        alreadyWaited: Boolean,
        msLeft: Long,
        keyWritesText: Boolean,
    ): BeforeKey = when {
        decodeOver -> BeforeKey.WRITE
        !awaitingBuild && !alreadyWaited && msLeft > 0L -> BeforeKey.WAIT
        keyWritesText -> BeforeKey.OVERTAKE
        else -> BeforeKey.LEAVE
    }

    /**
     * Whether a glide whose decode is over is written: not once a key has overtaken it, and not into another
     * field than the one it was made in ([glideSession] is the editor session it was lifted in, [currentSession]
     * the one the keyboard is in now).
     */
    fun writesWhenSettled(overtaken: Boolean, glideSession: Int, currentSession: Int): Boolean =
        !overtaken && glideSession == currentSession
}
