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

    /**
     * One week's counts; [weekStartDay] is the local epoch day of its Monday. [rules] holds, per [CorrectionRule.id],
     * the automatic fixes that rule made and how many of them were taken back.
     */
    data class Week(
        val weekStartDay: Long,
        val counts: Map<Event, Int>,
        val rules: Map<String, RuleCount> = emptyMap(),
    ) {
        operator fun get(event: Event): Int = counts[event] ?: 0

        fun ruleAuto(rule: CorrectionRule): Int = rules[rule.id]?.auto ?: 0

        fun ruleUndone(rule: CorrectionRule): Int = rules[rule.id]?.undone ?: 0

        /** Taken back per 100 automatic fixes, or null with too few fixes to say. */
        val undoRate: Double?
            get() = this[Event.AUTO_FIX].takeIf { it >= MIN_FOR_RATE }?.let { 100.0 * this[Event.UNDONE] / it }

        /** Hand fixes per 100 words, or null with too few words to say. */
        val handFixRate: Double?
            get() = this[Event.WORD].takeIf { it >= MIN_FOR_RATE }?.let { 100.0 * this[Event.HAND_FIX] / it }
    }

    /** A rule's automatic fixes in a week, and how many of them were taken back. */
    data class RuleCount(val auto: Int = 0, val undone: Int = 0)

    private val weeks = java.util.TreeMap<Long, IntArray>()

    /** Per week, per rule id: automatic fixes [0] and taken back [1]. */
    private val ruleWeeks = java.util.TreeMap<Long, HashMap<String, IntArray>>()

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

    /**
     * Counts an automatic fix by [rule] on local epoch day [day], or one taken back ([undone]). Only the rule's own
     * counts: the totals ([Event.AUTO_FIX], [Event.UNDONE]) are added by the caller as before.
     */
    @Synchronized
    fun addRule(rule: CorrectionRule, undone: Boolean, day: Long) {
        val week = weekStartOf(day)
        ruleWeeks.getOrPut(week) { HashMap() }.getOrPut(rule.id) { IntArray(2) }[if (undone) 1 else 0]++
        while (ruleWeeks.size > WEEKS_KEPT) ruleWeeks.pollFirstEntry()
        dirty = true
    }

    /** The kept weeks, oldest first, with empty weeks between them filled in up to [today]'s week. */
    @Synchronized
    fun weeks(today: Long): List<Week> {
        val last = weekStartOf(today)
        val first = (last - 7L * (WEEKS_KEPT - 1)).coerceAtLeast(
            listOfNotNull(weeks.firstEntry()?.key, ruleWeeks.firstEntry()?.key).minOrNull() ?: last,
        )
        val out = ArrayList<Week>()
        var w = first
        while (w <= last) {
            val c = weeks[w]
            val r = ruleWeeks[w].orEmpty().mapValues { (_, n) -> RuleCount(n[0], n[1]) }
            out += Week(w, Event.entries.associateWith { c?.get(it.ordinal) ?: 0 }.filterValues { it > 0 }, r)
            w += 7
        }
        return out
    }

    @Synchronized
    fun clearAll() {
        weeks.clear()
        ruleWeeks.clear()
        dirty = true
    }

    /** One line per week: its Monday, then `key=count` pairs. */
    @Synchronized
    fun toText(): String {
        dirty = false
        val sb = StringBuilder()
        for (w in (weeks.keys + ruleWeeks.keys).toSortedSet()) {
            sb.append(w)
            weeks[w]?.let { c ->
                for (e in Event.entries) if (c[e.ordinal] > 0) sb.append('\t').append(e.key).append('=').append(c[e.ordinal])
            }
            // Per rule as `r.<id>.a` and `r.<id>.u`: an older version skips keys it does not know.
            ruleWeeks[w]?.toSortedMap()?.forEach { (id, n) ->
                if (n[0] > 0) sb.append('\t').append("r.").append(id).append(".a=").append(n[0])
                if (n[1] > 0) sb.append('\t').append("r.").append(id).append(".u=").append(n[1])
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    /** Reads what [toText] wrote, adding to what is here; broken parts are skipped. */
    @Synchronized
    fun load(text: String) = read(text, larger = false)

    /**
     * Reads what [toText] wrote, keeping per week and count the larger of the one here and the one read (a
     * restore that keeps what is here). A backup restored on the phone it came from then changes nothing,
     * where [load] would double every count. Broken parts are skipped.
     */
    @Synchronized
    fun mergeLarger(text: String) {
        read(text, larger = true)
        dirty = true
    }

    /** [load] ([larger] false: counts added) and [mergeLarger] ([larger] true: the larger count kept). */
    private fun read(text: String, larger: Boolean) {
        fun put(slots: IntArray, i: Int, n: Int) {
            slots[i] = if (larger) maxOf(slots[i], n) else slots[i] + n
        }
        val byKey = Event.entries.associateBy { it.key }
        for (line in text.lineSequence()) {
            val parts = line.split('\t')
            val week = parts[0].toLongOrNull() ?: continue
            for (p in parts.drop(1)) {
                val name = p.substringBefore('=')
                val n = p.substringAfter('=').toIntOrNull()?.takeIf { it > 0 } ?: continue
                if (name.startsWith("r.")) {
                    val id = name.removePrefix("r.").substringBeforeLast('.')
                    val slot = when (name.substringAfterLast('.')) { "a" -> 0; "u" -> 1; else -> continue }
                    if (CorrectionRule.of(id) == null) continue
                    put(ruleWeeks.getOrPut(weekStartOf(week)) { HashMap() }.getOrPut(id) { IntArray(2) }, slot, n)
                    continue
                }
                val e = byKey[name] ?: continue
                put(weeks.getOrPut(weekStartOf(week)) { IntArray(Event.entries.size) }, e.ordinal, n)
            }
        }
        while (weeks.size > WEEKS_KEPT) weeks.pollFirstEntry()
        while (ruleWeeks.size > WEEKS_KEPT) ruleWeeks.pollFirstEntry()
    }

    companion object {
        const val WEEKS_KEPT = 12

        /** Fewer than this and a rate says nothing. */
        const val MIN_FOR_RATE = 10

        /** [weeks] added together, as one stretch starting at the first of them (a rate over a month, say). */
        fun pool(weeks: List<Week>): Week = Week(
            weekStartDay = weeks.firstOrNull()?.weekStartDay ?: 0L,
            counts = Event.entries.associateWith { e -> weeks.sumOf { it[e] } }.filterValues { it > 0 },
            rules = weeks.flatMap { it.rules.keys }.toSet().associateWith { id ->
                RuleCount(weeks.sumOf { it.rules[id]?.auto ?: 0 }, weeks.sumOf { it.rules[id]?.undone ?: 0 })
            },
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
