package net.jejer.hipda.feature.app

import android.annotation.SuppressLint
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import kotlinx.coroutines.*
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.shell.interiorRightSwipe

/** 预测性返回最大缩放下限（进度 1.0 时缩至 0.9，进度 0.5 时恰好为 0.95）。 */
const val SINGLE_PANE_PREDICTIVE_MIN_SCALE: Float = 0.9f
/** 跟手阶段当前页随进度向右平移的容器宽度比例（提交退场时平滑衔接滑出至全宽）。 */
const val SINGLE_PANE_PREDICTIVE_MAX_TRANSLATION_FRACTION: Float = 0.30f
/** 上一层页面初始压暗透明度（全幅静止铺满，随进度增至 1.0 线性清零，避免右侧露出未覆盖断层）。 */
const val SINGLE_PANE_UNDERLAY_SCRIM_ALPHA: Float = 0.16f
/** 跟手阶段当前页阴影高度上限（圆角复用 `HiShapeTokens.Large`）。 */
val SINGLE_PANE_PREDICTIVE_SHADOW_ELEVATION: Dp = 12.dp

private const val EXIT_FADE_START_PROGRESS: Float = 0.7f
private const val ANIM_VISIBILITY_THRESHOLD: Float = 0.001f

@Immutable
internal data class SinglePaneBackTransform(
    val topScale: Float,
    val topTranslationX: Float,
    val topAlpha: Float,
    val topShadowFraction: Float,
    val underlayScrimAlpha: Float,
)

/** 纯函数按跟手进度与退场进度计算单栏返回几何变换（确保 `scrubProgress = 0.5` 时缩放为 `0.95` 且提交零跳变）。 */
internal fun computeSinglePaneBackTransform(scrubProgress: Float, exitProgress: Float, containerWidthPx: Float): SinglePaneBackTransform {
    val p = scrubProgress.coerceIn(0f, 1f)
    val e = exitProgress.coerceIn(0f, 1f)
    val effectiveP = p + (1f - p) * e
    val scrubTx = containerWidthPx * SINGLE_PANE_PREDICTIVE_MAX_TRANSLATION_FRACTION * p
    val topAlpha = if (e <= EXIT_FADE_START_PROGRESS) 1f else (1f - (e - EXIT_FADE_START_PROGRESS) / (1f - EXIT_FADE_START_PROGRESS)).coerceIn(0f, 1f)
    return SinglePaneBackTransform(
        topScale = 1f - (1f - SINGLE_PANE_PREDICTIVE_MIN_SCALE) * effectiveP,
        topTranslationX = scrubTx + (containerWidthPx - scrubTx) * e,
        topAlpha = topAlpha,
        topShadowFraction = effectiveP,
        underlayScrimAlpha = SINGLE_PANE_UNDERLAY_SCRIM_ALPHA * (1f - effectiveP),
    )
}

internal enum class SinglePaneBackPhase { Idle, Scrubbing, Cancelling, Committing }

@Immutable
internal data class SinglePaneBackSnapshot(val anchorSlotKey: String, val companionSlotKey: String, val companionState: NextAppState)

/** 单栏预测性返回跟手动画控制器（系统边缘返回与整屏右滑共用，遵守 `lesson.md` L45）。 */
@Stable
internal class SinglePanePredictiveBackController(private val scope: CoroutineScope) {
    private val settleAnim = Animatable(0f)
    private var activeAnimJob: Job? = null

    var phase by mutableStateOf(SinglePaneBackPhase.Idle); private set
    var scrubProgress by mutableFloatStateOf(0f); private set
    var exitProgress by mutableFloatStateOf(0f); private set
    var snapshot by mutableStateOf<SinglePaneBackSnapshot?>(null); private set

    private fun stopAnimation() {
        activeAnimJob?.cancel(); activeAnimJob = null
        if (settleAnim.isRunning && scope.isActive) scope.launch(start = CoroutineStart.UNDISPATCHED) { settleAnim.stop() }
    }

    fun onScrubStart(topKey: String, underlayKey: String, underlayState: NextAppState, progress: Float) {
        stopAnimation()
        snapshot = SinglePaneBackSnapshot(topKey, underlayKey, underlayState)
        scrubProgress = progress.coerceIn(0f, 1f); exitProgress = 0f; phase = SinglePaneBackPhase.Scrubbing
    }

    fun onScrubProgress(progress: Float) {
        if (phase == SinglePaneBackPhase.Scrubbing) scrubProgress = progress.coerceIn(0f, 1f)
    }

    fun cancelScrub(reducedMotion: Boolean) {
        if (phase != SinglePaneBackPhase.Scrubbing) return
        val start = scrubProgress; stopAnimation()
        if (reducedMotion || !scope.isActive || start <= ANIM_VISIBILITY_THRESHOLD) { clearToIdle(); return }
        launchSettle(SinglePaneBackPhase.Cancelling, start, 0f, HiMotion.spatialSnap(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD)) { scrubProgress = it }
    }

    fun commitExit(exitingKey: String, exitingState: NextAppState, targetKey: String) {
        val startProgress = scrubProgress.coerceIn(0f, 1f); stopAnimation()
        if (!scope.isActive) { clearToIdle(); return }
        snapshot = SinglePaneBackSnapshot(targetKey, exitingKey, exitingState)
        scrubProgress = startProgress; exitProgress = 0f
        launchSettle(SinglePaneBackPhase.Committing, 0f, 1f, HiMotion.exit(HiMotion.spatialDefault(visibilityThreshold = ANIM_VISIBILITY_THRESHOLD))) { exitProgress = it }
    }

    fun resetImmediate() { stopAnimation(); clearToIdle() }

    private fun launchSettle(nextPhase: SinglePaneBackPhase, from: Float, to: Float, spec: AnimationSpec<Float>, onValue: (Float) -> Unit) {
        phase = nextPhase
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val self = coroutineContext[Job]
            try {
                settleAnim.snapTo(from)
                settleAnim.animateTo(targetValue = to, animationSpec = spec) { onValue(value.coerceIn(0f, 1f)) }
                clearToIdle()
            } finally {
                if (activeAnimJob === self) { activeAnimJob = null; if (phase == nextPhase) clearToIdle() }
            }
        }
        if (job.isActive) activeAnimJob = job
    }

    private fun clearToIdle() { phase = SinglePaneBackPhase.Idle; scrubProgress = 0f; exitProgress = 0f; snapshot = null }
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

/** 单栏二级页整屏右滑返回手势修饰符（U29）：复用 [interiorRightSwipe] 共享门控并缓存当次调度器成对收尾。 */
@SuppressLint("VisibleForTests")
internal fun Modifier.singlePaneSwipeBack(
    enabled: Boolean,
    getDispatcher: () -> OnBackPressedDispatcher?,
    getRootOffsetXPx: () -> Float,
    getSystemGestureLeftPx: () -> Float,
): Modifier = interiorRightSwipe(
    enabled = enabled,
    getTravelDistancePx = { it },
    getRootOffsetXPx = getRootOffsetXPx,
    getSystemGestureLeftPx = getSystemGestureLeftPx,
    onStart = { x, y, initialProgress ->
        getDispatcher()?.also { dispatcher ->
            dispatcher.dispatchOnBackStarted(BackEventCompat(x, y, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(x, y, initialProgress, BackEventCompat.EDGE_LEFT))
        }
    },
    onProgress = { dispatcher, x, y, progress ->
        dispatcher.dispatchOnBackProgressed(BackEventCompat(x, y, progress, BackEventCompat.EDGE_LEFT))
    },
    onRelease = { dispatcher, shouldCommit, _ ->
        if (shouldCommit) dispatcher.onBackPressed() else dispatcher.dispatchOnBackCancelled()
    },
    onCancel = { dispatcher -> dispatcher.dispatchOnBackCancelled() },
)
