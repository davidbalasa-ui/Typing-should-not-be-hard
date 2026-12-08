package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordUsageTest {
    private val day = 24L * 60 * 60 * 1000
    private var now = 1_000L * day
    private fun usage() = WordUsage { now }

    @Test
    fun noLeadUntilThreeUses() {
        val u = usage()
        repeat(2) { u.note("en", "got") }
        assertEquals(0.0, u.boostOf("en", "got"))
        u.note("en", "got")
        assertTrue(u.boostOf("en", "got") > 0.3)
    }

    @Test
    fun leadIsCapped() {
        val u = usage()
        repeat(10_000) { u.note("en", "the") }
        assertEquals(WordUsage.MAX_BOOST, u.boostOf("en", "the"))
    }

    @Test
    fun usesFadeWithAHalfLifeOfSixtyDays() {
        val u = usage()
        repeat(8) { u.note("en", "got") }
        now += 60 * day
        assertEquals(4.0, u.scoreOf("en", "got"), 1e-9)
        now += 120 * day
        assertEquals(0.0, u.boostOf("en", "got"), "one use left after half a year is no lead")
    }

    @Test
    fun languagesAreSeparate() {
        val u = usage()
        repeat(5) { u.note("de", "got") }
        assertEquals(0.0, u.scoreOf("en", "got"))
        assertTrue(u.boostsFor("de")("got") > 0.0)
        assertEquals(0.0, u.boostsFor("en")("got"))
    }

    @Test
    fun aWordChangedByHandLosesAUse() {
        val u = usage()
        repeat(3) { u.note("en", "fox") }
        u.forget("en", "fox")
        assertEquals(0.0, u.boostOf("en", "fox"))
        repeat(3) { u.forget("en", "fox") }
        assertEquals(0.0, u.scoreOf("en", "fox"))
    }

    @Test
    fun savedTextReadsBackAndAddsToUsesCountedBeforeLoading() {
        val u = usage()
        repeat(4) { u.note("en", "got") }
        u.note("en", "don't")
        val text = u.toText()
        val v = usage()
        v.note("en", "got")
        v.load(text + "garbage line\nen\t\tx\t1\n")
        assertEquals(5.0, v.scoreOf("en", "got"), 1e-9)
        assertEquals(1.0, v.scoreOf("en", "don't"), 1e-9)
    }

    @Test
    fun keepsTheMostUsedWhenFull() {
        val u = usage()
        repeat(5) { u.note("en", "keep") }
        for (i in 0 until WordUsage.MAX_WORDS + WordUsage.MAX_WORDS / 10 + 1) u.note("en", "w$i")
        assertEquals(5.0, u.scoreOf("en", "keep"), 1e-9)
    }

    @Test
    fun loadSaysHowManyLinesItTook() {
        val saved = usage().apply { repeat(4) { note("en", "got") }; note("en", "the") }.toText()
        assertEquals(2, usage().load(saved))
        assertEquals(0, usage().load(""), "an empty file holds nothing: the caller tries its backup copy")
        assertEquals(0, usage().load("\u0000\u0000\u0000\nnot a usage file\n"))
        // A damaged line among good ones is skipped, the good ones still count.
        val u = usage()
        assertEquals(2, u.load("garbage\n$saved"))
        assertEquals(4.0, u.scoreOf("en", "got"), 1e-9)
    }

    @Test
    fun restoringThisPhonesOwnBackupKeepsTheLargerScoreAndDoublesNothing() {
        val u = usage()
        repeat(5) { u.note("en", "got") }
        u.note("en", "fot")
        val backup = u.toText()
        assertEquals(2, u.mergeLarger(backup))
        assertEquals(5.0, u.scoreOf("en", "got"), 1e-9)
        assertEquals(1.0, u.scoreOf("en", "fot"), 1e-9)

        // A word used more since the backup keeps its score; one used more in the backup takes that; one only
        // in the backup arrives.
        val other = usage()
        repeat(3) { other.note("en", "got") }
        repeat(4) { other.note("en", "fot") }
        other.note("en", "new")
        u.mergeLarger(other.toText())
        assertEquals(5.0, u.scoreOf("en", "got"), 1e-9)
        assertEquals(4.0, u.scoreOf("en", "fot"), 1e-9)
        assertEquals(1.0, u.scoreOf("en", "new"), 1e-9)
    }
}
