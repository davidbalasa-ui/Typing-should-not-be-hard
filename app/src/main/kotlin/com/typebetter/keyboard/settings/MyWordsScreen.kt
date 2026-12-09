package com.typebetter.keyboard.settings

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.typebetter.keyboard.PersonalWords
import com.typebetter.personal.Fix
import com.typebetter.personal.FixMode
import com.typebetter.personal.NeverChange
import com.typebetter.personal.Source
import com.typebetter.personal.StarterPack
import com.typebetter.personal.WordHarvester
import com.typebetter.personal.isUsableFix
import com.typebetter.personal.keyOf
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.lib.compose.FlorisScreen
import dev.patrickgold.florisboard.lib.compose.SwitchRow
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import dev.patrickgold.jetpref.datastore.model.collectAsState
import dev.patrickgold.jetpref.datastore.ui.PreferenceGroup
import dev.patrickgold.jetpref.material.ui.JetPrefAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.florisboard.lib.android.showLongToast
import org.florisboard.lib.compose.FlorisIconButton
import org.florisboard.lib.compose.florisDialogScroll
import org.florisboard.lib.compose.stringRes

/**
 * "My words & fixes": everything TypeBetter keeps about the way David writes, in one place.
 *
 * - My fixes: typed → meant, fixed automatically or only suggested.
 * - Never change: corrections the keyboard may not make by itself any more.
 * - My words: never corrected, suggested early (the keyboard's personal dictionary).
 * - Starter pack, Learn from text, Export and Import.
 */
// The open dialog survives a rotation or a theme change (the activity is recreated): its entry is saved
// as plain values, and the dialog's own fields use rememberSaveable.
internal val FixSaver = Saver<Fix?, List<Any>>(
    save = { fix -> fix?.let { listOf(it.typed, it.meant, it.mode.name, it.source.name, it.addedAt) } ?: emptyList() },
    restore = { v ->
        if (v.size < 5) null else runCatching {
            Fix(v[0] as String, v[1] as String, FixMode.valueOf(v[2] as String), Source.valueOf(v[3] as String), v[4] as Long)
        }.getOrNull()
    },
)

private val NeverChangeSaver = Saver<NeverChange?, List<Any>>(
    save = { entry -> entry?.let { listOf(it.typed, it.blocked, it.source.name, it.addedAt) } ?: emptyList() },
    restore = { v ->
        if (v.size < 4) null else runCatching {
            NeverChange(v[0] as String, v[1] as String, Source.valueOf(v[2] as String), v[3] as Long)
        }.getOrNull()
    },
)

@Composable
fun MyWordsScreen() = FlorisScreen {
    title = stringRes(R.string.typebetter__words_title)
    previewFieldVisible = true
    iconSpaceReserved = true
    // The content is one lazy list (A8-06), which scrolls by itself.
    scrollable = false

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs by FlorisPreferenceStore
    val rules by PersonalWords.rules.collectAsState()
    val changes by PersonalWords.changes.collectAsState()

    // Starts from the list already in memory, so the screen does not open on "0 words" and then jump.
    var words by remember {
        mutableStateOf(PersonalWords.myWordsCached().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it }))
    }
    LaunchedEffect(changes) {
        words = withContext(Dispatchers.IO) { PersonalWords.myWords() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
    }

    var editingFix by rememberSaveable(stateSaver = FixSaver) { mutableStateOf<Fix?>(null) }
    var editingBlock by rememberSaveable(stateSaver = NeverChangeSaver) { mutableStateOf<NeverChange?>(null) }
    var editingWord by rememberSaveable { mutableStateOf<String?>(null) }
    var learning by rememberSaveable { mutableStateOf(false) }
    var restoringWeekly by rememberSaveable { mutableStateOf(false) }
    // A weekly copy picked, waiting for "Add back" or "Replace" (WeeklyRestoreDialog below).
    var weeklyPreview by remember { mutableStateOf<PersonalWords.WeeklyPreview?>(null) }
    var importPreview by remember { mutableStateOf<PersonalWords.ImportPreview?>(null) }
    // A delete waiting for "Delete?" to be confirmed: what it removes (shown) and how.
    var pendingDelete by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) { PersonalWords.exportToFile(context, uri) }
            context.showLongToast(
                when (result) {
                    PersonalWords.ExportResult.DONE -> R.string.typebetter__export_done
                    // Words from the last read or a weekly copy: said, since some may be missing.
                    PersonalWords.ExportResult.DONE_WORDS_MAYBE_INCOMPLETE ->
                        R.string.typebetter__export_done_words_maybe_incomplete
                    // The file is there, with the corrections; the user is told My words are not in it.
                    PersonalWords.ExportResult.DONE_WITHOUT_WORDS -> R.string.typebetter__export_done_without_words
                    PersonalWords.ExportResult.FAILED -> R.string.typebetter__export_failed
                },
            )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        // Nothing changes until the user has seen what the file adds (ImportDialog below).
        scope.launch {
            val preview = withContext(Dispatchers.IO) { PersonalWords.previewImport(context, uri) }
            if (preview == null) {
                context.showLongToast(R.string.typebetter__import_failed)
            } else {
                importPreview = preview
            }
        }
    }

    actions {
        var menuExpanded by remember { mutableStateOf(false) }
        // FlorisIconButton draws its icon without a spoken name, so the button carries it.
        val menuLabel = stringRes(R.string.typebetter__words_menu)
        FlorisIconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.semantics { contentDescription = menuLabel },
            icon = Icons.Default.MoreVert,
        )
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                text = { Text(stringRes(R.string.typebetter__learn_title)) },
                onClick = { menuExpanded = false; learning = true },
            )
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.FileUpload, contentDescription = null) },
                text = { Text(stringRes(R.string.typebetter__export)) },
                onClick = {
                    menuExpanded = false
                    exportLauncher.launch("typebetter-words.json")
                },
            )
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.History, contentDescription = null) },
                text = { Text(stringRes(R.string.typebetter__weekly_title)) },
                onClick = { menuExpanded = false; restoringWeekly = true },
            )
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.FileDownload, contentDescription = null) },
                text = { Text(stringRes(R.string.typebetter__import)) },
                onClick = {
                    menuExpanded = false
                    importLauncher.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
                },
            )
        }
    }

    content {
        // One list (David, 2026-11-26): each word with the typos it fixes and what it is protected from.
        // The data stays where it was (dictionary + personal-rules.json); only the view is merged.
        val entries = remember(words, rules) { buildWordEntries(words, rules) }
        var filter by rememberSaveable { mutableStateOf(WordFilter.ALL) }
        var query by rememberSaveable { mutableStateOf("") }
        val shown = remember(entries, filter, query) { entries.filter { it.matches(filter) && it.matches(query) } }
        // Once per list, not on every keystroke in the search box (A8-06).
        val counts = remember(entries) { WordFilter.entries.associateWith { f -> entries.count { it.matches(f) } } }
        val rowKeys = remember(shown) { uniqueRowKeys(shown.map { keyOf(it.word) }) }
        val screenScope = this

        // One lazy list (A8-06): only the rows on screen are composed, so the list may grow with learning
        // without the screen, or each keystroke in its search box, laying out every word.
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TbIntro(
                        text = stringRes(R.string.typebetter__words_intro),
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                    )
                    QuickAddForm()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WordFilter.entries.forEach { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { filter = f },
                                label = {
                                    Text(
                                        stringRes(
                                            when (f) {
                                                WordFilter.ALL -> R.string.typebetter__filter_all
                                                WordFilter.FIXES -> R.string.typebetter__filter_fixes
                                                WordFilter.SUGGEST -> R.string.typebetter__filter_suggest
                                                WordFilter.NEVER_CHANGE -> R.string.typebetter__filter_never
                                            },
                                            "count" to (counts[f] ?: 0),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text(stringRes(R.string.typebetter__words_search)) },
                        singleLine = true,
                        keyboardOptions = VerbatimKeyboardOptions,
                    )

                    if (shown.isEmpty()) {
                        HintText(
                            stringRes(
                                if (entries.isEmpty()) R.string.typebetter__words_list_empty else R.string.typebetter__words_no_match,
                            ),
                        )
                    }
                }
            }
            items(count = shown.size, key = { i -> rowKeys[i] }) { i ->
                val entry = shown[i]
                WordEntryRow(
                    entry = entry,
                    onWord = {
                        when {
                            entry.isMyWord -> editingWord = entry.word
                            entry.fixes.isNotEmpty() -> editingFix = entry.fixes.first()
                            else -> editingBlock = entry.blocks.first()
                        }
                    },
                    onFix = { editingFix = it },
                    onBlock = { editingBlock = it },
                    onAddTypo = { editingFix = Fix(typed = "", meant = entry.word) },
                )
            }
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    TbSectionLabel(stringRes(R.string.typebetter__words_more_section))
                    TbRow(
                        title = stringRes(R.string.typebetter__learn_title),
                        summary = stringRes(R.string.typebetter__learn_summary),
                        icon = Icons.Default.ContentPaste,
                        onClick = { learning = true },
                    )
                    TbRow(
                        title = stringRes(R.string.typebetter__word_add),
                        summary = stringRes(R.string.typebetter__word_add_summary),
                        icon = Icons.Default.Star,
                        onClick = { editingWord = "" },
                    )
                    TbRow(
                        title = stringRes(R.string.typebetter__fix_add),
                        summary = stringRes(R.string.typebetter__fix_add_summary),
                        icon = Icons.Default.AutoFixHigh,
                        onClick = { editingFix = Fix(typed = "", meant = "") },
                    )
                    TbRow(
                        title = stringRes(R.string.typebetter__never_add),
                        summary = stringRes(R.string.typebetter__never_add_summary),
                        icon = Icons.Default.Block,
                        onClick = { editingBlock = NeverChange(typed = "", blocked = "") },
                    )

                    with(screenScope) {
                        PreferenceGroup(title = stringRes(R.string.typebetter__starter_group)) {
                            // With the personal dictionary off the pack's words can be neither added nor
                            // removed: the switch is disabled and says so, instead of doing nothing.
                            val dictionaryOn by prefs.dictionary.enableFlorisUserDictionary.collectAsState()
                            SwitchRow(
                                title = stringRes(R.string.typebetter__starter_title),
                                summary = stringRes(
                                    if (dictionaryOn) {
                                        R.string.typebetter__starter_summary
                                    } else {
                                        R.string.typebetter__starter_needs_dictionary
                                    },
                                ),
                                checked = StarterPack.isActive(rules),
                                enabled = dictionaryOn,
                                onCheckedChange = { PersonalWords.setStarterPack(it) },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        editingFix?.let { fix ->
            FixDialog(
                fix = fix,
                onDismiss = { editingFix = null },
                // Another fix for the same typed word would be replaced by this one: the dialog says so.
                existing = { typed ->
                    rules.fixFor(typed)?.takeIf { fix.typed.isBlank() || it.key != fix.key }
                },
                onSave = { updated ->
                    PersonalWords.setFix(updated, replacing = fix.typed.takeIf { it.isNotBlank() })
                    editingFix = null
                },
                onDelete = if (fix.typed.isNotBlank()) {
                    {
                        editingFix = null
                        pendingDelete = "${fix.typed}  →  ${fix.meant}" to { PersonalWords.removeFix(fix.typed) }
                    }
                } else {
                    null
                },
            )
        }

        editingBlock?.let { entry ->
            NeverChangeDialog(
                entry = entry,
                onDismiss = { editingBlock = null },
                // Saving a block for a pair that is also a correction removes that correction: the dialog says so.
                removes = { typed, blocked ->
                    rules.fixFor(typed)?.takeIf { keyOf(it.meant) == keyOf(blocked) }
                },
                onSave = { updated ->
                    if (entry.typed.isNotBlank()) PersonalWords.removeNeverChange(entry.typed, entry.blocked)
                    PersonalWords.setNeverChange(updated)
                    editingBlock = null
                },
                onDelete = if (entry.typed.isNotBlank()) {
                    {
                        editingBlock = null
                        pendingDelete = "${entry.typed}  ↛  ${entry.blocked}" to {
                            // A stop the keyboard made after undos gives back the correction it switched off.
                            if (entry.source == Source.LEARNED) {
                                PersonalWords.removeLearnedStop(entry.typed, entry.blocked)
                            } else {
                                PersonalWords.removeNeverChange(entry.typed, entry.blocked)
                            }
                        }
                    }
                } else {
                    null
                },
            )
        }

        editingWord?.let { word ->
            WordDialog(
                word = word,
                // Saving onto a word already on the list would merge the two: the dialog refuses and says why.
                isTaken = { candidate ->
                    keyOf(candidate) != keyOf(word) && words.any { keyOf(it) == keyOf(candidate) }
                },
                onDismiss = { editingWord = null },
                onSave = { updated ->
                    editingWord = null
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            if (word.isBlank()) PersonalWords.addWord(updated) else PersonalWords.renameWord(word, updated)
                        }
                        if (!ok && word != updated) context.showLongToast(R.string.typebetter__word_save_failed)
                    }
                },
                onDelete = if (word.isNotBlank()) {
                    {
                        editingWord = null
                        pendingDelete = word to { scope.launch(Dispatchers.IO) { PersonalWords.removeWords(listOf(word), forgetLearned = true) }; Unit }
                    }
                } else {
                    null
                },
            )
        }

        if (restoringWeekly) {
            WeeklyDialog(
                onDismiss = { restoringWeekly = false },
                onPick = { copy ->
                    restoringWeekly = false
                    // Nothing changes until the user has seen what the copy adds and removes.
                    scope.launch {
                        val preview = withContext(Dispatchers.IO) { PersonalWords.previewWeekly(copy) }
                        if (preview == null) {
                            context.showLongToast(R.string.typebetter__weekly_unreadable)
                        } else {
                            weeklyPreview = preview
                        }
                    }
                },
            )
        }

        weeklyPreview?.let { preview ->
            WeeklyRestoreDialog(
                preview = preview,
                onDismiss = { weeklyPreview = null },
                onRestore = { replace ->
                    weeklyPreview = null
                    scope.launch {
                        val summary = withContext(Dispatchers.IO) { PersonalWords.restoreWeekly(preview, replace) }
                        when {
                            summary == null -> context.showLongToast(R.string.typebetter__import_failed_now)
                            // What the replace really did, not what the preview expected.
                            replace && summary.wordsNotAdded == 0 -> context.showLongToast(
                                R.string.typebetter__weekly_replace_done,
                                "words_added" to summary.words,
                                "fixes_added" to summary.fixes,
                                "words_removed" to summary.wordsRemoved,
                                "fixes_removed" to summary.fixesRemoved,
                            )
                            else -> context.showImportDone(summary)
                        }
                    }
                },
            )
        }

        pendingDelete?.let { (label, delete) ->
            JetPrefAlertDialog(
                title = stringRes(R.string.typebetter__delete_confirm_title),
                confirmLabel = stringRes(R.string.action__delete),
                dismissLabel = stringRes(R.string.action__cancel),
                onConfirm = {
                    pendingDelete = null
                    delete()
                },
                onDismiss = { pendingDelete = null },
            ) {
                Column {
                    Text(label)
                    HintText(stringRes(R.string.typebetter__delete_confirm_hint))
                }
            }
        }

        importPreview?.let { preview ->
            ImportDialog(
                preview = preview,
                onDismiss = { importPreview = null },
                onConfirm = {
                    importPreview = null
                    scope.launch {
                        val summary = withContext(Dispatchers.IO) { PersonalWords.applyImport(preview) }
                        if (summary == null) {
                            context.showLongToast(R.string.typebetter__import_failed_now)
                        } else {
                            context.showImportDone(summary)
                        }
                    }
                },
            )
        }

        if (learning) {
            LearnDialog(
                context = context,
                onDismiss = { learning = false },
                onAdd = { chosen ->
                    learning = false
                    scope.launch {
                        val added = withContext(Dispatchers.IO) { PersonalWords.addWords(chosen) }
                        context.showLongToast(R.string.typebetter__learn_done, "count" to added.size)
                    }
                },
            )
        }
    }
}

@Composable
internal fun FixDialog(
    fix: Fix,
    existing: (String) -> Fix?,
    onDismiss: () -> Unit,
    onSave: (Fix) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var typed by rememberSaveable { mutableStateOf(fix.typed) }
    var meant by rememberSaveable { mutableStateOf(fix.meant) }
    var auto by rememberSaveable { mutableStateOf(fix.mode == FixMode.AUTO) }
    // The same check the rules apply on save, so Save is never offered for a fix that would be refused.
    val valid = isUsableFix(typed, meant)

    JetPrefAlertDialog(
        scrollModifier = florisDialogScroll(),
        title = stringRes(R.string.typebetter__fix_dialog_title),
        confirmLabel = stringRes(R.string.action__save),
        dismissLabel = stringRes(R.string.action__cancel),
        neutralLabel = if (onDelete != null) stringRes(R.string.action__delete) else null,
        onConfirm = {
            if (valid) {
                onSave(
                    fix.copy(
                        typed = typed.trim(),
                        meant = meant.trim(),
                        mode = if (auto) FixMode.AUTO else FixMode.SUGGEST,
                        // Edited by hand, so it is the user's own now (switching the starter pack off keeps it).
                        source = Source.USER,
                    ),
                )
            }
        },
        onDismiss = onDismiss,
        onNeutral = { onDelete?.invoke() },
    ) {
        Column {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringRes(R.string.typebetter__fix_typed)) },
                placeholder = { Text("silos") },
                keyboardOptions = VerbatimKeyboardOptions,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = meant,
                onValueChange = { meant = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringRes(R.string.typebetter__fix_meant)) },
                placeholder = { Text("Xylos") },
                keyboardOptions = VerbatimKeyboardOptions,
            )
            Spacer(Modifier.height(4.dp))
            SwitchRow(
                title = stringRes(R.string.typebetter__fix_auto_title),
                summary = stringRes(R.string.typebetter__fix_auto_summary),
                checked = auto,
                onCheckedChange = { auto = it },
            )
            if (!valid && (typed.isNotEmpty() || meant.isNotEmpty())) {
                HintText(stringRes(R.string.typebetter__fix_invalid))
            }
            val replaced = typed.takeIf { it.isNotBlank() }?.let(existing)
            if (replaced != null) {
                HintText(stringRes(R.string.typebetter__fix_replaces, "fix" to "${replaced.typed}  →  ${replaced.meant}"))
            }
        }
    }
}

@Composable
private fun NeverChangeDialog(
    entry: NeverChange,
    onDismiss: () -> Unit,
    removes: (typed: String, blocked: String) -> Fix?,
    onSave: (NeverChange) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var typed by rememberSaveable { mutableStateOf(entry.typed) }
    var blocked by rememberSaveable { mutableStateOf(entry.blocked) }
    // The same word twice is not a change the keyboard could make: saving it did nothing (audit A4-18). The
    // same word with other capitals is one (`david` → David), and the keyboard saves such entries itself.
    val valid = typed.isNotBlank() && blocked.isNotBlank() && typed.trim() != blocked.trim()

    JetPrefAlertDialog(
        scrollModifier = florisDialogScroll(),
        title = stringRes(R.string.typebetter__never_dialog_title),
        confirmLabel = stringRes(R.string.action__save),
        dismissLabel = stringRes(R.string.action__cancel),
        neutralLabel = if (onDelete != null) stringRes(R.string.action__delete) else null,
        onConfirm = {
            if (valid) {
                onSave(
                    entry.copy(
                        typed = typed.trim(),
                        blocked = blocked.trim(),
                        // Edited by hand, so it is the user's own now (switching the starter pack off keeps it).
                        source = Source.USER,
                    ),
                )
            }
        },
        onDismiss = onDismiss,
        onNeutral = { onDelete?.invoke() },
    ) {
        Column {
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringRes(R.string.typebetter__never_typed)) },
                placeholder = { Text("its") },
                keyboardOptions = VerbatimKeyboardOptions,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = blocked,
                onValueChange = { blocked = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringRes(R.string.typebetter__never_blocked)) },
                placeholder = { Text("it's") },
                keyboardOptions = VerbatimKeyboardOptions,
            )
            HintText(stringRes(R.string.typebetter__never_hint))
            if (!valid && (typed.isNotEmpty() || blocked.isNotEmpty())) {
                HintText(stringRes(R.string.typebetter__fix_invalid))
            }
            val removed = if (valid) removes(typed, blocked) else null
            if (removed != null) {
                HintText(stringRes(R.string.typebetter__never_removes_fix, "fix" to "${removed.typed}  →  ${removed.meant}"))
            }
        }
    }
}

@Composable
private fun WordDialog(
    word: String,
    isTaken: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var text by rememberSaveable { mutableStateOf(word) }
    val taken = text.isNotBlank() && isTaken(text.trim())
    val wellFormed = PersonalWords.isValidWord(text.trim())
    val valid = wellFormed && !taken

    JetPrefAlertDialog(
        scrollModifier = florisDialogScroll(),
        title = stringRes(if (word.isBlank()) R.string.typebetter__word_add else R.string.typebetter__word_dialog_title),
        confirmLabel = stringRes(R.string.action__save),
        dismissLabel = stringRes(R.string.action__cancel),
        neutralLabel = if (onDelete != null) stringRes(R.string.action__delete) else null,
        onConfirm = { if (valid) onSave(text.trim()) },
        onDismiss = onDismiss,
        onNeutral = { onDelete?.invoke() },
    ) {
        Column {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringRes(R.string.typebetter__word_field)) },
                placeholder = { Text("Kasmyra") },
            )
            HintText(
                stringRes(
                    when {
                        taken -> R.string.typebetter__word_taken
                        text.isNotEmpty() && !wellFormed -> R.string.typebetter__word_invalid
                        else -> R.string.typebetter__word_hint
                    },
                ),
            )
        }
    }
}

/**
 * Learn from text: paste (or take from the clipboard) a conversation, see the words the keyboard does
 * not know, tick the ones to keep.
 */
@Composable
private fun LearnDialog(
    context: Context,
    onDismiss: () -> Unit,
    onAdd: (List<String>) -> Unit,
) {
    // The clipboard is read only when asked (it may hold a password), and nothing is ticked until chosen.
    var text by rememberSaveable { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<WordHarvester.Candidate>?>(null) }
    val chosen = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    var finding by remember { mutableStateOf(false) }
    var askedWithoutText by rememberSaveable { mutableStateOf(false) }

    fun findWords() {
        val input = text
        finding = true
        scope.launch {
            val found = withContext(Dispatchers.Default) {
                val nlp by context.nlpManager()
                val subtypeManager by context.subtypeManager()
                val subtypes = (listOf(subtypeManager.activeSubtype) + subtypeManager.subtypes).distinct()
                val mine = PersonalWords.myWords().map { keyOf(it) }.toHashSet()
                WordHarvester.harvest(input, isKnown = { word ->
                    keyOf(word) in mine || runCatching {
                        subtypes.any { subtype ->
                            nlp.getFrequencyForWord(subtype, word) > 0.0 ||
                                nlp.getFrequencyForWord(subtype, word.lowercase()) > 0.0
                        }
                    }.getOrDefault(false)
                })
            }
            chosen.clear()
            candidates = found
            finding = false
        }
    }

    val list = candidates
    JetPrefAlertDialog(
        modifier = Modifier.fillMaxWidth(0.96f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        scrollModifier = florisDialogScroll(),
        title = stringRes(R.string.typebetter__learn_title),
        confirmLabel = when {
            list == null -> stringRes(R.string.typebetter__learn_find)
            chosen.isEmpty() -> stringRes(R.string.typebetter__learn_close)
            else -> stringRes(R.string.typebetter__learn_add, "count" to chosen.size)
        },
        dismissLabel = stringRes(R.string.action__cancel),
        onConfirm = {
            if (list == null) {
                if (finding) return@JetPrefAlertDialog
                if (text.isNotBlank()) findWords() else askedWithoutText = true
            } else if (chosen.isNotEmpty()) {
                onAdd(chosen.toList())
            } else {
                onDismiss()
            }
        },
        onDismiss = onDismiss,
    ) {
        Column {
            if (list == null) {
                HintText(stringRes(R.string.typebetter__learn_paste_hint))
                TextButton(onClick = { text = readClipboard(context) }) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null)
                    Text(stringRes(R.string.typebetter__learn_paste), modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    minLines = 4,
                    maxLines = 10,
                    label = { Text(stringRes(R.string.typebetter__learn_field)) },
                )
                when {
                    finding -> HintText(stringRes(R.string.typebetter__learn_finding))
                    askedWithoutText && text.isBlank() -> HintText(stringRes(R.string.typebetter__learn_need_text))
                }
            } else if (list.isEmpty()) {
                Text(stringRes(R.string.typebetter__learn_none))
            } else {
                HintText(stringRes(R.string.typebetter__learn_pick_hint))
                val allTicked = chosen.size == list.size
                TextButton(onClick = {
                    chosen.clear()
                    if (!allTicked) chosen.addAll(list.map { it.word })
                }) {
                    Text(stringRes(if (allTicked) R.string.typebetter__learn_untick_all else R.string.typebetter__learn_tick_all))
                }
                list.forEach { candidate ->
                    val checked = candidate.word in chosen
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (checked) chosen.remove(candidate.word) else chosen.add(candidate.word) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on -> if (on) chosen.add(candidate.word) else chosen.remove(candidate.word) },
                        )
                        Text(
                            text = if (candidate.count > 1) "${candidate.word}  ×${candidate.count}" else candidate.word,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** What a backup file would add, shown before anything changes; automatic fixes are listed one by one. */
@Composable
private fun ImportDialog(
    preview: PersonalWords.ImportPreview,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val nothingNew = preview.words == 0 && preview.fixes == 0 && preview.blocks == 0 && preview.spots == 0 && preview.ruleModes == 0 &&
        preview.removedStarter.isEmpty()
    JetPrefAlertDialog(
        scrollModifier = florisDialogScroll(),
        title = stringRes(R.string.typebetter__import),
        confirmLabel = stringRes(if (nothingNew) R.string.typebetter__learn_close else R.string.typebetter__import_confirm),
        dismissLabel = stringRes(R.string.action__cancel),
        onConfirm = { if (nothingNew) onDismiss() else onConfirm() },
        onDismiss = onDismiss,
    ) {
        Column {
            if (nothingNew) {
                Text(stringRes(R.string.typebetter__import_nothing_new))
            } else {
                Text(
                    stringRes(
                        R.string.typebetter__import_preview,
                        "words" to preview.words,
                        "fixes" to preview.fixes,
                        "blocks" to preview.blocks,
                    ),
                )
                if (preview.spots > 0) {
                    HintText(stringRes(R.string.typebetter__import_spots, "count" to preview.spots))
                }
                if (preview.ruleModes > 0) {
                    HintText(stringRes(R.string.typebetter__import_rule_modes, "count" to preview.ruleModes))
                }
                if (preview.autoFixes.isNotEmpty()) {
                    HintText(stringRes(R.string.typebetter__import_auto_hint))
                    preview.autoFixes.take(MAX_PREVIEW_FIXES).forEach { fix ->
                        Text("${fix.typed}  →  ${fix.meant}", modifier = Modifier.padding(top = 4.dp))
                    }
                    if (preview.autoFixes.size > MAX_PREVIEW_FIXES) {
                        HintText(stringRes(R.string.typebetter__import_more, "count" to preview.autoFixes.size - MAX_PREVIEW_FIXES))
                    }
                }
                if (preview.removedStarter.isNotEmpty()) {
                    HintText(stringRes(R.string.typebetter__import_starter_removed))
                    preview.removedStarter.take(MAX_PREVIEW_FIXES).forEach { fix ->
                        Text("${fix.typed}  →  ${fix.meant}", modifier = Modifier.padding(top = 4.dp))
                    }
                }
                HintText(stringRes(R.string.typebetter__import_adds_only))
            }
        }
    }
}

private const val MAX_PREVIEW_FIXES = 30

/**
 * What a weekly copy would change, before anything does: "Add back" only adds what is missing; "Replace"
 * makes the lists exactly the copy's, after keeping the current ones as a copy of their own.
 */
@Composable
private fun WeeklyRestoreDialog(
    preview: PersonalWords.WeeklyPreview,
    onDismiss: () -> Unit,
    onRestore: (replace: Boolean) -> Unit,
) {
    val add = preview.add
    val replace = preview.replace
    val nothingMissing = add.wordsAdded == 0 && add.correctionsAdded == 0
    val canReplace = replace != null && !replace.isEmpty
    JetPrefAlertDialog(
        scrollModifier = florisDialogScroll(),
        title = stringRes(R.string.typebetter__weekly_preview_title),
        confirmLabel = stringRes(if (nothingMissing) R.string.typebetter__learn_close else R.string.typebetter__weekly_add),
        onConfirm = { if (nothingMissing) onDismiss() else onRestore(false) },
        neutralLabel = if (canReplace) stringRes(R.string.typebetter__weekly_replace) else null,
        onNeutral = { onRestore(true) },
        dismissLabel = stringRes(R.string.action__cancel),
        onDismiss = onDismiss,
    ) {
        Column {
            if (nothingMissing) {
                Text(stringRes(R.string.typebetter__weekly_nothing_missing))
            } else {
                Text(
                    stringRes(
                        R.string.typebetter__weekly_add_summary,
                        "words" to add.wordsAdded,
                        "fixes" to add.correctionsAdded,
                    ),
                )
                if (preview.autoFixes.isNotEmpty()) {
                    HintText(stringRes(R.string.typebetter__import_auto_hint))
                    preview.autoFixes.take(MAX_PREVIEW_FIXES).forEach { fix ->
                        Text("${fix.typed}  →  ${fix.meant}", modifier = Modifier.padding(top = 4.dp))
                    }
                    if (preview.autoFixes.size > MAX_PREVIEW_FIXES) {
                        HintText(stringRes(R.string.typebetter__import_more, "count" to preview.autoFixes.size - MAX_PREVIEW_FIXES))
                    }
                }
            }
            when {
                replace == null -> HintText(stringRes(R.string.typebetter__weekly_replace_unavailable))
                replace.isEmpty -> HintText(stringRes(R.string.typebetter__weekly_same))
                // A copy without the full word list: Replace changes the corrections and removes no word.
                !preview.hasWordList -> HintText(
                    stringRes(
                        R.string.typebetter__weekly_replace_summary_no_words,
                        "words_added" to replace.wordsAdded,
                        "fixes_added" to replace.correctionsAdded,
                        "fixes_removed" to replace.correctionsRemoved,
                    ),
                )
                else -> HintText(
                    stringRes(
                        R.string.typebetter__weekly_replace_summary,
                        "words_added" to replace.wordsAdded,
                        "fixes_added" to replace.correctionsAdded,
                        "words_removed" to replace.wordsRemoved,
                        "fixes_removed" to replace.correctionsRemoved,
                    ),
                )
            }
        }
    }
}

/** The weekly copies (and the copies kept before a restore), newest first; picking one shows what it would change. */
@Composable
private fun WeeklyDialog(
    onDismiss: () -> Unit,
    onPick: (PersonalWords.WeeklyCopy) -> Unit,
) {
    var copies by remember { mutableStateOf<List<PersonalWords.WeeklyCopy>?>(null) }
    LaunchedEffect(Unit) { copies = withContext(Dispatchers.IO) { PersonalWords.weeklyCopies() } }
    val formatter = remember { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM) }

    JetPrefAlertDialog(
        scrollModifier = florisDialogScroll(),
        title = stringRes(R.string.typebetter__weekly_title),
        dismissLabel = stringRes(R.string.action__cancel),
        onDismiss = onDismiss,
    ) {
        Column {
            HintText(stringRes(R.string.typebetter__weekly_hint))
            val list = copies
            when {
                list == null -> Unit
                list.isEmpty() -> Text(stringRes(R.string.typebetter__weekly_none), modifier = Modifier.padding(top = 8.dp))
                else -> list.forEach { copy ->
                    Text(
                        text = stringRes(
                            if (copy.beforeRestore) R.string.typebetter__weekly_before_item else R.string.typebetter__weekly_item,
                            "date" to formatter.format(java.util.Date(copy.savedAt)),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(copy) }
                            .padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun HintText(text: String) {
    Text(
        modifier = Modifier.padding(top = 8.dp),
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The result of a restore; words that could not be added are named, with what to do about it. */
private suspend fun Context.showImportDone(summary: PersonalWords.ImportSummary) {
    if (summary.wordsNotAdded > 0) {
        showLongToast(
            R.string.typebetter__import_done_words_missing,
            "words" to summary.words,
            "fixes" to summary.fixes + summary.blocks,
            "missing" to summary.wordsNotAdded,
        )
    } else {
        showLongToast(
            R.string.typebetter__import_done,
            "words" to summary.words,
            "fixes" to summary.fixes + summary.blocks,
        )
    }
}

private fun readClipboard(context: Context): String = runCatching {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}.getOrNull().orEmpty().take(MAX_LEARN_TEXT)

private const val MAX_LEARN_TEXT = 200_000
