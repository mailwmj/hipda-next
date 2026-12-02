package net.jejer.hipda.feature.app

import android.annotation.SuppressLint
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.jejer.hipda.ui.designsystem.motion.HiMotion

/** 方向门控：水平向右位移须严格大于竖向位移的 2 倍（`|dx| > 2|dy|`，防竖向与斜向误触发）。 */
const val SINGLE_PANE_SWIPE_BACK_DIRECTION_RATIO: Float = 2f

/** 松手提交返回的位移进度阈值（以容器宽度计 ≥ 50%）。 */
const val SINGLE_PANE_SWIPE_BACK_COMMIT_PROGRESS: Float = 0.5f

/** 松手提交返回的向右甩动速度阈值（600 dp/s：低于慢速 30% 拖拽，高于轻甩快速松手）。 */
val SINGLE_PANE_SWIPE_BACK_FLING_VELOCITY_THRESHOLD: Dp = 600.dp

/** 预测性返回最大缩放下限（进度 1.0 时缩至 0.9，进度 0.5 时恰好为 0.95）。 */
const val SINGLE_PANE_PREDICTIVE_MIN_SCALE: Float = 0.9f

/** 跟手阶段当前页随进度向右平移的容器宽度比例（提交退场时平滑衔接滑出至全宽）。 */
const val SINGLE_PANE_PREDICTIVE_MAX_TRANSLATION_FRACTION: Float = 0.30f

/** 跟手与退场阶段上一层页面的左侧视差比例（product-design.md §6.3：旧页面退让 1/4 宽度）。 */
const val SINGLE_PANE_UNDERLAY_PARALLAX_FRACTION: Float = 0.25f

/** 上一层页面初始压暗透明度（随进度增至 1.0 线性清零）。 */
const val SINGLE_PANE_UNDERLAY_SCRIM_ALPHA: Float = 0.16f

/** 跟手阶段当前页圆角上限（对齐 `HiShapeTokens.Large` = 20dp）。 */
val SINGLE_PANE_PREDICTIVE_CORNER_RADIUS: Dp = 20.dp

/** 跟手阶段当前页阴影高度上限。 */
val SINGLE_PANE_PREDICTIVE_SHADOW_ELEVATION: Dp = 12.dp

private const val EXIT_FADE_START_PROGRESS: Float = 0.7f
private const val ANIM_VISIBILITY_THRESHOLD: Float = 0.001f

@Immutable
internal data class SinglePaneBackTransform(
    val topScale: Float,
    val topTranslationX: Float,
    val topAlpha: Float,
    val topCornerFraction: Float,
    val underlayTranslationX: Float,
    val underlayScrimAlpha: Float,
)

/** 纯函数判定松手时是否应提交返回：进度 ≥ 0.5，或存在正向右位移且向右速度达到阈值。 */
internal fun shouldCommitSinglePaneSwipeBack(
    progress: Float,
    velocityXPxPerSec: Float,
    flingVelocityThresholdPxPerSec: Float,
): Boolean {
    if (!progress.isFinite()) return false
    val safeVel = if (velocityXPxPerSec.isFinite()) velocityXPxPerSec else 0f
    return progress >= SINGLE_PANE_SWIPE_BACK_COMMIT_PROGRESS || (progress > 0f && safeVel >= flingVelocityThresholdPxPerSec)
}

/** 纯函数按跟手进度与退场进度计算单栏返回双层几何变换（确保 `scrubProgress = 0.5` 时缩放为 `0.95` 且提交零跳变）。 */
internal fun computeSinglePaneBackTransform(
    scrubProgress: Float,
    exitProgress: Float,
    containerWidthPx: Float,
): SinglePaneBackTransform {
    val p = scrubProgress.coerceIn(0f, 1f)
    val e = exitProgress.coerceIn(0f, 1f)
    val effectiveP = p + (1f - p) * e
    val scrubTx = containerWidthPx * SINGLE_PANE_PREDICTIVE_MAX_TRANSLATION_FRACTION * p
    val topAlpha = if (e <= EXIT_FADE_START_PROGRESS) 1f else (1f - (e - EXIT_FADE_START_PROGRESS) / (1f - EXIT_FADE_START_PROGRESS)).coerceIn(0f, 1f)
    return SinglePaneBackTransform(
        topScale = 1f - (1f - SINGLE_PANE_PREDICTIVE_MIN_SCALE) * effectiveP,
        topTranslationX = scrubTx + (containerWidthPx - scrubTx) * e,
        topAlpha = topAlpha,
        topCornerFraction = effectiveP,
        underlayTranslationX = -containerWidthPx * SINGLE_PANE_UNDERLAY_PARALLAX_FRACTION * (1f - effectiveP),
        underlayScrimAlpha = SINGLE_PANE_UNDERLAY_SCRIM_ALPHA * (1f - effectiveP),
    )
}

internal enum class SinglePaneBackPhase { Idle, Scrubbing, Cancelling, Committing }

@Immutable
internal data class SinglePaneBackSnapshot<S : Any>(
    val anchorSlotKey: Any,
    val companionSlot: S,
    val companionState: NextAppState,
)

/**
 * 单栏预测性返回跟手动画控制器（系统边缘返回与整屏右滑共用，遵守 `lesson.md` L45）：
 * 跟手阶段同步写 `scrubProgress`；取消走 `HiMotion.spatialSnap()`，提交退场走 `HiMotion.exit(HiMotion.spatialDefault())`。
 */
@Stable
internal class SinglePanePredictiveBackController<S : Any>(private val scope: CoroutineScope) {
    private val settleAnim = Animatable(0f)
    private var activeAnimJob: Job? = null

    var phase by mutableStateOf(SinglePaneBackPhase.Idle)
        private set
    var scrubProgress by mutableFloatStateOf(0f)
        private set
    var exitProgress by mutableFloatStateOf(0f)
        private set
    var snapshot by mutableStateOf<SinglePaneBackSnapshot<S>?>(null)
        private set

    private fun stopAnimation() {
        activeAnimJob?.cancel()
        activeAnimJob = null
        if (settleAnim.isRunning && scope.isActive) scope.launch(start = CoroutineStart.UNDISPATCHED) { settleAnim.stop() }
    }

    fun onScrubStart(topKey: Any, underlaySlot: S, underlayState: NextAppState, progress: Float) {
        stopAnimation()
        snapshot = SinglePaneBackSnapshot(topKey, underlaySlot, underlayState)
        scrubProgress = progress.coerceIn(0f, 1f)
        exitProgress = 0f
        phase = SinglePaneBackPhase.Scrubbing
    }

    fun onScrubProgress(progress: Float) {
        if (phase == SinglePaneBackPhase.Scrubbing) scrubProgress = progress.coerceIn(0f, 1f)
    }

    fun cancelScrub(reducedMotion: Boolean) {
        if (phase != SinglePaneBackPhase.Scrubbing) return
        val start = scrubProgress
        stopAnimation()
        if (reducedMotion || !scope.isActive || start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        launchSettle(
            nextPhase = SinglePaneBackPhase.Cancelling,
            from = start,
            to = 0f,
            spec = HiMotion.spatialSnap(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD),
        ) { scrubProgress = it }
    }

    fun commitExit(exitingSlot: S, exitingState: NextAppState, targetSlotKey: Any, reducedMotion: Boolean) {
        val startProgress = scrubProgress.coerceIn(0f, 1f)
        stopAnimation()
        if (reducedMotion || !scope.isActive) { clearToIdle(); return }
        snapshot = SinglePaneBackSnapshot(targetSlotKey, exitingSlot, exitingState)
        scrubProgress = startProgress
        exitProgress = 0f
        launchSettle(
            nextPhase = SinglePaneBackPhase.Committing,
            from = 0f,
            to = 1f,
            spec = HiMotion.exit(HiMotion.spatialDefault(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD)),
        ) { exitProgress = it }
    }

    fun resetImmediate() {
        stopAnimation()
        clearToIdle()
    }

    private fun launchSettle(
        nextPhase: SinglePaneBackPhase,
        from: Float,
        to: Float,
        spec: AnimationSpec<Float>,
        onValue: (Float) -> Unit,
    ) {
        phase = nextPhase
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val self = coroutineContext[Job]
            try {
                settleAnim.snapTo(from)
                settleAnim.animateTo(targetValue = to, animationSpec = spec) { onValue(value.coerceIn(0f, 1f)) }
                clearToIdle()
            } finally {
                if (activeAnimJob === self) {
                    activeAnimJob = null
                    if (phase == nextPhase) clearToIdle()
                }
            }
        }
        if (job.isActive) activeAnimJob = job
    }

    private fun clearToIdle() {
        phase = SinglePaneBackPhase.Idle
        scrubProgress = 0f
        exitProgress = 0f
        snapshot = null
    }
}

/** 供单栏跟手预览底层与退场层隔离返回调度器，防止底层页面（如带 `PositionStack` 的帖子详情）劫持宿主 LIFO 返回栈。 */
@Composable
internal fun rememberInertBackDispatcherOwner(): InertBackDispatcherOwner {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return remember(lifecycle) { InertBackDispatcherOwner(lifecycle) }
}

internal class InertBackDispatcherOwner(override val lifecycle: Lifecycle) : OnBackPressedDispatcherOwner, NavigationEventDispatcherOwner {
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
    override val navigationEventDispatcher = NavigationEventDispatcher()
}

/**
 * 单栏二级页整屏右滑返回手势修饰符（U29）：
 * 未锁定时在 `PointerEventPass.Main` 监听让子横向控件优先；忽略系统边缘区起点；
 * 右滑过 `touchSlop` 且 `|dx| > 2|dy|` 后经 `OnBackPressedDispatcher` 喂给最上层返回处理者，每次手势至多提交或取消 1 次。
 */
@SuppressLint("VisibleForTests")
internal fun Modifier.singlePaneSwipeBack(
    enabled: Boolean,
    getDispatcher: () -> OnBackPressedDispatcher?,
    getRootOffsetXPx: () -> Float,
    getSystemGestureLeftPx: () -> Float,
): Modifier = if (!enabled) this else pointerInput(Unit) {
    val touchSlop = viewConfiguration.touchSlop
    val flingThresholdPx = SINGLE_PANE_SWIPE_BACK_FLING_VELOCITY_THRESHOLD.toPx()
    val maxVel = Velocity(viewConfiguration.maximumFlingVelocity, viewConfiguration.maximumFlingVelocity)
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        val systemLeftPx = getSystemGestureLeftPx()
        if (systemLeftPx > 0f && getRootOffsetXPx() + down.position.x < systemLeftPx) return@awaitEachGesture

        val tracker = VelocityTracker().apply { addPointerInputChange(down) }
        var dragging = false
        var settled = false
        var lastProgress = 0f
        try {
            while (true) {
                val event = awaitPointerEvent(if (dragging) PointerEventPass.Initial else PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!dragging) {
                    if (change.isConsumed || !change.pressed || event.changes.count { it.pressed } > 1) break
                    tracker.addPointerInputChange(change)
                    val dx = change.position.x - down.position.x
                    val absDx = abs(dx)
                    val absDy = abs(change.position.y - down.position.y)
                    if (dx < -touchSlop || ((absDy > touchSlop || absDx > touchSlop) && absDx <= SINGLE_PANE_SWIPE_BACK_DIRECTION_RATIO * absDy)) break
                    if (dx <= touchSlop || dx <= SINGLE_PANE_SWIPE_BACK_DIRECTION_RATIO * absDy) continue
                    val widthPx = size.width.toFloat()
                    if (widthPx <= 0f) break
                    val dispatcher = getDispatcher() ?: break
                    dragging = true
                    change.consume()
                    lastProgress = (dx / widthPx).coerceIn(0f, 1f)
                    dispatcher.dispatchOnBackStarted(BackEventCompat(change.position.x, change.position.y, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(change.position.x, change.position.y, lastProgress, BackEventCompat.EDGE_LEFT))
                } else {
                    if (change.isConsumed) break
                    tracker.addPointerInputChange(change)
                    change.consume()
                    val widthPx = size.width.toFloat()
                    if (widthPx > 0f) lastProgress = ((change.position.x - down.position.x) / widthPx).coerceIn(0f, 1f)
                    val dispatcher = getDispatcher()
                    if (!change.pressed) {
                        settled = true
                        val vx = tracker.calculateVelocity(maxVel).x
                        if (dispatcher != null) {
                            if (shouldCommitSinglePaneSwipeBack(lastProgress, vx, flingThresholdPx)) dispatcher.onBackPressed()
                            else dispatcher.dispatchOnBackCancelled()
                        }
                        break
                    }
                    dispatcher?.dispatchOnBackProgressed(BackEventCompat(change.position.x, change.position.y, lastProgress, BackEventCompat.EDGE_LEFT))
                }
            }
        } finally {
            if (dragging && !settled) getDispatcher()?.dispatchOnBackCancelled()
        }
    }
}
