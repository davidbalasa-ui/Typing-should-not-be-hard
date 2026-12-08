package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PersonalRestoreTest {
    private val packWord = StarterPack.words.first()

    private val saved = PersonalRules()
        .withFix(Fix("xylose", "Xylos", addedAt = 5))
        .withFix(Fix("silos", "Xylos", FixMode.SUGGEST, Source.STARTER))
        .withNeverChange(NeverChange("its", "it's"))
        .withContextBlock("web", "we", "the", now = 9)
        .copy(starterPackVersion = StarterPack.VERSION, starterWords = listOf(packWord))

    @Test
    fun `the rules come back from a weekly copy as they were`() {
        val copy = PersonalBackup.of(saved, listOf("Xylos"), now = 1)
        val back = PersonalRestore.rulesFrom(copy)
        assertEquals(saved.fixes, back.fixes)
        assertEquals(saved.neverChange, back.neverChange)
        assertEquals(saved.contextBlocks, back.contextBlocks)
        assertEquals(StarterPack.VERSION, back.starterPackVersion)
        assertEquals(listOf(packWord), back.starterWords)
    }

    @Test
    fun `a copy read back from its own file gives the same rules`() {
        val text = PersonalCodec.encodeBackup(PersonalBackup.of(saved, listOf("Xylos"), now = 1))
        val back = PersonalRestore.rulesFrom(assertNotNull(PersonalCodec.decodeBackup(text)))
        assertEquals(saved.fixes, back.fixes)
        assertEquals(saved.neverChange, back.neverChange)
    }

    @Test
    fun `the starter pack does not come back over deleted starter fixes`() {
        // The pack was applied and the user deleted every starter fix but one: a fresh start would re-add them all.
        val back = PersonalRestore.rulesFrom(PersonalBackup.of(saved, emptyList(), now = 1))
        assertEquals(back, StarterPack.apply(back).first, "applying the pack after the restore must change nothing")
    }

    @Test
    fun `an old copy without the pack state but with starter entries does not bring deleted ones back`() {
        val old = PersonalBackup.of(saved, emptyList(), now = 1).copy(starterPackVersion = null, starterWords = null)
        val back = PersonalRestore.rulesFrom(old)
        assertEquals(1, back.starterPackVersion)
        val after = StarterPack.apply(back).first
        assertEquals(back.fixes.map { it.key }.toSet(), after.fixes.map { it.key }.toSet())
    }

    @Test
    fun `entries the dialogs would refuse are left out, and counters are kept`() {
        val keep = PersonalRules().recordRevert("teh", "the").first
        val copy = PersonalBackup(
            fixes = listOf(Fix("same", "same"), Fix("", "x"), Fix("a\nb", "c"), Fix("ok", "okay")),
            neverChange = listOf(NeverChange("", "x"), NeverChange("its", "it's")),
            starterWords = listOf("NotAPackWord"),
            ruleModes = mapOf("no-such-rule" to "auto"),
        )
        val back = PersonalRestore.rulesFrom(copy, keep)
        assertEquals(listOf("ok"), back.fixes.map { it.typed })
        assertEquals(listOf("its"), back.neverChange.map { it.typed })
        assertTrue(back.starterWords.isEmpty())
        assertTrue(back.ruleModes.isEmpty())
        assertEquals(keep.revertCounts, back.revertCounts)
        assertEquals(0, back.starterPackVersion)
    }
}
