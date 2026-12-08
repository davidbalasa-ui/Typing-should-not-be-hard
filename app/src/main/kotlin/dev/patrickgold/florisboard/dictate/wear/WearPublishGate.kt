/*
 * TypeBetter: when the phone may hand its settings to the Wear OS data layer (audit A7-01).
 */

package dev.patrickgold.florisboard.dictate.wear

/**
 * The rules [DictateWearPublisher] follows before it publishes on its own initiative (a setting changed),
 * and before it removes the snapshot an earlier version left with Play services.
 *
 * The published snapshot holds the API keys, the prompts and the user's own words. It may leave the app
 * only once a watch app has asked this phone for its settings ([companionSeen]); Play services delivers
 * such a message only from an app with this app's package name and signature, so it proves the watch app
 * exists.
 *
 * Whether a watch is connected right now does not matter: the data layer keeps the item and hands it to
 * the watch when it is next in reach. Publishing only while a watch was connected dropped the changes made
 * while it was away (an API key removed on the phone stayed on the watch).
 *
 * Plain Kotlin, so the rules are unit tested.
 */
internal object WearPublishGate {
    fun mayPublishOnChange(companionSeen: Boolean): Boolean = companionSeen

    /**
     * The old snapshot is removed once, on a phone no watch app ever asked, and never after this process
     * published a fresh one ([publishedThisRun]): the delete matches the item by its path alone and would
     * take the fresh snapshot with it.
     */
    fun mayRemoveOldSnapshot(companionSeen: Boolean, alreadyRemoved: Boolean, publishedThisRun: Boolean): Boolean =
        !companionSeen && !alreadyRemoved && !publishedThisRun
}
