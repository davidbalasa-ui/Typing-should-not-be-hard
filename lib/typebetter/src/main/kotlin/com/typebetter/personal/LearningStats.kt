package com.typebetter.personal

/**
 * What the keyboard did and learned, week by week (TypeBetter, 2026-12-03, stage 3 of "learn me better").
 *
 * David asked how he can tell that the learning works. The answer is a trend: of the corrections the keyboard
 * makes by itself, how many does he take back, and how many words does he still fix by hand? Both should fall
 * as it learns him. Only counts are kept, never a word: this is a record of how well it goes, not of what was
 * written. [WEEKS_KEPT] weeks; a week starts on Monday, in the phone's time zone (the caller passes the
 * local epoch day).
 *
 * Thread-safe.
 */
class LearningStats {

    enum class Event(val key: String) {
        /** A word the keyboard changed by itself (Space, the next word, a My correction). */
        AUTO_FIX("auto"),

        /** One of those the user took back with Backspace. */
        UNDONE("undone"),

        /** A finished word the user changed by hand (backspace and retype, a glide, a strip tap). */
        HAND_FIX("hand"),

        /** A hand fix made twice, now a learned My correction. */
        LEARNED("learned"),

        /** A finished word or a dictated word (the base the others are measured against). */
        WORD("words"),
    }

    /** One week's counts; [weekStartDay] is the local epoch day of its Monday. */
    data class Week(val weekStartDay: Long, val counts: Map<Event, Int>) {
        operator fun get(event: Event): Int = counts[event] ?: 0

        /** Taken back per 100 automatic fixes, or null with too few fixes to say. */
        val undoRate: Double?
            get() = this[Event.AUTO_FIX].takeIf { it >= MIN_FOR_RATE }?.let { 100.0 * this[Event.UNDONE] / it }

        /** Hand fixes per 100 words, or null with too few words to say. */
        val handFixRate: Double?
            get() = this[Event.WORD].takeIf { it >= MIN_FOR_RATE }?.let { 100.0 * this[Event.HAND_FIX] / it }
    }

    private val weeks = java.util.TreeMap<Long, IntArray>()

    @Volatile
    var dirty = false
        private set

    /** Adds [n] of [event] on local epoch day [day]. */
    @Synchronized
    fun add(event: Event, day: Long, n: Int = 1) {
        if (n <= 0) return
        val week = weekStartOf(day)
        weeks.getOrPut(week) { IntArray(Event.entries.size) }[event.ordinal] += n
        while (weeks.size > WEEKS_KEPT) weeks.pollFirstEntry()
        dirty = true
    }

    /** The kept weeks, oldest first, with empty weeks between them filled in up to [today]'s week. */
    @Synchronized
    fun weeks(today: Long): List<Week> {
        val last = weekStartOf(today)
        val first = (last - 7L * (WEEKS_KEPT - 1)).coerceAtLeast(weeks.firstKey() ?: last)
        val out = ArrayList<Week>()
        var w = first
        while (w <= last) {
            val c = weeks[w]
            out += Week(w, Event.entries.associateWith { c?.get(it.ordinal) ?: 0 }.filterValues { it > 0 })
            w += 7
        }
        return out
    }

    @Synchronized
    fun clearAll() {
        weeks.clear()
        dirty = true
    }

    /** One line per week: its Monday, then `key=count` pairs. */
    @Synchronized
    fun toText(): String {
        dirty = false
        val sb = StringBuilder()
        for ((w, c) in weeks) {
            sb.append(w)
            for (e in Event.entries) if (c[e.ordinal] > 0) sb.append('\t').append(e.key).append('=').append(c[e.ordinal])
            sb.append('\n')
        }
        return sb.toString()
    }

    /** Reads what [toText] wrote, adding to what is here; broken parts are skipped. */
    @Synchronized
    fun load(text: String) {
        val byKey = Event.entries.associateBy { it.key }
        for (line in text.lineSequence()) {
            val parts = line.split('\t')
            val week = parts[0].toLongOrNull() ?: continue
            for (p in parts.drop(1)) {
                val e = byKey[p.substringBefore('=')] ?: continue
                val n = p.substringAfter('=').toIntOrNull()?.takeIf { it > 0 } ?: continue
                weeks.getOrPut(weekStartOf(week)) { IntArray(Event.entries.size) }[e.ordinal] += n
            }
        }
        while (weeks.size > WEEKS_KEPT) weeks.pollFirstEntry()
    }

    private fun java.util.TreeMap<Long, IntArray>.firstKey(): Long? = if (isEmpty()) null else firstEntry().key

    companion object {
        const val WEEKS_KEPT = 12

        /** Fewer than this and a rate says nothing. */
        const val MIN_FOR_RATE = 10

        /** [weeks] added together, as one stretch starting at the first of them (a rate over a month, say). */
        fun pool(weeks: List<Week>): Week = Week(
            weekStartDay = weeks.firstOrNull()?.weekStartDay ?: 0L,
            counts = Event.entries.associateWith { e -> weeks.sumOf { it[e] } }.filterValues { it > 0 },
        )

        /**
         * Whether taking back is getting rarer: the undo rate of the last four weeks against the four before,
         * as (before, now) in percent, or null while either stretch has too few automatic fixes to say.
         */
        fun undoTrend(weeks: List<Week>): Pair<Double, Double>? {
            if (weeks.size < 2) return null
            val now = pool(weeks.takeLast(4)).undoRate ?: return null
            val before = pool(weeks.dropLast(4).takeLast(4)).undoRate ?: return null
            return before to now
        }

        /** The local epoch day of the Monday of [day]'s week (epoch day 0, 1970-01-01, was a Thursday). */
        fun weekStartOf(day: Long): Long = day - Math.floorMod(day + 3, 7L)
    }
}
