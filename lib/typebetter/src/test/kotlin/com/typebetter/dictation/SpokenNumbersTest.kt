package com.typebetter.dictation

import kotlin.test.Test
import kotlin.test.assertEquals

class SpokenNumbersTest {
    private fun d(text: String) = SpokenNumbers.toDigits(text)

    @Test
    fun `cardinals become digits`() {
        // David, 2026-12-12: "I never spell the numbers. I always type them."
        assertEquals("I have 25 apples.", d("I have twenty five apples."))
        assertEquals("I have 25 apples.", d("I have twenty-five apples."))
        assertEquals("There were 3 of us and 12 cars.", d("There were three of us and twelve cars."))
        assertEquals("302 people", d("three hundred and two people"))
        assertEquals("2500 miles", d("twenty five hundred miles"))
        assertEquals("100 times", d("a hundred times"))
        assertEquals("1000 reasons", d("a thousand reasons"))
        assertEquals("25,000 views", d("twenty five thousand views"))
        assertEquals("1,250,300", d("one million two hundred fifty thousand three hundred"))
        assertEquals("5 million people", d("five million people"))
        assertEquals("200 billion", d("two hundred billion"))
        assertEquals("0 left", d("zero left"))
        assertEquals("21 of them", d("twenty one of them"))
        assertEquals("Fourteen days".let { d(it) }, "14 days")
        assertEquals("100 people came.", d("One hundred people came."))
    }

    @Test
    fun `a lone one stays a word`() {
        assertEquals("No one came.", d("No one came."))
        assertEquals("One of them left.", d("One of them left."))
        assertEquals("That one is mine.", d("That one is mine."))
        assertEquals("one day we will", d("one day we will"))
        assertEquals("someone and anyone", d("someone and anyone"))
    }

    @Test
    fun `one becomes 1 with a unit, a label or another number`() {
        assertEquals("page 1", d("page one"))
        assertEquals("Step 1 is done", d("Step one is done"))
        assertEquals("number 1", d("number one"))
        assertEquals("1 or 2 days", d("one or two days"))
        assertEquals("3, 2, 1, go", d("three, two, one, go"))
        assertEquals("$1", d("one dollar"))
        assertEquals("1%", d("one percent"))
        assertEquals("1 PM", d("one pm"))
    }

    @Test
    fun `ordinals`() {
        assertEquals("the 21st century", d("the twenty first century"))
        assertEquals("the 10th time", d("the tenth time"))
        assertEquals("May 1st", d("May first"))
        assertEquals("December 2nd", d("December second"))
        assertEquals("the 3rd of March", d("the third of March"))
        assertEquals("the 22nd of May", d("the twenty-second of May"))
        assertEquals("his 100th game", d("his one hundredth game"))
        assertEquals("the 11th, 12th and 13th", d("the eleventh, twelfth and thirteenth"))
        // Ordinals one to nine without a month stay words.
        assertEquals("First I went home.", d("First I went home."))
        assertEquals("Wait a second.", d("Wait a second."))
        assertEquals("on second thought", d("on second thought"))
        assertEquals("you may first ask", d("you may first ask"))
        // A length of time, not the 32nd.
        assertEquals("a 30-second ad", d("a thirty-second ad"))
        assertEquals("a 30 second delay", d("a thirty second delay"))
    }

    @Test
    fun `times`() {
        assertEquals("at 3 PM", d("at three pm"))
        assertEquals("at 3 PM", d("at three p.m"))
        assertEquals("Meet me at 3:30 PM tomorrow.", d("Meet me at three thirty p.m. tomorrow."))
        assertEquals("See you at 7 PM.", d("See you at seven p.m."))
        assertEquals("It starts at 7 PM. Bring food.", d("It starts at seven p.m. Bring food."))
        assertEquals("at 10:05 AM", d("at ten oh five a.m"))
        // The last dot of "a.m." ending the dictation was its full stop too.
        assertEquals("at 10:05 AM.", d("at ten oh five a.m."))
        assertEquals("at 10:05", d("at ten oh five"))
        assertEquals("6 o'clock", d("six o'clock"))
        assertEquals("around 11:45", d("around eleven forty five"))
        assertEquals("12:15", d("twelve fifteen"))
        assertEquals("Is it 7? Seven am I late?".let { d(it) }, "Is it 7? 7 am I late?") // the verb, not AM
        assertEquals("7 AM is early", d("seven am is early"))
    }

    @Test
    fun `years`() {
        assertEquals("in 1984", d("in nineteen eighty four"))
        assertEquals("in 2026", d("in twenty twenty six"))
        assertEquals("in 2026", d("in two thousand twenty six"))
        assertEquals("in 2026", d("in two thousand and twenty six"))
        assertEquals("1905", d("nineteen oh five"))
        assertEquals("1900", d("nineteen hundred"))
    }

    @Test
    fun `decimals, percents and money`() {
        assertEquals("3.14", d("three point one four"))
        assertEquals("0.5", d("zero point five"))
        assertEquals("2.5 million", d("two point five million"))
        assertEquals("50% off", d("fifty percent off"))
        assertEquals("50% off", d("fifty per cent off"))
        assertEquals("It costs $20.", d("It costs twenty dollars."))
        assertEquals("$20.50", d("twenty dollars and fifty cents"))
        assertEquals("$5 million", d("five million dollars"))
        assertEquals("$2.50", d("two point five zero dollars"))
        assertEquals("€10", d("ten euros"))
        assertEquals("50 cents", d("fifty cents"))
        // A model that wrote digits but spelled the unit.
        assertEquals("25% and $40", d("25 percent and 40 dollars"))
    }

    @Test
    fun `digit runs`() {
        assertEquals("Call 5551234", d("Call five five five one two three four"))
        assertEquals("555, 0123", d("five five five, oh one two three"))
        assertEquals("room 505", d("room five oh five"))
        assertEquals("007", d("zero zero seven"))
    }

    @Test
    fun `fractions stay words`() {
        assertEquals("two thirds of it", d("two thirds of it"))
        assertEquals("three quarters", d("three quarters"))
        assertEquals("one and a half hours", d("one and a half hours"))
        assertEquals("one third", d("one third"))
    }

    @Test
    fun `hyphenated words keep their tail`() {
        assertEquals("a 40-year-old man", d("a forty-year-old man"))
        assertEquals("a 3-day trip", d("a three-day trip"))
    }

    @Test
    fun `text without number words is untouched`() {
        val s = "Hello there, Niah. Ten-four? Often, tone, money, eighteenth-century-ish"
        assertEquals("Hello there, Niah. 10-4? Often, tone, money, 18th-century-ish", d(s))
        assertEquals("", d(""))
        assertEquals("The weight is on.", d("The weight is on."))
        assertEquals("I want to go to the store too.", d("I want to go to the store too."))
        assertEquals("Twenty’s fine", d("Twenty’s fine"))
    }

    @Test
    fun `two numbers in a row stay two numbers`() {
        // Review: ranges were merged into one wrong number ("506 hundred").
        assertEquals("between 500 and $600", d("between five hundred and six hundred dollars"))
        assertEquals("2000 and 3000", d("two thousand and three thousand"))
        assertEquals("500 600", d("five hundred six hundred"))
        assertEquals("250,300", d("two hundred fifty thousand three hundred"))
        assertEquals("1984", d("nineteen hundred eighty four"))
    }

    @Test
    fun `counts are not read as times or years`() {
        assertEquals("3 $20 bills", d("three twenty dollar bills"))
        assertEquals("7 30-year-olds", d("seven thirty-year-olds"))
        assertEquals("15 $20 bills", d("fifteen twenty dollar bills"))
        assertEquals("20 20-year-olds", d("twenty twenty-year-olds"))
        assertEquals("at 3:20 tomorrow", d("at three twenty tomorrow"))
    }

    @Test
    fun `compound second is an ordinal unless it is a length of time`() {
        assertEquals("my 22nd birthday", d("my twenty second birthday"))
        assertEquals("our 32nd anniversary", d("our thirty second anniversary"))
        assertEquals("a 30 second ad", d("a thirty second ad"))
    }

    @Test
    fun `codes and exclamations`() {
        assertEquals("room 1005", d("room ten oh five"))
        assertEquals("oh oh oh oh no", d("oh oh oh oh no"))
        assertEquals("Oh, 3 of them", d("Oh, three of them"))
        assertEquals("at one point 2 people left", d("at one point two people left"))
    }

    @Test
    fun `the user's own phrases are kept as said`() {
        val keep = listOf("Twenty One Pilots", "one two three main street", "Seven Eleven", "Niah")
        assertEquals("I love Twenty One Pilots and 25 bands", SpokenNumbers.toDigits("I love Twenty One Pilots and twenty five bands", keep))
        assertEquals("go to one two three main street", SpokenNumbers.toDigits("go to one two three main street", keep))
        assertEquals("meet at seven eleven at 7", SpokenNumbers.toDigits("meet at seven eleven at seven", keep))
    }

    @Test
    fun `a detected dictation is read as English only when it is`() {
        assertEquals(true, SpokenNumbers.looksEnglish("I have twenty five apples."))
        assertEquals(true, SpokenNumbers.looksEnglish("Twenty five"))
        assertEquals(true, SpokenNumbers.looksEnglish("fifty percent off"))
        assertEquals(false, SpokenNumbers.looksEnglish("Ten slotte wil ik zeggen dat het goed gaat."))
        assertEquals(false, SpokenNumbers.looksEnglish("Ich habe heute keine Zeit für die neun Leute."))
    }
}
