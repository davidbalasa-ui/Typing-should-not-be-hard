/*
 * Copyright (C) 2026 DevEmperor (Dictate)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package dev.patrickgold.florisboard.dictate.gif

import android.graphics.drawable.Animatable
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.DrawableImage
import coil3.compose.AsyncImage
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.R
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.dictate.ui.MediaAction
import dev.patrickgold.florisboard.dictate.ui.MediaActionOverlay
import dev.patrickgold.florisboard.ime.ImeUiMode
import dev.patrickgold.florisboard.ime.editor.EditorInstance
import dev.patrickgold.florisboard.ime.input.LocalInputFeedbackController
import dev.patrickgold.florisboard.ime.keyboard.FlorisImeSizing
import dev.patrickgold.florisboard.ime.keyboard.PanelHeaderButton
import dev.patrickgold.florisboard.ime.keyboard.PrivateSession
import dev.patrickgold.florisboard.ime.text.keyboard.TextKeyData
import dev.patrickgold.florisboard.ime.theme.FlorisImeUi
import dev.patrickgold.florisboard.keyboardManager
import dev.patrickgold.jetpref.datastore.model.collectAsState as collectPrefAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.florisboard.lib.android.AndroidKeyguardManager
import org.florisboard.lib.android.showShortToast
import org.florisboard.lib.android.systemService
import org.florisboard.lib.compose.stringRes
import org.florisboard.lib.compose.panelScrollbar
import org.florisboard.lib.snygg.ui.SnyggBox
import org.florisboard.lib.snygg.ui.SnyggColumn
import org.florisboard.lib.snygg.ui.SnyggRow
import org.florisboard.lib.snygg.ui.SnyggText
import org.florisboard.lib.snygg.ui.rememberSnyggThemeQuery

/**
 * The GIF panel, its own [ImeUiMode.GIF] next to the typing keyboard (opened via the GIF QuickAction).
 * Two views:
 *  - **Home** (no submitted query): recently used GIFs + trending, plus a search bar entry.
 *  - **Results** (after the user typed a query and pressed Enter in [GifSearchPanel]): a large-thumbnail
 *    grid of search results, with a back arrow to the home view.
 * GIFs are shown large (unlike emojis they'd be unreadable small). Tapping a GIF inserts it; long-pressing
 * a recently used GIF removes it from history. Uses the KLIPY key built into release builds, or the
 * user's own (Settings → Emojis & GIFs); with neither, an onboarding empty-state is shown. Attribution per KLIPY's terms.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GifPanel(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboardManager by context.keyboardManager()
    val prefs by FlorisPreferenceStore
    val accent by prefs.theme.accentColor.collectPrefAsState()
    val apiKey by prefs.gif.klipyApiKey.collectPrefAsState()
    val searchEnabled by prefs.gif.enabled.collectPrefAsState()
    val history by prefs.gif.history.collectPrefAsState()
    val submittedQuery by keyboardManager.gifSearchSubmit.collectAsState()
    val scope = rememberCoroutineScope()
    val inputFeedbackController = LocalInputFeedbackController.current
    // "Enable GIF search" off means no request to KLIPY at all, key or not: every request below waits on
    // this, so the switch is what it says rather than a label in the settings.
    // The user's own key, or else the one built into release builds (GifApiKey), so a fresh install
    // searches GIFs with no setup.
    val hasKey = searchEnabled && GifApiKey.effective(apiKey).isNotBlank()

    var gifs by remember { mutableStateOf<List<GifItem>>(emptyList()) }
    var page by remember { mutableStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    var initialLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    // The last next-page request failed. Nothing asks again on its own (that would hammer a dead
    // connection on every scroll); the "Try again" item at the end of the grid clears it.
    var loadMoreFailed by remember { mutableStateOf(false) }
    // Bumped by "Try again" on the error state, to run the first-page request once more.
    var reloadToken by remember { mutableIntStateOf(0) }
    // The GIF being downloaded and inserted right now. A full GIF is megabytes; without a ring on
    // the cell a tap on mobile data reads as a tap that did nothing.
    var insertingId by remember { mutableStateOf<String?>(null) }
    // The coroutine downloading and inserting [insertingId], so a tap on another GIF can cancel it.
    var insertJob by remember { mutableStateOf<Job?>(null) }
    // What was sent recently is not for whoever picks up a locked phone, the same rule the emoji
    // and clipboard panels follow.
    val androidKeyguardManager = remember { context.systemService(AndroidKeyguardManager::class) }
    val deviceLocked = androidKeyguardManager.let { it.isDeviceLocked || it.isKeyguardLocked }
    // The long-pressed GIF, if any. Its own state rather than an id, because the sheet shows it.
    var menuItem by remember { mutableStateOf<GifItem?>(null) }
    val gridState = rememberLazyStaggeredGridState()
    // The recents row scrolls independently of the grid, and its GIFs animate independently too.
    val recentsState = rememberLazyListState()

    suspend fun loadPage(p: Int): GifPage =
        if (submittedQuery.isNullOrBlank()) GifManager.provider.trending(p)
        else GifManager.provider.search(submittedQuery!!, p)

    // First page (and reset) whenever the key or the submitted query changes, or on "Try again".
    LaunchedEffect(hasKey, submittedQuery, reloadToken) {
        if (!hasKey) return@LaunchedEffect
        initialLoading = true; loadError = false; gifs = emptyList(); page = 1; hasNext = false
        loadMoreFailed = false
        GifManager.ensureCustomerId()
        // Remember the term so it shows up as a recent-search chip next time.
        submittedQuery?.takeIf { it.isNotBlank() }?.let {
            GifHistoryHelper.addSearch(prefs, PrivateSession.isActive(context), it)
        }
        try {
            val first = loadPage(1)
            gifs = appendUnseenGifs(emptyList(), first.items)
            hasNext = first.hasNext
        } catch (e: CancellationException) {
            // An abandoned request (the query changed, the panel closed) changes no state: by the
            // time it gets here the request that replaced it has already reset everything.
            throw e
        } catch (e: Exception) {
            loadError = true
        }
        initialLoading = false
    }

    // Infinite scroll: fetch the next page as the user nears the end of the grid.
    LaunchedEffect(gridState, submittedQuery, hasKey) {
        // A request abandoned by the previous run of this effect no longer clears the flag itself.
        loadingMore = false
        // The failed flag is read here too, so clearing it ("Try again") asks again even though the
        // user has not scrolled.
        snapshotFlow { (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to loadMoreFailed }
            .collect { (lastVisible, failed) ->
                if (hasKey && hasNext && !failed && !loadingMore && gifs.isNotEmpty() && lastVisible >= gifs.size - 6) {
                    loadingMore = true
                    try {
                        val next = loadPage(page + 1)
                        gifs = appendUnseenGifs(gifs, next.items)
                        page += 1
                        hasNext = next.hasNext
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // One failed request is not the end of the list: hasNext stays as it was,
                        // and the "Try again" item asks for the same page again.
                        loadMoreFailed = true
                    }
                    loadingMore = false
                }
            }
    }

    fun insert(item: GifItem) {
        // A second tap on the GIF already on its way would send it twice.
        if (insertingId == item.id) return
        // A tap on another one means the user changed their mind: that download is dropped (it
        // stops at once, GifManager.download) and the new GIF goes instead of queueing behind it.
        insertJob?.cancel()
        insertingId = item.id
        insertJob = scope.launch {
            val self = coroutineContext[Job]
            val result = try {
                GifManager.insertGif(context, item)
            } finally {
                // Only the latest insert owns the ring; a cancelled one must not clear its successor's.
                if (insertJob === self) {
                    insertingId = null
                    insertJob = null
                }
            }
            when (result) {
                EditorInstance.MediaCommitResult.COMMITTED ->
                    keyboardManager.activeState.imeUiMode = ImeUiMode.TEXT
                EditorInstance.MediaCommitResult.COPIED_TO_CLIPBOARD -> {
                    context.showShortToast(R.string.gif__copied_to_clipboard)
                    keyboardManager.activeState.imeUiMode = ImeUiMode.TEXT
                }
                EditorInstance.MediaCommitResult.FAILED ->
                    context.showShortToast(R.string.gif__insert_failed)
            }
        }
    }

    val inResults = !submittedQuery.isNullOrBlank()

    SnyggColumn(
        elementName = FlorisImeUi.Media.elementName,
        modifier = modifier
            .fillMaxWidth()
            // Taller than a normal keyboard so more (and larger) GIFs are visible at once.
            .height(FlorisImeSizing.imeUiHeight() + FlorisImeSizing.keyboardRowBaseHeight * 2),
    ) {
        // Header: back, tappable search field, settings. Styled as the clipboard's header rather than
        // as the emoji panel's bottom row, whose 16 dp of vertical padding would leave these icons
        // about 8 dp in a row this height (#317).
        SnyggRow(
            elementName = FlorisImeUi.ClipboardHeader.elementName,
            modifier = Modifier
                .fillMaxWidth()
                .height(FlorisImeSizing.smartbarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PanelHeaderButton(
                onClick = {
                    if (inResults) {
                        keyboardManager.gifSearchSubmit.value = null // back to the home view
                    } else {
                        keyboardManager.activeState.imeUiMode = ImeUiMode.TEXT
                    }
                },
                modifier = Modifier.size(FlorisImeSizing.smartbarHeight),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringRes(R.string.action__back),
                    modifier = Modifier.size(FlorisImeSizing.mediaHeaderIconSize),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(vertical = 7.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0x22808080))
                    // Silent since this field shipped: a plain clickable is not a PanelHeaderButton and
                    // does not tick on its own, which #326 only caught for the panels it went looking
                    // through. The sticker panel's field is the same shape and asks the same way.
                    .clickable(enabled = hasKey) {
                        inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                        keyboardManager.activateGifSearch()
                    }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        modifier = Modifier
                            .size(20.dp)
                            .padding(end = 8.dp),
                    )
                    // This box stands in for a search field, so it has to be lettered like one. The
                    // real bar (KeyboardSearchBar) draws its query with a plain Text at the default
                    // size; a SnyggText here would inherit the header's 16sp and read a size larger
                    // than the thing it imitates (#317).
                    val headerStyle = rememberSnyggThemeQuery(FlorisImeUi.ClipboardHeader.elementName)
                    Text(
                        text = submittedQuery?.takeIf { it.isNotBlank() }
                            ?: stringRes(R.string.gif__search_placeholder),
                        color = headerStyle.foreground(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            PanelHeaderButton(
                onClick = { FlorisImeService.launchSettings("settings/media") },
                modifier = Modifier.size(FlorisImeSizing.smartbarHeight),
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringRes(R.string.settings__title),
                    modifier = Modifier.size(FlorisImeSizing.mediaHeaderIconSize),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            // Dimmed rather than covered, so the GIF being acted on stays visible behind the sheet —
            // which on a wall of moving thumbnails is the only way to see which one was long-pressed.
            val panelAlpha by animateFloatAsState(targetValue = if (menuItem != null) 0.12f else 1f)
            Box(modifier = Modifier.fillMaxSize().alpha(panelAlpha)) {
                when {
                    !searchEnabled -> GifSetupNeeded(R.string.gif__search_off) {
                        FlorisImeService.launchSettings("settings/media")
                    }
                    !hasKey -> GifSetupNeeded(R.string.gif__setup_needed) {
                        FlorisImeService.launchSettings("settings/media")
                    }
                    initialLoading -> GifCentered { CircularProgressIndicator(color = accent) }
                    loadError -> GifCentered {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SnyggText(FlorisImeUi.MediaEmojiSubheader.elementName, text = stringRes(R.string.gif__error))
                            SnyggText(
                                elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                                text = stringRes(R.string.gif__retry),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable {
                                        inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                                        reloadToken += 1
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                    else -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Home view: a row of recently used GIFs above trending. (Hidden while showing results.)
                            if (!inResults && !deviceLocked && history.recentGifs.isNotEmpty()) {
                                LazyRow(
                                    state = recentsState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(96.dp),
                                    contentPadding = PaddingValues(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    items(history.recentGifs, key = { "recent-${it.id}" }) { item ->
                                        GifThumb(
                                            item = item,
                                            fixedHeight = true,
                                            inserting = insertingId == item.id,
                                            accent = accent,
                                            scrolling = { recentsState.isScrollInProgress },
                                            onClick = {
                                                inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                                                insert(item)
                                            },
                                            onLongClick = {
                                                inputFeedbackController.keyLongPress(TextKeyData.UNSPECIFIED)
                                                menuItem = item
                                            },
                                        )
                                    }
                                }
                            }
                            if (gifs.isEmpty()) {
                                GifCentered {
                                    SnyggText(FlorisImeUi.MediaEmojiSubheader.elementName, text = stringRes(R.string.gif__no_results))
                                }
                            } else {
                                // Staggered so GIFs keep their own aspect ratio and pack tightly (no fixed
                                // cell height leaving gaps under shorter GIFs). More pages load on scroll.
                                LazyVerticalStaggeredGrid(
                                    state = gridState,
                                    columns = StaggeredGridCells.Adaptive(minSize = 128.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .panelScrollbar(gridState, accent),
                                    contentPadding = PaddingValues(4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalItemSpacing = 4.dp,
                                ) {
                                    items(gifs, key = { it.id }) { item ->
                                        GifThumb(
                                            item = item,
                                            inserting = insertingId == item.id,
                                            accent = accent,
                                            scrolling = { gridState.isScrollInProgress },
                                            onClick = {
                                                inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                                                insert(item)
                                            },
                                        )
                                    }
                                    if (loadMoreFailed && hasNext) {
                                        item(key = "load-more-retry", span = StaggeredGridItemSpan.FullLine) {
                                            Box(
                                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                SnyggText(
                                                    elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                                                    text = stringRes(R.string.gif__retry),
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(50))
                                                        .clickable {
                                                            inputFeedbackController.keyPress(TextKeyData.UNSPECIFIED)
                                                            loadMoreFailed = false
                                                        }
                                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (hasKey) {
                    SnyggText(
                        elementName = FlorisImeUi.SmartbarCandidateWordSecondaryText.elementName,
                        text = stringRes(R.string.gif__powered_by),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp),
                    )
                }
            }
            val sheetItem = menuItem
            if (sheetItem != null) {
                MediaActionOverlay(
                    onDismiss = { menuItem = null },
                    preview = {
                        AsyncImage(
                            model = sheetItem.previewUrl,
                            contentDescription = sheetItem.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth(0.8f)
                                .aspectRatio(1f),
                        )
                    },
                ) {
                    MediaAction(
                        icon = Icons.Default.Delete,
                        text = stringRes(R.string.action__delete),
                    ) {
                        scope.launch { GifHistoryHelper.removeGif(prefs, sheetItem.id) }
                        menuItem = null
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GifThumb(
    item: GifItem,
    inserting: Boolean,
    accent: Color,
    onClick: () -> Unit,
    scrolling: () -> Boolean,
    fixedHeight: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    // Every cell here is animated, which makes this panel the heavier of the two: Coil hands over an
    // AnimatedImageDrawable and never memory-caches it, so a grid in motion is decoding new frames and
    // whole new images at the same time. Pausing for the length of the scroll gives the incoming
    // decodes the room, and costs nothing anyone can perceive — an animation cannot be read mid-fling.
    var animation by remember(item.id) { mutableStateOf<Animatable?>(null) }
    LaunchedEffect(animation) {
        val running = animation ?: return@LaunchedEffect
        snapshotFlow { scrolling() }.collect { moving ->
            if (moving) running.stop() else running.start()
        }
    }
    val ratio = if (item.width > 0 && item.height > 0) {
        (item.width.toFloat() / item.height.toFloat()).coerceIn(0.6f, 2.2f)
    } else 1f
    val base = if (fixedHeight) Modifier.fillMaxHeight() else Modifier.fillMaxWidth()
    val clickMod = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable { onClick() }
    }
    // The box carries the size, shape and click that the image used to carry itself, so the busy
    // overlay below can sit exactly on the cell.
    Box(
        modifier = base
            .then(if (fixedHeight) Modifier.padding(horizontal = 3.dp) else Modifier)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x22808080))
            .then(clickMod),
    ) {
        AsyncImage(
            model = item.previewUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            onSuccess = { state ->
                animation = (state.result.image as? DrawableImage)?.drawable as? Animatable
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (inserting) {
            // Same ring as a sticker that is being prepared (StickerPanel): sized to the cell so it
            // reads as "this one is busy". Accent, because with no MaterialTheme in the IME an
            // untinted indicator comes out in Compose's built-in purple.
            Box(
                modifier = Modifier.matchParentSize().background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = accent,
                )
            }
        }
    }
}

@Composable
private fun GifCentered(content: @Composable () -> Unit) {
    SnyggBox(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) { content() }
}

@Composable
private fun GifSetupNeeded(@StringRes headline: Int, onSetup: () -> Unit) {
    SnyggBox(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SnyggText(FlorisImeUi.MediaEmojiSubheader.elementName, text = stringRes(headline))
            SnyggText(
                elementName = FlorisImeUi.SmartbarCandidateWordText.elementName,
                text = stringRes(R.string.gif__setup_needed_action),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onSetup() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
