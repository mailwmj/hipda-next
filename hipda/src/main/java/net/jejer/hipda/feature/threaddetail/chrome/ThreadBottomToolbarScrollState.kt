package net.jejer.hipda.feature.threaddetail.chrome

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import net.jejer.hipda.ui.shell.ScrollHideBarController

/** 计算工具条超出底部安全区的可见高度（供 Snackbar 连续避让，全隐时归零落至安全区上方 8dp）。 */
internal fun ScrollHideBarController.visibleToolbarClearanceDp(density: Density): Dp = with(density) {
    ((ThreadBottomToolbarHeight + ThreadBottomToolbarBottomGap).toPx() - hiddenOffsetPx).coerceAtLeast(0f).toDp()
}

internal fun isThreadListAtEndOrShort(listState: LazyListState): Boolean {
    val layoutInfo = listState.layoutInfo
    val total = layoutInfo.totalItemsCount
    val last = layoutInfo.visibleItemsInfo.lastOrNull()
    return total == 0 || !listState.canScrollForward ||
        (last != null && last.index == total - 1 && last.offset + last.size <= layoutInfo.viewportEndOffset)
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
