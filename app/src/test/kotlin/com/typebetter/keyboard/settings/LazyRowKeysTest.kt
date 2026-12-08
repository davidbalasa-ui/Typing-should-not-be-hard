package com.typebetter.keyboard.settings

import com.typebetter.personal.Fix
import com.typebetter.personal.NeverChange
import com.typebetter.personal.PersonalRules
import com.typebetter.personal.keyOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Keys for the lazy My words and My corrections lists (A8-06, A4-14): a lazy list throws on a repeated key,
 * so every row must get its own, and a row keeps its key while the rows around it change.
 */
class LazyRowKeysTest {

    @Test
    fun `distinct keys are kept as they are`() {
        assertEquals(listOf("with", "xylos", "twinhaven"), uniqueRowKeys(listOf("with", "xylos", "twinhaven")))
    }

    @Test
    fun `a repeated key is made unique and the first row keeps it`() {
        val keys = uniqueRowKeys(listOf("with", "with", "with"))
        assertEquals("with", keys[0])
        assertEquals(3, keys.toSet().size)
    }

    @Test
    fun `a made-up key never takes another row's real key`() {
        val keys = uniqueRowKeys(listOf("a", "a", "a\u00001"))
        assertEquals(3, keys.toSet().size)
        assertEquals("a", keys[0])
        assertEquals("a\u00001", keys[2], "the row whose own key it is keeps it")
    }

    @Test
    fun `a row keeps its key when the rows around it change`() {
        val before = uniqueRowKeys(listOf("hello", "with", "world"))
        val after = uniqueRowKeys(listOf("with", "world"))
        assertEquals(before[1], after[0])
        assertEquals(before[2], after[1])
    }

    @Test
    fun `empty list`() {
        assertEquals(emptyList(), uniqueRowKeys(emptyList()))
    }

    @Test
    fun `the My words list gets one key per row`() {
        val rules = PersonalRules(
            fixes = listOf(Fix("wiht", "with"), Fix("Wiht2", "With"), Fix("teh", "the")),
            neverChange = listOf(NeverChange("Niah", "Nah"), NeverChange("niah", "nah")),
        )
        val entries = buildWordEntries(listOf("With", "with ", "Ba’al", "Ba'al"), rules)
        val keys = uniqueRowKeys(entries.map { keyOf(it.word) })
        assertEquals(entries.size, keys.toSet().size)
    }

    @Test
    fun `the My corrections list gets one key per row`() {
        val fixes = newestFirst(listOf(Fix("dor", "for", addedAt = 2L), Fix("teh", "the", addedAt = 1L)))
        val keys = uniqueRowKeys(fixes.map { it.key })
        assertEquals(listOf("dor", "teh"), keys)
    }
}
