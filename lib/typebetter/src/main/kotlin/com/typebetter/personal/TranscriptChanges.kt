package com.typebetter.personal

/**
 * One word a dictation fix changed ([TranscriptFixer], [HeardNameFixer]): [heard] became [written], which starts
 * at [start] in the fixed text (and at [inputStart] in the text the fixer was given). [wordBefore] is the spot the
 * fixer checked ([ContextBlocks.wordBefore] of the text in front), so the ↶ chip can block it there.
 */
data class TranscriptChange(
    val start: Int,
    val heard: String,
    val written: String,
    val wordBefore: String,
    val inputStart: Int = start,
) {
    val end: Int get() = start + written.length
}

/** A fixed transcript and what was changed in it, in order. */
data class FixedTranscript(val text: String, val changes: List<TranscriptChange> = emptyList())

object TranscriptChanges {
    /**
     * The changes [first] made, moved to where they stand after [second] ran over its output, then [second]'s
     * own. A change of [first] that [second] rewrote again is left out: its word is no longer what it wrote.
     */
    fun compose(first: List<TranscriptChange>, second: List<TranscriptChange>): List<TranscriptChange> {
        val moved = first.mapNotNull { c ->
            val end = c.start + c.written.length
            if (second.any { it.inputStart < end && it.inputStart + it.heard.length > c.start }) return@mapNotNull null
            val shift = second.filter { it.inputStart + it.heard.length <= c.start }
                .sumOf { it.written.length - it.heard.length }
            c.copy(start = c.start + shift)
        }
        return (moved + second).sortedBy { it.start }
    }

    /**
     * The fixed transcript once both passes ran: every change checked again, left to right, against the spot it
     * has in the finished text, and put back as heard where that spot is blocked ([PersonalRules.isBlockedAt]).
     * The first pass checked the word in front as it stood then; a later pass may have changed that word (`Naya teh`
     * → `Niah the`), and the ↶ chip records the word the user sees. Spots are then read from the result.
     */
    fun finish(text: String, changes: List<TranscriptChange>, blocked: (heard: String, written: String, spot: String) -> Boolean): FixedTranscript {
        var out = text
        var shift = 0
        val kept = ArrayList<TranscriptChange>(changes.size)
        for (c in changes.sortedBy { it.start }) {
            val start = c.start + shift
            if (start < 0 || start + c.written.length > out.length || !out.startsWith(c.written, start)) continue
            val spot = ContextBlocks.wordBefore(out.subSequence(0, start))
            if (blocked(c.heard, c.written, spot)) {
                out = out.substring(0, start) + c.heard + out.substring(start + c.written.length)
                shift += c.heard.length - c.written.length
            } else {
                kept += c.copy(start = start, wordBefore = spot)
            }
        }
        return FixedTranscript(out, kept)
    }

    /**
     * The spot of every change read again from the finished [text] ([ContextBlocks.wordBefore] of what stands in
     * front of it), so a block saved from the ↶ chip names the word the user sees there, even where a fix changed
     * that word too.
     */
    fun withSpotsFrom(text: String, changes: List<TranscriptChange>): List<TranscriptChange> =
        changes.map { it.copy(wordBefore = ContextBlocks.wordBefore(text.subSequence(0, it.start))) }

    /**
     * Builds the output of replacing each `(start, end, replacement)` span of [text] (sorted, not overlapping)
     * and the changes it made. The spot of each is the word in front as already written ([ContextBlocks.wordBefore]
     * of the output so far), and a change [blocked] there is not made.
     */
    internal fun replace(
        text: String,
        spans: List<Triple<Int, Int, String>>,
        blocked: (heard: String, written: String, spot: String) -> Boolean,
    ): FixedTranscript {
        if (spans.isEmpty()) return FixedTranscript(text)
        val out = StringBuilder(text.length)
        val changes = ArrayList<TranscriptChange>(spans.size)
        var cursor = 0
        for ((start, end, replacement) in spans.sortedBy { it.first }) {
            out.append(text, cursor, start)
            val heard = text.substring(start, end)
            val spot = ContextBlocks.wordBefore(out)
            if (blocked(heard, replacement, spot)) {
                out.append(heard)
            } else {
                changes += TranscriptChange(out.length, heard, replacement, spot, inputStart = start)
                out.append(replacement)
            }
            cursor = end
        }
        out.append(text, cursor, text.length)
        return FixedTranscript(out.toString(), changes)
    }
}
