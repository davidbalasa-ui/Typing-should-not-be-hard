package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class CorrectionRuleTest {
    private val monday = java.time.LocalDate.of(2026, 11, 30).toEpochDay()

    private fun stats(rule: CorrectionRule, auto: Int, undone: Int, day: Long = monday): LearningStats {
        val s = LearningStats()
        repeat(auto) { s.addRule(rule, undone = false, day = day) }
        repeat(undone) { s.addRule(rule, undone = true, day = day) }
        return s
    }

    @Test
    fun ruleCountsSurviveSaveAndLoad() {
        val s = stats(CorrectionRule.CLEAR_LEAD, auto = 7, undone = 2)
        s.add(LearningStats.Event.AUTO_FIX, monday)
        val text = s.toText()
        val back = LearningStats()
        back.load(text)
        val week = back.weeks(monday).last()
        assertEquals(7, week.ruleAuto(CorrectionRule.CLEAR_LEAD))
        assertEquals(2, week.ruleUndone(CorrectionRule.CLEAR_LEAD))
        assertEquals(1, week[LearningStats.Event.AUTO_FIX])
        assertEquals(text, back.toText())
    }

    @Test
    fun unknownRuleIdsAreSkippedOnLoad() {
        val s = LearningStats()
        s.load("$monday\tr.nosuchrule.a=5\tr.key.a=3\tr.key.x=9\n")
        val week = s.weeks(monday).last()
        assertEquals(3, week.ruleAuto(CorrectionRule.KEY_SLIP))
        assertFalse("nosuchrule" in week.rules)
    }

    @Test
    fun ruleOnlyWeekIsShown() {
        val s = stats(CorrectionRule.KEY_SLIP, auto = 1, undone = 0)
        assertEquals(1, s.weeks(monday).last().ruleAuto(CorrectionRule.KEY_SLIP))
    }

    @Test
    fun ruleTurnsCarefulOnlyWithEnoughFixesTakenBack() {
        val today = monday
        fun careful(auto: Int, undone: Int) =
            CorrectionRule.REAL_WORD in RuleCaution.carefulFromStats(stats(CorrectionRule.REAL_WORD, auto, undone).weeks(today))
        assertTrue(careful(10, 3))
        assertFalse(careful(10, 2))
        assertFalse(careful(9, 9)) // too few to judge
    }

    @Test
    fun oldWeeksDoNotCount() {
        val old = monday - 7L * RuleCaution.WEEKS
        val s = stats(CorrectionRule.SOUND_ALIKE, auto = 20, undone = 20, day = old)
        assertTrue(RuleCaution.carefulFromStats(s.weeks(monday)).isEmpty())
    }

    @Test
    fun myCorrectionsNeverTurnCareful() {
        val s = stats(CorrectionRule.MINE, auto = 20, undone = 20)
        assertTrue(RuleCaution.carefulFromStats(s.weeks(monday)).isEmpty())
        assertTrue(RuleCaution.careful(s.weeks(monday), mapOf("mine" to RuleCaution.MODE_CAREFUL)).isEmpty())
    }

    @Test
    fun usersChoiceWins() {
        val weeks = stats(CorrectionRule.KEY_SLIP, auto = 20, undone = 20).weeks(monday)
        assertTrue(RuleCaution.careful(weeks, mapOf("key" to RuleCaution.MODE_AUTO)).isEmpty())
        assertEquals(
            setOf(CorrectionRule.KEY_SLIP, CorrectionRule.ACCENTS),
            RuleCaution.careful(weeks, mapOf("accents" to RuleCaution.MODE_CAREFUL)),
        )
    }

    @Test
    fun poolSumsRules() {
        val s = stats(CorrectionRule.APOSTROPHE, auto = 2, undone = 1)
        repeat(3) { s.addRule(CorrectionRule.APOSTROPHE, false, monday - 7) }
        val pooled = LearningStats.pool(s.weeks(monday))
        assertEquals(5, pooled.ruleAuto(CorrectionRule.APOSTROPHE))
        assertEquals(1, pooled.ruleUndone(CorrectionRule.APOSTROPHE))
    }

    @Test
    fun idsAreUniqueAndFound() {
        assertEquals(CorrectionRule.entries.size, CorrectionRule.entries.map { it.id }.toSet().size)
        CorrectionRule.entries.forEach { assertEquals(it, CorrectionRule.of(it.id)) }
    }

    @Test
    fun ruleModeIsSetAndCleared() {
        val r = PersonalRules().withRuleMode(CorrectionRule.REAL_WORD, RuleCaution.MODE_CAREFUL)
        assertEquals(mapOf("realword" to "careful"), r.ruleModes)
        assertTrue(r.withRuleMode(CorrectionRule.REAL_WORD, null).ruleModes.isEmpty())
        // My corrections cannot be made careful, and an unknown mode is ignored.
        assertTrue(PersonalRules().withRuleMode(CorrectionRule.MINE, RuleCaution.MODE_CAREFUL).ruleModes.isEmpty())
        assertTrue(PersonalRules().withRuleMode(CorrectionRule.KEY_SLIP, "sometimes").ruleModes.isEmpty())
    }

    @Test
    fun ruleModesTravelInBackupsWithoutOverridingThisPhone() {
        val mine = PersonalRules().withRuleMode(CorrectionRule.KEY_SLIP, RuleCaution.MODE_AUTO)
        val backup = PersonalBackup.of(
            PersonalRules(ruleModes = mapOf("key" to "careful", "sound" to "careful", "mine" to "careful", "bogus" to "auto")),
            emptyList(), 0L,
        )
        val merged = PersonalImport.merge(mine, emptyList(), backup).rules
        assertEquals(mapOf("key" to "auto", "sound" to "careful"), merged.ruleModes)
    }

    @Test
    fun aRulesFileWithOnlyRuleChoicesStillImports() {
        val text = PersonalCodec.encodeRules(PersonalRules(ruleModes = mapOf("sound" to "careful")))
        val backup = PersonalCodec.decodeBackup(text)
        assertEquals(mapOf("sound" to "careful"), backup?.ruleModes)
        assertEquals(1, PersonalImport.merge(PersonalRules(), emptyList(), backup!!).addedRuleModes)
    }
}
