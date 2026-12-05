package net.jejer.hipda.feature.search

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.collectLatest
import net.jejer.hipda.R
import net.jejer.hipda.feature.common.*
import net.jejer.hipda.feature.compose.ComposeSendCapsuleButton
import net.jejer.hipda.feature.mine.*
import net.jejer.hipda.ui.designsystem.HiCappedFontScale
import net.jejer.hipda.ui.designsystem.HiFilledTextField
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.hiTopSafeBar
import net.jejer.hipda.ui.designsystem.feedback.*
import net.jejer.hipda.ui.designsystem.motion.*
import net.jejer.hipda.ui.designsystem.state.HiStateAction
import net.jejer.hipda.ui.designsystem.topbar.hiTopBarTapToScrollTop
import net.jejer.hipda.ui.designsystem.topbar.rememberHiScrollToTopAction
import net.jejer.hipda.ui.shell.ForumMetadataRegistry
import net.jejer.hipda.ui.shell.LocalSidebarModalDrawerVisible

/** 新版搜索页（product-design.md §3、§7.7；纯色顶栏，零毛玻璃）。 */
@Composable
fun SearchPane(
    viewModel: SearchViewModel, showBack: Boolean, onBack: (() -> Unit)?,
    onOpenThread: (ThreadNavArgs) -> Unit, onOpenForum: (fid: Int) -> Unit,
    onOpenUserProfile: (uid: String, username: String) -> Unit, onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(0.dp),
    listState: LazyListState = rememberLazyListState(),
    searchFocusRequestToken: Long,
    onConsumeSearchFocusRequest: (Long) -> Boolean,
) {
    // 只有待认领的请求（正号）才是一个真正的请求；`0L` 表示没有请求，不构造对象也就不会去抢焦点
    val searchFocusRequest = if (searchFocusRequestToken > 0L) {
        SearchFocusRequest(searchFocusRequestToken) { onConsumeSearchFocusRequest(searchFocusRequestToken) }
    } else {
        null
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = LocalPaneSnackbarController.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel, snackbar, resources) {
        viewModel.snackbarEvents.collectLatest { ev ->
            when (ev) {
                is SearchSnackbarEvent.HistoryDeleted -> {
                    try {
                        snackbar.show(resources.getString(R.string.search_snackbar_deleted), PaneSnackbarTarget.ContentArea, resources.getString(R.string.feedback_action_undo)) { viewModel.undoDeleteHistory(ev.token.id) }
                    } finally {
                        viewModel.expireHistoryUndo(ev.token.id)
                    }
                }
                is SearchSnackbarEvent.RefreshError -> showErrorSnackbar(snackbar, resources, ev.error, viewModel::refresh, onOpenLogin)
            }
        }
    }
    SearchScreenContent(
        uiState = uiState, modifier = modifier, showBack = showBack, onBack = onBack,
        contentPadding = contentPadding, listState = listState, vm = viewModel,
        onOpenThread = onOpenThread, onOpenLogin = onOpenLogin,
        searchFocusRequest = searchFocusRequest,
        onOpenResolvedLink = {
            viewModel.uiState.value.let { dispatchAllowedForumLink(it.query, it.forumServer, onOpenThread, onOpenForum, onOpenUserProfile) }
        },
    )
}

private val SEARCH_WIDE_BREAKPOINT: Dp = 840.dp
private val SEARCH_MAX_BODY_WIDTH: Dp = 680.dp
private val SEARCH_CAPSULE_VISUAL_HEIGHT: Dp = 34.dp
private val SEARCH_INPUT_VISUAL_HEIGHT: Dp = 42.dp
private val SEARCH_INPUT_TOUCH_HEIGHT: Dp = 48.dp
private val SEARCH_INPUT_STYLE = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp)
private val SEARCH_TOP_CHIP_MIN_HEIGHT: Dp = 32.dp
private val SEARCH_TOP_CHIP_BORDER_WIDTH: Dp = 1.dp
private val SEARCH_ROW_END_FADE_WIDTH: Dp = 32.dp

/**
 * 一次性搜索聚焦请求：请求号与认领动作绑在一起，不可能出现「有号无回调」的组合。
 * [claim] 返回是否认领成功（请求仍待认领且号匹配）。
 */
@Immutable
class SearchFocusRequest(val token: Long, val claim: () -> Boolean)

/**
 * 请求搜索框获得焦点。只有 FocusRequester 还没挂到节点上（输入框尚未组合/已随页面卸载）这一种
 * 情况会被吃掉：此时 `requestFocus` 抛 [IllegalStateException]，返回 `false` 让调用方等下一次重组；
 * 其他异常照常抛出。
 */
private fun FocusRequester.requestSearchInputFocus(): Boolean =
    try {
        requestFocus(FocusDirection.Enter)
    } catch (_: IllegalStateException) {
        false
    }

@Composable
internal fun SearchScreenContent(
    uiState: SearchUiState, modifier: Modifier = Modifier,
    showBack: Boolean = false, onBack: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    listState: LazyListState = rememberLazyListState(),
    vm: SearchViewModel? = null, onOpenThread: (ThreadNavArgs) -> Unit = {},
    onOpenLogin: () -> Unit = {}, onOpenResolvedLink: () -> Unit = {},
    searchFocusRequest: SearchFocusRequest? = null,
) {
    val cs = MaterialTheme.colorScheme; val searchPaneTitle = stringResource(R.string.shell_nav_search)
    val isScrolled by rememberListScrolled(listState)
    val scrollToTop = rememberHiScrollToTopAction(listState)
    val topBarColor by animateColorAsState(if (isScrolled) cs.surfaceContainer else cs.surface, HiMotion.effectsDefault(), label = "SearchTopBarColor")
    val dividerAlpha = animateFloatAsState(if (isScrolled) 1f else 0f, HiMotion.effectsDefault(), label = "SearchTopBarDividerAlpha")
    val clearDesc = stringResource(R.string.search_action_clear_input)
    val openLastPageLabel = stringResource(R.string.common_action_open_last_page)
    // 认领请求前读最新搜索状态：用户已开始输入、已提交或已识别出站内链接时不再抢焦点
    val isSearchFocusEligible: () -> Boolean = {
        val latest = vm?.uiState?.value ?: uiState
        latest.query.isEmpty() && !latest.hasSubmitted && latest.resolvedLink == null
    }

    BoxWithConstraints(modifier.fillMaxSize().background(cs.surface).semantics { paneTitle = searchPaneTitle; isTraversalGroup = true }) {
        val bodyWidthModifier = if (maxWidth >= SEARCH_WIDE_BREAKPOINT) Modifier.widthIn(max = SEARCH_MAX_BODY_WIDTH).fillMaxWidth() else Modifier.fillMaxWidth()
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().background(topBarColor).hiTopBarTapToScrollTop(scrollToTop, enabled = isScrolled), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.windowInsetsTopHeight(WindowInsets.hiTopSafeBar))
                Column(bodyWidthModifier) {
                    val hasBack = showBack && onBack != null
                    val sidebarMenu = LocalRootSidebarMenuSpec.current
                    Row(Modifier.fillMaxWidth().padding(start = if (hasBack || sidebarMenu != null) 4.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (hasBack) {
                            MineIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_action_back), onBack, cs.onSurface, 24.dp)
                        } else if (sidebarMenu != null) {
                            RootSidebarMenuButton(onClick = sidebarMenu.onOpenSidebar, unreadCount = sidebarMenu.unreadCount)
                        }
                        SearchCompactInput(
                            query = uiState.query,
                            onQueryChange = { vm?.onQueryChange(it) },
                            onClear = { vm?.clearQuery() },
                            onSubmit = { vm?.submitSearch() },
                            clearDesc = clearDesc,
                            searchFocusRequest = searchFocusRequest,
                            isFocusEligible = isSearchFocusEligible,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    SearchFilterCapsulesAndPanel(uiState, clearDesc, vm)
                }
                HorizontalDivider(modifier = Modifier.graphicsLayer { alpha = dividerAlpha.value }, color = cs.outlineVariant.copy(alpha = 0.6f), thickness = 0.5.dp)
            }
            if (uiState.resolvedLink != null) {
                Column(bodyWidthModifier) {
                    val linkInt = remember { MutableInteractionSource() }
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).background(cs.primaryContainer.copy(alpha = 0.28f)).clickable(linkInt, hiListItemPressIndication(), onClick = onOpenResolvedLink).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = cs.primary, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.search_open_link), style = MaterialTheme.typography.titleSmall, color = cs.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f), thickness = 0.5.dp)
                }
            }
            if (!uiState.hasSubmitted) {
                Box(bodyWidthModifier.weight(1f)) {
                    SearchInitialContent(uiState.recentHistory, { vm?.submitHistoryQuery(it) }, { vm?.deleteHistory(it) }, rememberListBottomPadding(contentPadding), listState)
                }
            } else {
                MinePaginatedList(
                    uiState.results, uiState.challengeState, stringResource(R.string.search_empty_results), listState, contentPadding,
                    { "${it.tid.orEmpty()}:${it.pid.orEmpty()}:${it.title}" }, { vm?.refresh() }, { vm?.loadMore() }, { vm?.retry(it) }, onOpenLogin,
                    bodyWidthModifier.weight(1f), emptyAction = if (uiState.hasActiveFilters) HiStateAction(stringResource(R.string.search_action_clear_filters)) { vm?.clearFiltersAndRetry() } else null,
                    allowAvatarLayout = true,
                ) { item, rowBg ->
                    val navArgs = item.tid?.takeIf(String::isNotBlank)?.let { tid ->
                        ThreadNavArgs(tid, item.title, forumName = item.forumName, author = item.author, targetPid = item.pid?.takeIf(String::isNotBlank))
                    }
                    MineThreadRow(
                        title = item.title,
                        preview = item.snippet,
                        forumName = item.forumName,
                        author = item.author,
                        time = item.time,
                        onLongClickLabel = openLastPageLabel,
                        onLongClick = navArgs?.let { args -> { onOpenThread(args.copy(openLastPage = true)) } },
                        titleColor = item.titleColor,
                        isTitleBold = item.isTitleBold,
                        rowBackground = rowBg,
                        avatarUrl = item.avatarUrl,
                    ) {
                        navArgs?.let(onOpenThread)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchFilterCapsule(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(if (selected) cs.secondaryContainer else cs.surfaceContainerHigh, HiMotion.effectsFast(), label = "SearchFilterCapsuleBg")
    val fgColor by animateColorAsState(if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant, HiMotion.effectsFast(), label = "SearchFilterCapsuleFg")
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .hiPressScale(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = SEARCH_CAPSULE_VISUAL_HEIGHT)
                .clip(HiShapeTokens.Full)
                .background(bgColor)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = fgColor, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchCompactInput(
    query: String, onQueryChange: (String) -> Unit, onClear: () -> Unit,
    onSubmit: () -> Unit, clearDesc: String,
    searchFocusRequest: SearchFocusRequest?, isFocusEligible: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val sidebarModalDrawerVisible = LocalSidebarModalDrawerVisible.current
    val searchHint = stringResource(R.string.common_search_hint)
    val inputStyle = remember(cs.onSurface) { SEARCH_INPUT_STYLE.copy(color = cs.onSurface) }
    HiCappedFontScale {
        BasicTextField(
            value = query, onValueChange = onQueryChange, singleLine = true,
            textStyle = inputStyle, cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            modifier = modifier.focusRequester(focusRequester).defaultMinSize(minHeight = SEARCH_INPUT_TOUCH_HEIGHT),
            decorationBox = { innerTextField ->
                Box(Modifier.fillMaxWidth().heightIn(min = SEARCH_INPUT_TOUCH_HEIGHT), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth().height(SEARCH_INPUT_VISUAL_HEIGHT).clip(HiShapeTokens.Full).background(cs.surfaceContainerHigh))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = if (query.isNotEmpty()) 0.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(searchHint, style = SEARCH_INPUT_STYLE, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            innerTextField()
                        }
                        if (query.isNotEmpty()) MineIconButton(Icons.Rounded.Close, clearDesc, onClear)
                    }
                }
            },
        )
        // 聚焦效果放在输入框所在的子组合、且紧跟 BasicTextField：此时 focusRequester 已挂到节点上，
        // 不会出现「外层先认领、输入框还没组合」导致焦点失败又没弹键盘。以「请求号 + 模态侧栏浮层挂载态」为键：
        // 浮层还在（含退场动画）就先不认领，等它真正卸载后本效果以 false 重跑；requestFocus 失败时不认领，
        // 等下一次重组或条件变化再试（不写帧数重试）。
        LaunchedEffect(searchFocusRequest?.token, sidebarModalDrawerVisible) {
            val request = searchFocusRequest ?: return@LaunchedEffect
            if (sidebarModalDrawerVisible) return@LaunchedEffect
            if (!isFocusEligible()) {
                // 用户已输入 / 已提交 / 已识别站内链接：认领并丢弃请求，避免清空输入后又突然弹键盘
                request.claim()
                return@LaunchedEffect
            }
            if (!focusRequester.requestSearchInputFocus()) return@LaunchedEffect
            if (request.claim()) keyboardController?.show()
        }
    }
}

@Composable
private fun SearchTopChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(if (selected) cs.secondaryContainer else cs.secondaryContainer.copy(alpha = 0f), HiMotion.effectsFast(), label = "SearchTopChipBg")
    val borderColor by animateColorAsState(if (selected) cs.outlineVariant.copy(alpha = 0f) else cs.outlineVariant, HiMotion.effectsFast(), label = "SearchTopChipBorder")
    val fgColor by animateColorAsState(if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant, HiMotion.effectsFast(), label = "SearchTopChipFg")
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .hiPressScale(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Checkbox, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = SEARCH_TOP_CHIP_MIN_HEIGHT)
                .clip(HiShapeTokens.Small)
                .background(bgColor)
                .then(if (borderColor.alpha > 0f) Modifier.border(SEARCH_TOP_CHIP_BORDER_WIDTH, borderColor, HiShapeTokens.Small) else Modifier)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            HiCappedFontScale {
                Text(label, style = MaterialTheme.typography.labelLarge, color = fgColor, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun Modifier.horizontalEndFade(fadeWidth: Dp = SEARCH_ROW_END_FADE_WIDTH, canScrollForward: () -> Boolean): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
        drawContent()
        if (!canScrollForward()) return@drawWithContent
        val fadePx = fadeWidth.toPx().coerceAtMost(size.width)
        if (fadePx <= 0f) return@drawWithContent
        val isLtr = layoutDirection == LayoutDirection.Ltr
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Black, Color.Transparent),
                startX = if (isLtr) size.width - fadePx else fadePx,
                endX = if (isLtr) size.width else 0f,
            ),
            topLeft = Offset(if (isLtr) size.width - fadePx else 0f, 0f),
            size = Size(fadePx, size.height),
            blendMode = BlendMode.DstIn,
        )
    }

@Composable
private fun SearchFilterCapsulesAndPanel(uiState: SearchUiState, clearDesc: String, vm: SearchViewModel?) {
    val forumBase = stringResource(R.string.shell_sidebar_forums_title); val authorBase = stringResource(R.string.search_filter_author)
    val topRowState = rememberLazyListState()
    LazyRow(
        state = topRowState,
        modifier = Modifier.fillMaxWidth().horizontalEndFade { topRowState.canScrollForward },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item("f") { SearchTopChip(uiState.selectedForumId?.let { "$forumBase · ${ForumMetadataRegistry.resolve(it).fullName}" } ?: forumBase, uiState.selectedForumId != null || uiState.expandedFilterSection == SearchFilterSection.Forum) { vm?.toggleFilterSection(SearchFilterSection.Forum) } }
        item("s") { SearchTopChip(stringResource(if (uiState.fullText) R.string.search_filter_fulltext else R.string.search_filter_title), uiState.fullText || uiState.expandedFilterSection == SearchFilterSection.Scope) { vm?.toggleFilterSection(SearchFilterSection.Scope) } }
        item("a") { SearchTopChip(uiState.author.trim().takeIf(String::isNotEmpty)?.let { "$authorBase · $it" } ?: authorBase, uiState.author.isNotBlank() || uiState.expandedFilterSection == SearchFilterSection.Author) { vm?.toggleFilterSection(SearchFilterSection.Author) } }
    }
    var displayed by remember { mutableStateOf(uiState.expandedFilterSection ?: SearchFilterSection.Forum) }
    uiState.expandedFilterSection?.let { displayed = it }
    AnimatedVisibility(uiState.expandedFilterSection != null, enter = hiExpandVertically(HiMotion.spatialDefault(), expandFrom = Alignment.Top) + hiFadeIn(), exit = hiShrinkVertically(HiMotion.exit(HiMotion.spatialDefault()), shrinkTowards = Alignment.Top) + hiFadeOut()) {
        val cs = MaterialTheme.colorScheme
        Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = HiShapeTokens.Medium, color = if (displayed == SearchFilterSection.Author) cs.surface else cs.surfaceContainerLow) {
            when (displayed) {
                SearchFilterSection.Forum -> {
                    val ordered = remember(uiState.followedForums) {
                        val set = uiState.followedForums.toSet()
                        ForumMetadataRegistry.resolveAll(uiState.followedForums) + ForumMetadataRegistry.BuiltInForums.filterNot { it.fid in set }
                    }
                    val forumRowState = rememberLazyListState()
                    LazyRow(
                        state = forumRowState,
                        modifier = Modifier.fillMaxWidth().horizontalEndFade { forumRowState.canScrollForward },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item("all") { SearchFilterCapsule(stringResource(R.string.search_filter_all_forums), uiState.selectedForumId == null) { vm?.selectForum(null) } }
                        items(ordered, key = { it.fid }) { f -> SearchFilterCapsule(f.fullName, uiState.selectedForumId == f.fid) { vm?.selectForum(f.fid) } }
                    }
                }
                SearchFilterSection.Scope -> Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SearchFilterCapsule(stringResource(R.string.search_filter_title), !uiState.fullText) { vm?.selectFullText(false) }
                    SearchFilterCapsule(stringResource(R.string.search_filter_fulltext), uiState.fullText) { vm?.selectFullText(true) }
                }
                SearchFilterSection.Author -> Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HiFilledTextField(
                        value = uiState.author, onValueChange = { vm?.onAuthorChange(it) }, singleLine = true,
                        placeholder = { Text(authorBase) },
                        trailingIcon = if (uiState.author.isNotEmpty()) { { MineIconButton(Icons.Rounded.Close, clearDesc, { vm?.onAuthorChange("") }, iconSize = 18.dp) } } else null,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { vm?.submitSearch() }),
                        modifier = Modifier.weight(1f).semantics { contentDescription = authorBase },
                    )
                    ComposeSendCapsuleButton(
                        isSubmitting = false, cooldownSeconds = 0, enabled = true, filled = true,
                        onClick = { vm?.submitSearch() }, label = stringResource(R.string.search_action_submit),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchInitialContent(recentHistory: List<String>, onClickHistory: (String) -> Unit, onDeleteHistory: (String) -> Unit, contentPadding: PaddingValues, listState: LazyListState) {
    if (recentHistory.isEmpty()) return
    val cs = MaterialTheme.colorScheme; val deleteDesc = stringResource(R.string.search_action_delete_history)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = contentPadding) {
        item("recent_header") { Text(stringResource(R.string.search_recent_title), style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp).semantics { heading() }) }
        items(items = recentHistory, key = { "history:$it" }) { query ->
            val rowInt = remember { MutableInteractionSource() }
            Column(Modifier.animateItem(HiMotion.effectsDefault(), HiMotion.spatialDefault(), HiMotion.exit(HiMotion.effectsDefault()))) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(rowInt, hiListItemPressIndication()) { onClickHistory(query) }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(query, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    MineIconButton(Icons.Rounded.Close, deleteDesc, { onDeleteHistory(query) }, iconSize = 18.dp)
                }
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f), thickness = 0.5.dp, modifier = Modifier.padding(start = 46.dp))
            }
        }
    }
}
