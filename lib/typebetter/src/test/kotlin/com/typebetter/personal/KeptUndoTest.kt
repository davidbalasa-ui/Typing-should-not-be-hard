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

    /** The correction is made, taken back and the word kept: what the keyboard records, in its order. */
    private fun PersonalRules.madeAndUndoKept(typed: String, corrected: String, spot: String, now: Long): ConfirmedUndo =
        noteCorrectionMade(typed, corrected, now).recordRevert(typed, corrected).first.confirmUndo(typed, corrected, spot, now)

    @Test
    fun `a correction that stands more often than it is undone is not stopped`() {
        var rules = PersonalRules().madeAndUndoKept("ans", "and", "this", 1).rules
        // Made and left standing five times, then made and undone twice more.
        repeat(5) { rules = rules.noteCorrectionMade("ans", "and", 2) }
        rules = rules.madeAndUndoKept("ans", "and", "that", 2).rules
        val third = rules.madeAndUndoKept("ans", "and", "it", 3)
        assertNull(third.stopped)
        assertEquals(5, third.rules.keptCorrectionCounts[pairKey("ans", "and")])
        // …but each spot it was undone in is still left alone.
        assertTrue(third.rules.isBlockedAt("ans", "and", "it"))
        // Once it has been undone more often than it stood, it goes.
        var later = third.rules
        var stopped: NeverChange? = null
        repeat(3) {
            val out = later.madeAndUndoKept("ans", "and", "word$it", 4)
            later = out.rules
            stopped = stopped ?: out.stopped
        }
        assertNotNull(stopped)
    }

    @Test
    fun `a correction undone and then deleted did not stand either`() {
        var rules = PersonalRules().madeAndUndoKept("ans", "and", "this", 1).rules
        rules = rules.madeAndUndoKept("ans", "and", "that", 2).rules
        // Three times: corrected, Backspace, and the word deleted (never kept).
        repeat(3) { rules = rules.noteCorrectionMade("ans", "and", 3).recordRevert("ans", "and").first }
        assertEquals(0, rules.keptCorrectionCounts[pairKey("ans", "and")])
        assertNotNull(rules.madeAndUndoKept("ans", "and", "it", 4).stopped)
    }

    @Test
    fun `a learned correction that mostly stands is not forgotten`() {
        var rules = PersonalRules()
        repeat(2) { rules = rules.recordManualFix("tk", "to", typedIsWord = false, now = 1).first }
        rules = rules.madeAndUndoKept("tk", "to", "a", 2).rules
        repeat(6) { rules = rules.noteCorrectionMade("tk", "to", 3) }
        val second = rules.madeAndUndoKept("tk", "to", "b", 4)
        assertNull(second.forgot)
        assertNotNull(second.rules.fixFor("tk"))
    }

    @Test
    fun `a correction learned again after being forgotten starts clean`() {
        var rules = PersonalRules()
        repeat(2) { rules = rules.recordManualFix("tk", "to", typedIsWord = false, now = 1).first }
        rules = rules.confirmUndo("tk", "to", "a", 2).rules.confirmUndo("tk", "to", "b", 3).rules
        assertNull(rules.fixFor("tk"))
        assertTrue(rules.keptUndoCounts.isEmpty())
        repeat(2) { rules = rules.recordManualFix("tk", "to", typedIsWord = false, now = 4).first }
        val once = rules.confirmUndo("tk", "to", "c", 5)
        assertNull(once.stopped); assertNull(once.forgot)
        assertNotNull(once.rules.fixFor("tk"))
    }

    @Test
    fun `a starter correction can be stopped, an imported one cannot`() {
        var starter = PersonalRules().withFix(Fix("teh", "the", source = Source.STARTER))
        var imported = PersonalRules().withFix(Fix("teh", "the", source = Source.IMPORTED))
        var stopped = false
        repeat(3) {
            starter = starter.confirmUndo("teh", "the", "w$it", it.toLong()).also { out -> stopped = stopped || out.stopped != null }.rules
            imported = imported.confirmUndo("teh", "the", "w$it", it.toLong()).rules
        }
        assertTrue(stopped)
        assertNull(starter.fixFor("teh"))
        assertNotNull(imported.fixFor("teh"))
        // Taking the stop back brings the starter correction back, as it was.
        val back = starter.withoutLearnedStop("teh", "the")
        assertEquals(Source.STARTER, back.fixFor("teh")?.source)
        assertFalse(back.isBlocked("teh", "the"))
        // …unless the word was given another meaning in between.
        val moved = starter.withFix(Fix("teh", "tea")).withoutLearnedStop("teh", "the")
        assertEquals("tea", moved.fixFor("teh")?.meant)
    }

    @Test
    fun `switching the starter pack off keeps a stopped pack correction away`() {
        var rules = PersonalRules().withFix(Fix("teh", "the", source = Source.STARTER))
        repeat(3) { rules = rules.confirmUndo("teh", "the", "w$it", it.toLong()).rules }
        val off = StarterPack.remove(rules).first
        assertNull(off.withoutLearnedStop("teh", "the").fixFor("teh"))
    }

    @Test
    fun `a stop with its switched-off correction survives saving`() {
        var rules = PersonalRules().withFix(Fix("teh", "the", source = Source.STARTER))
        repeat(3) { rules = rules.confirmUndo("teh", "the", "w$it", it.toLong()).rules }
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val loaded = json.decodeFromString(PersonalRules.serializer(), json.encodeToString(PersonalRules.serializer(), rules))
        assertEquals("the", loaded.withoutLearnedStop("teh", "the").fixFor("teh")?.meant)
    }

    @Test
    fun `my own never change clears the counts`() {
        var rules = PersonalRules().confirmUndo("cam", "can", "a", 1).rules.confirmUndo("cam", "can", "b", 2).rules
        rules = rules.withNeverChange(NeverChange("cam", "can")).withoutNeverChange("cam", "can")
        assertNull(rules.confirmUndo("cam", "can", "c", 3).stopped)
    }

    @Test
    fun `forgetting a learned correction from the chip does not also ask`() {
        var rules = PersonalRules()
        repeat(2) { rules = rules.recordManualFix("tk", "to", typedIsWord = false, now = 1).first }
        rules = StripOffers.afterChipUndo(rules, "tk", "to", "a", isMyWord = true, now = 2).first
        val (after, offers) = StripOffers.afterChipUndo(rules, "tk", "to", "b", isMyWord = true, now = 3)
        assertNull(after.fixFor("tk"))
        assertTrue(offers.none { it is StripOffer.StopChanging })
    }

    @Test
    fun `corrections never undone are not counted at all`() {
        val rules = PersonalRules()
        assertSame(rules, rules.noteCorrectionMade("tbe", "the"))
        // …nor for a pair whose last kept undo is too old to matter, or at the cap.
        val old = PersonalRules().confirmUndo("cam", "can", "the", 1).rules
        assertSame(old, old.noteCorrectionMade("cam", "can", 1 + 61 * day))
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

    @Test
    fun `a capital taken back and kept twice leaves the word as typed`() {
        val (once, none) = PersonalRules().confirmCapitalKept("david", "David", now = 1_000L)
        assertNull(none)
        assertFalse(once.isBlocked("david", "David"))
        val (twice, stop) = once.confirmCapitalKept("david", "David", now = 2_000L)
        assertEquals(NeverChange("david", "David", Source.LEARNED, 2_000L), stop)
        assertTrue(twice.isBlocked("david", "David"))
        // Listed and removable like any learned stop.
        assertFalse(twice.withoutLearnedStop("david", "David").isBlocked("david", "David"))
        // Already decided: nothing more is counted.
        assertSame(twice, twice.confirmCapitalKept("david", "David", now = 3_000L).first)
    }

    @Test
    fun `a capital kept long ago does not add up, and only a change of case counts`() {
        val (once, _) = PersonalRules().confirmCapitalKept("david", "David", now = 0L)
        val late = PersonalRules.KEPT_UNDO_FORGET_AFTER_MS + 1
        val (again, stop) = once.confirmCapitalKept("david", "David", now = late)
        assertNull(stop)
        assertFalse(again.isBlocked("david", "David"))
        val rules = PersonalRules()
        assertSame(rules, rules.confirmCapitalKept("david", "Davit").first)
        assertSame(rules, rules.confirmCapitalKept("David", "David").first)
    }

    @Test
    fun `a learned real-word fix is changed every time once the user says so`() {
        var rules = PersonalRules()
        var learned: Fix? = null
        repeat(ManualFixes.LEARN_AFTER) {
            val (next, fix) = rules.recordManualFix("fox", "fix", typedIsWord = true, now = 1_000L)
            rules = next
            learned = fix
        }
        val fix = learned!!
        assertEquals(FixMode.SUGGEST, fix.mode)
        // The question, and next to it the way to take the learned correction back.
        assertEquals(listOf(StripOffer.AlwaysChange("fox", "fix"), StripOffer.Learned("fox", "fix")), StripOffers.afterLearned(fix))
        assertEquals(listOf<StripOffer>(StripOffer.Learned("fox", "fix")), StripOffers.afterLearned(fix, autoCorrect = false))
        val always = rules.withLearnedFixAlways("fox", "fix")
        assertEquals(FixMode.AUTO, always.fixFor("fox")?.mode)
        assertEquals(Source.LEARNED, always.fixFor("fox")?.source)
        // The answer taken back: offered only again, still learned.
        assertEquals(FixMode.SUGGEST, always.withLearnedFixOffered("fox", "fix").fixFor("fox")?.mode)
        assertSame(rules, rules.withLearnedFixOffered("fox", "fix"))
        // Not another meaning, not the user's own fix, not twice.
        assertSame(rules, rules.withLearnedFixAlways("fox", "fax"))
        assertSame(always, always.withLearnedFixAlways("fox", "fix"))
        val own = PersonalRules().withFix(Fix("fox", "fix", FixMode.SUGGEST, Source.USER))
        assertSame(own, own.withLearnedFixAlways("fox", "fix"))
        // A slip that is no word is learned outright: no question.
        assertEquals(listOf<StripOffer>(StripOffer.Learned("teh", "the")), StripOffers.afterLearned(Fix("teh", "the", FixMode.AUTO, Source.LEARNED)))
    }

    @Test
    fun `a kept capital never removes the user's own correction, and a starter one comes back with the stop`() {
        val own = PersonalRules().withFix(Fix("french", "French", FixMode.AUTO, Source.USER))
        val (a, _) = own.confirmCapitalKept("french", "French", now = 1L)
        val (b, stop) = a.confirmCapitalKept("french", "French", now = 2L)
        assertNull(stop)
        assertSame(own, b)
        val pack = PersonalRules().withFix(Fix("french", "French", FixMode.AUTO, Source.STARTER))
        val (c, _) = pack.confirmCapitalKept("french", "French", now = 1L)
        val (d, stopped) = c.confirmCapitalKept("french", "French", now = 2L)
        assertNotNull(stopped)
        assertNull(d.fixFor("french"))
        assertEquals("French", d.withoutLearnedStop("french", "French").fixFor("french")?.meant)
    }
}
