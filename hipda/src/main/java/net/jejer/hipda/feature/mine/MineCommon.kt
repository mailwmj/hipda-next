package net.jejer.hipda.feature.mine

import android.content.res.Resources
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import net.jejer.hipda.R
import net.jejer.hipda.data.auth.*
import net.jejer.hipda.data.favorite.FavoriteError
import net.jejer.hipda.data.network.access.*
import net.jejer.hipda.feature.common.*
import net.jejer.hipda.feature.forum.THREAD_ROW_AVATAR_LAYOUT_MIN_WIDTH
import net.jejer.hipda.feature.forum.THREAD_ROW_AVATAR_SIZE
import net.jejer.hipda.feature.forum.THREAD_ROW_LARGE_AVATAR_SIZE
import net.jejer.hipda.feature.forum.THREAD_ROW_ULTRA_COMPACT_WIDTH_THRESHOLD
import net.jejer.hipda.feature.forum.ThreadAuthorAvatar
import net.jejer.hipda.feature.forum.formatThreadTime
import net.jejer.hipda.feature.forum.resolveHighlightedThreadTitleColor
import net.jejer.hipda.feature.forum.resolveLargeAvatarTopOffset
import net.jejer.hipda.feature.forum.resolveThreadRowDividerStartIndent
import net.jejer.hipda.feature.forum.resolveThreadRowZebraBackground
import net.jejer.hipda.feature.forum.resolveThreadTitleFontWeight
import net.jejer.hipda.ui.challenge.*
import net.jejer.hipda.ui.designsystem.*
import net.jejer.hipda.ui.designsystem.feedback.*
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.designsystem.state.*
import net.jejer.hipda.ui.designsystem.topbar.HiSolidTopBar

private const val MINE_PREFETCH_THRESHOLD: Int = 4
private val historyTimeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
private val FAVORITE_PERMISSION_KEYWORDS = listOf("无权", "权限", "不允许访问", "等级不够")
@Immutable private data class MineListRowContext(val availableWidth: Dp = Dp.Unspecified, val allowAvatarLayout: Boolean = false)
private val LocalMineListRowContext = compositionLocalOf { MineListRowContext() }

private data class MinePrefetchTick<T>(
    val state: PagedTabState<T>,
    val pos: Pair<Int, Int>,
    val lastVisible: Int?,
    val canScrollForward: Boolean,
)

private fun isMineScrolledPast(pos: Pair<Int, Int>, anchor: Pair<Int, Int>): Boolean =
    pos.first > anchor.first || (pos.first == anchor.first && pos.second > anchor.second)

@Immutable
data class PagedTabState<T>(
    val items: List<T> = emptyList(), val page: Int = 0, val hasMore: Boolean = false,
    val hasLoadedOnce: Boolean = false, val isLoading: Boolean = false, val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false, val error: UiError? = null, val challengeFailure: ChallengeFailureKind? = null,
    val autoLoadMorePaused: Boolean = false,
) {
    fun markLoading(append: Boolean, isRefresh: Boolean) = copy(isLoading = !append && !isRefresh, isRefreshing = isRefresh, isLoadingMore = append, error = null, challengeFailure = null, autoLoadMorePaused = false)
    fun markSuccess(merged: List<T>, page: Int, hasMore: Boolean, pauseAutoLoadMore: Boolean = false) = copy(items = merged, page = page, hasMore = hasMore, hasLoadedOnce = true, isLoading = false, isRefreshing = false, isLoadingMore = false, error = null, challengeFailure = null, autoLoadMorePaused = hasMore && (pauseAutoLoadMore || (isLoadingMore && merged.size <= items.size)))
    fun markError(keepContent: Boolean, error: UiError, cf: ChallengeFailureKind?) = copy(hasLoadedOnce = true, isLoading = false, isRefreshing = false, isLoadingMore = false, error = if (keepContent) null else error, challengeFailure = if (keepContent) null else cf, autoLoadMorePaused = false)
}

/** 唯一最新可撤销令牌管理器：新操作立即覆盖并失效旧令牌，同一时刻仅最新操作可撤销。 */
internal class UndoTokenManager<T> {
    private var seq = 0L; private var activeId = 0L; private var activePayload: T? = null
    val hasActiveToken: Boolean get() = activePayload != null
    fun nextId(): Long = ++seq
    fun issue(payload: T, id: Long = ++seq): Long { activeId = id; activePayload = payload; return id }
    fun invalidate(): Long = (++seq).also { clear() }
    fun isLatest(id: Long): Boolean = seq == id
    fun consume(id: Long): T? = if (activeId == id) activePayload.also { clear() } else null
    fun expire(id: Long) { if (activeId == id) clear() }
    fun clear() { activeId = 0L; activePayload = null }
}

/** 按前驱锚点插回被撤销/回滚条目；锚点不存在或表头已有更早秩项时，按原始顺序秩回插。 */
internal fun <T, K> insertByAnchor(list: List<T>, item: T, anchorId: K?, idOf: (T) -> K, orderRank: Map<K, Int>): List<T> {
    val itemId = idOf(item); val clean = list.filterNot { idOf(it) == itemId }; val targetRank = orderRank[itemId]
    val byRank = {
        if (targetRank == null) if (anchorId == null) 0 else clean.size
        else clean.indexOfFirst { (orderRank[idOf(it)] ?: Int.MAX_VALUE) > targetRank }.let { if (it < 0) clean.size else it }
    }
    val idx = when (anchorId) {
        null -> if (targetRank != null && clean.firstOrNull()?.let { (orderRank[idOf(it)] ?: Int.MAX_VALUE) < targetRank } == true) byRank() else 0
        else -> clean.indexOfFirst { idOf(it) == anchorId }.let { if (it >= 0) it + 1 else byRank() }
    }
    return clean.toMutableList().apply { add(idx, item) }
}

internal fun challengeKind(rejected: Boolean) = if (rejected) ChallengeFailureKind.Rejected else ChallengeFailureKind.Incomplete

internal fun CoroutineScope.observeAuthSession(authRepository: AuthRepository, skipInitial: Boolean = false, onChanged: (uid: String?) -> Unit) {
    launch {
        var prevUid: String? = null; var prevEpoch = -1L; var prevSignedIn = false
        combine(authRepository.currentAccount, authRepository.authState) { acc, st -> Triple(acc?.uid, authRepository.sessionEpoch, st is AuthState.SignedIn) }
            .distinctUntilChanged().let { if (skipInitial) it.drop(1) else it }.collect { (uid, epoch, signedIn) ->
                val changed = uid != prevUid || epoch != prevEpoch || (uid != null && signedIn && !prevSignedIn)
                prevUid = uid; prevEpoch = epoch; prevSignedIn = signedIn
                if (changed) onChanged(uid)
            }
    }
}

internal fun mapFavoriteError(error: FavoriteError): UiError = when (error) {
    is FavoriteError.AuthRequired -> UiErrorMapper.mapAuthRequired(error.reason, joinDetails(error.reason.name, error.message, error.reloginResult?.toString()))
    is FavoriteError.ChallengeRequired -> UiError(if (error.rejected) R.string.challenge_status_rejected else R.string.challenge_status_incomplete, joinDetails(if (error.abandoned) "challenge_abandoned" else null, error.cooldownUntilMs?.let { "cooldownUntilMs=$it" }), UiErrorAction.Reverify)
    is FavoriteError.NetworkError -> UiError(if (error.statusCode != null) R.string.common_error_load_failed else R.string.common_error_network, joinDetails(error.statusCode?.let { "HTTP $it" }, error.message, error.cause?.let { "${it::class.java.simpleName}: ${it.message.orEmpty()}" }), UiErrorAction.Retry)
    is FavoriteError.SiteError -> if (FAVORITE_PERMISSION_KEYWORDS.any { it in error.message }) UiError(R.string.common_error_no_forum_permission, error.message.trim().ifEmpty { null }) else UiError(R.string.common_error_load_failed, error.message.trim().ifEmpty { null }, UiErrorAction.Retry)
    is FavoriteError.InvalidPage -> UiError(R.string.common_error_load_failed, error.message.trim().ifEmpty { null }, UiErrorAction.Retry)
    is FavoriteError.InvalidInput -> UiError(R.string.common_error_load_failed, error.message.trim().ifEmpty { null }, UiErrorAction.Retry)
    is FavoriteError.StorageError -> UiError(R.string.common_error_load_failed, joinDetails(error.message, error.cause?.message), UiErrorAction.Retry)
}

private fun joinDetails(vararg parts: String?): String? = parts.mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct().joinToString("\n").ifEmpty { null }

internal suspend fun showErrorSnackbar(controller: PaneSnackbarController, resources: Resources, err: UiError, onRetry: (AccessPriority) -> Unit, onOpenLogin: () -> Unit) =
    controller.show(
        resources.getString(err.messageRes), PaneSnackbarTarget.ContentArea, err.action?.let { resources.getString(it.labelRes) },
        err.action?.let { act -> { when (act) { UiErrorAction.Retry -> onRetry(AccessPriority.UserBlocking); UiErrorAction.Login -> onOpenLogin(); UiErrorAction.Reverify -> onRetry(AccessPriority.UserExplicit) } } },
    )

@Composable
internal fun rememberListScrolled(listState: LazyListState): State<Boolean> =
    remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }

@Composable
internal fun rememberListBottomPadding(contentPadding: PaddingValues): PaddingValues {
    val dir = LocalLayoutDirection.current
    return remember(contentPadding, dir) { PaddingValues(contentPadding.calculateStartPadding(dir), 0.dp, contentPadding.calculateEndPadding(dir), contentPadding.calculateBottomPadding() + 8.dp) }
}

@Composable
internal fun MineIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, iconSize: Dp = 20.dp) {
    val interaction = remember { MutableInteractionSource() }
    IconButton(onClick = onClick, interactionSource = interaction, modifier = Modifier.defaultMinSize(48.dp, 48.dp).hiPressScale(interaction)) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** 「我的」及其子页共用的纯色顶栏（委托设计系统统一 [HiSolidTopBar]，零毛玻璃，支持点空白滚顶）。 */
@Composable
internal fun MineSolidTopBar(
    title: String,
    isScrolled: Boolean,
    showBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    onScrollToTop: (() -> Unit)? = null,
    leadingAction: (@Composable RowScope.() -> Unit)? = null,
    trailingAction: (@Composable RowScope.() -> Unit)? = null,
    bottomSlot: (@Composable ColumnScope.() -> Unit)? = null,
) = HiSolidTopBar(
    title = title,
    isScrolled = isScrolled,
    showBack = showBack,
    onBack = onBack,
    onScrollToTop = onScrollToTop,
    leadingAction = leadingAction,
    trailingAction = trailingAction,
    bottomSlot = bottomSlot,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> MinePaginatedList(
    tabState: PagedTabState<T>, challengeState: ChallengeState, emptyMessage: String,
    listState: LazyListState, contentPadding: PaddingValues, itemKey: (T) -> Any,
    onRefresh: () -> Unit, onLoadMore: () -> Unit, onRetry: (AccessPriority) -> Unit, onOpenLogin: () -> Unit,
    modifier: Modifier = Modifier, isSignedIn: Boolean = true, emptyAction: HiStateAction? = null,
    allowAvatarLayout: Boolean = false,
    itemContent: @Composable (T, Color) -> Unit,
) {
    val listBottomPadding = rememberListBottomPadding(contentPadding)
    Box(modifier.fillMaxSize()) {
        val showChallenge = tabState.items.isEmpty() && (challengeState !is ChallengeState.Idle || tabState.challengeFailure != null)
        when {
            !isSignedIn -> Box(Modifier.fillMaxSize().padding(listBottomPadding), Alignment.Center) { HiErrorState(stringResource(R.string.common_error_login_required), action = HiStateAction(stringResource(R.string.common_action_login), onOpenLogin)) }
            showChallenge -> Box(Modifier.fillMaxSize().padding(listBottomPadding), Alignment.Center) { ChallengeStatusView(challengeState, onRetry, failure = tabState.challengeFailure, errorDetails = tabState.error?.details) }
            (tabState.isLoading || !tabState.hasLoadedOnce) && tabState.items.isEmpty() && tabState.error == null -> MineListSkeleton(listBottomPadding)
            tabState.error != null && tabState.items.isEmpty() -> Box(Modifier.fillMaxSize().padding(listBottomPadding), Alignment.Center) { HiErrorState(stringResource(tabState.error.messageRes), details = tabState.error.details, action = tabState.error.toStateAction(onRetry, onOpenLogin)) }
            !tabState.isLoading && tabState.items.isEmpty() -> Box(Modifier.fillMaxSize().padding(listBottomPadding), Alignment.Center) { HiEmptyState(emptyMessage, action = emptyAction) }
            else -> {
                val latestState by rememberUpdatedState(tabState); val latestLoadMore by rememberUpdatedState(onLoadMore)
                LaunchedEffect(listState) {
                    var pausedAnchor: Pair<Int, Int>? = null
                    var lastTriggeredPage: Int? = null
                    snapshotFlow {
                        MinePrefetchTick(
                            state = latestState,
                            pos = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset,
                            lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index,
                            canScrollForward = listState.canScrollForward,
                        )
                    }.collect { (s, pos, lastVisible, canScrollForward) ->
                        if (!s.autoLoadMorePaused) {
                            pausedAnchor = null
                        } else {
                            val prev = pausedAnchor
                            if (prev == null || isMineScrolledPast(prev, pos)) pausedAnchor = pos
                        }
                        if (!s.hasMore || s.isLoading || s.isRefreshing || s.error != null) {
                            lastTriggeredPage = null
                            return@collect
                        }
                        if (s.isLoadingMore) return@collect
                        if (s.autoLoadMorePaused) {
                            val anchor = pausedAnchor ?: return@collect
                            if ((pos.first == 0 && pos.second == 0) || !isMineScrolledPast(pos, anchor)) return@collect
                        } else if (canScrollForward && pos.first == 0 && pos.second == 0) {
                            return@collect
                        }
                        val nearBottom = lastVisible != null && lastVisible >= s.items.size - MINE_PREFETCH_THRESHOLD + 1
                        if (!nearBottom) {
                            lastTriggeredPage = null
                            return@collect
                        }
                        if (lastTriggeredPage != s.page) {
                            lastTriggeredPage = s.page
                            pausedAnchor = pos
                            latestLoadMore()
                        }
                    }
                }
                PullToRefreshBox(isRefreshing = tabState.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val themeState = HiTheme.state
                        val layoutDir = LocalLayoutDirection.current
                        val rowWidth = (maxWidth - listBottomPadding.calculateStartPadding(layoutDir) - listBottomPadding.calculateEndPadding(layoutDir)).coerceAtLeast(0.dp)
                        val dividerStartIndent = resolveThreadRowDividerStartIndent(themeState.threadListLayout, rowWidth, allowAvatarLayout = allowAvatarLayout)
                        CompositionLocalProvider(LocalMineListRowContext provides MineListRowContext(rowWidth, allowAvatarLayout)) {
                            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = listBottomPadding) {
                                itemsIndexed(items = tabState.items, key = { _, item -> itemKey(item) }) { index, item ->
                                    val rowBg = resolveThreadRowZebraBackground(MaterialTheme.colorScheme, index, pureBlack = false, zebraEnabled = themeState.threadListZebra)
                                    Column(
                                        Modifier
                                            .animateItem(HiMotion.effectsDefault(), HiMotion.spatialDefault(), HiMotion.exit(HiMotion.effectsDefault()))
                                            .fillMaxWidth()
                                            .background(rowBg),
                                    ) {
                                        itemContent(item, rowBg)
                                        if (!themeState.threadListZebra) MineThreadDivider(dividerStartIndent)
                                    }
                                }
                                item("mine_footer") {
                                    when {
                                        tabState.isLoadingMore -> HiListFooter(HiFooterState.Loading)
                                        tabState.error != null -> HiListFooter(HiFooterState.Failed(onLoadMore))
                                        tabState.autoLoadMorePaused && tabState.hasMore -> ListLoadMoreButton(onLoadMore)
                                        !tabState.hasMore -> HiListFooter(HiFooterState.End)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ListLoadMoreButton(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
        TextButton(
            onClick = onClick,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Text(stringResource(R.string.common_action_load_more))
        }
    }
}

@Composable
internal fun MineThreadDivider(startIndent: Dp) {
    HorizontalDivider(
        Modifier.padding(start = startIndent),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        thickness = 0.5.dp,
    )
}

@Composable
internal fun MineThreadRow(
    title: String,
    preview: String? = null,
    forumName: String? = null,
    author: String? = null,
    time: String? = null,
    dismissDesc: String? = null,
    onDismiss: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    referenceDate: LocalDate = LocalDate.now(),
    enabled: Boolean = true,
    titleColor: String? = null,
    isTitleBold: Boolean = false,
    rowBackground: Color = MaterialTheme.colorScheme.background,
    avatarUrl: String? = null,
    availableWidth: Dp = LocalMineListRowContext.current.availableWidth,
    onClick: () -> Unit,
) {
    val allowAvatarLayout = LocalMineListRowContext.current.allowAvatarLayout
    if (availableWidth != Dp.Unspecified) {
        MineThreadRowContent(
            title, preview, forumName, author, time, dismissDesc, onDismiss,
            onLongClickLabel, onLongClick, referenceDate, enabled, titleColor,
            isTitleBold, rowBackground, avatarUrl, allowAvatarLayout, availableWidth, onClick,
        )
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            MineThreadRowContent(
                title, preview, forumName, author, time, dismissDesc, onDismiss,
                onLongClickLabel, onLongClick, referenceDate, enabled, titleColor,
                isTitleBold, rowBackground, avatarUrl, allowAvatarLayout, maxWidth, onClick,
            )
        }
    }
}

@Composable
private fun MineThreadRowContent(
    title: String,
    preview: String?,
    forumName: String?,
    author: String?,
    time: String?,
    dismissDesc: String?,
    onDismiss: (() -> Unit)?,
    onLongClickLabel: String?,
    onLongClick: (() -> Unit)?,
    referenceDate: LocalDate,
    enabled: Boolean,
    titleColor: String?,
    isTitleBold: Boolean,
    rowBackground: Color,
    avatarUrl: String?,
    allowAvatarLayout: Boolean,
    availableWidth: Dp,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val themeState = HiTheme.state
    val darkTheme = themeState.darkTheme
    val isUltraNarrow = availableWidth < THREAD_ROW_ULTRA_COMPACT_WIDTH_THRESHOLD
    val isAvatarMode = allowAvatarLayout && themeState.threadListLayout == HiThreadListLayout.AVATAR
    val useAvatarLayout = isAvatarMode && availableWidth >= THREAD_ROW_AVATAR_LAYOUT_MIN_WIDTH
    val showInlineAvatar = isAvatarMode && !useAvatarLayout && !isUltraNarrow
    val horizontalPadding = if (isUltraNarrow) 12.dp else 16.dp
    val resolvedTitleColor = remember(cs, titleColor, rowBackground, darkTheme) {
        resolveHighlightedThreadTitleColor(cs, titleColor, rowBackground, isVisited = false, darkTheme = darkTheme)
    }
    val baseTitleStyle = HiTheme.typography.threadTitle
    val titleWeight = resolveThreadTitleFontWeight(isVisited = false, isTitleBold = isTitleBold)
    val titleStyle = remember(baseTitleStyle, titleWeight) {
        if (baseTitleStyle.fontWeight == titleWeight) baseTitleStyle else baseTitleStyle.copy(fontWeight = titleWeight)
    }
    val rowInt = remember { MutableInteractionSource() }
    val hasDismiss = dismissDesc != null && onDismiss != null
    val yesterdayLabel = stringResource(R.string.forum_time_yesterday)
    val trimmedAuthor = remember(author) { author?.trim().orEmpty() }
    val trimmedForumName = remember(forumName) { forumName?.trim().orEmpty() }
    val meta = remember(trimmedForumName, trimmedAuthor, isAvatarMode, isUltraNarrow) {
        when {
            isUltraNarrow -> trimmedAuthor
            isAvatarMode -> listOf(trimmedAuthor, trimmedForumName).filter(String::isNotEmpty).joinToString(" · ")
            else -> listOf(trimmedForumName, trimmedAuthor).filter(String::isNotEmpty).joinToString(" · ")
        }
    }
    val timeText = remember(time, referenceDate, yesterdayLabel, isUltraNarrow) {
        if (isUltraNarrow) "" else formatThreadTime(time.orEmpty(), referenceDate, yesterdayLabel)
    }
    val bodySmall = MaterialTheme.typography.bodySmall
    val metaNumericStyle = remember(bodySmall) { bodySmall.copy(fontFeatureSettings = "tnum") }
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = rowInt,
                enabled = enabled,
                indication = hiListItemPressIndication(),
                onClick = onClick,
                onLongClickLabel = if (onLongClick != null) onLongClickLabel else null,
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        cb()
                    }
                },
            )
            .padding(start = horizontalPadding, end = if (hasDismiss) 4.dp else horizontalPadding, top = 12.dp, bottom = 12.dp),
        verticalAlignment = if (useAvatarLayout) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (useAvatarLayout) 12.dp else 8.dp),
    ) {
        if (useAvatarLayout) {
            Box(Modifier.padding(top = resolveLargeAvatarTopOffset(with(LocalDensity.current) { titleStyle.lineHeight.toDp() }))) {
                ThreadAuthorAvatar(avatarUrl, trimmedAuthor, THREAD_ROW_LARGE_AVATAR_SIZE, rowBackground)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = titleStyle, color = resolvedTitleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            preview?.trim()?.takeIf(String::isNotEmpty)?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (meta.isNotEmpty() || timeText.isNotEmpty() || (showInlineAvatar && trimmedAuthor.isNotEmpty())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showInlineAvatar && trimmedAuthor.isNotEmpty()) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            ThreadAuthorAvatar(avatarUrl, trimmedAuthor, THREAD_ROW_AVATAR_SIZE, rowBackground)
                            Text(meta, Modifier.weight(1f), style = bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else if (meta.isNotEmpty()) {
                        Text(meta, Modifier.weight(1f), style = bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (timeText.isNotEmpty()) {
                        val reservedLeftDp = if (meta.isEmpty()) 0.dp else with(LocalDensity.current) {
                            val avatarAndGap = if (showInlineAvatar && trimmedAuthor.isNotEmpty()) THREAD_ROW_AVATAR_SIZE + 6.dp else 0.dp
                            avatarAndGap + 8.dp + (bodySmall.fontSize * 3.5f).toDp().coerceAtLeast(48.dp)
                        }
                        val rightColWidth = availableWidth - horizontalPadding - (if (hasDismiss) 56.dp else horizontalPadding) - (if (useAvatarLayout) THREAD_ROW_LARGE_AVATAR_SIZE + 12.dp else 0.dp)
                        val maxTimeWidth = if (reservedLeftDp > 0.dp) (rightColWidth - reservedLeftDp).coerceAtLeast(0.dp) else Dp.Unspecified
                        Text(
                            timeText,
                            modifier = if (maxTimeWidth != Dp.Unspecified) Modifier.widthIn(max = maxTimeWidth) else Modifier,
                            style = metaNumericStyle,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (hasDismiss) MineIconButton(Icons.Rounded.Close, dismissDesc, onDismiss)
    }
}

@Composable
internal fun MineListSkeleton(contentPadding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(6) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HiSkeletonBlock(Dp.Unspecified, 18.dp, modifier = Modifier.fillMaxWidth(0.86f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { HiSkeletonBlock(68.dp, 14.dp); HiSkeletonBlock(54.dp, 14.dp) }
            }
        }
    }
}

internal fun formatHistoryTimestamp(timestampMs: Long): String =
    if (timestampMs <= 0L) "" else historyTimeFormat.format(Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault()))
