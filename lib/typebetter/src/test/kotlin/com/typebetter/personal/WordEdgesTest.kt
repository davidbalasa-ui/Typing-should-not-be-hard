package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals

class WordEdgesTest {
    private fun replace(from: String, to: String, text: String): String =
        Regex(WordEdges.whole(Regex.escape(from), from), RegexOption.IGNORE_CASE).replace(text) { to }

    @Test
    fun aContractionIsNotSplit() {
        for (apostrophe in listOf("'", "\u2019", "\u2018", "\u02BC", "\uFF07")) {
            val theyd = "they${apostrophe}d go"
            assertEquals(theyd, replace("d", "D&D", theyd))
            assertEquals("can${apostrophe}t", replace("can", "tin", "can${apostrophe}t"))
            assertEquals("don${apostrophe}t", replace("don", "Dawn", "don${apostrophe}t"))
            assertEquals("y${apostrophe}all", replace("all", "Al", "y${apostrophe}all"))
            assertEquals("I${apostrophe}m", replace("m", "em", "I${apostrophe}m"))
        }
        assertEquals("it's", replace("s", "es", "it's"))
    }

    @Test
    fun theWordItselfStillMatches() {
        assertEquals("play D&D, then D&D.", replace("d", "D&D", "play d, then d."))
        assertEquals("the letter 'D&D'", replace("d", "D&D", "the letter 'd'"))
        assertEquals("\u2018Niah\u2019 said", replace("naya", "Niah", "\u2018Naya\u2019 said"))
        assertEquals("they'd", replace("they'd", "they'd", "They'd"))
        assertEquals("cats category", replace("cat", "dog", "cats category"))
    }

    @Test
    fun endingsAndElisionsStillLetTheWordMatch() {
        for (ending in listOf("'s", "\u2019s", "'d", "'ll", "'re", "'ve", "'m", "'S")) {
            assertEquals("Niah$ending", replace("Naya", "Niah", "Naya$ending"))
        }
        assertEquals("l'Ariane", replace("arian", "Ariane", "l'arian"))
        assertEquals("qu'Ariane", replace("arian", "Ariane", "qu'arian"))
        assertEquals("the Niahs' house", replace("Nayas", "Niahs", "the Nayas' house"))
    }

    @Test
    fun punctuationEndsAreNotAWordEdge() {
        assertEquals("it is here", replace("'s", " is", "it's here"))
        assertEquals("example.org", replace(".com", ".org", "example.com"))
        assertEquals("50 percent, ok", replace("%", " percent", "50%, ok"))
    }

    @Test
    fun longerElisionsAndUnderscores() {
        assertEquals("dell'Arianne jusqu'Arianne", replace("Ariana", "Arianne", "dell'Ariana jusqu'Ariana"))
        assertEquals("y'all'd", replace("d", "D&D", "y'all'd"))
        assertEquals("my_cat", replace("cat", "dog", "my_cat"))
    }

    @Test
    fun myFixesKeepContractionsWhole() {
        val rules = PersonalRules(fixes = listOf(Fix("d", "D&D")))
        assertEquals("they'd play D&D", TranscriptFixer(rules).apply("they'd play d"))
    }
}
