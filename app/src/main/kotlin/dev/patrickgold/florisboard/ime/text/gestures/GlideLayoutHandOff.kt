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
 * the meantime is never decoded against the layout before it: a finished swipe waits for the build, a preview
 * is skipped.
 *
 * An offer equal (by [identity]) to the previous one is dropped, as the classifier itself drops a duplicate
 * layout, unless applying the previous one failed: then it is offered again so the build is retried — but not
 * the very layout that failed within [retryAfterMs] of its failure (A8-01 review): the keyboard hands its
 * layout over on every recomposition, and a build that keeps failing must not be redone at that pace.
 * [clockMs] is a monotonic clock in milliseconds.
 *
 * [offer] and [isSettled] are called on one thread (the main thread), [drain] on one worker at a time (the
 * glide manager's serial writer, under the classifier's write lock). The queue publishes each request safely
 * to the worker; the counters are volatile.
 */
internal class GlideLayoutHandOff<T : Any>(
    private val retryAfterMs: Long = RETRY_AFTER_MS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val identity: (T) -> Any,
) {
    companion object {
        /** How long the same layout is not built again after its build failed. */
        const val RETRY_AFTER_MS = 5_000L
    }

    private val pending = ConcurrentLinkedQueue<Pair<Int, T>>()

    // Offering thread only.
    private var lastIdentity: Any? = null

    @Volatile
    private var requested = 0

    @Volatile
    private var applied = 0

    @Volatile
    private var lastFailed = false

    /** The identity of the last request whose build failed, and when ([clockMs]); written by the worker. */
    @Volatile
    private var failure: Pair<Any, Long>? = null

    /** Queues [request]; false if it repeats the last one and so was dropped. */
    fun offer(request: T): Boolean = offer(identity(request)) { request }

    /**
     * Queues the request that [build] makes, calling it only when [id] (which must be the [identity] of what
     * it builds) does not repeat the last offer: the glide manager builds part of a layout on the main thread
     * and must not do so on every recomposition. If [build] throws, nothing is queued.
     */
    fun offer(id: Any, build: () -> T): Boolean {
        if (!lastFailed && id == lastIdentity) return false
        val failed = failure
        if (failed != null && failed.first == id && clockMs() - failed.second < retryAfterMs) return false
        val request = build()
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
                failure = identity(request) to clockMs()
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
