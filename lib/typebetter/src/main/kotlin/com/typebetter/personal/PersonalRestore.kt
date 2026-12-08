package com.typebetter.personal

/**
 * What a restore would change, counted before anything changes so the user sees it first. Corrections are
 * My corrections and Never change entries; one whose meaning changes counts as one removed and one added.
 */
data class RestoreChanges(
    val wordsAdded: Int = 0,
    val wordsRemoved: Int = 0,
    val correctionsAdded: Int = 0,
    val correctionsRemoved: Int = 0,
) {
    val isEmpty: Boolean get() = wordsAdded == 0 && wordsRemoved == 0 && correctionsAdded == 0 && correctionsRemoved == 0
}

/** The lists as a copy replaces them ([PersonalRestore.replace]). The caller changes My words itself. */
data class ReplaceResult(
    val rules: PersonalRules,
    /** Words of the copy that My words does not have yet. */
    val wordsToAdd: List<String>,
    /** My words the copy does not hold. Always empty when the copy has no word list ([PersonalBackup.hasWordList]). */
    val wordsToRemove: List<String>,
)

/**
 * Bringing the lists back from a copy as it was, rather than adding to what is there ([PersonalImport]):
 * when both saved rules files are damaged (the newest readable weekly copy takes their place), when the user
 * chooses Replace for a weekly copy, and for an Erase restore of a Backup file.
 */
object PersonalRestore {
    /**
     * My words and the rules exactly as [backup] holds them. [currentWords] is My words now. The counters
     * a backup does not carry stay as they are on this phone ([rulesFrom]). A copy without a full word list
     * ([PersonalBackup.hasWordList] false) replaces the rules only: its words are added, none is removed.
     */
    fun replace(current: PersonalRules, currentWords: Collection<String>, backup: PersonalBackup): ReplaceResult {
        val wanted = backup.words.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { keyOf(it) }
        val wantedKeys = wanted.map { keyOf(it) }.toHashSet()
        val haveKeys = currentWords.map { keyOf(it) }.toHashSet()
        return ReplaceResult(
            rules = rulesFrom(backup, current),
            wordsToAdd = wanted.filter { keyOf(it) !in haveKeys },
            wordsToRemove = if (!backup.hasWordList) emptyList() else {
                currentWords.filter { keyOf(it) !in wantedKeys }.distinctBy { keyOf(it) }
            },
        )
    }

    /** What going from [beforeRules] and [beforeWords] to [afterRules] and [afterWords] adds and removes. */
    fun changes(
        beforeRules: PersonalRules,
        beforeWords: Collection<String>,
        afterRules: PersonalRules,
        afterWords: Collection<String>,
    ): RestoreChanges {
        val wordsBefore = beforeWords.map { keyOf(it) }.filter { it.isNotEmpty() }.toHashSet()
        val wordsAfter = afterWords.map { keyOf(it) }.filter { it.isNotEmpty() }.toHashSet()
        val before = correctionKeys(beforeRules)
        val after = correctionKeys(afterRules)
        return RestoreChanges(
            wordsAdded = (wordsAfter - wordsBefore).size,
            wordsRemoved = (wordsBefore - wordsAfter).size,
            correctionsAdded = (after - before).size,
            correctionsRemoved = (before - after).size,
        )
    }

    private fun correctionKeys(rules: PersonalRules): Set<String> =
        rules.fixes.mapTo(HashSet()) { "fix\u0000${it.key}\u0000${keyOf(it.meant)}" } +
            rules.neverChange.map { "never\u0000${it.key}" }

    /**
     * The rules [backup] holds, on top of [keep]'s counters (undo counts, asked pairs, hand-fix counts),
     * which a backup does not carry. Every list comes from [backup]: fixes, Never change, "left as typed"
     * spots, Auto/Careful choices and the starter pack's state. Entries the settings dialogs would refuse
     * are left out, the same check an import makes.
     */
    fun rulesFrom(backup: PersonalBackup, keep: PersonalRules = PersonalRules()): PersonalRules {
        val packKeys = StarterPack.words.map { keyOf(it) }.toHashSet()
        // Only words that really are the pack's: a copy cannot make a word of the user's own removable by
        // "switch the pack off".
        val packWords = backup.starterWords.orEmpty().filter { keyOf(it) in packKeys }.distinctBy { keyOf(it) }
        val hasStarter = backup.fixes.any { it.source == Source.STARTER } || packWords.isNotEmpty()
        var rules = keep.copy(
            fixes = emptyList(),
            neverChange = emptyList(),
            contextBlocks = emptyList(),
            ruleModes = backup.ruleModes.filter { (id, mode) ->
                CorrectionRule.of(id)?.let { PersonalRules.isUsableRuleMode(it, mode) } == true
            },
            // A copy from before the pack's state was saved, holding starter entries: the pack was applied, at
            // an older version, so the next start only brings it up to date instead of adding back what the
            // user had deleted. Without any starter entry it counts as never applied.
            starterPackVersion = backup.starterPackVersion ?: if (hasStarter) 1 else 0,
            starterWords = packWords,
        )
        for (fix in backup.fixes) {
            if (!isUsableFix(fix.typed, fix.meant)) continue
            rules = rules.withFix(fix)
        }
        for (block in backup.neverChange) {
            if (block.typed.isBlank() || block.blocked.isBlank()) continue
            rules = rules.withNeverChange(block)
        }
        val spots = backup.contextBlocks
            .filter { it.typed.isNotBlank() && it.blocked.isNotBlank() && keyOf(it.typed) != keyOf(it.blocked) }
            .map { it.copy(typed = it.typed.trim(), blocked = it.blocked.trim(), after = keyOf(it.after)) }
            .distinctBy { it.key to it.after }
            .takeLast(PersonalRules.MAX_CONTEXT_BLOCKS)
        return rules.copy(contextBlocks = spots)
    }
}
