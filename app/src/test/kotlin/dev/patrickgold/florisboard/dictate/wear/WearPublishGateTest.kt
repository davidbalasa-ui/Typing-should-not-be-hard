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
        assertFalse(WearPublishGate.mayPublishOnChange(companionSeen = false, connectedNodes = 0))
        // A paired watch without the app is still no reason: the snapshot carries the API keys.
        assertFalse(WearPublishGate.mayPublishOnChange(companionSeen = false, connectedNodes = 1))
        assertFalse(WearPublishGate.mayPublishOnChange(companionSeen = false, connectedNodes = 3))
    }

    @Test
    fun `a watch app that asked before is kept up to date while a watch is connected`() {
        assertTrue(WearPublishGate.mayPublishOnChange(companionSeen = true, connectedNodes = 1))
        assertTrue(WearPublishGate.mayPublishOnChange(companionSeen = true, connectedNodes = 2))
    }

    @Test
    fun `with the watch gone, publishing stops again`() {
        assertFalse(WearPublishGate.mayPublishOnChange(companionSeen = true, connectedNodes = 0))
        assertFalse(WearPublishGate.mayPublishOnChange(companionSeen = true, connectedNodes = -1))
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
        val gate = publisher.substringAfter("private suspend fun watchAppIsListening(").substringBefore("\n    }\n")
        assertTrue("WearPublishGate.mayPublishOnChange(" in gate)
        assertTrue("if (!seen) return false" in gate)
    }
}
