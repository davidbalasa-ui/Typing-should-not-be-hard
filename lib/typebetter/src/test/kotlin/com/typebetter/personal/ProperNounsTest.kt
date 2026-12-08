package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The English always-capital list (audit A1-03): what it capitalises, and, more importantly, what it must not. */
class ProperNounsTest {
    @Test
    fun `days, months, names and places typed in lower case get their capital`() {
        val expected = mapOf(
            "monday" to "Monday", "sunday" to "Sunday", "january" to "January", "december" to "December",
            "august" to "August", "april" to "April", "june" to "June",
            "london" to "London", "paris" to "Paris", "texas" to "Texas", "france" to "France",
            "english" to "English", "french" to "French", "europe" to "Europe", "christmas" to "Christmas",
            "david" to "David", "sarah" to "Sarah", "rory" to "Rory", "claude" to "Claude",
            "usa" to "USA", "uk" to "UK",
        )
        for ((typed, capital) in expected) assertEquals(capital, ProperNouns.capitalised(typed), typed)
    }

    @Test
    fun `a word with any capital already is left as typed`() {
        for (word in listOf("Monday", "MONDAY", "London", "LONDON", "lONDON", "David", "USA")) {
            assertNull(ProperNouns.capitalised(word), word)
        }
    }

    @Test
    fun `everyday words that are also names stay out of the list`() {
        val everyday = listOf(
            "may", "march", "will", "mark", "bill", "rose", "grace", "hope", "joy", "faith", "turkey", "polish",
            "nice", "reading", "mobile", "bath", "sue", "pat", "rob", "bob", "jack", "frank", "grant", "drew",
            "dawn", "summer", "autumn", "amber", "ruby", "olive", "iris", "ivy", "holly", "lily", "daisy",
            "violet", "penny", "sandy", "rich", "art", "gene", "ray", "miles", "max", "guy", "chase", "hunter",
            "mason", "cooper", "carter", "parker", "taylor", "tanner", "dean", "nick", "victor", "roger", "carol",
            "heather", "jasmine", "jean", "eve", "chad", "chile", "guinea", "jersey", "panama", "cologne",
            "manila", "lima", "champagne", "graham", "android", "apple", "amazon", "god", "bible", "roman",
            "catholic", "mandarin", "afghan", "phoenix", "buffalo", "cork", "derby", "split", "orange", "sally",
            "kitty", "robin", "jay", "lee", "glen", "dale", "basil", "rowan", "sterling", "pearl", "crystal",
            "a", "i", "is", "it", "in", "the", "hello", "iphone", "mali", "oman", "molly",
        )
        for (word in everyday) assertNull(ProperNouns.capitalised(word), "$word is an everyday word")
    }

    @Test
    fun `every entry is one word, starts with a capital, and is listed once`() {
        val all = ProperNouns.all
        assertTrue(all.size in 500..1000, "a few hundred entries, was ${all.size}")
        for (entry in all) {
            assertTrue(entry.first().isUpperCase(), entry)
            assertTrue(entry.all { it.isLetter() }, entry)
            assertEquals(entry, ProperNouns.capitalised(entry.lowercase()), entry)
        }
        assertEquals(all.size, all.map { it.lowercase() }.toSet().size, "no entry listed twice")
    }
}
