package net.jejer.hipda.feature.app

import android.annotation.SuppressLint
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import kotlinx.coroutines.*
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.shell.interiorRightSwipe

/** 单栏微信式转场下层视差比例（progress 0 时左偏 1/3 容器宽，progress 1 时归零）。 */
const val SINGLE_PANE_UNDERLAY_PARALLAX_FRACTION: Float = 1f / 3f
/** 单栏微信式转场下层黑色暗层最大透明度（progress 0 时为 0.25，线性降至 progress 1 时的 0）。 */
const val SINGLE_PANE_UNDERLAY_SCRIM_ALPHA: Float = 0.25f
/** 单栏微信式转场顶页左缘向左投影宽度。 */
val SINGLE_PANE_EDGE_SHADOW_WIDTH: Dp = 8.dp
/** 单栏微信式转场顶页左缘投影最大透明度（随 progress 线性淡出至 0）。 */
const val SINGLE_PANE_EDGE_SHADOW_MAX_ALPHA: Float = 0.24f

private const val ANIM_VISIBILITY_THRESHOLD: Float = 0.001f

@Immutable
internal data class SinglePaneBackTransform(
    val topTranslationX: Float,
    val underlayTranslationX: Float,
    val underlayScrimAlpha: Float,
    val topEdgeShadowAlpha: Float,
)

/** 纯函数计算单栏微信式整页平移几何变换（跟手、非手势退场与二级页进入共用；顶页 1:1 不缩放无圆角不淡出）。 */
internal fun computeSinglePaneBackTransform(progress: Float, containerWidthPx: Float): SinglePaneBackTransform {
    val p = progress.coerceIn(0f, 1f)
    val w = containerWidthPx.coerceAtLeast(0f)
    val remaining = 1f - p
    return SinglePaneBackTransform(
        topTranslationX = w * p,
        underlayTranslationX = if (remaining == 0f || w == 0f) 0f else -w * SINGLE_PANE_UNDERLAY_PARALLAX_FRACTION * remaining,
        underlayScrimAlpha = SINGLE_PANE_UNDERLAY_SCRIM_ALPHA * remaining,
        topEdgeShadowAlpha = SINGLE_PANE_EDGE_SHADOW_MAX_ALPHA * remaining,
    )
}

internal enum class SinglePaneBackPhase { Idle, Scrubbing, Cancelling, Committing, Entering }

@Immutable
internal data class SinglePaneBackSnapshot(val anchorSlotKey: String, val companionSlotKey: String, val companionState: NextAppState)

internal class SinglePaneSlotTracker {
    var active: Boolean = false; private set
    var slotKey: String = ""; private set
    var depth: Int = 0; private set
    var state: NextAppState? = null; private set

    fun update(slotKey: String, depth: Int, state: NextAppState) {
        this.active = true; this.slotKey = slotKey; this.depth = depth; this.state = state
    }

    fun clear() { active = false; slotKey = ""; depth = 0; state = null }
}

/** 单栏微信式层级转场控制器（跟手、取消弹回、手势/非手势退场与进入二级页共用，遵守 `lesson.md` L45）。 */
@Stable
internal class SinglePanePredictiveBackController(private val scope: CoroutineScope) {
    private val settleAnim = Animatable(0f)
    private var activeAnimJob: Job? = null
    private var animGeneration = 0
    private var pendingSwipeVelocity: Float? = null

    var phase by mutableStateOf(SinglePaneBackPhase.Idle); private set
    var progress by mutableFloatStateOf(0f); private set
    var snapshot by mutableStateOf<SinglePaneBackSnapshot?>(null); private set

    private fun stopAnimation() {
        animGeneration++
        activeAnimJob?.cancel(); activeAnimJob = null
        if (settleAnim.isRunning && scope.isActive) scope.launch(start = CoroutineStart.UNDISPATCHED) { settleAnim.stop() }
    }

    fun onInteriorSwipeStarted() { pendingSwipeVelocity = null }
    fun onInteriorSwipeReleased(velocityProgressPerSec: Float) { pendingSwipeVelocity = velocityProgressPerSec }
    fun consumeSwipeVelocity(): Float = (pendingSwipeVelocity ?: 0f).also { pendingSwipeVelocity = null }
    fun scheduleSwipeVelocityCleanup() { if (pendingSwipeVelocity != null && scope.isActive) scope.launch { pendingSwipeVelocity = null } }

    fun interruptibleProgressFor(anchorKey: String, companionKey: String, phases: Set<SinglePaneBackPhase>, fallback: Float): Float {
        val snap = snapshot
        return if (phase in phases && snap != null && snap.anchorSlotKey == anchorKey && snap.companionSlotKey == companionKey) progress.coerceIn(0f, 1f) else fallback
    }

    fun onScrubStart(topKey: String, underlayKey: String, underlayState: NextAppState, initialProgress: Float) {
        stopAnimation()
        snapshot = SinglePaneBackSnapshot(topKey, underlayKey, underlayState)
        progress = initialProgress.coerceIn(0f, 1f); phase = SinglePaneBackPhase.Scrubbing
    }

    fun onScrubProgress(newProgress: Float) { if (phase == SinglePaneBackPhase.Scrubbing) progress = newProgress.coerceIn(0f, 1f) }

    fun cancelScrub(reducedMotion: Boolean, initialVelocity: Float = 0f) {
        if (phase != SinglePaneBackPhase.Scrubbing) return
        val start = progress.coerceIn(0f, 1f); stopAnimation()
        if (reducedMotion || !scope.isActive || start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        launchSettle(SinglePaneBackPhase.Cancelling, start, 0f, HiMotion.spatialSnap(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD), initialVelocity.coerceAtMost(0f))
    }

    fun commitExit(exitingKey: String, exitingState: NextAppState, targetKey: String, startProgress: Float = progress, initialVelocity: Float = 0f) {
        val start = startProgress.coerceIn(0f, 1f); stopAnimation()
        if (!scope.isActive || 1f - start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        snapshot = SinglePaneBackSnapshot(targetKey, exitingKey, exitingState); progress = start
        launchSettle(SinglePaneBackPhase.Committing, start, 1f, HiMotion.exit(HiMotion.spatialDefault(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD)), initialVelocity.coerceAtLeast(0f))
    }

    fun startEnter(enteringKey: String, underlayKey: String, underlayState: NextAppState, startProgress: Float = 1f) {
        val start = startProgress.coerceIn(0f, 1f); stopAnimation()
        if (!scope.isActive || start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        snapshot = SinglePaneBackSnapshot(enteringKey, underlayKey, underlayState); progress = start
        launchSettle(SinglePaneBackPhase.Entering, start, 0f, HiMotion.spatialDefault(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD), 0f)
    }

    fun resetImmediate() { stopAnimation(); clearToIdle(); pendingSwipeVelocity = null }

    private fun launchSettle(nextPhase: SinglePaneBackPhase, from: Float, to: Float, spec: AnimationSpec<Float>, initialVelocity: Float) {
        phase = nextPhase
        val gen = ++animGeneration
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                settleAnim.snapTo(from)
                settleAnim.animateTo(targetValue = to, animationSpec = spec, initialVelocity = initialVelocity) { progress = value.coerceIn(0f, 1f) }
                if (animGeneration == gen) clearToIdle()
            } finally {
                if (animGeneration == gen) { activeAnimJob = null; if (phase == nextPhase) clearToIdle() }
            }
        }
        if (job.isActive) activeAnimJob = job
    }

    private fun clearToIdle() { phase = SinglePaneBackPhase.Idle; progress = 0f; snapshot = null }
}

/** 单栏微信式转场层修饰符：仅在图层/绘制阶段读取 [progressProvider]，动画期间零逐帧重组。 */
internal fun Modifier.singlePaneTransitionLayer(
    isTransitioning: Boolean,
    isTopCard: Boolean,
    isInteractive: Boolean,
    bgColor: Color,
    scrimColor: Color,
    progressProvider: () -> Float,
): Modifier {
    if (!isTransitioning) return fillMaxSize()
    val touchGuard = if (isInteractive) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }
    return if (isTopCard) {
        fillMaxSize()
            .drawWithCache {
                val shadowWidthPx = SINGLE_PANE_EDGE_SHADOW_WIDTH.toPx()
                val shadowBrush = Brush.horizontalGradient(listOf(Color.Transparent, scrimColor), startX = 0f, endX = shadowWidthPx)
                onDrawBehind {
                    val t = computeSinglePaneBackTransform(progressProvider(), size.width)
                    if (t.topTranslationX > 0f && t.topEdgeShadowAlpha > 0f) {
                        translate(left = t.topTranslationX - shadowWidthPx) {
                            drawRect(brush = shadowBrush, size = Size(shadowWidthPx, size.height), alpha = t.topEdgeShadowAlpha)
                        }
                    }
                }
            }
            .graphicsLayer { translationX = computeSinglePaneBackTransform(progressProvider(), size.width).topTranslationX }
            .background(bgColor)
            .then(touchGuard)
    } else {
        fillMaxSize()
            .graphicsLayer { translationX = computeSinglePaneBackTransform(progressProvider(), size.width).underlayTranslationX }
            .drawWithContent {
                drawContent()
                val alpha = computeSinglePaneBackTransform(progressProvider(), size.width).underlayScrimAlpha
                if (alpha > 0f) drawRect(color = scrimColor, alpha = alpha)
            }
            .then(touchGuard)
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

/** 单栏二级页整屏右滑返回手势修饰符（U29/U34）：复用 [interiorRightSwipe] 共享门控、透传松手速度并成对收尾。 */
@SuppressLint("VisibleForTests")
internal fun Modifier.singlePaneSwipeBack(
    enabled: Boolean,
    getDispatcher: () -> OnBackPressedDispatcher?,
    getRootOffsetXPx: () -> Float,
    getSystemGestureLeftPx: () -> Float,
    onSwipeStart: () -> Unit = {},
    onSwipeRelease: (velocityProgressPerSec: Float) -> Unit = {},
    onSwipeEnd: () -> Unit = {},
): Modifier {
    var lastTravelWidthPx = 0f
    return interiorRightSwipe(
        enabled = enabled,
        getTravelDistancePx = { widthPx -> lastTravelWidthPx = widthPx; widthPx },
        getRootOffsetXPx = getRootOffsetXPx,
        getSystemGestureLeftPx = getSystemGestureLeftPx,
        onStart = { x, y, initialProgress ->
            onSwipeStart()
            getDispatcher()?.also { dispatcher ->
                dispatcher.dispatchOnBackStarted(BackEventCompat(x, y, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(x, y, initialProgress, BackEventCompat.EDGE_LEFT))
            }
        },
        onProgress = { dispatcher, x, y, progress ->
            dispatcher.dispatchOnBackProgressed(BackEventCompat(x, y, progress, BackEventCompat.EDGE_LEFT))
        },
        onRelease = { dispatcher, shouldCommit, velocityXPxPerSec ->
            onSwipeRelease(if (lastTravelWidthPx > 0f) velocityXPxPerSec / lastTravelWidthPx else 0f)
            if (shouldCommit) dispatcher.onBackPressed() else dispatcher.dispatchOnBackCancelled()
            onSwipeEnd()
        },
        onCancel = { dispatcher -> dispatcher.dispatchOnBackCancelled(); onSwipeEnd() },
    )
}
