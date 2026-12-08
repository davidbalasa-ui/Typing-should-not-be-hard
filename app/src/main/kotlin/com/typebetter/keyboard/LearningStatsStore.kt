package com.typebetter.keyboard

import android.content.Context
import com.typebetter.personal.CorrectionRule
import com.typebetter.personal.LearningStats
import com.typebetter.personal.RuleCaution
import dev.patrickgold.florisboard.lib.devtools.flogError
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/**
 * The weekly learning counts ([LearningStats]) on this device: `typebetter/learning-stats.tsv`, counts only,
 * saved a few seconds after the last change. Read by the "What TypeBetter learned" screen.
 */
object LearningStatsStore {
    private const val DIR = "typebetter"
    private const val FILE = "learning-stats.tsv"
    private const val SAVE_DELAY_MS = 5_000L

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> flogError { "TypeBetter stats: $e" } },
    )

    val stats = LearningStats()

    private val _changes = MutableStateFlow(0)

    /** Bumped on every change, for a screen that shows the counts. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var loaded = false

    private val fileLock = Any()
    private var saveJob: Job? = null
    private var saveAgain = false

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        scope.launch {
            synchronized(fileLock) {
                val file = File(File(app.filesDir, DIR), FILE)
                runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()?.let { stats.load(it) }
                loaded = true
            }
            _changes.update { it + 1 }
            if (stats.dirty) scheduleSave()
        }
    }

    /** Today in the phone's time zone, as an epoch day. */
    fun today(): Long = LocalDate.now().toEpochDay()

    fun add(event: LearningStats.Event, n: Int = 1) {
        if (n <= 0) return
        stats.add(event, today(), n)
        _changes.update { it + 1 }
        scheduleSave()
    }

    /** Counts an automatic fix by [rule], or one taken back ([undone]); the totals are counted with [add]. */
    fun addRule(rule: CorrectionRule, undone: Boolean) {
        stats.addRule(rule, undone, today())
        _changes.update { it + 1 }
        scheduleSave()
    }

    private class CarefulCache(val version: Int, val week: Long, val modes: Map<String, String>, val rules: Set<CorrectionRule>)

    @Volatile
    private var carefulCache: CarefulCache? = null

    /**
     * The rules that only offer their fixes now ([RuleCaution]): taken back too often lately, or set so by the user
     * ([modes], [com.typebetter.personal.PersonalRules.ruleModes]). Asked on every word, so worked out again only
     * when a count, the week or [modes] changed. Nothing is careful before the counts are read.
     */
    fun carefulRules(modes: Map<String, String>): Set<CorrectionRule> {
        val version = _changes.value
        val week = LearningStats.weekStartOf(today())
        carefulCache?.let { if (it.version == version && it.week == week && it.modes == modes) return it.rules }
        val rules = if (loaded) RuleCaution.careful(stats.weeks(today()), modes) else RuleCaution.careful(emptyList(), modes)
        carefulCache = CarefulCache(version, week, modes, rules)
        return rules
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
                synchronized(this@LearningStatsStore) {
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
        if (!loaded) return
        synchronized(fileLock) {
            runCatching {
                val folder = File(context.filesDir, DIR).apply { mkdirs() }
                val temp = File(folder, "$FILE.tmp")
                // On the disk before the rename, so a power cut never leaves the real name on a half-written file.
                StoreFiles.writeTextSynced(temp, stats.toText())
                val file = File(folder, FILE)
                if (!temp.renameTo(file)) {
                    temp.copyTo(file, overwrite = true)
                    temp.delete()
                }
            }.onFailure { flogError { "TypeBetter: could not save learning stats: $it" } }
        }
    }

    /**
     * The counts as the saved file holds them, for the app's Backup: the counts in memory once the file has
     * loaded, else the saved file. Null when there is none.
     */
    fun exportText(): String? {
        if (loaded) return synchronized(fileLock) { stats.toText() }
        val context = appContext ?: return null
        return runCatching { File(File(context.filesDir, DIR), FILE).takeIf { it.exists() }?.readText() }.getOrNull()
    }

    /**
     * A Backup's counts ([exportText]) restored: merged with the ones here, keeping the larger
     * count of each ([LearningStats.mergeLarger]), so restoring this phone's own backup doubles nothing; or with
     * [replace] (an Erase restore) in place of them. Saved a few seconds later, like any change.
     */
    fun importText(text: String, replace: Boolean) {
        synchronized(fileLock) {
            if (replace) {
                stats.clearAll()
                stats.load(text)
            } else {
                stats.mergeLarger(text)
            }
        }
        _changes.update { it + 1 }
        scheduleSave()
    }

    /** Starts the counts afresh ("Forget all learned words"). */
    fun clear() {
        val context = appContext
        scope.launch {
            synchronized(fileLock) {
                stats.clearAll()
                context?.let { File(File(it.filesDir, DIR), FILE).delete() }
            }
            _changes.update { it + 1 }
        }
    }
}
