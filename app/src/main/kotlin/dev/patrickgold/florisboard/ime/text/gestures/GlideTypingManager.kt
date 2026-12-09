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
import dev.patrickgold.florisboard.lib.devtools.flogError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.florisboard.lib.kotlin.collectLatestIn
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantReadWriteLock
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
         * How long a key waits for the glides just before it to be decoded and written ([flushPendingCommit]),
         * all together.
         */
        private const val FLUSH_WAIT_MS = 300L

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
     * meanwhile and a finished glide waits by suspending ([awaitClassifierIdle]); both then only try the lock
     * ([tryDecodeLocked]), so no thread of [Dispatchers.Default], which the keyboard's own state updates
     * share, sits parked on it for a build.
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

    /** A layout handed over by the keyboard view: its keys, the language and the key map then. */
    private class Layout(
        val keys: List<TextKey>,
        val subtype: Subtype,
        val keyMap: GlideKeyMap,
    )

    private val layouts = GlideLayoutHandOff<Layout> { it.keys to it.subtype }

    /** No build queued or running: the classifier holds the last layout and vocabulary handed over. */
    private val classifierIdle: Boolean
        get() = pendingBuilds.get() == 0 && layouts.isSettled

    /**
     * The language of the last layout handed over ([setLayout]). Volatile: set on Main, read by decodes.
     *
     * A build for a new language that fails leaves the classifier [StatisticalGlideTypingClassifier.ready]
     * for the previous one (A8-01 review): glides would be decoded as words of the language the user just left.
     */
    @Volatile
    private var handedOverSubtype: Subtype? = null

    /** The classifier has an index, and it is for the language of the layout on screen. */
    private val classifierReady: Boolean
        get() = glideTypingClassifier.ready && glideTypingClassifier.builtSubtype == handedOverSubtype

    /**
     * Suspends until [classifierIdle]. Every build bumps [buildsDone] after it has left [pendingBuilds] and the
     * hand-off, so no change is missed.
     */
    private suspend fun awaitClassifierIdle() {
        buildsDone.first { classifierIdle }
    }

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

    /** A decode that got the read lock: [words] is null when the classifier was not [classifierReady]. */
    private class Decoded(val words: List<String>?)

    /**
     * Decodes [path] against the classifier's current index under the read lock, or answers null at once if a
     * build holds the lock (A8-01 review): checking [classifierIdle] and then waiting on the lock left a window
     * in which a decode could park a [Dispatchers.Default] thread for a whole build. Any thread but Main.
     */
    private fun tryDecodeLocked(path: StatisticalGlideTypingClassifier.Gesture): Decoded? {
        val lock = classifierLock.readLock()
        if (!lock.tryLock()) return null
        try {
            if (!classifierReady) return Decoded(null)
            return Decoded(glideTypingClassifier.getSuggestions(path, MAX_SUGGESTION_COUNT))
        } finally {
            lock.unlock()
        }
    }

    /**
     * A lifted glide's decode: at once when no build is queued or running, else once the build is done — at
     * most [BUILD_WAIT_MS] later, null (nothing written) if it is not, or if the build left glide without an
     * index. [pending]'s [PendingCommit.awaitingBuild] says meanwhile which of the two it is doing.
     */
    private suspend fun decodeWhenIdle(
        path: StatisticalGlideTypingClassifier.Gesture,
        pending: PendingCommit,
    ): List<String>? = withTimeoutOrNull(BUILD_WAIT_MS) { decodeOnceIdle(path, pending) }

    private suspend fun decodeOnceIdle(
        path: StatisticalGlideTypingClassifier.Gesture,
        pending: PendingCommit,
    ): List<String>? {
        while (true) {
            // Checked again here, not only when the glide ended: a build may have been queued since.
            if (classifierIdle) {
                pending.awaitingBuild = false
                // Null only when a build took the write lock after the check above; it is then counted in
                // [pendingBuilds] until it is done, so the wait below does not spin.
                val decoded = tryDecodeLocked(path)
                if (decoded != null) return decoded.words
            }
            pending.awaitingBuild = true
            awaitClassifierIdle()
        }
    }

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
     * The decodes of the lifted glides whose words are not written yet, oldest first; they are written in
     * that order. Usually one at most; several while the index is being built (A8-01), when each lifted glide
     * waits for the build. Main thread only.
     *
     * Neither this nor [glideGeneration] has a lock: [flushPendingCommit] and [writeSettledCommits] rely on
     * every key event that writes text running on Main too — key-up, and the held-Backspace repeat ticks,
     * which [dev.patrickgold.florisboard.ime.input.InputEventDispatcher] runs on Main since audit A2-09. A key
     * path moved off Main would race the glided word's write and needs a lock here first.
     */
    private val pendingCommits = ArrayDeque<PendingCommit>()

    /**
     * Counts the editor fields the keyboard has been attached to ([onEditorChanged]), main thread only. A glide
     * is only written into the field it was made in (A8-01 review): one lifted in a chat box during a build
     * used to be written into whichever field or app had the keyboard when the build finished.
     */
    private var editorSession = 0

    /**
     * A lifted glide, made in editor session [session]. Its [decode] answers null when there is nothing to
     * write (given up waiting for a build, or no index).
     */
    private class PendingCommit(val session: Int, awaitingBuild: Boolean) {
        lateinit var decode: Deferred<List<String>?>

        /** The decode is waiting for a build ([decodeWhenIdle]): a key cannot wait that out. Any thread. */
        @Volatile
        var awaitingBuild = awaitingBuild

        /** [flushPendingCommit] has blocked on this decode once; later keys do not wait for it again. */
        var waited = false

        /**
         * A key that writes text went ahead of this glide, or the field changed: its word is never written
         * (see [GlideCommitRules]). Main.
         */
        var overtaken = false

        /** The decode is over (done, given up or failed): [words] is what to write, null for nothing. Main. */
        var settled = false
        var words: List<String>? = null

        fun settle(words: List<String>?) {
            if (settled) return
            settled = true
            this.words = words
        }

        /** Settles from the finished [decode]; it does not wait. Main. */
        fun settleFromDecode() {
            if (settled) return
            val words = try {
                runBlocking { decode.await() }
            } catch (e: Exception) {
                // The decode failed: nothing to write. Its own coroutine reports the failure.
                null
            }
            settle(words)
        }
    }

    override fun onGlideComplete(data: GlideTypingGesture.Detector.PointerData) {
        // The glides before this one that are already decoded are written first; the rest are written in the
        // order they were made, ahead of this one, as their decodes come in.
        writeSettledCommits()
        glideGeneration++
        // A layout still being handed over or a vocabulary being rebuilt (A8-01): checked first, so the
        // classifier's own state is read after the worker published it.
        val idle = classifierIdle
        if (idle && !classifierReady) {
            // No index for these keys, and none on its way (nothing handed over yet, or its build failed).
            glideTypingClassifier.clear()
            return
        }
        // This glide's own copy of its path: the next glide starts on an empty one.
        val path = glideTypingClassifier.detachGesture()
        // A glide finished while the index is still being built (A8-01 review): about 1-3 s at a cold start, on
        // the first use of a language or after a new set of keys. It used to be dropped — the trail was drawn
        // and nothing was written. Now it is decoded once the build is done, unless a key that writes text has
        // gone ahead of it or the field has changed by then ([flushPendingCommit], [onEditorChanged]).
        val pending = PendingCommit(editorSession, awaitingBuild = !idle)
        pending.decode = scope.async { decodeWhenIdle(path, pending) }
        pendingCommits.addLast(pending)
        scope.launch(Dispatchers.Main) {
            var words: List<String>? = null
            try {
                words = pending.decode.await()
            } finally {
                // A decode that failed (the scope's handler logs it) writes nothing, and does not hold up the
                // glides after it. One overtaken meanwhile is no longer queued, so nothing writes it.
                pending.settle(words)
                writeSettledCommits()
            }
        }
    }

    /**
     * Writes the words of the glides lifted before now whose decodes are still on their way, waiting for them
     * up to [FLUSH_WAIT_MS] in all. Called on the main thread before a key is handled
     * ([KeyboardManager.onInputKeyUp]), so a quick `.`, `?` or Backspace after a glide acts behind the glided
     * word, not in front of it (audit A2-06).
     *
     * A decode slower than that, or one waiting for the index to be built (A8-01; not waited for at all, it
     * cannot finish in time), lets the key go first. If the key writes text ([keyWritesText]), that glide and
     * every one queued after it are overtaken and never written (A8-01 review): written later they would land
     * behind or inside the words typed meanwhile. A key that writes nothing (Shift, a layer key) leaves them
     * queued. Main waits at most once per lifted glide, so a slow or hung decode cannot lag every key.
     */
    fun flushPendingCommit(keyWritesText: Boolean = true) {
        val deadline = System.nanoTime() + FLUSH_WAIT_MS * 1_000_000L
        while (true) {
            val pending = pendingCommits.firstOrNull() ?: return
            val left = (deadline - System.nanoTime()) / 1_000_000L
            val action = GlideCommitRules.beforeKey(
                decodeOver = pending.settled || pending.decode.isCompleted,
                awaitingBuild = pending.awaitingBuild,
                alreadyWaited = pending.waited,
                msLeft = left,
                keyWritesText = keyWritesText,
            )
            when (action) {
                GlideCommitRules.BeforeKey.WAIT -> {
                    pending.waited = true
                    runBlocking { withTimeoutOrNull(left) { pending.decode.join() } }
                }
                GlideCommitRules.BeforeKey.WRITE -> {
                    pending.settleFromDecode()
                    pendingCommits.removeFirst()
                    writeCommit(pending)
                }
                GlideCommitRules.BeforeKey.OVERTAKE -> {
                    dropPendingCommits()
                    return
                }
                GlideCommitRules.BeforeKey.LEAVE -> return
            }
        }
    }

    /**
     * The keyboard was attached to another field, or detached from one (FlorisImeService's onStartInput and
     * onFinishInput). Main thread. The glides still waiting for their decode belong to the field they were made
     * in and are never written (A8-01 review).
     */
    fun onEditorChanged() {
        editorSession++
        dropPendingCommits()
    }

    /** Takes every queued glide off [pendingCommits] unwritten; their decodes run out and write nothing. */
    private fun dropPendingCommits() {
        for (pending in pendingCommits) pending.overtaken = true
        pendingCommits.clear()
    }

    /** Writes, oldest first, the lifted glides whose decodes are over, up to the first one still decoding. */
    private fun writeSettledCommits() {
        while (true) {
            val pending = pendingCommits.firstOrNull() ?: return
            if (!pending.settled) return
            pendingCommits.removeFirst()
            writeCommit(pending)
        }
    }

    /** Writes [pending]'s word; taken off [pendingCommits] first, so it is written once. Main thread. */
    private fun writeCommit(pending: PendingCommit) {
        // Also checked here, not only by being off the queue: whatever path reaches this, a glide is never
        // written once overtaken or into another field than its own.
        if (!GlideCommitRules.writesWhenSettled(pending.overtaken, pending.session, editorSession)) return
        val words = pending.words ?: return
        try {
            showSuggestions(words, MAX_SUGGESTION_COUNT, commit = true)
        } catch (e: Exception) {
            // Possibly inside the handling of a key: a failed glide commit must not take the keystroke, or the
            // glides queued after it, down with it.
            flogError { "TypeBetter: glide commit failed, dropped: ${e.stackTraceToString()}" }
        }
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
        // Skipped while a layout is still being handed over or a vocabulary rebuilt (A8-01): the classifier may
        // still hold the previous one, and the decode would wait on the lock. Checked first, so the
        // classifier's own state is read after the worker published it.
        if (!classifierIdle || !classifierReady) return
        val generation = glideGeneration
        val path = glideTypingClassifier.snapshotGesture()
        scope.launch {
            // Skipped too if a build was queued or took the lock since (A8-01 review): never wait on the lock.
            if (!classifierIdle) return@launch
            val suggestions = tryDecodeLocked(path)?.words ?: return@launch
            withContext(Dispatchers.Main) {
                if (generation == glideGeneration) showSuggestions(suggestions, 1, commit = false)
            }
        }
    }

    /**
     * Change the layout of the internal gesture classifier. Main thread.
     *
     * Only the hand-over happens here (A8-01): the language and the key map are taken now; the vocabulary load
     * and the ~50,000-word index, which used to hold the keyboard's first frame, are built on
     * [classifierWriter]. Until that is done a finished swipe waits for it ([onGlideComplete]) and a preview
     * is skipped ([launchPreview]). The point spacing is measured on the laid-out keys as each glide starts
     * (audit A2-04).
     */
    fun setLayout(keys: List<TextKey>) {
        if (keys.isEmpty()) return
        val subtype = subtypeManager.activeSubtype
        // The key map is built here, on the main thread, as before A8-01: it reads each key's popups, which
        // the keyboard manager refills on another thread, and the worker must not read them half refilled.
        val offered = layouts.offer(keys to subtype) {
            Layout(keys, subtype, GlideKeyMap(keys, subtype.primaryLocale.base))
        }
        // Set even when the offer is refused (a repeat, or a failed build still in its retry pause), so that
        // glides are never decoded against an earlier language's index while this one is on screen.
        handedOverSubtype = subtype
        if (!offered) return
        // A build that throws is reported by the scope's handler and counts as handled, so glide does not wait
        // on it; the same layout is accepted again (see [GlideLayoutHandOff.offer]) and the build retried on
        // the first recomposition that hands it over once [GlideLayoutHandOff.RETRY_AFTER_MS] have passed, not
        // on every one (A8-01 review). Until then glide stays not ready, as before any layout was set.
        launchBuild {
            layouts.drain { glideTypingClassifier.setLayout(it.keys, it.subtype, it.keyMap) }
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
     * Passes a decode's readings ([decoded]) on to the strip, and writes the best one if [commit] is set. Main thread.
     */
    private fun showSuggestions(decoded: List<String>, maxSuggestionsToShow: Int, commit: Boolean) {
        // A word about to be written is spelled by the word in front where two spellings share its path
        // (`its`, `it's`). Not a preview: it is replaced before anything is written.
        val suggestions = if (commit) {
            runCatching { keyboardManager.glideReadingsInContext(decoded) }.getOrDefault(decoded)
        } else {
            decoded
        }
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
