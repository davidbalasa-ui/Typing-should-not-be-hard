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
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.backgroundFailureHandler
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.florisboard.lib.kotlin.collectLatestIn
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import kotlin.math.min

/**
 * Handles the [GlideTypingClassifier]. Basically responsible for linking [GlideTypingGesture.Detector]
 * with [GlideTypingClassifier].
 */
class GlideTypingManager(context: Context) : GlideTypingGesture.Listener {
    companion object {
        private const val MAX_SUGGESTION_COUNT = 8

        /**
         * How long a glide finished while the index is still being built waits for it before it is given up
         * (A8-01 review). A cold build takes about 1-3 s; one that fails settles at once, so this only bounds
         * a build that hangs.
         */
        private const val BUILD_WAIT_MS = 4_000L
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

    /**
     * Guards the classifier's layout, vocabulary and index (A8-01): built and rebuilt under the write lock on
     * [classifierWriter], read by decodes under the read lock, so a decode never sees a half-built index and
     * decodes still run side by side. Nothing that holds it suspends.
     *
     * A decode only takes it once no build is queued or running ([classifierIdle]): a preview is skipped
     * meanwhile and a finished glide waits by suspending ([awaitClassifierIdle]), so no thread of
     * [Dispatchers.Default], which the keyboard's own state updates share, sits parked on it for a build.
     */
    private val classifierLock = ReentrantReadWriteLock()

    /**
     * Runs the builds one at a time (A8-01 review): a layout hand-off or a vocabulary change made while a
     * build runs queues behind it here instead of parking another [Dispatchers.Default] thread on the lock.
     */
    private val classifierWriter = Dispatchers.Default.limitedParallelism(1)

    /** Builds queued or running on [classifierWriter]. */
    private val pendingBuilds = AtomicInteger(0)

    /** Counts finished builds: a finished glide waiting in [awaitClassifierIdle] looks again at each one. */
    private val buildsDone = MutableStateFlow(0L)

    /** A layout handed over by the keyboard view: its keys, the language, the key width and key map then. */
    private class Layout(
        val keys: List<TextKey>,
        val subtype: Subtype,
        val keyWidth: Float,
        val keyMap: GlideKeyMap,
    )

    private val layouts = GlideLayoutHandOff<Layout> { it.keys to it.subtype }

    /** The last glide still waiting for a build ([awaitClassifierIdle]); the next one is written after it. */
    private var waitingGlide: Job? = null

    /** No build queued or running: the classifier holds the last layout and vocabulary handed over. */
    private val classifierIdle: Boolean
        get() = pendingBuilds.get() == 0 && layouts.isSettled

    /**
     * Suspends until [classifierIdle], at most [BUILD_WAIT_MS]; false if it timed out. Every build bumps
     * [buildsDone] after it has left [pendingBuilds] and the hand-off, so no change is missed.
     */
    private suspend fun awaitClassifierIdle(): Boolean =
        withTimeoutOrNull(BUILD_WAIT_MS) { buildsDone.first { classifierIdle } } != null

    /** Runs [build] under the write lock on [classifierWriter], counted in [pendingBuilds]. */
    private fun launchBuild(build: () -> Unit) {
        pendingBuilds.incrementAndGet()
        scope.launch(classifierWriter) {
            classifierLock.write { build() }
        }.invokeOnCompletion {
            // Also for a job cancelled before it started, which never runs its body.
            pendingBuilds.decrementAndGet()
            buildsDone.update { it + 1 }
        }
    }

    init {
        // Switching either personal dictionary off or on changes the vocabulary just as much as editing a
        // word in it does (issue #263). The first emission arrives before anything is built, where
        // invalidateWordData is a no-op by design.
        prefs.dictionary.enableFlorisUserDictionary.asFlow().collectLatestIn(scope) { invalidateWordData() }
        prefs.dictionary.enableSystemUserDictionary.asFlow().collectLatestIn(scope) { invalidateWordData() }
    }

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        if (waitingGlide == null && classifierIdle && glideTypingClassifier.ready) {
            updateSuggestionsAsync(MAX_SUGGESTION_COUNT, true) {
                glideTypingClassifier.clear()
            }
            return
        }
        commitAfterBuild()
    }

    /**
     * A glide finished while the index is still being built (A8-01 review): about 1-3 s at a cold start, on
     * the first use of a language or after a new set of keys. It used to be dropped — the trail was drawn
     * and nothing was written. Now its path is taken out of the classifier (the next glide starts on an
     * empty one) and decoded once the build is done, at most [BUILD_WAIT_MS] later; glides made meanwhile
     * are written in the order they were made. Main thread.
     */
    private fun commitAfterBuild() {
        val path = glideTypingClassifier.detachGesture()
        val previous = waitingGlide
        lateinit var job: Job
        job = launchDecode(MAX_SUGGESTION_COUNT, commit = true, callback = {
            // Main thread, as is every read and write of [waitingGlide].
            if (waitingGlide === job) waitingGlide = null
        }) {
            previous?.join()
            if (!awaitClassifierIdle() || !glideTypingClassifier.ready) {
                null
            } else {
                classifierLock.read { glideTypingClassifier.getSuggestions(path, MAX_SUGGESTION_COUNT) }
            }
        }
        waitingGlide = job
    }

    override fun onGlideCancelled() {
        glideTypingClassifier.clear()
    }

    override fun onGlideAddPoint(point: GlideTypingGesture.Detector.Position) {
        val normalized = GlideTypingGesture.Detector.Position(point.x, point.y)

        this.glideTypingClassifier.addGesturePoint(normalized)

        val time = System.currentTimeMillis()
        if (prefs.glide.showPreview.get() && time - lastTime > prefs.glide.previewRefreshDelay.get()) {
            updateSuggestionsAsync(1, false) {}
            lastTime = time
        }
    }

    /**
     * Change the layout of the internal gesture classifier. Main thread.
     *
     * Only the hand-over happens here (A8-01): the language and the key width are read now, as before; the
     * vocabulary load and the ~50,000-word index, which used to hold the keyboard's first frame, are built on
     * [classifierWriter]. Until that is done a finished swipe waits for it ([commitAfterBuild]) and a preview
     * is skipped ([updateSuggestionsAsync]).
     */
    fun setLayout(keys: List<TextKey>) {
        if (keys.isEmpty()) return
        val subtype = subtypeManager.activeSubtype
        // The key map is built here, on the main thread, as before A8-01: it reads each key's popups, which
        // the keyboard manager refills on another thread, and the worker must not read them half refilled.
        val offered = layouts.offer(keys to subtype) {
            Layout(keys, subtype, keys.first().visibleBounds.width, GlideKeyMap(keys, subtype.primaryLocale.base))
        }
        if (!offered) return
        // A build that throws is reported by the scope's handler and counts as handled, so glide does not wait
        // on it; the same layout is accepted again (see [GlideLayoutHandOff.offer]) and the build retried on
        // the next recomposition that hands it over, typically the next time the keyboard is shown. Until
        // then glide stays not ready, as before any layout was set.
        launchBuild {
            layouts.drain { glideTypingClassifier.setLayout(it.keys, it.subtype, it.keyWidth, it.keyMap) }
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
        launchBuild {
            glideTypingClassifier.invalidateWordData(subtypeManager.activeSubtype)
        }
    }

    /**
     * Asks gesture classifier for suggestions and then passes that on to the smartbar.
     * Also commits the most confident suggestion if [commit] is set. All happens on an async executor.
     * NB: only fetches [MAX_SUGGESTION_COUNT] suggestions.
     *
     * @param callback Called when this function completes. Takes a boolean, which indicates if suggestions
     * were successfully set.
     */
    private fun updateSuggestionsAsync(maxSuggestionsToShow: Int, commit: Boolean, callback: (Boolean) -> Unit) {
        // A layout still being handed over or a vocabulary being rebuilt (A8-01) counts as not ready: the
        // classifier may still hold the previous one, and the decode would wait on the lock. Checked first, so
        // the classifier's own state is read after the worker published it. A finished glide does not come
        // here then ([onGlideComplete]); a preview is skipped.
        if (!classifierIdle || !glideTypingClassifier.ready) {
            callback.invoke(false)
            return
        }

        // Copied here, on the main thread that writes the path, not read by the worker while it grows.
        val path = glideTypingClassifier.snapshotGesture()
        launchDecode(maxSuggestionsToShow, commit, callback) {
            classifierLock.read {
                glideTypingClassifier.getSuggestions(path, MAX_SUGGESTION_COUNT)
            }
        }
    }

    /**
     * Runs [decode] on [scope] and passes its suggestions on to the smartbar, committing the best one if
     * [commit] is set. A decode that answers null is given up: nothing is shown or written, and [callback]
     * gets false, as for one that threw.
     */
    private fun launchDecode(
        maxSuggestionsToShow: Int,
        commit: Boolean,
        callback: (Boolean) -> Unit,
        decode: suspend () -> List<String>?,
    ): Job {
        return scope.launch(Dispatchers.Default) {
            var finished = false
            var holdSet = false
            try {
                val suggestions = decode() ?: return@launch

                withContext(Dispatchers.Main) {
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

                    // On completion, keep the alternatives in the suggestion strip: holdNext makes the
                    // resetSuggestions that the commit below triggers a no-op, so they aren't wiped (issue #127).
                    // Only when a word is about to be written: a glide that decoded to nothing commits nothing,
                    // and the hold would swallow the suggestions for the next keystroke instead.
                    val willCommit = commit && suggestions.isNotEmpty()
                    holdSet = willCommit
                    nlpManager.suggestDirectly(suggestionList, holdNext = willCommit)
                    if (willCommit) {
                        keyboardManager.commitGesture(suggestions.first(), alternatives = suggestions.drop(1))
                    }
                    finished = true
                    callback.invoke(true)
                }
            } finally {
                // A decode or commit that threw (the scope's handler logs it) must still end this glide:
                // without the callback its points would stay in the classifier and bend the next word, and
                // a hold set for a commit that then never happened would swallow the next suggestions.
                // On the main thread, where the hold and the classifier are otherwise touched, and even if
                // this job was cancelled. Only the hold this glide set itself is released: a preview, or a
                // glide given up before it got that far, must not take away the one another glide has just set.
                if (!finished) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        if (holdSet) nlpManager.releaseHeldSuggest()
                        callback.invoke(false)
                    }
                }
            }
        }
    }
}
