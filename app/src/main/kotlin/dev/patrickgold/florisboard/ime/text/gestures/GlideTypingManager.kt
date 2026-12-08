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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.florisboard.lib.kotlin.collectLatestIn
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
     * [scope], read by decodes under the read lock, so a decode never sees a half-built index and decodes
     * still run side by side. Nothing that holds it suspends.
     */
    private val classifierLock = ReentrantReadWriteLock()

    /** A layout handed over by the keyboard view: its keys, the language, and the key width at that moment. */
    private class Layout(val keys: List<TextKey>, val subtype: Subtype, val keyWidth: Float)

    private val layouts = GlideLayoutHandOff<Layout> { it.keys to it.subtype }

    init {
        // Switching either personal dictionary off or on changes the vocabulary just as much as editing a
        // word in it does (issue #263). The first emission arrives before anything is built, where
        // invalidateWordData is a no-op by design.
        prefs.dictionary.enableFlorisUserDictionary.asFlow().collectLatestIn(scope) { invalidateWordData() }
        prefs.dictionary.enableSystemUserDictionary.asFlow().collectLatestIn(scope) { invalidateWordData() }
    }

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        updateSuggestionsAsync(MAX_SUGGESTION_COUNT, true) {
            glideTypingClassifier.clear()
        }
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
     * [scope]. Until that is done a swipe takes the "not ready" path (see [updateSuggestionsAsync]), the same
     * one as before any layout was set.
     */
    fun setLayout(keys: List<TextKey>) {
        if (keys.isEmpty()) return
        val layout = Layout(keys, subtypeManager.activeSubtype, keys.first().visibleBounds.width)
        if (!layouts.offer(layout)) return
        scope.launch {
            classifierLock.write {
                layouts.drain { glideTypingClassifier.setLayout(it.keys, it.subtype, it.keyWidth) }
            }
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
            classifierLock.write {
                glideTypingClassifier.invalidateWordData(subtypeManager.activeSubtype)
            }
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
        // A layout still being handed over (A8-01) counts as not ready: the classifier may still hold the
        // previous one. Checked first, so the classifier's own state is read after the worker published it.
        if (!layouts.isSettled || !glideTypingClassifier.ready) {
            callback.invoke(false)
            return
        }

        scope.launch(Dispatchers.Default) {
            var finished = false
            try {
                val suggestions = classifierLock.read {
                    glideTypingClassifier.getSuggestions(MAX_SUGGESTION_COUNT, true)
                }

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
                // this job was cancelled. Only a glide being committed can have set the hold: a preview
                // must not take away the one a finished glide has just set.
                if (!finished) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        if (commit) nlpManager.releaseHeldSuggest()
                        callback.invoke(false)
                    }
                }
            }
        }
    }
}
