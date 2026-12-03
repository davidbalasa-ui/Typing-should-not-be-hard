package com.typebetter.personal

import com.typebetter.personal.LearningStats.Event
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LearningStatsTest {
    // 2026-11-30 was a Monday.
    private val monday = java.time.LocalDate.of(2026, 11, 30).toEpochDay()

    @Test
    fun weeksStartOnMonday() {
        assertEquals(monday, LearningStats.weekStartOf(monday))
        assertEquals(monday, LearningStats.weekStartOf(monday + 6))
        assertEquals(monday + 7, LearningStats.weekStartOf(monday + 7))
        assertEquals(monday - 7, LearningStats.weekStartOf(monday - 1))
    }

    @Test
    fun countsAddUpPerWeekAndGapsAreFilled() {
        val s = LearningStats()
        repeat(20) { s.add(Event.AUTO_FIX, monday - 14) }
        repeat(5) { s.add(Event.UNDONE, monday - 13) }
        repeat(20) { s.add(Event.AUTO_FIX, monday + 2) }
        s.add(Event.UNDONE, monday + 3)
        val weeks = s.weeks(monday + 4)
        assertEquals(listOf(monday - 14, monday - 7, monday), weeks.map { it.weekStartDay })
        assertEquals(25.0, weeks[0].undoRate)
        assertNull(weeks[1].undoRate, "an empty week has no rate")
        assertEquals(5.0, weeks[2].undoRate)
    }

    @Test
    fun noRateFromAHandful() {
        val s = LearningStats()
        repeat(9) { s.add(Event.WORD, monday) }
        s.add(Event.HAND_FIX, monday)
        assertNull(s.weeks(monday).single().handFixRate)
        s.add(Event.WORD, monday)
        assertEquals(10.0, s.weeks(monday).single().handFixRate)
    }

    @Test
    fun keepsTwelveWeeks() {
        val s = LearningStats()
        for (i in 0 until 20) s.add(Event.WORD, monday + 7L * i)
        val weeks = s.weeks(monday + 7L * 19)
        assertEquals(LearningStats.WEEKS_KEPT, weeks.size)
        assertEquals(monday + 7L * 8, weeks.first().weekStartDay)
    }

    @Test
    fun savedTextReadsBack() {
        val s = LearningStats()
        s.add(Event.AUTO_FIX, monday, 12)
        s.add(Event.LEARNED, monday + 1)
        val t = LearningStats()
        t.add(Event.AUTO_FIX, monday)
        t.load(s.toText() + "junk\n1\tauto=x\tnope=3\n")
        val week = t.weeks(monday).single()
        assertEquals(13, week[Event.AUTO_FIX])
        assertEquals(1, week[Event.LEARNED])
    }

    @Test
    fun undoTrendComparesTheLastFourWeeksWithTheFourBefore() {
        val s = LearningStats()
        for (i in 0 until 8) {
            val day = monday + 7L * i
            s.add(Event.AUTO_FIX, day, 20)
            s.add(Event.UNDONE, day, if (i < 4) 4 else 1)
        }
        val (before, now) = LearningStats.undoTrend(s.weeks(monday + 7L * 7))!!
        assertEquals(20.0, before)
        assertEquals(5.0, now)
        assertNull(LearningStats.undoTrend(s.weeks(monday + 7L * 7).takeLast(4)), "no earlier month to compare with")
    }

    @Test
    fun emptyStatsShowThisWeekEmpty() {
        val weeks = LearningStats().weeks(monday + 2)
        assertEquals(listOf(monday), weeks.map { it.weekStartDay })
        assertEquals(0, weeks.single()[Event.WORD])
    }
}
