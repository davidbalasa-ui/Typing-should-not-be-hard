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

    /** Bumped on every change, so a cached boost function can tell it is stale. */
    @Volatile
    var version = 0
        private set

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        scope.launch {
            val folder = File(app.filesDir, DIR).apply { mkdirs() }
            for (f in listOf(File(folder, FILE), File(folder, "$FILE.bak"))) {
                val text = runCatching { f.takeIf { it.exists() }?.readText() }.getOrNull() ?: continue
                usage.load(text)
                break
            }
            loaded = true
            version++
            if (usage.dirty) scheduleSave()
        }
    }

    /** Counts a use of [word] (the dictionary's folded spelling) in [lang]. */
    fun note(lang: String, word: String, weight: Double = 1.0) {
        usage.note(lang, word, weight)
        version++
        scheduleSave()
    }

    /** Takes a use of [word] back: it was changed by hand into another word. */
    fun forget(lang: String, word: String) {
        if (usage.scoreOf(lang, word) <= 0.0) return
        usage.forget(lang, word)
        version++
        scheduleSave()
    }

    @Synchronized
    private fun scheduleSave() {
        if (saveJob?.isActive == true) return
        saveJob = scope.launch {
            delay(SAVE_DELAY_MS)
            save()
        }
    }

    private fun save() {
        val context = appContext ?: return
        if (!loaded) return // init saves once the file is in
        runCatching {
            val folder = File(context.filesDir, DIR).apply { mkdirs() }
            val file = File(folder, FILE)
            val temp = File(folder, "$FILE.tmp")
            temp.writeText(usage.toText())
            if (file.exists()) file.copyTo(File(folder, "$FILE.bak"), overwrite = true)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }.onFailure { flogError { "TypeBetter: could not save word usage: $it" } }
    }

    /** Forgets every count (Settings → clear learned words). */
    fun clear() {
        val context = appContext
        usage.clearAll()
        version++
        if (context != null) scope.launch {
            val folder = File(context.filesDir, DIR)
            File(folder, FILE).delete()
            File(folder, "$FILE.bak").delete()
        }
    }
}
