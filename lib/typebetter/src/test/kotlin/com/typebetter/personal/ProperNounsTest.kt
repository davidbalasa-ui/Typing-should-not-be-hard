package com.typebetter.personal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The English always-capital list (audit A1-03): what it capitalises, and, more importantly, what it must not. */
class ProperNounsTest {
    @Test
    fun `days, months, names and places typed in lower case get their capital`() {
        val expected = mapOf(
            "monday" to "Monday", "sunday" to "Sunday", "january" to "January", "december" to "December",
            "august" to "August", "april" to "April", "june" to "June",
            "london" to "London", "berlin" to "Berlin", "texas" to "Texas", "france" to "France",
            "english" to "English", "french" to "French", "europe" to "Europe", "christmas" to "Christmas",
            "david" to "David", "sarah" to "Sarah", "rory" to "Rory", "claude" to "Claude",
            "uk" to "UK", "mexico" to "Mexico", "africa" to "Africa",
        )
        for ((typed, capital) in expected) assertEquals(capital, ProperNouns.capitalised(typed), typed)
    }

    @Test
    fun `a word with any capital already is left as typed`() {
        for (word in listOf("Monday", "MONDAY", "London", "LONDON", "lONDON", "David", "UK")) {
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

    /** Names whose lower-case spelling is too often meant as something else: never capitalised on their own. */
    private val nameOnly = listOf(
        // Ordinary lower-case words.
        "china", "mike", "tom", "ben", "josh", "harry", "peter", "joe", "john", "donna", "tony", "brad", "jake", "danish",
        // One slip away from a very common word, or words run together.
        "amy", "luke", "jim", "tim", "sam", "kate", "dave", "fred", "hugh", "owen", "linda", "brian", "paris",
        "finnish", "hungary", "iran", "usa", "justin",
        // The second half of a two-word place whose first half stays lower case ("las vegas", "san diego").
        "vegas", "diego",
    )

    @Test
    fun `names that are often meant as another word are not capitalised on their own`() {
        for (word in nameOnly) {
            assertNull(ProperNouns.capitalised(word), "$word is too often another word")
            assertNull(ProperNouns.capitalised("$word's"), "$word's is too often another word")
        }
    }

    @Test
    fun `those names still count as names, for a My word the user added`() {
        for (word in nameOnly) assertTrue(ProperNouns.isName(word), word)
        assertTrue(ProperNouns.isName("david"))
        assertTrue(ProperNouns.isName("monday"))
        for (word in listOf("weave", "it", "us", "may", "the")) assertFalse(ProperNouns.isName(word), word)
    }

    @Test
    fun `a possessive takes the capital with it`() {
        assertEquals("David's", ProperNouns.capitalised("david's"))
        assertEquals("London\u2019s", ProperNouns.capitalised("london\u2019s"))
        assertEquals("Monday's", ProperNouns.capitalised("monday's"))
        assertNull(ProperNouns.capitalised("David's"))
        assertNull(ProperNouns.capitalised("'s"))
        assertNull(ProperNouns.capitalised("may's"))
        assertNull(ProperNouns.capitalised("davids"))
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
        for (entry in ProperNouns.nameOnly) {
            assertTrue(entry.first().isUpperCase(), entry)
            assertTrue(entry.all { it.isLetter() }, entry)
            assertNull(ProperNouns.capitalised(entry.lowercase()), entry)
        }
        val both = all + ProperNouns.nameOnly
        assertEquals(both.size, both.map { it.lowercase() }.toSet().size, "no entry on both lists or listed twice")
    }
}
