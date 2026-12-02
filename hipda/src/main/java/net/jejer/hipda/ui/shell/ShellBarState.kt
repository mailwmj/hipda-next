package net.jejer.hipda.ui.shell

import androidx.compose.animation.core.animate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope

private const val OffsetSnapEpsilonPx: Float = 0.5f

/** 底部浮栏随滚动跟手隐显与 50% 吸附控制器（`product-design.md` §6.3「栏随滚动」），不内置键盘隐藏策略。 */
@Stable
class ScrollHideBarController(
    private val scope: CoroutineScope,
    private val isReducedMotion: () -> Boolean,
    private val snapByDirectionOnReducedMotion: Boolean = false,
    private val canScrollHide: () -> Boolean = { true },
) {
    var maxHiddenOffsetPx: Float by mutableFloatStateOf(0f)
        private set
    var hiddenOffsetPx: Float by mutableFloatStateOf(0f)
        private set
    val hiddenFraction: Float
        get() = if (maxHiddenOffsetPx > 0f) (hiddenOffsetPx / maxHiddenOffsetPx).coerceIn(0f, 1f) else 0f
    val isFullyHidden: Boolean
        get() = maxHiddenOffsetPx > 0f && hiddenOffsetPx >= maxHiddenOffsetPx - OffsetSnapEpsilonPx

    private var settleJob: Job? = null
    private var currentVelocity: Float = 0f

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (maxHiddenOffsetPx <= 0f || !canScrollHide()) return Offset.Zero
            if (available.y != 0f) cancelSettle()
            return Offset.Zero
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (maxHiddenOffsetPx <= 0f || !canScrollHide()) return Offset.Zero
            // 仅内容实际向下滚动（consumed.y < 0）隐藏；向上滚动含触顶剩余量，随时可拉回。
            val scrollUp = if (consumed.y > 0f || available.y > 0f) {
                consumed.y.coerceAtLeast(0f) + available.y.coerceAtLeast(0f)
            } else {
                0f
            }
            val deltaY = if (scrollUp > 0f) scrollUp else consumed.y
            if (deltaY != 0f) {
                cancelSettle()
                hiddenOffsetPx = if (snapByDirectionOnReducedMotion && isReducedMotion()) {
                    if (deltaY < 0f) maxHiddenOffsetPx else 0f
                } else {
                    (hiddenOffsetPx - deltaY).coerceIn(0f, maxHiddenOffsetPx)
                }
            }
            return Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (maxHiddenOffsetPx > 0f && canScrollHide()) {
                animateOffsetTo(if (hiddenOffsetPx > maxHiddenOffsetPx * 0.5f) maxHiddenOffsetPx else 0f)
            }
            return Velocity.Zero
        }
    }

    fun show() {
        if (maxHiddenOffsetPx > 0f) animateOffsetTo(0f)
    }

    fun hideImmediate() {
        cancelSettle()
        hiddenOffsetPx = maxHiddenOffsetPx
    }

    fun syncMaxOffset(newMaxHiddenOffsetPx: Float, preserveHidden: Boolean = false) {
        val clampedMax = newMaxHiddenOffsetPx.coerceAtLeast(0f)
        val oldMax = maxHiddenOffsetPx
        if (clampedMax != oldMax) {
            maxHiddenOffsetPx = clampedMax
            when {
                clampedMax == 0f -> { cancelSettle(); hiddenOffsetPx = 0f }
                preserveHidden || (oldMax > 0f && hiddenOffsetPx >= oldMax - OffsetSnapEpsilonPx && settleJob == null) -> hiddenOffsetPx = clampedMax
                else -> hiddenOffsetPx = hiddenOffsetPx.coerceIn(0f, clampedMax)
            }
        }
    }

    private fun animateOffsetTo(target: Float) {
        val clamped = target.coerceIn(0f, maxHiddenOffsetPx)
        val velocity = currentVelocity
        cancelSettle(resetVelocity = false)
        if (isReducedMotion() || abs(hiddenOffsetPx - clamped) < OffsetSnapEpsilonPx) {
            hiddenOffsetPx = clamped
            currentVelocity = 0f
            return
        }
        val start = hiddenOffsetPx
        settleJob = scope.launch {
            try {
                animate(
                    initialValue = start,
                    targetValue = clamped,
                    initialVelocity = velocity,
                    animationSpec = HiMotion.spatialDefault(visibilityThreshold = OffsetSnapEpsilonPx),
                ) { value, vel ->
                    hiddenOffsetPx = value.coerceIn(0f, maxHiddenOffsetPx)
                    currentVelocity = vel
                }
                hiddenOffsetPx = clamped
            } finally {
                if (settleJob == coroutineContext[Job]) {
                    currentVelocity = 0f
                    settleJob = null
                }
            }
        }
    }

    private fun cancelSettle(resetVelocity: Boolean = true) {
        settleJob?.cancel()
        settleJob = null
        if (resetVelocity) currentVelocity = 0f
    }
}

/** 自适应外壳底部导航栏滚动显隐状态（复用 [ScrollHideBarController]，键盘可见时 0ms 全隐）。 */
@Stable
class ShellBarState internal constructor(
    scope: CoroutineScope,
    isReducedMotion: () -> Boolean,
) {
    private var isImeHidden: Boolean = false
    private val controller = ScrollHideBarController(scope, isReducedMotion, canScrollHide = { !isImeHidden })

    val maxHiddenOffsetPx: Float get() = controller.maxHiddenOffsetPx
    val hiddenOffsetPx: Float get() = controller.hiddenOffsetPx
    val hiddenFraction: Float get() = controller.hiddenFraction
    val nestedScrollConnection: NestedScrollConnection get() = controller.nestedScrollConnection

    fun show() {
        if (isImeHidden || maxHiddenOffsetPx <= 0f) return
        controller.show()
    }

    internal fun syncLayout(newMaxHiddenOffsetPx: Float, imeVisible: Boolean) {
        controller.syncMaxOffset(newMaxHiddenOffsetPx, preserveHidden = isImeHidden)
        if (imeVisible) {
            isImeHidden = true
            controller.hideImmediate()
        } else if (isImeHidden) {
            isImeHidden = false
            show()
        }
    }
}

/** 创建并记住绑定当前动效时长缩放的 [ScrollHideBarController]。 */
@Composable
fun rememberScrollHideBarController(
    key: Any? = Unit,
    snapByDirectionOnReducedMotion: Boolean = false,
    canScrollHide: () -> Boolean = { true },
): ScrollHideBarController {
    val scope = rememberHiMotionCoroutineScope()
    val reducedMotion by rememberUpdatedState(HiTheme.isReducedMotion)
    val latestCanScrollHide by rememberUpdatedState(canScrollHide)
    return remember(key, scope) {
        ScrollHideBarController(scope, { reducedMotion }, snapByDirectionOnReducedMotion) { latestCanScrollHide() }
    }
}

/** 创建并记住绑定当前动效时长缩放的 [ShellBarState]。 */
@Composable
fun rememberShellBarState(): ShellBarState {
    val scope = rememberHiMotionCoroutineScope()
    val reducedMotion by rememberUpdatedState(HiTheme.isReducedMotion)
    return remember(scope) { ShellBarState(scope = scope, isReducedMotion = { reducedMotion }) }
}
