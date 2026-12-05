package net.jejer.hipda.feature.app

import android.annotation.SuppressLint
import androidx.activity.*
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.*
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import kotlinx.coroutines.*
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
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
internal data class SinglePaneBackSnapshot(val anchorSlotKey: String, val companionSlotKey: String, val companionState: NextAppState, val layoutMode: ShellPaneLayoutMode)

internal class SinglePaneSlotTracker {
    var active = false; private set
    var layoutMode: ShellPaneLayoutMode? = null; private set
    var slotKey = ""; private set
    var depth = 0; private set
    var state: NextAppState? = null; private set

    fun update(layoutMode: ShellPaneLayoutMode, slotKey: String, depth: Int, state: NextAppState) {
        this.active = true; this.layoutMode = layoutMode; this.slotKey = slotKey; this.depth = depth; this.state = state
    }

    fun clear() { active = false; layoutMode = null; slotKey = ""; depth = 0; state = null }
}

/** 单栏微信式层级转场控制器（跟手、取消弹回、手势/非手势退场与进入二级页共用，遵守 `lesson.md` L45）。 */
@Stable
internal class SinglePanePredictiveBackController(private val scope: CoroutineScope) {
    private val settleAnim = Animatable(0f)
    private var activeAnimJob: Job? = null
    private var animGeneration = 0
    private var pendingSwipeVelocity: Float? = null
    /**
     * U35：松手已提交、等 `appState` 落位的退场。非空即待提交，值就是松手速度（progress/秒）；
     * 相位与进度保持跟手值（画面就是松手那一刻），退场由落位帧的 `pendingTransition` 从该进度续接。
     */
    var pendingCommitVelocity: Float? = null; private set

    var phase by mutableStateOf(SinglePaneBackPhase.Idle); private set
    var progress by mutableFloatStateOf(0f); private set
    var snapshot by mutableStateOf<SinglePaneBackSnapshot?>(null); private set

    private fun stopAnimation() {
        animGeneration++
        activeAnimJob?.cancel(); activeAnimJob = null
        if (settleAnim.isRunning && scope.isActive) scope.launch(start = CoroutineStart.UNDISPATCHED) { settleAnim.stop() }
    }

    fun clearSwipeVelocity() { pendingSwipeVelocity = null }
    fun onInteriorSwipeReleased(velocityProgressPerSec: Float) { pendingSwipeVelocity = velocityProgressPerSec }
    fun consumeSwipeVelocity(): Float = (pendingSwipeVelocity ?: 0f).also { pendingSwipeVelocity = null }

    fun interruptibleProgressFor(anchorKey: String, companionKey: String, layoutMode: ShellPaneLayoutMode, phases: Set<SinglePaneBackPhase>, fallback: Float): Float {
        val snap = snapshot
        return if (phase in phases && snap != null && snap.layoutMode == layoutMode && snap.anchorSlotKey == anchorKey && snap.companionSlotKey == companionKey) progress.coerceIn(0f, 1f) else fallback
    }

    fun onScrubStart(topKey: String, underlayKey: String, underlayState: NextAppState, layoutMode: ShellPaneLayoutMode, initialProgress: Float) {
        stopAnimation(); clearPendingCommit()
        snapshot = SinglePaneBackSnapshot(topKey, underlayKey, underlayState, layoutMode)
        progress = initialProgress.coerceIn(0f, 1f); phase = SinglePaneBackPhase.Scrubbing
    }

    /** 跟手进度只在「正在跟手且没有待落位的提交」时生效；返回 false 表示调用方要重新起手建快照。 */
    fun onScrubProgress(newProgress: Float): Boolean {
        if (phase != SinglePaneBackPhase.Scrubbing || pendingCommitVelocity != null) return false
        progress = newProgress.coerceIn(0f, 1f)
        return true
    }

    /** 待落位提交的唯一清理点。 */
    private fun clearPendingCommit() { pendingCommitVelocity = null }

    /**
     * 松手提交：冻住当前相位与进度（跟手画面/打断进入的画面就是松手那一刻），只留待落位的标记与松手速度，
     * 退场由 `appState` 落位后的 `pendingTransition` 从该进度续接（`onComplete` 不再直接开退场动画）。
     */
    fun onCommitReleased(velocityProgressPerSec: Float) {
        if (phase == SinglePaneBackPhase.Idle) return
        stopAnimation()
        pendingCommitVelocity = velocityProgressPerSec
    }

    /** 落位帧取用松手速度（取用即清），交给 [commitExit] 续接退场。 */
    fun consumeCommitVelocity(): Float = (pendingCommitVelocity ?: 0f).also { clearPendingCommit() }

    fun cancelScrub(reducedMotion: Boolean, initialVelocity: Float) {
        if (phase != SinglePaneBackPhase.Scrubbing) return
        val start = progress.coerceIn(0f, 1f); stopAnimation()
        if (reducedMotion || !scope.isActive || start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        launchSettle(SinglePaneBackPhase.Cancelling, start, 0f, HiMotion.spatialSnap(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD), initialVelocity.coerceAtMost(0f))
    }

    fun commitExit(exitingKey: String, exitingState: NextAppState, targetKey: String, layoutMode: ShellPaneLayoutMode, startProgress: Float, initialVelocity: Float) {
        val start = startProgress.coerceIn(0f, 1f); stopAnimation(); clearPendingCommit()
        if (!scope.isActive || 1f - start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        snapshot = SinglePaneBackSnapshot(targetKey, exitingKey, exitingState, layoutMode); progress = start
        launchSettle(SinglePaneBackPhase.Committing, start, 1f, HiMotion.exit(HiMotion.spatialDefault(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD)), initialVelocity.coerceAtLeast(0f))
    }

    fun startEnter(enteringKey: String, underlayKey: String, underlayState: NextAppState, layoutMode: ShellPaneLayoutMode, startProgress: Float) {
        val start = startProgress.coerceIn(0f, 1f); stopAnimation(); clearPendingCommit()
        if (!scope.isActive || start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        snapshot = SinglePaneBackSnapshot(enteringKey, underlayKey, underlayState, layoutMode); progress = start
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

    // U35：结束帧不把 progress 归零。相位与 progress 是两个快照状态，动画在帧内先收敛到 1（或 0）再清相位；
    // 若同一帧把 progress 改回 0，而组合还停在过渡相位，这一帧会把整屏旧页画回起点（0.6.3「滑动返回闪一下」）。
    // 归零由下一次过渡的入口（onScrubStart / commitExit / startEnter）负责。
    private fun clearToIdle() {
        phase = SinglePaneBackPhase.Idle; snapshot = null
        clearPendingCommit()
    }
}

/** 同步预测性返回处理器：对齐 `BackHandler` 双调度器与 LIFO 顺序，避免 `PredictiveBackHandler` 异步通道在同批次连按返回时吞键（B3）。 */
@Composable
internal fun SinglePaneBackHandler(enabled: Boolean, onProgress: (Float) -> Unit, onCancel: () -> Unit, onComplete: () -> Unit) {
    val curProgress by rememberUpdatedState(onProgress); val curCancel by rememberUpdatedState(onCancel); val curComplete by rememberUpdatedState(onComplete)
    val navDispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val lifecycleOwner = LocalLifecycleOwner.current
    if (navDispatcher != null) {
        val handler = remember {
            object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, false) {
                override fun onBackStarted(event: NavigationEvent) = curProgress(event.progress)
                override fun onBackProgressed(event: NavigationEvent) = curProgress(event.progress)
                override fun onBackCancelled() = curCancel()
                override fun onBackCompleted() = curComplete()
            }
        }
        LifecycleStartEffect(handler, enabled, lifecycleOwner = lifecycleOwner) {
            handler.isBackEnabled = enabled; onStopOrDispose { handler.isBackEnabled = false }
        }
        DisposableEffect(navDispatcher) { navDispatcher.addHandler(handler); onDispose { handler.remove() } }
    } else if (backDispatcher != null) {
        val callback = remember {
            object : OnBackPressedCallback(false) {
                override fun handleOnBackStarted(backEvent: BackEventCompat) = curProgress(backEvent.progress)
                override fun handleOnBackProgressed(backEvent: BackEventCompat) = curProgress(backEvent.progress)
                override fun handleOnBackCancelled() = curCancel()
                override fun handleOnBackPressed() = curComplete()
            }
        }
        SideEffect { callback.isEnabled = enabled }
        DisposableEffect(backDispatcher, lifecycleOwner) { backDispatcher.addCallback(lifecycleOwner, callback); onDispose { callback.remove() } }
    }
}

/**
 * 单栏微信式转场层修饰符：仅在图层/绘制阶段读取 [progressProvider]，动画期间零逐帧重组。
 *
 * U35：过渡与静止挂**同一组**修饰符节点，静止时由调用方把进度固定在恒等取值（位移 0、暗层 0、无投影、
 * 背景透明），消除结束帧 RenderNode 拓扑跳变；顶页/下层页的差异只体现在取值上，不增删节点。
 */
internal fun Modifier.singlePaneTransitionLayer(
    isTopCard: Boolean,
    isInteractive: Boolean,
    bgColor: Color,
    scrimColor: Color,
    progressProvider: () -> Float,
): Modifier {
    val touchGuard = if (isInteractive) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
    }
    return fillMaxSize()
        .drawWithCache {
            val shadowW = SINGLE_PANE_EDGE_SHADOW_WIDTH.toPx()
            val brush = Brush.horizontalGradient(listOf(Color.Transparent, scrimColor), startX = 0f, endX = shadowW)
            onDrawBehind {
                if (isTopCard) {
                    val t = computeSinglePaneBackTransform(progressProvider(), size.width)
                    if (t.topTranslationX > 0f && t.topEdgeShadowAlpha > 0f) {
                        translate(left = t.topTranslationX - shadowW) { drawRect(brush, size = Size(shadowW, size.height), alpha = t.topEdgeShadowAlpha) }
                    }
                }
            }
        }
        .graphicsLayer {
            val t = computeSinglePaneBackTransform(progressProvider(), size.width)
            translationX = if (isTopCard) t.topTranslationX else t.underlayTranslationX
        }
        .background(if (isTopCard) bgColor else Color.Transparent)
        .drawWithContent {
            drawContent()
            if (!isTopCard) {
                val alpha = computeSinglePaneBackTransform(progressProvider(), size.width).underlayScrimAlpha
                if (alpha > 0f) drawRect(color = scrimColor, alpha = alpha)
            }
        }
        .then(touchGuard)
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
    onSwipeStart: () -> Unit,
    onSwipeRelease: (velocityProgressPerSec: Float) -> Unit,
    onSwipeEnd: () -> Unit,
): Modifier {
    var lastTravelWidthPx = 0f
    return interiorRightSwipe(
        enabled = enabled,
        getTravelDistancePx = { widthPx -> lastTravelWidthPx = widthPx; widthPx },
        getRootOffsetXPx = getRootOffsetXPx,
        getSystemGestureLeftPx = getSystemGestureLeftPx,
        onStart = { x, y, initialProgress ->
            onSwipeStart()
            getDispatcher()?.also { d ->
                d.dispatchOnBackStarted(BackEventCompat(x, y, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(x, y, initialProgress, BackEventCompat.EDGE_LEFT))
            }
        },
        onProgress = { d, x, y, p -> d.dispatchOnBackProgressed(BackEventCompat(x, y, p, BackEventCompat.EDGE_LEFT)) },
        onRelease = { d, commit, vx ->
            onSwipeRelease(if (lastTravelWidthPx > 0f) vx / lastTravelWidthPx else 0f)
            if (commit) d.onBackPressed() else d.dispatchOnBackCancelled()
            onSwipeEnd()
        },
        onCancel = { d -> d.dispatchOnBackCancelled(); onSwipeEnd() },
    )
}
