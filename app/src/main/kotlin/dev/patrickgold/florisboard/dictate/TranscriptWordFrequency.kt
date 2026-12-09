/*
 * TypeBetter: the dictionary look-up behind putting My words back into a dictation.
 */

package dev.patrickgold.florisboard.dictate

import android.content.Context
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import kotlin.math.roundToInt

/**
 * The English dictionary's frequency of a word (128..255), or null when it does not know the word; the
 * whole function is null when there is nothing to ask. [com.typebetter.personal.HeardNameFixer] uses it
 * to tell a real word from a misheard name, so its sound rules, which are English, only ever run on an
 * English dictation: when the keyboard's language is English and the dictation language is English or
 * left to the model ([DictateLanguages.DETECT]).
 *
 * Only if the keyboard is already up, as [transcriptTighteningSymbols] explains; a shared file or a watch
 * request without one gets My fixes alone.
 */
internal fun Context.englishWordFrequency(dictationLanguage: String): ((String) -> Int?)? = runCatching {
    val language = dictationLanguage.trim().lowercase()
    if (language.isNotEmpty() && language != DictateLanguages.DETECT && !language.startsWith("en")) return null
    val nlp = nlpManager()
    val subtypes = subtypeManager()
    if (!nlp.isInitialized() || !subtypes.isInitialized()) return null
    val subtype = subtypes.value.activeSubtype
    if (subtype.primaryLocale.language != "en") return null
    val manager = nlp.value
    // TypeBetter usage ranking: a word this user says or writes all the time counts as common here, so a
    // dictation never turns it into a sound-alike name.
    val usage = runCatching { manager.usageBoostsFor(subtype) }.getOrDefault(com.typebetter.personal.WordUsage.NO_BOOST)
    val lookup: (String) -> Int? = { word ->
        val f = runCatching { manager.getFrequencyForWord(subtype, word) }.getOrDefault(0.0)
        if (f > 0.0) (if (usage(word) > 0.0) 255 else (f * 255).roundToInt()) else null
    }
    // A dictionary that is not there answers 0 for everything, which would read every word as unknown
    // and so as safe to replace. "the" is in every English list: no answer for it, no fixing.
    if (lookup("the") == null) return null
    lookup
}.getOrNull()

/**
 * Whether a dictation in [dictationLanguage] about to be written counts toward the usage ranking: asked before
 * the commit, while the field it goes into is still the active one (after an auto-enter it may be gone).
 * Counted against the keyboard's dictionary, so only when the dictation is in that language (or the model was
 * left to detect it): German dictated over an English keyboard is not English usage.
 */
internal fun Context.dictatedWordsAreCounted(dictationLanguage: String): Boolean = runCatching {
    val nlp = nlpManager()
    val subtypes = subtypeManager()
    if (!nlp.isInitialized() || !subtypes.isInitialized()) return false
    val language = dictationLanguage.trim().lowercase()
    val keyboardLanguage = subtypes.value.activeSubtype.primaryLocale.language.lowercase()
    if (language.isNotEmpty() && language != DictateLanguages.DETECT && !language.startsWith(keyboardLanguage)) return false
    nlp.value.wordUsageIsCounted()
}.getOrDefault(false)

/**
 * TypeBetter usage ranking: the everyday words of a dictation that reached the field count as used, like typed
 * ones, so a word said often also leads when it is typed or swiped. The caller has asked
 * [dictatedWordsAreCounted] before the commit and skips sensitive fields.
 */
internal fun Context.noteDictatedWords(text: String) {
    runCatching {
        val nlp = nlpManager()
        if (!nlp.isInitialized()) return
        nlp.value.noteWordUsage(text, allowedBefore = true)
    }
}
