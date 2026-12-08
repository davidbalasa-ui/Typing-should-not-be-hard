package com.typebetter.keyboard

import android.content.Context
import com.typebetter.personal.LearningStats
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
            _changes.value++
            if (stats.dirty) scheduleSave()
        }
    }

    /** Today in the phone's time zone, as an epoch day. */
    fun today(): Long = LocalDate.now().toEpochDay()

    fun add(event: LearningStats.Event, n: Int = 1) {
        if (n <= 0) return
        stats.add(event, today(), n)
        _changes.value++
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

    /** Starts the counts afresh ("Forget all learned words"). */
    fun clear() {
        val context = appContext
        scope.launch {
            synchronized(fileLock) {
                stats.clearAll()
                context?.let { File(File(it.filesDir, DIR), FILE).delete() }
            }
            _changes.value++
        }
    }
}
