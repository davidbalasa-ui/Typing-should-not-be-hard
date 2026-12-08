/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.wear

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.data.prompts.PromptsDatabaseHelper
import dev.patrickgold.florisboard.dictate.sync.DictateWearProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.florisboard.lib.kotlin.collectIn

/**
 * Publishes the phone's Dictate settings to the Wearable Data Layer (#106).
 *
 * Two callers:
 *  - [DictateWearService] re-publishes on demand when the watch asks ([DictateWearProtocol.PATH_SYNC_REQUEST]).
 *  - [startPublishingOnChange] (from `FlorisApplication`) watches the relevant phone settings and
 *    re-publishes whenever any of them changes, so the replicated DataItem on the watch is always current
 *    — the watch then reflects accent/provider/key/prompt changes the moment it next reads them, instead
 *    of only after an explicit round-trip request.
 *
 * **Nothing is published until a watch app has asked** (TypeBetter audit A7-01). The snapshot carries the
 * API keys, the prompts and the user's own words, and it used to be handed to Google Play services at every
 * app start and settings change, watch or no watch, although TypeBetter ships no watch app. Now:
 *  - [publish] runs only for a message from the watch app (Play services delivers those only from an app
 *    with this package name and signature), and remembers that such an app exists;
 *  - [startPublishingOnChange] publishes only once that is remembered ([WearPublishGate]), whether or not
 *    a watch is in reach right now (the data layer hands it over later); on a phone no watch app ever
 *    talked to, it sends nothing, and removes once the snapshot an earlier version left with Play services.
 *
 * Writing and the one-time removal take turns under [dataLayer]: the removal matches the item by its path
 * alone, so running beside a publish for a watch that just asked, it could delete the fresh snapshot.
 */
object DictateWearPublisher {

    private val prefs by FlorisPreferenceStore

    /** One data-layer change at a time: a publish never runs beside the one-time removal. */
    private val dataLayer = Mutex()

    /** A snapshot was published by this process: the old-snapshot removal must not run any more. */
    @Volatile
    private var publishedThisRun = false

    /**
     * The watch app asked for the settings ([DictateWearService]): publish them, and remember that there is
     * a watch app to keep up to date from now on.
     */
    suspend fun publish(context: Context) = dataLayer.withLock {
        runCatching { gate(context).edit().putBoolean(KEY_COMPANION_SEEN, true).apply() }
        put(context)
    }

    /** Serialize the current settings and put them on the Data Layer for the watch. Called under [dataLayer]. */
    private suspend fun put(context: Context) {
        publishedThisRun = true
        val settings = PhoneWearSettingsResolver.resolve(context, prefs)
        val request = PutDataMapRequest.create(DictateWearProtocol.PATH_SETTINGS).run {
            dataMap.putString(DictateWearProtocol.KEY_SETTINGS_JSON, settings.encode())
            // Vary a field every push so an identical payload still produces a DATA_CHANGED event on the
            // watch (used by the explicit re-request path).
            dataMap.putLong("published_at", System.currentTimeMillis())
            asPutDataRequest().setUrgent()
        }
        Wearable.getDataClient(context).putDataItem(request)
    }

    /**
     * Re-publish whenever a watch-relevant setting changes. Call once after the preference store is
     * loaded. Debounced so a burst of edits (e.g. typing custom words) collapses into a single push.
     *
     * Every preference [PhoneWearSettingsResolver.resolve] reads belongs here. The list was written for
     * transcription (#106) and never followed the rewording fields (#130): a change of the rewording
     * provider, the switches or the automatic prompts reached a standalone watch only when it asked again.
     * `WearPublisherCoverageTest` now fails when a read preference is missing from it.
     */
    fun startPublishingOnChange(context: Context, scope: CoroutineScope) {
        scope.launch { removeSnapshotNoWatchAskedFor(context) }
        merge(
            prefs.theme.accentColor.asFlow().map {},
            prefs.dictate.transcriptionProviderId.asFlow().map {},
            prefs.dictate.providerAccounts.asFlow().map {},
            prefs.dictate.activeInputLanguage.asFlow().map {},
            prefs.dictate.stylePromptSelection.asFlow().map {},
            prefs.dictate.stylePromptCustom.asFlow().map {},
            prefs.dictate.customWords.asFlow().map {},
            prefs.dictate.wearStandaloneEnabled.asFlow().map {},
            prefs.dictate.hapticFeedback.asFlow().map {},
            prefs.dictate.requestTimeout.asFlow().map {},
            // The standalone rewording chain.
            prefs.dictate.rewordingProviderId.asFlow().map {},
            prefs.dictate.rewordingEnabled.asFlow().map {},
            prefs.dictate.wearAutoRewordingEnabled.asFlow().map {},
            prefs.dictate.autoFormattingEnabled.asFlow().map {},
            prefs.dictate.systemPromptSelection.asFlow().map {},
            prefs.dictate.systemPromptCustom.asFlow().map {},
            // The reasoning setting lives in the account since 2026-11-04, so providerAccounts above covers it.
            // The automatic prompts, with their own reasoning level, live in prompts.db.
            PromptsDatabaseHelper.getInstance(context).revision.map {},
        ).debounce(500L).collectIn(scope) {
            // No watch app has ever asked: the keys stay on the phone.
            if (watchAppIsListening(context)) {
                // Says only that it happened: the payload carries the keys.
                runCatching { dataLayer.withLock { put(context) } }
                    .onSuccess { Log.i(TAG, "settings: republished after a change") }
                    .onFailure { Log.w(TAG, "settings: republish after a change failed", it) }
            }
        }
    }

    /**
     * [WearPublishGate.mayPublishOnChange], asked of this phone. A gate file that cannot be read is a no.
     * No watch in reach right now is not: the data layer keeps the item and replicates it when the watch is
     * back, so a change made meanwhile (an API key removed) still reaches it.
     */
    private fun watchAppIsListening(context: Context): Boolean {
        val seen = runCatching { gate(context).getBoolean(KEY_COMPANION_SEEN, false) }.getOrDefault(false)
        if (!seen) return false
        return WearPublishGate.mayPublishOnChange(companionSeen = true)
    }

    /**
     * Versions before the gate published at every start. On a phone no watch app ever asked, that snapshot
     * (keys included) may still sit with Play services: delete it, once. A watch app that does exist asks
     * again when it is next opened and gets a fresh one.
     *
     * Under [dataLayer], with the gate read again inside it and the delete awaited: a watch that asks while
     * this runs gets its snapshot after the delete, never deleted by it, and once this process published,
     * nothing is deleted any more.
     */
    private suspend fun removeSnapshotNoWatchAskedFor(context: Context) = dataLayer.withLock {
        runCatching {
            val gate = gate(context)
            val may = WearPublishGate.mayRemoveOldSnapshot(
                companionSeen = gate.getBoolean(KEY_COMPANION_SEEN, false),
                alreadyRemoved = gate.getBoolean(KEY_OLD_SNAPSHOT_REMOVED, false),
                publishedThisRun = publishedThisRun,
            )
            if (may) {
                // No host: the item with this path, whichever node made it.
                val uri = Uri.Builder().scheme("wear").path(DictateWearProtocol.PATH_SETTINGS).build()
                Wearable.getDataClient(context).deleteDataItems(uri).await()
                gate.edit().putBoolean(KEY_OLD_SNAPSHOT_REMOVED, true).apply()
            }
        }.onFailure { Log.w(TAG, "settings: could not remove the old snapshot", it) }
        Unit
    }

    /** A small private file, not part of any backup: whether a watch app has ever asked this phone. */
    private fun gate(context: Context): SharedPreferences =
        context.getSharedPreferences("dictate_wear_gate", Context.MODE_PRIVATE)

    private const val KEY_COMPANION_SEEN = "companion_seen"
    private const val KEY_OLD_SNAPSHOT_REMOVED = "old_snapshot_removed"
    private const val TAG = "DictateWear"
}
