package com.typebetter.keyboard

import android.content.Context
import com.typebetter.personal.ContextBlocks
import com.typebetter.personal.CorrectionRule
import com.typebetter.personal.StripOffer
import com.typebetter.personal.word
import com.typebetter.personal.keyOf
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.lib.devtools.flogError

/**
 * Where TypeBetter's rules meet the keyboard's suggestion list. Called from `NlpManager`, kept here so
 * the upstream file only gains a few lines.
 */
object TypeBetterSuggestions {
    /**
     * Runs the personal rules over the keyboard's suggestions for the word being typed ([typed]).
     * Never throws: if anything goes wrong, the keyboard's own suggestions are returned unchanged.
     *
     * @param isDictionaryWord whether a word (given in lower case) is in the keyboard's dictionary.
     */
    suspend fun shape(
        typed: String,
        stock: List<SuggestionCandidate>,
        /** The keyboard's "Auto-correct" setting; off means no TypeBetter rule swaps a word on Space. */
        autoCorrect: Boolean,
        /** The word in front of [typed] ([wordBeforeComposing]), for corrections taken back there with the ↶ chip. */
        wordBefore: String? = null,
        isDictionaryWord: suspend (String) -> Boolean,
    ): List<SuggestionCandidate> {
        if (typed.isBlank()) return stock
        // A rule taken back too often only offers its fix now ([RuleCaution]): still in the strip, never swapped
        // in by Space. The provider already holds these back; this is the backstop for any other source. The
        // user's own corrections, added below, are never held back. Also what is returned if the rules fail.
        val careful = carefulRuleIds()
        val held = if (careful.isEmpty()) stock else stock.map { c ->
            if (c is WordSuggestionCandidate && c.isEligibleForAutoCommit && c.rule in careful) {
                c.copy(isEligibleForAutoCommit = false)
            } else {
                c
            }
        }
        return try {
            val key = keyOf(typed)
            // Asked once, here, because the rules run synchronously and only ever ask about the typed word.
            val typedIsCommon = try {
                isDictionaryWord(key)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                true
            }
            val entries = PersonalWords.typingRules().apply(
                typed = typed,
                stock = held,
                textOf = { it.text.toString() },
                autoCommitOf = { it.isEligibleForAutoCommit },
                isCommonWord = { it == key && typedIsCommon },
                autoCorrect = autoCorrect,
                wordBefore = wordBefore,
            )
            entries.map { entry ->
                val original = entry.stock
                // Chosen by one of the user's own rules (a My correction, a My word): counted as theirs, even where
                // the keyboard's own guess was the same word.
                val mine = entry.autoCommit && entry.origin != com.typebetter.personal.TypingRules.Origin.STOCK
                when {
                    mine && original is WordSuggestionCandidate && original.rule != CorrectionRule.MINE.id ->
                        original.copy(isEligibleForAutoCommit = true, rule = CorrectionRule.MINE.id)
                    original != null && original.isEligibleForAutoCommit == entry.autoCommit -> original
                    // Made eligible here: one of the user's own rules chose it.
                    original is WordSuggestionCandidate -> original.copy(
                        isEligibleForAutoCommit = entry.autoCommit,
                        rule = if (entry.autoCommit) CorrectionRule.MINE.id else original.rule,
                    )
                    original != null -> WordSuggestionCandidate(
                        text = original.text,
                        secondaryText = original.secondaryText,
                        confidence = original.confidence,
                        isEligibleForAutoCommit = entry.autoCommit,
                        isEligibleForUserRemoval = original.isEligibleForUserRemoval,
                        sourceProvider = original.sourceProvider,
                        isLearned = original.isLearned,
                        rule = CorrectionRule.MINE.id.takeIf { entry.autoCommit },
                    )
                    else -> WordSuggestionCandidate(
                        text = entry.text,
                        confidence = 1.0,
                        isEligibleForAutoCommit = entry.autoCommit,
                        // A long-press on one of these adds it to My words (already there: says so).
                        isEligibleForUserRemoval = false,
                        sourceProvider = null,
                        rule = CorrectionRule.MINE.id.takeIf { entry.autoCommit },
                    )
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A newer keystroke replaced this request; stop instead of finishing stale work.
            throw e
        } catch (e: Exception) {
            flogError { "TypeBetter: rules failed for a suggestion, keeping the keyboard's own: $e" }
            held
        }
    }

    /**
     * The automatic My fix for [typed] as a candidate Space may commit, or null (see
     * [com.typebetter.personal.TypingRules.autoFixFor]). Cheap and synchronous: safe on the typing path.
     * Never throws.
     */
    fun personalFixNow(typed: String, autoCorrect: Boolean, wordBefore: String? = null): WordSuggestionCandidate? {
        if (typed.isBlank()) return null
        val meant = try {
            // Rules only: a fix never depends on My words, and building them can read the database.
            com.typebetter.personal.TypingRules(PersonalWords.rules.value, emptyList()).autoFixFor(typed, autoCorrect, wordBefore)
        } catch (e: Exception) {
            flogError { "TypeBetter: rules failed for a word, keeping it as typed: $e" }
            null
        } ?: return null
        return WordSuggestionCandidate(
            text = meant,
            confidence = 1.0,
            isEligibleForAutoCommit = true,
            isEligibleForUserRemoval = false,
            sourceProvider = null,
            rule = CorrectionRule.MINE.id,
        )
    }

    /** The ids of the rules that only offer their fixes now ([LearningStatsStore.carefulRules]). Never throws. */
    fun carefulRuleIds(): Set<String> = try {
        LearningStatsStore.carefulRules(PersonalWords.rules.value.ruleModes).mapTo(HashSet()) { it.id }
    } catch (e: Exception) {
        flogError { "TypeBetter: could not read which rules are careful: $e" }
        emptySet()
    }

    /** Whether [rule]'s fixes are only offered now, never made by themselves. */
    fun isCareful(rule: CorrectionRule): Boolean = rule.id in carefulRuleIds()

    /**
     * The word in front of the word being typed ([composing], which [textBefore] ends in), read the way the ↶ chip
     * records it ([ContextBlocks.wordBefore]). Used where a correction is made and where one is taken back, so
     * the two agree.
     */
    fun wordBeforeComposing(textBefore: CharSequence, composing: CharSequence): String {
        val front = if (composing.isNotEmpty() && textBefore.endsWith(composing)) {
            textBefore.subSequence(0, textBefore.length - composing.length)
        } else {
            textBefore
        }
        return ContextBlocks.wordBefore(front)
    }

    /** [whole] ends in the word [part] after a separator ("well-known" and "known"). */
    private fun isWordEnd(whole: String, part: String): Boolean =
        whole.length > part.length && whole.endsWith(part) && !whole[whole.length - part.length - 1].isLetterOrDigit()

    /** Word slots the classic strip shows; the offers go at its end so they stay visible there. */
    private const val VISIBLE_SLOTS = 3

    /**
     * Puts the pending one-tap offers among [candidates], in the last visible slot. Offers end as soon as the next word is
     * started or another field is opened, and are never shown in a password or incognito field. While the
     * offered word itself is still the composing text (the moment between finishing it and the space
     * landing), the offer stays.
     */
    fun withOffers(
        candidates: List<SuggestionCandidate>,
        composingText: String,
        isPrivateField: Boolean,
        context: Context,
    ): List<SuggestionCandidate> {
        val offers = PersonalWords.offers.value
        if (offers.isEmpty()) return candidates
        val composing = composingText.trim()
        // The ↶ chip and the offers its tap brings stay at the word the cursor stood at (after a dictation its last
        // word); a strip worked out for a word as typed can land late, so that word still counts for the chip.
        val anchor = PersonalWords.anchorOf(offers)
        // Loosely: the keyboard and the editor may split a word like "well-known" differently.
        val atAnchor = anchor != null && keyOf(anchor).isNotEmpty() && keyOf(composing).isNotEmpty() &&
            (keyOf(composing) == keyOf(anchor) || isWordEnd(keyOf(composing), keyOf(anchor)) ||
                isWordEnd(keyOf(anchor), keyOf(composing)))
        val stillOnWord = composing.isEmpty() || atAnchor ||
            offers.all { keyOf(it.word) == keyOf(composing) || (it is StripOffer.Undo && keyOf(it.typed) == keyOf(composing)) }
        if (!stillOnWord || isPrivateField) {
            PersonalWords.dropStaleOffers(offers)
            return candidates
        }
        val offered = offers.filterIsInstance<StripOffer.AddWord>().map { it.word }.toSet()
        val kept = candidates.filterNot { it.text.toString() in offered }
        // The offers take the last of the three visible slots, not the first: a finger already on its way
        // to the first suggestion when an offer arrives must still get that suggestion, not "+ word".
        val before = (VISIBLE_SLOTS - offers.size).coerceAtLeast(0)
        return kept.take(before) + offers.map { PersonalOfferCandidate(it, context) } + kept.drop(before)
    }
}
