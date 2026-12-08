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
        return copy(neverChange = rest + entry.trimmed(), fixes = fixesLeft, askedPairs = askedPairs + entry.key)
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
        val updated = copy(
            revertCounts = (revertCounts + (key to count)).trimmedCounts(keep = key),
            askedPairs = if (ask) askedPairs + key else askedPairs,
        )
        return updated to ask
    }

    /**
     * Notes that the user changed the finished word [typed] into [fixed] by hand ([ManualFixes]).
     *
     * On the [ManualFixes.LEARN_AFTER]th time the pair becomes a learned My correction and that fix is
     * returned; otherwise null. [typedIsWord] says the dictionary knows [typed] (`fox` for fix): such a fix
     * only puts the meant word first ([FixMode.SUGGEST]), because swapping a real word every time would
     * break the sentences where it was meant. A count older than [ManualFixes.FORGET_AFTER_MS] starts over.
     * Nothing is learned over a fix already on the list (the user's
     * own wins, and a learned one is not flipped back and forth) or against a "Never change" for the pair.
     */
    fun recordManualFix(typed: String, fixed: String, typedIsWord: Boolean, now: Long = 0L): Pair<PersonalRules, Fix?> {
        if (!ManualFixes.isLearnablePair(typed, fixed)) return this to null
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
        ) to fix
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
        private const val SPOT_SEPARATOR = "\u0000"
    }
}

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
