package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Audit A1-05 (F18 and its mirror image): when Space may put the capitals of a My word on the same word typed in
 * lower case. The bundled English dictionary lists names in lower case (rory, claude, github) and does not list
 * many of the starter pack's game terms (smithy, cinders), so "is it a dictionary word" alone was wrong both ways.
 */
class MyWordCapitalTest {
    /** The English dictionary as the audit found it: names in lower case, the game terms absent. */
    private val dictionary = setOf(
        "rory", "claude", "github", "spotify", "weave", "blender", "dictate", "grog", "pc", "dm", "npc",
        "it", "us", "am", "who", "pr", "hp", "cr", "ac", "eben", "tim", "amy",
    )

    private fun TypingRules.autoFor(typed: String): String? =
        apply(typed, emptyList<String>(), { it }, { false }, isCommonWord = { it in dictionary })
            .singleOrNull { it.autoCommit }?.text

    private fun TypingRules.offers(typed: String): List<String> =
        apply(typed, emptyList<String>(), { it }, { false }, isCommonWord = { it in dictionary }).map { it.text }

    /** My words as the starter pack leaves them on a phone: added by the pack, and recorded as the pack's. */
    private fun packRules(): TypingRules {
        val (rules, added) = StarterPack.apply(PersonalRules())
        return TypingRules(StarterPack.recordWordsAdded(rules, added), added)
    }

    @Test
    fun `the starter pack's everyday words stay as typed but are still offered with the capital`() {
        val rules = packRules()
        val f18 = listOf(
            "smithy", "cinders", "sigil", "affixes", "halfling", "caltrop", "hatchling", "holdfast", "creel",
            "cookfire", "cookhouse", "guardhouse", "vesper", "counterspell", "treant", "stirge", "owlbear", "residuum",
        )
        for (word in f18) {
            assertNull(rules.autoFor(word), "$word must not be capitalised in every chat")
            assertEquals(word.replaceFirstChar { it.uppercase() }, rules.offers(word).first(), "$word is offered")
        }
        for (word in listOf("blender", "dictate", "playwright", "grog", "mythic")) {
            assertNull(rules.autoFor(word), "$word is an everyday word")
        }
    }

    @Test
    fun `the starter pack's names are put right even where the dictionary knows them in lower case`() {
        val rules = packRules()
        assertEquals("Rory", rules.autoFor("rory"))
        assertEquals("Claude", rules.autoFor("claude"))
        assertEquals("GitHub", rules.autoFor("github"))
        assertEquals("Spotify", rules.autoFor("spotify"))
        assertEquals("PC", rules.autoFor("pc"))
        assertEquals("DM", rules.autoFor("dm"))
        assertEquals("NPC", rules.autoFor("npc"))
        // Names no dictionary knows, as before.
        assertEquals("Xylos", rules.autoFor("xylos"))
        assertEquals("Feywild", rules.autoFor("feywild"))
    }

    @Test
    fun `every everyday word is one of the pack's own words`() {
        val packKeys = StarterPack.words.map { keyOf(it) }.toSet()
        for (key in StarterPack.everydayWords) assertTrue(key in packKeys, "$key is not in the pack")
    }

    @Test
    fun `a pack word the user added again themselves is theirs, capital and all`() {
        // Deleted from My words and added back by hand: no longer recorded as the pack's ([StarterPack.forgetWords]).
        val (applied, added) = StarterPack.apply(PersonalRules())
        val rules = StarterPack.forgetWords(StarterPack.recordWordsAdded(applied, added), listOf("Smithy"))
        assertEquals("Smithy", TypingRules(rules, added).autoFor("smithy"))
    }

    @Test
    fun `the user's own names are put right even where the dictionary knows them in lower case`() {
        // Added by the user, not the pack (no starterWords): Rory and Claude are on the English list of names,
        // GitHub has a capital inside it.
        val rules = TypingRules(PersonalRules(), listOf("Rory", "Claude", "GitHub"))
        assertEquals("Rory", rules.autoFor("rory"))
        assertEquals("Claude", rules.autoFor("claude"))
        assertEquals("GitHub", rules.autoFor("github"))
    }

    @Test
    fun `the user's own everyday word is still only offered`() {
        val rules = TypingRules(PersonalRules(), listOf("Weave", "Blender"))
        assertNull(rules.autoFor("weave"))
        assertNull(rules.autoFor("blender"))
        assertEquals("Weave", rules.offers("weave").first())
    }

    @Test
    fun `a name taken back with Never change stays as typed`() {
        val rules = PersonalRules().withNeverChange(NeverChange("rory", "Rory"))
        assertNull(TypingRules(rules, listOf("Rory")).autoFor("rory"))
    }

    @Test
    fun `the starter pack's acronyms and names one slip from a common word are only offered`() {
        // pr is a slipped "or", hp a slipped "up", eben a slipped "even": forcing the capital on Space would turn
        // "this or that" typed with one slip into "this PR that".
        val rules = packRules()
        for ((typed, pack) in listOf("pr" to "PR", "hp" to "HP", "cr" to "CR", "ac" to "AC", "eben" to "Eben")) {
            assertNull(rules.autoFor(typed), "$typed must not be forced to $pack")
            assertEquals(pack, rules.offers(typed).first(), "$pack is still offered")
        }
    }

    @Test
    fun `the user's own all-capitals word is only offered where the lower-case form is a dictionary word`() {
        // "is it ok" must not become "is IT ok" because the user added IT.
        val rules = TypingRules(PersonalRules(), listOf("IT", "US", "AM", "WHO", "NASA"))
        for ((typed, word) in listOf("it" to "IT", "us" to "US", "am" to "AM", "who" to "WHO")) {
            assertNull(rules.autoFor(typed), "$typed must stay as typed")
            assertEquals(word, rules.offers(typed).first(), "$word is still offered")
        }
        // An acronym no dictionary knows is still put right.
        assertEquals("NASA", rules.autoFor("nasa"))
    }

    @Test
    fun `the user's own name is put right even when the English list never capitalises it on its own`() {
        // Tim and Amy are names the list only recognises (tim is a slip of time, amy of any): the user adding
        // them is what says they are meant.
        val rules = TypingRules(PersonalRules(), listOf("Tim", "Amy"))
        assertEquals("Tim", rules.autoFor("tim"))
        assertEquals("Amy", rules.autoFor("amy"))
    }
}
