/*
 * Copyright (C) 2021-2025 The FlorisBoard Contributors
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

package dev.patrickgold.florisboard.ime.keyboard

import com.typebetter.keyboard.PersonalWords
import android.content.Context
import android.icu.lang.UCharacter
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.appContext
import dev.patrickgold.florisboard.clipboardManager
import dev.patrickgold.florisboard.dictate.field.FieldAutoCorrection
import dev.patrickgold.florisboard.dictate.field.FieldText
import dev.patrickgold.florisboard.dictate.snippet.SnippetTriggers
import dev.patrickgold.florisboard.dictate.symbols.CustomSymbolsStore
import dev.patrickgold.florisboard.dictate.translate.TranslateBarController
import dev.patrickgold.florisboard.editorInstance
import dev.patrickgold.florisboard.extensionManager
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.clipboard.provider.ItemType
import dev.patrickgold.florisboard.ime.core.DisplayLanguageNamesIn
import dev.patrickgold.florisboard.ime.core.Subtype
import dev.patrickgold.florisboard.ime.core.SubtypePreset
import dev.patrickgold.florisboard.ime.editor.EditorContent
import dev.patrickgold.florisboard.ime.editor.EditorRange
import dev.patrickgold.florisboard.ime.editor.FlorisEditorInfo
import dev.patrickgold.florisboard.ime.editor.ImeOptions
import dev.patrickgold.florisboard.ime.editor.InputAttributes
import dev.patrickgold.florisboard.ime.editor.OperationUnit
import dev.patrickgold.florisboard.ime.input.CapitalizationBehavior
import dev.patrickgold.florisboard.ime.input.InputEventDispatcher
import dev.patrickgold.florisboard.ime.input.InputKeyEventReceiver
import dev.patrickgold.florisboard.ime.input.InputShiftState
import dev.patrickgold.florisboard.ime.input.RepeatableKeyCodes
import dev.patrickgold.florisboard.ime.nlp.BreakIteratorGroup
import dev.patrickgold.florisboard.ime.nlp.ClipboardSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.NlpManager
import dev.patrickgold.florisboard.ime.nlp.PunctuationRule
import dev.patrickgold.florisboard.ime.nlp.SuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.WordOrigin
import dev.patrickgold.florisboard.ime.nlp.WordSuggestionCandidate
import dev.patrickgold.florisboard.ime.nlp.latin.DictFold
import dev.patrickgold.florisboard.ime.nlp.latin.LatinLanguageProvider
import dev.patrickgold.florisboard.ime.nlp.latin.NextWordCheck
import dev.patrickgold.florisboard.ime.nlp.latin.TouchTrace
import dev.patrickgold.florisboard.ime.nlp.latin.WordLearningGate
import dev.patrickgold.florisboard.ime.nlp.math.MathSuggestionCandidate
import dev.patrickgold.florisboard.ime.popup.PopupMappingComponent
import dev.patrickgold.florisboard.ime.text.composing.Composer
import dev.patrickgold.florisboard.ime.text.gestures.SwipeAction
import dev.patrickgold.florisboard.ime.text.key.KeyCode
import dev.patrickgold.florisboard.ime.text.key.KeyType
import dev.patrickgold.florisboard.ime.text.key.KeyVariation
import dev.patrickgold.florisboard.ime.text.key.UtilityKeyAction
import dev.patrickgold.florisboard.ime.text.keyboard.DevanagariBase
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyboardCache
import dev.patrickgold.florisboard.ime.window.ImeWindowMode
import dev.patrickgold.florisboard.lib.FlorisLocale
import dev.patrickgold.florisboard.lib.devtools.LogTopic
import dev.patrickgold.florisboard.lib.devtools.flogError
import dev.patrickgold.florisboard.lib.ext.ExtensionComponentName
import dev.patrickgold.florisboard.lib.lowercase
import dev.patrickgold.florisboard.lib.titlecase
import dev.patrickgold.florisboard.lib.uppercase
import dev.patrickgold.florisboard.lib.util.InputMethodUtils
import dev.patrickgold.florisboard.glideTypingManager
import dev.patrickgold.florisboard.nlpManager
import dev.patrickgold.florisboard.subtypeManager
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger
import com.typebetter.keyboard.LearningStatsStore
import com.typebetter.personal.LearningStats
import com.typebetter.personal.StripOffer
import com.typebetter.personal.ProperNouns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.florisboard.lib.android.AndroidKeyguardManager
import org.florisboard.lib.android.showLongToast
import org.florisboard.lib.android.showLongToastSync
import org.florisboard.lib.android.showShortToastSync
import org.florisboard.lib.android.systemService
import org.florisboard.lib.kotlin.collectIn
import org.florisboard.lib.kotlin.collectLatestIn

/** How much of an expanded snippet must still stand before the cursor for the backspace undo (issue #283). */
private const val TAIL_MATCH_LENGTH = 120

/** How much text [KeyboardManager.lookBackAtWordBefore] reads: three words and their spaces, with room. */
private const val LOOK_BACK_CHARS = 96

/** How far back in a dictation (characters to its end) a fixed word may be and still get the ↶ chip. */
private const val MAX_DICTATION_UNDO_TAIL = 400

/**
 * The marks that end a name the way Space does (`thanks david!` → David!, [KeyboardManager.applyStandaloneCapitalization]).
 * Not the full stop: `london.gov.uk` and other addresses are typed through it.
 */
private val NAME_ENDING_MARKS = setOf(",", "!", "?", ";", ":")

/** The marks that end a sentence: the word before the last one is then judged again, as at Space. */
private val SENTENCE_ENDING_MARKS = setOf(".", "?", "!")

/**
 * Whether a keystroke belongs to an open in-keyboard search rather than to the app's text field.
 *
 * Stated as what a search *takes*, not as the one thing it refuses. The rule used to name the single
 * type it accepted — `CHARACTER` — and hand everything else to the editor, which is how every digit
 * typed into the emoji, GIF or sticker search ended up in the message being written instead of in the
 * search box: the number row declares its keys as `"type": "numeric"` in the layout files, so they
 * were never characters (issue #317).
 *
 * Text-producing types only. A shift, a backspace or a layout switch has work of its own to do and
 * must reach the keyboard, and an empty string is a key that writes nothing at all.
 */
internal fun keyProducesSearchText(type: KeyType, text: String): Boolean =
    (type == KeyType.CHARACTER || type == KeyType.NUMERIC) && text.isNotEmpty()

class KeyboardManager(context: Context) : InputKeyEventReceiver {
    private val prefs by FlorisPreferenceStore
    private val appContext by context.appContext()
    private val clipboardManager by context.clipboardManager()
    private val editorInstance by context.editorInstance()
    private val extensionManager by context.extensionManager()
    private val nlpManager by context.nlpManager()
    private val subtypeManager by context.subtypeManager()
    /** Not delegated: a key must not create the glide machinery just to learn there is no glide pending. */
    private val glideTypingManager = context.glideTypingManager()

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    val layoutManager = LayoutManager(context)
    private val keyboardCache = TextKeyboardCache()

    val resources = KeyboardManagerResources()
    val activeState = ObservableKeyboardState.new()
    var smartbarVisibleDynamicActionsCount by mutableIntStateOf(0)
    /**
     * How many top-bar buttons the Smartbar last had room for, before the user's own limit. The Keys &
     * buttons screen reads it to say how many fit; 0 until the keyboard has been shown once.
     */
    var smartbarFittingDynamicActionsCount by mutableIntStateOf(0)
    private var lastToastReference = WeakReference<Toast>(null)

    /**
     * Holds the live query of the in-keyboard emoji search (issue #110), or `null` when no search is
     * active. While non-null, the search panel sits above the Smartbar (see [TextInputLayout]) and the
     * user's own keyboard layout is used to type the query — character/space/delete keystrokes are
     * intercepted in [onInputKeyUp] and folded into this query instead of being committed to the editor.
     */
    val emojiSearchQuery = MutableStateFlow<String?>(null)

    // GIF search (KLIPY). [gifSearchQuery] is non-null while the user is TYPING a query (keyboard shown,
    // keystrokes folded into it instead of the editor; a search bar shows above the keyboard). Pressing
    // Enter submits: [gifSearchQuery] clears and [gifSearchSubmit] holds the committed query, which makes
    // the full-panel GifPanel show a large results grid. [gifSearchSubmit] null = the panel's home view.
    val gifSearchQuery = MutableStateFlow<String?>(null)
    val gifSearchSubmit = MutableStateFlow<String?>(null)

    /**
     * The Devanagari consonant sitting directly in front of the cursor, or [DevanagariBase.NONE] (#315).
     *
     * A [MutableStateFlow] drops equal values, and [DevanagariBase.of] is a single character test, so for
     * every non-Indic language this never changes and costs no extra key recomputation per keystroke.
     */
    private val pendingDevanagariBase = MutableStateFlow(DevanagariBase.NONE)

    /**
     * The live query of the sticker search (issue #317), or `null` when no search is running.
     *
     * Shaped like the emoji search rather than the GIF one, because the difference between them is
     * where the answer comes from: KLIPY has to be asked, so a query is submitted; sticker names are
     * already in memory, so the results can narrow on every keystroke and there is nothing to submit.
     */
    val stickerSearchQuery = MutableStateFlow<String?>(null)

    /**
     * The live query of the clipboard search (issue #333), or `null` when no search is running.
     *
     * Same shape as the sticker one, and for the same reason: the clips are already in memory, so the
     * list narrows on every keystroke and there is nothing to submit. The clipboard panel replaces the
     * keyboard, which is why searching it has to look like this at all — the query needs keys to type
     * it with, so the search sits above the Smartbar and hands the layout below back to the user.
     */
    val clipboardSearchQuery = MutableStateFlow<String?>(null)

    /**
     * What is typed into the translate bar (issue #424), or `null` while the bar is closed. Filled from
     * the keys like the searches above, but its result is not a list to pick from: [translateBar] keeps
     * the translation of it standing in the app's text field.
     */
    val translateQuery = MutableStateFlow<String?>(null)

    /** Where in [translateQuery] the next character lands; the bar's field has a real cursor. */
    val fieldCursor = MutableStateFlow(0)

    /**
     * Whether the translate bar's field has the keys. A tap into the app's own field takes them back
     * without closing the bar, as in Gboard; a tap on the bar's field returns them. While it is false the
     * keyboard types into the app as if the bar were not there.
     */
    val translateFocused = MutableStateFlow(true)

    /**
     * A marked stretch of the translate bar's text, or `null`. Made by swiping over Backspace, like the
     * app's own field: released, the delete swipe removes it; a key typed over it replaces it.
     */
    val fieldSelection = MutableStateFlow<IntRange?>(null)
    val translateBar by lazy {
        TranslateBarController(appContext, translateQuery, fieldCursor, translateFocused, fieldSelection)
    }

    /** Whether keystrokes currently belong to the translate bar. */
    val translateTakesKeys: Boolean
        get() = translateQuery.value != null && translateFocused.value

    /** Whether keystrokes currently belong to one of the keyboard's own fields (issue #424). */
    val fieldTakesKeys: Boolean
        get() = activeInternalField() != null

    /** The keyboard's own fields (issue #424): the ones the keys can type into instead of the app. */
    enum class InternalField { TRANSLATE, EMOJI_SEARCH, GIF_SEARCH, STICKER_SEARCH, CLIPBOARD_SEARCH }

    /** The field that has the keys right now, or `null` when they go to the app. */
    fun activeInternalField(): InternalField? = when {
        translateTakesKeys -> InternalField.TRANSLATE
        emojiSearchQuery.value != null -> InternalField.EMOJI_SEARCH
        gifSearchQuery.value != null -> InternalField.GIF_SEARCH
        stickerSearchQuery.value != null -> InternalField.STICKER_SEARCH
        clipboardSearchQuery.value != null -> InternalField.CLIPBOARD_SEARCH
        else -> null
    }

    private fun queryOf(field: InternalField): MutableStateFlow<String?> = when (field) {
        InternalField.TRANSLATE -> translateQuery
        InternalField.EMOJI_SEARCH -> emojiSearchQuery
        InternalField.GIF_SEARCH -> gifSearchQuery
        InternalField.STICKER_SEARCH -> stickerSearchQuery
        InternalField.CLIPBOARD_SEARCH -> clipboardSearchQuery
    }

    /**
     * The field's text with its cursor and marked stretch. The cursor and the stretch are shared by all
     * five fields ([fieldCursor], [fieldSelection]): only one is ever open, and opening one resets both.
     */
    fun fieldText(field: InternalField): FieldText? {
        val text = queryOf(field).value ?: return null
        val selection = fieldSelection.value?.takeIf { it.first in 0..text.length && it.last in it.first..text.length }
        return FieldText(text, fieldCursor.value.coerceIn(0, text.length), selection)
    }

    fun setFieldText(field: InternalField, value: FieldText) {
        fieldSelection.value = value.selection
        queryOf(field).value = value.text
        fieldCursor.value = value.cursor
    }

    /** A tap on a field's text: the cursor goes where the finger was. */
    fun placeFieldCursor(offset: Int) {
        val field = activeInternalField() ?: return
        val current = fieldText(field) ?: return
        fieldAutoCorrection = null
        setFieldText(field, FieldText(current.text, offset.coerceIn(0, current.text.length)))
        reevaluateInputShiftState()
    }

    /** A field opening with nothing typed yet: empty, the cursor at its start, the shift of a new field. */
    private fun startField(query: MutableStateFlow<String?>) {
        fieldSelection.value = null
        fieldCursor.value = 0
        fieldAutoCorrection = null
        query.value = ""
        reevaluateInputShiftState()
    }

    /**
     * What the strip's current field candidates were computed for — a correction on Space may only use
     * them while the field still reads exactly that, since they arrive a moment after the keystroke.
     */
    @Volatile private var fieldCandidatesFor: FieldText? = null

    /** A glide's alternatives stand in the strip until the field changes again (issue #127, in a field). */
    @Volatile private var heldFieldText: FieldText? = null

    /** The translate bar's last autocorrection, which the very next Backspace takes back. */
    private var fieldAutoCorrection: FieldAutoCorrection? = null

    /** Every open field closed — before a panel takes the keyboard, a new app field, or a hidden window. */
    fun closeInternalFields(finishTranslate: Boolean = true) {
        closeTranslate(finishTranslate)
        closeEmojiSearch(returnToMedia = false)
        closeGifSearch(returnToPanel = false)
        closeStickerSearch(returnToPanel = false)
        closeClipboardSearch(returnToPanel = false)
    }

    /**
     * Suggestions for the field that has the keys (issue #424), computed from its own text the way the
     * app's are from the app's, and shown in the strip in their place. The app's go on being computed
     * underneath and come back the moment no field has the keys.
     */
    private suspend fun updateFieldSuggestions(state: Pair<InternalField, FieldText>?) {
        if (state == null) {
            fieldCandidatesFor = null
            heldFieldText = null
            if (nlpManager.isFieldMode) {
                nlpManager.showFieldCandidates(null)
                resetSuggestions(editorInstance.activeContent)
            }
            return
        }
        val field = state.second
        if (field == heldFieldText) return
        heldFieldText = null
        if (field.selection != null) {
            fieldCandidatesFor = field
            nlpManager.showFieldCandidates(emptyList())
            return
        }
        val composing = nlpManager.determineLocalComposing(field.text.substring(0, field.cursor), BreakIteratorGroup(), field.cursor)
        val content = EditorContent(
            text = field.text,
            offset = 0,
            localSelection = EditorRange(field.cursor, field.cursor),
            localComposing = composing,
            localCurrentWord = composing,
        )
        val candidates = nlpManager.suggestionsFor(subtypeManager.activeSubtype, content)
        fieldCandidatesFor = field
        // The copied text is offered in the translate bar (issue #433), by the app field's own rule: copy,
        // open the bar, paste is how translating something starts. Not in the searches, whose results
        // are already on screen — and the clipboard search lists the clip itself.
        val clipSpot = if (state.first == InternalField.TRANSLATE) {
            NlpManager.FieldClipSpot(isBlank = field.text.isBlank(), isAtWordBoundary = content.currentWordText.isEmpty())
        } else {
            null
        }
        nlpManager.showFieldCandidates(candidates, clipSpot)
    }

    /** A candidate tapped while a field has the keys: it goes into that field, never into the app. */
    private fun commitIntoField(field: InternalField, candidate: SuggestionCandidate) {
        val current = fieldText(field) ?: return
        fieldAutoCorrection = null
        val next = if (candidate is ClipboardSuggestionCandidate) {
            // The clip offered in the translate bar (issue #433): written at the cursor like a paste, and
            // retired the way the app's chip is once taken — before the strip is rebuilt for the new text.
            runBlocking { candidate.sourceProvider?.notifySuggestionAccepted(subtypeManager.activeSubtype, candidate) }
            current.insert(textForField(field, candidate.clipboardItem.stringRepresentation()))
        } else {
            current.replaceWord(candidate.text.toString())
        }
        setFieldText(field, next)
        reevaluateInputShiftState()
    }

    /**
     * The copied text written into the field that has the keys (issue #433) — by the Paste key or action,
     * or the field's own long-press menu. Paste used to fall through to the app while a field had the
     * keys: into the text the translate bar keeps its translation in, which took the field away from the
     * bar, and with no other way in there was no getting a copied text into the bar at all.
     */
    fun pasteIntoField() {
        val field = activeInternalField() ?: return
        val text = pastableText() ?: return
        val current = fieldText(field) ?: return
        fieldAutoCorrection = null
        setFieldText(field, current.insert(textForField(field, text)))
        reevaluateInputShiftState()
    }

    /** Whether there is a copied text for [pasteIntoField] to write. */
    fun canPasteIntoField(): Boolean = pastableText() != null

    /** The clip as text, if it is text and may be pasted — not on a locked device, like the Paste action. */
    private fun pastableText(): String? {
        val keyguard = appContext.systemService(AndroidKeyguardManager::class)
        if (keyguard.isDeviceLocked || keyguard.isKeyguardLocked) return null
        val clip = clipboardManager.primaryClip?.takeIf { it.type == ItemType.TEXT } ?: return null
        return clip.stringRepresentation().takeIf { it.isNotBlank() }
    }

    /**
     * [text] as [field] can hold it: line breaks only in the translate bar, and only where the app's field
     * takes them ([translateKeepsLineBreaks]). Everywhere else a break becomes a space, as a one-line text
     * field does with a pasted paragraph.
     */
    private fun textForField(field: InternalField, text: String): String =
        if (field == InternalField.TRANSLATE && translateKeepsLineBreaks()) {
            text.replace("\r\n", "\n")
        } else {
            text.replace(Regex("""\s*\R\s*"""), " ")
        }

    /**
     * Whether Enter in the translate bar breaks the line in the bar's own text (issue #433) rather than
     * finishing the translation and doing the app's Enter.
     *
     * Where the app's Enter would itself only break the line — a multi-line field without an Enter action,
     * as a chat's message field usually is — the break is part of what is being written. It goes into the
     * bar and is translated with it, and every line stays open to editing until the message is sent.
     * Where Enter is an action (send, search, go), finishing and running it is the only way the bar can do
     * that, so it stays [TranslateBarController.submit]; Shift+Enter still breaks the line there, as
     * [performTranslateEnter] lets it do in the app.
     */
    private fun translateKeepsLineBreaks(): Boolean {
        val info = editorInstance.activeInfo
        if (!info.inputAttributes.flagTextMultiLine) return false
        if (info.imeOptions.flagNoEnterAction) return true
        return when (info.imeOptions.action) {
            ImeOptions.Action.DONE,
            ImeOptions.Action.GO,
            ImeOptions.Action.NEXT,
            ImeOptions.Action.PREVIOUS,
            ImeOptions.Action.SEARCH,
            ImeOptions.Action.SEND -> inputEventDispatcher.isPressed(KeyCode.SHIFT)
            else -> true
        }
    }

    /**
     * Space in the translate bar applies the provider's autocorrection to the word just typed, as Space
     * does in the app — and only there: the searches match emoji names, file names and clip text
     * literally, where a "correction" would search for something else.
     */
    private fun autoCorrectTranslateWord(): Boolean {
        val field = fieldText(InternalField.TRANSLATE) ?: return false
        if (field.selection != null || field != fieldCandidatesFor) return false
        val candidate = nlpManager.activeCandidates.firstOrNull { it.isEligibleForAutoCommit } ?: return false
        val range = field.wordRange()
        if (range.first == range.last || field.cursor != range.last) return false
        val word = field.text.substring(range.first, range.last)
        val corrected = candidate.text.toString()
        if (corrected == word) return false
        setFieldText(InternalField.TRANSLATE, field.replaceWord(corrected))
        fieldAutoCorrection = FieldAutoCorrection(range.first, word, corrected)
        return true
    }

    private val activeEvaluatorGuard = Mutex(locked = false)
    private var activeEvaluatorVersion = AtomicInteger(0)
    val activeEvaluator: StateFlow<ComputingEvaluator>
        field = MutableStateFlow<ComputingEvaluator>(DefaultComputingEvaluator)
    val activeSmartbarEvaluator: StateFlow<ComputingEvaluator>
        field = MutableStateFlow<ComputingEvaluator>(DefaultComputingEvaluator)
    val lastCharactersEvaluator: StateFlow<ComputingEvaluator>
        field = MutableStateFlow<ComputingEvaluator>(DefaultComputingEvaluator)

    val inputEventDispatcher = InputEventDispatcher.new(
        repeatableKeyCodes = RepeatableKeyCodes.toIntArray(),
    ).also { it.keyEventReceiver = this }

    init {
        scope.launch(Dispatchers.Main.immediate) {
            resources.anyChangedVersion.collectIn(scope) {
                updateActiveEvaluators {
                    keyboardCache.clear()
                }
            }
            prefs.keyboard.numberRow.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators {
                    keyboardCache.clear(KeyboardMode.CHARACTERS)
                }
            }
            // The user's own symbol pages (issue #342) also give the letters their long-press symbols,
            // so a change to them leaves every cached keyboard stale, not only the two symbol pages.
            scope.launch {
                combine(prefs.keyboard.customSymbolsEnabled.asFlow(), CustomSymbolsStore.symbols) { _, _ -> }
                    .collectLatest {
                        updateActiveEvaluators {
                            keyboardCache.clear()
                        }
                    }
            }
            // Splitting the keyboard is the one window mode that reaches into the arrangement itself: it
            // needs a second space bar so that each half has one (issue #362), so the keyboard on screen
            // has to be rebuilt when it is toggled. The window config is a pref, so the toggle arrives
            // here like any other pref change — guarded, because that same pref also carries every resize
            // drag and one-handed nudge, which change no key at all. The two arrangements live side by
            // side in the cache, so nothing has to be thrown away here.
            prefs.keyboard.windowConfig.asFlow().collectLatestIn(scope) {
                val isSplit = isSplitLayoutActive()
                if (isSplit != lastSplitLayoutState) {
                    lastSplitLayoutState = isSplit
                    updateActiveEvaluators()
                }
            }
            prefs.keyboard.hintedNumberRowEnabled.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.keyboard.hintedSymbolsEnabled.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.keyboard.utilityKeyEnabled.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.keyboard.utilityKeyAction.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            // The user's own bottom row (Keys & buttons) changes the keys themselves, so the cached letter
            // keyboards are rebuilt, like the digit row above.
            prefs.keyboard.bottomRowKeys.asFlow().collectLatestIn(scope) {
                updateActiveEvaluators {
                    keyboardCache.clear(KeyboardMode.CHARACTERS)
                }
            }
            activeState.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            subtypeManager.subtypesFlow.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            subtypeManager.activeSubtypeFlow.collectLatestIn(scope) {
                reevaluateInputShiftState()
                updateActiveEvaluators()
                editorInstance.refreshComposing()
                resetSuggestions(editorInstance.activeContent)
            }
            clipboardManager.primaryClipFlow.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            scope.launch {
                combine(
                    listOf<Flow<Any?>>(
                        translateQuery, fieldCursor, translateFocused, fieldSelection,
                        emojiSearchQuery, gifSearchQuery, stickerSearchQuery, clipboardSearchQuery,
                    ),
                ) {
                    activeInternalField()?.let { field -> fieldText(field)?.let { field to it } }
                }.distinctUntilChanged().collectLatest { state ->
                    updateFieldSuggestions(state)
                }
            }
            editorInstance.activeContentFlow.collectIn(scope) { content ->
                resetSuggestions(content)
                pendingDevanagariBase.value = DevanagariBase.of(content.textBeforeSelection)
            }
            pendingDevanagariBase.collectLatestIn(scope) {
                updateActiveEvaluators()
            }
            prefs.devtools.enabled.asFlow().collectLatestIn(scope) {
                reevaluateDebugFlags()
            }
            prefs.devtools.showDragAndDropHelpers.asFlow().collectLatestIn(scope) {
                reevaluateDebugFlags()
            }
        }
    }

    /**
     * The split state the on-screen keyboard was last built for, so that a window config change that is
     * only a resize or a one-handed nudge does not rebuild every key for nothing.
     */
    private var lastSplitLayoutState: Boolean = false

    /**
     * Whether the keyboard is currently split into two halves (issue #362). Read from the window
     * controller, because the split is a window mode and not a setting of its own; false while there is
     * no keyboard window to ask.
     */
    private fun isSplitLayoutActive(): Boolean {
        val config = FlorisImeService.windowControllerOrNull()?.activeWindowConfig?.value ?: return false
        return config.mode == ImeWindowMode.FIXED && config.fixedMode == ImeWindowMode.Fixed.THUMBS
    }

    fun updateActiveEvaluators(action: () -> Unit = { }) = scope.launch {
        activeEvaluatorGuard.withLock {
            action()
            val editorInfo = editorInstance.activeInfo
            val state = activeState.snapshot()
            val subtype = subtypeManager.activeSubtype
            val mode = state.keyboardMode
            // We need to reset the snapshot input shift state for non-character layouts, because the shift mechanic
            // only makes sense for the character layouts.
            if (mode != KeyboardMode.CHARACTERS) {
                state.inputShiftState = InputShiftState.UNSHIFTED
            }
            val isSplit = isSplitLayoutActive()
            val computedKeyboard = keyboardCache.getOrElseAsync(mode, subtype, isSplit) {
                layoutManager.computeKeyboardAsync(
                    keyboardMode = mode,
                    subtype = subtype,
                    isSplit = isSplit,
                ).await()
            }
            val computingEvaluator = ComputingEvaluatorImpl(
                version = activeEvaluatorVersion.getAndAdd(1),
                keyboard = computedKeyboard,
                editorInfo = editorInfo,
                state = state,
                subtype = subtype,
            )
            for (key in computedKeyboard.keys()) {
                key.compute(computingEvaluator)
                key.computeLabelsAndDrawables(computingEvaluator)
            }
            activeEvaluator.value = computingEvaluator
            activeSmartbarEvaluator.value = computingEvaluator.asSmartbarQuickActionsEvaluator()
            if (computedKeyboard.mode == KeyboardMode.CHARACTERS) {
                lastCharactersEvaluator.value = computingEvaluator
            }
        }
    }

    fun reevaluateInputShiftState() {
        if (activeState.inputShiftState != InputShiftState.CAPS_LOCK && !inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
            // While the translate bar takes the keys, the sentence being typed is the bar's, not the
            // app field's — which ends in the last translation and would capitalise mid-sentence.
            // A field of the keyboard's own (issue #424) capitalises like a fresh app field: its first letter
            // and the first after a sentence end, and nothing else — the searches used to keep the shift
            // on after the first letter and type in capitals.
            val typedInField = activeInternalField()?.let(::fieldText)?.let { it.text.substring(0, it.cursor) }
            val startsSentence = typedInField?.let(TranslateBarController::startsSentence)
                ?: (editorInstance.activeCursorCapsMode != InputAttributes.CapsMode.NONE)
            val shift = prefs.correction.autoCapitalization.get()
                && subtypeManager.activeSubtype.primaryLocale.supportsCapitalization
                && startsSentence
            activeState.inputShiftState = when {
                shift -> InputShiftState.SHIFTED_AUTOMATIC
                else -> InputShiftState.UNSHIFTED
            }
        }
    }

    fun resetSuggestions(content: EditorContent) {
        if (!(activeState.isComposingEnabled || nlpManager.isSuggestionOn())) {
            nlpManager.clearSuggestions()
            return
        }
        nlpManager.suggest(subtypeManager.activeSubtype, content)
    }

    /**
     * @return If the language switch should be shown.
     */
    fun shouldShowLanguageSwitch(): Boolean {
        return subtypeManager.subtypes.size > 1
    }

    fun executeSwipeAction(swipeAction: SwipeAction) {
        val keyData = when (swipeAction) {
            SwipeAction.CYCLE_TO_PREVIOUS_KEYBOARD_MODE -> when (activeState.keyboardMode) {
                KeyboardMode.CHARACTERS -> TextKeyData.VIEW_NUMERIC_ADVANCED
                KeyboardMode.NUMERIC_ADVANCED -> TextKeyData.VIEW_SYMBOLS2
                KeyboardMode.SYMBOLS2 -> TextKeyData.VIEW_SYMBOLS
                else -> TextKeyData.VIEW_CHARACTERS
            }
            SwipeAction.CYCLE_TO_NEXT_KEYBOARD_MODE -> when (activeState.keyboardMode) {
                KeyboardMode.CHARACTERS -> TextKeyData.VIEW_SYMBOLS
                KeyboardMode.SYMBOLS -> TextKeyData.VIEW_SYMBOLS2
                KeyboardMode.SYMBOLS2 -> TextKeyData.VIEW_NUMERIC_ADVANCED
                else -> TextKeyData.VIEW_CHARACTERS
            }
            SwipeAction.DELETE_WORD -> TextKeyData.DELETE_WORD
            SwipeAction.HIDE_KEYBOARD -> TextKeyData.IME_HIDE_UI
            SwipeAction.INSERT_SPACE -> TextKeyData.SPACE
            SwipeAction.MOVE_CURSOR_DOWN -> TextKeyData.ARROW_DOWN
            SwipeAction.MOVE_CURSOR_UP -> TextKeyData.ARROW_UP
            SwipeAction.MOVE_CURSOR_LEFT -> TextKeyData.ARROW_LEFT
            SwipeAction.MOVE_CURSOR_RIGHT -> TextKeyData.ARROW_RIGHT
            SwipeAction.MOVE_CURSOR_START_OF_LINE -> TextKeyData.MOVE_START_OF_LINE
            SwipeAction.MOVE_CURSOR_END_OF_LINE -> TextKeyData.MOVE_END_OF_LINE
            SwipeAction.MOVE_CURSOR_START_OF_PAGE -> TextKeyData.MOVE_START_OF_PAGE
            SwipeAction.MOVE_CURSOR_END_OF_PAGE -> TextKeyData.MOVE_END_OF_PAGE
            SwipeAction.SHIFT -> TextKeyData.SHIFT
            SwipeAction.REDO -> TextKeyData.REDO
            SwipeAction.UNDO -> TextKeyData.UNDO
            SwipeAction.SHOW_INPUT_METHOD_PICKER -> TextKeyData.SYSTEM_INPUT_METHOD_PICKER
            SwipeAction.SHOW_SUBTYPE_PICKER -> TextKeyData.SHOW_SUBTYPE_PICKER
            SwipeAction.SWITCH_TO_CLIPBOARD_CONTEXT -> TextKeyData.IME_UI_MODE_CLIPBOARD
            SwipeAction.SWITCH_TO_EDITING_CONTEXT -> TextKeyData.IME_UI_MODE_EDITING
            SwipeAction.SWITCH_TO_MEDIA_CONTEXT -> TextKeyData.IME_UI_MODE_MEDIA
            SwipeAction.SWITCH_TO_PREV_SUBTYPE -> TextKeyData.IME_PREV_SUBTYPE
            SwipeAction.SWITCH_TO_NEXT_SUBTYPE -> TextKeyData.IME_NEXT_SUBTYPE
            SwipeAction.SWITCH_TO_PREV_KEYBOARD -> TextKeyData.SYSTEM_PREV_INPUT_METHOD
            SwipeAction.TOGGLE_SMARTBAR_VISIBILITY -> TextKeyData.TOGGLE_SMARTBAR_VISIBILITY
            SwipeAction.TOGGLE_COMPACT_LAYOUT -> TextKeyData.TOGGLE_COMPACT_LAYOUT
            else -> null
        }
        if (keyData != null) {
            // The one place a completed swipe becomes an input event, and therefore the one place its
            // feedback belongs (issue #325). Seven call sites detect swipes; none of them used to ask for
            // a tick, so "Gesture swipe sounds/vibration" was wired to nothing on the keyboard while its
            // summary string said as much. Sitting inside this branch is what keeps the rule honest: the
            // actions that map to no key data — NO_ACTION, and the "precisely" ones handled during the
            // move, where gestureMovingSwipe already ticks per step — stay silent by construction rather
            // than by a second list that could drift. Passing keyData buys the right sound for free:
            // DELETE_WORD gets the delete effect, INSERT_SPACE the spacebar one.
            FlorisImeService.inputFeedbackController()?.gestureSwipe(keyData)
            inputEventDispatcher.sendDownUp(keyData)
        }
    }

    /**
     * Applies the correction the strip had marked, and remembers what it overwrote so the next
     * backspace can take it back (issue #295).
     *
     * Separate from [commitCandidate] because only the *silent* swap earns an undo: a tap on the strip
     * is a choice, and a backspace after one is meant for the text, not for the choice.
     */
    private fun commitAutoCorrection(candidate: SuggestionCandidate) {
        // Read before the commit — afterwards the editor holds the corrected word and the typed one is
        // gone for good.
        val replaced = editorInstance.textCompletionWouldReplace()
        val at = wordEndingAtCursor()?.second
        val spot = editorInstance.activeContent.let {
            com.typebetter.keyboard.TypeBetterSuggestions.wordBeforeComposing(it.textBeforeSelection, it.composingText)
        }
        commitCandidate(candidate, byUser = false)
        val inserted = candidate.text.toString()
        val front = at?.let { textInFrontOf(it) }
        lastAutoFixed = if (at != null && front != null && replaced.isNotEmpty() && replaced != inserted) {
            AutoFixed(replaced, inserted, at, front)
        } else {
            null
        }
        pendingAutoCorrection = if (replaced.isNotEmpty() && replaced != inserted) {
            AutoCorrection(
                inserted = inserted, replaced = replaced, wordBefore = spot, front = front,
                frontIsStart = at != null && front != null && at - front.length == 0,
                rule = com.typebetter.personal.CorrectionRule.of((candidate as? WordSuggestionCandidate)?.rule),
            )
        } else {
            null
        }
        lastWordCorrection = pendingAutoCorrection
        pendingAutoCorrection?.let {
            countFix(it.rule)
            showUndoChip(it)
        }
    }

    /**
     * TypeBetter: the ↶ chip ([StripOffer.Undo]) for a correction the keyboard just made by itself. It lives as
     * long as [pendingAutoCorrection] (the next key that changes the text ends both) and a tap on it takes the
     * correction back like Backspace does, and also blocks it after the same word ([undoCorrectionFromChip]).
     * Not for a shortened glide or `i` → I (no [AutoCorrection.wordBefore]), nor where nothing is learned or
     * offered (a password or correction box).
     */
    private fun showUndoChip(correction: AutoCorrection) {
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return
        val offer = chipFor(correction) ?: return
        PersonalWords.showUndoChip(offer, atWord = CorrectionUndo.wordAtEnd(correction.inserted))
        // Kept undos are weighed against how often the same correction is left standing (PersonalRules.confirmUndo).
        if (!activeState.isIncognitoMode && prefs.wordLearningIsOn) PersonalWords.onCorrectionMade(offer.typed, offer.corrected)
    }

    /**
     * TypeBetter: a correction Backspace just took back, until the next key says whether the typed word was
     * kept ([confirmUndoKept]) or the Backspace was only the start of deleting it.
     */
    private data class UndoneCorrection(
        val typed: String,
        val corrected: String,
        val wordBefore: String,
        /** No space or mark stands behind the word (a glided one): a letter typed now changes it, so it was not kept. */
        val wordOpen: Boolean,
        /** What the undo wrote (the word and what stood behind it): the text must still end in it to count as kept. */
        val tail: String,
        /** The ↶ chip took it back, which counted as a kept undo at once: only the word's own sighting is open. */
        val counted: Boolean = false,
    )

    private var undoneAwaitingKeep: UndoneCorrection? = null

    /**
     * TypeBetter: a name whose capital Backspace just took back (`David ` → `david `), until the next key says
     * whether the lower case was kept. Its own field: [chipFor] gives a change of case no chip, so no
     * [UndoneCorrection] is armed for it. [stem] goes to [namesKeptLowerCase] once a key that writes follows with
     * [tail] still standing ([confirmUndoKept]); a Backspace (only swapping the space) or anything that cancels
     * [undoneAwaitingKeep] drops it.
     */
    private data class NameUndone(val stem: String, val tail: String, val wordOpen: Boolean)

    private var nameUndoneAwaitingKeep: NameUndone? = null

    /**
     * TypeBetter: the user went on after a Backspace undo, so the typed word was kept. That says what a tap on
     * the ↶ chip says: the correction is not made again after the same word, and kept undos of one correction
     * add up ([PersonalWords.onUndoKept]). Only while the cursor still stands right behind the restored word
     * (read from the editor: a tap elsewhere, a selection or an edit inside the word is not keeping it).
     * [changesOpenWord] is whether what comes next would change a word that has nothing behind it yet (a
     * letter, an apostrophe, a pick from the strip) instead of ending it. After a tap on the ↶ chip
     * ([UndoneCorrection.counted]) only the word itself is still owed its last sighting. [refreshStrip] off
     * leaves the strip as it is (a glide has just put its other readings there).
     */
    private fun confirmUndoKept(changesOpenWord: Boolean, refreshStrip: Boolean = true) {
        nameUndoneAwaitingKeep?.let { name ->
            nameUndoneAwaitingKeep = null
            if (!(name.wordOpen && changesOpenWord) && !editorInstance.activeContent.selection.isSelectionMode &&
                editorInstance.textBeforeCursorFromEditor(name.tail.length) == name.tail
            ) {
                // Kept twice, it is left as typed for good (a learned Never change, listed and removable). Nothing
                // is saved where nothing typed is remembered.
                val capital = ProperNouns.capitalised(name.stem)
                val saved = capital != null && capital != name.stem && !activeState.isIncognitoMode &&
                    activeState.keyVariation != KeyVariation.PASSWORD && !isVerbatimField() && prefs.wordLearningIsOn
                // Once the lasting rule holds the name, this session's memory must not: taking the rule back on
                // "What TypeBetter learned" would otherwise do nothing until the keyboard restarts.
                val lasting = saved && capital != null && PersonalWords.rules.value
                    .confirmCapitalKept(name.stem, capital, System.currentTimeMillis()).second != null
                if (lasting) namesKeptLowerCase -= name.stem else namesKeptLowerCase += name.stem
                if (saved && capital != null) PersonalWords.onCapitalKept(name.stem, capital)
            }
        }
        val undone = undoneAwaitingKeep ?: return
        undoneAwaitingKeep = null
        if (undone.wordOpen && changesOpenWord) return
        if (activeState.isIncognitoMode || activeState.keyVariation == KeyVariation.PASSWORD) return
        if (isVerbatimField() || !prefs.wordLearningIsOn) return
        if (editorInstance.activeContent.selection.isSelectionMode) return
        val got = editorInstance.textBeforeCursorFromEditor(undone.tail.length) ?: return
        if (got != undone.tail) return
        if (!undone.counted) PersonalWords.onUndoKept(undone.typed, undone.corrected, undone.wordBefore)
        // A word no dictionary knows, taken back and kept, is the user's word from now on: with the two
        // sightings the undo itself counted, this one promotes it (WordLearningGate.KEPT_UNDO_WEIGHT). A word
        // the dictionary knows is not counted there at all. A restored accent or apostrophe keeps its own bar
        // of two undos (LatinLanguageProvider.isUsersOwnSpelling).
        if (CorrectionUndo.isRestoration(undone.typed, undone.corrected)) return
        nlpManager.learnFinishedWord(
            word = undone.typed,
            origin = WordOrigin.TYPED,
            tapPoints = null,
            weight = WordLearningGate.KEPT_UNDO_WEIGHT,
            trustedByUser = true,
            refreshStrip = refreshStrip,
        )
    }

    private fun chipFor(correction: AutoCorrection): StripOffer.Undo? {
        if (correction.fromGlide) return null
        val spot = correction.wordBefore ?: return null
        val typed = correction.typedWord ?: correction.replaced.trim()
        val fixed = correction.fixedWord ?: correction.inserted.trim()
        // A change of case only (`rory` → Rory) cannot be blocked in one spot (a block compares ignoring case),
        // so it gets no chip; Backspace still takes it back.
        if (typed.isEmpty() || fixed.isEmpty() || com.typebetter.personal.keyOf(typed) == com.typebetter.personal.keyOf(fixed)) {
            return null
        }
        return StripOffer.Undo(typed, fixed, spot)
    }

    /**
     * Whether the cursor still stands right behind [correction] (plus at most its one boundary character) in the
     * same text: read from the editor, so a Send that cleared the field, a tap elsewhere or a paste since the
     * correction (none of which passes through a key) never lets the chip rewrite some other word.
     */
    private fun chipStillHere(correction: AutoCorrection): Boolean {
        val front = correction.front ?: return false
        if (editorInstance.activeContent.selection.isSelectionMode) return false
        val got = editorInstance.textBeforeCursorFromEditor(front.length + correction.inserted.length + 2) ?: return false
        return CorrectionUndo.standsBehind(front, correction.inserted, got, correction.frontIsStart)
    }

    /**
     * TypeBetter: the ↶ chip was tapped. Puts the typed word back exactly as Backspace would ([undoAutoCorrection])
     * if [offer] is still the correction that can be taken back, and then blocks it after the same word in front
     * ([PersonalWords.onChipUndo]). Anything else (the text moved on) only ends the chip.
     */
    fun undoCorrectionFromChip(offer: StripOffer.Undo) {
        val correction = pendingAutoCorrection
        PersonalWords.dropUndoChip()
        if (correction == null || chipFor(correction) != offer || !chipStillHere(correction)) return
        takeBackCorrection(correction, byChip = true)
        undoCursorAtKeep = null
    }

    /**
     * Counts [event] for the learning stats (counts only, never a word). Not in incognito, password or
     * verbatim fields, and not with word learning off: nothing about typing there is kept.
     */
    private fun countStat(event: LearningStats.Event, n: Int = 1) {
        if (!statsCounted()) return
        LearningStatsStore.add(event, n)
    }

    private fun statsCounted(): Boolean =
        !activeState.isIncognitoMode && activeState.keyVariation != KeyVariation.PASSWORD &&
            !isVerbatimField() && prefs.wordLearningIsOn

    /** Counts an automatic fix, and the rule that made it ([LearningStatsStore.addRule]) when one did. */
    private fun countFix(rule: com.typebetter.personal.CorrectionRule?) {
        countStat(LearningStats.Event.AUTO_FIX)
        if (rule != null && statsCounted()) LearningStatsStore.addRule(rule, undone = false)
    }

    /** Counts a correction taken back, against the rule that made it when one did. */
    private fun countUndone(rule: com.typebetter.personal.CorrectionRule?) {
        countStat(LearningStats.Event.UNDONE)
        if (rule != null && statsCounted()) LearningStatsStore.addRule(rule, undone = true)
    }

    /**
     * The last word this keyboard saw finished that was genuinely typed, so the pair it forms with the
     * next one can be learned (issue #318).
     *
     * Not cleared on cursor moves, because it does not need to be: [endOfWord] only believes it when the
     * text in front of the new word actually ends with it. Same self-validating shape as [TouchTrace] —
     * a remembered value that proves itself against the editor beats a value that relies on every
     * possible invalidation site having been found.
     */
    private var lastTypedWord: String? = null

    /** How much text in front of an edited word proves it is still the same text ([textInFrontOf]). */
    private val CONTEXT_PROOF = 24

    /** How many counted words [recentlyCounted] keeps. */
    private val COUNTED_KEPT = 16

    /** [takeBackUse] at whatever offset the word has: the text in front of it is proof enough. */
    private val ANY_START = -1

    /**
     * TypeBetter: the last word Space or punctuation left exactly as it was typed (no correction, every letter
     * a tap), for [lookBackAtWordBefore] once the word after it is finished. Self-validating like
     * [lastTypedWord]: it is only acted on when the text still ends in it and the one word after it.
     */
    private var wordLeftAsTyped: String? = null

    /** Where the cursor stood right after [wordLeftAsTyped]: a cursor moved elsewhere since is a different text. */
    private var wordLeftAsTypedEnd: Int = -1

    /**
     * TypeBetter: a finished word the user went back into with Backspace, as it stood before the first
     * backspace, and where it starts. Typed, glided and dictated words alike: it is read from the editor, not
     * from how the word got there. When the word at that spot is finished again (Space, punctuation) or
     * replaced from the strip and has become a different word, the pair is offered to
     * [PersonalWords.onManualFix], which learns it as a My correction the second time ([ManualFixes]).
     * Self-validating like [wordLeftAsTyped]: only believed when the new word starts where it did.
     */
    private data class EditedWord(val word: String, val start: Int, val before: String, val standing: String = word)

    private var editedWord: EditedWord? = null

    /** The last silent correction: [typed] became [inserted] at [start]. See [noteWordBeforeBackspace]. */
    private data class AutoFixed(val typed: String, val inserted: String, val start: Int, val before: String)

    /** The last glided word as the decoder wrote it, and where. See [noteWordBeforeBackspace]. */
    private var lastGlided: AutoFixed? = null

    /** What was typed where the corrector silently wrote [word] at [start], or null. */
    private fun typedUnder(word: String, start: Int): String? =
        lastAutoFixed?.takeIf { it.start == start && it.inserted == word && it.before == textInFrontOf(start) }?.typed

    private var lastAutoFixed: AutoFixed? = null

    /**
     * A glide that replaced a word the user had gone back into: [typed] (the word before) became the glided
     * [glided], written as [written] at [start]. Not learned at once: the user has not seen the glide yet, and
     * a misread (`now` for a glided `not`) would teach `nof` → now. It is learned once the user moves on with
     * the word left standing ([flushGlideFix]); going back into the glided word cancels it and keeps the
     * original as the word being fixed.
     */
    private data class GlideFix(
        val typed: String,
        val glided: String,
        val written: String,
        val start: Int,
        val before: String,
        /** The word before the glide as it stood in the text ([EditedWord.standing]). */
        val standing: String = typed,
    )

    private var pendingGlideFix: GlideFix? = null

    /**
     * Drops everything remembered about words in the field: a new field, or the app cleared or replaced the
     * text (a chat's own Send button). At offset 0 the text-in-front proof is empty in every field, so
     * without this the first word of one message could pair with the first word of the next.
     */
    fun forgetHandEdits() {
        // A glide fix still standing in the old text is the user's (the app's Send button is moving on): learn
        // it first. Checked against the text as it was, which the editor still holds at this point.
        flushGlideFix()
        flushGlideUsage()
        editedWord = null
        lastAutoFixed = null
        // Not confirmed from here: the app's Send has already cleared the text by now, and a restart of the same
        // field says nothing about the word. The keyboard's own Enter or Send key confirms in onInputKeyUp.
        undoneAwaitingKeep = null
        dictatedWords.clear()
        nameUndoneAwaitingKeep = null
        lastGlided = null
        pendingGlideFix = null
        pendingGlideUsage = null
        recentlyCounted.clear()
    }

    /** A word counted as used (usage ranking), where it stands: only these can have a use taken back. */
    private data class Counted(val word: String, val start: Int, val before: String)

    /** The last few words counted, newest last. A use is taken back only from a word found here. */
    private val recentlyCounted = ArrayDeque<Counted>()

    private fun rememberCounted(word: String, start: Int, before: String?) {
        if (before == null) return
        // Never replaces an older record at the same spot: a hand fix finished with Space counts the new word
        // here before it takes the old one's use back ([learnFinishedHandFix] runs after the count).
        recentlyCounted.addLast(Counted(word, start, before))
        while (recentlyCounted.size > COUNTED_KEPT) recentlyCounted.removeFirst()
    }

    /**
     * Takes back the use counted for [word] at [start] (a hand fix, the next-word check, a misread glide), if it
     * was counted there; a word never counted (still being typed, written by the corrector, pasted, already in
     * the field) loses nothing, and none loses a use twice. True when a use was taken back.
     */
    private fun takeBackUse(word: String, start: Int, before: String?): Boolean {
        if (before == null) return false
        val hit = recentlyCounted.lastOrNull {
            (start == ANY_START || it.start == start) && it.before == before && it.word == word
        } ?: return false
        recentlyCounted.remove(hit)
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return false
        nlpManager.forgetWordUsage(word)
        return true
    }

    /**
     * TypeBetter usage ranking: the last glided word, counted as used once the user moves on with it still
     * standing ([flushGlideUsage]), not when it is written: a misread glide the user then fixes is not theirs.
     * A word finished with Space is counted there instead ([offerFinishedWordForLearning]).
     */
    private var pendingGlideUsage: AutoFixed? = null

    /** The word whose use the last next-word fix took back ([lookBackAtWordBefore]), for its undo. */
    private var usageTakenBackForFix: String? = null

    /** Counts [pendingGlideUsage] if the glided word still stands where it was written, unless it starts at [unlessAt]. */
    private fun flushGlideUsage(unlessAt: Int = -1) {
        val g = pendingGlideUsage ?: return
        pendingGlideUsage = null
        if (g.start == unlessAt) return
        if (textInFrontOf(g.start) != g.before || textAt(g.start, g.inserted.length) != g.inserted) return
        val next = textAt(g.start + g.inserted.length, 1)
        if (next != null && (DictFold.isWordChar(next[0]) || next[0] == '\'')) return
        nlpManager.noteWordUsage(g.inserted)
        rememberCounted(g.inserted, g.start, g.before)
    }

    /** The [length] characters at [start] in the editor, or null when they are not in the known text. */
    private fun textAt(start: Int, length: Int): String? {
        val content = editorInstance.activeContent
        val local = start - content.offset
        if (local < 0 || local + length > content.text.length) return null
        return content.text.substring(local, local + length)
    }

    /** Learns a pending glide fix ([GlideFix]) if the glided word still stands where it was written. */
    private fun flushGlideFix() {
        val fix = pendingGlideFix ?: return
        pendingGlideFix = null
        if (textInFrontOf(fix.start) != fix.before || textAt(fix.start, fix.written.length) != fix.written) return
        val next = textAt(fix.start + fix.written.length, 1)
        if (next != null && (DictFold.isWordChar(next[0]) || next[0] == '\'')) return
        if (fix.standing != fix.written) takeBackUse(fix.standing, fix.start, fix.before)
        offerHandFix(fix.typed, fix.glided)
    }

    /**
     * The text just in front of [start] (a short stretch), to prove later that the word at [start] is in the
     * same text: an offset alone matches in another field or after the cursor jumped elsewhere.
     */
    private fun textInFrontOf(start: Int): String? {
        val content = editorInstance.activeContent
        val local = start - content.offset
        if (local < 0 || local > content.text.length) return null
        return content.text.substring((local - CONTEXT_PROOF).coerceAtLeast(0), local)
    }

    /** The word the cursor stands at the end of, and where it starts: the composing word, else the word there. */
    private fun wordEndingAtCursor(): Pair<String, Int>? {
        val content = editorInstance.activeContent
        if (!content.selection.isCursorMode) return null
        if (content.composingText.isNotEmpty() && content.composing.end == content.selection.start) {
            return content.composingText to content.composing.start
        }
        val range = content.currentWord
        val word = content.currentWordText
        if (word.isBlank() || !range.isValid || range.end != content.selection.start) return null
        return word to range.start
    }

    /**
     * Notes the finished word the cursor stands at the end of, before a backspace starts changing it. Only
     * the first backspace into a word counts (the original), and never a word still being typed: its letters
     * are all in [TouchTrace], which is reset when a word ends. A word the corrector wrote silently counts as
     * what was typed there (`nof`, not `now`), because that is the slip the user is fixing.
     */
    private fun noteWordBeforeBackspace() {
        val (word, start) = wordEndingAtCursor() ?: return
        val before = textInFrontOf(start) ?: return
        // A glided word gone back into before it was counted is not counted as used.
        if (pendingGlideUsage?.let { it.start == start && it.before == before && it.inserted == word } == true) {
            pendingGlideUsage = null
        }
        if (editedWord?.let { it.start == start && it.before == before } == true) return
        // Going back into a glide that had fixed a word: the glide was not what the user meant, and the word
        // being fixed is still the one from before the glide.
        val glideFix = pendingGlideFix?.takeIf { it.start == start && it.before == before && it.written == word }
        if (glideFix != null) {
            pendingGlideFix = null
            editedWord = EditedWord(glideFix.typed, start, before, standing = glideFix.standing)
            return
        }
        flushGlideFix()
        if (TouchTrace.wasFullyTyped(word)) return
        // A glide the decoder read wrong (`now` for a glided `not`) is not a slip of the user's: learning it
        // would put `not` first whenever `now` is typed. The glide that fixes a typed word still counts.
        if (lastGlided?.let { it.start == start && it.inserted == word && it.before == before } == true) {
            editedWord = null
            // Nor is it a word the user writes: a use counted when it was finished goes again.
            takeBackUse(word, start, before)
            return
        }
        val typedUnderFix = typedUnder(word, start)
        editedWord = EditedWord(typedUnderFix ?: word, start, before, standing = word)
    }

    /** A word gone back into and finished as another word (Space, punctuation, Enter): the user's own fix. */
    private fun learnFinishedHandFix() {
        flushGlideFix()
        val finished = wordEndingAtCursor()
        if (finished != null) learnHandFix(finished.first, finished.second) else editedWord = null
    }

    /**
     * The word that stood at [start] is now [finished]: when that is a different word, offer the pair to be
     * learned. [original] names the word replaced when there was no backspace (a tap on the strip). Not in
     * password fields, incognito, correction boxes, or with word learning switched off.
     */
    private fun learnHandFix(finished: String, start: Int, original: String? = null) {
        val edited = editedWord
        editedWord = null
        val anchored = edited?.takeIf { it.start == start && it.before == textInFrontOf(start) }
        val before = original ?: anchored?.word ?: return
        // The word changed by hand was counted as used when it was finished; it was not what the user meant.
        if (original == null && anchored != null && anchored.standing != finished) {
            takeBackUse(anchored.standing, start, anchored.before)
        }
        offerHandFix(before, finished)
    }



    /**
     * TypeBetter: the words dictations wrote into this field (in [com.typebetter.personal.keyOf] form), so a
     * hand fix of one is judged by ear as well as by letters ([com.typebetter.personal.ManualFixes.isHeardPair]).
     * In memory only, gone with the field ([forgetHandEdits]).
     */
    private val dictatedWords: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** [dictatedWords] starts over past this many, far more than one message holds. */
    private val maxDictatedWords = 4_000
    private val notInAWord = Regex("[^\\p{L}\\p{M}'’]+")

    /** TypeBetter: a dictation just wrote [text] into the keyboard's field ([dictatedWords]). */
    fun noteDictatedText(text: String) {
        // The keyboard's own boxes (search, translate) are not the text hand fixes are learned in.
        if (activeInternalField() != null) return
        if (dictatedWords.size > maxDictatedWords) dictatedWords.clear()
        for (word in text.split(notInAWord)) {
            if (word.length >= 3) dictatedWords += com.typebetter.personal.keyOf(word.trim('\'', '’'))
        }
    }

    /** Offers [before] → [finished] to [PersonalWords.onManualFix], where learning is allowed. */
    private fun offerHandFix(before: String, finished: String) {
        if (before == finished || finished.isBlank()) return
        if (activeState.isIncognitoMode || activeState.keyVariation == KeyVariation.PASSWORD) return
        if (isVerbatimField() || !prefs.wordLearningIsOn) return
        countStat(LearningStats.Event.HAND_FIX)
        val subtypes = (listOf(subtypeManager.activeSubtype) + subtypeManager.subtypes).distinct()
        // A word a dictation wrote in this field: what it was changed into may only sound like it.
        val heard = com.typebetter.personal.keyOf(before) in dictatedWords
        PersonalWords.onManualFix(before, finished, heard, autoCorrect = prefs.suggestion.autoCorrect.get()) { w ->
            subtypes.any { subtype ->
                nlpManager.getFrequencyForWord(subtype, w) > 0.0 ||
                    nlpManager.getFrequencyForWord(subtype, w.lowercase()) > 0.0
            }
        }
    }

    /**
     * Everything that has to happen when a word ends: apply the correction the strip had marked, or —
     * when there is none — offer the word to the vocabulary, and drop the tap evidence either way.
     *
     * One function because there are three ways to end a word (space, hardware space, punctuation) and
     * they were each doing the same two steps by hand. Adding a third step in three places is how they
     * start disagreeing.
     *
     * A word that was auto-corrected is deliberately *not* offered: what is in the editor now is a
     * dictionary word, and what was typed has just been judged a mistake.
     *
     * Returns the correction that was applied, or null when the word stood as typed — the hardware-space
     * path needs to know, and asking [NlpManager] a second time after the commit would be a different
     * question.
     */
    /** TypeBetter: the field is a box where a correction is typed, kept exactly as typed ([VerbatimField]). */
    private fun isVerbatimField(): Boolean =
        com.typebetter.keyboard.VerbatimField.isVerbatim(editorInstance.activeInfo.base.privateImeOptions)

    private fun endOfWord(): SuggestionCandidate? {
        val composing = editorInstance.activeContent.composingText
        val keep = keepAsGlided
        keepAsGlided = null
        val candidate = if (keep != null && composing.toString() == keep) {
            null
        } else {
            nlpManager.getAutoCommitCandidate(composing)
        }
        if (candidate != null) {
            commitAutoCorrection(candidate)
            lastTypedWord = null
            wordLeftAsTyped = null
            editedWord = null
        } else {
            lastWordCorrection = null
            offerFinishedWordForLearning()
            // Only here, where the word stands as the user wrote it; a word the corrector swapped is not
            // the user's statement.
            learnFinishedHandFix()
            wordLeftAsTyped = lastTypedWord?.toString()
            wordLeftAsTypedEnd = editorInstance.activeContent.selection.end
        }
        TouchTrace.reset() // word boundary (issue #242)
        return candidate
    }

    /**
     * Hands the word that just ended to [NlpManager], along with the evidence that only exists at this
     * instant: whether every one of its characters came from a key press, and where the fingers landed.
     *
     * Both are read here rather than inside the provider because the provider runs a coroutine later, by
     * which time the separator has been committed and the trace has been reset for the next word.
     */
    private fun offerFinishedWordForLearning(refreshStrip: Boolean = true) {
        // TypeBetter: a correction box holds the misspelling on purpose; never learn it or offer "+ dor".
        if (isVerbatimField()) {
            lastTypedWord = null
            return
        }
        val content = editorInstance.activeContent
        val word = content.composingText
        if (word.isBlank()) {
            lastTypedWord = null
            return
        }
        offerUnknownWordToTypeBetter(word.toString())
        // TypeBetter usage ranking: a word finished as it stands (typed or glided) is a word the user writes.
        // A glided word before it that is still standing counts too; this one, if it was that glide, once.
        flushGlideUsage(unlessAt = content.composing.start)
        if (activeState.keyVariation != KeyVariation.PASSWORD) {
            nlpManager.noteWordUsage(word.toString())
            rememberCounted(word.toString(), content.composing.start, textInFrontOf(content.composing.start))
        }
        val wasTyped = TouchTrace.wasFullyTyped(word)
        val textBefore = content.textBeforeSelection.removeSuffix(word)
        nlpManager.learnFinishedWord(
            word = word,
            origin = if (wasTyped) WordOrigin.TYPED else WordOrigin.OTHER,
            tapPoints = TouchTrace.pointsFor(word),
            refreshStrip = refreshStrip,
        )
        if (wasTyped) {
            lastTypedWord
                ?.takeIf { textBefore.trimEnd().endsWith(it, ignoreCase = true) }
                ?.let { nlpManager.learnWordPair(it, word) }
        }
        lastTypedWord = word.takeIf { wasTyped }
    }

    /**
     * TypeBetter: after a word the dictionary does not know, the strip offers "+ word" for one tap onto
     * My words. Not in password fields or incognito, where nothing about the text should linger.
     */
    private fun offerUnknownWordToTypeBetter(word: String) {
        if (activeState.isIncognitoMode || activeState.keyVariation == KeyVariation.PASSWORD) return
        // Every enabled language counts, so a word from a second language is not offered as new.
        val subtypes = (listOf(subtypeManager.activeSubtype) + subtypeManager.subtypes).distinct()
        // The dictionary lookup runs off the main thread, inside PersonalWords.
        PersonalWords.onWordFinished(word) { w ->
            subtypes.any { subtype ->
                nlpManager.getFrequencyForWord(subtype, w) > 0.0 ||
                    nlpManager.getFrequencyForWord(subtype, w.lowercase()) > 0.0
            }
        }
    }

    /**
     * Writes [candidate] into the editor.
     *
     * @param byUser true when a finger landed on the strip, false when the corrector is applying a
     *  candidate of its own accord (see [commitAutoCorrection]).
     */
    fun commitCandidate(candidate: SuggestionCandidate, byUser: Boolean = true) {
        activeInternalField()?.let { field ->
            commitIntoField(field, candidate)
            return
        }
        pendingExpansion = null // this write does not come through onInputKeyUp (issue #283)
        // TypeBetter: a pick from the strip after a Backspace undo moves on (or replaces a word still open).
        if (byUser) confirmUndoKept(changesOpenWord = true)
        // A tap on the strip replaces whatever the previous correction left behind, so there is nothing
        // left to take back. [commitAutoCorrection] re-arms it immediately afterwards for its own case.
        pendingAutoCorrection = null
        PersonalWords.dropUndoChip()
        PersonalWords.dropAnchoredOffers()
        pendingGlideWord = null
        undoCursorAtKeep = null
        lastWordCorrection = null
        scope.launch {
            candidate.sourceProvider?.notifySuggestionAccepted(subtypeManager.activeSubtype, candidate)
        }
        // Tapping one of your own words counts as using it (issue #375). Restricted to words the
        // keyboard already holds — [SuggestionCandidate.isLearned] is set by the provider that found
        // them — because a tap on an ordinary dictionary word says nothing about personal vocabulary,
        // and counting those would fill the store with `the` and `and`.
        //
        // [byUser] is why this is a parameter rather than a line at the top of this function: the
        // auto-correction path commits through here too, and a silent swap is not a choice. Counting it
        // would also contradict the rule one screen up, where a word that *was* auto-corrected is
        // deliberately not offered for learning — the same event must not walk in through the other door.
        if (byUser && candidate is WordSuggestionCandidate) {
            if (candidate.isLearned) {
                nlpManager.learnPickedWord(candidate.text.toString())
            }
            // …and the *pair* it forms with the word in front of it (issue #334, his §3.3), for any word
            // taken from the strip rather than only for the user's own vocabulary: a pair is a statement
            // about this sentence, not about who owns the word.
            //
            // Read here, before the commit, because afterwards the composing region is gone and the text
            // before the cursor ends in the word we just wrote. Same rule the provider uses for its own
            // context, kept deliberately narrow: letters and an apostrophe, nothing else.
            val picked = candidate.text.toString()
            val content = editorInstance.activeContent
            // The word this tap replaces, fixed by the user's own choice ([learnHandFix]): the word as it
            // stood before a backspace went into it, or else the word as it stands. Typed, glided or
            // dictated alike; a completion (`trav` → travel) is not a fix and is not learned.
            val replaced = content.composingText.ifEmpty { content.currentWordText }
            val replacedStart = if (content.composingText.isNotEmpty()) content.composing.start else content.currentWord.start
            // A tap on a glide that replaced an edited word: the glide was not what the user meant, so the
            // pair is the word from before the glide and this pick. A tap elsewhere leaves the glide standing.
            val glideFix = pendingGlideFix?.takeIf {
                it.start == replacedStart && it.written == replaced && it.before == textInFrontOf(replacedStart)
            }
            if (glideFix != null) pendingGlideFix = null else flushGlideFix()
            // A glided word the tap replaces before it was counted is not counted.
            flushGlideUsage(unlessAt = replacedStart)
            val anchoredEdit = editedWord?.takeIf { it.start == replacedStart && it.before == textInFrontOf(replacedStart) }
            val anchored = glideFix?.typed ?:
                editedWord?.takeIf { it.start == replacedStart && it.before == textInFrontOf(replacedStart) }?.word
            // A word still being typed and a longer pick is most likely finishing it (`ther` → there or their),
            // not fixing it; same length or shorter (`nof` → not) is a fix. A glide the decoder read wrong is
            // not the user's slip.
            val fresh = anchored == null && TouchTrace.wasFullyTyped(replaced)
            val glidedHere = lastGlided?.let {
                it.start == replacedStart && it.inserted == replaced && it.before == textInFrontOf(replacedStart)
            } == true
            val original = anchored ?: typedUnder(replaced, replacedStart) ?: replaced.takeIf { !glidedHere }
            // TypeBetter usage ranking: the word the tap replaces loses the use it got when it was finished, if it
            // got one (the word as it stood before a backspace went into it, or before a glide replaced it),
            // and the picked word is a word the user writes.
            val frontHere = textInFrontOf(replacedStart)
            val standingHere = anchoredEdit?.standing ?: glideFix?.standing ?: replaced
            var replacesCounted = false
            if (standingHere != picked) replacesCounted = takeBackUse(standingHere, replacedStart, frontHere)
            if (replaced != standingHere && replaced != picked) {
                replacesCounted = takeBackUse(replaced, replacedStart, frontHere) || replacesCounted
            }
            // The same word tapped over itself was counted when it was finished; once is enough.
            val pickedAlreadyCounted = standingHere == picked &&
                recentlyCounted.any { it.start == replacedStart && it.before == frontHere && it.word == picked }
            if (!pickedAlreadyCounted && !isVerbatimField() && activeState.keyVariation != KeyVariation.PASSWORD) {
                // A word that replaces a counted one is not one more word written (learning stats).
                nlpManager.noteWordUsage(picked, wordsAlreadyCounted = if (replacesCounted) 1 else 0)
                // A prediction after a space replaces no word: it is written at the cursor.
                val pickedAt = if (replacedStart >= 0) replacedStart else content.selection.start
                if (!picked.contains(' ')) rememberCounted(picked, pickedAt, textInFrontOf(pickedAt))
            }
            if (original != null && original.isNotBlank() && !picked.contains(' ') &&
                !(fresh && picked.length > replaced.length)
            ) {
                learnHandFix(picked, replacedStart, original)
            } else {
                editedWord = null
            }
            val before = content.textBeforeSelection.removeSuffix(content.composingText).trimEnd()
            val previous = before.takeLastWhile { DictFold.isWordChar(it) || it == '\'' }
            // A missing-space split ("is made") is two words: the previous word pairs with its first, and
            // the next word with its last.
            val pickedWords = picked.split(' ').filter { it.isNotEmpty() }
            if (previous.isNotEmpty() && pickedWords.isNotEmpty()) {
                nlpManager.learnWordPair(previous, pickedWords.first())
            }
            // A picked word is a finished word, so the *next* one pairs with it. Without this the chain
            // broke at every tap: `lastTypedWord` still held the word before the pick, the anchor guard
            // in [offerFinishedWordForLearning] then failed against text that no longer ends in it, and
            // the pair was silently dropped rather than recorded wrongly.
            lastTypedWord = pickedWords.lastOrNull() ?: picked
        }
        // A picked word was chosen, not slipped: never judged again ([lookBackAtWordBefore]).
        wordLeftAsTyped = null
        // The composing word is being replaced wholesale, so its tap evidence no longer describes what is
        // in the editor (issue #242).
        TouchTrace.reset()
        when (candidate) {
            is ClipboardSuggestionCandidate -> editorInstance.commitClipboardItem(candidate.clipboardItem)
            // Written behind the cursor verbatim, not over the current word (issue #329). What stands
            // in front of it is the sum the user typed, and "150 * 4" must keep every character of
            // itself — commitCompletion would treat the trailing token as something to replace. The
            // completion brings its own "=" when none was typed yet (issue #440).
            is MathSuggestionCandidate -> editorInstance.commitText(candidate.completion)
            // A tapped word replaces the whole word the cursor stands in; the correction a space applies
            // does not, because a space typed inside a word is splitting it.
            else -> editorInstance.commitCompletion(candidate, wholeWord = byUser)
        }
    }

    /**
     * Writes a glided word. [alternatives] are the decoder's other choices, best first: when one of them is
     * the glided word with its last few letters taken off (`need` behind `needed`), the next backspace
     * swaps it in instead of deleting one letter ([CorrectionUndo.glideUndoTarget]).
     */
    fun commitGesture(word: String, alternatives: List<String> = emptyList()) {
        // Same as above: a glide never passes through onInputKeyUp (issues #283, #295).
        // A glide after a Backspace undo starts the next word: the undone word was kept.
        val afterUndo = undoneAwaitingKeep != null || nameUndoneAwaitingKeep != null
        confirmUndoKept(changesOpenWord = false, refreshStrip = false)
        pendingExpansion = null
        pendingAutoCorrection = null
        PersonalWords.dropUndoChip()
        PersonalWords.dropAnchoredOffers()
        pendingGlideWord = null
        undoCursorAtKeep = null
        lastWordCorrection = null
        // A word tapped right before this glide ends here, as it would on Space (audit A2-03). Judged before the
        // trace is reset: the taps are what says the word was typed. Not a word an undo just put back (it is kept).
        val tapped = if (afterUndo) null else tappedWordBeforeGlide(word)
        // A glide produces a whole word at once, so there are no per-character taps to reason about (#242).
        TouchTrace.reset()
        // Asked once for the word and its alternatives: the answer reads the text before the cursor.
        val startsSentence = glideStartsSentence()
        val glided = glideCase(word, startsSentence)
        // A glide never passes through onInputKeyDown, so the emoji/GIF search interception there never
        // sees it — swiping a word while searching used to drop it into the app's text field instead of
        // the search box. Route it to the query the same way a typed character goes.
        if (appendToActiveSearch(glided)) {
            nlpManager.releaseHeldSuggest() // the search box keeps the strip its own way; no commit uses the hold up
            return
        }
        // TypeBetter: a glided word gets the user's own automatic fix too ("Naya" → "Niah"), exactly as a
        // typed one does on Space; a glide never passes through the strip that applies it there. Only where
        // a typed word would get it: not in a correction box or a password field, and not with word
        // suggestions off (typed words then have no composing word to fix).
        val spotOfGlide = glideSpot(tapped)
        val personalFix = if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD ||
            !nlpManager.wordSuggestionsWanted()
        ) {
            null
        } else {
            com.typebetter.keyboard.TypeBetterSuggestions
                .personalFixNow(glided, prefs.suggestion.autoCorrect.get(), spotOfGlide)?.text?.toString()
        }
        val text = personalFix ?: glided
        // Cased together with the word, before the commit can move the shift state on.
        val shorter = if (personalFix != null) null else CorrectionUndo.glideUndoTarget(text, alternatives.map { glideCase(it, startsSentence) })
        val glideAt = editorInstance.activeContent.selection.start
        flushGlideFix()
        flushGlideUsage()
        // The tapped word's correction or capital goes into the same edit as the glide ([tapped]).
        if (!editorInstance.commitGesture(text, tappedWordAs = tapped?.rewriteAs)) {
            nlpManager.releaseHeldSuggest() // nothing was written, so nothing will use the hold up
            return
        }
        val tappedCorrection = tapped?.let { noteTappedWordRewritten(it, text) }
        // Glided where a finished word was just backspaced away or into: the user's own fix ([learnHandFix]).
        // The editor may have put a space in front of the glided word, so it starts at the cursor or one on.
        val written = wordEndingAtCursor()
        val edited = editedWord
        editedWord = null
        // Held until the user moves on ([GlideFix]): a misread glide must not be learned. What the user
        // glided, not what an existing My correction made of it.
        pendingGlideFix = if (edited != null && written != null && written.second == edited.start &&
            (edited.start == glideAt || edited.start == glideAt + 1) && edited.before == textInFrontOf(edited.start)
        ) {
            GlideFix(edited.word, glided, written.first, edited.start, edited.before, edited.standing)
        } else {
            null
        }
        lastGlided = written?.let { (w, at) -> textInFrontOf(at)?.let { AutoFixed(glided, w, at, it) } }
        pendingGlideUsage = lastGlided?.takeIf { !isVerbatimField() && activeState.keyVariation != KeyVariation.PASSWORD }
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return
        if (personalFix != null) {
            // Backspace takes it back to what was glided, like any correction (and counts as an undo of it).
            pendingAutoCorrection = AutoCorrection(
                inserted = text, replaced = glided, glidedFix = true, wordBefore = spotOfGlide,
                front = written?.second?.let { textInFrontOf(it) },
                frontIsStart = written != null && written.second - (textInFrontOf(written.second)?.length ?: -1) == 0,
                rule = com.typebetter.personal.CorrectionRule.MINE,
            )
            countFix(com.typebetter.personal.CorrectionRule.MINE)
            pendingAutoCorrection?.let { showUndoChip(it) }
        } else if (shorter != null) {
            pendingAutoCorrection = AutoCorrection(
                inserted = text, replaced = shorter, fromGlide = true,
                front = written?.second?.let { textInFrontOf(it) },
                frontIsStart = written != null && written.second - (textInFrontOf(written.second)?.length ?: -1) == 0,
            )
        } else if (tappedCorrection != null) {
            armUndoBehindGlide(tappedCorrection, text)
        }
    }

    /**
     * TypeBetter (audit A2-03): what a glide does to the word tapped right in front of it ([tappedWordBeforeGlide]).
     * [rewriteAs] is the word to write in its place in the glide's own edit (its correction, or its capital), or
     * null to leave it. [candidate] is the correction when that is what [rewriteAs] is.
     */
    private data class TappedBeforeGlide(
        val word: String,
        val start: Int,
        val rewriteAs: String?,
        val candidate: SuggestionCandidate?,
        val spot: String,
        val front: String?,
        val textBefore: String,
    )

    /**
     * TypeBetter (audit A2-03): a glide is about to be written right behind a word the user tapped, with no Space
     * between. The glide ends that word, so it gets what Space gives it ([endOfWord]): its correction, or else
     * being counted as used, learned and checked as a hand fix, and the capital its language insists on
     * (`i` → I). It used to be left exactly as typed and never looked at: `teh` and a glided `quick` gave
     * `teh quick`.
     *
     * Nothing is written here. A correction or capital is handed to the glide's own edit
     * ([dev.patrickgold.florisboard.ime.editor.EditorInstance.commitGesture]): two edits would be two updates
     * from the editor, and the glide's pending space and its strip of other readings each survive one.
     *
     * Only a word whose every letter was a tap, standing at the cursor with nothing selected: a word that was
     * glided, picked, pasted or dictated is not judged again here, and neither is a word the cursor was moved
     * into, a text shortcut waiting for its Space, or anything in a password or correction field.
     */
    private fun tappedWordBeforeGlide(glided: String): TappedBeforeGlide? {
        if (activeInternalField() != null) return null
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return null
        if (!nlpManager.wordSuggestionsWanted()) return null
        val content = editorInstance.activeContent
        if (!content.selection.isCursorMode) return null
        val word = content.composingText.toString()
        if (word.isEmpty() || content.composing.end != content.selection.end) return null
        if (!TouchTrace.wasFullyTyped(word)) return null
        if (pendingSnippetTrigger() != null) return null
        // Where the glide will not be written as a word of its own behind this one (no space is due, or the
        // editor's text is not what is expected), the word is not ended at all: nothing is fixed or learned.
        if (!editorInstance.canRewriteTappedWordForGesture(glided)) return null
        keepAsGlided = null
        val candidate = nlpManager.getAutoCommitCandidateBeforeGlide(word)
            ?.takeIf { it.text.toString() != word && it.text.isNotBlank() }
        val capital = if (candidate == null) pendingStandaloneCapitalization()?.takeIf { it.first == word }?.second else null
        val start = content.composing.start
        val spot = com.typebetter.keyboard.TypeBetterSuggestions.wordBeforeComposing(content.textBeforeSelection, word)
        val front = textInFrontOf(start)
        if (candidate != null) {
            lastTypedWord = null
            wordLeftAsTyped = null
            editedWord = null
        } else {
            // The word stands as the user wrote it (see [endOfWord]). The strip is not asked again: it shows the
            // glide's other readings.
            offerFinishedWordForLearning(refreshStrip = false)
            learnFinishedHandFix()
            // With a capital it no longer stands as typed: not judged again once the next word is finished.
            wordLeftAsTyped = if (capital == null) lastTypedWord?.toString() else null
            wordLeftAsTypedEnd = content.selection.end
        }
        return TappedBeforeGlide(
            word = word, start = start, rewriteAs = candidate?.text?.toString() ?: capital, candidate = candidate,
            spot = spot, front = front, textBefore = content.textBeforeSelection.toString(),
        )
    }

    /**
     * TypeBetter: after the glide [glided] was written, what [tapped] asked for is counted if the editor's text
     * shows it was done, as [commitAutoCorrection] and [applyStandaloneCapitalization] count theirs. Returns the
     * correction made (not armed for Backspace: that belongs to the glided word), or null.
     */
    private fun noteTappedWordRewritten(tapped: TappedBeforeGlide, glided: String): AutoCorrection? {
        val fixed = tapped.rewriteAs ?: return null
        val expected = tapped.textBefore.dropLast(tapped.word.length) + fixed + " " + glided
        if (editorInstance.activeContent.textBeforeSelection.toString() != expected) return null
        // The keyboard's own expectation is not proof: an editor that did not take the rewrite counts nothing.
        val tail = "$fixed $glided"
        val got = editorInstance.textBeforeCursorFromEditor(tail.length + 1)
        if (got != null && !got.endsWith(tail)) return null
        val candidate = tapped.candidate
        if (candidate == null) {
            countStat(LearningStats.Event.AUTO_FIX)
            return null
        }
        nlpManager.noteSuggestionApplied(candidate)
        val front = tapped.front
        lastAutoFixed = front?.let { AutoFixed(tapped.word, fixed, tapped.start, it) }
        val made = AutoCorrection(
            inserted = fixed, replaced = tapped.word, wordBefore = tapped.spot, front = front,
            frontIsStart = front != null && tapped.start - front.length == 0,
            rule = com.typebetter.personal.CorrectionRule.of((candidate as? WordSuggestionCandidate)?.rule),
        )
        countFix(made.rule)
        return made
    }

    /**
     * TypeBetter: the ↶ chip for [made], the correction of the tapped word that [glided] was just written behind
     * ([tappedWordBeforeGlide]). A tap puts the typed word back, leaves the glided word standing, blocks the
     * correction in that spot and counts the typed word as the user's. Only the chip: Backspace after a glide is
     * meant for the glided word. Nothing is armed unless the editor's text ends in exactly the corrected word,
     * one space and the glided word.
     */
    private fun armUndoBehindGlide(made: AutoCorrection, glided: String) {
        val spot = made.wordBefore ?: return
        val front = made.front ?: return
        val inserted = "${made.inserted} $glided"
        val got = editorInstance.textBeforeCursorFromEditor(front.length + inserted.length + 2) ?: return
        if (!got.endsWith(inserted) || !CorrectionUndo.standsBehind(front, inserted, got, made.frontIsStart)) return
        val correction = AutoCorrection(
            inserted = inserted, replaced = "${made.replaced} $glided", typedWord = made.replaced,
            fixedWord = made.inserted, wordBefore = spot, front = front, frontIsStart = made.frontIsStart,
            chipOnly = true, behindGlide = true, rule = made.rule,
        )
        val offer = chipFor(correction) ?: return
        usageTakenBackForFix = null
        pendingAutoCorrection = correction
        PersonalWords.showUndoChip(offer, atWord = CorrectionUndo.wordAtEnd(inserted))
        // Kept undos are weighed against how often the same correction is left standing, counted where its chip
        // is shown (as in [showUndoChip]).
        if (!activeState.isIncognitoMode && prefs.wordLearningIsOn) PersonalWords.onCorrectionMade(offer.typed, offer.corrected)
    }

    /**
     * TypeBetter: the word in front of a glide about to be written ([com.typebetter.personal.ContextBlocks]). The
     * editor puts a space between a glided word and the word before it, so a word the text ends in right at the
     * cursor counts as the word in front, as it will once the glide lands.
     */
    private fun glideSpot(tapped: TappedBeforeGlide? = null): String {
        // A tapped word in front that the glide's edit rewrites counts as it will stand.
        val rewritten = tapped?.rewriteAs?.let { tapped.textBefore.dropLast(tapped.word.length) + it }
        val before = rewritten ?: editorInstance.activeContent.textBeforeSelection
        val front = if (before.isNotEmpty() && !before.last().isWhitespace()) "$before " else before
        return com.typebetter.personal.ContextBlocks.wordBefore(front)
    }

    /**
     * Appends [text] to whichever search is currently taking the keyboard's input, returning `true` when
     * one was. Words are separated by a space, so two glides in a row read as two terms.
     */
    private fun appendToActiveSearch(text: String): Boolean {
        fun joined(current: String) = if (current.isEmpty() || current.endsWith(' ')) {
            current + text
        } else {
            "$current $text"
        }
        val field = activeInternalField() ?: return false
        val current = fieldText(field) ?: return false
        val before = current.text.substring(0, current.cursor)
        setFieldText(field, current.insert(if (before.isEmpty() || before.last().isWhitespace()) text else " $text"))
        reevaluateInputShiftState()
        // The glide's alternatives are already in the strip; the field changing under them must not
        // replace them with suggestions for the word they are alternatives to.
        heldFieldText = fieldText(field)
        return true
    }

    /**
     * TypeBetter (audit A2-07): a finished glide's readings, best first, with the best one's other spelling in
     * front where the word before the cursor calls for it: `its` or `it's`, which are one
     * path ([dev.patrickgold.florisboard.ime.nlp.latin.GlideTwins]). The decoder's own choice moves to second
     * place, so it is the first alternative in the strip. Unchanged anywhere a glided word is written as it
     * is (a correction box, a password), in the keyboard's own search and translate boxes (their text is not the
     * app's), with Auto-correct or the suggestion strip off, at the start of the text, and where the user said never to change the
     * decoder's spelling into the other one.
     */
    fun glideReadingsInContext(readings: List<String>): List<String> {
        val top = readings.firstOrNull() ?: return readings
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return readings
        if (activeInternalField() != null || !prefs.suggestion.autoCorrect.get()) return readings
        // The decoder's own spelling has to stay one tap away, in the strip.
        if (!nlpManager.wordSuggestionsWanted() || !prefs.smartbar.enabled.get()) return readings
        val prev = glideSpot()
        if (prev.isEmpty()) return readings
        val twin = nlpManager.glideTwinNow(top, prev)?.takeIf { it != top } ?: return readings
        if (PersonalWords.rules.value.isBlockedAt(top, twin, prev)) return readings
        return listOf(twin, top) + readings.drop(1).filter { it != twin }
    }

    /**
     * A glided [word] (the dictionary's spelling) in the case it is written in, for the word itself and for
     * its alternatives in the strip.
     *
     * English `i'm`, `i'll`, `i've`, `i'd` are in the dictionary in lower case, and a glide never passes
     * through Space, where a typed word gets its capital I: the same rule is asked here
     * ([LatinLanguageProvider.standaloneCapitalizationIn]), on the terms the typed path asks it on (not with
     * auto-capitalisation off, not in a correction box or a password field). The same rule capitalises English
     * days, months, names and places (`monday` → Monday), unless the user keeps the word as typed
     * ([keepsTypedCase]) or the field is no place for it ([nameCapitalOffHere]: a user name, e-mail or web
     * address). Then the shift state ([fixCase]).
     *
     * [startsSentence] is [glideStartsSentence]'s answer; a caller casing several words of one glide asks
     * it once and hands it in, because it reads the text before the cursor each time.
     */
    fun glideCase(word: String, startsSentence: Boolean = glideStartsSentence()): String {
        val spelled = if (prefs.correction.autoCapitalization.get() && !isVerbatimField() &&
            activeState.keyVariation != KeyVariation.PASSWORD
        ) {
            LatinLanguageProvider.standaloneCapitalizationIn(word, subtypeManager.activeSubtype.primaryLocale.language)
                ?.takeUnless { keepsTypedCase(word, it) || nameCapitalOffHere(word, it, wordInText = false) }
                ?: word
        } else {
            word
        }
        return if (startsSentence) {
            spelled.titlecase(subtypeManager.activeSubtype.primaryLocale)
        } else {
            fixCase(spelled)
        }
    }

    /**
     * Whether a glide written now starts a sentence that the shift state cannot show yet: the text ends in
     * `.`, `?` or `!` with no space typed, and the glide writes that space itself. [reevaluateInputShiftState]
     * only sees a sentence start once the space stands, so `Hello.` and a glide used to give `Hello. world`.
     * Decided by the rule the typed path uses, asked as if the space were there already, and on the same
     * terms (auto-capitalisation on, a language with capitals). A shift the user or the field already set is
     * left to [fixCase].
     */
    fun glideStartsSentence(): Boolean {
        if (activeState.inputShiftState != InputShiftState.UNSHIFTED) return false
        if (!prefs.correction.autoCapitalization.get() ||
            !subtypeManager.activeSubtype.primaryLocale.supportsCapitalization
        ) {
            return false
        }
        // One of the keyboard's own fields takes the glide ([appendToActiveSearch]), with a space in front
        // unless the field is empty or ends in one already.
        val typedInField = activeInternalField()?.let(::fieldText)?.let { it.text.substring(0, it.cursor) }
        return if (typedInField != null) {
            typedInField.isNotEmpty() && !typedInField.last().isWhitespace() &&
                TranslateBarController.startsSentence("$typedInField ")
        } else {
            editorInstance.gestureStartsCapitalized()
        }
    }

    /**
     * Changes a word to the current case.
     * eg if [KeyboardState.isUppercase] is true, abc -> ABC
     *    if [caps]     is true, abc -> Abc
     *    otherwise            , abc -> abc
     */
    fun fixCase(word: String): String {
        return when(activeState.inputShiftState) {
            InputShiftState.CAPS_LOCK -> {
                word.uppercase(subtypeManager.activeSubtype.primaryLocale)
            }
            InputShiftState.SHIFTED_MANUAL, InputShiftState.SHIFTED_AUTOMATIC -> {
                word.titlecase(subtypeManager.activeSubtype.primaryLocale)
            }
            else -> word
        }
    }

    /**
     * Handles [KeyCode] arrow and move events, behaves differently depending on text selection.
     */
    fun handleArrow(code: Int, count: Int = 1) {
        // While one of the keyboard's own fields has the keys, the cursor that moves is its own (#424).
        if (fieldTakesKeys) {
            moveFieldCursor(code, count)
            return
        }
        handleEditorArrow(code, count)
    }

    private fun handleEditorArrow(code: Int, count: Int) = editorInstance.apply {
        val isShiftPressed = activeState.isManualSelectionMode || inputEventDispatcher.isPressed(KeyCode.SHIFT)
        val content = activeContent
        val selection = content.selection
        when (code) {
            KeyCode.ARROW_LEFT -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, meta(shift = isShiftPressed), count)
            }
            KeyCode.ARROW_RIGHT -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, meta(shift = isShiftPressed), count)
            }
            KeyCode.ARROW_UP -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_UP, meta(shift = isShiftPressed), count)
            }
            KeyCode.ARROW_DOWN -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, meta(shift = isShiftPressed), count)
            }
            KeyCode.MOVE_START_OF_PAGE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_UP, meta(alt = true, shift = isShiftPressed), count)
            }
            KeyCode.MOVE_END_OF_PAGE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN, meta(alt = true, shift = isShiftPressed), count)
            }
            KeyCode.MOVE_START_OF_LINE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = true
                    activeState.isManualSelectionModeEnd = false
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT, meta(alt = true, shift = isShiftPressed), count)
            }
            KeyCode.MOVE_END_OF_LINE -> {
                if (!selection.isSelectionMode && activeState.isManualSelectionMode) {
                    activeState.isManualSelectionModeStart = false
                    activeState.isManualSelectionModeEnd = true
                }
                sendDownUpKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT, meta(alt = true, shift = isShiftPressed), count)
            }
        }
    }

    /**
     * Handles a [KeyCode.CLIPBOARD_SELECT] event.
     */
    private fun handleClipboardSelect() {
        val activeSelection = editorInstance.activeContent.selection
        activeState.isManualSelectionMode = if (activeSelection.isSelectionMode) {
            if (activeState.isManualSelectionMode && activeState.isManualSelectionModeStart) {
                editorInstance.setSelection(activeSelection.start, activeSelection.start)
            } else {
                editorInstance.setSelection(activeSelection.end, activeSelection.end)
            }
            false
        } else {
            !activeState.isManualSelectionMode
        }
    }

    /**
     * A snippet that has just been expanded, kept until the next keystroke that edits (Shift and the layer
     * keys do not, see [CorrectionUndo.keepsUndo]) so the next backspace can
     * put the shortcut back (issue #283). [inserted] is what stands in the editor now, [replaced] what
     * the user had typed — both including the boundary character that triggered the expansion.
     */
    private data class SnippetExpansion(val inserted: String, val replaced: String)

    private var pendingExpansion: SnippetExpansion? = null

    /**
     * An auto-correction that has just been applied, kept until the next keystroke that edits (as
     * [pendingExpansion]) so the next backspace can put the typed word back (issue #295). [inserted] is
     * the word that now stands, [replaced] what was actually typed. [fromGlide] marks a glided word whose
     * backspace takes an added ending off instead ([CorrectionUndo.glideUndoTarget]).
     *
     * Only ever armed for a *silent* correction. Tapping a suggestion in the strip is a decision the
     * user made and does not want undone by a backspace they meant for the letter before it.
     */
    private data class AutoCorrection(
        val inserted: String,
        val replaced: String,
        val fromGlide: Boolean = false,
        /** TypeBetter: a My correction made to a glided word, which has no space after it yet. */
        val glidedFix: Boolean = false,
        /**
         * TypeBetter: for a word fixed once the next one was typed ([lookBackAtWordBefore]), where [inserted]
         * and [replaced] span both words: the word as typed and as fixed, which is what an undo learns from.
         */
        val typedWord: String? = null,
        val fixedWord: String? = null,
        /**
         * TypeBetter: the word in front of the corrected one ([com.typebetter.personal.ContextBlocks.wordBefore]),
         * the spot the ↶ chip blocks the correction in. Null: no chip for this one (a shortened glide, `i` → I).
         */
        val wordBefore: String? = null,
        /**
         * TypeBetter: the text just in front of the corrected word when it was written ([textInFrontOf]), so the ↶
         * chip only acts while the cursor still stands right behind this very correction ([chipStillHere]).
         */
        val front: String? = null,
        /** TypeBetter: [front] was the whole text in front of the correction (it stood at the start of the field). */
        val frontIsStart: Boolean = false,
        /**
         * TypeBetter: only the ↶ chip may take it back, not Backspace: a fix inside a dictation ([offerDictationUndo]),
         * where the Backspace after it is meant for the end of the text, not for a word some way back.
         */
        val chipOnly: Boolean = false,
        /**
         * TypeBetter: a [chipOnly] correction of a typed word that a glide was written behind
         * ([armUndoBehindGlide]): an autocorrect like any other, so taking it back counts as an undo of one.
         */
        val behindGlide: Boolean = false,
        /**
         * TypeBetter: the rule that made it ([com.typebetter.personal.CorrectionRule]), so taking it back counts
         * against that rule. Null where no rule chose a word (`i` → I, a shortened glide).
         */
        val rule: com.typebetter.personal.CorrectionRule? = null,
    )

    /**
     * TypeBetter: the glided word whose My correction Backspace just took back. A glided word has no space
     * after it, so it is still the word being composed, and the Space that follows would correct it again
     * at once. That one end of word leaves it as it is.
     */
    private var keepAsGlided: String? = null

    private var pendingAutoCorrection: AutoCorrection? = null

    /**
     * The word a glide was shortened to by its backspace (`needed` → `need`), while "Always delete word"
     * is on: the backspace after that still deletes the whole word, as it would have straight after the
     * glide. Same lifetime as [pendingAutoCorrection].
     */
    private var pendingGlideWord: String? = null

    /**
     * The cursor position when a key that keeps the undos ([CorrectionUndo.keepsUndo]) was first let
     * through, or null when none was. The undos only act while the cursor is still there.
     */
    private var undoCursorAtKeep: Int? = null

    /** Whether the cursor moved after a Shift or layer key kept the undos, which then must not act. */
    private fun cursorMovedSinceKeep(): Boolean {
        val kept = undoCursorAtKeep ?: return false
        return editorInstance.activeContent.selection.end != kept
    }

    /**
     * The silent correction the last finished word ended in, until another word finishes (issue #428):
     * a punctuation mark typed behind it swallows the space the correction was confirmed with.
     *
     * Deliberately not [pendingAutoCorrection], whose life is too short for this: it ends with the `?`
     * or `!` itself, while the space in front of the cursor is still the correction's.
     *
     * Proves itself against the editor ([boundaryAfter]) before it is used, so it only has to be let go
     * where a word ends some other way — [endOfWord] without a correction, a candidate, a glide — or
     * where the correction itself is taken back.
     */
    private var lastWordCorrection: AutoCorrection? = null

    /**
     * Expands a typed snippet trigger (issue #283): if the word right before the cursor is a shortcut
     * of a `[snippet]` prompt, it is replaced by that snippet plus [boundary] — the space, punctuation
     * mark or line break that ended the word. Returns true when that happened, in which case the caller
     * is done: the boundary character has already been written.
     *
     * Writing the boundary here rather than letting the normal path append it afterwards is deliberate.
     * The replacement goes straight to the InputConnection, so the cached editor content is one step
     * behind for a moment, and `commitChar`'s auto-space logic would decide on stale text.
     */
    /**
     * The snippet trigger standing before the cursor, or null when there is none — the question
     * [expandSnippet] asks before it acts, split out so [handleEnter] can ask it *without* acting.
     *
     * Never in a password field, and never while something is selected (the selection is what the user
     * means to replace, not the word before it).
     */
    private fun pendingSnippetTrigger(): String? {
        if (SnippetTriggers.isEmpty) return null
        if (activeState.keyVariation == KeyVariation.PASSWORD) return null
        val content = editorInstance.activeContent
        if (content.selection.isSelectionMode) return null
        val token = SnippetTriggers.triggerCandidate(content.textBeforeSelection) ?: return null
        return token.takeIf { SnippetTriggers.bodyFor(it) != null }
    }

    private fun expandSnippet(boundary: String): Boolean {
        val token = pendingSnippetTrigger() ?: return false
        val body = SnippetTriggers.bodyFor(token) ?: return false

        val inserted = body + boundary
        val replaced = token + boundary
        TouchTrace.reset() // the word is gone, and with it its tap evidence (issue #242)
        editorInstance.autoSpace.setInactive()
        editorInstance.phantomSpace.setInactive()
        // Not written (#39): the boundary is then typed as usual and nothing is armed to undo.
        if (!editorInstance.replaceTextBeforeCursor(token.length, inserted)) return false
        pendingExpansion = SnippetExpansion(inserted = inserted, replaced = replaced)
        return true
    }

    /**
     * Undoes the snippet expansion of the previous keystroke, if the editor still ends exactly in what
     * was inserted. Returns true when the backspace was consumed by putting the shortcut back.
     */
    /**
     * Puts back the word the previous keystroke auto-corrected away, if the editor still ends in what
     * the correction wrote. Returns true when the backspace was spent on that instead of deleting.
     *
     * The boundary that triggered the correction — the space or punctuation mark typed after it — is
     * kept: the point is to take back a word that was changed for you, not to undo your own keystroke.
     * A second backspace then deletes normally, because this only ever fires once.
     */
    /**
     * The boundary character standing after [correction]'s word, "" when there is none, or null when
     * the editor no longer ends in the corrected word at all and nothing may be assumed about it.
     *
     * A correction is written as `word` on the punctuation path and as `word ` on the space path, and
     * the cached text before the cursor is capped, so only the tail is compared — the same reasoning as
     * in [undoSnippetExpansion].
     */
    private fun boundaryAfter(correction: AutoCorrection): String? {
        val content = editorInstance.activeContent
        if (content.selection.isSelectionMode) return null
        // A fix of the word before ([lookBackAtWordBefore]) was written straight to the editor and may change
        // the length of the text, so the cached content can still read the old words: ask the editor.
        val before = if (correction.typedWord != null) {
            editorInstance.textBeforeCursorFromEditor(TAIL_MATCH_LENGTH + 1) ?: return null
        } else {
            content.textBeforeSelection
        }
        return CorrectionUndo.boundaryAfter(before, correction.inserted, TAIL_MATCH_LENGTH)
    }

    private fun undoAutoCorrection(): Boolean {
        val correction = pendingAutoCorrection ?: return false
        if (correction.chipOnly) {
            // Backspace edits the text: the dictation's chip goes, and the key deletes as usual.
            pendingAutoCorrection = null
            PersonalWords.dropUndoChip()
            return false
        }
        return takeBackCorrection(correction, byChip = false)
    }

    /**
     * TypeBetter: text was written without a key (a dictation landed): whatever correction could be taken back
     * before is behind it now, and its ↶ chip goes. [offerDictationUndo] then shows the new one, if any.
     */
    fun forgetUndoForNewText() {
        if (pendingAutoCorrection != null) PersonalWords.dropUndoChip()
        PersonalWords.dropAnchoredOffers()
        pendingAutoCorrection = null
        lastWordCorrection = null
    }

    /**
     * TypeBetter (stage 2): a dictation just landed and a fix changed [heard] into [written] in it, [tail] being the
     * text from that word to the end of the dictation, which the field must still end in. Shows the ↶ chip for it:
     * a tap puts [heard] back (the rest of [tail] stays) and blocks the fix after [wordBefore], in dictation and
     * typing alike. Too far back in a long dictation ([MAX_DICTATION_UNDO_TAIL]), or the field no longer ends in the
     * dictation: no chip.
     */
    fun offerDictationUndo(tail: String, heard: String, written: String, wordBefore: String) {
        forgetUndoForNewText()
        if (tail.length > MAX_DICTATION_UNDO_TAIL || !tail.startsWith(written) || heard == written) return
        if (activeInternalField() != null) return
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return
        if (editorInstance.activeContent.selection.isSelectionMode) return
        val asked = tail.length + CONTEXT_PROOF + 1
        val got = editorInstance.textBeforeCursorFromEditor(asked) ?: return
        if (!got.endsWith(tail)) return
        val front = got.dropLast(tail.length).takeLast(CONTEXT_PROOF)
        pendingExpansion = null
        pendingGlideWord = null
        undoCursorAtKeep = null
        usageTakenBackForFix = null
        val correction = AutoCorrection(
            inserted = tail,
            replaced = heard + tail.substring(written.length),
            typedWord = heard,
            fixedWord = written,
            wordBefore = wordBefore,
            front = front,
            frontIsStart = got.length < asked,
            chipOnly = true,
        )
        pendingAutoCorrection = correction
        showUndoChip(correction)
    }

    /**
     * Puts back what [correction] replaced, for Backspace ([undoAutoCorrection]) or the ↶ chip ([byChip],
     * [undoCorrectionFromChip]). The two differ only in what is learned: the chip also blocks the correction after
     * the same word in front ([PersonalWords.onChipUndo]).
     */
    private fun takeBackCorrection(correction: AutoCorrection, byChip: Boolean): Boolean {
        pendingAutoCorrection = null
        lastWordCorrection = null
        PersonalWords.dropUndoChip()
        if (cursorMovedSinceKeep()) return false
        // Backspace asks for the proof the ↶ chip always asked for (it has checked already): the cursor still
        // stands right behind this very correction, in the text it was written in. A tap elsewhere changes no
        // key state, and "the text ends in the corrected word" alone also holds behind an earlier `the`, or
        // behind `breathe`, which the backspace then rewrote.
        if (!byChip && correction.front != null && !chipStillHere(correction)) return false
        val boundary = boundaryAfter(correction) ?: return false
        // Behind a glide, the glided word stays as the glide left it: composing, and owed its space.
        val keptGlide = correction.behindGlide && boundary.isEmpty() &&
            editorInstance.restoreBehindGesture(correction.inserted, correction.replaced)
        if (!keptGlide && !editorInstance.replaceTextBeforeCursor(
                correction.inserted.length + boundary.length,
                correction.replaced + boundary,
            )
        ) return false
        if (correction.behindGlide) {
            // What is remembered about the glided word (for its use, or a later change of it by hand) names
            // where it stood: it moves with the text in front of it.
            val shift = correction.replaced.length - correction.inserted.length
            fun reanchored(g: AutoFixed?): AutoFixed? =
                g?.let { old -> textInFrontOf(old.start + shift)?.let { front -> old.copy(start = old.start + shift, before = front) } }
            // Only where the glide was kept: the fallback write is not in the known text yet, so nothing can be
            // re-anchored against it, and the glided word is simply no longer followed.
            lastGlided = if (keptGlide) reanchored(lastGlided) else null
            pendingGlideUsage = if (keptGlide) reanchored(pendingGlideUsage) else null
            pendingGlideFix = null
            // The glided word is not judged as a typed one at the next Space (the strip is no longer the glide's).
            if (keptGlide) keepAsGlided = CorrectionUndo.wordAtEnd(correction.replaced).takeIf { it.isNotEmpty() }
        }
        // A name's capital taken back: once the lower case is kept (the next key that writes), that name stays as
        // typed until the keyboard restarts ([keepsTypedCase]). A second Backspace (only meant to swap the space)
        // drops it ([nameUndoneAwaitingKeep]).
        nameUndoneAwaitingKeep = if (correction.typedWord == null && isNameCapital(correction.replaced, correction.inserted)) {
            NameUndone(nameStem(correction.replaced), tail = correction.replaced + boundary, wordOpen = boundary.isEmpty())
        } else {
            null
        }
        // The restored word is the user's own spelling again; nothing about the taps that produced it
        // still describes what is in the editor (issue #242).
        TouchTrace.reset()
        // …and taking a correction back is the plainest thing a user can say about a word: *that spelling
        // was intended* (issue #318). It counts double, and it bypasses the slip reasoning, which would
        // otherwise reject it for certain — a word restored from a correction is one cheap edit from a
        // dictionary word by construction, which is exactly what that reasoning treats as a typo.
        val restored = correction.typedWord ?: correction.replaced.trim()
        // Usage ranking: a next-word fix took back the use of the word it replaced; the user just kept that word.
        usageTakenBackForFix?.takeIf { it == correction.typedWord }?.let { nlpManager.noteWordUsage(it, wordsAlreadyCounted = 1) }
        usageTakenBackForFix = null
        if (correction.glidedFix) keepAsGlided = restored
        // A dictation fix is not counted as an autocorrect, so taking one back is not counted as an undo of one.
        if (!correction.fromGlide && (!correction.chipOnly || correction.behindGlide)) countUndone(correction.rule)
        if (correction.chipOnly && !correction.behindGlide) {
            dev.patrickgold.florisboard.dictate.DictateController.onDictationTextRestored(correction.inserted, correction.replaced)
        }
        // A glide shortened to the decoder's other choice (`needed` → `need`) is not a rejected
        // correction: no rule was applied, and the restored word was never typed, so nothing is learned.
        // The word now stands as if typed: the next letter continues it, and the next backspace deletes a
        // letter, or the whole word with "Always delete word" on (pendingGlideWord), as it would have
        // straight after the glide.
        if (correction.fromGlide) {
            editorInstance.phantomSpace.setInactive()
            pendingGlideWord = correction.replaced.takeIf { prefs.glide.immediateBackspaceDeletesWord.get() }
            lastTypedWord = null
            return true
        }
        // TypeBetter: offer "+ word" at once, and after the second undo of the same correction
        // "Don't fix", which saves it as Never change.
        // Nothing is recorded in incognito mode or a password field, same as the "+ word" offer.
        if (restored.isNotEmpty() && !activeState.isIncognitoMode && activeState.keyVariation != KeyVariation.PASSWORD) {
            // With word learning off, the undo is not counted or saved (the keyboard remembers nothing typed).
            val corrected = correction.fixedWord ?: correction.inserted.trim()
            val spot = correction.wordBefore
            if (byChip && spot != null) {
                PersonalWords.onChipUndo(
                    restored, corrected, spot, remember = prefs.wordLearningIsOn,
                    atWord = if (boundary.isEmpty()) CorrectionUndo.wordAtEnd(correction.replaced) else "",
                )
                // The chip can be tapped only to get the letters back and fix them by hand: the word becomes the
                // user's own once they go on with it, like after Backspace. Not for a dictation fix (never typed).
                if (!correction.chipOnly) {
                    undoneAwaitingKeep = UndoneCorrection(
                        restored, corrected, spot, wordOpen = boundary.isEmpty(), tail = correction.replaced + boundary,
                        counted = true,
                    )
                } else if (correction.behindGlide) {
                    // The typed word has the glided word behind it, so it is closed: whatever key comes next with
                    // this text still standing kept it.
                    undoneAwaitingKeep = UndoneCorrection(
                        restored, corrected, spot, wordOpen = false, tail = correction.replaced + boundary,
                        counted = true,
                    )
                }
            } else {
                PersonalWords.onCorrectionUndone(restored, corrected, remember = prefs.wordLearningIsOn)
                // Whether the word is kept shows at the next key. Same corrections as the ↶ chip (chipFor).
                if (chipFor(correction) != null && spot != null) {
                    undoneAwaitingKeep = UndoneCorrection(
                        restored, corrected, spot, wordOpen = boundary.isEmpty(), tail = correction.replaced + boundary,
                    )
                }
            }
        }
        if (restored.isNotEmpty()) {
            nlpManager.learnFinishedWord(
                word = restored,
                origin = WordOrigin.TYPED,
                tapPoints = null,
                weight = WordLearningGate.REJECTION_WEIGHT,
                trustedByUser = true,
                // Behind a glide the strip is left to the glided word.
                refreshStrip = !correction.behindGlide,
            )
        }
        lastTypedWord = null
        return true
    }

    /**
     * The backspace after a glide was shortened ([pendingGlideWord]) deletes that word whole, when
     * "Always delete word" is on. Asks the editor itself: the shortening was written straight to it, so
     * the cached text may still read the longer word.
     */
    private fun deleteShortenedGlideWord(): Boolean {
        val word = pendingGlideWord ?: return false
        pendingGlideWord = null
        if (cursorMovedSinceKeep()) return false
        if (editorInstance.activeContent.selection.isSelectionMode) return false
        // The word and the character in front of it: a write that skipped onInputKeyUp (a paste from the
        // clipboard panel) may end in the same letters inside a longer word, and half a word is never deleted.
        val before = editorInstance.textBeforeCursorFromEditor(word.length + 1) ?: return false
        if (!before.endsWith(word)) return false
        if (before.length > word.length && before.first().isLetterOrDigit()) return false
        if (!editorInstance.replaceTextBeforeCursor(word.length, "")) return false
        TouchTrace.reset()
        lastTypedWord = null
        return true
    }

    private fun undoSnippetExpansion(): Boolean {
        val expansion = pendingExpansion ?: return false
        pendingExpansion = null
        if (cursorMovedSinceKeep()) return false
        val content = editorInstance.activeContent
        if (content.selection.isSelectionMode) return false
        // Only the last stretch is compared: the cached text before the cursor is capped, so a snippet
        // longer than that would never match in full. Deleting past the cache is fine, that goes to the
        // editor itself.
        if (!content.textBeforeSelection.endsWith(expansion.inserted.takeLast(TAIL_MATCH_LENGTH))) return false
        return editorInstance.replaceTextBeforeCursor(expansion.inserted.length, expansion.replaced)
    }

    private fun revertPreviouslyAcceptedCandidate() {
        editorInstance.phantomSpace.candidateForRevert?.let { candidateForRevert ->
            candidateForRevert.sourceProvider?.let { sourceProvider ->
                scope.launch {
                    sourceProvider.notifySuggestionReverted(
                        subtype = subtypeManager.activeSubtype,
                        candidate = candidateForRevert,
                    )
                }
            }
        }
    }

    /**
     * Handles a [KeyCode.DELETE] event.
     */
    private fun handleBackwardDelete(unit: OperationUnit) {
        // TypeBetter: a second Backspace after an undo is deleting the word, not keeping it (also a held key).
        undoneAwaitingKeep = null
        nameUndoneAwaitingKeep = null
        if (inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
            return handleForwardDelete(unit)
        }
        activeState.batchEdit {
            it.isManualSelectionMode = false
            it.isManualSelectionModeStart = false
            it.isManualSelectionModeEnd = false
        }
        revertPreviouslyAcceptedCandidate()
        // A backspace straight after a snippet expanded puts the shortcut back instead of deleting
        // (issue #283). A second one then deletes normally.
        if (undoSnippetExpansion()) {
            undoCursorAtKeep = null
            TouchTrace.reset()
            return
        }
        // And straight after an auto-correction it puts the typed word back (issue #295), which is the
        // fastest way out of a correction you did not want. A second one then deletes normally.
        if (undoAutoCorrection()) {
            undoCursorAtKeep = null
            return
        }
        // Before the glided word can go whole: a word deleted and glided again is a fix too.
        noteWordBeforeBackspace()
        if (deleteShortenedGlideWord()) {
            undoCursorAtKeep = null
            return
        }
        undoCursorAtKeep = null
        // Keep the tap evidence aligned with the word: a single-character backspace drops the last tap,
        // anything coarser (a whole word) invalidates the trace entirely (issue #242).
        if (unit == OperationUnit.CHARACTERS) {
            TouchTrace.pop()
        } else {
            TouchTrace.reset()
            // Not a retraction of the word for learning purposes (issue #318). There used to be an
            // "unlearn what you just deleted" hook here, and the device test showed it was theatre: it
            // only fires for KeyCode.DELETE_WORD, which is neither the default swipe action nor the one
            // that works — "delete words precisely" deletes by *selecting* and never reaches this path,
            // so the hook was unreachable in practice while looking like a feature. Taking a word back is
            // the long-press on its suggestion and the Learned words screen, both of which are deliberate.
            // Deleting a word right after typing it is usually editing this text, not a statement about
            // your vocabulary — and promotion needs three sightings, so there is room to change your mind.
            lastTypedWord = null
        }
        editorInstance.deleteBackwards(unit)
    }

    /**
     * Handles a [KeyCode.FORWARD_DELETE] event.
     */
    private fun handleForwardDelete(unit: OperationUnit) {
        activeState.batchEdit {
            it.isManualSelectionMode = false
            it.isManualSelectionModeStart = false
            it.isManualSelectionModeEnd = false
        }
        revertPreviouslyAcceptedCandidate()
        editorInstance.deleteForwards(unit)
    }

    /**
     * Handles a [KeyCode.ENTER] event.
     */
    private fun handleEnter() {
        // Enter ends a word too, and in a chat app it is the *usual* way to end the last one (issue
        // #375): a word typed on its own line was never counted, never paired with its predecessor and
        // therefore never learned, however often it was typed. Reported as "six sightings, still 1×".
        //
        // Where Enter sends, searches or moves on, only [offerFinishedWordForLearning] runs, not
        // [endOfWord]: the latter would also apply the pending auto-correction, silently rewriting the last
        // word in the instant it is sent. A plain new line sends nothing, so there it does.
        //
        // A pending snippet trigger is skipped for the same reason the space path skips it: there,
        // `expandSnippet` runs before `endOfWord` and the trigger never reaches the vocabulary (issue
        // #283). A shortcut somebody invented is not a word they typed.
        val info = editorInstance.activeInfo
        val isShiftPressed = inputEventDispatcher.isPressed(KeyCode.SHIFT)
        if (pendingSnippetTrigger() == null) {
            if (isPlainNewLine(info, isShiftPressed)) {
                // Nothing is sent, so the last word of the line is fixed as at Space (TypeBetter).
                val standaloneCapitalization = pendingStandaloneCapitalization()
                if (endOfWord() == null) applyStandaloneCapitalization(standaloneCapitalization)
            } else {
                offerFinishedWordForLearning()
                learnFinishedHandFix() // a fix to the last word before Enter sends it
            }
        }
        TouchTrace.reset() // word boundary (issue #242)
        if (editorInstance.tryPerformEnterCommitRaw()) {
            return
        }
        if (info.imeOptions.flagNoEnterAction || info.inputAttributes.flagTextMultiLine && isShiftPressed) {
            if (expandSnippet("\n")) return
            editorInstance.performEnter()
        } else {
            when (val action = info.imeOptions.action) {
                ImeOptions.Action.DONE,
                ImeOptions.Action.GO,
                ImeOptions.Action.NEXT,
                ImeOptions.Action.PREVIOUS,
                ImeOptions.Action.SEARCH,
                ImeOptions.Action.SEND -> {
                    // Deliberately no snippet expansion here (issue #283): this Enter submits the field,
                    // so expanding would insert the block and send it in the same keystroke, unread.
                    editorInstance.performEnterAction(action)
                }
                else -> {
                    if (expandSnippet("\n")) return
                    editorInstance.performEnter()
                }
            }
        }
    }

    /**
     * TypeBetter: whether this Enter only starts a new line in a multi-line field, as [handleEnter] goes on to
     * decide: not an Enter that sends, searches or moves on, and not one for a terminal.
     */
    private fun isPlainNewLine(info: FlorisEditorInfo, isShiftPressed: Boolean): Boolean {
        if (!info.inputAttributes.flagTextMultiLine || info.isRawInputEditor) return false
        // Chinese input: Enter commits the letters as typed ([EditorInstance.tryPerformEnterCommitRaw]).
        if (subtypeManager.activeSubtype.primaryLocale.language.startsWith("zh")) return false
        if (info.imeOptions.flagNoEnterAction || isShiftPressed) return true
        return when (info.imeOptions.action) {
            ImeOptions.Action.DONE,
            ImeOptions.Action.GO,
            ImeOptions.Action.NEXT,
            ImeOptions.Action.PREVIOUS,
            ImeOptions.Action.SEARCH,
            ImeOptions.Action.SEND -> false
            else -> true
        }
    }

    /**
     * Handles a [KeyCode.ENTER_KEY_PRESS] event: Enter as a key press, never as a typed line break or the
     * field's IME action (see [EditorInstance.performEnterKeyPress]). The word before it is offered for
     * learning as [handleEnter] does; no snippet expands, since this Enter is meant to run the line.
     */
    private fun handleEnterKeyPress() {
        if (pendingSnippetTrigger() == null) {
            offerFinishedWordForLearning()
            learnFinishedHandFix()
        }
        TouchTrace.reset() // word boundary (issue #242)
        editorInstance.performEnterKeyPress()
    }

    /**
     * Handles a [KeyCode.LANGUAGE_SWITCH] event. Also handles if the language switch should cycle
     * FlorisBoard internal or system-wide.
     */
    private fun handleLanguageSwitch() {
        // With a single language there is nothing to cycle, and the switch would do nothing at all. The
        // stock globe is hidden then, but a globe the user placed on their own bottom row (Keys & buttons)
        // is not, so it moves on to the next keyboard app, as the quick action already does (issue #200).
        if (subtypeManager.subtypes.size < 2) {
            FlorisImeService.switchToNextInputMethod()
            return
        }
        when (prefs.keyboard.utilityKeyAction.get()) {
            UtilityKeyAction.DYNAMIC_SWITCH_LANGUAGE_EMOJIS,
            UtilityKeyAction.EMOJIS_AND_SWITCH_LANGUAGE,
            UtilityKeyAction.SWITCH_LANGUAGE -> subtypeManager.switchToNextSubtype()
            // The utility key is explicitly configured to jump to the next keyboard app, so honour that.
            UtilityKeyAction.SWITCH_KEYBOARD_APP -> FlorisImeService.switchToNextInputMethod()
            // Remaining cases (utility key set to emojis / disabled) can only reach here via the Smartbar
            // "Switch language" quick action — which should switch language regardless of the utility-key
            // setting. Cycle the configured layouts when there is more than one, and only fall back to the
            // next keyboard app when there is nothing to cycle (issue #200).
            else -> if (subtypeManager.subtypes.size >= 2) {
                subtypeManager.switchToNextSubtype()
            } else {
                FlorisImeService.switchToNextInputMethod()
            }
        }
    }

    /**
     * Handles a [KeyCode.SHIFT] down event.
     */
    private fun handleShiftDown(data: KeyData) {
        // Gboard-style: when text is selected, Shift cycles the selection's capitalization
        // (Title case → UPPERCASE → lowercase → …) and keeps it selected, instead of toggling the shift state.
        if (cycleSelectionCapitalization()) return
        val prefs = prefs.keyboard.capitalizationBehavior
        when (prefs.get()) {
            CapitalizationBehavior.CAPSLOCK_BY_DOUBLE_TAP -> {
                if (inputEventDispatcher.isConsecutiveDown(data)) {
                    activeState.inputShiftState = InputShiftState.CAPS_LOCK
                } else {
                    if (activeState.inputShiftState == InputShiftState.UNSHIFTED) {
                        activeState.inputShiftState = InputShiftState.SHIFTED_MANUAL
                    } else {
                        activeState.inputShiftState = InputShiftState.UNSHIFTED
                    }
                }
            }
            CapitalizationBehavior.CAPSLOCK_BY_CYCLE -> {
                activeState.inputShiftState = when (activeState.inputShiftState) {
                    InputShiftState.UNSHIFTED -> InputShiftState.SHIFTED_MANUAL
                    InputShiftState.SHIFTED_MANUAL -> InputShiftState.CAPS_LOCK
                    InputShiftState.SHIFTED_AUTOMATIC -> InputShiftState.UNSHIFTED
                    InputShiftState.CAPS_LOCK -> InputShiftState.UNSHIFTED
                }
            }
        }
    }

    /**
     * Handles a [KeyCode.SHIFT] up event.
     */
    private fun handleShiftUp(data: KeyData) {
        if (activeState.inputShiftState != InputShiftState.CAPS_LOCK && !inputEventDispatcher.isAnyPressed() &&
            !inputEventDispatcher.isUninterruptedEventSequence(data)) {
            activeState.inputShiftState = InputShiftState.UNSHIFTED
        }
    }

    /**
     * Gboard-style Shift-on-selection: if there is a non-empty text selection, cycle its capitalization
     * (Title case → UPPERCASE → lowercase → …), keep it selected, and report that Shift was consumed. Handy
     * for fixing a name/word the dictation mis-cased without repositioning the cursor.
     */
    private fun cycleSelectionCapitalization(): Boolean {
        val content = editorInstance.activeContent
        val selection = content.selection
        if (selection.isNotValid || !selection.isSelectionMode) return false
        val selected = content.selectedText
        if (selected.isEmpty() || selected.none { it.isLetter() }) return false
        val locale = subtypeManager.activeSubtype.primaryLocale
        val next = nextCapitalization(selected, locale)
        if (next != selected) {
            val start = selection.start
            editorInstance.commitTextRaw(next)
            editorInstance.setSelection(start, start + next.length)
        }
        return true
    }

    /** Next state in the Title → UPPER → lower cycle for [text] (falls back to Title for mixed input). */
    private fun nextCapitalization(text: String, locale: FlorisLocale): String {
        val lower = text.lowercase(locale)
        val upper = text.uppercase(locale)
        val title = titlecaseWords(text, locale)
        return when {
            text == upper && upper != lower -> lower
            text == title && title != upper -> upper
            text == lower -> title
            else -> title
        }
    }

    /** Capitalizes the first letter of every whitespace-separated word and lowercases the rest. */
    private fun titlecaseWords(text: String, locale: FlorisLocale): String {
        val sb = StringBuilder(text.length)
        var atWordStart = true
        for (ch in text) {
            when {
                ch.isLetter() -> {
                    sb.append(if (atWordStart) ch.toString().uppercase(locale) else ch.toString().lowercase(locale))
                    atWordStart = false
                }
                ch.isWhitespace() -> { sb.append(ch); atWordStart = true }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Handles a [KeyCode.CAPS_LOCK] event.
     */
    private fun handleCapsLock() {
        activeState.inputShiftState = InputShiftState.CAPS_LOCK
    }

    /**
     * Handles a [KeyCode.SHIFT] cancel event.
     */
    private fun handleShiftCancel() {
        activeState.inputShiftState = InputShiftState.UNSHIFTED
    }

    /**
     * Handles a hardware [KeyEvent.KEYCODE_SPACE] event. Same as [handleSpace],
     * but skips handling changing to characters keyboard and double space periods.
     */
    fun handleHardwareKeyboardSpace() {
        val candidate = endOfWord()
        // Skip handling changing to characters keyboard and double space periods
        // TODO: this is whether we commit space after selecting candidate. Should be determined by SuggestionProvider
        if (!subtypeManager.activeSubtype.primaryLocale.supportsAutoSpace &&
                candidate != null) { /* Do nothing */ } else {
            editorInstance.commitText(KeyCode.SPACE.toChar().toString())
        }
    }

    /**
     * The word that just ended together with the capital form its language insists on, or null when
     * there is nothing to do (issue #333).
     *
     * Split from [applyStandaloneCapitalization] because the two have to happen on either side of
     * [endOfWord]: the word is only readable while it is still composing, and rewriting it is only
     * safe once the correction path has declined it.
     */
    private fun pendingStandaloneCapitalization(): Pair<String, String>? {
        if (!prefs.correction.autoCapitalization.get()) return null
        // TypeBetter: "i" typed into a correction box stays "i".
        if (isVerbatimField()) return null
        if (activeState.keyVariation == KeyVariation.PASSWORD) return null
        val content = editorInstance.activeContent
        if (content.selection.isSelectionMode) return null
        val word = content.composingText
        if (word.isEmpty()) return null
        val capitalized = nlpManager.standaloneCapitalization(word) ?: return null
        if (keepsTypedCase(word, capitalized) || nameCapitalOffHere(word, capitalized, wordInText = true)) return null
        return word to capitalized
    }

    /**
     * TypeBetter: the user has said [word] stays as typed rather than becoming [capitalized] (`london` → London):
     * a Never change entry for the pair, or [word] in My words in exactly this spelling, which the "+ word" offer
     * after taking the capital back with Backspace adds, or a name whose capital Backspace took back (and kept) since the
     * keyboard started ([namesKeptLowerCase]). Read from the cached lists only: safe on the main thread.
     */
    private fun keepsTypedCase(word: String, capitalized: String): Boolean =
        nameStem(word) in namesKeptLowerCase ||
            PersonalWords.rules.value.isBlocked(word, capitalized) ||
            // The stem is what a kept undo is saved under ([PersonalWords.onCapitalKept]): `david's` keeps `david`.
            PersonalWords.rules.value.isBlocked(nameStem(word), nameStem(capitalized)) ||
            PersonalWords.myWordsCached().any { it == word }

    /**
     * TypeBetter: names whose capital the user took back with Backspace right after it was written and then kept
     * ([takeBackCorrection], [confirmUndoKept]), as typed and by their stem ([nameStem]: `david's` keeps `david`).
     * Left as typed from then on until the keyboard restarts. Memory only; the second kept undo of the same
     * name within two months is saved as a lasting rule ([PersonalWords.onCapitalKept]).
     */
    private val namesKeptLowerCase = HashSet<String>()

    /** [word] without a possessive `'s` or `’s` (`david's` → david), as [ProperNouns.capitalised] reads it. */
    private fun nameStem(word: String): String {
        for (ending in arrayOf("'s", "’s")) {
            if (word.length > ending.length && word.endsWith(ending)) return word.dropLast(ending.length)
        }
        return word
    }

    /** TypeBetter: [capitalized] is the English list's capital for [word] (`david` → David), not the pronoun `i` → I. */
    private fun isNameCapital(word: String, capitalized: String): Boolean =
        ProperNouns.capitalised(word) == capitalized

    /**
     * TypeBetter: a name's capital (`david` → David) does not belong in this field: an e-mail or web address field,
     * where `david` is likely a user name or part of an address, or a field that asked for no capitals at all (no
     * caps flag, the same fields where a sentence does not start with a capital either). The pronoun `i` is not
     * affected; it keeps its own, older terms.
     *
     * Nor right behind `@` or `#` (`@david`, `#london`): a handle or a tag, written as the user wrote it. Read from
     * the cached text before the cursor: [wordInText] is true when [word] is the composing word standing at the end
     * of it (Space, punctuation), false for a glide not yet written (the text ends where the word will go).
     */
    private fun nameCapitalOffHere(word: String, capitalized: String, wordInText: Boolean): Boolean {
        if (!isNameCapital(word, capitalized)) return false
        val variation = activeState.keyVariation
        if (variation == KeyVariation.EMAIL_ADDRESS || variation == KeyVariation.URI) return true
        val before = editorInstance.activeContent.textBeforeSelection
        val charBefore = (if (wordInText) before.removeSuffix(word) else before).lastOrNull()
        if (charBefore == '@' || charBefore == '#') return true
        return editorInstance.activeInfo.inputAttributes.capsMode == InputAttributes.CapsMode.NONE
    }

    /**
     * Writes the capital form over the word it belongs to, and arms the same one-keystroke undo every
     * other silent correction gets (issue #295): a backspace right after puts the typed spelling back,
     * which is the escape hatch for the rare place where the lowercase form was meant.
     *
     * Reached from [handleSpace], and for a name (not the pronoun) from a comma, `!`, `?`, `;` or `:`
     * ([NAME_ENDING_MARKS]). A word ended by a full stop is deliberately left alone — "i.e."
     * would otherwise become "I.e." with no way to notice in time, and the pronoun is followed by a
     * space almost every time it is written, because a verb follows it.
     *
     * True when the capital was written. Then, for a name, [wordLeftAsTyped] holds the word as it now stands, so
     * the next Space can still find it ([lookBackAtWordBefore]); the pronoun leaves it as before.
     *
     * [armUndo] off (a name ended by punctuation): no Backspace undo is armed, so the Backspace after `David,`
     * deletes the comma, as the user meant, instead of taking the capital back.
     */
    private fun applyStandaloneCapitalization(pending: Pair<String, String>?, armUndo: Boolean = true): Boolean {
        val (word, capitalized) = pending ?: return false
        // The editor has to still end in the word that was read before the boundary; if anything moved
        // in between, the safe thing is to leave the text exactly as the user left it.
        val content = editorInstance.activeContent
        if (!content.textBeforeSelection.endsWith(word)) return false
        // Where the word stands, for the Backspace that may take the capital back ([chipStillHere]).
        val front = content.textBeforeSelection.dropLast(word.length).takeLast(CONTEXT_PROOF)
        val frontIsStart = content.selection.start - word.length - front.length == 0
        if (!editorInstance.replaceTextBeforeCursor(word.length, capitalized)) return false
        if (armUndo) {
            pendingAutoCorrection = AutoCorrection(
                inserted = capitalized, replaced = word, front = front, frontIsStart = frontIsStart,
            )
            lastWordCorrection = pendingAutoCorrection
        }
        countStat(LearningStats.Event.AUTO_FIX)
        if (wordLeftAsTyped == word && isNameCapital(word, capitalized)) {
            wordLeftAsTyped = capitalized
            wordLeftAsTypedEnd += capitalized.length - word.length
        }
        return true
    }

    /**
     * Handles a [KeyCode.SPACE] event. Also handles the auto-correction of two space taps if
     * enabled by the user.
     */
    private fun handleSpace(data: KeyData) {
        // Before the auto-commit candidate: otherwise autocorrect replaces the shortcut with a "better"
        // word and there is nothing left to recognise (issue #283).
        if (expandSnippet(KeyCode.SPACE.toChar().toString())) return
        // Read while the word is still composing; applied below, once the correction path has had its
        // say and declined (issue #333).
        val standaloneCapitalization = pendingStandaloneCapitalization()
        // The word before this one, if Space left it as typed and the cursor has only moved on by its space
        // and this word since: judged again below, once this one stands.
        val wordBefore = wordLeftAsTyped?.takeIf {
            val content = editorInstance.activeContent
            content.selection.end == wordLeftAsTypedEnd + 1 + content.composingText.length
        }
        val candidate = endOfWord()
        val capitalWritten = candidate == null && applyStandaloneCapitalization(standaloneCapitalization)
        if (prefs.keyboard.spaceBarSwitchesToCharacters.get()) {
            when (activeState.keyboardMode) {
                KeyboardMode.NUMERIC_ADVANCED,
                KeyboardMode.SYMBOLS,
                KeyboardMode.SYMBOLS2 -> {
                    activeState.keyboardMode = KeyboardMode.CHARACTERS
                }
                else -> { /* Do nothing */ }
            }
        }
        if (prefs.correction.doubleSpacePeriod.get()) {
            if (inputEventDispatcher.isConsecutiveUp(data)) {
                // Both halves from the active language's punctuation rule (issue #333): the set that
                // says a sentence is already finished, and the character that finishes one.
                val terminators = nlpManager.getActivePunctuationRule().symbolsTerminatingSentence
                val text = editorInstance.run { activeContent.getTextBeforeCursor(2) }
                if (DoubleSpace.triggersOn(text, terminators)) {
                    editorInstance.deleteBackwards(OperationUnit.CHARACTERS)
                    editorInstance.commitText(
                        DoubleSpace.replacementFor(prefs.correction.doubleSpaceAction.get(), terminators),
                    )
                    return
                }
            }
        }
        // TODO: this is whether we commit space after selecting candidate. Should be determined by SuggestionProvider
        if (!subtypeManager.activeSubtype.primaryLocale.supportsAutoSpace &&
                candidate != null) { /* Do nothing */ } else {
            editorInstance.commitText(KeyCode.SPACE.toChar().toString())
        }
        // Not when this Space already fixed this word, or wrote `i` → I: one Space, one change, so the one
        // Backspace after it takes back exactly what it did. A name's capital (`Ill monday` → I'll Monday) does not
        // stop it: the look-back's undo then puts both words back as typed.
        if (candidate == null) {
            if (standaloneCapitalization == null) {
                lookBackAtWordBefore(wordBefore)
            } else if (capitalWritten && isNameCapital(standaloneCapitalization.first, standaloneCapitalization.second)) {
                lookBackAtWordBefore(wordBefore, capitalizedNext = standaloneCapitalization)
            }
        }
    }

    /**
     * TypeBetter: the word before the one Space just ended, judged again now that the word after it is
     * known ([NlpManager.nextWordFixNow], `Ill do` → I'll do, `Jt is` → It is). Only a word Space left as
     * typed ([wordLeftAsTyped]), only when the text ends in exactly that word, one space, the new word and
     * the space just written, and never with a selection. The text is read from the editor itself, not
     * from the cached content, which lags behind the commits above. Arms the same one-keystroke undo as any
     * silent correction: Backspace right after puts the word back as it was typed.
     *
     * [capitalizedNext]: the word after the anchor as typed and as this same Space capitalised it (`monday`,
     * Monday). The undo then puts that word back as typed too, so one Backspace takes back all that Space did.
     */
    private fun lookBackAtWordBefore(
        anchor: String?,
        capitalizedNext: Pair<String, String>? = null,
        mark: String? = null,
    ) {
        if (anchor.isNullOrEmpty()) return
        if (isVerbatimField() || activeState.keyVariation == KeyVariation.PASSWORD) return
        if (editorInstance.activeContent.selection.isSelectionMode) return
        // Taken back too often lately (or set so by the user): this check stays quiet ([RuleCaution]).
        if (com.typebetter.keyboard.TypeBetterSuggestions.isCareful(com.typebetter.personal.CorrectionRule.NEXT_WORD)) return
        val text = editorInstance.textBeforeCursorFromEditor(LOOK_BACK_CHARS) ?: return
        // What ended the next word: Space, or a [mark] with or without the space written after it.
        val ending = when {
            mark == null -> " "
            text.endsWith("$mark ") -> "$mark "
            text.endsWith(mark) -> mark
            else -> return
        }
        val at = NextWordCheck.locate(text.dropLast(ending.length).toString() + " ", anchor) ?: return
        val length = at.length - 1 + ending.length
        // The first dot of `a.m.` or `e.g.` ends no sentence.
        if (mark == "." && at.next.length < 2) return
        val fixed = nlpManager.nextWordFixNow(at.before, anchor, at.next) ?: return
        if (fixed == anchor) return
        // The text in front of the anchor, read from the editor like [text] (the cached content may lag here).
        val uncut = text.substring(0, text.length - length)
        val anchorFront = uncut.takeLast(CONTEXT_PROOF)
        // Taken back with the ↶ chip after this same word before: left as typed here. Read from the uncut text, so
        // a long word in front is the same word the Space path reads.
        val spot = com.typebetter.personal.ContextBlocks.wordBefore(uncut)
        if (PersonalWords.rules.value.isBlockedAt(anchor, fixed, spot)) return
        // The undo allows one character behind the fix ([CorrectionUndo.boundaryAfter]): a mark and its space
        // are two, so the mark then counts as part of the fix.
        val kept = ending.dropLast(1)
        val inserted = "$fixed ${at.next}$kept"
        val nextAsTyped = capitalizedNext?.takeIf { it.second == at.next }?.first ?: at.next
        // A mark's own space, written or still promised, is left to the editor.
        if (mark == null) {
            editorInstance.autoSpace.setInactive()
            editorInstance.phantomSpace.setInactive()
        }
        // Checked (#39): an editor that ignores the delete would otherwise get the fix written after the
        // words it was meant to replace, and an undo armed for text that is not there.
        if (!editorInstance.replaceTextBeforeCursor(length, inserted + ending.takeLast(1))) return
        countFix(com.typebetter.personal.CorrectionRule.NEXT_WORD)
        // Counted as used when Space ended it; the keyboard has now found it was a slip. Given back if the user
        // undoes the fix (see [undoAutoCorrection]).
        usageTakenBackForFix = if (takeBackUse(anchor, ANY_START, anchorFront)) anchor else null
        // The new word moved with the fix (`Ill` → I'll is one longer), so it can still be judged next Space.
        if (wordLeftAsTyped != null) wordLeftAsTypedEnd += fixed.length - anchor.length
        pendingAutoCorrection = AutoCorrection(
            inserted = inserted, replaced = "$anchor $nextAsTyped$kept", typedWord = anchor, fixedWord = fixed, wordBefore = spot,
            front = anchorFront,
            frontIsStart = anchorFront.length == uncut.length && text.length < LOOK_BACK_CHARS,
            rule = com.typebetter.personal.CorrectionRule.NEXT_WORD,
        )
        pendingAutoCorrection?.let { showUndoChip(it) }
        // [lastWordCorrection] stays as it was: it is about the word Space just ended, which still ends the text.
    }

    /**
     * Handles a [KeyCode.TOGGLE_NUMBER_ROW] event: folds the digit row away or brings it back
     * (issue #333).
     *
     * Writes to whichever level currently decides, because that is the only version of this button
     * that always does something. The row is a global preference that a subtype may overrule in either
     * direction (issue #315, see LayoutManager) — so with an overruling subtype active, flipping the
     * global setting would leave the keyboard looking exactly as it did, and the button would appear
     * broken. Clearing the subtype's choice instead would work, but silently throws away a decision the
     * user made per language; changing that same decision does not.
     */
    private suspend fun handleToggleNumberRow() {
        val subtype = subtypeManager.activeSubtype
        val override = subtype.numberRow
        if (override != null) {
            subtypeManager.modifySubtypeWithSameId(subtype.copy(numberRow = !override))
        } else {
            prefs.keyboard.numberRow.set(!prefs.keyboard.numberRow.get())
        }
    }

    /**
     * Handles a [KeyCode.TOGGLE_INCOGNITO_MODE] event.
     */
    private suspend fun handleToggleIncognitoMode() {
        prefs.suggestion.forceIncognitoModeFromDynamic.set(!prefs.suggestion.forceIncognitoModeFromDynamic.get())
        val newState = !activeState.isIncognitoMode
        activeState.isIncognitoMode = newState
        lastToastReference.get()?.cancel()
        lastToastReference = WeakReference(
            if (newState) {
                appContext.showLongToast(
                    R.string.incognito_mode__toast_after_enabled,
                    "app_name" to appContext.getString(R.string.floris_app_name),
                )
            } else {
                appContext.showLongToast(
                    R.string.incognito_mode__toast_after_disabled,
                    "app_name" to appContext.getString(R.string.floris_app_name),
                )
            }
        )
    }

    /**
     * Handles a [KeyCode.KANA_SWITCHER] event
     */
    private fun handleKanaSwitch() {
        activeState.batchEdit {
            it.isKanaKata = !it.isKanaKata
            it.isCharHalfWidth = false
        }
    }

    /**
     * Handles a [KeyCode.KANA_HIRA] event
     */
    private fun handleKanaHira() {
        activeState.batchEdit {
            it.isKanaKata = false
            it.isCharHalfWidth = false
        }
    }

    /**
     * Handles a [KeyCode.KANA_KATA] event
     */
    private fun handleKanaKata() {
        activeState.batchEdit {
            it.isKanaKata = true
            it.isCharHalfWidth = false
        }
    }

    /**
     * Handles a [KeyCode.KANA_HALF_KATA] event
     */
    private fun handleKanaHalfKata() {
        activeState.batchEdit {
            it.isKanaKata = true
            it.isCharHalfWidth = true
        }
    }

    /**
     * Handles a [KeyCode.CHAR_WIDTH_SWITCHER] event
     */
    private fun handleCharWidthSwitch() {
        activeState.isCharHalfWidth = !activeState.isCharHalfWidth
    }

    /**
     * Handles a [KeyCode.CHAR_WIDTH_SWITCHER] event
     */
    private fun handleCharWidthFull() {
        activeState.isCharHalfWidth = false
    }

    /**
     * Handles a [KeyCode.CHAR_WIDTH_SWITCHER] event
     */
    private fun handleCharWidthHalf() {
        activeState.isCharHalfWidth = true
    }

    /**
     * Opens the in-keyboard emoji search (issue #110): switches to the text keyboard so the user can type
     * a query using their own selected layout, while the search panel is shown above the Smartbar.
     */
    fun activateEmojiSearch() {
        closeTranslate()
        activeState.imeUiMode = ImeUiMode.TEXT
        startField(emojiSearchQuery)
    }

    /**
     * Opens or closes the translate bar (issue #424), which sits above the Smartbar like a search and
     * leaves the layout below for typing. Only one thing can take the keys at a time, so any open search
     * is closed first — the order in [onInputKeyUp] would otherwise decide silently which one gets them.
     */
    fun toggleTranslate() {
        if (translateQuery.value != null) {
            closeTranslate()
            return
        }
        closeEmojiSearch(returnToMedia = false)
        closeGifSearch(returnToPanel = false)
        closeStickerSearch(returnToPanel = false)
        closeClipboardSearch(returnToPanel = false)
        activeState.imeUiMode = ImeUiMode.TEXT
        translateBar.open()
        reevaluateInputShiftState()
    }

    /** Closes the translate bar; [finish] = false when the field it wrote into is already gone. */
    fun closeTranslate(finish: Boolean = true) {
        if (translateQuery.value == null) return
        translateBar.close(finish)
        reevaluateInputShiftState()
    }

    /**
     * Folds a keystroke into the keyboard's own field that has the keys (issue #424) instead of letting
     * it reach the app. Returns `true` when the key was consumed.
     *
     * One handler for all five fields, so the cursor, a marked stretch, the Backspace swipe and the
     * space-bar glide behave the same in each. Paste and Select all act on the field too (issue #433).
     * They differ in three keys:
     * - **Enter** — the translate bar breaks the line in its own text where the app's Enter would only
     *   break the line, and elsewhere finishes its translation and then does the app's own Enter (in a
     *   search field that searches); the GIF search runs its search; the other searches swallow it,
     *   because their results are already filtered and a newline would land in the app.
     * - **Backspace on an empty field** — a search closes, a common "back out" gesture; the translate bar
     *   lets it through to the app, where the last translation stands.
     * - **Space** autocorrects only in the translate bar: the searches match emoji names, file names and
     *   clip text literally, where a correction would search for something else.
     */
    private fun handleFieldKey(data: KeyData): Boolean {
        val field = activeInternalField() ?: return false
        val current = fieldText(field) ?: return false
        val translating = field == InternalField.TRANSLATE
        // One Backspace right after an autocorrection takes it back; any other key lets it stand.
        val correction = fieldAutoCorrection
        fieldAutoCorrection = null
        if (data.code == KeyCode.DELETE && correction != null) {
            correction.undo(current)?.let { undone ->
                setFieldText(field, undone)
                reevaluateInputShiftState()
                return true
            }
        }
        if ((data.code == KeyCode.DELETE || data.code == KeyCode.DELETE_WORD) && current.selection != null) {
            deleteFieldSelection()
            reevaluateInputShiftState()
            return true
        }
        when (data.code) {
            KeyCode.SPACE -> if (!translating || !autoCorrectTranslateWord()) setFieldText(field, current.insert(" "))
            // The key-press variant is for the app's field; in one of ours it is simply Enter.
            KeyCode.ENTER, KeyCode.ENTER_KEY_PRESS -> {
                when {
                    field == InternalField.TRANSLATE && translateKeepsLineBreaks() -> {
                        setFieldText(field, current.insert("\n"))
                        reevaluateInputShiftState()
                    }
                    field == InternalField.TRANSLATE -> translateBar.submit { performTranslateEnter() }
                    field == InternalField.GIF_SEARCH -> submitGifSearch(current.text)
                    else -> Unit
                }
                return true
            }
            KeyCode.CLIPBOARD_PASTE -> {
                pasteIntoField()
                return true
            }
            KeyCode.CLIPBOARD_SELECT_ALL -> {
                // A toggle, as it is in the app (issue #152): everything marked, or nothing.
                setFieldText(field, if (current.selection != null) FieldText(current.text, current.cursor) else current.selectAll())
                return true
            }
            KeyCode.UNDO, KeyCode.REDO -> {
                // Both act on the app's text, where the bar's translation stands, so the keys go back to the
                // app first, as after a tap into it; a tap on the bar starts a new translation (issue #433).
                if (translating) translateBar.unfocus()
                return false
            }
            KeyCode.DELETE, KeyCode.DELETE_WORD -> {
                if (current.text.isEmpty()) {
                    if (translating) return false
                    closeSearch(field)
                    return true
                }
                if (current.cursor == 0) return true
                val from = if (data.code == KeyCode.DELETE) {
                    current.text.offsetByCodePoints(current.cursor, -1)
                } else {
                    current.text.substring(0, current.cursor).trimEnd().dropLastWhile { !it.isWhitespace() }.length
                }
                setFieldText(field, FieldText(current.text.removeRange(from, current.cursor), from))
            }
            else -> {
                val text = data.asString(isForDisplay = false)
                if (!keyProducesSearchText(data.type, text)) return false
                setFieldText(field, current.insert(text))
            }
        }
        reevaluateInputShiftState()
        return true
    }

    /** Leaves a search for the panel it was opened from — what a Backspace on an empty one means. */
    private fun closeSearch(field: InternalField) {
        when (field) {
            InternalField.EMOJI_SEARCH -> closeEmojiSearch()
            InternalField.GIF_SEARCH -> closeGifSearch()
            InternalField.STICKER_SEARCH -> closeStickerSearch()
            InternalField.CLIPBOARD_SEARCH -> closeClipboardSearch()
            InternalField.TRANSLATE -> closeTranslate()
        }
    }

    private fun deleteFieldSelection() {
        val field = activeInternalField() ?: return
        val current = fieldText(field) ?: return
        val range = current.selection ?: return
        setFieldText(field, FieldText(current.text.removeRange(range.first, range.last), range.first))
    }

    /**
     * The Backspace swipe while one of the keyboard's own fields has the keys: marks [units] characters
     * or words before the cursor ([forward]: after it, with Shift held), the way the same swipe marks
     * them in the app's field.
     */
    fun selectInField(units: Int, words: Boolean, forward: Boolean) {
        val field = activeInternalField() ?: return
        val current = fieldText(field) ?: return
        if (units <= 0) {
            fieldSelection.value = null
            return
        }
        var edge = current.cursor
        repeat(units) {
            edge = if (forward) nextFieldBoundary(current.text, edge, words) else previousFieldBoundary(current.text, edge, words)
        }
        fieldSelection.value = if (edge == current.cursor) null else minOf(edge, current.cursor)..maxOf(edge, current.cursor)
    }

    /** Releasing a delete swipe: what it marked goes. */
    fun finishFieldSwipeDelete() {
        if (fieldSelection.value != null) deleteFieldSelection()
        reevaluateInputShiftState()
    }

    private fun previousFieldBoundary(text: String, from: Int, words: Boolean): Int {
        if (from <= 0) return 0
        if (!words) return text.offsetByCodePoints(from, -1)
        var i = from
        while (i > 0 && text[i - 1].isWhitespace()) i--
        while (i > 0 && !text[i - 1].isWhitespace()) i--
        return i
    }

    private fun nextFieldBoundary(text: String, from: Int, words: Boolean): Int {
        if (from >= text.length) return text.length
        if (!words) return text.offsetByCodePoints(from, 1)
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        while (i < text.length && !text[i].isWhitespace()) i++
        return i
    }

    /**
     * Moves the field's cursor for an arrow key or a space-bar glide. Up and down have no lines to move
     * between in a one-line field, so they go to the start and the end, like Home and End.
     */
    private fun moveFieldCursor(code: Int, count: Int) {
        val field = activeInternalField() ?: return
        val current = fieldText(field) ?: return
        var cursor = current.cursor
        when (code) {
            KeyCode.ARROW_LEFT -> repeat(count) { if (cursor > 0) cursor = current.text.offsetByCodePoints(cursor, -1) }
            KeyCode.ARROW_RIGHT -> repeat(count) { if (cursor < current.text.length) cursor = current.text.offsetByCodePoints(cursor, 1) }
            KeyCode.ARROW_UP, KeyCode.MOVE_START_OF_LINE, KeyCode.MOVE_START_OF_PAGE -> cursor = 0
            KeyCode.ARROW_DOWN, KeyCode.MOVE_END_OF_LINE, KeyCode.MOVE_END_OF_PAGE -> cursor = current.text.length
        }
        fieldAutoCorrection = null
        setFieldText(field, FieldText(current.text, cursor))
        reevaluateInputShiftState()
    }

    /**
     * The app's field was tapped. The translate bar hands the keys back to it and stays open, as in
     * Gboard (issue #424) — its translation stands in that field and the user may want to go on with it.
     * A search closes instead (issue #394): it has nothing standing in the app, and a search left open
     * while the app's cursor blinks again is a field that looks like it has the keys and has not — so the
     * user typed into the search believing they were typing into the chat.
     */
    fun onEditorClicked() {
        if (translateQuery.value != null) {
            translateBar.unfocus()
        } else {
            closeSearchesForApp()
        }
        reevaluateInputShiftState()
    }

    /**
     * The app reported a new selection. With the translate bar open, [TranslateBarController] decides
     * what it means. With a search open, a cursor the keyboard did not move is the user tapping or
     * dragging in the app's field — the other half of [onEditorClicked], for apps that don't report the
     * tap itself — and closes the search the same way.
     */
    fun onAppSelectionChanged(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
        if (translateQuery.value != null) {
            translateBar.onSelectionChanged(oldStart, oldEnd, newStart, newEnd)
            return
        }
        if (activeInternalField() == null) return
        if (oldStart == newStart && oldEnd == newEnd) return
        if (SystemClock.uptimeMillis() < searchOwnEditUntil) return
        closeSearchesForApp()
    }

    /**
     * Until when a moving app cursor is the keyboard's own doing: an emoji picked from the search goes
     * into the app while the search stays open, and the cursor it moves must not close the search.
     */
    private var searchOwnEditUntil = 0L

    /** Writes [text] into the app from an open search — an emoji picked from its results (issue #394). */
    fun commitFromSearch(text: String) {
        searchOwnEditUntil = SystemClock.uptimeMillis() + TranslateBarController.OWN_EDIT_WINDOW_MS
        editorInstance.commitText(text)
    }

    /** Closes whichever search is open and leaves the keyboard to the app — not the panel it came from. */
    private fun closeSearchesForApp() {
        closeEmojiSearch(returnToMedia = false)
        closeGifSearch(returnToPanel = false)
        closeStickerSearch(returnToPanel = false)
        closeClipboardSearch(returnToPanel = false)
    }

    /**
     * The app's Enter after a translation was written: the field's action (send, search, done) or a line
     * break, as [handleEnter] decides it — minus word learning and snippet expansion, which would act on
     * the translated text as if the user had typed it.
     */
    private fun performTranslateEnter() {
        val info = editorInstance.activeInfo
        if (info.imeOptions.flagNoEnterAction || info.inputAttributes.flagTextMultiLine && inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
            editorInstance.performEnter()
            return
        }
        when (val action = info.imeOptions.action) {
            ImeOptions.Action.DONE,
            ImeOptions.Action.GO,
            ImeOptions.Action.NEXT,
            ImeOptions.Action.PREVIOUS,
            ImeOptions.Action.SEARCH,
            ImeOptions.Action.SEND -> editorInstance.performEnterAction(action)
            else -> editorInstance.performEnter()
        }
    }

    /**
     * Closes the emoji search. When [returnToMedia] is set the user is taken back to the emoji palette,
     * which is the natural "back" destination since search is launched from there.
     */
    fun closeEmojiSearch(returnToMedia: Boolean = true) {
        if (emojiSearchQuery.value == null) return
        emojiSearchQuery.value = null
        if (returnToMedia) activeState.imeUiMode = ImeUiMode.MEDIA
    }

    /** Empties the emoji query without leaving the search — the ✕ inside the search bar. */
    fun clearEmojiSearch() {
        if (emojiSearchQuery.value == null) return
        startField(emojiSearchQuery)
    }

    /** Empties the GIF query without leaving the search — the ✕ inside the search bar. */
    fun clearGifSearch() {
        if (gifSearchQuery.value == null) return
        startField(gifSearchQuery)
    }

    /** Empties the sticker query without leaving the search — the ✕ inside the search bar. */
    fun clearStickerSearch() {
        if (stickerSearchQuery.value == null) return
        startField(stickerSearchQuery)
    }

    /** Empties the clipboard query without leaving the search — the ✕ inside the search bar. */
    fun clearClipboardSearch() {
        if (clipboardSearchQuery.value == null) return
        startField(clipboardSearchQuery)
    }

    /** Starts a clipboard search: shows the text keyboard so the user can type what to look for. */
    fun activateClipboardSearch() {
        closeTranslate()
        activeState.imeUiMode = ImeUiMode.TEXT
        startField(clipboardSearchQuery)
    }

    /**
     * Closes the clipboard search. [returnToPanel] separates backing out — which belongs back in the
     * panel the search was opened from — from having just pasted a clip, after which the keyboard is
     * where the user wants to be, because what follows a paste is usually more writing.
     */
    fun closeClipboardSearch(returnToPanel: Boolean = true) {
        if (clipboardSearchQuery.value == null) return
        clipboardSearchQuery.value = null
        if (returnToPanel) activeState.imeUiMode = ImeUiMode.CLIPBOARD
    }

    /** Starts a sticker search: shows the text keyboard so the user can type a file name. */
    fun activateStickerSearch() {
        closeTranslate()
        activeState.imeUiMode = ImeUiMode.TEXT
        startField(stickerSearchQuery)
    }

    /**
     * Closes the sticker search. [returnToPanel] is what separates backing out — which belongs back in
     * the panel the search was opened from — from having just inserted a sticker, after which the
     * keyboard is where the user wants to be.
     */
    fun closeStickerSearch(returnToPanel: Boolean = true) {
        if (stickerSearchQuery.value == null) return
        stickerSearchQuery.value = null
        if (returnToPanel) activeState.imeUiMode = ImeUiMode.STICKER
    }

    /** Starts a GIF search: shows the text keyboard so the user can type the query. */
    fun activateGifSearch() {
        closeTranslate()
        activeState.imeUiMode = ImeUiMode.TEXT
        startField(gifSearchQuery)
    }

    /**
     * Commits the typed GIF query (on Enter or the search button): hides the keyboard and switches the
     * full GifPanel to its results view for [query]. A blank query returns to the panel's home view.
     */
    fun submitGifSearch(query: String) {
        val q = query.trim()
        gifSearchQuery.value = null
        gifSearchSubmit.value = q.ifBlank { null }
        activeState.imeUiMode = ImeUiMode.GIF
    }

    /**
     * Closes the GIF search. When [returnToPanel] is set the user is taken back to the GIF panel, which is
     * the natural "back" destination since search is launched from there.
     */
    fun closeGifSearch(returnToPanel: Boolean = true) {
        if (gifSearchQuery.value == null) return
        gifSearchQuery.value = null
        if (returnToPanel) activeState.imeUiMode = ImeUiMode.GIF
    }

    override fun onInputKeyDown(data: KeyData) {
        val windowController = FlorisImeService.windowControllerOrNull()
        windowController?.editor?.disableIfNoGestureInProgress()
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> {
                editorInstance.massSelection.begin()
            }
            KeyCode.SHIFT -> handleShiftDown(data)
        }
    }

    override fun onInputKeyUp(data: KeyData) = activeState.batchEdit {
        // A glide lifted just before this key is written first, so the key acts behind its word (audit A2-06).
        // One that cannot be written in time is dropped if this key writes text, so it never lands behind or
        // inside what is typed now (A8-01 review); Shift and the layer keys write none (except Shift over a
        // selection, which cycles its capitals) and leave it to be written once it is decoded.
        if (glideTypingManager.isInitialized()) {
            val keyWritesText = !CorrectionUndo.keepsUndo(data.code) ||
                editorInstance.activeContent.selection.isSelectionMode
            glideTypingManager.value.flushPendingCommit(keyWritesText)
        }
        // Both undos last until the next keystroke that edits: anything but a plain backspace lets them
        // go, and the expansion and the correction re-arm themselves further down (issues #283, #295).
        // Shift and the layer keys change no text, so they keep it (CorrectionUndo.keepsUndo) — except
        // Shift over a selection, which cycles its capitals. Where the cursor stood when the first such
        // key was let through is remembered: a tap elsewhere in the text in between must not make the
        // backspace rewrite some other word that happens to read the same.
        // A Backspace undo counts as kept once a key that writes follows it; another Backspace is deleting.
        // Keys that write nothing (Shift, arrows, layers) leave it open; the text is checked when it is confirmed.
        if (data.code == KeyCode.DELETE) {
            undoneAwaitingKeep = null
            nameUndoneAwaitingKeep = null
        } else if (data.code > 0) {
            val joinsWord = Character.isLetterOrDigit(data.code) || data.code == '\''.code || data.code == '’'.code || data.code == '-'.code
            confirmUndoKept(changesOpenWord = joinsWord)
        }
        if (data.code != KeyCode.DELETE) {
            val content = editorInstance.activeContent
            val anyPending = pendingExpansion != null || pendingAutoCorrection != null || pendingGlideWord != null
            if (anyPending && CorrectionUndo.keepsUndo(data.code) && !content.selection.isSelectionMode) {
                if (undoCursorAtKeep == null) undoCursorAtKeep = content.selection.end
            } else {
                // The ↶ chip goes with the undo it offers: after this key it could not take the correction back.
                if (pendingAutoCorrection != null) PersonalWords.dropUndoChip()
                // …and what a tap on it brought ("+ teh", "Don't fix") goes at the next key that edits.
                if (!CorrectionUndo.keepsUndo(data.code)) PersonalWords.dropAnchoredOffers()
                pendingExpansion = null
                pendingAutoCorrection = null
                pendingGlideWord = null
                undoCursorAtKeep = null
            }
        }
        val windowController = FlorisImeService.windowControllerOrNull() ?: return@batchEdit
        // The keyboard's own fields (issue #424) — only one is ever open, and it takes the key first.
        if (handleFieldKey(data)) {
            return@batchEdit
        }
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> {
                editorInstance.massSelection.end()
                handleArrow(data.code)
            }
            KeyCode.CAPS_LOCK -> handleCapsLock()
            KeyCode.CHAR_WIDTH_SWITCHER -> handleCharWidthSwitch()
            KeyCode.CHAR_WIDTH_FULL -> handleCharWidthFull()
            KeyCode.CHAR_WIDTH_HALF -> handleCharWidthHalf()
            KeyCode.CLIPBOARD_CUT -> editorInstance.performClipboardCut()
            KeyCode.CLIPBOARD_COPY -> editorInstance.performClipboardCopy()
            KeyCode.CLIPBOARD_PASTE -> editorInstance.performClipboardPaste()
            KeyCode.CLIPBOARD_SELECT -> handleClipboardSelect()
            KeyCode.CLIPBOARD_SELECT_ALL -> {
                // Toggle (issue #152): select all when nothing is selected, otherwise clear the selection.
                if (editorInstance.activeContent.selection.isSelectionMode) {
                    editorInstance.performClipboardDeselect()
                } else {
                    editorInstance.performClipboardSelectAll()
                }
            }
            KeyCode.CLIPBOARD_CLEAR_HISTORY -> clipboardManager.clearHistory()
            KeyCode.CLIPBOARD_CLEAR_FULL_HISTORY -> clipboardManager.clearFullHistory()
            KeyCode.CLIPBOARD_CLEAR_PRIMARY_CLIP -> {
                if (prefs.clipboard.clearPrimaryClipAffectsHistoryIfUnpinned.get()) {
                    clipboardManager.primaryClip?.let { clipboardManager.deleteClip(it, onlyIfUnpinned = true) }
                }
                clipboardManager.updatePrimaryClip(null)
                appContext.showShortToastSync(R.string.clipboard__cleared_primary_clip)
            }
            KeyCode.TOGGLE_FLOATING_WINDOW -> windowController.actions.toggleFloatingWindow()
            KeyCode.TOGGLE_COMPACT_LAYOUT -> windowController.actions.toggleCompactLayout()
            KeyCode.SPLIT_LAYOUT -> windowController.actions.toggleSplitLayout()
            KeyCode.COMPACT_LAYOUT_TO_LEFT -> windowController.actions.compactLayoutToLeft()
            KeyCode.COMPACT_LAYOUT_TO_RIGHT -> windowController.actions.compactLayoutToRight()
            KeyCode.TOGGLE_RESIZE_MODE -> windowController.editor.toggleEnabled()
            KeyCode.DELETE -> handleBackwardDelete(OperationUnit.CHARACTERS)
            KeyCode.DELETE_WORD -> handleBackwardDelete(OperationUnit.WORDS)
            KeyCode.ENTER -> handleEnter()
            KeyCode.ENTER_KEY_PRESS -> handleEnterKeyPress()
            KeyCode.FORWARD_DELETE -> handleForwardDelete(OperationUnit.CHARACTERS)
            KeyCode.FORWARD_DELETE_WORD -> handleForwardDelete(OperationUnit.WORDS)
            KeyCode.IME_SHOW_UI -> FlorisImeService.showUi()
            KeyCode.IME_HIDE_UI -> FlorisImeService.hideUi()
            KeyCode.IME_PREV_SUBTYPE -> subtypeManager.switchToPrevSubtype()
            KeyCode.IME_NEXT_SUBTYPE -> subtypeManager.switchToNextSubtype()
            KeyCode.IME_UI_MODE_TEXT -> {
                closeEmojiSearch(returnToMedia = false)
                activeState.imeUiMode = ImeUiMode.TEXT
            }
            KeyCode.IME_UI_MODE_MEDIA -> {
                closeInternalFields()
                activeState.imeUiMode = ImeUiMode.MEDIA
            }
            KeyCode.IME_UI_MODE_CLIPBOARD -> {
                closeInternalFields()
                activeState.imeUiMode = ImeUiMode.CLIPBOARD
            }
            // Opens the KLIPY GIF search panel (its own ImeUiMode, like the media/history panels); resets
            // any previous search so it opens on the home view (recent GIFs + trending).
            KeyCode.IME_UI_MODE_GIF -> {
                closeInternalFields()
                gifSearchSubmit.value = null
                activeState.imeUiMode = ImeUiMode.GIF
            }
            // Opens the local sticker panel (issue #280) — the user's own folder, no network involved.
            KeyCode.IME_UI_MODE_STICKER -> {
                closeInternalFields()
                activeState.imeUiMode = ImeUiMode.STICKER
            }
            // Opens the text editing panel (issue #386). The keys on it send the very codes handled in
            // this `when`, so the panel adds a surface and no second implementation of anything.
            KeyCode.IME_UI_MODE_EDITING -> {
                closeInternalFields()
                activeState.imeUiMode = ImeUiMode.EDITING
            }
            // Opens the scan panel (issue #390). Nothing is captured here — the panel is the surface that
            // asks for a photo, so that opening it from an old session shows what was already recognised
            // instead of firing the camera at whoever only wanted to look.
            KeyCode.IME_UI_MODE_SCAN -> {
                closeInternalFields()
                activeState.imeUiMode = ImeUiMode.SCAN
            }
            // The translate bar (issue #424). A toggle: the button stays in the Smartbar below the bar.
            KeyCode.TRANSLATE -> toggleTranslate()
            // TypeBetter: until dictation can work (no voice model yet, and no cloud key), the mic is greyed
            // out and a tap opens the Whisper picker instead of starting a recording that could only fail.
            // Only from idle: a recording or transcription in progress always gets its own tap.
            KeyCode.IME_UI_MODE_DICTATE -> if (
                dev.patrickgold.florisboard.dictate.DictateController.canStartRecording() &&
                dev.patrickgold.florisboard.dictate.DictateController.needsDictationSetup(appContext)
            ) {
                activeState.isDictationSetupVisible = true
            } else {
                dev.patrickgold.florisboard.dictate.DictateController.onMicClick(appContext)
            }
            KeyCode.DICTATE_LIVE_PROMPT -> dev.patrickgold.florisboard.dictate.DictateController.startLivePrompt(appContext)
            KeyCode.DICTATE_PROMPTS -> {
                closeInternalFields()
                dev.patrickgold.florisboard.dictate.DictateController.refreshPrompts(appContext)
                activeState.imeUiMode = ImeUiMode.DICTATE
            }
            // Repurposed for the transcription history panel (issue #140): opens the browsable list of
            // recent dictations to quickly re-insert or re-transcribe, superseding the one-shot reinsert.
            KeyCode.DICTATE_REINSERT -> {
                // Every panel opener closes the keyboard's own fields (issue #424): the Smartbar stays up
                // while one is open now, so its buttons can be pressed from a search or the translate bar.
                closeInternalFields()
                activeState.imeUiMode = ImeUiMode.HISTORY
            }
            // The transcription provider picker (issue #431): a sheet over the keys, like the keyboard
            // language picker it is modelled on, so the field keeps its focus and the panel underneath stays.
            KeyCode.DICTATE_SWITCH_PROVIDER -> {
                activeState.isTranscriptionProviderSelectionVisible = true
            }
            // Keys that are there to be looked at, not pressed: the अ key wearing the pending consonant
            // (issue #315). The consonant is already in the text, so writing anything would double it —
            // and without this branch the fallthrough below would try to encode a negative code point.
            KeyCode.PREVIEW_ONLY,
            KeyCode.NOOP -> { /* nothing to do */ }
            KeyCode.KANA_SWITCHER -> handleKanaSwitch()
            KeyCode.KANA_HIRA -> handleKanaHira()
            KeyCode.KANA_KATA -> handleKanaKata()
            KeyCode.KANA_HALF_KATA -> handleKanaHalfKata()
            KeyCode.LANGUAGE_SWITCH -> handleLanguageSwitch()
            KeyCode.REDO -> editorInstance.performRedo()
            KeyCode.SETTINGS -> FlorisImeService.launchSettings()
            KeyCode.SHIFT -> handleShiftUp(data)
            KeyCode.SPACE -> handleSpace(data)
            KeyCode.SYSTEM_INPUT_METHOD_PICKER -> InputMethodUtils.showImePicker(appContext)
            KeyCode.SHOW_SUBTYPE_PICKER -> {
                appContext.keyboardManager.value.activeState.isSubtypeSelectionVisible = true
            }
            KeyCode.SYSTEM_PREV_INPUT_METHOD -> FlorisImeService.switchToPrevInputMethod()
            KeyCode.SYSTEM_NEXT_INPUT_METHOD -> FlorisImeService.switchToNextInputMethod()
            KeyCode.TOGGLE_SMARTBAR_VISIBILITY -> scope.launch {
                prefs.smartbar.enabled.let { it.set(!it.get()) }
            }
            KeyCode.TOGGLE_ACTIONS_OVERFLOW -> {
                // The grid takes the place of the keys, which a field would be left without.
                if (!activeState.isActionsOverflowVisible) closeInternalFields()
                activeState.isActionsOverflowVisible = !activeState.isActionsOverflowVisible
            }
            KeyCode.TOGGLE_ACTIONS_EDITOR -> {
                activeState.isActionsEditorVisible = !activeState.isActionsEditorVisible
            }
            KeyCode.TOGGLE_INCOGNITO_MODE -> scope.launch { handleToggleIncognitoMode() }
            KeyCode.TOGGLE_NUMBER_ROW -> scope.launch { handleToggleNumberRow() }
            KeyCode.UNDO -> editorInstance.performUndo()
            KeyCode.VIEW_CHARACTERS -> activeState.keyboardMode = KeyboardMode.CHARACTERS
            KeyCode.VIEW_NUMERIC -> activeState.keyboardMode = KeyboardMode.NUMERIC
            KeyCode.VIEW_NUMERIC_ADVANCED -> activeState.keyboardMode = KeyboardMode.NUMERIC_ADVANCED
            KeyCode.VIEW_PHONE -> activeState.keyboardMode = KeyboardMode.PHONE
            KeyCode.VIEW_PHONE2 -> activeState.keyboardMode = KeyboardMode.PHONE2
            KeyCode.VIEW_SYMBOLS -> activeState.keyboardMode = KeyboardMode.SYMBOLS
            KeyCode.VIEW_SYMBOLS2 -> activeState.keyboardMode = KeyboardMode.SYMBOLS2
            else -> {
                if (activeState.imeUiMode == ImeUiMode.MEDIA) {
                    nlpManager.getAutoCommitCandidate(editorInstance.activeContent.composingText)?.let { commitAutoCorrection(it) }
                    editorInstance.commitText(data.asString(isForDisplay = false))
                    return@batchEdit
                }
                when (activeState.keyboardMode) {
                    KeyboardMode.NUMERIC,
                    KeyboardMode.NUMERIC_ADVANCED,
                    KeyboardMode.PHONE,
                    KeyboardMode.PHONE2 -> when (data.type) {
                        KeyType.CHARACTER,
                        KeyType.NUMERIC -> {
                            val text = data.asString(isForDisplay = false)
                            editorInstance.commitText(text)
                        }
                        else -> when (data.code) {
                            KeyCode.PHONE_PAUSE,
                            KeyCode.PHONE_WAIT -> {
                                val text = data.asString(isForDisplay = false)
                                editorInstance.commitText(text)
                            }
                        }
                    }
                    else -> when (data.type) {
                        KeyType.CHARACTER, KeyType.NUMERIC ->{
                            val text = data.asString(isForDisplay = false)
                            val codePoint = UCharacter.codePointAt(text, 0)
                            when {
                                UCharacter.isUAlphabetic(codePoint) -> {
                                    TouchTrace.commit(text)
                                    editorInstance.commitChar(text)
                                }
                                // A digit does not end the word it is written into. Unicode's word rules
                                // keep `top1` in one piece (UAX#29 WB9/WB10) and so does the composing
                                // region built from them, so treating a digit as a boundary made the two
                                // halves of the keyboard disagree about where the word ends — and the
                                // half that ends it too early hands the other one's work in.
                                //
                                // That is how `top10` became `Top 1` (issue #311): "Top" is a German noun
                                // waiting in the strip while `top` is composed, the first digit collected
                                // that correction as if the word were finished, and the phantom space that
                                // follows every committed candidate put a space after it. Nothing about
                                // the digit was wrong; the word simply was not over.
                                //
                                // A digit used to throw the whole trace away, on the reasoning that a
                                // trace which no longer matches the word cannot decode it anyway. That
                                // was true when the trace was one thing; since issue #318 split the
                                // *characters* from the *coordinates* it is only half true, and the half
                                // it got wrong is the one that decides whether a word may be learned.
                                // Dropping the record meant `wasFullyTyped("prateek99")` answered no, so
                                // no word carrying a digit could ever be learned — which is exactly what
                                // round 3 set out to allow. Recorded as deliberately chosen: on a layout
                                // without a number row the digit comes off the symbol layer, where a
                                // coordinate means nothing in the letter geometry the decoder reasons
                                // about (issues #242, #311, #318).
                                UCharacter.isDigit(codePoint) -> {
                                    TouchTrace.markPendingExact()
                                    TouchTrace.commit(text)
                                    editorInstance.commitChar(text)
                                }
                                // A punctuation mark ends the word too, so it can expand a snippet
                                // trigger (issue #283) — and then it has already written itself.
                                else -> {
                                    val composing = editorInstance.activeContent.composingText
                                    if (text.length == 1 && nlpManager.continuesWord(composing, text[0])) {
                                        // Not every separator separates. An e-mail or web address runs
                                        // through its `@`, its dots and its slashes, and the provider is
                                        // asked rather than told so that this decision and the composing
                                        // region are the same decision (issue #318).
                                        //
                                        // Recorded as deliberately chosen rather than as a tap: the `@`
                                        // key sits on the symbol layer, where a coordinate means nothing
                                        // in the letter geometry the decoder reasons about. The character
                                        // still has to be recorded, because the trace is what proves the
                                        // whole run was typed and not dictated (issues #242, #318).
                                        TouchTrace.markPendingExact()
                                        TouchTrace.commit(text)
                                        editorInstance.commitChar(text)
                                    } else if (!expandSnippet(text)) {
                                        // Read before endOfWord lets the correction go (issue #428);
                                        // which marks may take the space is the editor's call.
                                        val spaceConfirmedCorrection =
                                            lastWordCorrection?.let { boundaryAfter(it) } == " "
                                        // A name ended by a comma, `!`, `?`, `;` or `:` gets its capital as at
                                        // Space (`thanks david!`); read while the word is still composing.
                                        val nameCapital = if (text in NAME_ENDING_MARKS) {
                                            pendingStandaloneCapitalization()?.takeIf { isNameCapital(it.first, it.second) }
                                        } else {
                                            null
                                        }
                                        // The word before, to be judged again once a sentence ends here, as
                                        // at Space ([lookBackAtWordBefore]); read while this word is composing.
                                        val wordBefore = wordLeftAsTyped?.takeIf {
                                            text in SENTENCE_ENDING_MARKS && composing.isNotEmpty() &&
                                                editorInstance.activeContent.selection.end ==
                                                wordLeftAsTypedEnd + 1 + composing.length
                                        }
                                        // Punctuation ends the word: correct it or learn it, then drop
                                        // the tap evidence (issues #242, #318).
                                        // No Backspace undo for it: the Backspace after `David,` is meant
                                        // for the comma, not the capital.
                                        val leftAsTyped = endOfWord() == null &&
                                            !applyStandaloneCapitalization(nameCapital, armUndo = false)
                                        editorInstance.commitChar(text, spaceConfirmedCorrection)
                                        // One key, one change: not after a fix or a capital of this word.
                                        if (leftAsTyped) lookBackAtWordBefore(wordBefore, mark = text)
                                    }
                                }
                            }
                        }
                        else -> {
                            flogError(LogTopic.KEY_EVENTS) { "Received unknown key: $data" }
                        }
                    }
                }
                if (activeState.inputShiftState != InputShiftState.CAPS_LOCK && !inputEventDispatcher.isPressed(KeyCode.SHIFT)) {
                    activeState.inputShiftState = InputShiftState.UNSHIFTED
                }
            }
        }
    }

    override fun onInputKeyCancel(data: KeyData) {
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> {
                editorInstance.massSelection.end()
            }
            KeyCode.SHIFT -> handleShiftCancel()
        }
    }

    override fun onInputKeyRepeat(data: KeyData) {
        FlorisImeService.inputFeedbackController()?.keyRepeatedAction(data)
        when (data.code) {
            KeyCode.ARROW_DOWN,
            KeyCode.ARROW_LEFT,
            KeyCode.ARROW_RIGHT,
            KeyCode.ARROW_UP,
            KeyCode.MOVE_START_OF_PAGE,
            KeyCode.MOVE_END_OF_PAGE,
            KeyCode.MOVE_START_OF_LINE,
            KeyCode.MOVE_END_OF_LINE -> handleArrow(data.code)
            else -> onInputKeyUp(data)
        }
    }

    private fun reevaluateDebugFlags() {
        val devtoolsEnabled = prefs.devtools.enabled.get()
        activeState.batchEdit {
            activeState.debugShowDragAndDropHelpers = devtoolsEnabled && prefs.devtools.showDragAndDropHelpers.get()
        }
    }

    fun onHardwareKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_SPACE -> {
                handleHardwareKeyboardSpace()
                return true
            }
            KeyEvent.KEYCODE_ENTER -> {
                handleEnter()
                return true
            }
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                inputEventDispatcher.sendDown(TextKeyData.SHIFT)
                return true
            }
            else -> return false
        }
    }

    fun onHardwareKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> {
                inputEventDispatcher.sendUp(TextKeyData.SHIFT)
                return true
            }
            else -> return false
        }
    }

    inner class KeyboardManagerResources {
        val composers = MutableStateFlow<Map<ExtensionComponentName, Composer>>(emptyMap())
        val currencySets = MutableStateFlow<Map<ExtensionComponentName, CurrencySet>>(emptyMap())
        val layouts = MutableStateFlow<Map<LayoutType, Map<ExtensionComponentName, LayoutArrangementComponent>>>(emptyMap())
        val popupMappings = MutableStateFlow<Map<ExtensionComponentName, PopupMappingComponent>>(emptyMap())
        val punctuationRules = MutableStateFlow<Map<ExtensionComponentName, PunctuationRule>>(emptyMap())
        val subtypePresets = MutableStateFlow<List<SubtypePreset>>(emptyList())

        val anyChangedVersion = MutableStateFlow(0)

        init {
            extensionManager.keyboardExtensions.collectIn(scope) { keyboardExtensions ->
                parseKeyboardExtensions(keyboardExtensions)
            }
        }

        private fun parseKeyboardExtensions(keyboardExtensions: List<KeyboardExtension>) {
            val localComposers = mutableMapOf<ExtensionComponentName, Composer>()
            val localCurrencySets = mutableMapOf<ExtensionComponentName, CurrencySet>()
            val localLayouts = mutableMapOf<LayoutType, MutableMap<ExtensionComponentName, LayoutArrangementComponent>>()
            val localPopupMappings = mutableMapOf<ExtensionComponentName, PopupMappingComponent>()
            val localPunctuationRules = mutableMapOf<ExtensionComponentName, PunctuationRule>()
            val localSubtypePresets = mutableListOf<SubtypePreset>()
            for (layoutType in LayoutType.entries) {
                localLayouts[layoutType] = mutableMapOf()
            }
            for (keyboardExtension in keyboardExtensions) {
                keyboardExtension.composers.forEach { composer ->
                    localComposers[ExtensionComponentName(keyboardExtension.meta.id, composer.id)] = composer
                }
                keyboardExtension.currencySets.forEach { currencySet ->
                    localCurrencySets[ExtensionComponentName(keyboardExtension.meta.id, currencySet.id)] = currencySet
                }
                keyboardExtension.layouts.forEach { (type, layoutComponents) ->
                    for (layoutComponent in layoutComponents) {
                        localLayouts[LayoutType.entries.first { it.id == type }]!![ExtensionComponentName(keyboardExtension.meta.id, layoutComponent.id)] = layoutComponent
                    }
                }
                keyboardExtension.popupMappings.forEach { popupMapping ->
                    localPopupMappings[ExtensionComponentName(keyboardExtension.meta.id, popupMapping.id)] = popupMapping
                }
                keyboardExtension.punctuationRules.forEach { punctuationRule ->
                    localPunctuationRules[ExtensionComponentName(keyboardExtension.meta.id, punctuationRule.id)] = punctuationRule
                }
                localSubtypePresets.addAll(keyboardExtension.subtypePresets)
            }
            localSubtypePresets.sortBy { it.locale.displayName() }
            for (languageCode in listOf("en-CA", "en-AU", "en-UK", "en-US")) {
                val index: Int = localSubtypePresets.indexOfFirst { it.locale.languageTag() == languageCode }
                if (index > 0) {
                    localSubtypePresets.add(0, localSubtypePresets.removeAt(index))
                }
            }
            subtypePresets.value = localSubtypePresets
            composers.value = localComposers
            currencySets.value = localCurrencySets
            layouts.value = localLayouts
            popupMappings.value = localPopupMappings
            punctuationRules.value = localPunctuationRules
            anyChangedVersion.update { it + 1 }
        }
    }

    private inner class ComputingEvaluatorImpl(
        override val version: Int,
        override val keyboard: Keyboard,
        override val editorInfo: FlorisEditorInfo,
        override val state: KeyboardState,
        override val subtype: Subtype,
    ) : ComputingEvaluator {

        override val isGifSearchActive: Boolean
            get() = gifSearchQuery.value != null

        override val devanagariBase: String
            get() = pendingDevanagariBase.value

        override fun context(): Context = appContext

        val androidKeyguardManager = context().systemService(AndroidKeyguardManager::class)

        override fun displayLanguageNamesIn(): DisplayLanguageNamesIn {
            return prefs.localization.displayLanguageNamesIn.get()
        }

        override fun evaluateEnabled(data: KeyData): Boolean {
            return when (data.code) {
                KeyCode.CLIPBOARD_COPY,
                KeyCode.CLIPBOARD_CUT -> {
                    state.isSelectionMode && editorInfo.isRichInputEditor
                }
                KeyCode.CLIPBOARD_PASTE -> {
                    !androidKeyguardManager.let { it.isDeviceLocked || it.isKeyguardLocked }
                        && clipboardManager.canBePasted(clipboardManager.primaryClip)
                }
                KeyCode.CLIPBOARD_CLEAR_PRIMARY_CLIP -> {
                    clipboardManager.canBePasted(clipboardManager.primaryClip)
                }
                KeyCode.CLIPBOARD_SELECT_ALL -> {
                    editorInfo.isRichInputEditor
                }
                KeyCode.TOGGLE_INCOGNITO_MODE -> when (prefs.suggestion.incognitoMode.get()) {
                    IncognitoMode.FORCE_OFF, IncognitoMode.FORCE_ON -> false
                    IncognitoMode.DYNAMIC_ON_OFF -> !editorInfo.imeOptions.flagNoPersonalizedLearning
                }
                // Always usable: with one language it moves on to the next keyboard app (handleLanguageSwitch),
                // so a globe the user placed on their own bottom row (Keys & buttons) is never a dead key.
                // The stock globe is hidden with one language anyway, by the utility-key rules.
                KeyCode.LANGUAGE_SWITCH -> true
                KeyCode.SPLIT_LAYOUT -> {
                    // Two halves of a window this narrow would be two rows of slivers (issue #362), so
                    // the action is greyed out rather than hidden. The measured window is asked first and the
                    // display only as a fallback: the Smartbar can compose before the keyboard view has
                    // been measured, and a window of no width yet would grey the action out for the
                    // first frames of every keyboard that opens.
                    val rootBounds = FlorisImeService.windowControllerOrNull()?.activeRootInsets?.value?.boundsDp
                    val windowWidth = rootBounds?.width?.takeIf { it > 0.dp }
                        ?: appContext.resources.configuration.screenWidthDp.dp
                    windowWidth >= SplitLayoutMinWindowWidth
                }
                KeyCode.DICTATE_REINSERT -> {
                    // Opens the transcription history panel (issue #140); greyed out only when the history
                    // feature itself is turned off, since the panel is otherwise always available.
                    dev.patrickgold.florisboard.dictate.DictateController.isHistoryEnabled()
                }
                KeyCode.VIEW_NUMERIC_ADVANCED -> {
                    // The number-pad action (issue #388) is for digits in an ordinary text field. In a
                    // number or phone field the pad is already what opens, so the action can only take
                    // something away: those layouts deliberately have no ABC key, while the advanced pad
                    // has one, and it leads to letters with no route back to the digits short of leaving
                    // the field and coming back. Greyed out rather than hidden, like the split-layout
                    // action, so a button the user placed in the bar does not disappear from under them.
                    editorInfo.inputAttributes.type != InputAttributes.Type.NUMBER &&
                        editorInfo.inputAttributes.type != InputAttributes.Type.PHONE
                }
                else -> true
            }
        }

        override fun evaluateVisible(data: KeyData): Boolean {
            return when (data.code) {
                KeyCode.IME_UI_MODE_TEXT,
                KeyCode.IME_UI_MODE_MEDIA -> UtilityKeyAction.showsEmojiKey(
                    enabled = prefs.keyboard.utilityKeyEnabled.get(),
                    action = prefs.keyboard.utilityKeyAction.get(),
                    multipleLanguages = shouldShowLanguageSwitch(),
                )
                KeyCode.LANGUAGE_SWITCH -> UtilityKeyAction.showsLanguageKey(
                    enabled = prefs.keyboard.utilityKeyEnabled.get(),
                    action = prefs.keyboard.utilityKeyAction.get(),
                    multipleLanguages = shouldShowLanguageSwitch(),
                )
                else -> true
            }
        }

        override fun isSlot(data: KeyData): Boolean {
            return CurrencySet.isCurrencySlot(data.code)
        }

        override fun slotData(data: KeyData): KeyData? {
            return subtypeManager.getCurrencySet(subtype).getSlot(data.code)
        }

        fun asSmartbarQuickActionsEvaluator(): ComputingEvaluatorImpl {
            return ComputingEvaluatorImpl(
                version = version,
                keyboard = SmartbarQuickActionsKeyboard,
                editorInfo = editorInfo,
                state = state,
                subtype = Subtype.DEFAULT,
            )
        }
    }
}
