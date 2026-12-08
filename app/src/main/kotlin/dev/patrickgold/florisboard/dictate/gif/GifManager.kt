/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.gif

import android.content.Context
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.media.MediaCache
import dev.patrickgold.florisboard.dictate.media.MediaStaging
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.ime.editor.EditorInstance
import dev.patrickgold.florisboard.ime.keyboard.PrivateSession
import dev.patrickgold.florisboard.lib.devtools.flogError
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Ties the GIF backend together for the UI: builds the (provider-agnostic) [GifProvider] from the
 * user's settings, downloads a chosen GIF to a cache the app's FileProvider can serve, and inserts it
 * into the current editor via [EditorInstance.commitMedia] (with a clipboard fallback). Also records
 * usage in [GifHistory] and pings the provider for ranking.
 */
object GifManager {
    private val prefs by FlorisPreferenceStore

    /** The active provider. Reads the API key / customer id lazily on each call, so it stays valid
     *  even after the user changes their key in settings. The user's key wins; without one, the key
     *  built into release builds is used ([GifApiKey]). */
    val provider: GifProvider = KlipyGifProvider(
        apiKeyProvider = { GifApiKey.effective(prefs.gif.klipyApiKey.get()) },
        customerIdProvider = { prefs.gif.customerId.get() },
        contentFilterProvider = { prefs.gif.contentFilter.get() },
    )

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** One lock per cache file name, and how many callers currently hold or wait for it. */
    private class FileLock {
        val mutex = Mutex()
        var users = 0
    }

    private val fileLocks = HashMap<String, FileLock>()

    /**
     * Runs [block] while holding the lock for the cache file [name].
     *
     * Per file, not global: a second tap on a GIF that is still downloading waits here and then finds
     * the finished file instead of downloading it twice, while a tap on a *different* GIF goes ahead
     * at once rather than queueing behind a download the user may already have given up on. An entry
     * lives only while someone uses it, so the map never outgrows the downloads in flight.
     */
    private suspend fun <T> withFileLock(name: String, block: suspend () -> T): T {
        val lock = synchronized(fileLocks) {
            fileLocks.getOrPut(name) { FileLock() }.also { it.users++ }
        }
        try {
            return lock.mutex.withLock { block() }
        } finally {
            synchronized(fileLocks) {
                lock.users--
                if (lock.users == 0) fileLocks.remove(name)
            }
        }
    }

    /**
     * Outlives the panel: the ranking ping and the cache clean-up are nobody's business to wait for,
     * and must not be cut short when the panel that asked for the insert closes.
     */
    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Generates and persists a stable per-install id for KLIPY relevance/localization, if not set yet. */
    suspend fun ensureCustomerId() {
        if (prefs.gif.customerId.get().isBlank()) {
            prefs.gif.customerId.set(UUID.randomUUID().toString())
        }
    }

    /**
     * Downloads [item]'s full GIF into the media cache (reusing a finished file if present) and
     * returns it, or null on failure.
     *
     * The bytes go to a temporary file and only a complete download gets the final name
     * ([MediaStaging.stage]), so a file under that name is always whole: a failed, interrupted or
     * cancelled download leaves nothing behind and is simply tried again on the next tap.
     *
     * Cancellable: cancelling the caller cancels the HTTP call, which ends the download at once
     * instead of after up to its 30 s timeout.
     */
    private suspend fun download(context: Context, item: GifItem): File? {
        val safeName = item.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .take(64).ifBlank { "gif" }
        return withFileLock(safeName) {
            withContext(Dispatchers.IO) {
                try {
                    val file = File(MediaCache.dir(context), "$safeName.gif")
                    if (MediaStaging.isCompleteGif(file)) {
                        // Pruning drops the least recently modified files first; one that is being
                        // sent again right now is not the one to drop.
                        file.setLastModified(System.currentTimeMillis())
                        return@withContext file
                    }
                    // Versions before staging wrote straight into the final name, so a download
                    // that died there left a cut-off GIF under it. It is fetched again, whole.
                    if (file.exists()) file.delete()
                    fetchTo(file, item.fullGifUrl)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A cancelled call ends in an IOException ("Canceled"); that is not a failure.
                    ensureActive()
                    flogError { "Failed to download GIF ${item.id}: ${e.message}" }
                    null
                }
            }
        }
    }

    /**
     * Fetches [url] into [file] through [MediaStaging.stage]. Must run on an IO thread.
     *
     * OkHttp's execute() blocks and ignores coroutine cancellation, so a watcher coroutine waits for
     * this one to be cancelled and then cancels the call, which makes execute() or the body read
     * throw; stage() then deletes its temporary file on the way out.
     */
    private suspend fun fetchTo(file: File, url: String): File? = coroutineScope {
        val call = downloadClient.newCall(Request.Builder().url(url).build())
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) return@coroutineScope null
                val body = response.body ?: return@coroutineScope null
                MediaStaging.stage(file) { out -> body.byteStream().copyTo(out) }
            }
        } finally {
            // Done either way: stop the watcher (cancelling a finished call does nothing).
            canceller.cancel()
        }
    }

    /**
     * Downloads [item] and inserts it into the current editor. On success (inserted or copied to the
     * clipboard) the GIF is recorded in the history and a best-effort share ping is sent.
     *
     * Returns as soon as the GIF is committed. The ping is not waited for (it can take as long as its
     * 30 s timeout on a bad connection, and the panel stays open until this returns), and it is not
     * sent at all from a private session: it tells the provider which GIF this install just used.
     */
    suspend fun insertGif(context: Context, item: GifItem): EditorInstance.MediaCommitResult {
        val file = download(context, item) ?: return EditorInstance.MediaCommitResult.FAILED
        val editorInstance by context.editorInstance()
        var result = EditorInstance.MediaCommitResult.FAILED
        try {
            // Committing rich content talks to the InputConnection — do it on the main thread.
            withContext(Dispatchers.Main) {
                result = editorInstance.commitMedia(file, MIME_GIF, item.title?.ifBlank { "GIF" } ?: "GIF")
            }
        } finally {
            // A GIF that reached the editor is recorded even if this insert was cancelled right
            // after (the panel closed, or another GIF was tapped).
            if (result != EditorInstance.MediaCommitResult.FAILED) {
                withContext(NonCancellable) {
                    val isPrivate = PrivateSession.isActive(context)
                    GifHistoryHelper.addInsertedGif(prefs, isPrivate, item)
                    if (!isPrivate) {
                        backgroundScope.launch { provider.registerShare(item.id) }
                    }
                }
            }
        }
        // Until this was here only the sticker panel pruned this directory, so the GIFs of someone
        // who never sends stickers piled up past the cache's budget.
        val appContext = context.applicationContext
        backgroundScope.launch { MediaCache.prune(appContext) }
        return result
    }

    const val MIME_GIF = "image/gif"
}
