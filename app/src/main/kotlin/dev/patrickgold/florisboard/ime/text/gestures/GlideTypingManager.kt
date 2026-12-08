/*
 * Copyright (C) 2025 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.text.gestures

import android.content.Context
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.backgroundFailureHandler
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.florisboard.lib.devtools.flogError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.florisboard.lib.kotlin.collectLatestIn
import kotlin.math.min

/**
 * Handles the [GlideTypingClassifier]. Basically responsible for linking [GlideTypingGesture.Detector]
 * with [GlideTypingClassifier].
 */
class GlideTypingManager(context: Context) : GlideTypingGesture.Listener {
    companion object {
        private const val MAX_SUGGESTION_COUNT = 8

        /** How long a key waits for the glide just before it to be decoded and written ([flushPendingCommit]). */
        private const val FLUSH_WAIT_MS = 300L
    }

    private val prefs by FlorisPreferenceStore
    private val keyboardManager by context.keyboardManager()
    private val nlpManager by context.nlpManager()
    private val subtypeManager by context.subtypeManager()

    private val scope = CoroutineScope(
        Dispatchers.Default + SupervisorJob() + backgroundFailureHandler("glide typing"),
    )
    private var glideTypingClassifier = StatisticalGlideTypingClassifier(context)
    private var lastTime = System.currentTimeMillis()

    init {
        // Switching either personal dictionary off or on changes the vocabulary just as much as editing a
        // word in it does (issue #263). The first emission arrives before anything is built, where
        // invalidateWordData is a no-op by design.
        prefs.dictionary.enableFlorisUserDictionary.asFlow().collectLatestIn(scope) { invalidateWordData() }
        prefs.dictionary.enableSystemUserDictionary.asFlow().collectLatestIn(scope) { invalidateWordData() }
    }

    /**
     * Counts glides that have ended (lifted or cancelled), main thread only. A preview carries the count it
     * was started under, and one that comes back after its glide ended is dropped: it used to replace the
     * finished glide's alternatives with its single word, or show a word decoded from an emptied path
     * (audit A2-06).
     */
    private var glideGeneration = 0

    /**
     * The decode of the last lifted glide, until its word is written. Main thread only.
     *
     * Neither this nor [glideGeneration] has a lock: [flushPendingCommit] and [finishCommit] rely on every key
     * event that writes text running on Main too — key-up, and the held-Backspace repeat ticks, which
     * [dev.patrickgold.florisboard.ime.input.InputEventDispatcher] runs on Main since audit A2-09. A key path
     * moved off Main would race the glided word's write and needs a lock here first.
     */
    private var pendingCommit: PendingCommit? = null

    private class PendingCommit(val decode: Deferred<List<String>>) {
        /** [flushPendingCommit] has blocked on this decode once; later keys do not wait for it again. */
        var waited = false
    }

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        // The glide before this one is written first, so two quick glides land in the order they were made.
        flushPendingCommit()
        glideGeneration++
        if (!glideTypingClassifier.ready) {
            glideTypingClassifier.clear()
            return
        }
        // This glide's own copy of its path: the next glide starts on an empty one.
        val path = glideTypingClassifier.detachGesture()
        val decode = scope.async { glideTypingClassifier.getSuggestions(path, MAX_SUGGESTION_COUNT) }
        val pending = PendingCommit(decode)
        pendingCommit = pending
        scope.launch(Dispatchers.Main) {
            try {
                finishCommit(pending, decode.await())
            } finally {
                // A decode that failed (the scope's handler logs it) writes nothing; its slot goes with it.
                if (pendingCommit === pending) pendingCommit = null
            }
        }
    }

    /**
     * Writes the last lifted glide's word now if its decode is still on its way, waiting for it up to
     * [FLUSH_WAIT_MS]. Called on the main thread before a key is handled ([KeyboardManager.onInputKeyUp]) and
     * before the next glide is decoded, so a quick `.`, `?` or Backspace after a glide acts behind the glided
     * word, not in front of it (audit A2-06). A decode slower than that leaves the key to go first, as before.
     * Main waits at most once per lifted glide: after a timed-out wait, later keys only write the word if its
     * decode has finished by then, so a slow or hung decode cannot lag every following key.
     */
    fun flushPendingCommit() {
        val pending = pendingCommit ?: return
        if (pending.waited && !pending.decode.isCompleted) return
        pending.waited = true
        val suggestions = try {
            runBlocking { withTimeoutOrNull(FLUSH_WAIT_MS) { pending.decode.await() } } ?: return
        } catch (e: Exception) {
            // The decode failed: nothing to write. Its own coroutine reports the failure.
            if (pendingCommit === pending) pendingCommit = null
            return
        }
        try {
            finishCommit(pending, suggestions)
        } catch (e: Exception) {
            // Inside the handling of a key: a failed glide commit must not take the keystroke down with it.
            flogError { "TypeBetter: glide commit before a key failed, dropped: ${e.stackTraceToString()}" }
        }
    }

    /** Writes [pending]'s word, once: whichever of its own coroutine and [flushPendingCommit] gets here first. */
    private fun finishCommit(pending: PendingCommit, suggestions: List<String>) {
        if (pendingCommit !== pending) return
        pendingCommit = null
        showSuggestions(suggestions, MAX_SUGGESTION_COUNT, commit = true)
    }

    override fun onGlideCancelled() {
        glideGeneration++
        glideTypingClassifier.clear()
    }

    override fun onGlideAddPoint(point: GlideTypingGesture.Detector.Position) {
        val normalized = GlideTypingGesture.Detector.Position(point.x, point.y)

        this.glideTypingClassifier.addGesturePoint(normalized)

        val time = System.currentTimeMillis()
        if (prefs.glide.showPreview.get() && time - lastTime > prefs.glide.previewRefreshDelay.get()) {
            launchPreview()
            lastTime = time
        }
    }

    /** Decodes the glide so far and shows its best word in the strip, unless the glide has ended by then. */
    private fun launchPreview() {
        if (!glideTypingClassifier.ready) return
        val generation = glideGeneration
        val path = glideTypingClassifier.snapshotGesture()
        scope.launch {
            val suggestions = glideTypingClassifier.getSuggestions(path, MAX_SUGGESTION_COUNT)
            withContext(Dispatchers.Main) {
                if (generation == glideGeneration) showSuggestions(suggestions, 1, commit = false)
            }
        }
    }

    /**
     * Change the layout of the internal gesture classifier
     */
    fun setLayout(keys: List<TextKey>) {
        if (keys.isNotEmpty()) {
            glideTypingClassifier.setLayout(keys, subtypeManager.activeSubtype)
        }
    }

    /**
     * Tell the classifier that the vocabulary changed — a personal word was added, edited or removed
     * (issue #263). Without this the index and its pruner are built once per subtype and keep answering from
     * the vocabulary as it was, so a word added without leaving the keyboard could not be swiped.
     *
     * Off the main thread: rebuilding the index walks the whole dictionary. Nothing is being swiped at the
     * moment a word is added, so it does not race with a gesture in practice.
     */
    fun invalidateWordData() {
        scope.launch {
            glideTypingClassifier.invalidateWordData(subtypeManager.activeSubtype)
        }
    }

    /**
     * Passes a decode's [suggestions] on to the strip, and writes the best one if [commit] is set. Main thread.
     */
    private fun showSuggestions(suggestions: List<String>, maxSuggestionsToShow: Int, commit: Boolean) {
        // On completion, keep the alternatives in the suggestion strip: holdNext makes the
        // resetSuggestions that the commit below triggers a no-op, so they aren't wiped (issue #127).
        // Only when a word is about to be written: a glide that decoded to nothing commits nothing,
        // and the hold would swallow the suggestions for the next keystroke instead.
        val willCommit = commit && suggestions.isNotEmpty()
        var finished = false
        try {
            // Once for the whole strip: it reads the text before the cursor.
            val startsSentence = keyboardManager.glideStartsSentence()
            val suggestionList = buildList {
                suggestions.subList(
                    1.coerceAtMost(min(commit.compareTo(false), suggestions.size)),
                    maxSuggestionsToShow.coerceAtMost(suggestions.size)
                ).map { keyboardManager.glideCase(it, startsSentence) }.forEach {
                    add(WordSuggestionCandidate(it, confidence = 1.0))
                }
            }
            nlpManager.suggestDirectly(suggestionList, holdNext = willCommit)
            if (willCommit) {
                keyboardManager.commitGesture(suggestions.first(), alternatives = suggestions.drop(1))
            }
            finished = true
        } finally {
            // A commit that threw must not leave a hold standing for a commit that never happened: it would
            // swallow the next suggestions. Only a glide being committed can have set it: a preview must not
            // take away the one a finished glide has just set.
            if (!finished && willCommit) nlpManager.releaseHeldSuggest()
        }
    }
}
