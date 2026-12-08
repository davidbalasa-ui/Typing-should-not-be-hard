package com.typebetter.personal

/**
 * Applies My fixes to a finished dictation transcript.
 *
 * Only [FixMode.AUTO] fixes run here: a transcript has no suggestion strip to offer a [FixMode.SUGGEST]
 * word in, and swapping a real word ("silos") behind the user's back is exactly what that mode exists
 * to prevent. Phrases ("fey wild" → Feywild) work here, unlike while typing, because the whole
 * transcript is known at once.
 *
 * Matching ignores case and respects word edges, so "nephron" is fixed but "nephrons" is not. Longer
 * phrases are tried first, so "weave maker" wins over a fix for "weave". The replacement keeps the
 * capitalisation of what was heard, as [CaseStyle] describes. Text that was already replaced is not
 * matched again by a later fix.
 */
class TranscriptFixer(private val rules: PersonalRules) {
    private val fixes: List<Pair<Regex, Fix>> = rules.fixes
        .filter { it.mode == FixMode.AUTO && it.typed.isNotBlank() && it.meant.isNotBlank() }
        .sortedByDescending { keyOf(it.typed).length }
        .mapNotNull { fix ->
            // A straight and a curly apostrophe are the same letter to a listener.
            val words = keyOf(fix.typed).split(' ').map { word ->
                word.split('\'', '\u2019', '\u2018', '\u02BC', '\uFF07').joinToString("['\u2019\u2018\u02BC\uFF07]") { Regex.escape(it) }
            }
            // Between the words of a phrase, any run of spaces; around it, no letter or digit.
            val core = words.joinToString("[\\s\\p{Z}]+")
            // Combining marks count as part of a word: "cafe" must not match inside "café" typed as e + accent.
            runCatching { Regex("(?<![\\p{L}\\p{N}\\p{M}])$core(?![\\p{L}\\p{N}\\p{M}])", RegexOption.IGNORE_CASE) }
                .getOrNull()?.let { it to fix }
        }

    val isEmpty: Boolean get() = fixes.isEmpty()

    fun apply(input: String): String = applyTracked(input).text

    /**
     * [apply], also saying which words changed ([TranscriptChange]), for the ↶ chip after a dictation. A fix taken
     * back there after the same word in front ([PersonalRules.isBlockedAt]) is not made.
     */
    fun applyTracked(input: String): FixedTranscript {
        if (input.isEmpty() || fixes.isEmpty()) return FixedTranscript(input)
        // The patterns are built from NFC keys, so the transcript is matched in NFC too.
        val text = java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFC)
        // Work on spans so a replaced word is never rewritten by a second rule.
        val taken = BooleanArray(text.length)
        val replacements = mutableListOf<Triple<Int, Int, String>>()
        for ((regex, fix) in fixes) {
            for (match in regex.findAll(text)) {
                val range = match.range
                if ((range.first..range.last).any { taken[it] }) continue
                val replacement = CaseStyle.apply(match.value, fix.meant)
                if (replacement == match.value) continue
                // Never change everywhere; a spot taken back with the ↶ chip is checked as the text is built.
                if (rules.isBlocked(match.value, replacement)) continue
                for (i in range) taken[i] = true
                replacements += Triple(range.first, range.last + 1, replacement)
            }
        }
        return TranscriptChanges.replace(text, replacements) { heard, written, spot -> rules.isBlockedAt(heard, written, spot) }
    }
}
