package com.typebetter.personal

import kotlinx.serialization.Serializable

/**
 * How a fix is applied.
 *
 * [AUTO] swaps the word in by itself, the way autocorrect does. [SUGGEST] only puts the meant word first
 * in the suggestion strip, for a wrong word that is also a real word ("silos" for Xylos): swapping those
 * automatically would break every sentence that really is about silos.
 */
@Serializable
enum class FixMode { AUTO, SUGGEST }

/** Where an entry came from, so a starter-pack entry can be taken back out without touching the user's own. */
@Serializable
enum class Source { USER, STARTER, LEARNED, IMPORTED }

/**
 * One "My fixes" entry: when [typed] is written, [meant] is what the user wanted.
 *
 * [typed] may be a phrase ("fey wild"); phrases only apply to dictation, where a whole transcript arrives
 * at once. Typed words are matched ignoring case.
 */
@Serializable
data class Fix(
    val typed: String,
    val meant: String,
    val mode: FixMode = FixMode.AUTO,
    val source: Source = Source.USER,
    val addedAt: Long = 0L,
) {
    val key: String get() = keyOf(typed)
    val isPhrase: Boolean get() = keyOf(typed).contains(' ')
}

/** One "Never change" entry: the keyboard may not turn [typed] into [blocked] by itself any more. */
@Serializable
data class NeverChange(
    val typed: String,
    val blocked: String,
    val source: Source = Source.USER,
    val addedAt: Long = 0L,
    /**
     * For a stop the keyboard made by itself ([PersonalRules.confirmUndo]): the starter-pack or learned
     * correction it switched off, so taking the stop back ([PersonalRules.withoutLearnedStop]) brings it back.
     */
    val replacedFix: Fix? = null,
) {
    val key: String get() = pairKey(typed, blocked)
}

/**
 * One "leave it here" entry, made by tapping the ↶ chip the strip shows after an automatic correction: the
 * keyboard may not turn [typed] into [blocked] by itself any more when the word in front of it is [after]
 * (in [keyOf] form; "" = at the start of the text, a line or after punctuation, see [ContextBlocks.wordBefore]).
 * Everywhere else the correction still happens: one bad spot must not switch a good fix off.
 */
@Serializable
data class ContextBlock(
    val typed: String,
    val blocked: String,
    val after: String,
    val addedAt: Long = 0L,
    /** [after] as it was written ("Web", "I"), for showing; empty in entries that did not keep it. */
    val afterShown: String = "",
) {
    val key: String get() = pairKey(typed, blocked)
}

/**
 * Everything TypeBetter keeps about the user's corrections, apart from the words themselves (My words live
 * in the keyboard's personal dictionary, where the prediction engine already reads them).
 *
 * Immutable: every change returns a new copy, which is what the store saves.
 */
@Serializable
data class PersonalRules(
    val version: Int = CURRENT_VERSION,
    val fixes: List<Fix> = emptyList(),
    val neverChange: List<NeverChange> = emptyList(),
    /** How often each automatic correction was undone, keyed by [pairKey]. */
    val revertCounts: Map<String, Int> = emptyMap(),
    /** Pairs the user was already asked about ("Stop changing X to Y?"), answered either way. */
    val askedPairs: Set<String> = emptySet(),
    /** The starter pack version last applied; 0 = never. */
    val starterPackVersion: Int = 0,
    /** Words the starter pack put into the personal dictionary, so switching it off removes only those. */
    val starterWords: List<String> = emptyList(),
    /** How often the user changed a finished word into another by hand, keyed by [pairKey] ([ManualFixes]). */
    val manualFixCounts: Map<String, Int> = emptyMap(),
    /** When each of [manualFixCounts] was last counted (epoch ms), so an old one is forgotten. */
    val manualFixSeen: Map<String, Long> = emptyMap(),
    /** Corrections taken back with the ↶ chip, blocked only after the word they were taken back after. */
    val contextBlocks: List<ContextBlock> = emptyList(),
    /**
     * The user's own choice per rule ([CorrectionRule.id] → [RuleCaution.MODE_AUTO] or [RuleCaution.MODE_CAREFUL]),
     * over what the counts say ([RuleCaution]). A rule not here follows the counts.
     */
    val ruleModes: Map<String, String> = emptyMap(),
    /**
     * How often each automatic correction was taken back and the typed word then kept ([confirmUndo]), keyed
     * by [pairKey]. Unlike [revertCounts] a Backspace that only began deleting the word is not in here.
     */
    val keptUndoCounts: Map<String, Int> = emptyMap(),
    /** When each of [keptUndoCounts] was last counted (epoch ms), so an old one starts over. */
    val keptUndoSeen: Map<String, Long> = emptyMap(),
    /**
     * How often a correction in [keptUndoCounts] was made and left standing since it was first taken back
     * ([noteCorrectionMade]): a fix that is right far more often than wrong is not switched off.
     */
    val keptCorrectionCounts: Map<String, Int> = emptyMap(),
) {
    fun fixFor(typed: String): Fix? {
        val key = keyOf(typed)
        return fixes.firstOrNull { it.key == key }
    }

    fun isBlocked(typed: String, candidate: String): Boolean {
        val key = pairKey(typed, candidate)
        return neverChange.any { it.key == key }
    }

    /**
     * [isBlocked], or the correction was taken back with the ↶ chip after the same word ([ContextBlock]).
     * [wordBefore] is the word in front of [typed] as [ContextBlocks.wordBefore] reads it; null when the caller
     * cannot tell, which only consults the blocks that hold everywhere.
     */
    fun isBlockedAt(typed: String, candidate: String, wordBefore: String?): Boolean {
        if (isBlocked(typed, candidate)) return true
        if (wordBefore == null || contextBlocks.isEmpty()) return false
        return pairKey(typed, candidate) + SPOT_SEPARATOR + keyOf(wordBefore) in spotKeys
    }

    /** Every [contextBlocks] entry as pair key + spot, worked out once per rules object: asked on every keystroke. */
    private val spotKeys: Set<String> by lazy {
        contextBlocks.mapTo(HashSet()) { it.key + SPOT_SEPARATOR + it.after }
    }

    /**
     * Blocks [typed] → [blocked] after [wordBefore] ([ContextBlock]). The newest entries are kept when the list
     * is full ([MAX_CONTEXT_BLOCKS]); the same spot twice is one entry.
     */
    fun withContextBlock(typed: String, blocked: String, wordBefore: String, now: Long = 0L): PersonalRules {
        if (typed.isBlank() || blocked.isBlank() || keyOf(typed) == keyOf(blocked)) return this
        val entry = ContextBlock(typed.trim(), blocked.trim(), keyOf(wordBefore), now, afterShown = wordBefore.trim())
        val rest = contextBlocks.filterNot { it.key == entry.key && it.after == entry.after }
        return copy(contextBlocks = (rest + entry).takeLast(MAX_CONTEXT_BLOCKS))
    }

    /**
     * Sets the user's own choice for [rule] ([RuleCaution.MODE_AUTO] or [RuleCaution.MODE_CAREFUL]), or with null
     * lets the counts decide again. A choice the rule cannot take (My corrections are never careful) is ignored.
     */
    fun withRuleMode(rule: CorrectionRule, mode: String?): PersonalRules = when {
        mode == null -> copy(ruleModes = ruleModes - rule.id)
        !isUsableRuleMode(rule, mode) -> this
        else -> copy(ruleModes = ruleModes + (rule.id to mode))
    }

    fun withoutContextBlock(block: ContextBlock): PersonalRules =
        copy(contextBlocks = contextBlocks.filterNot { it.key == block.key && it.after == block.after })

    /** Adds or replaces the fix for [fix]'s typed word. A word can only mean one thing. */
    fun withFix(fix: Fix): PersonalRules {
        require(isUsableFix(fix.typed, fix.meant)) { "A fix needs both words and must change something" }
        val clean = fix.trimmed()
        val rest = fixes.filterNot { it.key == fix.key }
        // A fix and a block for the same pair contradict each other; the newer statement wins.
        val blocks = neverChange.filterNot { it.key == pairKey(fix.typed, fix.meant) }
        // A spot where the user took this fix back ([contextBlocks]) stays: a narrow exception, not a contradiction.
        return copy(fixes = rest + clean, neverChange = blocks)
    }

    fun withoutFix(typed: String): PersonalRules = copy(fixes = fixes.filterNot { it.key == keyOf(typed) })

    fun withNeverChange(entry: NeverChange): PersonalRules {
        require(entry.typed.isNotBlank() && entry.blocked.isNotBlank()) { "A block needs both words" }
        val rest = neverChange.filterNot { it.key == entry.key }
        // "Never turn X into Y" and a fix "X means Y" cannot both stand.
        val fixesLeft = fixes.filterNot { it.key == keyOf(entry.typed) && keyOf(it.meant) == keyOf(entry.blocked) }
        // The pair is decided: its kept-undo counts go, so taking the block back later starts from nothing.
        return copy(neverChange = rest + entry.trimmed(), fixes = fixesLeft, askedPairs = askedPairs + entry.key)
            .withoutKeptUndo(entry.key)
    }

    fun withoutNeverChange(typed: String, blocked: String): PersonalRules =
        copy(neverChange = neverChange.filterNot { it.key == pairKey(typed, blocked) })

    /**
     * My word [old] is now spelled [new] (a rename in My words): everything that pointed at the old spelling
     * follows it. Corrections that meant the old word now mean the new one, and Never change and "left as
     * typed" entries naming it name the new one. An entry the rename empties of meaning is dropped: a
     * correction whose typo is now exactly the word, or one a Never change entry forbids, and a block of a
     * word into itself. Returns this very object when nothing pointed at [old].
     */
    fun withWordRenamed(old: String, new: String): PersonalRules {
        val oldKey = keyOf(old)
        val word = new.trim()
        if (oldKey.isEmpty() || word.isEmpty()) return this
        fun names(typed: String, blocked: String) = keyOf(typed) == oldKey || keyOf(blocked) == oldKey
        val touched = fixes.any { keyOf(it.meant) == oldKey } ||
            neverChange.any { names(it.typed, it.blocked) } ||
            contextBlocks.any { names(it.typed, it.blocked) }
        if (!touched) return this
        fun moved(text: String) = if (keyOf(text) == oldKey) word else text
        // Only entries that named the old spelling are rewritten or dropped; every other one stays as it is.
        val blocksMoved = neverChange.mapNotNull { entry ->
            if (!names(entry.typed, entry.blocked)) return@mapNotNull entry
            entry.copy(typed = moved(entry.typed), blocked = moved(entry.blocked))
                .takeIf { keyOf(it.typed) != keyOf(it.blocked) }
        }.asReversed().distinctBy { it.key }.asReversed()
        val blockedPairs = blocksMoved.mapTo(HashSet()) { it.key }
        val fixesMoved = fixes.mapNotNull { fix ->
            if (keyOf(fix.meant) != oldKey) return@mapNotNull fix
            fix.copy(meant = word)
                .takeIf { isUsableFix(it.typed, it.meant) && pairKey(it.typed, it.meant) !in blockedPairs }
        }
        val spotsMoved = contextBlocks.mapNotNull { spot ->
            if (!names(spot.typed, spot.blocked)) return@mapNotNull spot
            spot.copy(typed = moved(spot.typed), blocked = moved(spot.blocked))
                .takeIf { keyOf(it.typed) != keyOf(it.blocked) }
        }.asReversed().distinctBy { it.key + SPOT_SEPARATOR + it.after }.asReversed()
        if (fixesMoved == fixes && blocksMoved == neverChange && spotsMoved == contextBlocks) return this
        return copy(fixes = fixesMoved, neverChange = blocksMoved, contextBlocks = spotsMoved)
    }

    /**
     * Notes that an automatic correction from [typed] to [corrected] was undone.
     *
     * Returns the new rules and whether to ask "Stop changing [typed] to [corrected]?" now: on the second
     * undo of the same pair, once, and never for a pair that is already blocked.
     */
    fun recordRevert(typed: String, corrected: String): Pair<PersonalRules, Boolean> {
        if (typed.isBlank() || corrected.isBlank() || keyOf(typed) == keyOf(corrected)) return this to false
        val key = pairKey(typed, corrected)
        val count = (revertCounts[key] ?: 0) + 1
        val ask = count >= ASK_AFTER_REVERTS && key !in askedPairs && !isBlocked(typed, corrected)
        // Asked once: the question counts as asked as soon as it is shown, answered or not.
        // The correction just taken back was counted as made ([noteCorrectionMade]); kept or not, it did not stand.
        val stood = keptCorrectionCounts[key]
        val updated = copy(
            revertCounts = (revertCounts + (key to count)).trimmedCounts(keep = key),
            askedPairs = if (ask) askedPairs + key else askedPairs,
            keptCorrectionCounts = if (stood != null && stood > 0) keptCorrectionCounts + (key to stood - 1) else keptCorrectionCounts,
        )
        return updated to ask
    }

    /**
     * The keyboard just turned [typed] into [corrected] by itself. Only counted for a pair the user has taken
     * back and kept before ([keptUndoCounts]) within [KEPT_UNDO_FORGET_AFTER_MS]; for every other pair the same
     * object comes back, so nothing is saved. Every undo of it takes the count back again ([recordRevert]).
     */
    fun noteCorrectionMade(typed: String, corrected: String, now: Long = 0L): PersonalRules {
        val key = pairKey(typed, corrected)
        if (key !in keptUndoCounts) return this
        val seen = keptUndoSeen[key]
        if (seen != null && now - seen > KEPT_UNDO_FORGET_AFTER_MS) return this
        val made = keptCorrectionCounts[key] ?: 0
        if (made >= MAX_KEPT_COUNT) return this
        return copy(keptCorrectionCounts = keptCorrectionCounts + (key to made + 1))
    }

    /**
     * The correction from [typed] to [corrected] was taken back after [wordBefore] and the typed word kept:
     * the ↶ chip was tapped, or Backspace put the word back and the user went on. The undo itself is counted
     * first ([recordRevert]). Kept undos add up:
     *
     * - it is not made again in that spot ([withContextBlock]);
     * - on the [FORGET_LEARNED_AFTER]th, a correction the keyboard learned from the user's own hand fixes
     *   ([Source.LEARNED]) is forgotten: two hand fixes taught it, two undos take it back;
     * - on the [STOP_AFTER_KEPT_UNDOS]th, it is not made anywhere any more (a learned [NeverChange], listed and
     *   removable).
     *
     * Both only when it was taken back more often than it was left standing since the first kept undo
     * ([keptCorrectionCounts]): a fix that is right far more often than wrong stays, and only its bad spots go.
     * A correction the user wrote or imported is never switched off this way; that stays their call
     * ("Stop changing?"). Each kept undo must come within [KEPT_UNDO_FORGET_AFTER_MS] of the one before, or the
     * count starts over.
     */
    fun confirmUndo(typed: String, corrected: String, wordBefore: String, now: Long = 0L): ConfirmedUndo {
        if (typed.isBlank() || corrected.isBlank() || keyOf(typed) == keyOf(corrected)) return ConfirmedUndo(this)
        val key = pairKey(typed, corrected)
        val spotted = withContextBlock(typed, corrected, wordBefore, now)
        if (isBlocked(typed, corrected)) return ConfirmedUndo(spotted)
        val seen = keptUndoSeen[key]
        val fresh = seen == null || now - seen <= KEPT_UNDO_FORGET_AFTER_MS
        val count = (if (fresh) keptUndoCounts[key] ?: 0 else 0) + 1
        val stood = if (fresh) keptCorrectionCounts[key] ?: 0 else 0
        val fix = fixFor(typed)?.takeIf { keyOf(it.meant) == keyOf(corrected) }
        val ownFix = fix != null && (fix.source == Source.USER || fix.source == Source.IMPORTED)
        val learnedFix = fix?.takeIf { it.source == Source.LEARNED }
        if (count >= STOP_AFTER_KEPT_UNDOS && count > stood && !ownFix) {
            val stop = NeverChange(typed.trim(), corrected.trim(), Source.LEARNED, now, replacedFix = fix)
            return ConfirmedUndo(spotted.withNeverChange(stop), stopped = stop, forgot = fix)
        }
        if (learnedFix != null && count >= FORGET_LEARNED_AFTER && count > stood) {
            // Its counts go with it: learned again later, it starts with a clean slate.
            return ConfirmedUndo(spotted.withoutFix(typed).withoutKeptUndo(key), forgot = learnedFix)
        }
        val counts = (keptUndoCounts + (key to count)).trimmedCounts(keep = key)
        return ConfirmedUndo(
            spotted.copy(
                keptUndoCounts = counts,
                keptUndoSeen = (keptUndoSeen + (key to now)).filterKeys { it in counts },
                keptCorrectionCounts = (keptCorrectionCounts + (key to stood)).filterKeys { it in counts },
            ),
        )
    }

    /**
     * A capital the keyboard gave [typed] by itself ([capitalized]: `david` → David, the same word in other case)
     * was taken back and the typed word kept. On the [KEEP_CASE_AFTER]th time within
     * [KEPT_UNDO_FORGET_AFTER_MS] the word is left as typed from then on: a learned [NeverChange], listed and
     * removable like any other learned stop. Returns that stop when this call made it.
     */
    fun confirmCapitalKept(typed: String, capitalized: String, now: Long = 0L): Pair<PersonalRules, NeverChange?> {
        val t = typed.trim()
        val c = capitalized.trim()
        if (t.isEmpty() || t == c || keyOf(t) != keyOf(c) || isBlocked(t, c)) return this to null
        // A correction the user wrote or imported is never switched off by counting (as in [confirmUndo]); one
        // from the starter pack or learned from hand fixes goes with the stop and comes back with it.
        val fix = fixFor(t)?.takeIf { keyOf(it.meant) == keyOf(c) }
        if (fix != null && (fix.source == Source.USER || fix.source == Source.IMPORTED)) return this to null
        val key = pairKey(t, c)
        val seen = keptUndoSeen[key]
        val fresh = seen == null || now - seen <= KEPT_UNDO_FORGET_AFTER_MS
        val count = (if (fresh) keptUndoCounts[key] ?: 0 else 0) + 1
        if (count >= KEEP_CASE_AFTER) {
            val stop = NeverChange(t, c, Source.LEARNED, now, replacedFix = fix)
            return withNeverChange(stop) to stop
        }
        val counts = (keptUndoCounts + (key to count)).trimmedCounts(keep = key)
        return copy(
            keptUndoCounts = counts,
            keptUndoSeen = (keptUndoSeen + (key to now)).filterKeys { it in counts },
            keptCorrectionCounts = keptCorrectionCounts.filterKeys { it in counts },
        ) to null
    }

    /**
     * A correction the keyboard learned from hand fixes of a real word (`fox` → fix, offered only:
     * [FixMode.SUGGEST]) is made every time from now on: the user said so ([StripOffer.AlwaysChange]). Only
     * that very learned fix; anything else on the list for [typed] is left alone.
     */
    fun withLearnedFixAlways(typed: String, meant: String): PersonalRules {
        val fix = fixFor(typed)?.takeIf {
            it.source == Source.LEARNED && it.mode == FixMode.SUGGEST && it.meant == meant.trim()
        } ?: return this
        return copy(fixes = fixes.map { if (it === fix) it.copy(mode = FixMode.AUTO) else it })
    }

    /** Takes [withLearnedFixAlways] back: the learned correction is only offered again. */
    fun withLearnedFixOffered(typed: String, meant: String): PersonalRules {
        val fix = fixFor(typed)?.takeIf {
            it.source == Source.LEARNED && it.mode == FixMode.AUTO && it.meant == meant.trim()
        } ?: return this
        return copy(fixes = fixes.map { if (it === fix) it.copy(mode = FixMode.SUGGEST) else it })
    }

    /**
     * Takes back a learned stop ([ConfirmedUndo.stopped]) and nothing else: a block the user set themselves
     * stays. A correction the stop had switched off ([NeverChange.replacedFix]) comes back, unless the typed
     * word has been given another meaning since. The counts were cleared when the stop was made, so it takes
     * three more kept undos to come back.
     */
    fun withoutLearnedStop(typed: String, blocked: String): PersonalRules {
        val key = pairKey(typed, blocked)
        val stop = neverChange.firstOrNull { it.key == key && it.source == Source.LEARNED } ?: return this
        val without = copy(neverChange = neverChange - stop)
        val fix = stop.replacedFix?.takeIf { fixFor(it.typed) == null && isUsableFix(it.typed, it.meant) } ?: return without
        return without.withFix(fix)
    }

    private fun withoutKeptUndo(key: String): PersonalRules = copy(
        keptUndoCounts = keptUndoCounts - key,
        keptUndoSeen = keptUndoSeen - key,
        keptCorrectionCounts = keptCorrectionCounts - key,
    )

    /**
     * Notes that the user changed the finished word [typed] into [fixed] by hand ([ManualFixes]).
     *
     * On the [ManualFixes.LEARN_AFTER]th time the pair becomes a learned My correction and that fix is
     * returned; otherwise null. [typedIsWord] says the dictionary knows [typed] (`fox` for fix): such a fix
     * only puts the meant word first ([FixMode.SUGGEST]), because swapping a real word every time would
     * break the sentences where it was meant. A count older than [ManualFixes.FORGET_AFTER_MS] starts over.
     * [heard] says a dictation wrote [typed]: then a word that only sounds like it counts too
     * ([ManualFixes.isHeardPair]).
     * Nothing is learned over a fix already on the list (the user's
     * own wins, and a learned one is not flipped back and forth) or against a "Never change" for the pair.
     */
    fun recordManualFix(
        typed: String,
        fixed: String,
        typedIsWord: Boolean,
        now: Long = 0L,
        heard: Boolean = false,
    ): Pair<PersonalRules, Fix?> {
        if (!ManualFixes.isLearnable(typed, fixed, heard)) return this to null
        // By ear only: a word another correction writes (Naya → Niah) changed back by hand (Niah → Nia, another
        // person) must not become a correction against it. That one stays the user's to remove.
        if (heard && !ManualFixes.isLearnablePair(typed, fixed) && fixes.any { keyOf(it.meant) == keyOf(typed) }) return this to null
        if (fixFor(typed) != null || isBlocked(typed, fixed)) return this to null
        val key = pairKey(typed, fixed)
        val seen = manualFixSeen[key]
        val fresh = seen == null || now - seen <= ManualFixes.FORGET_AFTER_MS
        val count = (if (fresh) manualFixCounts[key] ?: 0 else 0) + 1
        if (count < ManualFixes.LEARN_AFTER) {
            val counts = (manualFixCounts + (key to count)).trimmedCounts(keep = key)
            return copy(manualFixCounts = counts, manualFixSeen = (manualFixSeen + (key to now)).filterKeys { it in counts }) to null
        }
        val fix = Fix(
            typed = typed.trim(),
            meant = fixed.trim(),
            mode = if (typedIsWord) FixMode.SUGGEST else FixMode.AUTO,
            source = Source.LEARNED,
            addedAt = now,
        )
        // Every count for this typed word goes: it means one thing now.
        val typedKey = keyOf(typed) + "→"
        return withFix(fix).copy(
            manualFixCounts = manualFixCounts.filterKeys { !it.startsWith(typedKey) },
            manualFixSeen = manualFixSeen.filterKeys { !it.startsWith(typedKey) },
        ).withoutKeptUndo(key) to fix
    }

    /** Remembers that the user answered (or dismissed) the question for this pair. */
    fun markAsked(typed: String, corrected: String): PersonalRules = copy(askedPairs = askedPairs + pairKey(typed, corrected))

    /**
     * Caps the table at [MAX_REVERT_ENTRIES]. The pair just written ([keep]) always stays, or a new pair
     * could never reach its second undo once the table is full; the rest keep the highest counts, and among
     * equal counts the most recent (later entries in the map).
     */
    private fun Map<String, Int>.trimmedCounts(keep: String): Map<String, Int> {
        if (size <= MAX_REVERT_ENTRIES) return this
        val others = entries.filter { it.key != keep }.withIndex()
            .sortedWith(compareByDescending<IndexedValue<Map.Entry<String, Int>>> { it.value.value }.thenByDescending { it.index })
            .take(MAX_REVERT_ENTRIES - 1)
            .sortedBy { it.index }
            .map { it.value.toPair() }
        return (others + (keep to getValue(keep))).toMap()
    }

    companion object {
        const val CURRENT_VERSION = 1
        const val ASK_AFTER_REVERTS = 2
        private const val MAX_REVERT_ENTRIES = 500
        const val MAX_CONTEXT_BLOCKS = 500
        /** Kept undos of one correction before it is switched off everywhere ([confirmUndo]). */
        const val STOP_AFTER_KEPT_UNDOS = 3
        /** Kept undos of a learned My correction before it is forgotten. */
        const val FORGET_LEARNED_AFTER = 2

        /** Kept undos of a capital after which the word is left as typed ([confirmCapitalKept]). */
        const val KEEP_CASE_AFTER = 2
        /** A kept-undo count this old starts over: three slips of the thumb in a year are not a pattern. */
        const val KEPT_UNDO_FORGET_AFTER_MS = 60L * 24 * 60 * 60 * 1000
        private const val MAX_KEPT_COUNT = 1_000

        /** Whether [mode] is a choice [rule] can take: Auto for any rule, Careful for one that may turn careful. */
        fun isUsableRuleMode(rule: CorrectionRule, mode: String): Boolean = when (mode) {
            RuleCaution.MODE_AUTO -> true
            RuleCaution.MODE_CAREFUL -> rule.mayTurnCareful
            else -> false
        }
        private const val SPOT_SEPARATOR = "\u0000"
    }
}

/**
 * What [PersonalRules.confirmUndo] made of a kept undo: the new [rules], the learned "never change" it added
 * ([stopped]) and the learned My correction it dropped ([forgot]), each null when that did not happen.
 */
data class ConfirmedUndo(val rules: PersonalRules, val stopped: NeverChange? = null, val forgot: Fix? = null)

private fun Fix.trimmed() = copy(typed = tidy(typed), meant = tidy(meant))

/** Trimmed, every run of spaces (no-break and other Unicode spaces included) made one plain space. */
private fun tidy(text: String) = text.trim().replace(WHITESPACE, " ")

/** Longest typed or meant text a fix may hold. A fix is a word or a short phrase, never a paragraph. */
const val MAX_FIX_LENGTH = 100

/**
 * Whether [typed] → [meant] can be saved as a fix: both filled in, and different once spaces are tidied
 * the way a saved fix tidies them. The settings dialog asks this, so it never offers Save for a fix that
 * [PersonalRules.withFix] would refuse (for example "fey  wild" → "fey wild").
 */
fun isUsableFix(typed: String, meant: String): Boolean =
    typed.isNotBlank() && meant.isNotBlank() && tidy(typed) != tidy(meant) &&
        typed.length <= MAX_FIX_LENGTH && meant.length <= MAX_FIX_LENGTH &&
        // No line breaks, tabs or other control characters: from a file, they would land in every text.
        typed.none { it.isISOControl() } && meant.none { it.isISOControl() }
private fun NeverChange.trimmed() = copy(typed = typed.trim(), blocked = blocked.trim())

// \s alone is ASCII-only on the JVM: a no-break space (which some keyboards and pastes produce) must count.
private val WHITESPACE = Regex("[\\s\\p{Z}]+")

/** Every apostrophe look-alike phones and pastes produce, read as the straight one. */
private val APOSTROPHES = Regex("[\u2019\u2018\u02BC\uFF07]")

/**
 * The form words are compared in: trimmed, single-spaced, lower case, with the curly apostrophe phones
 * type (’) read as the straight one ('), so "Ba’al" and "Ba'al" are the same word.
 */
fun keyOf(word: String): String =
    java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFC)
        .trim().replace(WHITESPACE, " ").replace(APOSTROPHES, "'")
        // The Turkish dotted capital İ lower-cases to two characters ("i" + a dot); read it as "i".
        .replace('İ', 'i')
        .lowercase()

/** Key for a typed → corrected pair. */
fun pairKey(typed: String, corrected: String): String = keyOf(typed) + "→" + keyOf(corrected)
