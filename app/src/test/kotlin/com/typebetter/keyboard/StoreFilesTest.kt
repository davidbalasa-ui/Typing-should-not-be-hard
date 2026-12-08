package com.typebetter.keyboard

import com.typebetter.personal.WordUsage
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The file handling under TypeBetter's stores (audit A4-03, A4-13). */
class StoreFilesTest {
    private val dir: File = Files.createTempDirectory("typebetter-store").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun usageText(vararg words: String): String =
        WordUsage { 1_000L }.apply { words.forEach { w -> repeat(3) { note("en", w) } } }.toText()

    @Test
    fun `a synced write holds exactly the text, replacing what was there`() {
        val file = File(dir, "rules.json.tmp")
        StoreFiles.writeTextSynced(file, "first, and longer than the second")
        StoreFiles.writeTextSynced(file, "né → naïve")
        assertEquals("né → naïve", file.readText())
        StoreFiles.writeTextSynced(file, "")
        assertEquals(0L, file.length())
    }

    @Test
    fun `the saved usage file is read when it holds counts`() {
        val file = File(dir, "word-usage.tsv").apply { writeText(usageText("got")) }
        val bak = File(dir, "word-usage.tsv.bak").apply { writeText(usageText("old")) }
        val usage = WordUsage { 1_000L }
        assertEquals(file, StoreFiles.loadWordUsage(usage, listOf(file, bak)))
        assertEquals(3.0, usage.scoreOf("en", "got"))
        assertEquals(0.0, usage.scoreOf("en", "old"), "the backup is not added on top of a good file")
    }

    @Test
    fun `an empty saved file falls back to the backup copy`() {
        val file = File(dir, "word-usage.tsv").apply { writeText("") }
        val bak = File(dir, "word-usage.tsv.bak").apply { writeText(usageText("got", "the")) }
        val usage = WordUsage { 1_000L }
        assertEquals(bak, StoreFiles.loadWordUsage(usage, listOf(file, bak)))
        assertEquals(3.0, usage.scoreOf("en", "got"))
        assertEquals(3.0, usage.scoreOf("en", "the"))
    }

    @Test
    fun `a damaged saved file falls back to the backup copy`() {
        val file = File(dir, "word-usage.tsv").apply { writeBytes(ByteArray(4096)) }
        val bak = File(dir, "word-usage.tsv.bak").apply { writeText(usageText("got")) }
        val usage = WordUsage { 1_000L }
        assertEquals(bak, StoreFiles.loadWordUsage(usage, listOf(file, bak)))
        assertEquals(3.0, usage.scoreOf("en", "got"))
    }

    @Test
    fun `a missing saved file falls back to the backup copy, and nothing at all loads nothing`() {
        val file = File(dir, "word-usage.tsv")
        val bak = File(dir, "word-usage.tsv.bak")
        assertNull(StoreFiles.loadWordUsage(WordUsage { 1_000L }, listOf(file, bak)))
        bak.writeText(usageText("got"))
        assertEquals(bak, StoreFiles.loadWordUsage(WordUsage { 1_000L }, listOf(file, bak)))
        file.writeText("")
        bak.writeText("")
        assertNull(StoreFiles.loadWordUsage(WordUsage { 1_000L }, listOf(file, bak)))
    }

    @Test
    fun `a list emptied on purpose stays empty after a restart`() {
        val file = File(dir, "word-usage.tsv")
        val temp = File(dir, "word-usage.tsv.tmp")
        val bak = File(dir, "word-usage.tsv.bak")
        val usage = WordUsage { 1_000L }
        // Counted and saved twice, so both the file and its .bak hold the count.
        usage.note("en", "got")
        StoreFiles.saveWordUsage(usage.toText(), file, temp, bak, primaryGood = false)
        usage.note("en", "got")
        StoreFiles.saveWordUsage(usage.toText(), file, temp, bak, primaryGood = true)
        assertEquals(1.0, WordUsage { 1_000L }.also { it.load(bak.readText()) }.scoreOf("en", "got"))
        assertEquals(2.0, WordUsage { 1_000L }.also { it.load(file.readText()) }.scoreOf("en", "got"))

        // The last counted word is forgotten, and that is saved.
        usage.forget("en", "got", weight = 2.0)
        assertEquals("", usage.toText())
        StoreFiles.saveWordUsage(usage.toText(), file, temp, bak, primaryGood = true)

        // The next start: nothing comes back from the .bak.
        val restarted = WordUsage { 1_000L }
        assertNull(StoreFiles.loadWordUsage(restarted, listOf(file, bak)))
        assertEquals(0.0, restarted.scoreOf("en", "got"))
        assertEquals("", restarted.toText())
        assertEquals(false, temp.exists())
    }

    @Test
    fun `a save keeps the version it replaces as the backup, but never an empty or unproven one`() {
        val file = File(dir, "word-usage.tsv")
        val temp = File(dir, "word-usage.tsv.tmp")
        val bak = File(dir, "word-usage.tsv.bak").apply { writeText(usageText("old")) }
        // The saved file was damaged and the counts came from the .bak: the damaged file must not replace it.
        file.writeBytes(ByteArray(64))
        StoreFiles.saveWordUsage(usageText("old", "new"), file, temp, bak, primaryGood = false)
        assertEquals(usageText("old"), bak.readText())
        assertEquals(usageText("old", "new"), file.readText())
        // A good file is kept as the .bak by the save that replaces it.
        StoreFiles.saveWordUsage(usageText("newer"), file, temp, bak, primaryGood = true)
        assertEquals(usageText("old", "new"), bak.readText())
        // After an emptied list, the first new count does not turn the empty file into the .bak.
        StoreFiles.saveWordUsage("", file, temp, bak, primaryGood = true)
        StoreFiles.saveWordUsage(usageText("again"), file, temp, bak, primaryGood = true)
        assertEquals(false, bak.exists())
        val restarted = WordUsage { 1_000L }
        assertEquals(file, StoreFiles.loadWordUsage(restarted, listOf(file, bak)))
        assertEquals(3.0, restarted.scoreOf("en", "again"))
    }

    @Test
    fun `counts made before the file loaded are kept on top of it`() {
        val file = File(dir, "word-usage.tsv").apply { writeText("") }
        val bak = File(dir, "word-usage.tsv.bak").apply { writeText(usageText("got")) }
        val usage = WordUsage { 1_000L }.apply { note("en", "got") }
        StoreFiles.loadWordUsage(usage, listOf(file, bak))
        assertEquals(4.0, usage.scoreOf("en", "got"))
    }
}
