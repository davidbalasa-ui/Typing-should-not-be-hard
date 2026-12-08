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
     * Builds the output of replacing each `(start, end, replacement)` span of [text] (sorted, not overlapping)
     * and the changes it made. [spotOf] gives the spot for a change at an input offset.
     */
    internal fun replace(
        text: String,
        spans: List<Triple<Int, Int, String>>,
        spotOf: (Int) -> String,
    ): FixedTranscript {
        if (spans.isEmpty()) return FixedTranscript(text)
        val out = StringBuilder(text.length)
        val changes = ArrayList<TranscriptChange>(spans.size)
        var cursor = 0
        for ((start, end, replacement) in spans.sortedBy { it.first }) {
            out.append(text, cursor, start)
            changes += TranscriptChange(out.length, text.substring(start, end), replacement, spotOf(start), inputStart = start)
            out.append(replacement)
            cursor = end
        }
        out.append(text, cursor, text.length)
        return FixedTranscript(out.toString(), changes)
    }
}
