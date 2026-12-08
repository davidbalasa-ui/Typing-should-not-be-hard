package com.typebetter.keyboard

import android.content.Context
import com.typebetter.personal.WordUsage
import dev.patrickgold.florisboard.lib.devtools.flogError
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * The user's own word counts ([WordUsage]) on this device: `typebetter/word-usage.tsv`, loaded at start-up,
 * saved a few seconds after the last change (and the previous file kept as `.bak`). Nothing leaves the
 * device. Before the file has loaded, counts are kept and the file is added on top when it arrives.
 */
object WordUsageStore {
    private const val DIR = "typebetter"
    private const val FILE = "word-usage.tsv"
    private const val SAVE_DELAY_MS = 5_000L

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> flogError { "TypeBetter usage: $e" } },
    )

    val usage = WordUsage()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var loaded = false

    private var saveJob: Job? = null

    /** A change arrived while [saveJob] was already running: it writes once more before it ends. */
    private var saveAgain = false

    private val versionCounter = java.util.concurrent.atomic.AtomicInteger()

    /** Bumped on every change, so a cached boost function can tell it is stale. */
    val version: Int get() = versionCounter.get()

    /** One writer of the files at a time: a save and "forget all" must not cross. */
    private val fileLock = Any()

    /**
     * True when the saved file is known to hold counts: it loaded at start-up, or this run wrote it. Only
     * then does a save copy it over the `.bak`; an empty or damaged file must not replace the good copy the
     * counts were just read from. Guarded by [fileLock].
     */
    private var primaryGood = false

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        scope.launch {
            val folder = File(app.filesDir, DIR).apply { mkdirs() }
            // Under the files' lock, so a "forget all" during start-up cannot be undone by the file read here.
            synchronized(fileLock) {
                // The saved file, or its .bak when the saved file is missing, empty or damaged.
                val primary = File(folder, FILE)
                val from = StoreFiles.loadWordUsage(usage, listOf(primary, File(folder, "$FILE.bak")))
                primaryGood = from == primary
                loaded = true
            }
            versionCounter.incrementAndGet()
            if (usage.dirty) scheduleSave()
        }
    }

    /** Counts a use of [word] (the dictionary's folded spelling) in [lang]. */
    fun note(lang: String, word: String, weight: Double = 1.0) {
        usage.note(lang, word, weight)
        versionCounter.incrementAndGet()
        scheduleSave()
    }

    /** Takes a use of [word] back: it was changed by hand into another word. */
    fun forget(lang: String, word: String) {
        if (usage.scoreOf(lang, word) <= 0.0) return
        usage.forget(lang, word)
        versionCounter.incrementAndGet()
        scheduleSave()
    }

    @Synchronized
    private fun scheduleSave() {
        if (saveJob != null) {
            saveAgain = true
            return
        }
        saveJob = scope.launch {
            while (true) {
                delay(SAVE_DELAY_MS)
                save()
                // A change that arrived while this job ran is written by it: nothing is left for a later one.
                synchronized(this@WordUsageStore) {
                    if (!saveAgain) {
                        saveJob = null
                        return@launch
                    }
                    saveAgain = false
                }
            }
        }
    }

    private fun save() {
        val context = appContext ?: return
        if (!loaded) return // init saves once the file is in
        synchronized(fileLock) {
            runCatching {
                val folder = File(context.filesDir, DIR).apply { mkdirs() }
                val file = File(folder, FILE)
                val temp = File(folder, "$FILE.tmp")
                // An empty list (the last count was forgotten) also removes the .bak, so it stays forgotten.
                StoreFiles.saveWordUsage(usage.toText(), file, temp, File(folder, "$FILE.bak"), primaryGood)
                primaryGood = true
            }.onFailure { flogError { "TypeBetter: could not save word usage: $it" } }
        }
    }

    /**
     * The counts as the saved file holds them, for the app's Backup: the counts in memory once the file has
     * loaded (they include the last few seconds not saved yet), else the saved file. Null when there is none.
     */
    fun exportText(): String? {
        if (loaded) return synchronized(fileLock) { usage.toText() }
        val context = appContext ?: return null
        return runCatching { File(File(context.filesDir, DIR), FILE).takeIf { it.exists() }?.readText() }.getOrNull()
    }

    /**
     * A Backup's counts ([exportText]) restored: merged with the ones here, keeping the larger
     * count of each ([WordUsage.mergeLarger]), so restoring this phone's own backup doubles nothing; or with
     * [replace] (an Erase restore) in place of them. Saved a few seconds later, like any change.
     */
    fun importText(text: String, replace: Boolean) {
        synchronized(fileLock) {
            if (replace) {
                usage.clearAll()
                usage.load(text)
            } else {
                usage.mergeLarger(text)
            }
        }
        versionCounter.incrementAndGet()
        scheduleSave()
    }

    /** Forgets every count (Settings → clear learned words). */
    fun clear() {
        val context = appContext
        // Memory and files together, under the files' lock: a save already writing finishes first and is then
        // deleted, and one that starts later writes the empty list.
        // Off the caller's (main) thread: a save holding the lock may be writing.
        scope.launch {
            synchronized(fileLock) {
                usage.clearAll()
                versionCounter.incrementAndGet()
                if (context != null) {
                    val folder = File(context.filesDir, DIR)
                    File(folder, FILE).delete()
                    File(folder, "$FILE.bak").delete()
                    primaryGood = false
                }
            }
        }
    }
}
