package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ManualFixesTest {

    @Test
    fun `slips are learnable pairs`() {
        for ((typed, fixed) in listOf(
            "nof" to "not", "teh" to "the", "tbe" to "the", "wiht" to "with", "contine" to "continue",
            "becuase" to "because", "tk" to "to", "Xyloz" to "Xylos", "dont" to "don't", "fox" to "fix",
        )) assertTrue(ManualFixes.isLearnablePair(typed, fixed), "$typed -> $fixed")
    }

    @Test
    fun `rewrites, completions and case changes are not learned`() {
        for ((typed, fixed) in listOf(
            "cat" to "dog", // a change of mind
            "trav" to "travel", "hel" to "help", // finishing a word
            "the" to "The", "ok" to "OK", // only the case
            "abc" to "xyz", "form" to "from the", // a phrase is not a slip
            "a" to "I", // too short
            "hello" to "goodbye", "1234" to "1235",
            "cats" to "cat", "they" to "the", // cutting an ending off is a choice
        )) assertFalse(ManualFixes.isLearnablePair(typed, fixed), "$typed -> $fixed must not be learned")
    }

    @Test
    fun `the same hand fix twice becomes a learned My correction`() {
        val (once, none) = PersonalRules().recordManualFix("nof", "not", typedIsWord = false, now = 5)
        assertNull(none, "once is not enough")
        assertNull(once.fixFor("nof"))
        val (twice, learned) = once.recordManualFix("nof", "not", typedIsWord = false, now = 9)
        assertNotNull(learned)
        assertEquals(Fix("nof", "not", FixMode.AUTO, Source.LEARNED, 9), twice.fixFor("nof"))
        assertTrue(twice.manualFixCounts.isEmpty(), "the counter goes once the fix is learned")
    }

    @Test
    fun `a real word typed by mistake is only offered, never swapped`() {
        var rules = PersonalRules()
        repeat(2) { rules = rules.recordManualFix("fox", "fix", typedIsWord = true).first }
        assertEquals(FixMode.SUGGEST, rules.fixFor("fox")?.mode)
    }

    @Test
    fun `two different fixes of one typo learn nothing until one wins twice`() {
        var rules = PersonalRules()
        rules = rules.recordManualFix("nof", "not", false).first
        rules = rules.recordManualFix("nof", "nod", false).first
        assertNull(rules.fixFor("nof"))
        val (after, learned) = rules.recordManualFix("nof", "nod", false)
        assertEquals("nod", learned?.meant)
        assertTrue(after.manualFixCounts.keys.none { it.startsWith("nof→") }, "the losing count goes too")
    }

    @Test
    fun `the user's own fix and a Never change are never overruled`() {
        val own = PersonalRules().withFix(Fix("nof", "now"))
        assertEquals(own, own.recordManualFix("nof", "not", false).first.recordManualFix("nof", "not", false).first)
        val blocked = PersonalRules().withNeverChange(NeverChange("nof", "not"))
        val after = blocked.recordManualFix("nof", "not", false).first.recordManualFix("nof", "not", false)
        assertNull(after.second)
        assertNull(after.first.fixFor("nof"))
    }

    @Test
    fun `rules saved before this change still load, and the counter survives a round trip`() {
        val old = """{"version":1,"fixes":[{"typed":"dor","meant":"for"}],"revertCounts":{}}"""
        val loaded = PersonalCodec.decodeRules(old)!!
        assertTrue(loaded.manualFixCounts.isEmpty())
        val counted = loaded.recordManualFix("nof", "not", false).first
        val back = PersonalCodec.decodeRules(PersonalCodec.encodeRules(counted))!!
        assertEquals(1, back.manualFixCounts["nof→not"])
    }

    @Test
    fun `two hand fixes a month apart are chance, not a habit`() {
        val day = 24L * 60 * 60 * 1000
        val first = PersonalRules().recordManualFix("nof", "not", false, now = 0).first
        val (late, learned) = first.recordManualFix("nof", "not", false, now = 31 * day)
        assertNull(learned, "the first count was forgotten")
        assertEquals(1, late.manualFixCounts["nof→not"])
        val (soon, learnedNow) = late.recordManualFix("nof", "not", false, now = 32 * day)
        assertNotNull(learnedNow)
        assertTrue(soon.manualFixSeen.isEmpty())
    }

    @Test
    fun `the Learned chip is about the word in the editor`() {
        assertEquals("not", StripOffer.Learned("nof", "not").word)
    }

    @Test
    fun `a dictated word fixed into one that sounds the same is a fix`() {
        // Too far apart by letters, the same word by ear.
        assertFalse(ManualFixes.isLearnablePair("Naya", "Niah"))
        assertTrue(ManualFixes.isHeardPair("Naya", "Niah"))
        assertTrue(ManualFixes.isHeardPair("Zephania", "Zephaniah"))
        assertTrue(ManualFixes.isHeardPair("Strad", "Strahd"))
        // Not a rewrite, a phrase, a scrap or the same word.
        assertFalse(ManualFixes.isHeardPair("Naya", "Peter"))
        assertFalse(ManualFixes.isHeardPair("fey wild", "Feywild"))
        assertFalse(ManualFixes.isHeardPair("no", "know"))
        assertFalse(ManualFixes.isHeardPair("Niah", "niah"))
    }

    @Test
    fun `a heard pair is only learned for a word a dictation wrote`() {
        var typed = PersonalRules()
        var dictated = PersonalRules()
        var learned: Fix? = null
        repeat(2) {
            typed = typed.recordManualFix("Naya", "Niah", typedIsWord = false, now = 1).first
            val (rules, fix) = dictated.recordManualFix("Naya", "Niah", typedIsWord = false, now = 1, heard = true)
            dictated = rules
            learned = fix ?: learned
        }
        assertNull(typed.fixFor("Naya"))
        assertEquals("Niah", learned?.meant)
        assertEquals(Source.LEARNED, dictated.fixFor("naya")?.source)
        // The next dictation is fixed, and so is another spelling of the same sound.
        assertEquals("I saw Niah today", TranscriptFixer(dictated).apply("I saw Naya today"))
        assertEquals("Ask Niah now", HeardNameFixer(emptyList(), dictated).apply("Ask Nyah now") { null })
    }

    @Test
    fun `a real word misheard is learned as an offer, never swapped in a dictation`() {
        var rules = PersonalRules()
        repeat(2) { rules = rules.recordManualFix("silos", "Xylos", typedIsWord = true, now = 1, heard = true).first }
        assertEquals(FixMode.SUGGEST, rules.fixFor("silos")?.mode)
        assertEquals("the silos are full", TranscriptFixer(rules).apply("the silos are full"))
    }

    @Test
    fun `a name a correction wrote, changed back by hand, is not learned against it`() {
        var rules = PersonalRules().withFix(Fix("Naya", "Niah"))
        repeat(3) { rules = rules.recordManualFix("Niah", "Nia", typedIsWord = false, now = 1, heard = true).first }
        assertNull(rules.fixFor("Niah"))
        assertEquals("Niah", rules.fixFor("Naya")?.meant)
    }
}
