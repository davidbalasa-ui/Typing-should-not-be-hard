/*
 * Copyright (C) 2026 TypeBetter contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.ime.nlp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An exception in the keyboard's background work is dropped with that one piece of work
 * ([backgroundFailureHandler]); it used to reach the crash handler and kill the keyboard process.
 */
class BackgroundFailureHandlerTest {

    private fun scope() = CoroutineScope(Dispatchers.Default + SupervisorJob() + backgroundFailureHandler("test"))

    @Test
    fun `a failed computation is dropped and the scope goes on working`() = runBlocking {
        val scope = scope()
        val failed = scope.launch { throw IllegalStateException("an index bug on an unusual word") }
        failed.join()
        assertTrue(failed.isCancelled, "the failed work ended as failed")
        assertTrue(scope.isActive, "its scope is still usable")

        var result = 0
        scope.launch { result = 42 }.join()
        assertEquals(42, result, "the next computation runs")
    }

    @Test
    fun `cancelling work still ends it the normal way`() = runBlocking {
        val scope = scope()
        var cleanedUp = false
        // The work must be running before it is cancelled: a job cancelled before its first dispatch never
        // runs its body at all, and there is then no clean-up to see.
        val started = CompletableDeferred<Unit>()
        val job = scope.launch {
            try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                cleanedUp = true
            }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertTrue(cleanedUp, "cancellation reached the coroutine")
        assertTrue(scope.isActive)
    }
}
