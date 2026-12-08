package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stage 2 of the ↶ chip: dictation fixes say what they changed, and honour spots taken back. */
class DictationUndoTest {
    private val freq = mapOf("i" to 255, "met" to 200, "and" to 255, "her" to 250, "sister" to 200, "with" to 255, "grace" to 200)
    private fun frequencyOf(w: String): Int? = freq[w.lowercase()]

    @Test
    fun `My corrections in a transcript say what changed, where, and after which word`() {
        val rules = PersonalRules().withFix(Fix("fey wild", "Feywild")).withFix(Fix("teh", "the"))
        val fixed = TranscriptFixer(rules).applyTracked("into teh fey wild now")
        assertEquals("into the Feywild now", fixed.text)
        assertEquals(
            // The spot is the word in front as written: "the", not the "teh" that was heard.
            listOf(TranscriptChange(5, "teh", "the", "into"), TranscriptChange(9, "fey wild", "Feywild", "the", inputStart = 9)),
            fixed.changes,
        )
        for (c in fixed.changes) assertEquals(c.written, fixed.text.substring(c.start, c.end))
    }

    @Test
    fun `a My correction taken back after a word is left alone there in dictation, kept elsewhere`() {
        val rules = PersonalRules().withFix(Fix("teh", "the")).withContextBlock("teh", "the", "into")
        assertEquals("into teh box, the end", TranscriptFixer(rules).apply("into teh box, teh end"))
    }

    @Test
    fun `heard-name fixes say what changed and honour spots`() {
        val fixer = HeardNameFixer(listOf("Niah"))
        val fixed = fixer.applyTracked("I met Naya's sister", ::frequencyOf)
        assertEquals("I met Niah's sister", fixed.text)
        assertEquals(listOf(TranscriptChange(6, "Naya", "Niah", "met")), fixed.changes)
        val blocked = HeardNameFixer(listOf("Niah"), PersonalRules().withContextBlock("Naya", "Niah", "met"))
        assertEquals("I met Naya's sister", blocked.apply("I met Naya's sister", ::frequencyOf))
        assertEquals("Grace and Niah", blocked.apply("Grace and Naya", ::frequencyOf))
    }

    @Test
    fun `changes of the first pass move with the second, and one rewritten again is dropped`() {
        // "teh" → "the" (first pass), then "Naya" → "Niah" (second pass) in front of it shifts nothing here
        // (same length); a longer second-pass word in front moves the first change.
        val first = listOf(TranscriptChange(10, "teh", "the", "with"))
        val second = listOf(TranscriptChange(0, "Zephania", "Zephaniah", "", inputStart = 0))
        val moved = TranscriptChanges.compose(first, second)
        assertEquals(listOf(0, 11), moved.map { it.start })
        val rewritten = TranscriptChanges.compose(first, listOf(TranscriptChange(10, "the", "The", "with", inputStart = 10)))
        assertEquals(listOf("the"), rewritten.map { it.heard })
    }

    @Test
    fun `no change, no record`() {
        assertTrue(TranscriptFixer(PersonalRules().withFix(Fix("teh", "the"))).applyTracked("all fine").changes.isEmpty())
    }

    @Test
    fun `a spot taken back after a fixed word is found in the next dictation`() {
        val rules = PersonalRules().withFix(Fix("fey wild", "Feywild")).withFix(Fix("teh", "the"))
            .withContextBlock("fey wild", "Feywild", "the")
        assertEquals("into the fey wild now", TranscriptFixer(rules).apply("into teh fey wild now"))
    }

    @Test
    fun `spots are read again from the finished text`() {
        val changes = TranscriptChanges.withSpotsFrom("Niah the", listOf(TranscriptChange(5, "teh", "the", "Naya")))
        assertEquals("Niah", changes.single().wordBefore)
    }
}

class DictationUndoTwoPassTest {
    private fun frequencyOf(w: String): Int? = mapOf("the" to 255)[w.lowercase()]

    @Test
    fun `a spot recorded after a name the second pass fixed is honoured`() {
        val rules = PersonalRules().withFix(Fix("teh", "the")).withContextBlock("teh", "the", "Niah")
        val first = TranscriptFixer(rules).applyTracked("Naya teh")
        assertEquals("Naya the", first.text)
        val second = HeardNameFixer(listOf("Niah"), rules).applyTracked(first.text, ::frequencyOf)
        val done = TranscriptChanges.finish(second.text, TranscriptChanges.compose(first.changes, second.changes)) { h, w, spot ->
            rules.isBlockedAt(h, w, spot)
        }
        assertEquals("Niah teh", done.text)
        assertEquals(listOf(TranscriptChange(0, "Naya", "Niah", "")), done.changes)
    }
}
