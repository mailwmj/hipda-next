package net.jejer.hipda.feature.app

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.HiltViewModelFactory
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import dagger.hilt.internal.GeneratedComponentManagerHolder
import kotlin.math.roundToInt
import net.jejer.hipda.R
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.feature.common.DetailChromeSpec
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.FullScreenToggle
import net.jejer.hipda.feature.common.LocalRootSidebarMenuSpec
import net.jejer.hipda.feature.common.RootSidebarMenuSpec
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.HiGlassState
import net.jejer.hipda.ui.designsystem.glass.LocalHiGlassSuspended
import net.jejer.hipda.ui.designsystem.glass.hiGlassSource
import net.jejer.hipda.ui.designsystem.glass.rememberHiGlassState
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.designsystem.motion.hiFadeIn
import net.jejer.hipda.ui.designsystem.motion.hiFadeOut
import net.jejer.hipda.ui.designsystem.motion.hiSlideInHorizontally
import net.jejer.hipda.ui.designsystem.motion.hiSlideOutHorizontally
import net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope
import net.jejer.hipda.ui.designsystem.state.HiEmptyState
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayout
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.mapDestinationToSidebarEntry
import net.jejer.hipda.ui.shell.toShellDestination

@Immutable
private sealed interface RightPaneSlot {
    val depth: Int
    val slotKey: Any
    val threadTid: String? get() = null
    data object Empty : RightPaneSlot { override val depth = 0; override val slotKey = "empty" }
    data class Thread(val args: ThreadNavArgs) : RightPaneSlot {
        override val depth = 0
        override val slotKey = "thread:${args.tid}"
        override val threadTid = args.tid
    }
    data class SmsConversation(val args: SmsConversationArgs) : RightPaneSlot { override val depth = 0; override val slotKey = "sms:${args.uid}" }
    data object Settings : RightPaneSlot { override val depth = 0; override val slotKey = "settings" }
    data class MineSubList(val entry: ShellSidebarEntry) : RightPaneSlot { override val depth = 0; override val slotKey = "mine:${sidebarSaveableKey(entry)}" }
    data class Drilldown(val entry: DetailDrilldownEntry, override val depth: Int) : RightPaneSlot {
        override val slotKey: Any = when (entry) {
            is DetailDrilldownEntry.UserProfile -> "drill:$depth:u:${entry.uid}:${entry.navId}"
            is DetailDrilldownEntry.SmsConversation -> "drill:$depth:s:${entry.args.uid}"
            is DetailDrilldownEntry.Thread -> "drill:$depth:t:${entry.args.tid}"
        }
        override val threadTid: String? = (entry as? DetailDrilldownEntry.Thread)?.args?.tid
    }
}

private data class SinglePaneLayer(val slotKey: String, val state: NextAppState, val isInteractive: Boolean, val isTopCard: Boolean)

private data class PendingSinglePaneTransition(val phase: SinglePaneBackPhase, val snapshot: SinglePaneBackSnapshot, val startProgress: Float)

private fun singlePaneSlotKey(
    state: NextAppState,
    destination: ShellDestination,
    sidebarEntry: ShellSidebarEntry,
    isSidebar: Boolean,
): String = when {
    state.detailDrilldownStack.isNotEmpty() -> when (val e = state.detailDrilldownStack.last()) {
        is DetailDrilldownEntry.UserProfile -> "single:drill:${state.detailDrilldownStack.size}:u:${e.uid}:${e.navId}"
        is DetailDrilldownEntry.SmsConversation -> "single:drill:${state.detailDrilldownStack.size}:s:${e.args.uid}"
        is DetailDrilldownEntry.Thread -> "single:drill:${state.detailDrilldownStack.size}:t:${e.args.tid}"
    }
    state.selectedThread != null -> "single:thread:${state.selectedThread.tid}"
    state.selectedSmsConversation != null -> "single:sms:${state.selectedSmsConversation.uid}"
    sidebarEntry == ShellSidebarEntry.Settings && state.isSettingsDetailOpen -> "single:settings_detail"
    destination == ShellDestination.Forum -> "single:forum"
    destination == ShellDestination.Messages -> "single:messages"
    destination == ShellDestination.Search -> "single:search"
    isSidebar -> "single:sidebar_secondary"
    state.activeMineSubPage != null -> "single:mine_sub:${sidebarSaveableKey(state.activeMineSubPage)}"
    else -> "single:mine_menu"
}

private fun singlePaneSlotDepth(state: NextAppState, destination: ShellDestination, sidebarEntry: ShellSidebarEntry, isSidebar: Boolean): Int {
    var depth = state.detailDrilldownStack.size
    if (!isSidebar && destination == ShellDestination.Mine && state.activeMineSubPage != null) depth += 1
    if (sidebarEntry == ShellSidebarEntry.Settings && state.isSettingsDetailOpen) depth += 1
    if (state.selectedThread != null || state.selectedSmsConversation != null) depth += 1
    return depth
}

/** 满栈 10→10 裁底后退回同一下层页面（10→9）时按页面身份续接进度，非满栈保持原槽位键精确匹配。 */
private fun SinglePanePredictiveBackController.interruptibleBackProgressMatchingUnderlay(
    anchorKey: String, underlayKey: String, underlayState: NextAppState, layoutMode: ShellPaneLayoutMode, phases: Set<SinglePaneBackPhase>,
): Float {
    val snap = snapshot
    val companionKey = if (snap != null && isCappedDrilldownBackToSameUnderlay(snap.companionState, underlayState)) snap.companionSlotKey else underlayKey
    return interruptibleProgressFor(anchorKey, companionKey, layoutMode, phases, 0f)
}

internal const val MAX_SAVED_DETAIL_STATES: Int = 20

/**
 * 提升到 `HiAdaptiveShell` `AnimatedContent` 之外的槽位与可保存状态宿主（R-E3 B2）：
 * 跨一级目的地共享同一 `SaveableStateHolder` 与 `detailMovables`，确保切页不丢列表/详情滚动位，
 * 且同帖跨目的地移交时直接迁移唯一 `movableContentOf` 实例、绝不产生重复 `SaveableStateProvider` key。
 */
@Stable
class MultiPaneSlotHolder internal constructor(
    internal val hostViewModel: NextAppHostViewModel,
    internal val saveableStateHolder: SaveableStateHolder,
    private val maxSavedDetailStates: Int = MAX_SAVED_DETAIL_STATES,
) {
    private val savedDetailLimit: Int = maxSavedDetailStates.coerceAtLeast(1)
    internal var detailRenderer: @Composable (ThreadNavArgs, DetailChromeSpec, PaddingValues, LazyListState, () -> Unit) -> Unit = { _, _, _, _, _ -> }
    internal var activeThreadTids: Set<String> = emptySet()
    internal val detailMovables = LinkedHashMap<String, @Composable (ThreadNavArgs, DetailChromeSpec, PaddingValues, () -> Unit) -> Unit>()
    private val savedDetailLru = LinkedHashMap<String, Unit>(savedDetailLimit + 1, 0.75f, true)
    private val mountedDetailCounts = HashMap<String, Int>()

    internal fun updateActiveThreadTids(tids: Set<String>) {
        if (activeThreadTids == tids) return
        activeThreadTids = tids
        detailMovables.keys.removeAll { it !in tids && (mountedDetailCounts[it] ?: 0) == 0 }
        evictExcessSavedDetailStates()
    }

    private fun onDetailStateMounted(tid: String) {
        mountedDetailCounts[tid] = (mountedDetailCounts[tid] ?: 0) + 1
        savedDetailLru[tid] = Unit
        evictExcessSavedDetailStates()
    }

    private fun onDetailStateDisposed(tid: String, isInactive: Boolean) {
        val next = (mountedDetailCounts[tid] ?: 0) - 1
        if (next <= 0) mountedDetailCounts.remove(tid) else mountedDetailCounts[tid] = next
        if (isInactive) evictExcessSavedDetailStates()
    }

    private fun evictExcessSavedDetailStates() {
        if (savedDetailLru.size <= savedDetailLimit) return
        val iterator = savedDetailLru.keys.iterator()
        while (savedDetailLru.size > savedDetailLimit && iterator.hasNext()) {
            val candidate = iterator.next()
            if (candidate !in activeThreadTids && (mountedDetailCounts[candidate] ?: 0) == 0) {
                iterator.remove()
                saveableStateHolder.removeState(detailSaveableKey(candidate))
            }
        }
    }

    internal fun detailMovableFor(tid: String) = detailMovables.getOrPut(tid) {
        movableContentOf { args: ThreadNavArgs, chromeSpec: DetailChromeSpec, padding: PaddingValues, onBack: () -> Unit ->
            val factory = rememberThreadViewModelProviderFactory()
            val parentOwner = LocalViewModelStoreOwner.current
            val extras = remember(parentOwner) {
                (parentOwner as? HasDefaultViewModelProviderFactory)?.defaultViewModelCreationExtras ?: CreationExtras.Empty
            }
            key(args.tid) {
                DisposableEffect(args.tid) {
                    hostViewModel.onThreadMounted(args.tid)
                    onDetailStateMounted(args.tid)
                    onDispose {
                        hostViewModel.onThreadDisposed(args.tid)
                        val isInactive = args.tid !in activeThreadTids
                        if (isInactive) {
                            detailMovables.remove(args.tid)
                        }
                        onDetailStateDisposed(args.tid, isInactive)
                    }
                }
                saveableStateHolder.SaveableStateProvider(key = detailSaveableKey(args.tid)) {
                    val scopedOwner = remember(hostViewModel, args.tid, factory, extras) {
                        hostViewModel.viewModelStoreOwnerForThread(args.tid, factory, extras)
                    }
                    val listState = rememberLazyListState()
                    CompositionLocalProvider(LocalViewModelStoreOwner provides scopedOwner) {
                        detailRenderer(args, chromeSpec, padding, listState, onBack)
                    }
                }
            }
        }
    }
}

@Composable
fun rememberMultiPaneSlotHolder(hostViewModel: NextAppHostViewModel): MultiPaneSlotHolder {
    val saveableStateHolder = rememberSaveableStateHolder()
    return remember(hostViewModel, saveableStateHolder) { MultiPaneSlotHolder(hostViewModel, saveableStateHolder) }
}

/**
 * M5 完整多栏阅读引擎（单栏 / 图标轨单栏 / 紧凑与完整三栏 / 物理铰链双栏 / 全屏阅读）：
 * - 三栏中右分隔线由父容器 `Box` 横向门控手势驱动 [PaneDividerController] 连续拖拽（拖动态同步像素状态、松手死区与切档走 `Animatable` + `HiMotion.spatialSnap()`），
 *   不遮挡中栏右上「更多」/右栏左上「返回」及列表竖滑（R-E3 B1），空右栏每帧严格 `≥ 160dp` 且不含 `0dp`（B4-E3 ①）；
 * - 消费外层提升的 [slotHolder] 并按分支快照 [destination] 渲染，跨一级目的地保留全部 `LazyListState`
 *   且切页过渡期间同页与同玻璃源绝不双份挂载（R-E3 B2）；
 * - 详情顶栏 `全屏阅读 / 显示列表` 联动隐藏左中栏并释放中栏玻璃源；铰链双栏强制 `useGlassTopBar = false` 守 3 区域上限。
 */
@Composable
fun MultiPaneReadingContainer(
    paneLayout: ShellPaneLayout,
    appState: NextAppState,
    hostViewModel: NextAppHostViewModel,
    contentPadding: PaddingValues,
    persistedPaneSplit: PaneSplit,
    persistedMiddleWidthDp: Int?,
    onPaneSplitChange: (PaneSplit) -> Unit,
    onMiddleWidthChange: (Int) -> Unit,
    forumSwitchStyle: ForumSwitchStyle,
    onOpenSidebarDrawer: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sidebarUnreadCount: Int = 0,
    destination: ShellDestination = appState.selectedDestination,
    slotHolder: MultiPaneSlotHolder = rememberMultiPaneSlotHolder(hostViewModel),
    shellGlassState: HiGlassState? = null,
    onMiddlePaneWidthChanged: (Dp) -> Unit = {},
    suppressDetailBottomGlass: Boolean = false,
    swipeBackEnabled: Boolean = true,
    hasSwipeBackOverlay: Boolean = false,
    rightPaneOverlay: (@Composable () -> Unit)? = null,
    forumContent: @Composable (ForumChromeSpec, PaddingValues, LazyListState) -> Unit,
    detailContent: @Composable (ThreadNavArgs, DetailChromeSpec, PaddingValues, LazyListState, () -> Unit) -> Unit,
    secondaryListContent: @Composable (ShellSidebarEntry, Boolean, (() -> Unit)?, PaddingValues, LazyListState) -> Unit = { _, _, _, _, _ -> },
    mineMenuContent: @Composable (PaddingValues) -> Unit = {},
    settingsDetailContent: @Composable (PaddingValues) -> Unit = {},
    userProfileContent: @Composable (DetailDrilldownEntry.UserProfile, Boolean, () -> Unit, PaddingValues) -> Unit = { _, _, _, _ -> },
    smsConversationContent: @Composable (SmsConversationArgs, Boolean, () -> Unit, PaddingValues) -> Unit = { _, _, _, _ -> },
) {
    val density = LocalDensity.current
    val reducedMotion = HiTheme.isReducedMotion
    val middleGlassState = rememberHiGlassState()
    val isActiveDestination = destination == appState.selectedDestination
    val saveableStateHolder = slotHolder.saveableStateHolder

    val currentForumContent by rememberUpdatedState(forumContent)
    val currentSecondaryList by rememberUpdatedState(secondaryListContent)
    val currentMineMenu by rememberUpdatedState(mineMenuContent)
    val currentSettingsDetail by rememberUpdatedState(settingsDetailContent)
    val currentUserProfile by rememberUpdatedState(userProfileContent)
    val currentSmsConversation by rememberUpdatedState(smsConversationContent)
    val latestOnSplitChange by rememberUpdatedState(onPaneSplitChange)
    val latestOnMiddleWidthChange by rememberUpdatedState(onMiddleWidthChange)
    if (isActiveDestination) {
        slotHolder.detailRenderer = detailContent
        slotHolder.updateActiveThreadTids(appState.activeThreadTids())
    }

    val secondaryMovables = remember(saveableStateHolder) {
        LinkedHashMap<String, @Composable (ShellSidebarEntry, Boolean, (() -> Unit)?, PaddingValues) -> Unit>()
    }

    LaunchedEffect(isActiveDestination, paneLayout.hasDetailPane, appState.hasDetailContent) {
        if (isActiveDestination && (!paneLayout.hasDetailPane || !appState.hasDetailContent)) {
            hostViewModel.exitFullScreenReading()
        }
    }

    val forumMovable = remember(saveableStateHolder) {
        movableContentOf { source: ForumListSource, chromeSpec: ForumChromeSpec, padding: PaddingValues ->
            saveableStateHolder.SaveableStateProvider(key = forumSaveableKey(source)) {
                currentForumContent(chromeSpec, padding, rememberLazyListState())
            }
        }
    }

    fun secondaryMovableFor(entry: ShellSidebarEntry) = secondaryMovables.getOrPut(sidebarSaveableKey(entry)) {
        movableContentOf { target: ShellSidebarEntry, showBack: Boolean, onBack: (() -> Unit)?, padding: PaddingValues ->
            saveableStateHolder.SaveableStateProvider(key = sidebarSaveableKey(target)) {
                currentSecondaryList(target, showBack, onBack, padding, rememberLazyListState())
            }
        }
    }

    fun detailMovableFor(tid: String) = slotHolder.detailMovableFor(tid)

    // 退场分支按自身 destination 快照解析条目，避免跨目的地过渡期间双份渲染目标页（R-E3 B2）
    val branchSidebarEntry = if (appState.selectedSidebarEntry.toShellDestination() == destination) {
        appState.selectedSidebarEntry
    } else {
        mapDestinationToSidebarEntry(
            destination = destination,
            activeForumFid = (appState.activeForumSource as? ForumListSource.Forum)?.fid,
            activeMessageEntry = appState.activeMessageEntry,
            activeMineSubPage = appState.activeMineSubPage,
            lastVisitedMineEntry = appState.lastVisitedMineEntry,
        )
    }
    val branchAppState = if (isActiveDestination) {
        appState
    } else {
        appState.copy(
            selectedDestination = destination,
            selectedSidebarEntry = branchSidebarEntry,
            selectedThread = null,
            selectedSmsConversation = null,
            isSettingsDetailOpen = false,
            detailDrilldownStack = emptyList(),
            isFullScreenReading = false,
        )
    }

    val isSinglePane = paneLayout.layoutMode.isSinglePaneMode()
    val singlePaneMotionScope = rememberHiMotionCoroutineScope()
    val singlePaneBackController = remember(singlePaneMotionScope) { SinglePanePredictiveBackController(singlePaneMotionScope) }
    val singlePaneSlotTracker = remember { SinglePaneSlotTracker() }
    LaunchedEffect(isSinglePane, paneLayout.layoutMode, isActiveDestination, reducedMotion) {
        if (!isSinglePane || !isActiveDestination || reducedMotion ||
            singlePaneBackController.snapshot?.let { it.layoutMode != paneLayout.layoutMode } == true
        ) singlePaneBackController.resetImmediate()
    }
    if (!isSinglePane || !isActiveDestination) SideEffect { singlePaneSlotTracker.clear() }
    DisposableEffect(singlePaneBackController) { onDispose { singlePaneBackController.resetImmediate() } }

    val backAction = resolveMultiPaneBackAction(appState, paneLayout.layoutMode)
    if (!isSinglePane) {
        BackHandler(enabled = isActiveDestination && backAction != MultiPaneBackAction.PassToSystem) { hostViewModel.handleBack(paneLayout.layoutMode) }
    } else {
        fun resolveBackTarget(state: NextAppState): Triple<String, String, NextAppState>? {
            val action = resolveMultiPaneBackAction(state, paneLayout.layoutMode)
            if (state.selectedDestination != destination || !action.supportsSinglePanePredictiveBack()) return null
            val sidebar = state.selectedSidebarEntry.takeIf { it.toShellDestination() == destination } ?: branchSidebarEntry
            val nextState = applyMultiPaneBackAction(state, action)
            val topKey = singlePaneSlotKey(state, destination, sidebar, paneLayout.isSidebar)
            val nextSidebar = nextState.selectedSidebarEntry.takeIf { it.toShellDestination() == destination } ?: sidebar
            val nextKey = singlePaneSlotKey(nextState, destination, nextSidebar, paneLayout.isSidebar)
            return if (topKey != nextKey) Triple(topKey, nextKey, nextState) else null
        }
        val scrubBaseProgress = remember(singlePaneBackController) { floatArrayOf(0f) }
        SinglePaneBackHandler(
            enabled = isActiveDestination && backAction != MultiPaneBackAction.PassToSystem,
            onProgress = { p ->
                if (reducedMotion) return@SinglePaneBackHandler
                // U35：进度是否继续当前跟手由控制器判定（待落位提交期间返回 false），否则重新起手建快照
                if (singlePaneBackController.phase == SinglePaneBackPhase.Scrubbing &&
                    singlePaneBackController.onScrubProgress((scrubBaseProgress[0] + p).coerceIn(0f, 1f))
                ) return@SinglePaneBackHandler
                resolveBackTarget(hostViewModel.state.value)?.let { (topKey, underlayKey, underlayState) ->
                    val base = singlePaneBackController.interruptibleBackProgressMatchingUnderlay(topKey, underlayKey, underlayState, paneLayout.layoutMode, setOf(SinglePaneBackPhase.Entering))
                    scrubBaseProgress[0] = base
                    singlePaneBackController.onScrubStart(topKey, underlayKey, underlayState, paneLayout.layoutMode, (base + p).coerceIn(0f, 1f))
                }
            },
            onCancel = { scrubBaseProgress[0] = 0f; singlePaneBackController.cancelScrub(reducedMotion, singlePaneBackController.consumeSwipeVelocity()) },
            onComplete = {
                scrubBaseProgress[0] = 0f
                val releaseVelocity = singlePaneBackController.consumeSwipeVelocity()
                val target = if (!reducedMotion) resolveBackTarget(hostViewModel.state.value) else null
                val handled = hostViewModel.handleBack(paneLayout.layoutMode)
                if (handled && target != null) {
                    // U35：提交只出栈。控制器停在跟手进度（画面就是松手那一刻），落位帧由 pendingTransition 从该进度续接退场，
                    // 因此提交帧不再需要「先开 Committing、等 appState 追上」的窗口。非手势返回此处相位是 Idle，落位后从 0 起。
                    singlePaneBackController.onCommitReleased(releaseVelocity)
                } else if (handled) {
                    singlePaneBackController.resetImmediate()
                }
            },
        )
    }

    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val detailPanePadding = remember(paneLayout.layoutMode, contentPadding, navBarsBottom) {
        if (paneLayout.layoutMode == ShellPaneLayoutMode.HingeTwoPane) PaddingValues(bottom = navBarsBottom) else contentPadding
    }
    val showForumTabs = !paneLayout.isSidebar && forumSwitchStyle == ForumSwitchStyle.TABS
    val openSidebar = if (isActiveDestination && !paneLayout.isSidebar && forumSwitchStyle == ForumSwitchStyle.SIDEBAR) onOpenSidebarDrawer else null
    val rootSidebarMenu = remember(openSidebar, sidebarUnreadCount, paneLayout.hasDetailPane) {
        if (openSidebar != null && !paneLayout.hasDetailPane) RootSidebarMenuSpec(openSidebar, sidebarUnreadCount) else null
    }
    val forumChromeSpec = remember(isActiveDestination, paneLayout.isSidebar, paneLayout.layoutMode, shellGlassState, middleGlassState, showForumTabs, openSidebar, rootSidebarMenu) {
        when {
            !isActiveDestination -> ForumChromeSpec(showForumTabs, useGlassTopBar = false, externalGlassState = null, onOpenSidebar = null)
            paneLayout.layoutMode == ShellPaneLayoutMode.HingeTwoPane -> ForumChromeSpec(showForumTabs, useGlassTopBar = false, externalGlassState = shellGlassState, onOpenSidebar = openSidebar)
            paneLayout.isSidebar -> ForumChromeSpec(false, useGlassTopBar = true, externalGlassState = middleGlassState, onOpenSidebar = null)
            else -> ForumChromeSpec(showForumTabs, useGlassTopBar = true, externalGlassState = shellGlassState, onOpenSidebar = openSidebar, sidebarUnreadCount = rootSidebarMenu?.unreadCount ?: 0)
        }
    }
    val fullScreenToggle = remember(paneLayout.hasDetailPane, branchAppState.isFullScreenReading, hostViewModel) {
        if (paneLayout.hasDetailPane) FullScreenToggle(branchAppState.isFullScreenReading, hostViewModel::toggleFullScreenReading) else null
    }
    val rootDetailChrome = remember(paneLayout.hasDetailPane, fullScreenToggle, suppressDetailBottomGlass) {
        DetailChromeSpec(!paneLayout.hasDetailPane, fullScreenToggle, suppressBottomGlass = suppressDetailBottomGlass)
    }
    val drilldownDetailChrome = remember(fullScreenToggle, suppressDetailBottomGlass) {
        DetailChromeSpec(showBack = true, fullScreenState = fullScreenToggle, suppressBottomGlass = suppressDetailBottomGlass)
    }

    val listPaneTitle = stringResource(R.string.shell_pane_list_title)
    val detailPaneTitle = stringResource(R.string.shell_pane_detail_title)
    val slideOffsetPx = with(density) { 24.dp.roundToPx() }
    val listGlassModifier = if (isActiveDestination && shellGlassState != null) Modifier.hiGlassSource(shellGlassState) else Modifier

    @Composable
    fun RenderRightSlot(slot: RightPaneSlot, padding: PaddingValues) {
        val currentSlot by rememberUpdatedState(slot)
        val emptyText = when (branchSidebarEntry) {
            ShellSidebarEntry.Sms -> stringResource(R.string.shell_empty_select_sms)
            ShellSidebarEntry.Notify -> stringResource(R.string.shell_empty_select_notify)
            else -> stringResource(R.string.shell_empty_select_thread)
        }
        val emptyIcon = when (branchSidebarEntry) {
            ShellSidebarEntry.Sms -> Icons.Outlined.Email
            ShellSidebarEntry.Notify -> Icons.Outlined.Notifications
            else -> Icons.AutoMirrored.Outlined.List
        }
        AnimatedContent(
            targetState = slot,
            contentKey = { it.slotKey },
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                when {
                    targetState.depth > initialState.depth ->
                        (hiSlideInHorizontally(HiMotion.spatialDefault()) { slideOffsetPx } + hiFadeIn(HiMotion.effectsDefault())) togetherWith
                            hiFadeOut(HiMotion.exit(HiMotion.effectsDefault()))
                    targetState.depth < initialState.depth ->
                        hiFadeIn(HiMotion.effectsDefault()) togetherWith
                            (hiSlideOutHorizontally(HiMotion.exit(HiMotion.spatialDefault())) { slideOffsetPx } + hiFadeOut(HiMotion.exit(HiMotion.effectsDefault())))
                    else -> hiFadeIn(HiMotion.effectsDefault()) togetherWith hiFadeOut(HiMotion.exit(HiMotion.effectsDefault()))
                }.using(null)
            },
            label = "MultiPaneRightSlot",
        ) { target ->
            val yieldThreadMovable = target.threadTid != null &&
                target.slotKey != currentSlot.slotKey &&
                target.threadTid == currentSlot.threadTid
            when (target) {
                RightPaneSlot.Empty -> Box(Modifier.fillMaxSize(), Alignment.Center) { HiEmptyState(emptyText, icon = emptyIcon) }
                is RightPaneSlot.Thread -> if (yieldThreadMovable) {
                    Box(Modifier.fillMaxSize())
                } else {
                    detailMovableFor(target.args.tid)(target.args, rootDetailChrome, padding) { hostViewModel.handleBack(paneLayout.layoutMode) }
                }
                is RightPaneSlot.SmsConversation -> currentSmsConversation(target.args, !paneLayout.hasDetailPane, { hostViewModel.handleBack(paneLayout.layoutMode) }, padding)
                RightPaneSlot.Settings -> currentSettingsDetail(padding)
                is RightPaneSlot.MineSubList -> {
                    // 铰链双栏右栏副列表晋升至左栏时，退场槽即时让出 secondaryMovableFor 唯一持有权，避免同帧双占 SaveableStateProvider key（V-E3 F1）
                    if (target == currentSlot) {
                        secondaryMovableFor(target.entry)(target.entry, false, null, padding)
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                }
                is RightPaneSlot.Drilldown -> when (val e = target.entry) {
                    is DetailDrilldownEntry.UserProfile -> currentUserProfile(e, true, hostViewModel::popDetailDrilldown, padding)
                    is DetailDrilldownEntry.SmsConversation -> currentSmsConversation(e.args, true, hostViewModel::popDetailDrilldown, padding)
                    is DetailDrilldownEntry.Thread -> if (yieldThreadMovable) {
                        Box(Modifier.fillMaxSize())
                    } else {
                        detailMovableFor(e.args.tid)(e.args, drilldownDetailChrome, padding, hostViewModel::popDetailDrilldown)
                    }
                }
            }
        }
    }

    // 三栏（≥ 680dp）
    if (paneLayout.isThreePane) {
        val anchorsDp = remember(paneLayout, branchAppState.hasDetailContent) { resolvePaneSplitAnchors(paneLayout, branchAppState.hasDetailContent) }
        val dragRangeDp = remember(paneLayout) { resolveMiddlePaneDragRangeDp(paneLayout) }
        val effectiveSplit = remember(persistedPaneSplit, anchorsDp) { resolveEffectivePaneSplit(persistedPaneSplit, anchorsDp) }
        val targetMiddleDp = remember(paneLayout, branchAppState.hasDetailContent, persistedPaneSplit, persistedMiddleWidthDp) {
            resolveEffectiveMiddlePaneWidthDp(paneLayout, branchAppState.hasDetailContent, persistedPaneSplit, persistedMiddleWidthDp)
        }
        val targetMiddlePx = with(density) { targetMiddleDp.dp.toPx() }
        val minExpandedPx = with(density) { dragRangeDp.first.dp.toPx() }
        val maxExpandedPx = with(density) { dragRangeDp.last.dp.toPx() }
        val dragMinPx = if (branchAppState.hasDetailContent) 0f else minExpandedPx

        val threePaneScope = rememberCoroutineScope()
        val controller = remember(threePaneScope) { PaneDividerController(initialPx = targetMiddlePx, scope = threePaneScope) }
        var localActivePreset by remember { mutableStateOf<PaneSplit?>(if (persistedMiddleWidthDp != null) null else effectiveSplit) }
        var isDividerFocused by remember { mutableStateOf(false) }
        var hadDetailContent by remember { mutableStateOf(branchAppState.hasDetailContent) }
        var lastGeometryKey by remember { mutableStateOf(Triple(paneLayout.contentWidthDp, paneLayout.middlePaneWidthDp, density.density)) }
        var lastPersistedKey by remember { mutableStateOf(persistedPaneSplit to persistedMiddleWidthDp) }

        val geometryKey = Triple(paneLayout.contentWidthDp, paneLayout.middlePaneWidthDp, density.density)
        val persistedKey = persistedPaneSplit to persistedMiddleWidthDp
        val forceExpand = !branchAppState.hasDetailContent && (controller.widthPx < minExpandedPx - 0.5f || localActivePreset == PaneSplit.COLLAPSED)
        val shouldSnap = forceExpand ||
            (lastGeometryKey != geometryKey && !controller.isGestureDragging) ||
            (lastPersistedKey != persistedKey && !controller.isGestureDragging && !controller.isAnimating)
        val displayedPreset = if (shouldSnap) {
            if (persistedMiddleWidthDp != null) null else effectiveSplit
        } else {
            localActivePreset
        }
        SideEffect {
            lastGeometryKey = geometryKey
            lastPersistedKey = persistedKey
            if (shouldSnap) {
                localActivePreset = displayedPreset
                controller.snapTo(targetMiddlePx)
            }
        }
        // R-E3 S2：空右栏回退 DEFAULT 后若打开帖子，将持久化档位对齐至当前可见 DEFAULT，防止后续旋转意外收起列表
        LaunchedEffect(isActiveDestination, branchAppState.hasDetailContent) {
            val enteredDetail = !hadDetailContent && branchAppState.hasDetailContent
            hadDetailContent = branchAppState.hasDetailContent
            if (isActiveDestination && enteredDetail && persistedMiddleWidthDp == null && persistedPaneSplit == PaneSplit.COLLAPSED && localActivePreset == PaneSplit.DEFAULT) {
                latestOnSplitChange(PaneSplit.DEFAULT)
            }
        }

        val rawMiddlePx = if (shouldSnap) targetMiddlePx else controller.widthPx
        val currentMiddlePx = if (branchAppState.isFullScreenReading) 0f else rawMiddlePx.coerceIn(dragMinPx, maxExpandedPx)
        val currentMiddleDp = with(density) { currentMiddlePx.toDp() }
        if (isActiveDestination) SideEffect { onMiddlePaneWidthChanged(currentMiddleDp) }

        val rightSlot: RightPaneSlot = when {
            branchAppState.detailDrilldownStack.isNotEmpty() -> RightPaneSlot.Drilldown(branchAppState.detailDrilldownStack.last(), branchAppState.detailDrilldownStack.size)
            branchAppState.selectedThread != null -> RightPaneSlot.Thread(branchAppState.selectedThread)
            branchAppState.selectedSmsConversation != null -> RightPaneSlot.SmsConversation(branchAppState.selectedSmsConversation)
            branchSidebarEntry == ShellSidebarEntry.Settings -> RightPaneSlot.Settings
            else -> RightPaneSlot.Empty
        }

        val contentPx = with(density) { paneLayout.contentWidthDp.dp.toPx() }
        val latestMiddlePx by rememberUpdatedState(currentMiddlePx)
        val latestContentPx by rememberUpdatedState(contentPx)
        val latestReducedMotion by rememberUpdatedState(reducedMotion)
        val latestHasDetail by rememberUpdatedState(branchAppState.hasDetailContent)
        val latestDragRangeDp by rememberUpdatedState(dragRangeDp)

        Box(
            modifier = modifier
                .fillMaxSize()
                .paneDividerDrag(
                    controller = controller,
                    enabled = isActiveDestination && !branchAppState.isFullScreenReading && anchorsDp.isNotEmpty(),
                    getReducedMotion = { latestReducedMotion },
                    getHasDetailContent = { latestHasDetail },
                    getDragRangeDp = { latestDragRangeDp },
                    getDividerX = { latestMiddlePx },
                    getContentWidthPx = { latestContentPx },
                    getOnPersistSplit = { val commit = latestOnSplitChange; { s -> localActivePreset = s; commit(s) } },
                    getOnPersistWidth = { val commit = latestOnMiddleWidthChange; { w -> localActivePreset = null; commit(w) } },
                ),
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (!branchAppState.isFullScreenReading && currentMiddlePx > 0.5f) {
                    Box(Modifier.width(currentMiddleDp).fillMaxHeight().semantics { isTraversalGroup = true; paneTitle = listPaneTitle }) {
                        if (destination == ShellDestination.Forum) {
                            forumMovable(branchAppState.activeForumSource, forumChromeSpec, contentPadding)
                        } else {
                            secondaryMovableFor(branchSidebarEntry)(branchSidebarEntry, false, null, contentPadding)
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight().semantics { isTraversalGroup = true; paneTitle = detailPaneTitle }) {
                    if (isActiveDestination) {
                        CompositionLocalProvider(LocalHiGlassSuspended provides (LocalHiGlassSuspended.current || rightPaneOverlay != null)) {
                            RenderRightSlot(rightSlot, detailPanePadding)
                        }
                        rightPaneOverlay?.invoke()
                    }
                }
            }
            if (!branchAppState.isFullScreenReading) {
                val handleW = with(density) { PANE_DIVIDER_HIT_WIDTH.toPx() }
                val handleOffsetPx = (currentMiddlePx - handleW / 2f).coerceIn(0f, (contentPx - handleW).coerceAtLeast(0f)).roundToInt()
                val lineOffsetPx = (currentMiddlePx - handleOffsetPx).coerceIn(0f, (handleW - 1f).coerceAtLeast(0f)).roundToInt()
                PaneDividerLine(
                    active = controller.isGestureDragging || isDividerFocused,
                    modifier = Modifier.align(Alignment.CenterStart).offset { IntOffset(currentMiddlePx.roundToInt(), 0) },
                )
                PaneDividerHandle(
                    anchorsDp = anchorsDp,
                    currentWidthDp = currentMiddleDp.value,
                    activePresetSplit = displayedPreset,
                    isDragged = controller.isGestureDragging,
                    visualLineOffsetPx = lineOffsetPx,
                    onFocusedChanged = { isDividerFocused = it },
                    onSelectSplit = { target ->
                        val targetDp = anchorsDp[target] ?: return@PaneDividerHandle
                        val commit = latestOnSplitChange
                        controller.animateTo(with(density) { targetDp.dp.toPx() }, reducedMotion) {
                            localActivePreset = target
                            commit(target)
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterStart).offset { IntOffset(handleOffsetPx, 0) },
                )
            }
        }
        return
    }

    // 物理铰链双栏（isSeparating == true && leftW ≥ 280dp && rightW ≥ 360dp）
    if (paneLayout.layoutMode == ShellPaneLayoutMode.HingeTwoPane) {
        val roles = resolveHingeTwoPaneRoles(branchAppState)
        val hingeGapDp = paneLayout.hingeBoundsDp?.let { (it.right - it.left).coerceAtLeast(0f).dp } ?: 0.dp
        if (isActiveDestination) SideEffect { onMiddlePaneWidthChanged(if (branchAppState.isFullScreenReading) 0.dp else paneLayout.middlePaneWidthDp.dp) }

        val rightSlot: RightPaneSlot = when (roles.right) {
            HingeRightPaneRole.DetailDrilldown -> RightPaneSlot.Drilldown(branchAppState.detailDrilldownStack.last(), branchAppState.detailDrilldownStack.size)
            HingeRightPaneRole.ThreadDetail -> branchAppState.selectedThread?.let(RightPaneSlot::Thread) ?: RightPaneSlot.Empty
            HingeRightPaneRole.SmsConversation -> branchAppState.selectedSmsConversation?.let(RightPaneSlot::SmsConversation) ?: RightPaneSlot.Empty
            HingeRightPaneRole.MineSubList -> roles.mineSubEntry?.let(RightPaneSlot::MineSubList) ?: RightPaneSlot.Empty
            HingeRightPaneRole.SettingsDetail -> RightPaneSlot.Settings
            HingeRightPaneRole.EmptyPlaceholder -> RightPaneSlot.Empty
        }

        Box(modifier = modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (!branchAppState.isFullScreenReading) {
                    val nonForumGlass = if (roles.left == HingeLeftPaneRole.Forum) Modifier else listGlassModifier
                    Box(
                        modifier = Modifier
                            .width(paneLayout.middlePaneWidthDp.dp)
                            .fillMaxHeight()
                            .then(nonForumGlass)
                            .semantics { isTraversalGroup = true; paneTitle = listPaneTitle },
                    ) {
                        when (roles.left) {
                            HingeLeftPaneRole.Forum -> forumMovable(branchAppState.activeForumSource, forumChromeSpec, contentPadding)
                            HingeLeftPaneRole.Messages -> secondaryMovableFor(branchAppState.activeMessageEntry)(branchAppState.activeMessageEntry, false, null, contentPadding)
                            HingeLeftPaneRole.Search -> secondaryMovableFor(ShellSidebarEntry.Search)(ShellSidebarEntry.Search, false, null, contentPadding)
                            HingeLeftPaneRole.MineMenu -> currentMineMenu(contentPadding)
                            HingeLeftPaneRole.PromotedMineSubList -> {
                                val promoted = roles.mineSubEntry ?: branchSidebarEntry
                                secondaryMovableFor(promoted)(promoted, true, { hostViewModel.returnToMineMenu(true) }, contentPadding)
                            }
                            HingeLeftPaneRole.SettingsGroups -> secondaryMovableFor(ShellSidebarEntry.Settings)(
                                ShellSidebarEntry.Settings, true, { hostViewModel.returnToMineMenu(false) }, contentPadding,
                            )
                        }
                    }
                    if (hingeGapDp > 0.dp) Spacer(Modifier.width(hingeGapDp).fillMaxHeight())
                }
                Box(Modifier.weight(1f).fillMaxHeight().semantics { isTraversalGroup = true; paneTitle = detailPaneTitle }) {
                    if (isActiveDestination) RenderRightSlot(rightSlot, detailPanePadding)
                }
            }
            if (!branchAppState.isFullScreenReading && hingeGapDp == 0.dp) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset(with(density) { paneLayout.middlePaneWidthDp.dp.roundToPx() }, 0) }
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        return
    }

    // 单栏（< 600dp、矮屏、铰链退单栏）与 2 栏图标轨单栏（600–679dp）
    if (isActiveDestination) SideEffect { onMiddlePaneWidthChanged(paneLayout.middlePaneWidthDp.dp) }
    val currentSlotKey = singlePaneSlotKey(branchAppState, destination, branchSidebarEntry, paneLayout.isSidebar)
    val currentSlotDepth = singlePaneSlotDepth(branchAppState, destination, branchSidebarEntry, paneLayout.isSidebar)
    val backPhase = singlePaneBackController.phase
    val backSnap = singlePaneBackController.snapshot
    val controllerHasValidSnap = backPhase != SinglePaneBackPhase.Idle &&
        backSnap != null && backSnap.layoutMode == paneLayout.layoutMode &&
        backSnap.anchorSlotKey == currentSlotKey && backSnap.companionSlotKey != currentSlotKey
    val prevTrackedState = singlePaneSlotTracker.state
    val sameVisibleThread = branchAppState.visibleThread?.tid != null &&
        branchAppState.visibleThread?.tid == prevTrackedState?.visibleThread?.tid
    val pendingTransition = if (isActiveDestination && !reducedMotion && singlePaneSlotTracker.active &&
        singlePaneSlotTracker.layoutMode == paneLayout.layoutMode &&
        singlePaneSlotTracker.slotKey != currentSlotKey && prevTrackedState != null &&
        !sameVisibleThread &&
        !(backPhase == SinglePaneBackPhase.Committing && controllerHasValidSnap)
    ) {
        val prevKey = singlePaneSlotTracker.slotKey; val prevDepth = singlePaneSlotTracker.depth
        val forwardFromDrilldown = prevTrackedState.detailDrilldownStack.isNotEmpty() &&
            branchAppState.selectedThread != null && branchAppState.selectedThread.tid != prevTrackedState.selectedThread?.tid
        val cappedDrilldownPush = currentSlotDepth == prevDepth &&
            isCappedDrilldownForwardPush(prevTrackedState, branchAppState)
        when {
            currentSlotDepth > prevDepth || forwardFromDrilldown || cappedDrilldownPush -> PendingSinglePaneTransition(
                SinglePaneBackPhase.Entering, SinglePaneBackSnapshot(currentSlotKey, prevKey, prevTrackedState, paneLayout.layoutMode),
                singlePaneBackController.interruptibleProgressFor(prevKey, currentSlotKey, paneLayout.layoutMode, setOf(SinglePaneBackPhase.Committing), 1f),
            )
            // 单次多级返回（图标轨单栏点当前版块 2→0）仍要退场动画；只有「跟手已松手待落位、深度还一次跨多级」
            // （落位前连按）才硬落位：中间页的状态组合从没拿到过，画它只会把更早的页面拉回屏内
            currentSlotDepth < prevDepth &&
                !(singlePaneBackController.pendingCommitVelocity != null && prevDepth - currentSlotDepth > 1) -> PendingSinglePaneTransition(
                SinglePaneBackPhase.Committing, SinglePaneBackSnapshot(currentSlotKey, prevKey, prevTrackedState, paneLayout.layoutMode),
                singlePaneBackController.interruptibleBackProgressMatchingUnderlay(prevKey, currentSlotKey, branchAppState, paneLayout.layoutMode, setOf(SinglePaneBackPhase.Entering, SinglePaneBackPhase.Scrubbing, SinglePaneBackPhase.Cancelling)),
            )
            else -> null
        }
    } else null

    val effectivePhase = pendingTransition?.phase ?: if (controllerHasValidSnap) backPhase else SinglePaneBackPhase.Idle
    val effectiveSnap = pendingTransition?.snapshot ?: if (controllerHasValidSnap) backSnap else null
    val isTransitioning = effectiveSnap != null
    SideEffect {
        when (pendingTransition?.phase) {
            SinglePaneBackPhase.Entering -> singlePaneBackController.startEnter(pendingTransition.snapshot.anchorSlotKey, pendingTransition.snapshot.companionSlotKey, pendingTransition.snapshot.companionState, paneLayout.layoutMode, pendingTransition.startProgress)
            // U35：退场从跟手进度续接，并取用控制器里保存的松手速度（取用即清）
            SinglePaneBackPhase.Committing -> singlePaneBackController.commitExit(
                pendingTransition.snapshot.companionSlotKey, pendingTransition.snapshot.companionState,
                pendingTransition.snapshot.anchorSlotKey, paneLayout.layoutMode, pendingTransition.startProgress,
                singlePaneBackController.consumeCommitVelocity(),
            )
            else -> if (backPhase != SinglePaneBackPhase.Idle && !controllerHasValidSnap) singlePaneBackController.resetImmediate()
        }
        if (isActiveDestination) singlePaneSlotTracker.update(paneLayout.layoutMode, currentSlotKey, currentSlotDepth, branchAppState) else singlePaneSlotTracker.clear()
        // U35：提交后组合原地不动、实时状态又回到这一页（如提交间隙重开同帖）时，这次提交已无退场可续接，立即收掉
        if (singlePaneBackController.pendingCommitVelocity != null &&
            singlePaneSlotKey(hostViewModel.state.value, destination, branchSidebarEntry, paneLayout.isSidebar) == currentSlotKey
        ) singlePaneBackController.resetImmediate()
    }

    var singlePaneRootLeftPx by remember { mutableFloatStateOf(0f) }
    val backDispatcher by rememberUpdatedState(LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher)
    val latestBackController by rememberUpdatedState(singlePaneBackController)
    val systemGestureLeftPx by rememberUpdatedState(WindowInsets.systemGestures.getLeft(density, LocalLayoutDirection.current).toFloat())
    val singleSwipeEnabled = isActiveDestination && isSinglePaneSwipeBackEnabled(paneLayout.layoutMode, backAction, swipeBackEnabled, hasSwipeBackOverlay)
    val realBackOwner = LocalOnBackPressedDispatcherOwner.current
    val realNavOwner = LocalNavigationEventDispatcherOwner.current
    val inertBackOwner = rememberInertBackDispatcherOwner()
    val bgColor = MaterialTheme.colorScheme.background; val scrimColor = MaterialTheme.colorScheme.scrim

    @Composable
    fun RenderSingleSlotContent(
        slotState: NextAppState,
        applyRootGlass: Boolean,
        onBackAction: () -> Unit,
        onDrilldownBack: () -> Unit,
        onMineSubBack: () -> Unit,
    ) {
        val slotSidebar = slotState.selectedSidebarEntry.takeIf { it.toShellDestination() == destination } ?: branchSidebarEntry
        val slotIsRoot = slotState.detailDrilldownStack.isEmpty() &&
            slotState.selectedThread == null &&
            slotState.selectedSmsConversation == null &&
            !(slotSidebar == ShellSidebarEntry.Settings && slotState.isSettingsDetailOpen) &&
            !(destination == ShellDestination.Mine && slotState.activeMineSubPage != null)
        // U35：根玻璃只挂在可交互层上（无论是否正在过渡），与这页静止时的挂载完全一致；二级页补非消费型 hit-test 拦截防止进入期顶页触摸穿透到底层 touchGuard
        val rootGlass = if (applyRootGlass && slotIsRoot && destination != ShellDestination.Forum) listGlassModifier else Modifier
        val hitTestBlocker = if (slotIsRoot) Modifier else Modifier.pointerInput(Unit) {}
        CompositionLocalProvider(LocalRootSidebarMenuSpec provides if (slotIsRoot) rootSidebarMenu else null) {
            Box(Modifier.fillMaxSize().then(rootGlass).then(hitTestBlocker)) {
                when {
                    slotState.detailDrilldownStack.isNotEmpty() -> when (val e = slotState.detailDrilldownStack.last()) {
                        is DetailDrilldownEntry.UserProfile -> currentUserProfile(e, true, onDrilldownBack, detailPanePadding)
                        is DetailDrilldownEntry.SmsConversation -> currentSmsConversation(e.args, true, onDrilldownBack, detailPanePadding)
                        is DetailDrilldownEntry.Thread -> detailMovableFor(e.args.tid)(e.args, drilldownDetailChrome, detailPanePadding, onDrilldownBack)
                    }
                    slotState.selectedThread != null -> detailMovableFor(slotState.selectedThread.tid)(slotState.selectedThread, rootDetailChrome, detailPanePadding, onBackAction)
                    slotState.selectedSmsConversation != null -> currentSmsConversation(slotState.selectedSmsConversation, true, onBackAction, detailPanePadding)
                    slotSidebar == ShellSidebarEntry.Settings && slotState.isSettingsDetailOpen -> currentSettingsDetail(detailPanePadding)
                    destination == ShellDestination.Forum -> forumMovable(slotState.activeForumSource, forumChromeSpec, contentPadding)
                    destination == ShellDestination.Messages -> secondaryMovableFor(slotState.activeMessageEntry)(slotState.activeMessageEntry, false, null, contentPadding)
                    destination == ShellDestination.Search -> secondaryMovableFor(ShellSidebarEntry.Search)(ShellSidebarEntry.Search, false, null, contentPadding)
                    paneLayout.isSidebar -> secondaryMovableFor(slotSidebar)(slotSidebar, false, null, contentPadding)
                    slotState.activeMineSubPage != null -> secondaryMovableFor(slotState.activeMineSubPage)(slotState.activeMineSubPage, true, onMineSubBack, contentPadding)
                    else -> saveableStateHolder.SaveableStateProvider("single:mine_menu") { currentMineMenu(contentPadding) }
                }
            }
        }
    }

    val activeLayers = when {
        effectiveSnap != null && effectivePhase == SinglePaneBackPhase.Committing -> listOf(
            SinglePaneLayer(effectiveSnap.anchorSlotKey, branchAppState, isInteractive = true, isTopCard = false),
            SinglePaneLayer(effectiveSnap.companionSlotKey, effectiveSnap.companionState, isInteractive = false, isTopCard = true),
        )
        effectiveSnap != null -> listOf(
            SinglePaneLayer(effectiveSnap.companionSlotKey, effectiveSnap.companionState, isInteractive = false, isTopCard = false),
            SinglePaneLayer(currentSlotKey, branchAppState, isInteractive = true, isTopCard = true),
        )
        else -> listOf(SinglePaneLayer(currentSlotKey, branchAppState, isInteractive = true, isTopCard = false))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onGloballyPositioned { singlePaneRootLeftPx = it.positionInRoot().x }
            .singlePaneSwipeBack(
                enabled = singleSwipeEnabled,
                getDispatcher = { backDispatcher },
                getRootOffsetXPx = { singlePaneRootLeftPx },
                getSystemGestureLeftPx = { systemGestureLeftPx },
                onSwipeStart = { latestBackController.clearSwipeVelocity() },
                onSwipeRelease = { latestBackController.onInteriorSwipeReleased(it) },
                onSwipeEnd = { latestBackController.clearSwipeVelocity() },
            ),
    ) {
        for (layer in activeLayers) {
            key(layer.slotKey) {
                val latestLayerInteractive by rememberUpdatedState(layer.isInteractive)
                val handleSingleBack = remember(hostViewModel, paneLayout.layoutMode) { { if (latestLayerInteractive) { hostViewModel.handleBack(paneLayout.layoutMode) } } }
                val handleDrilldownBack = remember(hostViewModel, singlePaneBackController) {
                    {
                        if (latestLayerInteractive && hostViewModel.state.value.detailDrilldownStack.isNotEmpty()) {
                            hostViewModel.popDetailDrilldown()
                            if (singlePaneBackController.phase == SinglePaneBackPhase.Entering) singlePaneBackController.onCommitReleased(0f)
                        }
                    }
                }
                val handleMineSubBack = remember(hostViewModel) { { if (latestLayerInteractive) hostViewModel.returnToMineMenu(false) } }
                Box(
                    modifier = Modifier.singlePaneTransitionLayer(
                        isTopCard = layer.isTopCard,
                        isInteractive = layer.isInteractive,
                        bgColor = bgColor,
                        scrimColor = scrimColor,
                        // 静止时固定为恒等取值（位移 0、暗层 0、无投影），修饰符节点不增删
                        progressProvider = { if (isTransitioning) singlePaneBackController.progress else 1f },
                    ),
                ) {
                    CompositionLocalProvider(
                        // U35：过渡期间只挂起不可交互层（退场顶页、跟手底层预览），可交互层保持与该页静止时一致的实时玻璃
                        LocalHiGlassSuspended provides (LocalHiGlassSuspended.current || (isTransitioning && !layer.isInteractive)),
                        LocalOnBackPressedDispatcherOwner provides (if (layer.isInteractive && realBackOwner != null) realBackOwner else inertBackOwner),
                        LocalNavigationEventDispatcherOwner provides (if (layer.isInteractive && realNavOwner != null) realNavOwner else inertBackOwner),
                    ) { RenderSingleSlotContent(layer.state, layer.isInteractive, handleSingleBack, handleDrilldownBack, handleMineSubBack) }
                }
            }
        }
    }
}

internal fun forumSaveableKey(source: ForumListSource): String =
    if (source is ForumListSource.Forum) "forum:${source.fid}" else "forum:today_new"

internal fun detailSaveableKey(tid: String): String = "detail:$tid"

internal fun sidebarSaveableKey(entry: ShellSidebarEntry): String = when (entry) {
    is ShellSidebarEntry.Forum -> "sidebar:forum_${entry.fid}"
    else -> "sidebar:${entry::class.simpleName}"
}

@Composable
internal fun rememberThreadViewModelProviderFactory(): ViewModelProvider.Factory {
    val context = LocalContext.current
    val parentOwner = LocalViewModelStoreOwner.current
    val delegateFactory = remember(parentOwner) {
        (parentOwner as? HasDefaultViewModelProviderFactory)?.defaultViewModelProviderFactory ?: ViewModelProvider.NewInstanceFactory()
    }
    return remember(context, delegateFactory) {
        context.findHiltComponentActivity()?.let { HiltViewModelFactory(it, delegateFactory) } ?: delegateFactory
    }
}

internal tailrec fun Context.findHiltComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> if (this is GeneratedComponentManagerHolder) this else null
    is ContextWrapper -> baseContext.findHiltComponentActivity()
    else -> null
}
