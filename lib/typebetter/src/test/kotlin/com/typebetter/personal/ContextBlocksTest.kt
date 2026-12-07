package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The ↶ chip after an autocorrect: the spot it reads, the block it saves, and where that block applies. */
class ContextBlocksTest {
    @Test
    fun `the spot is the word in front, or nothing after punctuation and at the start`() {
        assertEquals("The", ContextBlocks.wordBefore("I saw The "))
        assertEquals("Don’t", ContextBlocks.wordBefore("you Don’t "))
        assertEquals("", ContextBlocks.wordBefore(""))
        assertEquals("", ContextBlocks.wordBefore("Hello. "))
        assertEquals("", ContextBlocks.wordBefore("Hi,  "))
        assertEquals("", ContextBlocks.wordBefore("line\n"))
        assertEquals("", ContextBlocks.wordBefore("("))
        assertEquals("two", ContextBlocks.wordBefore("one two  "))
    }

    @Test
    fun `a chip undo blocks the correction after that word only`() {
        val (rules, _) = StripOffers.afterChipUndo(PersonalRules(), "cam", "can", wordBefore = "web", isMyWord = false)
        assertTrue(rules.isBlockedAt("cam", "can", "web"))
        assertTrue(rules.isBlockedAt("Cam", "Can", "Web"))
        assertFalse(rules.isBlockedAt("cam", "can", "I"))
        assertFalse(rules.isBlockedAt("cam", "can", ""))
        assertFalse(rules.isBlockedAt("cam", "can", null))
        // Not a Never change: the correction still happens everywhere else.
        assertFalse(rules.isBlocked("cam", "can"))
        // …and the undo is counted like a Backspace undo, so the second one still asks "Stop changing?".
        assertEquals(1, rules.revertCounts[pairKey("cam", "can")])
    }

    @Test
    fun `the second chip undo of a pair asks to stop it everywhere`() {
        val (once, _) = StripOffers.afterChipUndo(PersonalRules(), "cam", "can", "web", isMyWord = false)
        val (twice, offers) = StripOffers.afterChipUndo(once, "cam", "can", "the", isMyWord = false)
        assertEquals(StripOffer.StopChanging("cam", "can"), offers.first())
        assertEquals(2, twice.contextBlocks.size)
    }

    @Test
    fun `a Never change still blocks everywhere through isBlockedAt`() {
        val rules = PersonalRules().withNeverChange(NeverChange("its", "it's"))
        assertTrue(rules.isBlockedAt("its", "it's", "the"))
        assertTrue(rules.isBlockedAt("its", "it's", null))
    }

    @Test
    fun `the same spot twice is one entry, and the list keeps the newest`() {
        var rules = PersonalRules().withContextBlock("cam", "can", "web").withContextBlock("cam", "can", "Web")
        assertEquals(1, rules.contextBlocks.size)
        for (i in 0 until PersonalRules.MAX_CONTEXT_BLOCKS + 5) rules = rules.withContextBlock("w$i", "x$i", "y")
        assertEquals(PersonalRules.MAX_CONTEXT_BLOCKS, rules.contextBlocks.size)
        assertEquals("w${PersonalRules.MAX_CONTEXT_BLOCKS + 4}", rules.contextBlocks.last().typed)
        assertFalse(rules.isBlockedAt("cam", "can", "web"))
    }

    @Test
    fun `a block can be removed again`() {
        val rules = PersonalRules().withContextBlock("cam", "can", "web")
        assertFalse(rules.withoutContextBlock(rules.contextBlocks.single()).isBlockedAt("cam", "can", "web"))
    }

    @Test
    fun `nothing is blocked for an empty or unchanged pair`() {
        assertTrue(PersonalRules().withContextBlock("", "can", "web").contextBlocks.isEmpty())
        assertTrue(PersonalRules().withContextBlock("Can", "can", "web").contextBlocks.isEmpty())
    }

    @Test
    fun `typing rules keep the word in the blocked spot and correct it elsewhere`() {
        val rules = PersonalRules().withContextBlock("cam", "can", "web")
        val typing = TypingRules(rules, emptyList())
        fun auto(before: String?) = typing.apply("cam", listOf("can", "came"), { it }, { it == "can" }, wordBefore = before)
            .firstOrNull { it.autoCommit }?.text
        assertNull(auto("web"))
        assertEquals("can", auto("I"))
        assertEquals("can", auto(null))
    }

    @Test
    fun `a My correction taken back in one spot still fixes everywhere else`() {
        val rules = PersonalRules().withFix(Fix("Naya", "Niah")).withContextBlock("Naya", "Niah", "grace")
        val typing = TypingRules(rules, emptyList())
        assertNull(typing.autoFixFor("Naya", wordBefore = "grace"))
        assertEquals("Niah", typing.autoFixFor("Naya", wordBefore = "hi"))
        // The fix is not removed by the block, and a later fix keeps the block.
        val again = rules.withFix(Fix("Naya", "Niah"))
        assertNotNull(again.fixFor("Naya"))
        assertTrue(again.isBlockedAt("Naya", "Niah", "grace"))
    }

    @Test
    fun `old rules files without blocks still load, and blocks survive a save`() {
        val old = PersonalCodec.decodeRules("""{"version":1,"fixes":[{"typed":"teh","meant":"the"}]}""")
        assertNotNull(old)
        assertTrue(old.contextBlocks.isEmpty())
        val saved = PersonalCodec.encodeRules(old.withContextBlock("teh", "the", "of", now = 5))
        val back = PersonalCodec.decodeRules(saved)
        assertNotNull(back)
        assertTrue(back.isBlockedAt("teh", "the", "of"))
    }

    @Test
    fun `export and import carry the blocks, adding only`() {
        val rules = PersonalRules().withFix(Fix("teh", "the")).withContextBlock("cam", "can", "web", now = 3)
        val file = PersonalCodec.encodeBackup(PersonalBackup.of(rules, emptyList(), now = 1))
        val backup = PersonalCodec.decodeBackup(file)
        assertNotNull(backup)
        val mine = PersonalRules().withContextBlock("cam", "can", "web", now = 9)
        val merged = PersonalImport.merge(mine, emptyList(), backup).rules
        assertEquals(1, merged.contextBlocks.size)
        assertEquals(9, merged.contextBlocks.single().addedAt)
        val fresh = PersonalImport.merge(PersonalRules(), emptyList(), backup).rules
        assertTrue(fresh.isBlockedAt("cam", "can", "web"))
    }

    @Test
    fun `the chip is about the corrected word standing in the text`() {
        assertEquals("can", StripOffer.Undo("cam", "can", "web").word)
    }
}

class ContextBlocksReviewTest {
    @Test
    fun `the word in front is kept as written for the list, and matched ignoring case`() {
        val rules = PersonalRules().withContextBlock("cam", "can", "Web")
        assertEquals("Web", rules.contextBlocks.single().afterShown)
        assertTrue(rules.isBlockedAt("cam", "can", "WEB"))
    }

    @Test
    fun `a backup holding only spots is read, counted and added`() {
        val rules = PersonalRules().withContextBlock("cam", "can", "web", now = 3)
        val backup = PersonalCodec.decodeBackup(PersonalCodec.encodeBackup(PersonalBackup.of(rules, emptyList(), now = 1)))
        assertNotNull(backup)
        val result = PersonalImport.merge(PersonalRules(), emptyList(), backup)
        assertEquals(1, result.addedSpots)
        assertEquals(0, PersonalImport.merge(rules, emptyList(), backup).addedSpots)
        // A rules file (not an export) with only spots is read too.
        assertNotNull(PersonalCodec.decodeBackup(PersonalCodec.encodeRules(rules)))
    }

    @Test
    fun `an import at the cap keeps the newest entries, not the file's old ones`() {
        var mine = PersonalRules()
        for (i in 0 until PersonalRules.MAX_CONTEXT_BLOCKS) mine = mine.withContextBlock("m$i", "n$i", "x", now = 1_000L + i)
        var old = PersonalRules()
        for (i in 0 until 10) old = old.withContextBlock("o$i", "p$i", "x", now = 5L)
        val result = PersonalImport.merge(mine, emptyList(), PersonalBackup.of(old, emptyList(), now = 1))
        val merged = result.rules
        assertEquals(0, result.addedSpots) // none was kept, so none is promised
        assertEquals(PersonalRules.MAX_CONTEXT_BLOCKS, merged.contextBlocks.size)
        assertTrue(merged.contextBlocks.none { it.typed.startsWith("o") })
    }

    @Test
    fun `spot keys are not saved in the file`() {
        val text = PersonalCodec.encodeRules(PersonalRules().withContextBlock("cam", "can", "web"))
        assertFalse(text.contains("spotKeys"))
    }
}
