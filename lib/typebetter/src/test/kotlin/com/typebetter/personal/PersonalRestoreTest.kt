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

    @Test
    fun `the counts say what a restore adds and removes`() {
        val now = PersonalRules()
            .withFix(Fix("teh", "the"))
            .withFix(Fix("recieve", "receive"))
            .withNeverChange(NeverChange("its", "it's"))
        val then = PersonalRules()
            .withFix(Fix("teh", "the"))
            .withFix(Fix("recieve", "recieved"))
            .withFix(Fix("wierd", "weird"))
        val changes = PersonalRestore.changes(now, listOf("Xylos", "Kasmyra"), then, listOf("xylos", "Niah", "Orrin"))
        assertEquals(RestoreChanges(wordsAdded = 2, wordsRemoved = 1, correctionsAdded = 2, correctionsRemoved = 2), changes)
        assertTrue(PersonalRestore.changes(now, listOf("a"), now, listOf("A")).isEmpty)
    }

    @Test
    fun `replace gives exactly the copy's lists and keeps the counters`() {
        val now = PersonalRules()
            .withFix(Fix("newfix", "new fix"))
            .recordRevert("teh", "the").first
        val copy = PersonalBackup.of(saved, listOf("Xylos", "Kasmyra", "kasmyra"), now = 1)
        val result = PersonalRestore.replace(now, listOf("xylos", "Later"), copy)
        assertEquals(saved.fixes, result.rules.fixes)
        assertEquals(listOf("Kasmyra"), result.wordsToAdd)
        assertEquals(listOf("Later"), result.wordsToRemove)
        assertEquals(now.revertCounts, result.rules.revertCounts)
        val changes = PersonalRestore.changes(now, listOf("xylos", "Later"), result.rules, listOf("xylos", "Kasmyra"))
        assertEquals(1, changes.wordsAdded)
        assertEquals(1, changes.wordsRemoved)
        assertEquals(1, changes.correctionsRemoved)
        assertEquals(3, changes.correctionsAdded)
    }

    @Test
    fun `adding back a weekly copy never takes starter entries out`() {
        // A phone with only the pack, and a copy from when the pack was off: the import of another phone's
        // backup would take the pack out, adding back this phone's own copy must not.
        val packOnly = StarterPack.apply(PersonalRules()).first
        val copy = PersonalBackup.of(PersonalRules().withFix(Fix("qwzx", "Qwzx Inc")), emptyList(), now = 1)
            .copy(starterPackVersion = StarterPack.VERSION, starterWords = emptyList())
        val asImport = PersonalImport.merge(packOnly, emptyList(), copy)
        assertTrue(asImport.removedStarterFixes.isNotEmpty(), "precondition: an import removes them")
        val additive = PersonalImport.merge(packOnly, emptyList(), copy, removeDeletedStarter = false)
        assertTrue(additive.removedStarterFixes.isEmpty())
        assertTrue(additive.rules.fixes.containsAll(packOnly.fixes))
        val changes = PersonalRestore.changes(packOnly, emptyList(), additive.rules, additive.newWords)
        assertEquals(0, changes.correctionsRemoved)
        assertEquals(1, changes.correctionsAdded)
    }

    @Test
    fun `replace from a copy without a word list replaces the rules and removes no word`() {
        val now = PersonalRules().withFix(Fix("newfix", "new fix"))
        // An old weekly copy: a saved rules file, read as a backup with no words.
        val rulesOnly = assertNotNull(PersonalCodec.decodeBackup(PersonalCodec.encodeRules(saved)))
        assertEquals(false, rulesOnly.hasWordList)
        val result = PersonalRestore.replace(now, listOf("Kasmyra", "Later"), rulesOnly)
        assertEquals(saved.fixes, result.rules.fixes)
        assertEquals(emptyList(), result.wordsToRemove)
        assertEquals(emptyList(), result.wordsToAdd)

        // A copy kept while My words could not be read (exportedAt 0): its words are added, none removed.
        val partial = PersonalBackup.of(saved, listOf("Xylos"), now = 0)
        assertEquals(false, partial.hasWordList)
        val fromPartial = PersonalRestore.replace(now, listOf("Kasmyra"), partial)
        assertEquals(listOf("Xylos"), fromPartial.wordsToAdd)
        assertEquals(emptyList(), fromPartial.wordsToRemove)

        // A full copy still removes what it does not hold.
        assertEquals(true, PersonalBackup.of(saved, listOf("Xylos"), now = 1).hasWordList)
    }
}
