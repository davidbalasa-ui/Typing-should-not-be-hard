/*
 * TypeBetter: the phone's settings reach the Wear OS data layer only for a watch app (audit A7-01).
 */

package dev.patrickgold.florisboard.dictate.wear

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WearPublishGateTest {

    @Test
    fun `nothing is published on a phone no watch app ever asked`() {
        // A paired watch without the app is no reason either: the snapshot carries the API keys.
        assertFalse(WearPublishGate.mayPublishOnChange(companionSeen = false))
    }

    @Test
    fun `a watch app that asked before is kept up to date, in reach or not`() {
        // The data layer hands the item over when the watch is back: a key removed meanwhile must not stay on it.
        assertTrue(WearPublishGate.mayPublishOnChange(companionSeen = true))
    }

    @Test
    fun `the old snapshot is removed once, only where no watch app asked and nothing was published`() {
        assertTrue(WearPublishGate.mayRemoveOldSnapshot(companionSeen = false, alreadyRemoved = false, publishedThisRun = false))
        assertFalse(WearPublishGate.mayRemoveOldSnapshot(companionSeen = true, alreadyRemoved = false, publishedThisRun = false))
        assertFalse(WearPublishGate.mayRemoveOldSnapshot(companionSeen = false, alreadyRemoved = true, publishedThisRun = false))
        // A watch asked while the app was starting: its fresh snapshot is never deleted after it.
        assertFalse(WearPublishGate.mayRemoveOldSnapshot(companionSeen = false, alreadyRemoved = false, publishedThisRun = true))
    }

    // The publisher itself needs Play services and cannot run here, so its wiring is checked by the source,
    // the way WearPublisherCoverageTest checks its list of preferences.
    private val publisher: String by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        val path = "src/main/kotlin/dev/patrickgold/florisboard/dictate/wear/DictateWearPublisher.kt"
        while (dir != null) {
            File(dir, "app/$path").takeIf { it.isFile }?.let { return@lazy it.readText() }
            File(dir, path).takeIf { it.isFile }?.let { return@lazy it.readText() }
            dir = dir.parentFile
        }
        error("DictateWearPublisher.kt not found from ${System.getProperty("user.dir")}")
    }

    @Test
    fun `the data layer is written in one place, and a change of settings reaches it only through the gate`() {
        assertEquals(1, Regex("""\bputDataItem\(""").findAll(publisher).count(), "one place writes to the data layer")
        val onChange = publisher.substringAfter("fun startPublishingOnChange(").substringBefore("\n    }\n")
        assertTrue("if (watchAppIsListening(context))" in onChange, "the on-change publish is not behind the gate")
        assertFalse("publish(context)" in onChange, "the on-change path must not count as a watch asking")
        val gate = publisher.substringAfter("private fun watchAppIsListening(").substringBefore("\n    }\n")
        assertTrue("WearPublishGate.mayPublishOnChange(" in gate)
        assertTrue("if (!seen) return false" in gate)
    }

    @Test
    fun `a publish and the old-snapshot removal take turns, and the removal re-checks and waits`() {
        val publish = publisher.substringAfter("suspend fun publish(").substringBefore("\n    }\n")
        assertTrue("dataLayer.withLock" in publish, "a publish for the watch is not serialized")
        val put = publisher.substringAfter("private suspend fun put(").substringBefore("\n    }\n")
        assertTrue("publishedThisRun = true" in put, "a publish does not stop the removal")
        val onChange = publisher.substringAfter("fun startPublishingOnChange(").substringBefore("\n    }\n")
        assertTrue("dataLayer.withLock { put(context) }" in onChange, "the on-change publish is not serialized")
        val remove = publisher.substringAfter("private suspend fun removeSnapshotNoWatchAskedFor(").substringBefore("\n    }\n")
        assertTrue("dataLayer.withLock" in remove, "the removal is not serialized")
        assertTrue("WearPublishGate.mayRemoveOldSnapshot(" in remove, "the removal does not re-check the gate")
        assertTrue("publishedThisRun = publishedThisRun" in remove)
        assertTrue("deleteDataItems(uri).await()" in remove, "the removal does not wait for the delete")
    }
}
