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

import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Hands keyboard layouts from the main thread to the worker that builds the glide index (A8-01).
 *
 * Building the index loads the whole vocabulary and files ~50,000 words, which used to hold the keyboard's
 * first frame. Now the main thread only [offer]s the layout; a worker [drain]s the offers, strictly in the
 * order they were made, and until it has caught up with the last one [isSettled] is false, so a swipe made in
 * the meantime falls back to the "not ready" path instead of being decoded against the layout before it.
 *
 * An offer equal (by [identity]) to the previous one is dropped, as the classifier itself drops a duplicate
 * layout, unless applying the previous one failed: then it is offered again so the build is retried.
 *
 * [offer] and [isSettled] are called on one thread (the main thread), [drain] on one worker at a time (under
 * the classifier's write lock). The queue publishes each request safely to the worker; the counters are
 * volatile.
 */
internal class GlideLayoutHandOff<T : Any>(private val identity: (T) -> Any) {
    private val pending = ConcurrentLinkedQueue<Pair<Int, T>>()

    // Offering thread only.
    private var lastIdentity: Any? = null

    @Volatile
    private var requested = 0

    @Volatile
    private var applied = 0

    @Volatile
    private var lastFailed = false

    /** Queues [request]; false if it repeats the last one and so was dropped. */
    fun offer(request: T): Boolean {
        val id = identity(request)
        if (!lastFailed && id == lastIdentity) return false
        lastIdentity = id
        val generation = requested + 1
        requested = generation
        pending.add(generation to request)
        return true
    }

    /**
     * Applies every queued request in order. A request that throws still counts as handled, so glide is not
     * left waiting on it; the exception is passed on, and the next equal offer is accepted again.
     */
    fun drain(apply: (T) -> Unit) {
        while (true) {
            val (generation, request) = pending.poll() ?: return
            try {
                apply(request)
                lastFailed = false
            } catch (e: Throwable) {
                lastFailed = true
                throw e
            } finally {
                applied = generation
            }
        }
    }

    /** True once every request offered so far has been applied (or has failed). */
    val isSettled: Boolean
        get() = applied == requested
}
