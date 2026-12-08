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

import dev.patrickgold.florisboard.ime.text.keyboard.TextKey

/**
 * Where and how big the keys a glide is decoded against are, as of one moment: the first key's bounds and the
 * far corner of the last one. Two equal values mean nothing a glide measures in pixels has changed — the
 * spacing of its points, the ideal path lengths the pruner caches (audit A2-04, A2-05).
 */
internal data class KeyGeometry(
    val left: Float,
    val top: Float,
    val keyWidth: Float,
    val keyHeight: Float,
    val right: Float,
    val bottom: Float,
) {
    companion object {
        /** The geometry of [keys] as they are laid out now; null for no keys. */
        fun of(keys: List<TextKey>): KeyGeometry? {
            val first = keys.firstOrNull()?.visibleBounds ?: return null
            val last = keys.last().visibleBounds
            return KeyGeometry(
                left = first.left,
                top = first.top,
                keyWidth = first.right - first.left,
                keyHeight = first.bottom - first.top,
                right = last.right,
                bottom = last.bottom,
            )
        }
    }
}

/**
 * The smallest squared distance between two points kept in a glide: a quarter of a key, so a path is kept to a
 * few points per key however fast the screen samples. 0 (keep every point) for keys not laid out yet.
 */
internal fun pointSpacingSquared(keyWidth: Float): Int {
    val spacing = (keyWidth / 4).toInt().coerceAtLeast(0)
    return spacing * spacing
}

/**
 * Whether a swipe goes through the key of [char] when it spells a word. An apostrophe or hyphen is skipped, as
 * the finger skips it: with such a key on the letters keyboard (the custom bottom row), routing `don't`
 * through it bent the path of every contraction, and `dont` or `dot` won (audit A2-08).
 */
internal fun isSwipedThrough(char: Char): Boolean = char !in SKIPPED_IN_SWIPE

private val SKIPPED_IN_SWIPE = setOf(
    '\'', '’', 'ʼ', // apostrophe, right single quote, modifier letter apostrophe
    '-', '‐', '‑', // hyphen-minus, hyphen, non-breaking hyphen
)
