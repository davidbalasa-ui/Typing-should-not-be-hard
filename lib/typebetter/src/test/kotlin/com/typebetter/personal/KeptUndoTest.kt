package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Undos add up ([PersonalRules.confirmUndo]): one spot, then everywhere; a learned fix is forgotten. */
class KeptUndoTest {
    private val day = 24L * 60 * 60 * 1000

    @Test
    fun `a kept undo blocks the correction in that spot only`() {
        val out = PersonalRules().confirmUndo("cam", "can", "the", now = 1)
        assertNull(out.stopped)
        assertTrue(out.rules.isBlockedAt("cam", "can", "The"))
        assertFalse(out.rules.isBlockedAt("cam", "can", "I"))
        assertFalse(out.rules.isBlocked("cam", "can"))
    }

    @Test
    fun `the third kept undo stops the correction everywhere and says so`() {
        var rules = PersonalRules()
        rules = rules.confirmUndo("cam", "can", "the", 1).rules
        rules = rules.confirmUndo("cam", "can", "my", 2).rules
        assertFalse(rules.isBlocked("cam", "can"))
        val third = rules.confirmUndo("Cam", "Can", "a", 3)
        val stop = assertNotNull(third.stopped)
        assertEquals(Source.LEARNED, stop.source)
        assertTrue(third.rules.isBlockedAt("cam", "can", null))
        // The counts start over, so taking the stop back does not bring it straight back.
        assertTrue(third.rules.keptUndoCounts.isEmpty())
        val back = third.rules.withoutLearnedStop("cam", "can")
        assertFalse(back.isBlocked("cam", "can"))
        assertNull(back.confirmUndo("cam", "can", "old", 4).stopped)
    }

    @Test
    fun `a correction that stands more often than it is undone is not stopped`() {
        var rules = PersonalRules().confirmUndo("ans", "and", "this", 1).rules
        // Made and left standing five times, then made and undone twice more.
        repeat(5) { rules = rules.noteCorrectionMade("ans", "and") }
        rules = rules.noteCorrectionMade("ans", "and").confirmUndo("ans", "and", "that", 2).rules
        val third = rules.noteCorrectionMade("ans", "and").confirmUndo("ans", "and", "it", 3)
        assertNull(third.stopped)
        assertEquals(5, third.rules.keptCorrectionCounts[pairKey("ans", "and")])
        // …but each spot it was undone in is still left alone.
        assertTrue(third.rules.isBlockedAt("ans", "and", "it"))
        // Once it has been undone more often than it stood, it goes.
        var later = third.rules
        var stopped: NeverChange? = null
        repeat(3) {
            val out = later.noteCorrectionMade("ans", "and").confirmUndo("ans", "and", "word$it", 4)
            later = out.rules
            stopped = stopped ?: out.stopped
        }
        assertNotNull(stopped)
    }

    @Test
    fun `corrections never undone are not counted at all`() {
        val rules = PersonalRules()
        assertSame(rules, rules.noteCorrectionMade("tbe", "the"))
    }

    @Test
    fun `old kept undos start over`() {
        var rules = PersonalRules().confirmUndo("cam", "can", "the", 1).rules
        rules = rules.confirmUndo("cam", "can", "my", 2).rules
        val late = rules.confirmUndo("cam", "can", "a", 2 + 61 * day)
        assertNull(late.stopped)
        assertEquals(1, late.rules.keptUndoCounts[pairKey("cam", "can")])
    }

    @Test
    fun `a learned correction is forgotten after two kept undos`() {
        var rules = PersonalRules()
        rules = rules.recordManualFix("tk", "to", typedIsWord = false, now = 1).first
        rules = rules.recordManualFix("tk", "to", typedIsWord = false, now = 2).first
        assertEquals(Source.LEARNED, rules.fixFor("tk")?.source)
        val first = rules.confirmUndo("tk", "to", "went", 3)
        assertNull(first.forgot)
        assertNotNull(first.rules.fixFor("tk"))
        val second = first.rules.confirmUndo("tk", "to", "back", 4)
        assertEquals("to", second.forgot?.meant)
        assertNull(second.rules.fixFor("tk"))
        assertFalse(second.rules.isBlocked("tk", "to"))
    }

    @Test
    fun `my own correction is never switched off by undos`() {
        var rules = PersonalRules().withFix(Fix("dor", "for"))
        repeat(5) { rules = rules.confirmUndo("dor", "for", "word$it", it.toLong()).also { out ->
            assertNull(out.stopped); assertNull(out.forgot)
        }.rules }
        assertNotNull(rules.fixFor("dor"))
        assertFalse(rules.isBlocked("dor", "for"))
        // Each spot is still respected.
        assertTrue(rules.isBlockedAt("dor", "for", "word0"))
    }

    @Test
    fun `a pair already on never change only gains the spot`() {
        val rules = PersonalRules().withNeverChange(NeverChange("cam", "can"))
        val out = rules.confirmUndo("cam", "can", "the", 1)
        assertNull(out.stopped)
        assertTrue(out.rules.keptUndoCounts.isEmpty())
        assertEquals(Source.USER, out.rules.neverChange.single().source)
    }

    @Test
    fun `taking a learned stop back leaves my own never change alone`() {
        val rules = PersonalRules().withNeverChange(NeverChange("cam", "can"))
        assertTrue(rules.withoutLearnedStop("cam", "can").isBlocked("cam", "can"))
    }

    @Test
    fun `the chip counts as kept at once and the third tap answers the question`() {
        var rules = PersonalRules()
        rules = StripOffers.afterChipUndo(rules, "cam", "can", "the", isMyWord = true, now = 1).first
        val (second, asked) = StripOffers.afterChipUndo(rules, "cam", "can", "my", isMyWord = true, now = 2)
        assertEquals(listOf<StripOffer>(StripOffer.StopChanging("cam", "can")), asked)
        val (third, offers) = StripOffers.afterChipUndo(second, "cam", "can", "a", isMyWord = true, now = 3)
        assertEquals(listOf<StripOffer>(StripOffer.Stopped("cam", "can")), offers)
        assertTrue(third.isBlocked("cam", "can"))
    }

    @Test
    fun `backspace alone never stops a correction, the kept word does`() {
        var rules = PersonalRules()
        // Five Backspace undos where the word was then deleted: counted, asked once, nothing blocked.
        repeat(5) { rules = StripOffers.afterUndo(rules, "cam", "can", isMyWord = true).first }
        assertFalse(rules.isBlockedAt("cam", "can", "the"))
        // Kept three times: a spot each, then everywhere.
        rules = StripOffers.afterUndoKept(rules, "cam", "can", "the", 1)
        assertTrue(rules.isBlockedAt("cam", "can", "the"))
        rules = StripOffers.afterUndoKept(rules, "cam", "can", "my", 2)
        assertFalse(rules.isBlocked("cam", "can"))
        rules = StripOffers.afterUndoKept(rules, "cam", "can", "a", 3)
        assertTrue(rules.isBlocked("cam", "can"))
    }

    @Test
    fun `rules saved before this still load`() {
        val old = """{"version":1,"fixes":[{"typed":"dor","meant":"for"}],"revertCounts":{"cam→can":2}}"""
        val rules = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString(PersonalRules.serializer(), old)
        assertTrue(rules.keptUndoCounts.isEmpty())
        assertNotNull(rules.fixFor("dor"))
    }
}
