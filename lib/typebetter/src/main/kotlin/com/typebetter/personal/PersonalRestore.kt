package com.typebetter.personal

/**
 * Bringing the lists back from a copy as it was, rather than adding to what is there ([PersonalImport]):
 * when both saved rules files are damaged (the newest readable weekly copy takes their place).
 */
object PersonalRestore {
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
