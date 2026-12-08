/*
 * TypeBetter: when the phone may hand its settings to the Wear OS data layer (audit A7-01).
 */

package dev.patrickgold.florisboard.dictate.wear

/**
 * The rule [DictateWearPublisher] follows before it publishes on its own initiative (a setting changed).
 *
 * The published snapshot holds the API keys, the prompts and the user's own words. It may leave the app
 * only when both are true:
 *  - a watch app has asked this phone for its settings at least once ([companionSeen]); Play services
 *    delivers such a message only from an app with this app's package name and signature, so it proves
 *    the watch app exists;
 *  - a watch is connected right now ([connectedNodes]), so a watch that was unpaired since stops it again.
 *
 * Plain Kotlin, so the rule is unit tested.
 */
internal object WearPublishGate {
    fun mayPublishOnChange(companionSeen: Boolean, connectedNodes: Int): Boolean =
        companionSeen && connectedNodes > 0
}
