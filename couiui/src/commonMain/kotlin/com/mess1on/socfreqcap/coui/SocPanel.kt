// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
@file:OptIn(ExperimentalScrollBarApi::class)
package com.mess1on.socfreqcap.coui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import com.mess1on.socfreqcap.coui.resources.*
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.blur.isRuntimeShaderSupported
import io.github.suqi8.coui.kmp.effect.LocalCOUIMaterialEffectEnabled
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.*
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.NavDisplayEffects
import io.github.suqi8.coui.kmp.nav.core.NavKey
import io.github.suqi8.coui.kmp.nav.gesture.PredictiveBackHandler
import io.github.suqi8.coui.kmp.nav.core.rememberNavBackStack
import io.github.suqi8.coui.kmp.nav.transition.NavTransitions
import io.github.suqi8.coui.kmp.overlay.OverlayLoadingDialog
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource

@Serializable
private data class Destination(val id: String) : NavKey

/** 一份业务导航栈。序列化只保存页面 ID，不保存模块数据、显示文字或写入回调。 */
@Composable
fun SocPanel(
    pages: List<PageModel>,
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    onLiquid: () -> Unit,
    panel: Panel?,
    dismiss: () -> Unit,
    message: Pair<Long, String>?,
    consume: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pages.isEmpty()) return
    val theme = remember(appearance.mode, appearance.accent) {
        ThemeController(
            colorSchemeMode = when (appearance.mode) {
                1 -> ColorSchemeMode.Light
                2 -> ColorSchemeMode.Dark
                else -> ColorSchemeMode.System
            },
            themeColor = when (appearance.accent) {
                1 -> COUIThemeColors.Green
                2 -> COUIThemeColors.SingleEighth
                else -> COUIThemeColors.Blue
            },
        )
    }
    val stack = rememberNavBackStack(Destination(pages.first().id))
    val keys = pages.map { Destination(it.id) }
    // 进入页面、同步回退和系统返回都由同一宿主提交，避免滑动时弹两次。
    LaunchedEffect(keys) {
        if (stack.toList() != keys) {
            androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                stack.clear()
                stack.addAll(keys)
            }
        }
    }
    val current by rememberUpdatedState(pages)
    val prefs by rememberUpdatedState(appearance)
    val overlay by rememberUpdatedState(panel)
    val feedback by rememberUpdatedState(message)
    val material = appearance.blur && isRuntimeShaderSupported()
    val transition = remember(appearance.canAnimate, appearance.level) {
        when {
            !appearance.canAnimate -> NavTransitions.None
            appearance.level == 1 -> NavTransitions.COUIDefault
            else -> object : io.github.suqi8.coui.kmp.nav.transition.NavTransition by NavTransitions.COUIDefault {
                private val defaults = NavTransitions.COUIPageMotion
                override val motion = io.github.suqi8.coui.kmp.nav.transition.NavMotion(
                    commit = defaults.commit,
                    cancel = defaults.cancel,
                    programmatic = io.github.suqi8.coui.kmp.nav.transition.NavSettleSpec.Tween(
                        if (appearance.level == 0) 265 else 415, NavTransitions.COUIPageEasing,
                    ),
                )
            }
        }
    }
    COUITheme(controller = theme) {
        CompositionLocalProvider(
            LocalCouiBlurEnabled provides material,
            LocalTabMotion provides appearance.canAnimate,
            LocalCOUIMaterialEffectEnabled provides material,
        ) {
            NavDisplay(
                backStack = stack,
                modifier = modifier.fillMaxSize(),
                onBack = { if (overlay != null) dismiss() else current.last().onBack() },
                transition = transition,
                effects = NavDisplayEffects(
                    backdropColor = COUITheme.colorScheme.backgroundWithCard,
                    blockInputDuringTransition = true,
                ),
            ) {
                entry<Destination>(contentKey = { it.id }) { destination ->
                    val live = current.firstOrNull { it.id == destination.id }
                    // 保留退出帧；不从已离开的页面重新读写业务状态。
                    val retained = remember(destination.id) { arrayOfNulls<PageModel>(1) }
                    if (live != null) SideEffect { retained[0] = live }
                    val page = live ?: retained[0] ?: return@entry
                    val active = page.id == current.last().id
                    val holder = rememberSaveableStateHolder()
                    holder.SaveableStateProvider(page.paneKey) {
                        if (page.route == "theme") {
                            CouiAppearance(prefs, onAppearance, page.onBack, onLiquid)
                        } else {
                            ScreenPage(
                                page, active, if (active) overlay else null, dismiss,
                                if (active) feedback else null, consume, active && prefs.busy, prefs.taskLabel,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Navigation(page: PageModel, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    FloatingNavigationBar(modifier = modifier) {
        page.tabLabels.forEachIndexed { index, title ->
            val glyph = NavGlyphs.items[index]
            FloatingNavigationBarItem(
                selected = index == page.tab,
                onClick = { onTab(index) },
                icon = glyph.outline,
                selectedIcon = glyph.filled,
                label = title,
            )
        }
    }
}

@Composable
private fun ScreenPage(
    page: PageModel,
    active: Boolean,
    panel: Panel?,
    dismiss: () -> Unit,
    message: Pair<Long, String>?,
    consume: (Long) -> Unit,
    busy: Boolean,
    task: String?,
    modifier: Modifier = Modifier,
) {
    val homeSearch = page.route == "about" || page.route == "features"
    val searchable = homeSearch || page.search != null
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val search = rememberTopAppBarSearchState(active = searching)
    val list = rememberLazyListState()
    val results = rememberLazyListState()
    val focus = LocalFocusManager.current
    val coroutine = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val text = message?.let { localized(it.second) }
    LaunchedEffect(message?.first) {
        if (message != null && text != null) {
            snackbar.showSnackbar(text)
            consume(message.first)
        }
    }
    LaunchedEffect(results.isScrollInProgress) {
        if (results.isScrollInProgress) focus.clearFocus()
    }
    LaunchedEffect(query) { if (searching) results.scrollToItem(0) }
    // Only intercept confirmation guards and directly restored panes with no retained
    // owner. NavDisplay animates normal returns. Root tabs belong to the system.
    PredictiveBackHandler(
        enabled = active && page.backWithinPage && !searching && panel == null && !busy,
        onProgress = { events -> events.collect { } },
        onCommit = page.onBack,
        onCancel = {},
    )
    val showBar = page.root && !searching
    CouiPageScaffold(
        title = localized(page.title),
        modifier = modifier,
        wide = isWideWindow(),
        onBack = if (page.root) null else page.onBack,
        topBarStyle = if (searchable && page.root) CouiTopBarStyle.SettingsHome else CouiTopBarStyle.Large,
        topBarSearchState = if (searchable) search else null,
        snackbarHostState = snackbar,
        actions = {
            page.powerActions?.invoke()
            page.onControlSearch?.let { open ->
                IconButton(onClick = open, enabled = !busy) { Icon(COUIIcons.Search, stringResource(Res.string.shell_controls_search)) }
            }
            page.onRefresh?.let { refresh ->
                IconButton(onClick = refresh, enabled = !busy) { Icon(COUIIcons.Refresh, stringResource(Res.string.shell_refresh)) }
            }
        },
        topBarBottomContent = {
            if (page.id == "threads" && page.rows.firstOrNull() is Segments) {
                val tabs = page.rows.first() as Segments
                ContourStrip(tabs, available = !busy,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp))
            }
            if (searchable) TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it.take(128) },
                expanded = searching,
                onExpandedChange = { searching = it; if (!it) query = "" },
                cancelText = stringResource(Res.string.ap_cancel),
                label = stringResource(when {
                    page.route == "features" -> Res.string.shell_controls_search
                    homeSearch -> Res.string.shell_settings_search
                    else -> Res.string.shell_search
                }),
                onSearch = { focus.clearFocus() },
            )
        },
        bottomBar = {
            if (showBar) Navigation(page, onTab = { index ->
                if (page.tab == index) coroutine.launch { list.animateScrollToItem(0) }
                else if (active) page.onTab(index)
            })
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            page.wallpaper?.let { image ->
                Image(image, null, Modifier.fillMaxSize(), alignment = androidx.compose.ui.BiasAlignment(page.focusX, page.focusY),
                    contentScale = ContentScale.Crop, alpha = page.wallpaperAlpha)
            }
            if (!searchable || search.isContentVisible) {
                val pinned = page.id == "threads" && page.rows.firstOrNull() is Segments
                PageList(page, scope, list, if (pinned) page.rows.drop(1) else page.rows, Modifier.topAppBarSearchContent(search))
            }
            if (searchable && search.isResultsVisible) {
                val filtered = if (homeSearch) settingsMatches(page.rows, query) else remember(page, query, active) {
                    if (active) page.search?.invoke(query.trim()).orEmpty() else emptyList()
                }
                PageList(page, scope, results, filtered, Modifier.topAppBarSearchResults(search))
            }
            if (showBar) FloatingNavigationBarScrim(Modifier.align(Alignment.BottomCenter))
            if (active) {
                PanelOverlay(panel, dismiss, page.icon)
                OverlayLoadingDialog(show = busy && panel == null, text = task?.let { localized(it) } ?: stringResource(Res.string.shell_wait))
            }
        }
    }
}

@Composable
private fun settingsMatches(rows: List<Element>, query: String): List<Element> {
    val matches = mutableListOf<Element>()
    var mode: Segments? = null
    val term = query.trim()
    for (block in rows) {
        if (block is Segments && (term.isEmpty() || block.labels.any { it.contains(term, true) } ||
                stringResource(Res.string.biz_policy_scheduling_mode).contains(term, true))) {
            mode = block
        }
        if (block !is Group) continue
        for (row in block.rows) if (row is Entry && row.enabled && row.click != null) {
            if (term.isEmpty() || localized(row.title).contains(term, true) || localized(row.summary).contains(term, true)) {
                matches.add(row)
            }
        }
    }
    return listOfNotNull(mode, if (matches.isEmpty()) null else Group(matches))
}

@Composable
private fun PageList(
    page: PageModel,
    scope: CouiPageContentScope,
    state: LazyListState,
    rows: List<Element>,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalCardOpacity provides page.cardOpacity) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().couiPageScroll(scope),
                state = state,
                contentPadding = scope.contentPadding,
                flingBehavior = rememberCOUIFlingBehavior(),
            ) {
                if (rows.isEmpty()) item { EmptyState(title = stringResource(Res.string.shell_empty)) }
                panelItems(rows, page.icon)
                item(key = "soc_tail") { Spacer(Modifier.height(32.dp)) }
            }
        }
        VerticalScrollBar(
            adapter = rememberScrollBarAdapter(state),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            trackPadding = scope.contentPadding,
        )
    }
}
