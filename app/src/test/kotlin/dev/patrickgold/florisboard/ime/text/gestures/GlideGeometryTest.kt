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

import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.lib.FlorisLocale
import java.util.Locale
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Glide decoding measured on the keys as they are laid out, not as they were when the layout was set:
 * the point spacing (audit A2-04), the pruner's cached path lengths after a re-layout at another size
 * (A2-05), and an apostrophe key on the letters keyboard (A2-08).
 */
class GlideGeometryTest {

    private companion object {
        const val ROW_HEIGHT = 140f
        val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val SUBTYPE = Subtype.DEFAULT.copy(id = 9_204L, primaryLocale = FlorisLocale.from("en"))
    }

    /** A plain QWERTY board, its keys built once and laid out by [layOut] — as often as the test likes. */
    private class Board(val apostropheKey: Boolean = false) {
        val letters: Map<Char, TextKey> = ROWS.joinToString("").associateWith { c ->
            TextKey(TextKeyData(type = KeyType.CHARACTER, code = c.code, label = c.toString()))
        }
        val apostrophe = TextKey(TextKeyData(type = KeyType.CHARACTER, code = '\''.code, label = "'"))
        val space = TextKey(TextKeyData(type = KeyType.CHARACTER, code = KeyCode.SPACE, label = "space"))
        val keys: List<TextKey> = letters.values.toList() + listOfNotNull(apostrophe.takeIf { apostropheKey }) + space

        /** Lays the same key objects out on a keyboard [width] px wide, the way a rotation re-lays them in place. */
        fun layOut(width: Float) {
            val pitch = width / 10f
            ROWS.forEachIndexed { r, row ->
                var x = (width - row.length * pitch) / 2f
                for (c in row) {
                    place(letters.getValue(c), x, r, pitch)
                    x += pitch
                }
            }
            if (apostropheKey) place(apostrophe, pitch * 2f, ROWS.size, pitch)
            place(space, pitch * 3f, ROWS.size, pitch * 4f)
        }

        private fun place(key: TextKey, left: Float, row: Int, width: Float) {
            key.touchBounds.apply {
                this.left = left
                top = row * ROW_HEIGHT
                right = left + width
                bottom = (row + 1) * ROW_HEIGHT
            }
            key.visibleBounds.applyFrom(key.touchBounds).deflateBy(4f, 10f)
        }

        /** A finger's trace through the letter keys of [word] (apostrophes skipped), a point every [step] px. */
        fun trace(word: String, step: Float): List<GlideTypingGesture.Detector.Position> {
            val out = mutableListOf<GlideTypingGesture.Detector.Position>()
            var last: Pair<Float, Float>? = null
            for (letter in word) {
                val key = letters[letter] ?: continue
                val x = key.visibleBounds.center.x
                val y = key.visibleBounds.center.y
                val from = last
                if (from == null) {
                    out.add(GlideTypingGesture.Detector.Position(x, y))
                } else {
                    val steps = maxOf(1, (hypot(x - from.first, y - from.second) / step).toInt())
                    for (i in 1..steps) {
                        val t = i.toFloat() / steps
                        out.add(GlideTypingGesture.Detector.Position(
                            from.first + (x - from.first) * t, from.second + (y - from.second) * t,
                        ))
                    }
                }
                last = x to y
            }
            return out
        }
    }

    private class FixedVocabulary(private val freq: Map<String, Int>) : StatisticalGlideTypingClassifier.Vocabulary {
        override fun words(subtype: Subtype) = freq.keys.toList()
        override fun frequency(subtype: Subtype, word: String) = (freq[word] ?: 0) / 255.0
    }

    private fun StatisticalGlideTypingClassifier.swipe(points: List<GlideTypingGesture.Detector.Position>): List<String> {
        clear()
        points.forEach { addGesturePoint(it) }
        return getSuggestions(8, true).also { clear() }
    }

    private val vocabulary = mapOf(
        "keyboard" to 190, "key" to 220, "keys" to 205, "kept" to 200, "keyed" to 150,
        "that" to 250, "than" to 230, "this" to 248, "thought" to 215, "throughout" to 190, "through" to 225,
    )

    @Test
    fun `the point spacing is a quarter key, squared, and nothing for keys not laid out`() {
        assertEquals(0, pointSpacingSquared(0f))
        assertEquals(0, pointSpacingSquared(-3f))
        assertEquals(25 * 25, pointSpacingSquared(100f))
    }

    @Test
    fun `the geometry changes with the key size and not otherwise`() {
        val board = Board()
        board.layOut(1080f)
        val portrait = KeyGeometry.of(board.keys)
        board.layOut(1080f)
        assertEquals(portrait, KeyGeometry.of(board.keys))
        board.layOut(2160f)
        assertNotEquals(portrait, KeyGeometry.of(board.keys))
        assertEquals(null, KeyGeometry.of(emptyList()))
    }

    @Test
    fun `a slow glide on a layout set before its keys had bounds still ends where the finger lifted`() {
        val board = Board()
        val glide = StatisticalGlideTypingClassifier(FixedVocabulary(vocabulary))
        // The keyboard is composed — and the layout handed over — before it is laid out.
        glide.setLayout(board.keys, SUBTYPE)
        board.layOut(1080f)
        // A sample every pixel: thousands of points, far past the gesture's 500-point cap if all were kept.
        val points = board.trace("keyboard", step = 1f)
        assertTrue(points.size > 2_000, "the trace is long: ${points.size}")
        assertEquals("keyboard", glide.swipe(points).firstOrNull())
    }

    @Test
    fun `a word glided before a rotation is still found after it`() {
        val board = Board()
        board.layOut(1080f)
        val glide = StatisticalGlideTypingClassifier(FixedVocabulary(vocabulary))
        glide.setLayout(board.keys, SUBTYPE)
        for (word in listOf("that", "keyboard", "throughout")) {
            assertEquals(word, glide.swipe(board.trace(word, step = 12f)).firstOrNull(), "portrait $word")
        }
        // Rotated: the same key objects, twice as wide. The layout is not set again.
        board.layOut(2160f)
        for (word in listOf("that", "keyboard", "throughout")) {
            assertEquals(word, glide.swipe(board.trace(word, step = 12f)).firstOrNull(), "landscape $word")
        }
        // And back.
        board.layOut(1080f)
        for (word in listOf("that", "keyboard", "throughout")) {
            assertEquals(word, glide.swipe(board.trace(word, step = 12f)).firstOrNull(), "portrait again $word")
        }
    }

    @Test
    fun `apostrophes and hyphens are skipped by a swipe, letters are not`() {
        for (c in listOf('\'', '’', '-')) assertFalse(isSwipedThrough(c), "$c")
        for (c in listOf('a', 'z', 'é', 'й')) assertTrue(isSwipedThrough(c), "$c")
    }

    @Test
    fun `an apostrophe key on the letters keyboard does not bend the path of a contraction`() {
        val board = Board(apostropheKey = true)
        board.layOut(1080f)
        val keyMap = GlideKeyMap(board.keys, Locale.ENGLISH)
        assertTrue(keyMap.keysFor('\'').isEmpty(), "the apostrophe key is not a stop on any path")
        assertEquals(listOf(board.letters.getValue('d')), keyMap.keysFor('d'))

        val glide = StatisticalGlideTypingClassifier(FixedVocabulary(mapOf(
            "don't" to 240, "dont" to 180, "dot" to 200, "donut" to 150, "can't" to 235, "cant" to 170, "i'm" to 250,
        )))
        glide.setLayout(board.keys, SUBTYPE)
        for (word in listOf("don't", "can't")) {
            assertEquals(word, glide.swipe(board.trace(word, step = 12f)).firstOrNull(), "swiping $word")
        }
    }

    @Test
    fun `a word that starts or ends on an apostrophe or hyphen can still be glided`() {
        // Filed by its first and last letter that has a key, like its path; it used to be filed nowhere.
        for (apostropheKey in listOf(false, true)) {
            val board = Board(apostropheKey = apostropheKey)
            board.layOut(1080f)
            val glide = StatisticalGlideTypingClassifier(FixedVocabulary(mapOf(
                "'em" to 220, "'tis" to 180, "goin'" to 200, "ol'" to 190, "going" to 230, "old" to 225,
            )))
            glide.setLayout(board.keys, SUBTYPE)
            for (word in listOf("'em", "'tis", "goin'", "ol'")) {
                assertEquals(word, glide.swipe(board.trace(word, step = 12f)).firstOrNull(),
                    "swiping $word, apostrophe key $apostropheKey")
            }
        }
    }

    // ── Ordering (audit A2-06) ────────────────────────────────────────────────────────────────────────────

    @Test
    fun `two paths with the same points are equal and hash alike, whatever an earlier glide left behind`() {
        val fresh = StatisticalGlideTypingClassifier.Gesture()
        fresh.addPoint(1f, 2f)
        fresh.addPoint(3f, 4f)
        val reused = StatisticalGlideTypingClassifier.Gesture()
        repeat(7) { reused.addPoint(it * 10f, 99f) }
        reused.clear()
        reused.addPoint(1f, 2f)
        reused.addPoint(3f, 4f)
        assertEquals(fresh, reused)
        assertEquals(fresh.hashCode(), reused.hashCode())
    }

    @Test
    fun `a lifted glide keeps its own path while the next glide begins`() {
        val board = Board()
        board.layOut(1080f)
        val glide = StatisticalGlideTypingClassifier(FixedVocabulary(vocabulary))
        glide.setLayout(board.keys, SUBTYPE)
        glide.clear()
        board.trace("keyboard", step = 12f).forEach { glide.addGesturePoint(it) }
        val lifted = glide.detachGesture()
        assertTrue(glide.snapshotGesture().isEmpty, "the next glide starts on an empty path")
        // The next glide is already under way before the first one is decoded.
        board.trace("that", step = 12f).forEach { glide.addGesturePoint(it) }
        assertEquals("keyboard", glide.getSuggestions(lifted, 8).firstOrNull())
        assertEquals("that", glide.getSuggestions(glide.detachGesture(), 8).firstOrNull())
    }
}
