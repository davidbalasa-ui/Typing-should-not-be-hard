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
    fun `counts made before the file loaded are kept on top of it`() {
        val file = File(dir, "word-usage.tsv").apply { writeText("") }
        val bak = File(dir, "word-usage.tsv.bak").apply { writeText(usageText("got")) }
        val usage = WordUsage { 1_000L }.apply { note("en", "got") }
        StoreFiles.loadWordUsage(usage, listOf(file, bak))
        assertEquals(4.0, usage.scoreOf("en", "got"))
    }
}
