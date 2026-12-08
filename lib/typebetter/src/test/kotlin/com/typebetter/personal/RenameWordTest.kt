package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A My word that is renamed takes its corrections and protections along (audit A4-06). */
class RenameWordTest {

    @Test
    fun `corrections that meant the old spelling mean the new one`() {
        val rules = PersonalRules()
            .withFix(Fix("kazmira", "Kasmyra"))
            .withFix(Fix("kasmyrra", "Kasmyra", mode = FixMode.SUGGEST, source = Source.LEARNED, addedAt = 7L))
            .withFix(Fix("teh", "the"))
        val renamed = rules.withWordRenamed("Kasmyra", "Kasmira")

        assertEquals("Kasmira", renamed.fixFor("kazmira")?.meant)
        val learned = renamed.fixFor("kasmyrra")!!
        assertEquals(Fix("kasmyrra", "Kasmira", FixMode.SUGGEST, Source.LEARNED, 7L), learned)
        assertEquals("the", renamed.fixFor("teh")?.meant, "other words' corrections are untouched")
        assertEquals(3, renamed.fixes.size)
    }

    @Test
    fun `a change of capitals alone reaches the corrections too`() {
        val rules = PersonalRules().withFix(Fix("wevemaker", "weavemaker"))
        val renamed = rules.withWordRenamed("weavemaker", "WeaveMaker")
        assertEquals("WeaveMaker", renamed.fixFor("wevemaker")?.meant)
    }

    @Test
    fun `a correction whose typo is now the word itself is dropped, not left to undo the rename`() {
        val rules = PersonalRules()
            .withFix(Fix("Kasmira", "Kasmyra"))
            .withFix(Fix("kazmira", "Kasmyra"))
        val renamed = rules.withWordRenamed("Kasmyra", "Kasmira")
        assertNull(renamed.fixFor("Kasmira"), "it would turn the new spelling back into the old one")
        assertEquals("Kasmira", renamed.fixFor("kazmira")?.meant)
    }

    @Test
    fun `a typo that differs from the new word only by capitals stays as a capitals correction`() {
        val rules = PersonalRules().withFix(Fix("kasmira", "Kasmyra"))
        assertEquals("Kasmira", rules.withWordRenamed("Kasmyra", "Kasmira").fixFor("kasmira")?.meant)
    }

    @Test
    fun `never change entries follow the word on either side`() {
        val rules = PersonalRules()
            .withNeverChange(NeverChange("Kasmyra", "Kashmir", addedAt = 3L))
            .withNeverChange(NeverChange("kasmyr", "Kasmyra"))
            .withNeverChange(NeverChange("its", "it's"))
        val renamed = rules.withWordRenamed("kasmyra", "Kasmira")

        assertTrue(renamed.isBlocked("Kasmira", "Kashmir"))
        assertTrue(renamed.isBlocked("kasmyr", "Kasmira"))
        assertTrue(renamed.isBlocked("its", "it's"))
        assertEquals(false, renamed.isBlocked("Kasmyra", "Kashmir"))
        assertEquals(3L, renamed.neverChange.first { it.blocked == "Kashmir" }.addedAt)
        assertEquals(3, renamed.neverChange.size)
    }

    @Test
    fun `a block that would name the same word twice, or twice the same pair, is dropped`() {
        val rules = PersonalRules()
            .withNeverChange(NeverChange("Kasmira", "Kasmyra"))
            .withNeverChange(NeverChange("kasmyra", "Kashmir"))
            .withNeverChange(NeverChange("kasmira", "Kashmir"))
        val renamed = rules.withWordRenamed("Kasmyra", "Kasmira")
        assertEquals(listOf(pairKey("kasmira", "kashmir")), renamed.neverChange.map { it.key })
    }

    @Test
    fun `a correction the user forbade for the new spelling is not created by the rename`() {
        val rules = PersonalRules()
            .withFix(Fix("kazmira", "Kasmyra"))
            .withNeverChange(NeverChange("kazmira", "Kasmira"))
        val renamed = rules.withWordRenamed("Kasmyra", "Kasmira")
        assertNull(renamed.fixFor("kazmira"))
        assertTrue(renamed.isBlocked("kazmira", "Kasmira"))
    }

    @Test
    fun `left as typed spots follow the word`() {
        val rules = PersonalRules()
            .withContextBlock("kasmir", "Kasmyra", "the", now = 5L)
            .withContextBlock("form", "from", "the")
        val renamed = rules.withWordRenamed("Kasmyra", "Kasmira")
        assertTrue(renamed.isBlockedAt("kasmir", "Kasmira", "the"))
        assertTrue(renamed.isBlockedAt("form", "from", "the"))
        assertEquals(2, renamed.contextBlocks.size)
    }

    @Test
    fun `nothing pointing at the word changes nothing`() {
        val rules = PersonalRules().withFix(Fix("teh", "the")).withNeverChange(NeverChange("its", "it's"))
        assertSame(rules, rules.withWordRenamed("Kasmyra", "Kasmira"))
        assertSame(rules, rules.withWordRenamed("", "Kasmira"))
        assertSame(rules, rules.withWordRenamed("the", "  "))
    }

    @Test
    fun `entries that do not name the word are never dropped, even odd ones`() {
        // A block of a word into itself can be saved by hand; a rename of another word must not clean it up.
        val rules = PersonalRules()
            .withNeverChange(NeverChange("ios", "iOS"))
            .withNeverChange(NeverChange("Kasmyra", "Kashmir"))
        val renamed = rules.withWordRenamed("Kasmyra", "Kasmira")
        assertEquals(listOf(pairKey("ios", "ios"), pairKey("kasmira", "kashmir")), renamed.neverChange.map { it.key })
        assertSame(rules, rules.withWordRenamed("Kashmyr", "Kashmir"))
    }

    @Test
    fun `counts and the starter pack record are left alone`() {
        val (counted, _) = PersonalRules(starterWords = listOf("Kasmyra"), starterPackVersion = 2)
            .withFix(Fix("kazmira", "Kasmyra"))
            .recordRevert("kazmira", "Kasmyra")
        val renamed = counted.withWordRenamed("Kasmyra", "Kasmira")
        assertEquals(counted.revertCounts, renamed.revertCounts)
        assertEquals(counted.starterWords, renamed.starterWords)
        assertEquals(2, renamed.starterPackVersion)
    }
}
