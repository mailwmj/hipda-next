package net.jejer.hipda.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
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

/** 屏幕内部右滑共享门控常量与松手提交判定（U29 整屏右滑返回与 U30 侧栏浮层拉出共用）。 */
const val INTERIOR_RIGHT_SWIPE_DIRECTION_RATIO: Float = 2f
const val INTERIOR_RIGHT_SWIPE_COMMIT_PROGRESS: Float = 0.5f
val INTERIOR_RIGHT_SWIPE_FLING_VELOCITY_THRESHOLD: Dp = 600.dp
private const val SIDEBAR_ANIM_THRESHOLD: Float = 0.001f
private const val DRAG_NONE = 0
private const val DRAG_OPEN = 1
private const val DRAG_DISMISS = -1

fun shouldCommitInteriorRightSwipe(
    progress: Float,
    velocityXPxPerSec: Float,
    flingVelocityThresholdPxPerSec: Float,
): Boolean = progress >= INTERIOR_RIGHT_SWIPE_COMMIT_PROGRESS ||
    (progress > 0f && velocityXPxPerSec >= flingVelocityThresholdPxPerSec)

/**
 * 屏幕内部右滑共用修饰符（U29 / U30）：仅排除系统左缘手势 inset 区；
 * 锁定前走 `Main` 通道让子横向控件优先，锁定后切 `Initial` 并通过 `try/finally` 配对收尾。
 */
fun <T : Any> Modifier.interiorRightSwipe(
    enabled: Boolean,
    getTravelDistancePx: (containerWidthPx: Float) -> Float,
    getRootOffsetXPx: () -> Float,
    getSystemGestureLeftPx: () -> Float,
    onStart: (x: Float, y: Float, initialProgress: Float) -> T?,
    onProgress: (T, x: Float, y: Float, progress: Float) -> Unit,
    onRelease: (T, shouldCommit: Boolean, velocityXPxPerSec: Float) -> Unit,
    onCancel: (T) -> Unit,
): Modifier = if (!enabled) this else pointerInput(Unit) {
    val touchSlop = viewConfiguration.touchSlop
    val flingThresholdPx = INTERIOR_RIGHT_SWIPE_FLING_VELOCITY_THRESHOLD.toPx()
    val maxVel = Velocity(viewConfiguration.maximumFlingVelocity, viewConfiguration.maximumFlingVelocity)
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        val systemLeftPx = getSystemGestureLeftPx()
        if (systemLeftPx > 0f && getRootOffsetXPx() + down.position.x < systemLeftPx) return@awaitEachGesture
        val tracker = VelocityTracker().apply { addPointerInputChange(down) }
        var token: T? = null
        var activeTravelPx = 0f
        var settled = false
        var lastProgress = 0f
        try {
            while (true) {
                val event = awaitPointerEvent(if (token != null) PointerEventPass.Initial else PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val active = token
                if (active == null) {
                    if (change.isConsumed || !change.pressed || event.changes.count { it.pressed } > 1) break
                    tracker.addPointerInputChange(change)
                    val dx = change.position.x - down.position.x
                    val dy = abs(change.position.y - down.position.y)
                    if (abs(dx) <= touchSlop && dy <= touchSlop) continue
                    if (dx <= touchSlop || dx <= INTERIOR_RIGHT_SWIPE_DIRECTION_RATIO * dy) break
                    val travelPx = getTravelDistancePx(size.width.toFloat())
                    if (travelPx <= 0f) break
                    val initialProgress = (dx / travelPx).coerceIn(0f, 1f)
                    token = onStart(change.position.x, change.position.y, initialProgress) ?: break
                    activeTravelPx = travelPx
                    lastProgress = initialProgress
                    change.consume()
                } else {
                    if (change.isConsumed) break
                    tracker.addPointerInputChange(change)
                    change.consume()
                    lastProgress = ((change.position.x - down.position.x) / activeTravelPx).coerceIn(0f, 1f)
                    if (!change.pressed) {
                        settled = true
                        val velocityX = tracker.calculateVelocity(maxVel).x
                        onRelease(active, shouldCommitInteriorRightSwipe(lastProgress, velocityX, flingThresholdPx), velocityX)
                        break
                    }
                    onProgress(active, change.position.x, change.position.y, lastProgress)
                }
            }
        } finally {
            if (!settled) token?.let(onCancel)
        }
    }
}

fun canShowModalSidebar(
    paneLayout: ShellPaneLayout,
    selected: ShellDestination,
    allowNarrowModalSidebar: Boolean,
    isFullScreen: Boolean,
    hideBottomNavigation: Boolean,
): Boolean = !isFullScreen && when {
    paneLayout.isSidebar -> !paneLayout.canToggleSidebarPermanent
    !paneLayout.hasDetailPane -> allowNarrowModalSidebar && !hideBottomNavigation
    else -> allowNarrowModalSidebar && selected == ShellDestination.Forum
}

fun isSidebarModalSwipeOpenEnabled(
    canShowModalSidebar: Boolean,
    isModalDrawerOpen: Boolean,
    isSecondaryPage: Boolean,
    hasOtherOverlay: Boolean,
): Boolean = canShowModalSidebar && !isModalDrawerOpen && !isSecondaryPage && !hasOtherOverlay

@Composable
internal fun rememberSidebarModalDragController(initialOpen: Boolean): SidebarModalDragController {
    val scope = rememberHiMotionCoroutineScope()
    return remember(scope) { SidebarModalDragController(scope, initialOpen) }
}

/** 240dp 侧栏浮层开合与跟手拖拽统一控制器（`lesson.md` L45：拖拽同步 state，松手走 `Animatable` + `try/finally`）。 */
@Stable
internal class SidebarModalDragController(
    private val scope: CoroutineScope,
    initialOpen: Boolean,
) {
    private val anim = Animatable(if (initialOpen) 1f else 0f)
    private var activeAnimJob: Job? = null
    private var animGeneration = 0
    private var targetOpen = initialOpen
    private var dragMode = DRAG_NONE

    var progress by mutableFloatStateOf(if (initialOpen) 1f else 0f)
        private set
    var isMounted by mutableStateOf(initialOpen)
        private set

    private fun stopAnimation() {
        animGeneration++
        activeAnimJob?.cancel()
        activeAnimJob = null
    }

    fun scrubOpen(newProgress: Float) {
        if (dragMode != DRAG_OPEN) {
            stopAnimation()
            dragMode = DRAG_OPEN
            targetOpen = false
            isMounted = true
        }
        progress = newProgress.coerceIn(0f, 1f)
    }

    fun dragDismissBy(deltaProgress: Float) {
        if (!targetOpen) return
        if (dragMode != DRAG_DISMISS) {
            stopAnimation()
            dragMode = DRAG_DISMISS
        }
        progress = (progress + deltaProgress).coerceIn(0f, 1f)
    }

    fun finishDismissDrag(dismiss: Boolean, reducedMotion: Boolean, velocityProgress: Float): Boolean {
        if (dragMode != DRAG_DISMISS || !targetOpen) return false
        settleTo(!dismiss, reducedMotion, velocityProgress, reboundSnap = !dismiss)
        return dismiss
    }

    fun cancelOpenScrub(reducedMotion: Boolean, velocityProgress: Float) {
        if (dragMode == DRAG_OPEN) settleTo(false, reducedMotion, velocityProgress)
    }

    fun syncTargetOpen(open: Boolean, reducedMotion: Boolean) {
        if (open != targetOpen) settleTo(open, reducedMotion, 0f)
    }

    fun settleTo(open: Boolean, reducedMotion: Boolean, velocityProgress: Float, reboundSnap: Boolean = false) {
        val start = progress
        stopAnimation()
        dragMode = DRAG_NONE
        targetOpen = open
        val target = if (open) 1f else 0f
        if (reducedMotion || abs(start - target) <= SIDEBAR_ANIM_THRESHOLD) {
            progress = target
            isMounted = open
            return
        }
        val spec = when {
            reboundSnap -> HiMotion.spatialSnap(SIDEBAR_ANIM_THRESHOLD)
            open -> HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD)
            else -> HiMotion.exit(HiMotion.spatialDefault(SIDEBAR_ANIM_THRESHOLD))
        }
        val velocity = if (open) velocityProgress.coerceAtLeast(0f) else velocityProgress.coerceAtMost(0f)
        isMounted = true
        val gen = ++animGeneration
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                anim.snapTo(start)
                anim.animateTo(target, spec, velocity) { progress = value.coerceIn(0f, 1f) }
            } finally {
                if (animGeneration == gen) {
                    activeAnimJob = null
                    progress = target
                    isMounted = open
                }
            }
        }
        if (job.isActive) activeAnimJob = job
    }
}
