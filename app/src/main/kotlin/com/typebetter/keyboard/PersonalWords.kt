package com.typebetter.keyboard

import android.content.Context
import android.net.Uri
import com.typebetter.personal.Fix
import com.typebetter.personal.FixedTranscript
import com.typebetter.personal.TranscriptChanges
import com.typebetter.personal.HeardNameFixer
import com.typebetter.personal.ManualFixes
import com.typebetter.personal.NeverChange
import com.typebetter.personal.PersonalBackup
import com.typebetter.personal.PersonalCodec
import com.typebetter.personal.PersonalImport
import com.typebetter.personal.PersonalRestore
import com.typebetter.personal.RestoreChanges
import com.typebetter.personal.PersonalRules
import com.typebetter.personal.PromptVocabulary
import com.typebetter.personal.Source
import com.typebetter.personal.StarterPack
import com.typebetter.personal.StripOffer
import com.typebetter.personal.StripOffers
import com.typebetter.personal.TranscriptFixer
import com.typebetter.personal.TypingRules
import com.typebetter.personal.keyOf
import com.typebetter.personal.pairKey
import dev.patrickgold.florisboard.ime.dictionary.DictionaryManager
import dev.patrickgold.florisboard.ime.dictionary.FREQUENCY_MAX
import dev.patrickgold.florisboard.ime.dictionary.UserDictionaryEntry
import dev.patrickgold.florisboard.FlorisApplication
import dev.patrickgold.florisboard.lib.devtools.flogError
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import java.time.temporal.IsoFields

/**
 * TypeBetter's personal word lists, as the keyboard sees them.
 *
 * - **My words** are the keyboard's personal dictionary (the FlorisBoard user dictionary). That is where
 *   the prediction, glide and spell-check code already looks, so a word added here is known everywhere at
 *   once. Entries with a shortcut are text expansions, not words, and are left out.
 * - **My fixes** and **Never change** are [PersonalRules], saved as JSON in the app's private files:
 *   `typebetter/personal-rules.json`, with the previous version kept as `.bak` and one copy a week in
 *   `typebetter/backups/` (the last eight weeks).
 *
 * The rules themselves are plain Kotlin in `lib/typebetter`; this object only stores them, keeps them
 * in memory for the typing path, and tells the keyboard when they change ([changes]).
 */
object PersonalWords {
    private const val DIR = "typebetter"
    private const val RULES_FILE = "personal-rules.json"
    private const val BACKUP_DIR = "backups"
    private const val WEEKLY_BACKUPS_KEPT = 8
    private const val WEEKLY_PREFIX = "typebetter-week-"
    /** The lists as they were just before a restore replaced them; listed with the weekly copies. */
    private const val BEFORE_RESTORE_PREFIX = "typebetter-before-restore-"
    private const val BEFORE_RESTORE_KEPT = 3
    private const val UNREADABLE = ".unreadable-"
    private const val UNREADABLE_KEPT = 3
    private const val RECOVERY_NOTICE_FILE = "typebetter-recovered-from-copy.txt"
    private const val MAX_WORD_LENGTH = 48

    /** Far larger than any real backup (a few hundred kilobytes for thousands of entries). */
    private const val MAX_IMPORT_BYTES = 5 * 1024 * 1024

    // A failure in background work (a dictionary that will not open, a full disk) is logged, never a crash.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> flogError { "TypeBetter: $e" } },
    )
    private val writeLock = Mutex()

    /**
     * One at a time for every change to My words and the starter pack (add, delete, rename, import, pack on
     * or off). Each of them reads the dictionary and then writes it; two at once (a double tap, the pack
     * being switched off while it is still going on, an import during the first-start pack) used to insert
     * the same word twice or leave the pack switched on with its words gone. A plain monitor, because the
     * callers are not coroutines; every caller is off the main thread. Reentrant, so rename can add and delete.
     */
    private val wordsLock = Any()

    @Volatile
    private var appContext: Context? = null

    private val _rules = MutableStateFlow(PersonalRules())
    val rules: StateFlow<PersonalRules> = _rules.asStateFlow()

    /** Bumped on every change to My words or the rules; the keyboard re-reads its suggestions on it. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** What the suggestion strip offers right now (see [StripOffer]); empty most of the time. */
    private val _offers = MutableStateFlow<List<StripOffer>>(emptyList())

    /**
     * Ticket for the newest offer request. Offers are worked out off the main thread, so an answer can
     * arrive after the user has moved on: to another field (it would show there) or to a later word whose
     * answer came back first. Only the newest request may set offers, and a clear cancels every request
     * still in flight.
     */
    private var offerTicket = 0L
    private val offerLock = Any()

    private fun newOfferTicket(): Long = synchronized(offerLock) { ++offerTicket }

    private fun currentOfferTicket(): Long = synchronized(offerLock) { offerTicket }

    private fun setOffers(ticket: Long, offers: List<StripOffer>, atWord: String? = null) {
        synchronized(offerLock) {
            if (ticket == offerTicket) {
                _offers.value = offers
                // The list the strip holds: a flow keeps its old value for an equal new one.
                anchored = atWord?.let { _offers.value to it }
            }
        }
    }
    val offers: StateFlow<List<StripOffer>> = _offers.asStateFlow()

    // ---------------------------------------------------------------------------------------------
    // Start-up

    /** Guards [ready] and [pending]: changes made before the saved rules are loaded wait for them. */
    private val loadLock = Any()

    @Volatile
    private var ready = false
    private val pending = mutableListOf<(PersonalRules) -> PersonalRules>()

    /**
     * False until the keyboard's settings have loaded. Before that, whether the personal dictionary is
     * switched on is not known yet, so nothing reads or writes it (no starter words, no weekly copy).
     */
    @Volatile
    private var settingsLoaded = false

    /**
     * True when the saved rules exist but could not be read (storage locked or failing), and could not be
     * kept aside either. Saving is then refused for this run, so an empty list never overwrites them.
     */
    @Volatile
    private var saveBlocked = false

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        appContext = app
        scope.launch {
            val loaded = loadRules(app)
            synchronized(loadLock) {
                // Anything changed while the file was loading is replayed on top of it, not lost.
                var rules = loaded
                pending.forEach { change -> rules = runCatching { change(rules) }.getOrDefault(rules) }
                pending.clear()
                _rules.value = rules
                ready = true
            }
            // The settings load in the background at start-up; the dictionary switches live there.
            (app as? FlorisApplication)?.preferenceStoreLoaded?.first { it }
            settingsLoaded = true
            persist()
            applyStarterPack(force = false)
            bump()
        }
    }

    private fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    private fun loadRules(context: Context): PersonalRules {
        // First, before any return below: a notice saved by an earlier run is still shown on this one, when
        // the rules file reads again.
        _recoveryNotice.value = readRecoveryNotice(context)
        val file = File(dir(context), RULES_FILE)
        val backup = File(dir(context), "$RULES_FILE.bak")
        var unsafe = false
        var damaged = false
        for (candidate in listOf(file, backup)) {
            if (!candidate.exists()) continue
            damaged = true
            val text = runCatching { candidate.readText() }.getOrNull()
            text?.let { PersonalCodec.decodeRules(it) }?.let { return it }
            // Kept aside rather than overwritten, so a bad read never costs the saved lists.
            flogError { "TypeBetter: ${candidate.name} is unreadable, keeping it aside and trying the next copy" }
            val keptAside = runCatching {
                candidate.copyTo(File(candidate.parentFile, "${candidate.name}$UNREADABLE${System.currentTimeMillis()}"))
            }.isSuccess
            // A file that could not even be read (rather than read and found damaged) may be fine once the
            // storage recovers; if it could not be kept aside either, it must not be overwritten.
            if (text == null && !keptAside) unsafe = true
        }
        saveBlocked = unsafe
        pruneUnreadableCopies(context)
        // Both copies were there and neither reads (the damaged ones are kept aside above): the newest weekly
        // copy that reads takes their place, instead of starting from empty lists and the starter pack coming
        // back over every starter fix the user had deleted. Said once on the settings home ([recoveryNotice]).
        if (damaged) {
            val copy = runCatching {
                weeklyFiles(context).firstNotNullOfOrNull { f ->
                    runCatching { PersonalCodec.decodeBackup(f.readText()) }.getOrNull()?.let { f to it }
                }
            }.getOrNull()
            // Storage that could not even be read may recover by the next start: nothing is said then.
            if (!unsafe) noteRecovery(context, copy?.first?.lastModified() ?: 0L)
            if (copy != null) {
                flogError { "TypeBetter: both rules files unreadable, restored from ${copy.first.name}" }
                return PersonalRestore.rulesFrom(copy.second)
            }
        }
        return PersonalRules()
    }

    /**
     * Set when the saved lists could not be read at start: the time of the weekly copy they were brought back
     * from, or 0 when there was none that read (the lists started empty). Null when there is nothing to say.
     * Kept in a small file until the user has seen it ([dismissRecoveryNotice]), so it is not missed when the
     * settings are not opened in this run.
     */
    private val _recoveryNotice = MutableStateFlow<Long?>(null)
    val recoveryNotice: StateFlow<Long?> = _recoveryNotice.asStateFlow()

    // Outside the folder Android's backup takes, so a phone restored from that backup does not say it.
    private fun noticeFile(context: Context) = File(context.noBackupFilesDir, RECOVERY_NOTICE_FILE)

    private fun readRecoveryNotice(context: Context): Long? =
        runCatching { noticeFile(context).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() }.getOrNull()

    private fun noteRecovery(context: Context, copySavedAt: Long) {
        _recoveryNotice.value = copySavedAt
        runCatching { noticeFile(context).writeText(copySavedAt.toString()) }
    }

    /** The user has read the notice ([recoveryNotice]); it is not shown again. */
    fun dismissRecoveryNotice() {
        _recoveryNotice.value = null
        val context = appContext ?: return
        scope.launch { runCatching { noticeFile(context).delete() } }
    }

    /** Keeps only the newest few damaged copies, so repeated failures cannot fill the storage. */
    private fun pruneUnreadableCopies(context: Context) {
        runCatching {
            dir(context).listFiles { f -> UNREADABLE in f.name }
                ?.sortedByDescending { it.name.substringAfterLast(UNREADABLE).toLongOrNull() ?: 0L }
                ?.drop(UNREADABLE_KEPT)
                ?.forEach { it.delete() }
        }
    }

    /**
     * Writes the current rules atomically: new file beside the old (flushed to the disk), old kept as `.bak`,
     * then a rename.
     * Always the latest state, read inside the lock, so writes landing out of order cannot save an older one.
     */
    private suspend fun persist() = writeLock.withLock {
        val context = appContext ?: return@withLock
        if (!ready) return@withLock
        if (saveBlocked) {
            flogError { "TypeBetter: the saved rules could not be read this run; not saving over them" }
            return@withLock
        }
        val rules = _rules.value
        runCatching {
            val folder = dir(context)
            val file = File(folder, RULES_FILE)
            val temp = File(folder, "$RULES_FILE.tmp")
            // On the disk before the rename, so a power cut never leaves the real name on a half-written file.
            StoreFiles.writeTextSynced(temp, PersonalCodec.encodeRules(rules))
            // The previous version becomes the .bak only if it reads: after a damaged file was kept aside at
            // start-up, copying it would overwrite the good .bak the lists were just loaded from.
            if (file.exists() && runCatching { PersonalCodec.decodeRules(file.readText()) }.getOrNull() != null) {
                file.copyTo(File(folder, "$RULES_FILE.bak"), overwrite = true)
            }
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        }.onFailure { flogError { "TypeBetter: could not save the rules: $it" } }
        weeklyBackup(context)
    }

    /**
     * One full copy a week (My words, My fixes and Never change, in the export format), the last eight
     * kept; each holds the last state of its week. Settings → My words & fixes → Restore a weekly copy brings one back.
     *
     * Called with [writeLock] held, after every change to the rules and to My words. Written to a temporary
     * file and renamed, so a crash mid-write leaves the previous copy whole. While My words cannot be read
     * (dictionary off or failing), the copy keeps the words it already holds and only the fixes are
     * updated: a copy without the words must never replace a good one.
     */
    private fun weeklyBackup(context: Context) {
        runCatching {
            if (!ready || !settingsLoaded || saveBlocked) return
            val folder = File(dir(context), BACKUP_DIR).apply { mkdirs() }
            val today = LocalDate.now()
            // Locale.ROOT: with Arabic or Persian digits as the phone's number format, the file names did not
            // sort or read back as weeks.
            val week = String.format(java.util.Locale.ROOT, "%d-W%02d", today.get(IsoFields.WEEK_BASED_YEAR), today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
            val target = File(folder, "$WEEKLY_PREFIX$week.json")
            val words = myWordsOrNull()
                ?: lastSavedWords(target)
                ?: weeklyFiles(context).firstNotNullOfOrNull { lastSavedWords(it) }
                ?: return
            // Rewritten on every save during the week: the week's latest state plus what was deleted this week.
            // Keeps what this week's copy held before (deleted since), so a word deleted this week, even one
            // added this week, can still be restored from it. Restoring only adds, so that costs nothing.
            val earlier = if (target.exists()) runCatching { PersonalCodec.decodeBackup(target.readText()) }.getOrNull() else null
            val backup = PersonalBackup.of(_rules.value, words, System.currentTimeMillis()).keepingEarlier(earlier)
            if (backup.words.isEmpty() && backup.fixes.isEmpty() && backup.neverChange.isEmpty() && backup.contextBlocks.isEmpty() &&
                backup.ruleModes.isEmpty()
            ) return
            val temp = File(folder, "${target.name}.tmp")
            StoreFiles.writeTextSynced(temp, PersonalCodec.encodeBackup(backup))
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            weeklyFiles(context).drop(WEEKLY_BACKUPS_KEPT).forEach { it.delete() }
        }.onFailure { flogError { "TypeBetter: weekly copy failed: $it" } }
    }

    /** The words a weekly copy holds, or null when it cannot be read. */
    private fun lastSavedWords(file: File): List<String>? =
        if (!file.exists()) null else runCatching { PersonalCodec.decodeBackup(file.readText())?.words }.getOrNull()

    /** Refreshes the weekly copy after My words changed (the rules' own saves refresh it too). */
    private fun refreshWeeklyCopy() {
        val context = appContext ?: return
        scope.launch { writeLock.withLock { weeklyBackup(context) } }
    }

    private fun weeklyFiles(context: Context): List<File> =
        File(dir(context), BACKUP_DIR).listFiles { f -> f.name.startsWith(WEEKLY_PREFIX) && f.name.endsWith(".json") }
            ?.sortedByDescending { it.name }
            .orEmpty()

    private fun beforeRestoreFiles(context: Context): List<File> =
        File(dir(context), BACKUP_DIR).listFiles { f -> f.name.startsWith(BEFORE_RESTORE_PREFIX) && f.name.endsWith(".json") }
            ?.sortedByDescending { it.name }
            .orEmpty()

    /**
     * A weekly copy, for the restore list. [week] reads like "2026-W46". [beforeRestore]: not a weekly copy but
     * the lists as they were just before a restore replaced them ([keepCopyBeforeRestore]).
     */
    data class WeeklyCopy(val week: String, val savedAt: Long, internal val file: File, val beforeRestore: Boolean = false)

    /** The weekly copies and the copies kept before a restore, newest first. */
    fun weeklyCopies(): List<WeeklyCopy> {
        val context = appContext ?: return emptyList()
        val weekly = weeklyFiles(context).map {
            WeeklyCopy(it.name.removePrefix(WEEKLY_PREFIX).removeSuffix(".json"), it.lastModified(), it)
        }
        val before = beforeRestoreFiles(context).map {
            WeeklyCopy(it.name.removePrefix(BEFORE_RESTORE_PREFIX).removeSuffix(".json"), it.lastModified(), it, beforeRestore = true)
        }
        return (weekly + before).sortedByDescending { it.savedAt }
    }

    /**
     * What restoring a weekly copy would do, worked out before anything changes. [add] is "Add back" (only adds,
     * never removes, not even starter entries); [replace] is "Replace" (the lists become exactly the copy's),
     * null when My words cannot be read right now, since what it would remove is then unknown. [autoFixes]:
     * the automatic fixes "Add back" brings, which rewrite typing and dictation without asking.
     */
    data class WeeklyPreview(
        val source: WeeklyCopy,
        internal val backup: PersonalBackup,
        val add: RestoreChanges,
        val replace: RestoreChanges?,
        val autoFixes: List<Fix>,
    ) {
        /**
         * False for a copy without the full list of My words (an old weekly copy, or one kept while My words
         * could not be read): Replace then replaces the corrections only and removes no word.
         */
        val hasWordList: Boolean get() = backup.hasWordList
    }

    fun previewWeekly(copy: WeeklyCopy): WeeklyPreview? {
        if (!ready) return null
        val text = runCatching { copy.file.readText() }.getOrNull() ?: return null
        val backup = runCatching { PersonalCodec.decodeBackup(text) }.getOrNull() ?: return null
        return runCatching {
            val rules = _rules.value
            val read = myWordsOrNull()
            val words = read ?: cachedWords
            val merged = PersonalImport.merge(rules, words, backup, removeDeletedStarter = false)
            val before = rules.fixes.map { it.key }.toSet()
            val replace = read?.let { now ->
                val replaced = PersonalRestore.replace(rules, now, backup)
                val gone = replaced.wordsToRemove.map { keyOf(it) }.toHashSet()
                val after = now.filter { keyOf(it) !in gone } + replaced.wordsToAdd.filter { isValidWord(it) }
                PersonalRestore.changes(rules, now, replaced.rules, after)
            }
            WeeklyPreview(
                source = copy,
                backup = backup,
                add = PersonalRestore.changes(rules, words, merged.rules, words + merged.newWords.filter { isValidWord(it) }),
                replace = replace,
                autoFixes = merged.rules.fixes.filter { it.key !in before && it.mode == com.typebetter.personal.FixMode.AUTO },
            )
        }.getOrNull()
    }

    /**
     * Restores a previewed weekly copy. Without [replace] it only adds what is missing (nothing is removed,
     * starter entries included). With [replace] the lists become the copy's, after the current ones are kept as
     * a copy of their own ([keepCopyBeforeRestore]), listed with the weekly copies, so it can be undone.
     */
    fun restoreWeekly(preview: WeeklyPreview, replace: Boolean): ImportSummary? =
        if (replace) replaceWith(preview.backup, replaceWords = true) else importBackup(preview.backup, removeDeletedStarter = false)

    /**
     * Keeps the lists as they are now (My words, My corrections, Never change, spots) as a copy in the weekly
     * copies' folder, before a restore replaces them. False when it could not be written: the caller must then
     * not replace anything.
     */
    fun keepCopyBeforeRestore(): Boolean {
        val context = appContext ?: return false
        if (!ready || saveBlocked) return false
        return runCatching {
            val folder = File(dir(context), BACKUP_DIR).apply { mkdirs() }
            val now = System.currentTimeMillis()
            val read = myWordsOrNull()
            val words = read ?: exportFallbackWords()
            val target = File(folder, "$BEFORE_RESTORE_PREFIX$now.json")
            val temp = File(folder, "${target.name}.tmp")
            // Unread words make a copy without a full word list (exportedAt 0, [PersonalBackup.hasWordList]): a
            // Replace from it must not remove every word it happens to lack.
            val copy = PersonalBackup.of(_rules.value, words, if (read != null) now else 0L)
            StoreFiles.writeTextSynced(temp, PersonalCodec.encodeBackup(copy))
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            beforeRestoreFiles(context).drop(BEFORE_RESTORE_KEPT).forEach { it.delete() }
            true
        }.getOrElse {
            flogError { "TypeBetter: could not keep a copy before the restore: $it" }
            false
        }
    }

    /**
     * Makes the lists exactly what [backup] holds ([PersonalRestore.replace]), after keeping the current ones
     * ([keepCopyBeforeRestore], unless [keepCopy] is false because the caller already did). With [replaceWords]
     * My words that [backup] lacks are removed too; without it its words are only added. Null, with nothing
     * changed, when the copy could not be kept or (with [replaceWords]) My words cannot be read.
     */
    private fun replaceWith(backup: PersonalBackup, replaceWords: Boolean, keepCopy: Boolean = true): ImportSummary? = synchronized(wordsLock) {
        runCatching {
            if (!ready) return@runCatching null
            invalidateWords()
            val read = myWordsOrNull()
            // What would be removed is unknown: nothing is replaced rather than guessing.
            if (replaceWords && read == null) return@runCatching null
            if (keepCopy && !keepCopyBeforeRestore()) return@runCatching null
            val words = read ?: cachedWords
            var result: com.typebetter.personal.ReplaceResult? = null
            var before: PersonalRules? = null
            update { current -> PersonalRestore.replace(current, words, backup).also { result = it; before = current }.rules }
            val replaced = result ?: return@runCatching null
            if (replaceWords) removeWords(replaced.wordsToRemove)
            val added = addWords(replaced.wordsToAdd)
            // The pack's words that My words no longer holds are not the pack's any more.
            var wordsRemoved = 0
            myWordsOrNull()?.let { now ->
                val have = now.map { keyOf(it) }.toHashSet()
                if (replaceWords) wordsRemoved = replaced.wordsToRemove.count { keyOf(it) !in have }
                if (_rules.value.starterWords.any { keyOf(it) !in have }) {
                    update { it.copy(starterWords = it.starterWords.filter { w -> keyOf(w) in have }) }
                }
            }
            val changes = before?.let { PersonalRestore.changes(it, emptyList(), _rules.value, emptyList()) }
            val wanted = replaced.wordsToAdd.count { isValidWord(it) }
            ImportSummary(
                added.size,
                changes?.correctionsAdded ?: 0,
                0,
                wordsNotAdded = (wanted - added.size).coerceAtLeast(0),
                wordsRemoved = wordsRemoved,
                fixesRemoved = changes?.correctionsRemoved ?: 0,
            )
        }.getOrElse {
            flogError { "TypeBetter: restore failed: $it" }
            null
        }
    }

    private fun update(change: (PersonalRules) -> PersonalRules) {
        var before: PersonalRules? = null
        var after: PersonalRules? = null
        // One lock around both steps: otherwise loading could finish in between, replay the queued change
        // onto the loaded rules, and this would then apply it a second time on top.
        try {
            synchronized(loadLock) {
                _rules.update { current -> change(current).also { before = current; after = it } }
                // Queued only once it has applied cleanly, so a refused change is not replayed at load.
                if (!ready) pending += change
            }
        } catch (e: IllegalArgumentException) {
            // A change the rules refuse (an empty or no-op fix) changes nothing; it must not crash the
            // settings screen or the keyboard that asked for it.
            flogError { "TypeBetter: change refused: ${e.message}" }
            return
        }
        scope.launch { persist() }
        // Undo counters do not change what the keyboard suggests; only the lists do.
        val b = before
        val a = after
        if (b == null || a == null || b.fixes != a.fixes || b.neverChange != a.neverChange) bump()
    }

    private fun bump() {
        _changes.update { it + 1 }
    }

    // ---------------------------------------------------------------------------------------------
    // My words (the personal dictionary)

    @Volatile
    private var cachedWords: List<String> = emptyList()

    @Volatile
    private var cachedWordsVersion = Int.MIN_VALUE

    /**
     * My words, read from the personal dictionary and cached until it changes. While the dictionary cannot
     * be read, the last list read is returned (empty before the first read).
     */
    fun myWords(): List<String> = myWordsOrNull() ?: cachedWords

    /** The last My words list read, without touching the dictionary (safe on the main thread). */
    fun myWordsCached(): List<String> = cachedWords

    /** My words, or null when the personal dictionary cannot be read right now (off, not loaded, failing). */
    private fun myWordsOrNull(): List<String>? {
        if (!settingsLoaded) return null
        val manager = runCatching { DictionaryManager.default() }.getOrNull() ?: return null
        manager.loadUserDictionariesIfNecessary()
        val version = manager.userVocabularyVersion
        if (version != cachedWordsVersion) {
            val read = runCatching {
                manager.florisUserDictionaryDao()?.queryAll()
                    ?.filter { it.shortcut.isNullOrBlank() }
                    ?.map { it.word.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinct()
            }.getOrNull() ?: return null
            // Only a successful read is cached, so one failure is not remembered as "no words".
            cachedWords = read
            cachedWordsVersion = version
        }
        return cachedWords
    }

    /** Forgets the cached list, so the next read sees a change just written. */
    private fun invalidateWords() {
        cachedWordsVersion = Int.MIN_VALUE
    }

    fun isMyWord(word: String): Boolean {
        val key = keyOf(word)
        return myWords().any { keyOf(it) == key }
    }

    /**
     * Adds [words] to My words for every language. Returns the ones that were new.
     * Runs on the caller's thread; the dictionary allows that, and every caller is off the main thread
     * or adds one word.
     */
    fun addWords(words: List<String>): List<String> = addWordsOrNull(words).orEmpty()

    /**
     * Like [addWords], but null when the words could not be added at all (dictionary off, unreadable, or the
     * write failed), as opposed to an empty list: nothing was new. The starter pack needs the difference.
     */
    private fun addWordsOrNull(words: List<String>): List<String>? = synchronized(wordsLock) {
        val manager = runCatching { DictionaryManager.default() }.getOrNull() ?: return null
        manager.loadUserDictionariesIfNecessary()
        val dao = manager.florisUserDictionaryDao() ?: return null
        invalidateWords()
        // Read under [wordsLock], so nothing can add the same word between this check and the insert.
        val known = (myWordsOrNull() ?: return null).map { keyOf(it) }.toHashSet()
        var failed = false
        val added = mutableListOf<String>()
        val insertAll = {
            for (raw in words) {
                val word = raw.trim()
                // A word is one word: an entry with spaces would never match anything typed.
                if (!isValidWord(word) || !known.add(keyOf(word))) continue
                runCatching {
                    dao.insert(UserDictionaryEntry(id = 0, word = word, freq = FREQUENCY_MAX, locale = null, shortcut = null))
                }.onSuccess { added += word }.onFailure { failed = true }
            }
        }
        // Many words at once (starter pack, Learn from text, import) go in as one transaction, so the
        // keyboard sees one dictionary change and rebuilds its word caches once instead of once per word.
        val database = if (words.size > 1) manager.florisUserDictionaryDatabase() else null
        if (database != null) {
            runCatching { database.runInTransaction(Runnable { insertAll() }) }.onFailure {
                // A failed transaction rolls back every insert; report nothing added and keep the cache honest.
                flogError { "TypeBetter: adding ${words.size} words failed: $it" }
                added.clear()
                failed = true
            }
        } else {
            insertAll()
        }
        if (added.isNotEmpty()) {
            invalidateWords()
            bump()
            refreshWeeklyCopy()
        }
        return if (failed && added.isEmpty()) null else added
    }

    /** What My words accepts: one word, no spaces, at most [MAX_WORD_LENGTH] characters. */
    fun isValidWord(word: String): Boolean =
        word.isNotBlank() && word.none { it.isWhitespace() } && word.length <= MAX_WORD_LENGTH

    /**
     * Changes [old] to [new] in My words. The new spelling is written before the old one is removed, so a
     * failed write never loses the word. Returns false (and changes nothing) when it could not be saved.
     * The word's corrections and Never change entries follow it to the new spelling.
     */
    fun renameWord(old: String, new: String): Boolean = synchronized(wordsLock) {
        val word = new.trim()
        if (!isValidWord(word)) return false
        if (old == word) return true
        if (keyOf(old) == keyOf(word)) {
            // Only the capitals change: the dictionary holds one entry per word, so swap it.
            val wasPackWord = _rules.value.starterWords.any { keyOf(it) == keyOf(old) }
            // The same word with other capitals: what the keyboard learned about it stays.
            removeWords(listOf(old))
            if (addWord(word)) {
                carryRulesOver(old, word)
                return true
            }
            // Put it back as it was, including being the pack's (removeWords forgot that).
            if (addWord(old) && wasPackWord) update { StarterPack.recordWordsAdded(it, listOf(old)) }
            return false
        }
        if (!addWord(word)) return false
        removeWords(listOf(old), forgetLearned = true)
        carryRulesOver(old, word)
        return true
    }

    /**
     * After a rename in My words: the corrections that meant [old], and the Never change and "left as typed"
     * entries naming it, now name [new] ([PersonalRules.withWordRenamed]). They used to stay behind under
     * the old spelling, which typing the typo then still produced.
     */
    private fun carryRulesOver(old: String, new: String) {
        // Before the saved rules have loaded, the lists here are still empty and the rename looks like it
        // changes nothing: it is queued all the same ([update]) and replayed on the rules once they are in.
        if (ready && _rules.value.withWordRenamed(old, new) === _rules.value) return
        update { it.withWordRenamed(old, new) }
    }

    fun addWord(word: String): Boolean = addWords(listOf(word)).isNotEmpty()

    /**
     * Removes [words] from My words, whatever their case. With [forgetLearned] the keyboard also forgets what
     * it had picked up about them by itself (audit A4-05): a word it promoted after three sightings used to
     * stay "learned" after this, still suggested and never corrected, with no way to learn it afresh. Asked
     * for where the user deletes or renames one word by hand; not by a restore, an import or the starter
     * pack's switch, which move whole lists and can be undone, while a forgotten learned row cannot.
     */
    fun removeWords(words: List<String>, forgetLearned: Boolean = false): Unit = synchronized(wordsLock) {
        if (words.isEmpty()) return
        val manager = runCatching { DictionaryManager.default() }.getOrNull() ?: return
        manager.loadUserDictionariesIfNecessary()
        val dao = manager.florisUserDictionaryDao() ?: return
        // Only once My words can be changed at all (personal dictionary off: nothing is removed, nothing forgotten).
        if (forgetLearned) appContext?.let { context ->
            scope.launch {
                runCatching {
                    dev.patrickgold.florisboard.ime.dictionary.LearnedWordsStore.forgetWordsNamed(context, words)
                }
            }
        }
        val keys = words.map { keyOf(it) }.toHashSet()
        val removed = runCatching {
            dao.queryAll().filter { it.shortcut.isNullOrBlank() && keyOf(it.word) in keys }.onEach { dao.delete(it) }
        }.getOrNull().orEmpty()
        // A starter word the user deleted is no longer the pack's: backups made from now on say so, and a
        // restore on a new phone takes it out again instead of bringing it back.
        if (removed.isNotEmpty()) update { StarterPack.forgetWords(it, removed.map { e -> e.word }) }
        invalidateWords()
        bump()
        refreshWeeklyCopy()
    }

    // ---------------------------------------------------------------------------------------------
    // My fixes and Never change

    fun setFix(fix: Fix, replacing: String? = null) = update { rules ->
        val base = if (replacing != null && keyOf(replacing) != fix.key) rules.withoutFix(replacing) else rules
        base.withFix(fix.copy(addedAt = if (fix.addedAt == 0L) System.currentTimeMillis() else fix.addedAt))
    }

    fun removeFix(typed: String) = update { it.withoutFix(typed) }

    fun setNeverChange(entry: NeverChange) = update { rules ->
        rules.withNeverChange(entry.copy(addedAt = if (entry.addedAt == 0L) System.currentTimeMillis() else entry.addedAt))
    }

    fun removeNeverChange(typed: String, blocked: String) = update { it.withoutNeverChange(typed, blocked) }

    // ---------------------------------------------------------------------------------------------
    // Typing and dictation

    @Volatile
    private var cachedTypingRules: Triple<PersonalRules, List<String>, TypingRules>? = null

    /** The typing rules for the current lists, rebuilt only when a list changed. */
    fun typingRules(): TypingRules {
        val rules = _rules.value
        val words = myWords()
        cachedTypingRules?.let { (r, w, t) -> if (r === rules && w === words) return t }
        return TypingRules(rules, words).also { cachedTypingRules = Triple(rules, words, it) }
    }

    @Volatile
    private var cachedFixer: Pair<PersonalRules, TranscriptFixer>? = null

    @Volatile
    private var cachedNameFixer: Triple<PersonalRules, List<String>, HeardNameFixer>? = null

    /**
     * My fixes applied to a dictated transcript (automatic fixes only, phrases included), then My words put
     * back where the speech model wrote a sound-alike ("Naya" → Niah, see [HeardNameFixer]). The second
     * step needs [frequencyOf], the English dictionary's frequency of a word (null: not a word it knows);
     * without one (no English keyboard, keyboard not up) it is left out, since it cannot tell a real word
     * from a misheard name.
     */
    fun fixTranscript(text: String, frequencyOf: ((String) -> Int?)? = null): String =
        fixTranscriptTracked(text, frequencyOf).text

    /** [fixTranscript], also saying which words were changed and where, for the ↶ chip after a dictation. */
    fun fixTranscriptTracked(text: String, frequencyOf: ((String) -> Int?)? = null): FixedTranscript {
        val rules = _rules.value
        val fixer = cachedFixer?.takeIf { it.first === rules }?.second
            ?: TranscriptFixer(rules).also { cachedFixer = rules to it }
        val fixed = runCatching { fixer.applyTracked(text) }.getOrDefault(FixedTranscript(text))
        if (frequencyOf == null) return fixed
        return runCatching {
            val words = myWords()
            val names = cachedNameFixer?.takeIf { (r, w, _) -> r === rules && w === words }?.third
                ?: HeardNameFixer(words, rules).also { cachedNameFixer = Triple(rules, words, it) }
            val named = names.applyTracked(fixed.text, frequencyOf)
            TranscriptChanges.finish(named.text, TranscriptChanges.compose(fixed.changes, named.changes)) { h, w, spot ->
                rules.isBlockedAt(h, w, spot)
            }
        }.getOrDefault(fixed)
    }

    /**
     * What the user wrote down as they want it said: the typed side of My fixes and My words. Dictated numbers
     * inside these stay words ("Twenty One Pilots"), so My fixes still find them. Never waits for the word list.
     */
    fun phrasesSaidAsWritten(): List<String> = runCatching {
        _rules.value.fixes.map { it.typed } + myWordsCached()
    }.getOrDefault(emptyList())

    /**
     * The part of a dictation that counts as words the user uses: everything but the words that sound like
     * one of their names and may be that name misheard ([HeardNameFixer.withoutSoundAlikes]).
     */
    fun countableDictation(text: String, frequencyOf: (String) -> Int?): String = runCatching {
        val rules = _rules.value
        val words = myWords()
        val names = cachedNameFixer?.takeIf { (r, w, _) -> r === rules && w === words }?.third
            ?: HeardNameFixer(words, rules).also { cachedNameFixer = Triple(rules, words, it) }
        names.withoutSoundAlikes(text, frequencyOf)
    }.getOrDefault(text)

    /**
     * The words to give the speech model: the user's own custom words first and untouched, then the
     * fix targets and My words that fit in [tokenBudget].
     */
    fun promptVocabulary(customWords: List<String>, tokenBudget: Int): List<String> =
        runCatching { PromptVocabulary.build(customWords, _rules.value, myWords(), tokenBudget) }
            .getOrDefault(customWords)

    // ---------------------------------------------------------------------------------------------
    // One-tap offers in the strip

    /**
     * Backspace just undid an automatic correction from [typed] to [corrected]. With [remember] off (the
     * keyboard's word learning is off) the undo is not counted or saved; only the "+ word" offer shows.
     */
    fun onCorrectionUndone(typed: String, corrected: String, remember: Boolean) {
        val ticket = newOfferTicket()
        // Counted here and now, not in the coroutine below: the next key may already say the word was kept
        // ([onUndoKept]), and that weighs the undo against the count this takes back (PersonalRules.recordRevert).
        var ask = false
        if (remember) {
            update { rules ->
                val (updated, asked) = rules.recordRevert(typed.trim(), corrected.trim())
                ask = asked
                updated
            }
        }
        scope.launch {
            setOffers(ticket, StripOffers.offersAfterUndo(typed, corrected, ask, isMyWord(typed)))
        }
    }

    /**
     * The keyboard just corrected a word by itself: the strip shows the ↶ chip ([StripOffer.Undo]) in place of
     * any older offer, until the keyboard drops it ([dropUndoChip]) or the next word is started.
     */
    fun showUndoChip(offer: StripOffer.Undo, atWord: String) {
        setOffers(newOfferTicket(), listOf(offer), atWord)
    }

    /**
     * Offers the keyboard itself ends (the ↶ chip and what a tap on it brings) and the word the cursor stood at
     * when they were shown: the strip keeps them while that word is the one being composed, which after a
     * dictation is its last word, not the word the offer is about.
     */
    @Volatile
    private var anchored: Pair<List<StripOffer>, String>? = null

    /** The word [offers] were anchored at ([anchored]), or null when they are ordinary offers. */
    fun anchorOf(offers: List<StripOffer>): String? = anchored?.takeIf { it.first === offers }?.second

    /** Hides the ↶ chip if it is showing; any other offer stays. The correction can no longer be taken back. */
    fun dropUndoChip() {
        synchronized(offerLock) {
            val shown = _offers.value
            if (shown.any { it is StripOffer.Undo }) _offers.value = shown.filterNot { it is StripOffer.Undo }
        }
    }

    /**
     * The ↶ chip just put [typed] back where autocorrect had written [corrected], after [wordBefore]: counted
     * like a Backspace undo, and the correction is not made again after that word ([StripOffers.afterChipUndo]).
     * With [remember] off (word learning off) nothing is saved; only the "+ word" offer shows.
     */
    fun onChipUndo(typed: String, corrected: String, wordBefore: String, remember: Boolean, atWord: String = "") {
        val ticket = newOfferTicket()
        scope.launch {
            val mine = isMyWord(typed)
            if (!remember) {
                setOffers(
                    ticket,
                    StripOffers.afterUndo(_rules.value, typed, corrected, mine).second
                        .filterIsInstance<StripOffer.AddWord>(),
                    atWord,
                )
                return@launch
            }
            var offers: List<StripOffer> = emptyList()
            update { rules ->
                val (updated, shown) = StripOffers.afterChipUndo(
                    rules, typed, corrected, wordBefore, mine, System.currentTimeMillis(),
                )
                offers = shown
                updated
            }
            setOffers(ticket, offers, atWord)
        }
    }

    /**
     * Backspace put [typed] back where autocorrect had written [corrected], after [wordBefore], and the user
     * typed on, so the word was kept: the correction is not made again in that spot, and kept undos add up
     * ([StripOffers.afterUndoKept]). The undo itself was counted when it happened ([onCorrectionUndone]).
     */
    fun onUndoKept(typed: String, corrected: String, wordBefore: String) = update { rules ->
        StripOffers.afterUndoKept(rules, typed, corrected, wordBefore, System.currentTimeMillis())
    }

    /**
     * The keyboard just turned [typed] into [corrected] by itself. Counted only for a correction the user has
     * taken back and kept before ([PersonalRules.noteCorrectionMade]); for any other nothing changes or is saved.
     */
    fun onCorrectionMade(typed: String, corrected: String) {
        val now = System.currentTimeMillis()
        val rules = _rules.value
        // The same object back means not counted (never undone, too long ago, at the cap): no write at all.
        if (rules.noteCorrectionMade(typed, corrected, now) === rules) return
        update { it.noteCorrectionMade(typed, corrected, now) }
    }

    /**
     * A capital the keyboard gave [typed] by itself was taken back with Backspace and the word kept. The second
     * time, the word is left as typed for good ([PersonalRules.confirmCapitalKept]); it is then listed with the
     * other corrections TypeBetter stopped making, where it can be taken back.
     */
    fun onCapitalKept(typed: String, capitalized: String) =
        update { it.confirmCapitalKept(typed, capitalized, System.currentTimeMillis()).first }

    /** Takes back a correction TypeBetter stopped making after it was undone three times ([StripOffer.Stopped]). */
    fun removeLearnedStop(typed: String, blocked: String) = update { it.withoutLearnedStop(typed, blocked) }

    /** Takes back a "Left as you typed it" entry: the correction is made after that word again. */
    fun removeContextBlock(block: com.typebetter.personal.ContextBlock) = update { it.withoutContextBlock(block) }

    /** The user's Auto/Careful choice for [rule], or null to let the counts decide ([com.typebetter.personal.RuleCaution]). */
    fun setRuleMode(rule: com.typebetter.personal.CorrectionRule, mode: String?) = update { it.withRuleMode(rule, mode) }

    /**
     * A word was finished without a correction. [isKnown] asks the keyboard's dictionary; it is called
     * off the main thread, like the personal dictionary lookup.
     */
    fun onWordFinished(word: String, isKnown: (String) -> Boolean) {
        val ticket = newOfferTicket()
        scope.launch {
            if (!StripOffers.looksAddable(word.trim())) return@launch
            // The part of a My word before its apostrophe or hyphen ("Krezakar" of "Krezakar'thuul") is
            // not a new word: the keyboard only ended the word there.
            if (typingRules().isMyWordFragment(word)) return@launch
            val known = runCatching { isKnown(word) }.getOrDefault(true)
            val offer = StripOffers.afterWord(word, known, isMyWord(word))
            setOffers(ticket, listOfNotNull(offer))
        }
    }

    /**
     * The user changed the finished word [typed] into [fixed] by hand (Backspace and retype, or a tap on
     * the strip). Counted; the second time it becomes a learned My correction ([ManualFixes]) and the strip
     * says so for one tap of undo. [isKnown] asks the keyboard's dictionary, off the main thread: a real
     * word (or one of My words) typed by mistake is learned as an offer, never as a swap. [heard]: a dictation
     * wrote [typed], so a word that only sounds like it is a fix too (`Naya` → Niah, [ManualFixes.isHeardPair]).
     */
    fun onManualFix(
        typed: String,
        fixed: String,
        heard: Boolean = false,
        autoCorrect: Boolean = true,
        isKnown: (String) -> Boolean,
    ) {
        if (!ManualFixes.isLearnable(typed, fixed, heard)) return
        // Not a new ticket yet: that would void the "+ word" answer for the same word whenever nothing is
        // learned. The Learned chip shows only if no later word has asked for the strip since.
        val seenTicket = currentOfferTicket()
        scope.launch {
            fun known(w: String) = isMyWord(w) || runCatching { isKnown(w) }.getOrDefault(true)
            val typedKnown = known(typed)
            // A real word changed into one no dictionary or My words knows is taking back a correction (or a
            // name being typed), not fixing a slip.
            // Not so for a dictated word: the speech model writes a real word for a name it does not know
            // (`silos` for Xylos), and that still only ever becomes an offer (typedKnown → SUGGEST).
            // Only for a pair that sounds the same; any other change of a dictated word keeps the rule above.
            val byEar = heard && ManualFixes.isHeardPair(typed, fixed)
            if (!byEar && typedKnown && !known(fixed) && !known(fixed.lowercase())) return@launch
            // A capital that came only from where the word stood (a sentence start) is not part of the fix:
            // "Nof" → "Not" there is nof → not everywhere else. A name keeps its capital.
            // Not by ear either: there the speech model wrote the capital, the way it writes a name (Sara → Sarah).
            val (t, f) = if (!byEar && typed.firstOrNull()?.isUpperCase() == true && fixed.firstOrNull()?.isUpperCase() == true &&
                fixed.drop(1).none { it.isUpperCase() } && known(fixed.lowercase()) && !isMyWord(fixed)
            ) {
                typed.replaceFirstChar { it.lowercaseChar() } to fixed.lowercase()
            } else {
                typed to fixed
            }
            var learned: Fix? = null
            update { rules ->
                val (updated, fix) = rules.recordManualFix(t, f, typedKnown, System.currentTimeMillis(), heard)
                learned = fix
                updated
            }
            val fix = learned ?: return@launch
            LearningStatsStore.add(com.typebetter.personal.LearningStats.Event.LEARNED)
            synchronized(offerLock) {
                // Learned outranks the same word's "+ word" answer still in flight, so it takes a ticket of
                // its own; a later word's request (a newer ticket) still wins.
                if (offerTicket == seenTicket) {
                    offerTicket++
                    // A real word (`fox` for fix) is only offered from now on: a chip asks whether to change it
                    // every time, next to the one that takes what was learned back.
                    // A dictated word is fixed in dictations whatever the typing switch says, so it is asked too.
                    _offers.value = StripOffers.afterLearned(fix, autoCorrect || heard)
                }
            }
        }
    }

    /**
     * Hides [shown] if those are still the offers on the strip, without cancelling an answer still being
     * worked out: the strip calls this when the user has moved past an old offer, which can happen just
     * after the next word was finished and its own offer requested.
     */
    fun dropStaleOffers(shown: List<StripOffer>) {
        synchronized(offerLock) {
            // The ↶ chip is the keyboard's to end (at the next key); the strip only hides it meanwhile.
            val keyboardOwns = anchored?.first === shown && shown.any { it is StripOffer.Undo }
            if (_offers.value === shown && !keyboardOwns) _offers.value = emptyList()
        }
    }

    /**
     * Ends the anchored offers ([anchored]: the ↶ chip and what its tap brought) at a key that edits the text. Other
     * offers are left to the strip, which ends them when the next word is started.
     */
    fun dropAnchoredOffers() {
        synchronized(offerLock) {
            val a = anchored ?: return
            anchored = null
            if (_offers.value === a.first) _offers.value = emptyList()
        }
    }

    /** Ends every offer, shown or still being worked out (a new field, or an offer was tapped). */
    fun clearOffers() {
        synchronized(offerLock) {
            anchored = null
            offerTicket++
            if (_offers.value.isNotEmpty()) _offers.value = emptyList()
        }
    }

    /** The user tapped an offer. */
    fun accept(offer: StripOffer) {
        clearOffers()
        when (offer) {
            is StripOffer.AddWord -> scope.launch { addWord(offer.word) }
            is StripOffer.StopChanging -> setNeverChange(NeverChange(offer.typed, offer.corrected))
            // Taken back: only the learned fix goes. Not Never change: the chip sits where the next word's
            // prediction goes, and a stray tap must not switch off ordinary autocorrect for the pair.
            is StripOffer.Learned -> update { rules ->
                rules.fixFor(offer.typed)?.takeIf { it.source == Source.LEARNED }?.let { rules.withoutFix(offer.typed) } ?: rules
            }
            // Changes the text, so the strip hands it to the keyboard (KeyboardManager.undoCorrectionFromChip);
            // reaching here only ends the chip.
            is StripOffer.Undo -> Unit
            // Taken back: only the stop the keyboard made by itself goes; the spots it was undone in stay.
            is StripOffer.Stopped -> removeLearnedStop(offer.typed, offer.corrected)
            // "Always change fox to fix?" answered yes. No tap leaves it offered only, as it was learned.
            // What it now is stays on the strip, where one more tap takes it back: this chip sits where a
            // prediction goes, and a stray tap must not leave a real word changed everywhere for good.
            is StripOffer.AlwaysChange -> {
                update { it.withLearnedFixAlways(offer.typed, offer.meant) }
                synchronized(offerLock) { _offers.value = listOf(StripOffer.ChangesAlways(offer.typed, offer.meant)) }
            }
            // Only the answer goes: what the hand fixes taught stays, offered as before the question.
            is StripOffer.ChangesAlways -> update { it.withLearnedFixOffered(offer.typed, offer.meant) }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Starter pack

    fun isStarterPackOn(): Boolean = StarterPack.isActive(_rules.value)

    fun setStarterPack(on: Boolean) {
        scope.launch {
            if (on) applyStarterPack(force = true) else removeStarterPack()
        }
    }

    /**
     * False while the personal dictionary is off: the pack's words can then be neither added nor removed,
     * so the settings screen disables the switch and says why.
     */
    fun canChangeStarterPack(): Boolean =
        runCatching { DictionaryManager.default().also { it.loadUserDictionariesIfNecessary() }.florisUserDictionaryDao() }
            .getOrNull() != null

    private fun applyStarterPack(force: Boolean): Unit = synchronized(wordsLock) {
        // With the personal dictionary unavailable the words could not be added; try again next start
        // instead of marking the pack as applied without them.
        val manager = runCatching { DictionaryManager.default() }.getOrNull() ?: return
        manager.loadUserDictionariesIfNecessary()
        if (manager.florisUserDictionaryDao() == null) return
        val (withPack, words) = StarterPack.apply(_rules.value, force)
        if (withPack === _rules.value && words.isEmpty()) return
        // When the words could not be added (dictionary failing), nothing is recorded: the pack is tried
        // again at the next start instead of being marked as applied without its words.
        val added = addWordsOrNull(words) ?: run {
            flogError { "TypeBetter: starter words could not be added; will try again" }
            return
        }
        // Re-applied to the current rules, so a change made meanwhile is not lost. Same [force] as above:
        // an upgrade from an older pack version must not bring back entries the user deleted.
        update { current -> StarterPack.recordWordsAdded(StarterPack.apply(current, force).first, added) }
    }

    private fun removeStarterPack(): Unit = synchronized(wordsLock) {
        // With the personal dictionary off, the pack's words could not be deleted, and clearing the record
        // of which words were the pack's would make them impossible to remove later. Do nothing instead
        // (the switch is disabled with a reason in that state).
        if (!canChangeStarterPack()) return
        var words: List<String> = emptyList()
        update { rules -> StarterPack.remove(rules).also { words = it.second }.first }
        removeWords(words)
    }

    // ---------------------------------------------------------------------------------------------
    // Export and import

    /** What an import did. [wordsNotAdded]: words it holds that could not be added (dictionary off or failing). */
    data class ImportSummary(
        val words: Int,
        val fixes: Int,
        val blocks: Int,
        val wordsNotAdded: Int = 0,
        val spots: Int = 0,
        val ruleModes: Int = 0,
        /** A Replace only: the words and corrections it removed. */
        val wordsRemoved: Int = 0,
        val fixesRemoved: Int = 0,
    )

    /** Everything, in the export format: what Export writes and the app's own Backup includes. */
    fun exportText(): String = export().text

    /**
     * An export, and whether My words are really in it. [wordsRead] is false when the personal dictionary
     * could not be read (switched off, not loaded yet, failing): [text] then holds the words of the last
     * successful read or of the newest weekly copy, which may be none at all. A list that was read and is
     * honestly empty has [wordsRead] true.
     */
    data class Export(val text: String, val wordsRead: Boolean, val words: Int)

    /** [exportText] with the words' state, so the caller can say when My words could not be included. */
    fun export(): Export {
        val read = myWordsOrNull()
        val words = read ?: exportFallbackWords()
        val text = PersonalCodec.encodeBackup(PersonalBackup.of(_rules.value, words, System.currentTimeMillis()))
        return Export(text, wordsRead = read != null, words = words.size)
    }

    /** With My words unreadable: the last list read, else what the newest weekly copy holds, else nothing. */
    private fun exportFallbackWords(): List<String> {
        cachedWords.takeIf { it.isNotEmpty() }?.let { return it }
        val context = appContext ?: return emptyList()
        return runCatching { weeklyFiles(context).firstNotNullOfOrNull { lastSavedWords(it) } }.getOrNull().orEmpty()
    }

    /** How an export to a file went. */
    enum class ExportResult {
        /** Written, My words included (or honestly empty). */
        DONE,

        /**
         * Written, but My words could not be read: the file holds the words of the last successful read or of
         * the newest weekly copy, which may not be all of them.
         */
        DONE_WORDS_MAYBE_INCOMPLETE,

        /** Written, but My words could not be read and none could be put in: the file holds the other lists only. */
        DONE_WITHOUT_WORDS,

        /** Nothing usable was written. */
        FAILED,
    }

    fun exportTo(context: Context, uri: Uri): Boolean = exportToFile(context, uri) != ExportResult.FAILED

    /** Writes the export to [uri] and says whether My words made it in ([ExportResult]). */
    fun exportToFile(context: Context, uri: Uri): ExportResult = runCatching {
        val made = export()
        context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(made.text.toByteArray(Charsets.UTF_8))
        } ?: error("no output stream")
        when {
            made.wordsRead -> ExportResult.DONE
            made.words > 0 -> ExportResult.DONE_WORDS_MAYBE_INCOMPLETE
            else -> ExportResult.DONE_WITHOUT_WORDS
        }
    }.getOrElse {
        flogError { "TypeBetter: export failed: $it" }
        ExportResult.FAILED
    }

    /**
     * What a file would add, shown to the user before anything changes. [autoFixes] lists the automatic
     * fixes in it, because those rewrite typing and dictation without asking.
     */
    data class ImportPreview(
        internal val backup: PersonalBackup,
        val words: Int,
        val fixes: Int,
        val blocks: Int,
        val autoFixes: List<Fix>,
        /** "Left as you typed it" entries ([com.typebetter.personal.ContextBlock]) the file would add. */
        val spots: Int = 0,
        /** Auto/Careful choices per rule the file would add. */
        val ruleModes: Int = 0,
        /** Starter fixes the backup's owner had deleted, taken out again (only on a phone not yet in use). */
        val removedStarter: List<Fix>,
    )

    /**
     * Reads a backup file and works out what importing it would add, without changing anything. Null
     * when the file is not a TypeBetter backup or is larger than any real one ([MAX_IMPORT_BYTES]).
     */
    fun previewImport(context: Context, uri: Uri): ImportPreview? {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // Read at most one byte past the limit, so a huge file is refused without loading it.
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (out.size() <= MAX_IMPORT_BYTES) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                if (out.size() > MAX_IMPORT_BYTES) null else out.toString(Charsets.UTF_8.name())
            }
        }.getOrNull() ?: return null
        val backup = runCatching { PersonalCodec.decodeBackup(text) }.getOrNull() ?: return null
        return runCatching {
            val result = PersonalImport.merge(_rules.value, myWords(), backup)
            val before = _rules.value.fixes.map { it.key }.toSet()
            val newFixes = result.rules.fixes.filter { it.key !in before }
            ImportPreview(
                backup = backup,
                words = result.newWords.count { isValidWord(it) },
                fixes = result.addedFixes,
                blocks = result.addedBlocks,
                spots = result.addedSpots,
                ruleModes = result.addedRuleModes,
                autoFixes = newFixes.filter { it.mode == com.typebetter.personal.FixMode.AUTO },
                removedStarter = result.removedStarterFixes,
            )
        }.getOrNull()
    }

    /** Applies a previewed import. Importing only adds (apart from starter entries, see [PersonalImport]). */
    fun applyImport(preview: ImportPreview): ImportSummary? = importBackup(preview.backup)

    /**
     * For an Erase restore of a Backup file: My corrections, Never change, spots and Auto/Careful choices become
     * exactly what [text] holds, and its words are added (the restore has just replaced My words itself). The
     * caller keeps the lists as they were first ([keepCopyBeforeRestore]). Null when [text] is not a backup.
     */
    fun replaceFromText(text: String): ImportSummary? {
        val backup = runCatching { PersonalCodec.decodeBackup(text) }.getOrNull() ?: return null
        return replaceWith(backup, replaceWords = false, keepCopy = false)
    }

    /** Adds what [text] (an export, a weekly copy or a saved rules file) holds. Null when it is none of those. */
    fun importText(text: String): ImportSummary? {
        val backup = runCatching { PersonalCodec.decodeBackup(text) }.getOrNull() ?: return null
        return importBackup(backup)
    }

    private fun importBackup(backup: PersonalBackup, removeDeletedStarter: Boolean = true): ImportSummary? = synchronized(wordsLock) {
        runCatching {
            var result: com.typebetter.personal.ImportResult? = null
            invalidateWords()
            // Fixes and Never change are restored even while My words cannot be read; the words that could
            // not be added are counted, so the user is told instead of them vanishing.
            val words = myWordsOrNull() ?: cachedWords
            update { current -> PersonalImport.merge(current, words, backup, removeDeletedStarter).also { result = it }.rules }
            val merged = result ?: return@runCatching null
            // Starter words the backup's owner had deleted (new phone only, see [PersonalImport]).
            if (merged.removedStarterWords.isNotEmpty()) removeWords(merged.removedStarterWords)
            val added = addWords(merged.newWords)
            val wanted = merged.newWords.count { isValidWord(it) }
            ImportSummary(
                added.size, merged.addedFixes, merged.addedBlocks,
                wordsNotAdded = (wanted - added.size).coerceAtLeast(0), spots = merged.addedSpots, ruleModes = merged.addedRuleModes,
            )
        }.getOrElse {
            flogError { "TypeBetter: import failed: $it" }
            null
        }
    }
}
