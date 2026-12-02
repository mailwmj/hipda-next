package net.jejer.hipda.feature.forum

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import net.jejer.hipda.R
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeState
import net.jejer.hipda.feature.common.*
import net.jejer.hipda.ui.challenge.ChallengeStatusView
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.hiGlassSource
import net.jejer.hipda.ui.designsystem.glass.rememberHiGlassState
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope
import net.jejer.hipda.ui.designsystem.state.*
import net.jejer.hipda.ui.designsystem.topbar.rememberHiScrollToTopAction
import net.jejer.hipda.ui.shell.ForumMetadataRegistry
import net.jejer.hipda.ui.shell.ShellContentScope

private const val FORUM_PREFETCH_THRESHOLD: Int = 4

private data class ForumPrefetchTick(
    val state: ForumUiState,
    val pos: Pair<Int, Int>,
    val lastVisible: Int?,
    val canScrollForward: Boolean,
)

private fun isScrolledPast(pos: Pair<Int, Int>, anchor: Pair<Int, Int>): Boolean =
    pos.first > anchor.first || (pos.first == anchor.first && pos.second > anchor.second)

/** 完整论坛/今日新帖列表面板（保持 `E0` 锁定顶层签名，透明顶栏与 `LazyColumn` 严格兄弟拓扑）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForumPane(
    source: ForumListSource,
    chromeSpec: ForumChromeSpec,
    selectedTid: String?,
    onSelectSource: (ForumListSource) -> Unit,
    onOpenThread: (ThreadNavArgs) -> Unit,
    onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    shellContentScope: ShellContentScope? = null,
    onNewThreadClick: () -> Unit = {},
    onManageForumsClick: () -> Unit = {},
    viewModel: ForumViewModel = viewModel(),
    topBarScrollState: ForumTopBarScrollState = rememberForumTopBarScrollState(collapsible = chromeSpec.showForumTabs),
    reselectCommands: Flow<ForumReselectCommand> = emptyFlow(),
) {
    LaunchedEffect(source) { viewModel.bindSource(source) }
    val uiState = viewModel.uiState.collectAsStateWithLifecycle().value
    val sourceMatched = uiState.source == source
    val headerTitle = when (source) {
        ForumListSource.TodayNew -> stringResource(R.string.shell_sidebar_today_new)
        is ForumListSource.Forum -> ForumMetadataRegistry.resolve(source.fid).fullName
    }

    val snackbarController = LocalPaneSnackbarController.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel, snackbarController, resources) {
        viewModel.refreshErrors.collect { err ->
            val onAction = err.action?.let { act ->
                { when (act) { UiErrorAction.Retry -> viewModel.retry(AccessPriority.UserBlocking); UiErrorAction.Login -> onOpenLogin(); UiErrorAction.Reverify -> viewModel.retry(AccessPriority.UserExplicit) } }
            }
            snackbarController.show(resources.getString(err.messageRes), PaneSnackbarTarget.ContentArea, err.action?.let { resources.getString(it.labelRes) }, onAction)
        }
    }

    // U19：切版块保持顶栏上行收起/展开状态；收起态下若目标版块位于顶部附近，首帧布局前对齐至 (0, collapsePx) 避免标签行下方露空条
    val canAlignList = sourceMatched && uiState.items.isNotEmpty()
    val pendingCollapseAlign = remember(source, listState, topBarScrollState) { booleanArrayOf(true) }
    SideEffect {
        if (canAlignList && pendingCollapseAlign[0]) {
            pendingCollapseAlign[0] = false
            val collapsePx = Snapshot.withoutReadObservation { topBarScrollState.collapseOffsetPx }.roundToInt()
            if (collapsePx > 0) {
                val idx = Snapshot.withoutReadObservation { listState.firstVisibleItemIndex }
                val off = Snapshot.withoutReadObservation { listState.firstVisibleItemScrollOffset }
                if (idx == 0 && off < collapsePx) listState.requestScrollToItem(0, collapsePx)
            }
        }
    }

    val topBarGlassState = if (!chromeSpec.useGlassTopBar) null
        else shellContentScope?.shellGlassState ?: chromeSpec.externalGlassState ?: rememberHiGlassState()

    val topBarExpandedHeight = forumTopBarExpandedHeight(chromeSpec.showForumTabs)
    val layoutDir = LocalLayoutDirection.current
    val listContentPadding = remember(contentPadding, topBarExpandedHeight, layoutDir) {
        PaddingValues(contentPadding.calculateStartPadding(layoutDir), topBarExpandedHeight + contentPadding.calculateTopPadding(), contentPadding.calculateEndPadding(layoutDir), contentPadding.calculateBottomPadding())
    }
    var isListScrolled by remember(listState) {
        mutableStateOf(Snapshot.withoutReadObservation { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 })
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 }
            .distinctUntilChanged()
            .collect { isListScrolled = it }
    }
    val coroutineScope = rememberCoroutineScope()
    val scrollToTop = rememberHiScrollToTopAction(listState) { topBarScrollState.expand() }
    val latestScrollToTop by rememberUpdatedState(scrollToTop)
    LaunchedEffect(reselectCommands, viewModel) {
        reselectCommands.collect { command ->
            latestScrollToTop()
            if (command == ForumReselectCommand.ScrollToTopAndRefresh) {
                val live = viewModel.uiState.value
                if (!live.isRefreshing && !live.isLoading) viewModel.refresh()
            }
        }
    }
    val latestSelectedTypeId by rememberUpdatedState(uiState.selectedTypeId)
    val onSelectTypeId = remember(viewModel, listState, topBarScrollState, coroutineScope) {
        { typeId: String? ->
            val normalized = typeId?.trim()?.takeIf { it.isNotEmpty() }
            if (normalized != latestSelectedTypeId) {
                viewModel.selectTypeId(normalized)
                topBarScrollState.expand()
                coroutineScope.launch { listState.scrollToItem(0) }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().nestedScroll(topBarScrollState.nestedScrollConnection)) {
        val rowAvailableWidth = (maxWidth - contentPadding.calculateStartPadding(layoutDir) - contentPadding.calculateEndPadding(layoutDir)).coerceAtLeast(0.dp)
        val compactRow = rowAvailableWidth < FORUM_COMPACT_ROW_WIDTH_THRESHOLD
        val widthPx = constraints.maxWidth.toFloat()
        val defaultTopBarHeightPx = with(LocalDensity.current) { topBarExpandedHeight.toPx() }
        val topBarHeightRef = remember { floatArrayOf(0f) }
        val motionScope = rememberHiMotionCoroutineScope()
        val latestReducedMotion by rememberUpdatedState(HiTheme.isReducedMotion)
        val latestOnSelectSource by rememberUpdatedState(onSelectSource)
        val latestWidthPx by rememberUpdatedState(widthPx)
        val latestFollowed by rememberUpdatedState(uiState.followedForums)
        val authGen = viewModel.authGeneration.collectAsStateWithLifecycle().value
        val swipeState = remember(source, viewModel, motionScope, authGen) {
            val enterSign = viewModel.consumeSwipeHandoff(source).takeIf { chromeSpec.showForumTabs }
            val initPx = if (enterSign != null && widthPx > 0f && !latestReducedMotion) enterSign * widthPx else 0f
            ForumSwipeState(initPx, motionScope, { latestReducedMotion }) { viewModel.authGeneration.value == authGen }
        }
        LaunchedEffect(swipeState) { swipeState.startPendingEnterIfNeeded() }
        LaunchedEffect(chromeSpec.showForumTabs, swipeState) { if (!chromeSpec.showForumTabs) { viewModel.clearSwipeHandoff(); swipeState.resetImmediate() } }
        DisposableEffect(swipeState) { onDispose { swipeState.resetImmediate() } }
        val onTopBarSelectSource = remember(viewModel, swipeState) {
            { target: ForumListSource -> viewModel.clearSwipeHandoff(); swipeState.resetImmediate(); latestOnSelectSource(target) }
        }
        val swipeContainerModifier = if (chromeSpec.showForumTabs) {
            Modifier.fillMaxSize().clipToBounds().forumHorizontalSwipe(
                swipeState = swipeState,
                getWidthPx = { latestWidthPx },
                getTopBarBottomPx = { ((topBarHeightRef[0].takeIf { it > 0f } ?: defaultTopBarHeightPx) - topBarScrollState.collapseOffsetPx).coerceAtLeast(0f) },
                getNeighbor = { step -> adjacentForumSource(source, latestFollowed, step) },
                onCommitSwitch = { neighbor, enterSign ->
                    if (enterSign != 0f) viewModel.armSwipeHandoff(neighbor, enterSign) else viewModel.clearSwipeHandoff()
                    viewModel.bindSource(neighbor)
                    latestOnSelectSource(neighbor)
                },
            ).graphicsLayer { translationX = swipeState.offsetPx }
        } else Modifier.fillMaxSize()

        val showChallenge = sourceMatched && uiState.items.isEmpty() && (uiState.challengeState !is ChallengeState.Idle || uiState.challengeFailure != null)

        Box(modifier = swipeContainerModifier) {
            when {
                !sourceMatched -> Box(Modifier.fillMaxSize())
                showChallenge -> Box(Modifier.fillMaxSize().padding(listContentPadding), Alignment.Center) {
                    ChallengeStatusView(uiState.challengeState, viewModel::retry, failure = uiState.challengeFailure, errorDetails = uiState.error?.details)
                }
                uiState.isLoading && uiState.items.isEmpty() -> ForumListSkeleton(listContentPadding)
                uiState.error != null && uiState.items.isEmpty() -> Box(Modifier.fillMaxSize().padding(listContentPadding), Alignment.Center) {
                    uiState.error.let { err -> HiErrorState(stringResource(err.messageRes), details = err.displayDetails, action = err.toStateAction(viewModel::retry, onOpenLogin)) }
                }
                !uiState.isLoading && uiState.items.isEmpty() -> Box(Modifier.fillMaxSize().padding(listContentPadding), Alignment.Center) {
                    HiEmptyState(
                        message = stringResource(R.string.common_empty_threads),
                        action = HiStateAction(stringResource(R.string.common_action_refresh)) { viewModel.refresh() },
                        icon = Icons.AutoMirrored.Outlined.List,
                    )
                }
                else -> {
                    val pullState = rememberPullToRefreshState()
                    val glassSourceModifier = if (shellContentScope?.shellGlassState != null) {
                        with(shellContentScope) { Modifier.shellGlassSource() }
                    } else {
                        (chromeSpec.externalGlassState ?: topBarGlassState)?.let(Modifier::hiGlassSource) ?: Modifier
                    }
                    val latestUiState by rememberUpdatedState(uiState)
                    LaunchedEffect(listState, uiState.source, topBarScrollState) {
                        var pausedAnchor: Pair<Int, Int>? = null
                        var lastTriggeredCount: Int? = null
                        snapshotFlow {
                            ForumPrefetchTick(
                                state = latestUiState,
                                pos = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset,
                                lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index,
                                canScrollForward = listState.canScrollForward,
                            )
                        }.collect { (s, pos, lastVisible, canScrollForward) ->
                            if (!s.autoLoadMorePaused) {
                                pausedAnchor = null
                            } else {
                                val prev = pausedAnchor
                                if (prev == null || isScrolledPast(prev, pos)) pausedAnchor = pos
                            }
                            if (!s.hasMore || s.isLoading || s.isRefreshing || s.error != null) {
                                lastTriggeredCount = null
                                return@collect
                            }
                            if (s.isLoadingMore) return@collect
                            val atInitialTop = pos.first == 0 && pos.second <= topBarScrollState.maxCollapseOffsetPx.roundToInt()
                            if (s.autoLoadMorePaused) {
                                val anchor = pausedAnchor ?: return@collect
                                if (atInitialTop || !isScrolledPast(pos, anchor)) return@collect
                            } else if (canScrollForward && atInitialTop) {
                                return@collect
                            }
                            val nearBottom = lastVisible != null && lastVisible >= s.items.size - FORUM_PREFETCH_THRESHOLD + 1
                            if (!nearBottom) {
                                lastTriggeredCount = null
                                return@collect
                            }
                            if (lastTriggeredCount != s.items.size) {
                                lastTriggeredCount = s.items.size
                                pausedAnchor = pos
                                viewModel.loadMore()
                            }
                        }
                    }

                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshing,
                        onRefresh = { viewModel.refresh() },
                        state = pullState,
                        modifier = Modifier.fillMaxSize(),
                        indicator = { PullToRefreshDefaults.Indicator(pullState, uiState.isRefreshing, Modifier.align(Alignment.TopCenter).padding(top = topBarExpandedHeight)) },
                    ) {
                        val themeState = HiTheme.state
                        val showDividers = !themeState.threadListZebra
                        val dividerStartIndent = resolveThreadRowDividerStartIndent(themeState.threadListLayout, rowAvailableWidth, allowAvatarLayout = true)
                        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().then(glassSourceModifier), contentPadding = listContentPadding) {
                            itemsIndexed(items = uiState.items, key = { _, item -> item.tid }) { index, item ->
                                Column(Modifier.animateItem(HiMotion.effectsDefault(), HiMotion.spatialDefault(), HiMotion.exit(HiMotion.effectsDefault()))) {
                                    val fid = (uiState.source as? ForumListSource.Forum)?.fid ?: 0
                                    val navArgs = ThreadNavArgs(item.tid, item.summary.title, fid, if (fid > 0) headerTitle else item.summary.typeName, item.summary.author)
                                    val isSelected = item.tid == selectedTid
                                    ThreadListRow(
                                        item = item,
                                        rowIndex = index,
                                        selected = isSelected,
                                        compactLayout = compactRow,
                                        referenceDate = uiState.referenceDate,
                                        availableWidth = rowAvailableWidth,
                                        onClick = { onOpenThread(navArgs) },
                                        onLongClick = { onOpenThread(navArgs.copy(openLastPage = true)) },
                                    )
                                    if (showDividers) {
                                        val nextIsSelected = selectedTid != null && uiState.items.getOrNull(index + 1)?.tid == selectedTid
                                        if (!isSelected && !nextIsSelected) {
                                            HorizontalDivider(Modifier.padding(start = dividerStartIndent), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), thickness = 0.5.dp)
                                        } else {
                                            Spacer(Modifier.height(0.5.dp))
                                        }
                                    }
                                }
                            }
                            item(key = "forum_footer") {
                                when {
                                    uiState.isLoadingMore -> HiListFooter(HiFooterState.Loading)
                                    uiState.error != null -> HiListFooter(HiFooterState.Failed { viewModel.loadMore() })
                                    uiState.autoLoadMorePaused && uiState.hasMore -> Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
                                        TextButton(
                                            onClick = { viewModel.loadMore() },
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                                        ) {
                                            Text(stringResource(R.string.common_action_load_more))
                                        }
                                    }
                                    !uiState.hasMore -> HiListFooter(HiFooterState.End)
                                }
                            }
                        }
                    }
                }
            }
        }

        NewThreadsPill(
            count = if (sourceMatched) uiState.newThreadsCount else 0,
            onClick = {
                viewModel.dismissNewThreadsPill()
                scrollToTop()
            },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = topBarExpandedHeight + 8.dp)
                .graphicsLayer { translationY = -topBarScrollState.collapseOffsetPx },
        )

        ForumTopBar(
            title = headerTitle,
            source = source,
            followedForums = uiState.followedForums,
            sortByPostTime = uiState.sortByPostTime,
            showForumTabs = chromeSpec.showForumTabs,
            glassState = topBarGlassState,
            isScrolled = { sourceMatched && uiState.items.isNotEmpty() && isListScrolled },
            scrollState = topBarScrollState,
            onSelectSource = onTopBarSelectSource,
            onNewThreadClick = onNewThreadClick,
            onSelectSortByPostTime = viewModel::setSortByPostTime,
            onManageForumsClick = onManageForumsClick,
            onOpenSidebar = chromeSpec.onOpenSidebar,
            modifier = Modifier.align(Alignment.TopStart).onSizeChanged { topBarHeightRef[0] = it.height.toFloat() },
            selectedTypeId = if (sourceMatched) uiState.selectedTypeId else null,
            onSelectTypeId = onSelectTypeId,
            onScrollToTop = scrollToTop,
            sidebarUnreadCount = chromeSpec.sidebarUnreadCount,
        )
    }
}

@Composable
private fun ForumListSkeleton(contentPadding: PaddingValues) {
    Column(
        modifier = Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        repeat(6) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HiSkeletonBlock(Dp.Unspecified, 18.dp, modifier = Modifier.fillMaxWidth(0.92f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HiSkeletonBlock(18.dp, 18.dp, HiShapeTokens.Full)
                    HiSkeletonBlock(76.dp, 14.dp)
                    HiSkeletonBlock(48.dp, 14.dp)
                }
            }
        }
    }
}
