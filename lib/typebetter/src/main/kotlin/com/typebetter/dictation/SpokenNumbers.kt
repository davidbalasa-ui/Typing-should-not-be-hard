/*
 * TypeBetter — numbers a dictation spells out, written as digits.
 *
 * David, 2026-12-12: "When I talk, it always makes the words for numbers and spells them out. I never spell
 * the numbers. I always type them." Parakeet writes "twenty five", Whisper often does too; SenseVoice already
 * has its own switch (useInverseTextNormalization). This puts every engine's transcript in the same shape.
 */

package com.typebetter.dictation

/**
 * Spoken English numbers → digits ("inverse text normalization"), on a finished dictation:
 *
 * - cardinals: "twenty five" → 25, "three hundred and two" → 302, "twenty five thousand" → 25,000,
 *   "five million" → 5 million
 * - ordinals: "twenty first" → 21st, "tenth" → 10th; first…ninth only next to a month ("May first" → May 1st),
 *   since "first I went" and "wait a second" are words
 * - times: "three thirty" → 3:30, "seven pm" → 7 PM, "ten oh five a.m." → 10:05 AM, "six o'clock" → 6 o'clock
 * - years: "nineteen eighty four" → 1984, "twenty twenty six" → 2026
 * - decimals, percents, money: "three point one four" → 3.14, "fifty percent" → 50%, "twenty dollars and
 *   fifty cents" → $20.50, "ten euros" → €10
 * - digit runs (phone numbers, codes): "five five five one two three four" → 5551234
 *
 * "one" on its own stays a word ("no one", "one of them", "the one"): it becomes 1 only as part of a number,
 * with a unit (1%, $1, 1 PM), after a word like "number"/"page"/"step", or next to another number ("one or
 * two" → 1 or 2). Fractions stay words ("two thirds", "one and a half").
 *
 * Plain Kotlin, no Android: the caller decides when (English dictation, the setting on, not a password field).
 */
object SpokenNumbers {

    /**
     * [text] with its spelled-out numbers as digits. Phrases in [keep] (the user's own mappings, My fixes and
     * My words, such as "Twenty One Pilots") are left as said wherever they appear, so the steps after this
     * one still find them.
     */
    fun toDigits(text: String, keep: Collection<String> = emptyList()): String {
        if (text.isEmpty()) return text
        val spelled = if (NUMBER_WORD.containsMatchIn(text)) Converter(text, keptRanges(text, keep)).run() else text
        return digitUnits(spelled)
    }

    /**
     * For a dictation whose language the model detected: true when it reads as English, judged by English-only
     * function words, so a Dutch "ten slotte" or a German "die neun" is not read as English numbers.
     */
    fun looksEnglish(text: String): Boolean {
        val words = WORD.findAll(text).map { it.value.lowercase().replace('’', '\'') }
            .filterNot { it in NEUTRAL }.toList()
        // "Twenty five", "fifty percent", "three thirty apples": too few other words to tell, and said in English.
        if (words.size <= 2) return true
        val english = words.count { it in ENGLISH_ONLY }
        return english >= 1 && english * 8 >= words.size.coerceAtMost(40)
    }

    private val NEUTRAL by lazy {
        UNITS.keys + TEENS.keys + TENS.keys + ORDINALS.keys + ORDINAL_SCALES.keys + SCALES.keys +
            setOf("hundred", "a", "and", "point", "oh", "o", "percent", "per", "cent", "cents", "dollar", "dollars",
                "euro", "euros", "o'clock", "am", "pm", "p", "m")
    }

    private val ENGLISH_ONLY = setOf(
        "the", "and", "you", "i", "is", "are", "was", "were", "have", "has", "with", "this", "that", "what",
        "it's", "i'm", "i'll", "don't", "can't", "my", "your", "we", "they", "of", "to", "at", "for", "be", "it",
        "on", "me", "will", "would", "about", "there", "their", "just", "get", "got", "need", "want", "please",
        "how", "when", "where", "why", "who", "our", "them", "these", "those", "from", "by", "or", "if", "not",
    )

    private fun keptRanges(text: String, keep: Collection<String>): List<IntRange> {
        if (keep.isEmpty()) return emptyList()
        val ranges = ArrayList<IntRange>()
        for (phrase in keep) {
            val p = phrase.trim()
            if (p.isEmpty() || !NUMBER_WORD.containsMatchIn(p)) continue
            val r = runCatching {
                Regex("(?<![A-Za-z'’])" + Regex.escape(p) + "(?![A-Za-z'’])", RegexOption.IGNORE_CASE)
            }.getOrNull() ?: continue
            r.findAll(text).forEach { ranges += it.range }
        }
        return ranges
    }

    // ---- vocabulary -------------------------------------------------------------------------------------

    private val UNITS = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
    )
    private val TEENS = mapOf(
        "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
    )
    private val TENS = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
    )
    private val SCALES = mapOf(
        "thousand" to 1_000L, "million" to 1_000_000L, "billion" to 1_000_000_000L, "trillion" to 1_000_000_000_000L,
    )
    private val ORDINALS = mapOf(
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4, "fifth" to 5, "sixth" to 6, "seventh" to 7,
        "eighth" to 8, "ninth" to 9, "tenth" to 10, "eleventh" to 11, "twelfth" to 12, "thirteenth" to 13,
        "fourteenth" to 14, "fifteenth" to 15, "sixteenth" to 16, "seventeenth" to 17, "eighteenth" to 18,
        "nineteenth" to 19, "twentieth" to 20, "thirtieth" to 30, "fortieth" to 40, "fiftieth" to 50,
        "sixtieth" to 60, "seventieth" to 70, "eightieth" to 80, "ninetieth" to 90,
    )
    private val ORDINAL_SCALES = mapOf(
        "hundredth" to 100L, "thousandth" to 1_000L, "millionth" to 1_000_000L, "billionth" to 1_000_000_000L,
    )
    private val MONTHS = setOf(
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october",
        "november", "december", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
    )
    /** Plural fractions after a small number keep the whole phrase in words: "two thirds", "three quarters". */
    private val FRACTIONS = setOf(
        "half", "halves", "third", "thirds", "quarter", "quarters", "fourths", "fifths", "sixths", "sevenths",
        "eighths", "ninths", "tenths",
    )
    /** Words after which a lone "one" is a label, not a pronoun: "page one", "step one", "number one". */
    private val ONE_LABELS = setOf(
        "number", "page", "chapter", "step", "room", "level", "version", "grade", "size", "gate", "line",
        "floor", "round", "part", "season", "episode", "volume", "unit", "table", "row", "item", "option",
        "question", "day", "week", "phase", "stage", "lane", "track", "verse", "act", "scene", "figure", "slide",
        "channel", "plan", "apartment", "suite", "seat", "class", "type", "zone", "rule", "game", "match",
    ) // not "no" ("no one") or "point" ("at one point")
    /** Words that count what a number before them counts: "three twenty dollar bills" is not 3:20. */
    private val COUNTED = setOf(
        "year", "years", "dollar", "dollars", "buck", "bucks", "cent", "cents", "euro", "euros", "pound", "pounds",
        "percent", "minute", "minutes", "hour", "hours", "day", "days", "week", "weeks", "month", "months",
        "second", "seconds", "people", "person", "times", "mile", "miles", "kilo", "kilos", "foot", "feet",
        "inch", "inches", "meter", "meters", "metre", "metres", "kids", "pages", "items", "bills", "units",
    )
    /** After "thirty second": a length of time ("a thirty second ad"), not the 32nd. */
    private val DURATION_NOUNS = setOf(
        "ad", "ads", "delay", "delays", "clip", "clips", "video", "videos", "break", "breaks", "spot", "spots",
        "commercial", "commercials", "countdown", "pause", "window", "wait", "gap", "timer", "interval",
        "intervals", "mark", "limit", "rule", "warning", "intro", "preview", "sprint", "plank", "hold",
    )
    /** Words that, said before an hour, make "five oh five" a time rather than a code. */
    private val TIME_LEADS = setOf("at", "by", "around", "until", "till", "til", "before", "after", "from", "since", "about")
    private val CONNECTORS = setOf("or", "to", "through", "thru")

    private val NUMBER_WORD = Regex(
        "\\b(?:" + (UNITS.keys + TEENS.keys + TENS.keys + ORDINALS.keys + ORDINAL_SCALES.keys + SCALES.keys + listOf("hundred")).joinToString("|") + ")\\b",
        RegexOption.IGNORE_CASE,
    )
    private val WORD = Regex("[A-Za-z][A-Za-z'’]*")
    private val AM_PM = Regex("\\s*([ap])(\\.\\s?m\\b\\.?|\\s?m\\b)", RegexOption.IGNORE_CASE)

    // ---- the parse ------------------------------------------------------------------------------------

    private class Word(val text: String, val start: Int, val end: Int) {
        val lower: String = text.lowercase().replace('’', '\'')
    }

    private class Parsed(
        val value: Long,
        /** Index of the first word after the number. */
        val end: Int,
        val words: Int,
        val ordinal: Boolean,
        /** Said with "hundred" or a scale word: never a time, year or digit run. */
        val big: Boolean,
        /** The scale word the number ends on ("five million": 1,000,000), 0 when it ends on something else. */
        val endScale: Long,
        /** The first hundred or scale word it says (100, 1,000 …), 0 for none. */
        val firstBig: Long,
        /** The biggest scale word it says, 0 for none. */
        val topScale: Long,
    )

    private class Converter(private val text: String, kept: List<IntRange>) {
        private val words = WORD.findAll(text).map { Word(it.value, it.range.first, it.range.last + 1) }.toList()
        private val n = words.size
        /** Words inside a phrase the user keeps as said. */
        private val keptWord = BooleanArray(n) { i -> kept.any { words[i].start <= it.last && words[i].end > it.first } }
        private val converted = BooleanArray(n)
        private val edits = ArrayList<Triple<Int, Int, String>>()

        private fun gap(i: Int): String = text.substring(words[i - 1].end, words[i].start)

        /** Word [i] continues a number phrase from [i]-1: a space between, or a hyphen ("twenty-five"). */
        private fun joins(i: Int): Boolean {
            if (i <= 0 || i >= n) return false
            val g = gap(i)
            return g == "-" || (g.isNotEmpty() && g.isBlank())
        }

        /** Word [i] follows [i]-1 with only a space between: for context words such as "percent". */
        private fun spaced(i: Int): Boolean {
            if (i <= 0 || i >= n) return false
            val g = gap(i)
            return g.isNotEmpty() && g.isBlank()
        }

        private fun next(i: Int): String? = if (spaced(i)) words[i].lower else null
        private fun prev(i: Int): String? = if (spaced(i)) words[i - 1].lower else null

        private fun parse(start: Int): Parsed? {
            if (start >= n || keptWord[start]) return null
            var j = start
            var total = 0L
            var current = 0L
            var lastScale = Long.MAX_VALUE
            var hundredUsed = false
            var tensUsed = false
            var unitUsed = false
            var big = false
            var ordinal = false
            var endScale = 0L
            var firstBig = 0L
            var topScale = 0L
            if (words[j].lower == "a" && joins(j + 1) && words[j + 1].lower.let { it == "hundred" || it == "thousand" }) {
                current = 1
                j++
            }
            while (j < n) {
                if (j > start && (!joins(j) || keptWord[j])) break
                val w = words[j].lower
                val small = UNITS[w] ?: TEENS[w] ?: TENS[w] ?: ORDINALS[w]
                val scale = SCALES[w] ?: ORDINAL_SCALES[w]?.takeIf { it >= 1_000L }
                when {
                    w == "and" -> {
                        val after = if (spaced(j + 1)) words[j + 1].lower else null
                        val afterSmall = after != null && (UNITS[after] ?: TEENS[after] ?: TENS[after] ?: ORDINALS[after]) != null
                        // "five hundred and six hundred": the and starts a second number.
                        if (big && !tensUsed && !unitUsed && afterSmall && after != "zero" &&
                            !startsNewNumber(j + 1, hundredUsed, lastScale)
                        ) { j++; continue }
                        break
                    }
                    w == "hundred" || w == "hundredth" -> {
                        if (current !in 1..99 || hundredUsed) break
                        current *= 100
                        hundredUsed = true; tensUsed = false; unitUsed = false; big = true; endScale = 100
                        if (firstBig == 0L) firstBig = 100
                        if (topScale < 100) topScale = 100
                        j++
                        if (w == "hundredth") { ordinal = true; break }
                        continue
                    }
                    scale != null -> {
                        if (current <= 0 || scale >= lastScale) break
                        total += current * scale
                        current = 0; lastScale = scale
                        hundredUsed = false; tensUsed = false; unitUsed = false; big = true; endScale = scale
                        if (firstBig == 0L) firstBig = scale
                        if (topScale < scale) topScale = scale
                        j++
                        if (ORDINAL_SCALES.containsKey(w)) { ordinal = true; break }
                        continue
                    }
                    small == null -> break
                    // "five hundred six hundred", "two thousand three thousand": two numbers, not 506 hundred.
                    big && !tensUsed && !unitUsed && startsNewNumber(j, hundredUsed, lastScale) -> break
                    small == 0 -> {
                        if (j != start) break
                        j++
                        break
                    }
                    small < 10 -> {
                        if (unitUsed) break
                        current += small; unitUsed = true
                    }
                    small < 20 -> {
                        if (unitUsed || tensUsed) break
                        current += small; unitUsed = true
                    }
                    else -> {
                        if (unitUsed || tensUsed) break
                        current += small; tensUsed = true
                    }
                }
                endScale = 0
                j++
                if (ORDINALS.containsKey(w)) { ordinal = true; break }
            }
            if (j == start || (j == start + 1 && words[start].lower == "a")) return null
            return Parsed(total + current, j, j - start, ordinal, big, endScale, firstBig, topScale)
        }

        /** The words from [j] say a number at least as big as the part already read: a second number. */
        private fun startsNewNumber(j: Int, hundredUsed: Boolean, lastScale: Long): Boolean {
            val q = parse(j) ?: return false
            if (!q.big) return false
            return q.topScale >= lastScale || (q.firstBig == 100L && hundredUsed)
        }

        private fun edit(fromWord: Int, toChar: Int, replacement: String) {
            edits += Triple(words[fromWord].start, toChar, replacement)
        }

        private fun markConverted(from: Int, toChar: Int) {
            var k = from
            while (k < n && words[k].start < toChar) { converted[k] = true; k++ }
        }

        /** The first word index at or after char [pos]. */
        private fun wordAt(pos: Int): Int {
            var k = 0
            while (k < n && words[k].start < pos) k++
            return k
        }

        fun run(): String {
            val loneOnes = ArrayList<Int>()
            var i = 0
            while (i < n) {
                val p = parse(i)
                if (p == null) {
                    // A code read out after a comma can start on "oh": "five five five, oh one two three".
                    i = if (words[i].lower.let { it == "oh" || it == "o" }) digitRun(i, StringBuilder(), i) ?: (i + 1) else i + 1
                    continue
                }
                val handled = handle(i, p, loneOnes)
                i = maxOf(handled, i + 1)
            }
            // "one or two", "three, two, one": a lone one beside a number written as digits goes with it.
            for (k in loneOnes) {
                if (converted[k]) continue
                val after = next(k + 1)
                if (after == "of" || after == "another") continue
                if (beside(k, -1) || beside(k, +1)) {
                    edits += Triple(words[k].start, words[k].end, "1")
                    converted[k] = true
                }
            }
            if (edits.isEmpty()) return text
            edits.sortBy { it.first }
            val out = StringBuilder()
            var at = 0
            for ((s, e, r) in edits) {
                if (s < at) continue
                out.append(text, at, s).append(r)
                at = e
            }
            return out.append(text, at, text.length).toString()
        }

        private fun beside(k: Int, dir: Int): Boolean {
            val m = k + dir
            if (m < 0 || m >= n) return false
            val g = if (dir < 0) gap(k) else gap(m)
            if (converted[m] && g.trim().let { it.isEmpty() || it == "," || it == "-" }) return true
            if (words[m].lower in CONNECTORS && (if (dir < 0) spaced(k) else spaced(m))) {
                val o = m + dir
                if (o in 0 until n && converted[o] && (if (dir < 0) spaced(m) else spaced(o))) return true
            }
            return false
        }

        /** Writes number [p] that starts at word [i]; returns the index of the first word after what it took. */
        private fun handle(i: Int, p: Parsed, loneOnes: MutableList<Int>): Int {
            val v = p.value
            val k = p.end
            val lastWord = words[k - 1]

            // Fractions stay words: "two thirds", "three quarters", "one and a half".
            if (!p.ordinal && !p.big && p.words == 1 && v <= 10) {
                val a = next(k)
                if (a != null && a in FRACTIONS) return k + 1
                if (a == "and" && next(k + 1) == "a" && next(k + 2).let { it == "half" || it == "quarter" }) return k + 3
            }

            if (p.ordinal) return ordinal(i, p)

            // Decimals: "three point one four" → 3.14, "two point five million" → 2.5 million.
            val atOnePoint = v == 1L && p.words == 1 && prev(i) == "at" // "at one point two people left"
            if (!atOnePoint && next(k) == "point" && k + 1 < n && spaced(k + 1) && isDigitWord(k + 1)) {
                val frac = StringBuilder()
                var j = k + 1
                while (j < n && spaced(j) && isDigitWord(j)) {
                    frac.append(UNITS[words[j].lower] ?: 0)
                    j++
                }
                var str = group(v) + "." + frac
                var endChar = words[j - 1].end
                val sc = next(j)
                if (sc != null && SCALES.containsKey(sc) && sc != "thousand") {
                    str += " $sc"; endChar = words[j].end; j++
                }
                return suffix(i, wordAt(endChar), endChar, str, decimal = true)
            }

            // Times: "three thirty" → 3:30, "seven pm" → 7 PM, "ten oh five a.m." → 10:05 AM.
            if (!p.big && p.words == 1 && v in 1..12) {
                time(i, k, v)?.let { return it }
            }

            // Years: "nineteen eighty four" → 1984, "twenty twenty six" → 2026, "nineteen oh five" → 1905.
            if (!p.big && p.words == 1 && v in 13..20 && spaced(k)) {
                val q = parse(k)
                if (q != null && !q.ordinal && !q.big && q.value in 10..99 && !countsSomething(q.end)) {
                    return suffix(i, q.end, words[q.end - 1].end, (v * 100 + q.value).toString())
                }
                if (next(k).let { it == "oh" || it == "o" } && spaced(k + 1) && isNonZeroDigit(k + 1) && !countsSomething(k + 2)) {
                    return suffix(i, k + 2, words[k + 1].end, (v * 100 + UNITS.getValue(words[k + 1].lower)).toString())
                }
            }

            // Digit runs: "five five five one two three four" → 5551234.
            if (!p.big && p.words == 1 && v <= 9) {
                digitRun(i, StringBuilder().append(v), k)?.let { return it }
            }

            val str = format(p)
            if (v == 1L && p.words == 1) {
                // "one" alone: a word unless a unit, a label or a neighbouring number says otherwise.
                val unit = next(k)
                val labelled = prev(i) in ONE_LABELS
                val unitAfter = unit != null && (unit == "percent" || unit == "per" && next(k + 1) == "cent" ||
                    unit == "dollar" || unit == "dollars" || unit == "euro" || unit == "euros" || unit == "cent")
                if (!labelled && !unitAfter) {
                    loneOnes += i
                    return k
                }
            }
            return suffix(i, k, lastWord.end, str)
        }

        /**
         * Single digits said one after another from word [j] on, behind [digits] already read from word [i]:
         * written as one run when there are at least three. Returns the word after the run, or null.
         */
        private fun digitRun(i: Int, digits: StringBuilder, from: Int): Int? {
            var j = from
            var real = digits.isNotEmpty()
            while (j < n && (j == i || spaced(j)) && !keptWord[j]) {
                val w = words[j].lower
                if (UNITS.containsKey(w) && !(spaced(j + 1) && words[j + 1].lower.let { it == "hundred" || SCALES.containsKey(it) })) {
                    digits.append(UNITS.getValue(w)); real = true
                } else if ((w == "oh" || w == "o") && spaced(j + 1) && isDigitWord(j + 1)) {
                    digits.append(0)
                } else break
                j++
            }
            // "oh oh oh no" is not 000: a run needs a digit said as a digit.
            if (digits.length < 3 || j == i || !real) return null
            val endChar = words[j - 1].end
            edit(i, endChar, digits.toString())
            markConverted(i, endChar)
            return j
        }

        /** Adds a %, $ or € the speaker said after the number, then writes it. */
        private fun suffix(i: Int, k: Int, endChar: Int, number: String, decimal: Boolean = false): Int {
            var str = number
            var end = endChar
            var j = k
            val w = next(j)
            when {
                w == "percent" -> { str += "%"; end = words[j].end; j++ }
                w == "per" && next(j + 1) == "cent" -> { str += "%"; end = words[j + 1].end; j += 2 }
                w == "dollars" || w == "dollar" || w == "bucks" -> {
                    end = words[j].end; j++
                    // "twenty dollars and fifty cents" → $20.50
                    if (!decimal && !str.contains(' ') && next(j) == "and" && spaced(j + 1)) {
                        val q = parse(j + 1)
                        if (q != null && !q.ordinal && !q.big && q.value in 0..99 && next(q.end).let { it == "cents" || it == "cent" }) {
                            str += "." + q.value.toString().padStart(2, '0')
                            end = words[q.end].end; j = q.end + 1
                        }
                    }
                    str = "$$str"
                }
                w == "euros" || w == "euro" -> { str = "€$str"; end = words[j].end; j++ }
            }
            edit(i, end, str)
            markConverted(i, end)
            return maxOf(j, wordAt(end))
        }

        private fun ordinal(i: Int, p: Parsed): Int {
            val k = p.end
            val v = p.value
            val last = words[k - 1].lower
            val month = isMonth(i - 1, spaced(i)) || (next(k) == "of" && isMonth(k + 1, spaced(k + 1)))
            if (p.words == 1 && v < 10 && !month) return k // "first I went", "wait a second", "a third"
            if (last == "second" && p.words > 1) {
                // "thirty-second ad", "thirty second delay": a length of time, not the 32nd ("my twenty second
            // birthday" is the 22nd).
                if (!month && (gap(k - 1) == "-" || next(k) in DURATION_NOUNS)) {
                    val before = v - 2
                    edit(i, words[k - 2].end, group(before))
                    markConverted(i, words[k - 2].end)
                    return k - 1
                }
            }
            val m100 = v % 100
            val suffix = if (m100 in 11..13) "th" else when (v % 10) { 1L -> "st"; 2L -> "nd"; 3L -> "rd"; else -> "th" }
            edit(i, words[k - 1].end, group(v) + suffix)
            markConverted(i, words[k - 1].end)
            return k
        }

        private fun time(i: Int, k: Int, hour: Long): Int? {
            var minutes: Long? = null
            var endWord = k
            if (spaced(k)) {
                val w = words[k].lower
                if (w == "o'clock") {
                    edit(i, words[k].end, "$hour o'clock")
                    markConverted(i, words[k].end)
                    return k + 1
                }
                val q = parse(k)
                if (q != null && !q.ordinal && !q.big && q.value in 10..59) {
                    minutes = q.value; endWord = q.end
                } else if ((w == "oh" || w == "o") && spaced(k + 1) && isNonZeroDigit(k + 1)) {
                    minutes = UNITS.getValue(words[k + 1].lower).toLong(); endWord = k + 2
                }
            }
            val afterNumber = words[endWord - 1].end
            val amPm = amPm(afterNumber)
            if (minutes != null && amPm == null && prev(i) !in TIME_LEADS && countsSomething(endWord)) {
                minutes = null // "three twenty dollar bills", "seven thirty-year-olds"
            }
            if (minutes != null) {
                // "five oh five" without am/pm or "at" is a room or a code: let the digit run have it,
                // or for ten to twelve, which a digit run does not start on, write the code here (1005).
                if (minutes < 10 && amPm == null && prev(i) !in TIME_LEADS) {
                    if (hour < 10) return null
                    edit(i, afterNumber, "${hour}0$minutes")
                    markConverted(i, afterNumber)
                    return endWord
                }
                val str = "$hour:" + minutes.toString().padStart(2, '0') + (amPm?.let { " " + it.second } ?: "")
                val end = amPm?.first ?: afterNumber
                edit(i, end, str)
                markConverted(i, end)
                return wordAt(end)
            }
            if (amPm != null) {
                edit(i, amPm.first, "$hour ${amPm.second}")
                markConverted(i, amPm.first)
                return wordAt(amPm.first)
            }
            return null
        }

        /** "pm", "p.m.", "P.M." right after char [pos]: (end char, "AM"/"PM" plus a kept full stop). */
        private fun amPm(pos: Int): Pair<Int, String>? {
            val m = AM_PM.find(text, pos)?.takeIf { it.range.first == pos } ?: return null
            val raw = m.value.trim()
            val dotted = raw.contains('.')
            // A plain "am" is the verb when "I" follows ("seven am I late"); "a m" with a space only with dots.
            if (!dotted && raw.lowercase() == "am") {
                val rest = text.substring(m.range.last + 1).trimStart()
                if (rest.startsWith("I ") || rest == "I" || rest.startsWith("I?") || rest.startsWith("i ")) return null
            }
            if (!dotted && raw.contains(' ')) return null
            var label = if (m.groupValues[1].lowercase() == "a") "AM" else "PM"
            // "at 7 p.m." ending a sentence: its last dot was also the full stop.
            if (raw.endsWith(".")) {
                val rest = text.substring(m.range.last + 1)
                if (rest.isEmpty() || (rest.first().isWhitespace() && rest.trimStart().firstOrNull()?.isUpperCase() == true)) {
                    label += "."
                }
            }
            return (m.range.last + 1) to label
        }

        /** Word [j] names a month; "may" and "march" only with a capital, as they are verbs too. */
        private fun isMonth(j: Int, adjacent: Boolean): Boolean {
            if (!adjacent || j !in 0 until n) return false
            val w = words[j]
            if (w.lower !in MONTHS) return false
            return (w.lower != "may" && w.lower != "march") || w.text.first().isUpperCase()
        }

        /** The word at [j] is joined by a hyphen or counts something: the number before it is a count. */
        private fun countsSomething(j: Int): Boolean {
            if (j >= n || j <= 0) return false
            if (gap(j) == "-") return true
            return spaced(j) && words[j].lower in COUNTED
        }

        private fun isDigitWord(j: Int): Boolean = j < n && (UNITS.containsKey(words[j].lower) || words[j].lower == "oh")
        private fun isNonZeroDigit(j: Int): Boolean = j < n && UNITS[words[j].lower].let { it != null && it > 0 }
    }

    private fun format(p: Parsed): String {
        val scale = p.endScale
        if (scale >= 1_000_000L && p.value % scale == 0L && p.value / scale < 1000) {
            val name = SCALES.entries.first { it.value == scale }.key
            return "${p.value / scale} $name"
        }
        return group(p.value)
    }

    /** 25, 2026, 25,000: thousands commas from five digits, so years and PINs stay plain. */
    private fun group(v: Long): String {
        val s = v.toString()
        if (s.length < 5) return s
        return s.reversed().chunked(3).joinToString(",").reversed()
    }

    private val DIGIT_PERCENT = Regex("(?<![\\w.,])(\\d+(?:[.,]\\d+)*)\\s?(?:percent|per cent)\\b", RegexOption.IGNORE_CASE)
    private val DIGIT_DOLLARS = Regex("(?<![\\w.,$])(\\d+(?:[.,]\\d+)*)\\s(?:dollars|bucks)\\b", RegexOption.IGNORE_CASE)

    /** A model that already wrote digits may still spell the unit: "25 percent" → 25%, "40 dollars" → $40. */
    private fun digitUnits(text: String): String {
        if (!text.any { it.isDigit() }) return text
        return DIGIT_DOLLARS.replace(DIGIT_PERCENT.replace(text) { it.groupValues[1] + "%" }) { "$" + it.groupValues[1] }
    }
}
