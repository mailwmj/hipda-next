package net.jejer.hipda.feature.threaddetail.chrome

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope
import net.jejer.hipda.ui.shell.ScrollHideBarController

/** 帖子详情底部工具条随滚隐显状态：复用 [ScrollHideBarController]，不隐藏 IME，减动效按方向直接显隐。 */
@Stable
class ThreadBottomToolbarScrollState internal constructor(
    scope: CoroutineScope,
    isReducedMotion: () -> Boolean,
    private val externalForceVisible: () -> Boolean,
) {
    private var isJumpBarFocused by mutableStateOf(false)
    private var isMoreMenuExpanded by mutableStateOf(false)

    val isForceVisible: Boolean get() = externalForceVisible() || isJumpBarFocused || isMoreMenuExpanded

    private val controller = ScrollHideBarController(
        scope = scope,
        isReducedMotion = isReducedMotion,
        snapByDirectionOnReducedMotion = true,
        canScrollHide = { !isForceVisible },
    )

    val maxHiddenOffsetPx: Float get() = controller.maxHiddenOffsetPx
    val hiddenOffsetPx: Float get() = controller.hiddenOffsetPx
    val hiddenFraction: Float get() = controller.hiddenFraction
    val isFullyHidden: Boolean get() = controller.isFullyHidden
    val nestedScrollConnection: NestedScrollConnection get() = controller.nestedScrollConnection

    fun show(immediate: Boolean = false) = controller.show(immediate)
    internal fun syncMaxOffset(newMaxHiddenOffsetPx: Float) = controller.syncMaxOffset(newMaxHiddenOffsetPx)
    internal fun setJumpBarFocused(focused: Boolean) { isJumpBarFocused = focused }
    internal fun setMoreMenuExpanded(expanded: Boolean) { isMoreMenuExpanded = expanded }

    fun visibleClearanceAboveSafeAreaDp(density: Density): Dp {
        val visiblePx = with(density) { (ThreadBottomToolbarHeight + ThreadBottomToolbarBottomGap).toPx() } - hiddenOffsetPx
        return with(density) { visiblePx.coerceAtLeast(0f).toDp() }
    }
}

internal fun isThreadListAtEndOrShort(listState: LazyListState): Boolean {
    val layoutInfo = listState.layoutInfo
    val total = layoutInfo.totalItemsCount
    val last = layoutInfo.visibleItemsInfo.lastOrNull()
    return total == 0 || !listState.canScrollForward ||
        (last != null && last.index == total - 1 && last.offset + last.size <= layoutInfo.viewportEndOffset)
}

@Composable
internal fun rememberThreadBottomToolbarScrollState(
    key: Any?,
    forceVisible: () -> Boolean,
): ThreadBottomToolbarScrollState {
    val scope = rememberHiMotionCoroutineScope()
    val reducedMotion by rememberUpdatedState(HiTheme.isReducedMotion)
    val latestForceVisible by rememberUpdatedState(forceVisible)
    return remember(key, scope) {
        ThreadBottomToolbarScrollState(scope, { reducedMotion }, { latestForceVisible() })
    }
}

@Composable
internal fun rememberTouchExplorationEnabledState(): State<Boolean> {
    val context = LocalContext.current
    val am = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    val state = remember(am) { mutableStateOf(am?.isTouchExplorationEnabled == true) }
    DisposableEffect(am) {
        if (am == null) return@DisposableEffect onDispose {}
        state.value = am.isTouchExplorationEnabled
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { state.value = it }
        am.addTouchExplorationStateChangeListener(listener)
        onDispose { am.removeTouchExplorationStateChangeListener(listener) }
    }
    return state
}
