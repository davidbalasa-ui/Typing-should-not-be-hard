package dev.patrickgold.florisboard.ime.nlp.latin

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class KeyProximityInfoTest : FunSpec({
    test("only letters and letter marks take part in the touch model") {
        for (c in listOf('a', 'z', '\u00f1', '\u0436', '\u093f')) {
            KeyProximityInfo.isLetterKey(c.code) shouldBe true
        }
        for (c in listOf(' ', ',', '.', '\'', '1', '?')) {
            KeyProximityInfo.isLetterKey(c.code) shouldBe false
        }
        KeyProximityInfo.isLetterKey(-7) shouldBe false
    }
})
