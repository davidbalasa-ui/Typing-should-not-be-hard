package com.typebetter.personal

/**
 * Which of the keyboard's rules made an automatic correction (David, 2026-12-07: "very specific rules are being
 * applied to the wrong spots"). Carried with each correction so that taking it back is counted against the rule
 * that made it ([LearningStats.addRule]), and a rule taken back too often turns careful ([RuleCaution]): its
 * fixes are then only offered in the strip, never swapped in by Space.
 *
 * [id] is what is saved; never rename one.
 */
enum class CorrectionRule(val id: String) {
    /** One or two keys off, judged by where the fingers landed (`wotj` → with). */
    KEY_SLIP("key"),

    /** A key slip the taps alone could not settle, backed by the word before it (`words wotj` → with). */
    CONTEXT_SLIP("context"),

    /** One key off a very common word, nothing in front (`tbe` → the). */
    CLEAR_LEAD("lead"),

    /** A slip in one of My words (`xyloz` → Xylos). */
    OWN_WORD_SLIP("own"),

    /** Two words typed without the space between them (`ismade` → is made). */
    MISSING_SPACE("space"),

    /** An apostrophe put back (`didnt` → didn't, `im` → I'm). */
    APOSTROPHE("apostrophe"),

    /** A slip that landed on another real word, judged by the words around it (`cam` → can). */
    REAL_WORD("realword"),

    /** A word spelled the way it sounds, or a vowel for a vowel (`sentance` → sentence, `siezers` → seizures). */
    SOUND_ALIKE("sound"),

    /** Accents, umlauts and a noun's capital put back (`fur` → für, `haus` → Haus). */
    ACCENTS("accents"),

    /** The word before fixed once the next one showed what was meant (`Ill do` → I'll do). */
    NEXT_WORD("nextword"),

    /** One of My corrections, or a My word put in its own case. Never turned careful: they are the user's own. */
    MINE("mine"),
    ;

    /** Whether this rule may turn careful. The user's own corrections never do. */
    val mayTurnCareful: Boolean get() = this != MINE

    companion object {
        private val byId = entries.associateBy { it.id }

        fun of(id: String?): CorrectionRule? = id?.let { byId[it] }
    }
}

/**
 * When a rule turns careful: of its automatic fixes over the last [WEEKS] weeks, at least [MIN_FIXES], and [RATE]
 * or more taken back. A careful rule makes no automatic fixes, so after [WEEKS] weeks without any it has too few to
 * judge and tries again by itself. The user can also set a rule either way ([PersonalRules.ruleModes]), which wins.
 */
object RuleCaution {
    const val WEEKS = 4
    const val MIN_FIXES = 10
    const val RATE = 0.30

    /** Over [weeks] (oldest first), the rules taken back too often. */
    fun carefulFromStats(weeks: List<LearningStats.Week>): Set<CorrectionRule> {
        val recent = weeks.takeLast(WEEKS)
        return CorrectionRule.entries.filter { rule ->
            if (!rule.mayTurnCareful) return@filter false
            val fixed = recent.sumOf { it.ruleAuto(rule) }
            val undone = recent.sumOf { it.ruleUndone(rule) }
            fixed >= MIN_FIXES && undone >= fixed * RATE
        }.toSet()
    }

    /** The careful rules, with the user's own choice ([PersonalRules.ruleModes]) over what the counts say. */
    fun careful(weeks: List<LearningStats.Week>, modes: Map<String, String>): Set<CorrectionRule> {
        val fromStats = carefulFromStats(weeks)
        return CorrectionRule.entries.filter { rule ->
            when (modes[rule.id]) {
                MODE_CAREFUL -> rule.mayTurnCareful
                MODE_AUTO -> false
                else -> rule in fromStats
            }
        }.toSet()
    }

    const val MODE_AUTO = "auto"
    const val MODE_CAREFUL = "careful"
}
