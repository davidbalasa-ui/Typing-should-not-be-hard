package com.typebetter.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The ↶ chip records the word in front of a corrected word, and Space asks for the same word before it corrects:
 * both read it through [TypeBetterSuggestions.wordBeforeComposing], so a block saved by one is found by the other.
 */
class UndoChipSpotTest {
    @Test
    fun `the word in front of the composing word`() {
        assertEquals("web", TypeBetterSuggestions.wordBeforeComposing("I use the web cam", "cam"))
        assertEquals("", TypeBetterSuggestions.wordBeforeComposing("cam", "cam"))
        assertEquals("", TypeBetterSuggestions.wordBeforeComposing("Done. cam", "cam"))
        // Nothing composing (a prediction point): the text simply ends in the spot.
        assertEquals("web", TypeBetterSuggestions.wordBeforeComposing("the web ", ""))
    }

    @Test
    fun `Space and the chip read the same spot`() {
        // What Space sees while "cam" is still being typed…
        val atSpace = TypeBetterSuggestions.wordBeforeComposing("my Web cam", "cam")
        // …and what the next Space or a glide sees in front of the same word.
        assertEquals(atSpace, com.typebetter.personal.ContextBlocks.wordBefore("my Web "))
        assertEquals("Web", atSpace)
    }
}
