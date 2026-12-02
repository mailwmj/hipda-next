package net.jejer.hipda.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.*
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope

/** 方向门控：水平向右位移须严格大于竖向位移的 2 倍（`|dx| > 2|dy|`，防竖向与斜向误触发）。 */
const val SIDEBAR_SWIPE_OPEN_DIRECTION_RATIO: Float = 2f
/** 松手展开阈值（以 240dp 浮层宽度计 ≥ 50%）。 */
const val SIDEBAR_SWIPE_OPEN_COMMIT_PROGRESS: Float = 0.5f
/** 松手展开的向右甩动速度阈值（600 dp/s，与 U29 一致）。 */
val SIDEBAR_SWIPE_OPEN_FLING_VELOCITY_THRESHOLD: Dp = 600.dp
/** 无系统手势 inset 时仍排除的最左屏幕边缘宽度（防屏幕左缘误触）。 */
val SIDEBAR_SWIPE_OPEN_MIN_EDGE_EXCLUSION: Dp = 16.dp
private const val SIDEBAR_ANIM_THRESHOLD: Float = 0.001f

/** 纯函数判定当前布局与状态下是否允许弹出 240dp 侧栏浮层。 */
fun canShowModalSidebar(
    paneLayout: ShellPaneLayout,
    selected: ShellDestination,
    allowNarrowModalSidebar: Boolean,
    isFullScreen: Boolean = false,
    hideBottomNavigation: Boolean = false,
): Boolean = !isFullScreen && when {
    paneLayout.isSidebar -> !paneLayout.canToggleSidebarPermanent
    !paneLayout.hasDetailPane -> allowNarrowModalSidebar && !hideBottomNavigation
    else -> allowNarrowModalSidebar && selected == ShellDestination.Forum
}

/** 纯函数判定当前是否启用根页面屏幕内部右滑拉出 240dp 侧栏浮层（与 U29 二级页右滑返回互斥，≥ 840dp 常驻侧栏恒为假）。 */
fun isSidebarModalSwipeOpenEnabled(
    paneLayout: ShellPaneLayout,
    selected: ShellDestination,
    allowNarrowModalSidebar: Boolean,
    isFullScreen: Boolean = false,
    isSecondaryPage: Boolean = false,
    isModalDrawerOpen: Boolean = false,
    hasOtherOverlay: Boolean = false,
): Boolean = canShowModalSidebar(paneLayout, selected, allowNarrowModalSidebar, isFullScreen, hideBottomNavigation = isSecondaryPage) &&
    !isModalDrawerOpen && !isSecondaryPage && !hasOtherOverlay

/** 纯函数判定右滑拉出松手后是否展开到底：展开 ≥ 50%，或存在正位移且向右速度达阈值。 */
fun shouldExpandModalSidebarOnRelease(progress: Float, velocityXPxPerSec: Float, flingVelocityThresholdPxPerSec: Float): Boolean =
    progress >= SIDEBAR_SWIPE_OPEN_COMMIT_PROGRESS || (progress > 0f && velocityXPxPerSec >= flingVelocityThresholdPxPerSec)

internal fun computeSidebarModalTranslationXPx(progress: Float, sheetWidthPx: Float): Float =
    -(1f - progress.coerceIn(0f, 1f)) * sheetWidthPx

internal fun computeSidebarModalScrimAlpha(progress: Float): Float =
    SidebarModalScrimAlpha * progress.coerceIn(0f, 1f)

@Composable
internal fun rememberSidebarModalDragController(initialOpen: Boolean = false): SidebarModalDragController {
    val scope = rememberHiMotionCoroutineScope()
    return remember(scope) { SidebarModalDragController(scope, initialOpen) }
}

/** 240dp 侧栏浮层开合与跟手拖拽统一控制器（遵守 `lesson.md` L45：拖拽同步 state，松手走 `Animatable` + `try/finally`）。 */
@Stable
internal class SidebarModalDragController(private val scope: CoroutineScope, initialOpen: Boolean = false) {
    private val anim = Animatable(if (initialOpen) 1f else 0f)
    private var activeAnimJob: Job? = null
    private var targetOpen = initialOpen
    private var scrubbingOpen = false
    private var scrubbingDismiss = false

    var progress by mutableFloatStateOf(if (initialOpen) 1f else 0f); private set
    var isMounted by mutableStateOf(initialOpen); private set

    private fun stopAnimation() {
        val prev = activeAnimJob; activeAnimJob = null; prev?.cancel()
        if (anim.isRunning && scope.isActive) scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.stop() }
    }

    fun scrubOpen(newProgress: Float) {
        if (!scrubbingOpen) { stopAnimation(); scrubbingOpen = true; scrubbingDismiss = false; targetOpen = false; isMounted = true }
        progress = newProgress.coerceIn(0f, 1f)
    }

    fun finishOpenScrub(open: Boolean, reducedMotion: Boolean, velocityPxPerSec: Float, sheetWidthPx: Float) {
        scrubbingOpen = false; targetOpen = open
        val vel = if (sheetWidthPx > 0f) velocityPxPerSec / sheetWidthPx else 0f
        if (open) settle(1f, HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD), reducedMotion, vel.coerceAtLeast(0f))
        else settle(0f, HiMotion.exit(HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD)), reducedMotion, vel.coerceAtMost(0f))
    }

    fun snapOpen() { stopAnimation(); scrubbingOpen = false; scrubbingDismiss = false; targetOpen = true; progress = 1f; isMounted = true }

    fun beginDismissDrag() { if (targetOpen) { stopAnimation(); scrubbingOpen = false; scrubbingDismiss = true } }

    fun dragDismissBy(deltaPx: Float, sheetWidthPx: Float) {
        if (!targetOpen || sheetWidthPx <= 0f) return
        if (!scrubbingDismiss) beginDismissDrag()
        progress = (progress + deltaPx / sheetWidthPx).coerceIn(0f, 1f)
    }

    fun endDismissDrag(velocityPxPerSec: Float, sheetWidthPx: Float, reducedMotion: Boolean, dismissFraction: Float, dismissVelocityPxPerSec: Float, onDismiss: () -> Unit) {
        if (!scrubbingDismiss || !targetOpen) return
        scrubbingDismiss = false
        val vel = if (sheetWidthPx > 0f) velocityPxPerSec / sheetWidthPx else 0f
        if (progress < 1f - dismissFraction || velocityPxPerSec < dismissVelocityPxPerSec) {
            targetOpen = false
            settle(0f, HiMotion.exit(HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD)), reducedMotion, vel.coerceAtMost(0f))
            onDismiss()
        } else {
            settle(1f, HiMotion.spatialSnap(SIDEBAR_ANIM_THRESHOLD), reducedMotion, vel.coerceAtLeast(0f))
        }
    }

    fun syncTargetOpen(open: Boolean, reducedMotion: Boolean) {
        if (open == targetOpen) {
            if (open && !isMounted) settle(1f, HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD), reducedMotion, 0f)
            return
        }
        scrubbingOpen = false; scrubbingDismiss = false; targetOpen = open
        val spec = if (open) HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD) else HiMotion.exit(HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD))
        settle(if (open) 1f else 0f, spec, reducedMotion, 0f)
    }

    fun resetImmediate() { stopAnimation(); scrubbingOpen = false; scrubbingDismiss = false; targetOpen = false; progress = 0f; isMounted = false }

    private fun settle(target: Float, spec: AnimationSpec<Float>, reducedMotion: Boolean, initialVelocity: Float) {
        val start = progress.coerceIn(0f, 1f); stopAnimation()
        val keepMounted = target >= 1f
        if (reducedMotion || !scope.isActive || abs(start - target) <= SIDEBAR_ANIM_THRESHOLD) {
            progress = target; isMounted = keepMounted; return
        }
        isMounted = true
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val self = coroutineContext[Job]; var completed = false
            try {
                anim.snapTo(start)
                anim.animateTo(targetValue = target, animationSpec = spec, initialVelocity = initialVelocity) { progress = value.coerceIn(0f, 1f) }
                completed = true; progress = target; isMounted = keepMounted
            } finally {
                if (activeAnimJob === self) { activeAnimJob = null; if (!completed) { progress = target; isMounted = keepMounted } }
            }
        }
        if (job.isActive) activeAnimJob = job
    }
}

/** 根页面屏幕内部右滑跟手拉出 240dp 侧栏浮层修饰符：`Main` 通道让子横向控件优先，排除系统手势边缘区。 */
internal fun Modifier.sidebarModalSwipeOpen(
    enabled: Boolean,
    controller: SidebarModalDragController,
    getSheetWidthPx: () -> Float,
    getRootOffsetXPx: () -> Float,
    getSystemGestureLeftPx: () -> Float,
    getReducedMotion: () -> Boolean,
    onCommitOpen: () -> Unit,
): Modifier = if (!enabled) this else pointerInput(controller) {
    val touchSlop = viewConfiguration.touchSlop
    val minEdgePx = SIDEBAR_SWIPE_OPEN_MIN_EDGE_EXCLUSION.toPx()
    val flingThresholdPx = SIDEBAR_SWIPE_OPEN_FLING_VELOCITY_THRESHOLD.toPx()
    val maxVel = Velocity(viewConfiguration.maximumFlingVelocity, viewConfiguration.maximumFlingVelocity)
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        if (getRootOffsetXPx() + down.position.x < maxOf(getSystemGestureLeftPx(), minEdgePx)) return@awaitEachGesture
        val tracker = VelocityTracker().apply { addPointerInputChange(down) }
        var locked = false; var lockedReduced = false; var settled = false; var lastProgress = 0f
        try {
            while (true) {
                val event = awaitPointerEvent(if (locked) PointerEventPass.Initial else PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!locked) {
                    if (change.isConsumed || !change.pressed || event.changes.count { it.pressed } > 1) break
                    tracker.addPointerInputChange(change)
                    val dx = change.position.x - down.position.x; val absDx = abs(dx); val absDy = abs(change.position.y - down.position.y)
                    if (dx < -touchSlop || ((absDy > touchSlop || absDx > touchSlop) && absDx <= SIDEBAR_SWIPE_OPEN_DIRECTION_RATIO * absDy)) break
                    if (dx <= touchSlop || dx <= SIDEBAR_SWIPE_OPEN_DIRECTION_RATIO * absDy) continue
                    val sheetW = getSheetWidthPx(); if (sheetW <= 0f) break
                    locked = true; lockedReduced = getReducedMotion(); change.consume()
                    lastProgress = (dx / sheetW).coerceIn(0f, 1f)
                    if (!lockedReduced) { controller.scrubOpen(lastProgress); Snapshot.sendApplyNotifications() }
                } else {
                    if (change.isConsumed) break
                    tracker.addPointerInputChange(change); change.consume()
                    val sheetW = getSheetWidthPx()
                    if (sheetW > 0f) lastProgress = ((change.position.x - down.position.x) / sheetW).coerceIn(0f, 1f)
                    if (!change.pressed) {
                        settled = true
                        val vx = tracker.calculateVelocity(maxVel).x.takeIf { it.isFinite() } ?: 0f
                        if (shouldExpandModalSidebarOnRelease(lastProgress, vx, flingThresholdPx)) {
                            if (lockedReduced) controller.snapOpen() else controller.finishOpenScrub(true, getReducedMotion(), vx, sheetW)
                            onCommitOpen()
                        } else if (!lockedReduced) controller.finishOpenScrub(false, getReducedMotion(), vx, sheetW)
                        Snapshot.sendApplyNotifications(); break
                    }
                    if (!lockedReduced) { controller.scrubOpen(lastProgress); Snapshot.sendApplyNotifications() }
                }
            }
        } finally {
            if (locked && !settled && !lockedReduced) controller.finishOpenScrub(false, getReducedMotion(), 0f, getSheetWidthPx())
        }
    }
}
