package com.typebetter.personal

import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * How often the user writes each everyday word (TypeBetter, 2026-12-03, stage 2 of "learn me better").
 *
 * The dictionary says how common a word is for everyone; this says how common it is for this user. A word
 * they write every day gets a small lead in a close call: `fot` is `for` or `got`, and for someone who writes
 * "got" all day it should be `got`. The lead is small and capped ([MAX_BOOST]) so it settles close calls and
 * never outvotes clear tap or swipe evidence, and it fades: a score halves every [HALF_LIFE_DAYS] days
 * without use, so last spring's project names stop pulling.
 *
 * Counted: words the user left standing (typed and finished, glided and finished, picked from the strip) and
 * dictated words. Not counted: words the keyboard changed on its own, and anything in private fields (the
 * caller decides that). A word changed by hand afterwards ([forget]) loses a use again.
 *
 * Keys are the dictionary's folded spelling, per language. Thread-safe.
 */
class WordUsage(private val clock: () -> Long = System::currentTimeMillis) {

    private class Entry(var score: Double, var at: Long)

    private val entries = HashMap<String, Entry>()

    /** True when something changed since the last [toText] (for the caller's save). */
    @Volatile
    var dirty = false
        private set

    private fun keyOf(lang: String, word: String) = "$lang\t$word"

    private fun decayed(e: Entry, now: Long): Double {
        val days = (now - e.at).coerceAtLeast(0L) / DAY_MS.toDouble()
        return e.score * 0.5.pow(days / HALF_LIFE_DAYS)
    }

    /** Counts one use (or [weight] uses) of [word] in [lang]. */
    @Synchronized
    fun note(lang: String, word: String, weight: Double = 1.0) {
        if (word.isEmpty() || weight <= 0.0) return
        val now = clock()
        val key = keyOf(lang, word)
        val e = entries[key]
        if (e == null) {
            entries[key] = Entry(weight, now)
        } else {
            e.score = decayed(e, now) + weight
            e.at = now
        }
        dirty = true
        if (entries.size > MAX_WORDS + MAX_WORDS / 10) prune(now)
    }

    /** Takes [weight] uses back: the word was changed by hand into another one. */
    @Synchronized
    fun forget(lang: String, word: String, weight: Double = 1.0) {
        val key = keyOf(lang, word)
        val e = entries[key] ?: return
        val now = clock()
        val left = decayed(e, now) - weight
        if (left < MIN_KEPT) entries.remove(key) else { e.score = left; e.at = now }
        dirty = true
    }

    /** The decayed number of uses of [word] in [lang]. */
    @Synchronized
    fun scoreOf(lang: String, word: String): Double = entries[keyOf(lang, word)]?.let { decayed(it, clock()) } ?: 0.0

    /** The lead [word] gets in a close call, in the corrector's log-score units: 0 until [MIN_USES]. */
    fun boostOf(lang: String, word: String): Double = boostFor(scoreOf(lang, word))

    /**
     * A function from word to lead for one language, read once: the corrector asks it for every candidate
     * of every keystroke, so it must not take the lock each time.
     */
    @Synchronized
    fun boostsFor(lang: String): (String) -> Double {
        val now = clock()
        val prefix = "$lang\t"
        val map = HashMap<String, Double>()
        for ((k, e) in entries) {
            if (!k.startsWith(prefix)) continue
            val b = boostFor(decayed(e, now))
            if (b > 0.0) map[k.substring(prefix.length)] = b
        }
        if (map.isEmpty()) return NO_BOOST
        return { w -> map[w] ?: 0.0 }
    }

    /** How many words have a lead in [lang] (for the learning stats). */
    @Synchronized
    fun wordsWithBoost(lang: String): Int {
        val now = clock()
        val prefix = "$lang\t"
        return entries.count { (k, e) -> k.startsWith(prefix) && boostFor(decayed(e, now)) > 0.0 }
    }

    /** The [n] words with the most uses in [lang] that have a lead, most used first, with their uses (rounded). */
    @Synchronized
    fun topWords(lang: String, n: Int): List<Pair<String, Int>> {
        val now = clock()
        val prefix = "$lang\t"
        return entries.asSequence()
            .filter { it.key.startsWith(prefix) }
            .map { it.key.substring(prefix.length) to decayed(it.value, now) }
            .filter { boostFor(it.second) > 0.0 }
            .sortedByDescending { it.second }
            .take(n)
            .map { it.first to Math.round(it.second).toInt() }
            .toList()
    }

    private fun prune(now: Long) {
        val keep = entries.entries.sortedByDescending { decayed(it.value, now) }.take(MAX_WORDS).map { it.key }.toSet()
        entries.keys.retainAll(keep)
    }

    /** One line per word: lang, word, score, last use (ms). */
    @Synchronized
    fun toText(): String {
        dirty = false
        val sb = StringBuilder()
        for ((k, e) in entries) sb.append(k).append('\t').append(e.score).append('\t').append(e.at).append('\n')
        return sb.toString()
    }

    /**
     * Reads what [toText] wrote, adding to what is here; broken lines are skipped. Returns how many lines
     * were taken: 0 for an empty or damaged file, so the caller can try its backup copy instead.
     */
    @Synchronized
    fun load(text: String): Int {
        var read = 0
        for (line in text.lineSequence()) {
            val parts = line.split('\t')
            if (parts.size != 4 || parts[0].isEmpty() || parts[1].isEmpty()) continue
            val score = parts[2].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val at = parts[3].toLongOrNull() ?: continue
            val key = keyOf(parts[0], parts[1])
            val here = entries[key]
            read++
            // Uses counted before the file was read are added to it, not lost.
            if (here == null) entries[key] = Entry(score, at) else {
                val now = maxOf(here.at, at)
                here.score = decayed(here, now) + decayed(Entry(score, at), now)
                here.at = now
                dirty = true
            }
        }
        return read
    }

    /**
     * Reads what [toText] wrote, keeping per word the larger of the score here and the one read (a restore
     * that keeps what is here). A backup restored on the phone it came from then changes nothing, where
     * [load] would double every score. Broken lines are skipped. Returns how many lines were taken.
     */
    @Synchronized
    fun mergeLarger(text: String): Int {
        var read = 0
        for (line in text.lineSequence()) {
            val parts = line.split('\t')
            if (parts.size != 4 || parts[0].isEmpty() || parts[1].isEmpty()) continue
            val score = parts[2].toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val at = parts[3].toLongOrNull() ?: continue
            val key = keyOf(parts[0], parts[1])
            val here = entries[key]
            read++
            if (here == null) {
                entries[key] = Entry(score, at)
                dirty = true
                continue
            }
            val now = maxOf(here.at, at)
            val theirs = decayed(Entry(score, at), now)
            if (theirs > decayed(here, now)) {
                here.score = theirs
                here.at = now
                dirty = true
            }
        }
        if (entries.size > MAX_WORDS + MAX_WORDS / 10) prune(clock())
        return read
    }

    @Synchronized
    fun clearAll() {
        entries.clear()
        dirty = false
    }

    companion object {
        /** A score halves after this many days without use. */
        const val HALF_LIFE_DAYS = 60.0

        /** Uses before a word gets any lead: once or twice is chance. */
        const val MIN_USES = 3.0

        /** Lead per log-use, in the corrector's score units (one whole key of tap cost is 2.5). */
        const val WEIGHT = 0.45

        /** The most lead any word gets: 0.6 of the tap cost of one whole key (measured: 1.5 settles close calls, never beats a word typed exactly). */
        const val MAX_BOOST = 1.5

        /** Words kept per store; the least used go first. */
        const val MAX_WORDS = 5000

        private const val MIN_KEPT = 0.25
        private const val DAY_MS = 24L * 60 * 60 * 1000

        val NO_BOOST: (String) -> Double = { 0.0 }

        fun boostFor(score: Double): Double =
            if (score < MIN_USES) 0.0 else min(MAX_BOOST, WEIGHT * ln(1.0 + score))
    }
}
