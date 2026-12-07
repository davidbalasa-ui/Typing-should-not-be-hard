package com.typebetter.personal

/**
 * The "spot" a correction happened in, for [ContextBlock]: the word right in front of it. Read the same way
 * where a correction is taken back (the ↶ chip) and where one is about to be made (Space, a glide, the next-word
 * check), so a block recorded at one is found by the other.
 */
object ContextBlocks {
    /**
     * The word [front] ends in, as written (compared in [keyOf] form), when only spaces separate it from the word that follows; ""
     * when [front] is empty or ends in anything else (a line break, punctuation): the start of a sentence, a
     * line or a clause, which counts as a spot of its own.
     *
     * [front] is the text in front of the corrected word, of any length; only its end is read.
     */
    fun wordBefore(front: CharSequence): String {
        var end = front.length
        while (end > 0 && (front[end - 1] == ' ' || front[end - 1] == ' ')) end--
        if (end == front.length && end > 0) return "" // no space in between: not a separate word
        var start = end
        while (start > 0 && isWordChar(front[start - 1])) start--
        if (start == end) return ""
        return front.substring(start, end)
    }

    private fun isWordChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '\'' || c == '’' || c == '-' || Character.getType(c) == Character.NON_SPACING_MARK.toInt()
}
