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
import androidx.collection.LruCache
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.text.keyboard.TextKey
import dev.patrickgold.florisboard.lib.devtools.flogError
import dev.patrickgold.florisboard.nlpManager
import java.util.*
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Classifies gestures by comparing them with an "ideal gesture".
 *
 * Check out Étienne Desticourt's excellent write up at https://github.com/AnySoftKeyboard/AnySoftKeyboard/pull/1870
 */
class StatisticalGlideTypingClassifier internal constructor(
    private val vocabulary: Vocabulary,
) : GlideTypingClassifier {
    constructor(context: Context) : this(NlpVocabulary(context))

    /**
     * Where the words to match a gesture against come from, and how common each one is. The app asks the
     * NLP manager; a test hands in a fixed dictionary, so the classifier can be measured without a device.
     */
    interface Vocabulary {
        fun words(subtype: Subtype): List<String>
        fun frequency(subtype: Subtype, word: String): Double

        /**
         * TypeBetter usage ranking: the user's lead for each word (0 for most), in log units; it multiplies
         * the word's weight by e^lead, capped at e (a word they write all day beats a near-equal shape, never
         * a clearly better one).
         */
        fun usageBoosts(subtype: Subtype): (String) -> Double = { 0.0 }
    }

    private class NlpVocabulary(context: Context) : Vocabulary {
        private val nlpManager by context.nlpManager()
        override fun words(subtype: Subtype) = nlpManager.getListOfWords(subtype)
        override fun frequency(subtype: Subtype, word: String) = nlpManager.getFrequencyForWord(subtype, word)
        override fun usageBoosts(subtype: Subtype) = nlpManager.usageBoostsFor(subtype)
    }

    private val gesture = Gesture()
    private var keyMap = GlideKeyMap(emptyList(), Locale.ROOT)
    private var words: List<String> = emptyList()
    // Volatile: replaced on the glide manager's worker (A8-01), read on the main thread by [refreshGeometry].
    @Volatile
    private var keys: ArrayList<TextKey> = arrayListOf()
    private lateinit var pruner: Pruner
    // Volatile: written on the glide manager's worker, read on the main thread through [ready] (A8-01).
    @Volatile
    private var wordDataSubtype: Subtype? = null
    @Volatile
    private var layoutSubtype: Subtype? = null
    @Volatile
    private var currentSubtype: Subtype? = null
    val ready: Boolean
        get() = currentSubtype == layoutSubtype && wordDataSubtype == layoutSubtype && wordDataSubtype != null

    /**
     * The language of the layout the index was last built for. A build for a new language that failed leaves
     * this, and [ready], on the previous one; the glide manager compares it with the language it handed over.
     */
    val builtSubtype: Subtype?
        get() = layoutSubtype
    private val prunerCache = LruCache<Subtype, Pruner>(PRUNER_CACHE_SIZE)

    /**
     * The minimum distance between points to be added to a gesture: a quarter of a key, squared. Measured from
     * the keys as they are laid out ([refreshGeometry]), on the main thread as a glide starts; 0 until they have
     * a size.
     */
    @Volatile
    private var distanceThresholdSquared = 0

    /**
     * The key geometry [distanceThresholdSquared] was measured on. Volatile: [setLayout] runs on the glide
     * manager's worker (A8-01) and forgets it there, so the main thread measures the new keys at the next glide.
     */
    @Volatile
    private var measuredGeometry: KeyGeometry? = null

    companion object {
        /**
         * Describes the allowed length variance in a gesture. If a gesture is too long or too short, it is immediately
         * discarded to save cycles.
         */
        private const val PRUNING_LENGTH_THRESHOLD = 8.42

        /**
         * describes the number of points to sample a gesture at, i.e the resolution.
         */
        private const val SAMPLING_POINTS: Int = 200

        /**
         * Standard deviation of the distribution of distances between the shapes of two gestures
         * representing the same word. It's expressed for normalized gestures and is therefore
         * independent of the keyboard or key size.
         */
        private const val SHAPE_STD = 22.08f

        /**
         * Standard deviation of the distribution of distances between the locations of two gestures
         * representing the same word. It's expressed as a factor of key radius as it's applied to
         * un-normalized gestures and is therefore dependent on the size of the keys/keyboard.
         */
        private const val LOCATION_STD = 0.5109f

        /**
         * This is a very small cache that caches suggestions, so that they aren't recalculated e.g when releasing
         * a pointer when the suggestions were already calculated. Avoids a lot of micro pauses.
         */
        private const val SUGGESTION_CACHE_SIZE = 5

        /**
         * For multiple subtypes, the pruner is cached.
         */
        private const val PRUNER_CACHE_SIZE = 5
    }

    override fun addGesturePoint(position: GlideTypingGesture.Detector.Position) {
        // The first point of every glide: the keys have been laid out by now, and may have been re-laid out at
        // another size (rotation, resize, one-handed) since the layout was last set (audit A2-04, A2-05).
        if (gesture.isEmpty) refreshGeometry()
        if (!gesture.isEmpty) {
            val dx = gesture.getLastX() - position.x
            val dy = gesture.getLastY() - position.y

            if (dx * dx + dy * dy > distanceThresholdSquared) {
                gesture.addPoint(position.x, position.y)
            }
        } else {
            gesture.addPoint(position.x, position.y)
        }
    }

    override fun setLayout(keyViews: List<TextKey>, subtype: Subtype) {
        setLayout(keyViews, subtype, GlideKeyMap(keyViews, subtype.primaryLocale.base))
    }

    /**
     * [setLayout] with the key map built by the caller beforehand. The glide manager hands the layout over on
     * the main thread, where it builds the key map (it reads the keys' popups), and builds the vocabulary and
     * index on a worker (A8-01). The point spacing is not set here: the keys may have no bounds yet, and the
     * worker must not read them while the main thread lays them out; the main thread measures them as the
     * next glide starts ([refreshGeometry]).
     */
    fun setLayout(
        keyViews: List<TextKey>,
        subtype: Subtype,
        keyMap: GlideKeyMap = GlideKeyMap(keyViews, subtype.primaryLocale.base),
    ) {
        setWordData(subtype)
        // stop duplicate calls: this layout is already set and its pruner built
        if (layoutSubtype == subtype && keys == keyViews && currentSubtype == subtype) {
            return
        }

        // if only layout changed but not subtype
        val layoutChanged = layoutSubtype == subtype

        // Everything is built before anything is replaced (A8-01 review): the build runs on a worker that
        // retries a layout whose build threw, and a half-replaced state (new keys, old key map or pruner)
        // would both decode swipes against the previous layout and turn that retry into a "duplicate" no-op.
        val newPruner = if (wordDataSubtype == subtype || layoutChanged) {
            buildPruner(subtype, words, keyMap, invalidateCache = layoutChanged)
        } else {
            null
        }

        keys = ArrayList(keyViews)
        this.keyMap = keyMap
        if (newPruner != null) pruner = newPruner
        layoutSubtype = subtype
        if (newPruner != null) currentSubtype = subtype
        // The new keys are measured on the main thread as the next glide starts (A2-04), not here on the
        // worker; answers worked out on the previous keys and index are not answers on these.
        measuredGeometry = null
        lruSuggestionCache.evictAll()
    }

    /**
     * Re-measures the point spacing when the keys' size or place has changed. setLayout runs while the keyboard
     * is being composed, before its keys have bounds, and returns early for the same key objects — which is
     * what a rotation re-lays out in place — so measuring only there left the spacing at 0 for good: every
     * touch sample was kept, and a long or slow glide hit the gesture's point cap before it ended (A2-04).
     * Main thread, at the first point of every glide: the keys' bounds are laid out there, and since A8-01
     * [setLayout] runs on a worker.
     */
    private fun refreshGeometry() {
        val geometry = KeyGeometry.of(keys) ?: return
        if (geometry == measuredGeometry) return
        measuredGeometry = geometry
        distanceThresholdSquared = pointSpacingSquared(geometry.keyWidth)
        // Answers for a point sequence on the old geometry are not answers on this one.
        lruSuggestionCache.evictAll()
    }

    override fun setWordData(subtype: Subtype) {
        // stop duplicate calls..
        if (wordDataSubtype == subtype) {
            return
        }

        // Built before anything is replaced, as in [setLayout].
        val newWords = vocabulary.words(subtype)
        val newPruner = if (subtype == layoutSubtype) {
            buildPruner(subtype, newWords, keyMap, invalidateCache = false)
        } else {
            null
        }

        this.words = newWords
        if (newPruner != null) pruner = newPruner
        this.wordDataSubtype = subtype
        if (newPruner != null) currentSubtype = subtype
    }

    override fun invalidateWordData(subtype: Subtype) {
        // Nothing built yet: leave it that way. Building here would load the whole dictionary early for a
        // keyboard that may never be opened, and the first real build reads the new words regardless.
        if (wordDataSubtype == null) return
        // The pruner is keyed by subtype and outlives a rebuild, and the suggestion cache answers by gesture
        // shape — both would keep handing out the vocabulary from before the user's edit.
        prunerCache.evictAll()
        lruSuggestionCache.evictAll()
        val previousSubtype = wordDataSubtype
        val previousWords = words
        wordDataSubtype = null
        try {
            setWordData(subtype)
        } catch (e: Throwable) {
            // The vocabulary could not be read. Left as it was here, the word data would stay unset and
            // [ready] false, and gliding would be dead until the layout is next set; the vocabulary from
            // before the edit is better than none. The pruner field still holds the one built from it
            // (it is only replaced once a new one has been built).
            words = previousWords
            wordDataSubtype = previousSubtype
            if (e is CancellationException || e !is Exception) throw e
            flogError { "TypeBetter: glide vocabulary rebuild failed, kept the old one: ${e.stackTraceToString()}" }
        }
    }

    /**
     * The pruner for [subtype] from [words] and [keyMap], from the cache unless [invalidateCache]. Exists
     * because Pruner requires both word data and layout are initialized, however we don't know what order
     * they're initialized in. Only builds: the caller installs it once everything else is built too.
     */
    private fun buildPruner(
        subtype: Subtype,
        words: List<String>,
        keyMap: GlideKeyMap,
        invalidateCache: Boolean,
    ): Pruner {
        val cached = if (invalidateCache) null else prunerCache.get(subtype)
        return cached ?: Pruner(PRUNING_LENGTH_THRESHOLD, words, keyMap).also { prunerCache.put(subtype, it) }
    }

    override fun initGestureFromPointerData(pointerData: GlideTypingGesture.Detector.PointerData) {
        for (position in pointerData.positions) {
            addGesturePoint(position)
        }
    }

    private val lruSuggestionCache = LruCache<Pair<Gesture, Int>, List<String>>(SUGGESTION_CACHE_SIZE)
    override fun getSuggestions(maxSuggestionCount: Int, gestureCompleted: Boolean): List<String> =
        getSuggestions(this.gesture.clone(), maxSuggestionCount)

    /**
     * Decodes [path], a copy of a glide's path that nothing else writes to ([snapshotGesture],
     * [detachGesture]). The live path is written on the main thread as the finger moves, and a decode
     * running on a worker used to read it while it grew, or after the next glide had begun in it (audit A2-06).
     */
    fun getSuggestions(path: Gesture, maxSuggestionCount: Int): List<String> {
        val cacheKey = Pair(path, maxSuggestionCount)
        lruSuggestionCache.get(cacheKey)?.let { return it }
        return unCachedGetSuggestions(path, maxSuggestionCount).also { lruSuggestionCache.put(cacheKey, it) }
    }

    /** A copy of the glide's path as it stands, for a preview decoded while the finger goes on. Main thread. */
    fun snapshotGesture(): Gesture = gesture.clone()

    /**
     * The finished glide's path, handed over for its decode; the classifier starts the next glide on an empty
     * one, so a quick second glide neither lengthens nor wipes the first one's path. Main thread.
     */
    fun detachGesture(): Gesture = gesture.clone().also { gesture.clear() }

    private fun unCachedGetSuggestions(path: Gesture, maxSuggestionCount: Int): List<String> {
        val candidates = arrayListOf<String>()
        val candidateWeights = arrayListOf<Float>()
        val key = keys.firstOrNull() ?: return listOf()
        val radius = min(key.visibleBounds.height, key.visibleBounds.width)
        var remainingWords = pruner.pruneByExtremities(path, this.keys)
        val userGesture = path.resample(SAMPLING_POINTS)
        val normalizedUserGesture: Gesture = userGesture.normalizeByBoxSide()
        remainingWords = pruner.pruneByLength(path, remainingWords, keyMap, keys)

        val usageBoost = vocabulary.usageBoosts(currentSubtype!!)
        for (word in remainingWords) {
            // A word has one ideal path per way of swiping it (a doubled letter with or without its loop, a
            // long-press letter through each key that offers it); it is as good as the best of them, and is
            // ranked once — ranking every path separately let a worse path of a word stay in the list below
            // its better one.
            var bestMatch = 0.0f
            for (idealGesture in Gesture.generateIdealGestures(word, keyMap)) {
                val wordGesture = idealGesture.resample(SAMPLING_POINTS)
                val normalizedGesture: Gesture = wordGesture.normalizeByBoxSide()
                val shapeDistance = calcShapeDistance(normalizedGesture, normalizedUserGesture)
                val locationDistance = calcLocationDistance(wordGesture, userGesture)
                val shapeProbability = calcGaussianProbability(shapeDistance, 0.0f, SHAPE_STD)
                val locationProbability = calcGaussianProbability(locationDistance, 0.0f, LOCATION_STD * radius)
                bestMatch = max(bestMatch, shapeProbability * locationProbability)
            }
            val boost = usageBoost(word)
            val frequency = 255f * vocabulary.frequency(currentSubtype!!, word).toFloat() *
                (if (boost > 0.0) kotlin.math.exp(boost.coerceAtMost(1.0)).toFloat() else 1f)
            val confidence = 1.0f / (bestMatch * frequency)

            var candidateDistanceSortedIndex = 0
            while (candidateDistanceSortedIndex < candidateWeights.size
                && candidateWeights[candidateDistanceSortedIndex] <= confidence
            ) {
                candidateDistanceSortedIndex++
            }
            if (candidateDistanceSortedIndex < maxSuggestionCount) {
                candidateWeights.add(candidateDistanceSortedIndex, confidence)
                candidates.add(candidateDistanceSortedIndex, word)
                if (candidateWeights.size > maxSuggestionCount) {
                    candidateWeights.removeAt(maxSuggestionCount)
                    candidates.removeAt(maxSuggestionCount)
                }
            }
        }

        return candidates
    }

    override fun clear() {
        gesture.clear()
    }

    private fun calcLocationDistance(gesture1: Gesture, gesture2: Gesture): Float {
        var totalDistance = 0.0f
        for (i in 0 until SAMPLING_POINTS) {
            val x1 = gesture1.getX(i)
            val x2 = gesture2.getX(i)
            val y1 = gesture1.getY(i)
            val y2 = gesture2.getY(i)
            val distance = abs(x1 - x2) + abs(y1 - y2)
            totalDistance += distance
        }
        return totalDistance / SAMPLING_POINTS / 2
    }

    private fun calcGaussianProbability(value: Float, mean: Float, standardDeviation: Float): Float {
        val factor = 1.0 / (standardDeviation * sqrt(2 * PI))
        val exponent = ((value - mean) / standardDeviation).toDouble().pow(2.0)
        val probability = factor * exp(-1.0 / 2 * exponent)
        return probability.toFloat()
    }

    private fun calcShapeDistance(gesture1: Gesture, gesture2: Gesture): Float {
        var distance: Float
        var totalDistance = 0.0f
        for (i in 0 until SAMPLING_POINTS) {
            val x1 = gesture1.getX(i)
            val x2 = gesture2.getX(i)
            val y1 = gesture1.getY(i)
            val y2 = gesture2.getY(i)
            distance = Gesture.distance(x1, y1, x2, y2)
            totalDistance += distance
        }
        return totalDistance
    }

    class Pruner(
        /**
         * The length difference between a user gesture and a word gesture above which a word will
         * be pruned.
         */
        private val lengthThreshold: Double,
        words: List<String>,
        keyMap: GlideKeyMap,
    ) {

        /** A tree that provides fast access to words based on their first and last letter.  */
        private val wordTree = Collections.synchronizedMap(HashMap<Pair<Int, Int>, ArrayList<String>>())

        /**
         * Finds the words whose start and end letter are closest to the start and end points of the
         * user gesture.
         *
         * @param userGesture The current user gesture.
         * @param keys The keys on the keyboard.
         * @return A list of likely words.
         */
        fun pruneByExtremities(
            userGesture: Gesture,
            keys: Iterable<TextKey>,
        ): ArrayList<String> {
            // A word whose first or last letter has more than one key is filed under each of them, and two of
            // those keys can both be among the closest — it is still one candidate.
            val remainingWords = LinkedHashSet<String>()
            val startX = userGesture.getFirstX()
            val startY = userGesture.getFirstY()
            val endX = userGesture.getLastX()
            val endY = userGesture.getLastY()
            val startKeys = findNClosestKeys(startX, startY, 2, keys)
            val endKeys = findNClosestKeys(endX, endY, 2, keys)
            for (startKey in startKeys) {
                for (endKey in endKeys) {
                    val keyPair = Pair(startKey, endKey)
                    val wordsForKeys = synchronized(wordTree) { wordTree[keyPair] }
                    if (wordsForKeys != null) {
                        remainingWords.addAll(wordsForKeys)
                    }
                }
            }
            return ArrayList(remainingWords)
        }

        /**
         * Finds the words whose ideal gesture length is within a certain threshold of the user
         * gesture's length.
         *
         * @param userGesture The current user gesture.
         * @param words A list of words to consider.
         * @return A list of words that remained after pruning the input list by length.
         */
        fun pruneByLength(
            userGesture: Gesture,
            words: ArrayList<String>,
            keyMap: GlideKeyMap,
            keys: List<TextKey>,
        ): ArrayList<String> {
            val remainingWords = ArrayList<String>()

            val key = keys.firstOrNull() ?: return arrayListOf()
            val radius = min(key.visibleBounds.height, key.visibleBounds.width)
            forgetLengthsUnless(KeyGeometry.of(keys))
            val userLength = userGesture.getLength()
            for (word in words) {
                // Kept once if any way of swiping it is about as long as the swipe. It used to be added once per
                // path that passed, and measured against the length of the first path only.
                if (idealLengths(word, keyMap).any { abs(userLength - it) < lengthThreshold * radius }) {
                    remainingWords.add(word)
                }
            }
            return remainingWords
        }

        private val cachedIdealLengths = ConcurrentHashMap<String, FloatArray>()

        /** The key geometry [cachedIdealLengths] were measured on. */
        @Volatile
        private var lengthsMeasuredOn: KeyGeometry? = null

        /**
         * Path lengths are in pixels between key centres, so they hold only for the key size they were measured
         * on. A pruner outlives a rotation (it is cached per subtype and the keys are re-laid out in place), and
         * pruning landscape swipes with portrait lengths threw medium and long words out before they were
         * scored (audit A2-05).
         */
        private fun forgetLengthsUnless(geometry: KeyGeometry?) {
            if (geometry == lengthsMeasuredOn) return
            synchronized(cachedIdealLengths) {
                if (geometry == lengthsMeasuredOn) return
                cachedIdealLengths.clear()
                lengthsMeasuredOn = geometry
            }
        }
        private fun idealLengths(word: String, keyMap: GlideKeyMap): FloatArray {
            return cachedIdealLengths.getOrPut(word) {
                Gesture.generateIdealGestures(word, keyMap).map { it.getLength() }.toFloatArray()
            }
        }

        companion object {
            /**
             * Finds a chosen number of keys closest to a given point on the keyboard.
             *
             * @param x X coordinate of the point.
             * @param y Y coordinate of the point.
             * @param n The number of keys to return.
             * @param keys The keys of the keyboard.
             * @return A list of the n closest keys.
             */
            private fun findNClosestKeys(
                x: Float, y: Float, n: Int, keys: Iterable<TextKey>
            ): Iterable<Int> {
                val keyDistances = HashMap<TextKey, Float>()
                for (key in keys) {
                    val visibleBoundsCenter = key.visibleBounds.center
                    val distance = Gesture.distance(
                        visibleBoundsCenter.x,
                        visibleBoundsCenter.y,
                        x,
                        y
                    )
                    keyDistances[key] = distance
                }

                return keyDistances.entries.sortedWith { c1, c2 -> c1.value.compareTo(c2.value) }.take(n)
                    .map { it.key.glideCode() }
            }
        }

        init {
            synchronized(wordTree) {
                for (word in words) {
                    if (word.isEmpty()) continue
                    // Under every key its first and last letter can be swiped from — the same keys its ideal path
                    // starts and ends on (issue #426). This used to strip the accent instead, so `állatkert` sat
                    // under `a` while its swipe starts on `á`, and a word ending in `ß` or `ł` sat nowhere.
                    // [GlideKeyMap] lower-cases, so a capitalised noun is filed like any other word (issue #127).
                    // Its first and last letter *with a key*, like the path: `'em`, `'tis`, `goin'` and `ol'`
                    // start or end on an apostrophe or hyphen, which is never a stop (audit A2-08), and were
                    // filed nowhere, so they could not be glided at all.
                    val firstChar = word.firstOrNull { keyMap.keysFor(it).isNotEmpty() } ?: continue
                    val lastChar = word.lastOrNull { keyMap.keysFor(it).isNotEmpty() } ?: continue
                    for (first in keyMap.keysFor(firstChar)) {
                        for (last in keyMap.keysFor(lastChar)) {
                            wordTree.getOrPut(first.glideCode() to last.glideCode()) { arrayListOf() }.add(word)
                        }
                    }
                }
            }
        }
    }

    class Gesture(
        private val xs: FloatArray = FloatArray(MAX_SIZE),
        private val ys: FloatArray = FloatArray(MAX_SIZE),
        private var size: Int = 0,
    ) {
        companion object {
            // TODO: Find out optimal max size
            private const val MAX_SIZE = 500

            /**
             * At most this many ways of swiping one word are scored. Only a letter offered by more than one key
             * multiplies them — Hungarian `ő` through `o` or `ö` (issue #426) — so this bounds the rare word with
             * four of them; such a word is then tried with each letter through its first key, and through its
             * second, rather than every mixture.
             */
            private const val MAX_KEY_PATHS = 8

            fun generateIdealGestures(word: String, keyMap: GlideKeyMap): List<Gesture> {
                // A letter this layout cannot type is left out of the path, as the finger leaves it out.
                val letters = ArrayList<Char>(word.length)
                val options = ArrayList<List<TextKey>>(word.length)
                for (c in word) {
                    val keys = keyMap.keysFor(c)
                    if (keys.isEmpty()) continue
                    letters.add(Character.toLowerCase(c))
                    options.add(keys)
                }
                if (options.all { it.size == 1 }) {
                    return idealGesturesAlong(letters, options.map { it[0] })
                }
                val combinations = options.fold(1) { n, keys -> (n * keys.size).coerceAtMost(MAX_KEY_PATHS + 1) }
                val paths = if (combinations <= MAX_KEY_PATHS) {
                    options.fold(listOf(emptyList<TextKey>())) { paths, keys ->
                        paths.flatMap { path -> keys.map { path + it } }
                    }
                } else {
                    (0 until options.maxOf { it.size }).map { j -> options.map { it[min(j, it.size - 1)] } }
                }
                return paths.flatMap { idealGesturesAlong(letters, it) }
            }

            /**
             * The path through [keys], the key for each of [letters]; and a second one with a loop on every doubled
             * letter, if the word has any.
             */
            private fun idealGesturesAlong(letters: List<Char>, keys: List<TextKey>): List<Gesture> {
                val idealGesture = Gesture()
                val idealGestureWithLoops = Gesture()
                var previousLetter = '\u0000'
                var hasLoops = false

                // Add points for each key
                for (i in letters.indices) {
                    val lc = letters[i]
                    val key = keys[i]
                    val visibleBoundsCenter = key.visibleBounds.center

                    // We adda little loop on  the key for duplicate letters
                    // so that we can differentiate words like pool and poll, lull and lul, etc...
                    if (previousLetter == lc) {
                        // bottom right
                        idealGestureWithLoops.addPoint(
                            visibleBoundsCenter.x + key.visibleBounds.width / 4.0f,
                            visibleBoundsCenter.y + key.visibleBounds.height / 4.0f
                        )
                        // top right
                        idealGestureWithLoops.addPoint(
                            visibleBoundsCenter.x + key.visibleBounds.width / 4.0f,
                            visibleBoundsCenter.y - key.visibleBounds.height / 4.0f
                        )
                        // top left
                        idealGestureWithLoops.addPoint(
                            visibleBoundsCenter.x - key.visibleBounds.width / 4.0f,
                            visibleBoundsCenter.y - key.visibleBounds.height / 4.0f
                        )
                        // bottom left
                        idealGestureWithLoops.addPoint(
                            visibleBoundsCenter.x - key.visibleBounds.width / 4.0f,
                            visibleBoundsCenter.y + key.visibleBounds.height / 4.0f
                        )
                        hasLoops = true

                        idealGesture.addPoint(
                            visibleBoundsCenter.x,
                            visibleBoundsCenter.y
                        )
                    } else {
                        idealGesture.addPoint(
                            visibleBoundsCenter.x,
                            visibleBoundsCenter.y
                        )
                        idealGestureWithLoops.addPoint(
                            visibleBoundsCenter.x,
                            visibleBoundsCenter.y
                        )
                    }
                    previousLetter = lc
                }
                return when (hasLoops) {
                    true -> listOf(idealGesture, idealGestureWithLoops)
                    false -> listOf(idealGesture)
                }
            }

            fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
                return sqrt((x1 - x2).pow(2) + (y1 - y2).pow(2))
            }
        }

        val isEmpty: Boolean
            get() = size == 0

        fun addPoint(x: Float, y: Float) {
            if (size >= MAX_SIZE) {
                return
            }
            xs[size] = x
            ys[size] = y
            size += 1
        }

        /**
         * Resamples the gesture into a new gesture with the chosen number of points by oversampling
         * it.
         *
         * @param numPoints The number of points that the new gesture will have. Must be superior to
         * the number of points in the current gesture.
         * @return An oversampled copy of the gesture.
         */
        fun resample(numPoints: Int): Gesture {
            val interpointDistance = (getLength() / numPoints)
            val resampledGesture = Gesture()
            resampledGesture.addPoint(xs[0], ys[0])
            var lastX = xs[0]
            var lastY = ys[0]
            var newX: Float
            var newY: Float
            var cumulativeError = 0.0f

            // otherwise nothing happens if size is only 1:
            if (this.size == 1) {
                for (i in 0 until SAMPLING_POINTS) {
                    resampledGesture.addPoint(xs[0], ys[0])
                }
            }

            for (i in 0 until size - 1) {
                // We calculate the unit vector from the two points we're between in the actual
                // gesture
                var dx = xs[i + 1] - xs[i]
                var dy = ys[i + 1] - ys[i]
                val norm = sqrt(dx.pow(2.0f) + dy.pow(2.0f))
                dx /= norm
                dy /= norm

                // The number of evenly sampled points that fit between the two actual points
                var numNewPoints = norm / interpointDistance

                // The number of point that'd fit between the two actual points is often not round,
                // which means we'll get an increasingly large error as we resample the gesture
                // and round down that number. To compensate for this we keep track of the error
                // and add additional points when it gets too large.
                cumulativeError += numNewPoints - numNewPoints.toInt()
                if (cumulativeError > 1) {
                    numNewPoints = (numNewPoints.toInt() + cumulativeError.toInt()).toFloat()
                    cumulativeError %= 1
                }
                for (j in 0 until numNewPoints.toInt()) {
                    newX = lastX + dx * interpointDistance
                    newY = lastY + dy * interpointDistance
                    lastX = newX
                    lastY = newY
                    resampledGesture.addPoint(newX, newY)
                }
            }
            return resampledGesture
        }

        fun normalizeByBoxSide(): Gesture {
            val normalizedGesture = Gesture()

            var maxX = -1.0f
            var maxY = -1.0f
            var minX = 10000.0f
            var minY = 10000.0f

            for (i in 0 until size) {
                maxX = max(xs[i], maxX)
                maxY = max(ys[i], maxY)
                minX = min(xs[i], minX)
                minY = min(ys[i], minY)
            }

            val width = maxX - minX
            val height = maxY - minY
            val longestSide = max(max(width, height), 0.00001f)

            val centroidX = (width / 2 + minX) / longestSide
            val centroidY = (height / 2 + minY) / longestSide

            for (i in 0 until size) {
                val x = xs[i] / longestSide - centroidX
                val y = ys[i] / longestSide - centroidY
                normalizedGesture.addPoint(x, y)
            }

            return normalizedGesture
        }

        fun getFirstX(): Float = xs.getOrElse(0) { 0f }
        fun getFirstY(): Float = ys.getOrElse(0) { 0f }
        fun getLastX(): Float = xs.getOrElse(size - 1) { 0f }
        fun getLastY(): Float = ys.getOrElse(size - 1) { 0f }

        fun getLength(): Float {
            var length = 0f
            for (i in 1 until size) {
                val previousX = xs[i - 1]
                val previousY = ys[i - 1]
                val currentX = xs[i]
                val currentY = ys[i]
                length += distance(previousX, previousY, currentX, currentY)
            }

            return length
        }

        fun clear() {
            this.size = 0
        }

        fun getX(i: Int): Float = xs.getOrElse(i) { 0f }
        fun getY(i: Int): Float = ys.getOrElse(i) { 0f }

        fun clone(): Gesture {
            return Gesture(xs.clone(), ys.clone(), size)
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (javaClass != other?.javaClass) return false

            other as Gesture

            if (this.size != other.size) return false

            for (i in 0 until size) {
                if (xs[i] != other.xs[i] || ys[i] != other.ys[i]) return false
            }

            return true
        }

        // Over the points in use only, as [equals] compares them: hashing the whole buffer (with whatever an
        // earlier, longer glide left behind it) gave equal paths different hashes, so the suggestion cache
        // never answered the commit with what the last preview had just worked out.
        override fun hashCode(): Int {
            var result = size
            for (i in 0 until size) {
                result = 31 * result + xs[i].hashCode()
                result = 31 * result + ys[i].hashCode()
            }
            return result
        }
    }
}
