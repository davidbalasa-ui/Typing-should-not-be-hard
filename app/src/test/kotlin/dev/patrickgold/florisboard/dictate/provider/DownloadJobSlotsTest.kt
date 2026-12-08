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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * A model download that was cancelled and started again (audit A3-05): the old job is still unwinding
 * when the new one is registered, and must not be able to clear the new one's handle or progress.
 */
class DownloadJobSlotsTest {

    @Test
    fun aCancelledJobStaysRegisteredUntilItHasEnded() {
        val slots = DownloadJobSlots()
        // A download stuck in a blocking read: cancelling it does not end it, only the read returning does.
        val started = CountDownLatch(1)
        val readReturns = CountDownLatch(1)
        val scope = CoroutineScope(Dispatchers.Default)
        val old = scope.launch {
            started.countDown()
            readReturns.await()
        }
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS))
            slots.claim("model", old)
            assertTrue(slots.isRunning("model"))

            old.cancel()
            assertFalse(slots.isRunning("model"), "a cancelled download must not block a restart")
            assertSame(old, slots.unfinished("model"), "the restart has to be able to wait for it")
            assertTrue(slots.owns("model", old))
        } finally {
            readReturns.countDown()
        }
        runBlocking { old.join() }
        assertNull(slots.unfinished("model"))
    }

    @Test
    fun aReplacedJobCannotReleaseItsSuccessor() {
        val slots = DownloadJobSlots()
        val old = Job()
        val new = Job()
        slots.claim("model", old)
        old.cancel()
        slots.claim("model", new)

        assertFalse(slots.owns("model", old))
        assertTrue(slots.owns("model", new))

        // The old job's cleanup, arriving late.
        slots.release("model", old)
        assertSame(new, slots.current("model"))
        assertTrue(slots.isRunning("model"))
    }

    @Test
    fun aJobReleasesItsOwnEntry() {
        val slots = DownloadJobSlots()
        val job = Job()
        slots.claim("model", job)
        slots.release("model", job)
        assertNull(slots.current("model"))
        assertFalse(slots.owns("model", job))
    }

    @Test
    fun aFinishedJobIsNothingToWaitFor() {
        val slots = DownloadJobSlots()
        val job = Job()
        slots.claim("model", job)
        job.complete()
        assertNull(slots.unfinished("model"))
        assertFalse(slots.isRunning("model"))
    }

    @Test
    fun modelsDoNotShareASlot() {
        val slots = DownloadJobSlots()
        val a = Job()
        slots.claim("a", a)
        assertNull(slots.current("b"))
        assertFalse(slots.owns("b", a))
        slots.release("b", a)
        assertSame(a, slots.current("a"))
    }

    @Test
    fun aRestartWaitsForTheWholeChain() {
        val slots = DownloadJobSlots()
        // The first download, still running (or cancelled and unwinding: not completed either way).
        val first = Job()
        slots.claim("model", first)
        // A restart that waits for it, cancelled before its body ever ran: it ends at once without
        // having waited for anything.
        val second = Job()
        slots.claim("model", second, after = slots.unfinishedChain("model"))
        second.cancel()
        assertNull(slots.unfinished("model"), "the latest job alone says there is nothing to wait for")

        // A third start still finds the first one, which is still using the staging folder.
        val chain = slots.unfinishedChain("model")
        assertEquals(listOf(first), chain)
        val third = Job()
        slots.claim("model", third, after = chain)
        assertEquals(listOf(first, third), slots.unfinishedChain("model"))

        first.complete()
        assertEquals(listOf(third), slots.unfinishedChain("model"))
        third.complete()
        assertTrue(slots.unfinishedChain("model").isEmpty())
    }

    @Test
    fun aReleasedChainLeavesNothingToWaitFor() {
        val slots = DownloadJobSlots()
        val job = Job()
        slots.claim("model", job, after = listOf(Job().also { it.complete() }))
        assertEquals(listOf(job), slots.unfinishedChain("model"))
        slots.release("model", job)
        assertTrue(slots.unfinishedChain("model").isEmpty())
    }

    @Test
    fun aMissingJobOwnsNothing() {
        val slots = DownloadJobSlots()
        assertFalse(slots.owns("model", null))
        slots.release("model", null) // no-op, must not throw
    }
}
