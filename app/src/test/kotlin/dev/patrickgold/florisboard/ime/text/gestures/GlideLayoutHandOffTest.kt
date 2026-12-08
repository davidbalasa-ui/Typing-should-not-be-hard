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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The hand-over of keyboard layouts to the glide index worker (A8-01): in order, never a duplicate, and glide
 * waits exactly while a layout is still on its way.
 */
class GlideLayoutHandOffTest {

    private data class Request(val keys: String, val subtype: String, val width: Float)

    /** The hand-off's clock, in milliseconds. */
    private var now = 1_000L

    private fun handOff() = GlideLayoutHandOff<Request>(clockMs = { now }) { it.keys to it.subtype }

    @Test
    fun `settled before any layout is offered`() {
        assertTrue(handOff().isSettled)
    }

    @Test
    fun `an offered layout is not settled until it is applied`() {
        val h = handOff()
        assertTrue(h.offer(Request("qwerty", "en", 100f)))
        assertFalse(h.isSettled)
        val applied = mutableListOf<Request>()
        h.drain { applied.add(it) }
        assertTrue(h.isSettled)
        assertEquals(listOf(Request("qwerty", "en", 100f)), applied)
    }

    @Test
    fun `layouts are applied in the order they were offered`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        h.offer(Request("qwertz", "de", 100f))
        h.offer(Request("qwerty", "en", 100f))
        val applied = mutableListOf<String>()
        h.drain { applied.add(it.keys + "/" + it.subtype) }
        assertEquals(listOf("qwerty/en", "qwertz/de", "qwerty/en"), applied)
        assertTrue(h.isSettled)
    }

    @Test
    fun `a repeat of the last layout is dropped, whatever its key width`() {
        // The classifier keeps the width from the first hand-over of a layout too.
        val h = handOff()
        assertTrue(h.offer(Request("qwerty", "en", 0f)))
        h.drain { }
        assertFalse(h.offer(Request("qwerty", "en", 108f)))
        assertTrue(h.isSettled)
    }

    @Test
    fun `the same keys in another language are a new layout`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        h.drain { }
        assertTrue(h.offer(Request("qwerty", "fr", 100f)))
        assertFalse(h.isSettled)
    }

    @Test
    fun `a second drain finds nothing left to apply`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        h.drain { }
        var calls = 0
        h.drain { calls++ }
        assertEquals(0, calls)
    }

    @Test
    fun `a layout that fails still settles, and the same layout is accepted again`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        assertFailsWith<IllegalStateException> { h.drain { error("vocabulary could not be read") } }
        assertTrue(h.isSettled, "glide must not wait forever on a failed build")
        now += GlideLayoutHandOff.RETRY_AFTER_MS
        assertTrue(h.offer(Request("qwerty", "en", 100f)), "the failed build is retried")
        h.drain { }
        assertTrue(h.isSettled)
        assertFalse(h.offer(Request("qwerty", "en", 100f)), "once it worked, a repeat is dropped again")
    }

    @Test
    fun `a request built on offer is built only when it is not a repeat`() {
        val h = handOff()
        var builds = 0
        assertTrue(h.offer("qwerty" to "en") { builds++; Request("qwerty", "en", 100f) })
        h.drain { }
        assertFalse(h.offer("qwerty" to "en") { builds++; Request("qwerty", "en", 100f) })
        assertEquals(1, builds, "a repeated layout must not be built again on the main thread")
        assertTrue(h.isSettled)
    }

    @Test
    fun `a request whose build throws on offer queues nothing`() {
        val h = handOff()
        assertFailsWith<IllegalStateException> { h.offer("qwerty" to "en") { error("popups unreadable") } }
        assertTrue(h.isSettled, "nothing was queued, so glide does not wait")
        var calls = 0
        h.drain { calls++ }
        assertEquals(0, calls)
        assertTrue(h.offer("qwerty" to "en") { Request("qwerty", "en", 100f) }, "the same layout is offered again")
    }

    @Test
    fun `a failed build is retried by the next equal offer, after later layouts`() {
        // The glide manager launches one build per accepted offer on a serial writer: a build that throws
        // leaves the next offer's build to apply what is still queued.
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        assertFailsWith<OutOfMemoryError> { h.drain { throw OutOfMemoryError("pruner") } }
        assertTrue(h.isSettled)
        now += GlideLayoutHandOff.RETRY_AFTER_MS
        assertTrue(h.offer(Request("qwerty", "en", 100f)))
        val applied = mutableListOf<String>()
        h.drain { applied.add(it.keys) }
        assertEquals(listOf("qwerty"), applied)
    }

    @Test
    fun `a failed layout is not built again on every recomposition, only after a pause`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        assertFailsWith<IllegalStateException> { h.drain { error("vocabulary could not be read") } }
        now += 100
        assertFalse(h.offer(Request("qwerty", "en", 100f)), "the next frame must not rebuild it")
        now += GlideLayoutHandOff.RETRY_AFTER_MS - 101
        assertFalse(h.offer(Request("qwerty", "en", 100f)), "nor any frame within the pause")
        assertTrue(h.isSettled, "a dropped retry leaves nothing to wait for")
        now += 1
        assertTrue(h.offer(Request("qwerty", "en", 100f)), "once the pause is over it is retried")
    }

    @Test
    fun `another layout is taken at once while a failed one is held back`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        assertFailsWith<IllegalStateException> { h.drain { error("boom") } }
        assertTrue(h.offer(Request("qwertz", "de", 100f)), "switching language must not wait for the pause")
        h.drain { }
        assertFalse(h.offer(Request("qwerty", "en", 100f)), "switching back within the pause does not rebuild")
    }

    @Test
    fun `a failure leaves later layouts queued for the next drain`() {
        val h = handOff()
        h.offer(Request("qwerty", "en", 100f))
        h.offer(Request("qwertz", "de", 100f))
        assertFailsWith<IllegalStateException> { h.drain { if (it.subtype == "en") error("boom") } }
        assertFalse(h.isSettled)
        val applied = mutableListOf<String>()
        h.drain { applied.add(it.subtype) }
        assertEquals(listOf("de"), applied)
        assertTrue(h.isSettled)
    }
}
