package net.jejer.hipda.feature.app

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.jejer.hipda.R
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.shell.HiShellTestTags

internal val PANE_DIVIDER_HIT_WIDTH: Dp = 48.dp
private val PANE_DIVIDER_A11Y_HEIGHT: Dp = 96.dp
private val PANE_DIVIDER_LINE_WIDTH: Dp = 0.5.dp
private val PANE_DIVIDER_ACTIVE_LINE_WIDTH: Dp = 2.dp
private val PANE_DIVIDER_GRIP_WIDTH: Dp = 4.dp
private val PANE_DIVIDER_GRIP_HEIGHT: Dp = 32.dp
private val PANE_DIVIDER_VELOCITY_THRESHOLD: Dp = 125.dp

/**
 * 三栏中右分隔线连续宽度控制器（`lesson.md` L45）：
 * 单一 `mutableFloatStateOf`（[widthPx]）作为唯一宽度源，拖拽与 [snapTo] 同步赋值零协程；
 * 仅松手死区回弹/收起与无障碍/键盘切档在非减动效时通过 `Animatable` + `HiMotion.spatialSnap()` 推帧，
 * 再次按下以 `CoroutineStart.UNDISPATCHED` 同步打断，取消/销毁不吞异常且不与持久化失步。
 */
@Stable
internal class PaneDividerController(
    initialPx: Float,
    private val scope: CoroutineScope,
) {
    private val anim = Animatable(initialPx)
    private var preDragPx = initialPx
    private var activeAnimJob: Job? = null

    var widthPx by mutableFloatStateOf(initialPx)
        private set
    var isGestureDragging by mutableStateOf(false)
        private set
    val isAnimating: Boolean get() = activeAnimJob?.isActive == true

    private fun stopAnimation() {
        activeAnimJob?.cancel()
        activeAnimJob = null
        if (anim.isRunning) {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.stop() }
        }
    }

    fun beginDrag() {
        preDragPx = widthPx
        stopAnimation()
        isGestureDragging = true
    }

    fun dragBy(deltaPx: Float, minPx: Float, maxPx: Float) {
        widthPx = (widthPx + deltaPx).coerceIn(minPx, maxPx)
    }

    fun snapTo(targetPx: Float) {
        stopAnimation()
        widthPx = targetPx
    }

    fun cancelDrag(minPx: Float, maxPx: Float) {
        if (!isGestureDragging) return
        isGestureDragging = false
        snapTo(preDragPx.coerceIn(minPx, maxPx))
    }

    fun animateTo(targetPx: Float, reducedMotion: Boolean, velocity: Float = 0f, onComplete: () -> Unit) {
        val startPx = widthPx
        stopAnimation()
        if (reducedMotion || abs(startPx - targetPx) < 0.5f) {
            widthPx = targetPx
            onComplete()
            return
        }
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val self = coroutineContext[Job]
            try {
                anim.snapTo(startPx)
                anim.animateTo(targetPx, HiMotion.spatialSnap(), initialVelocity = velocity) {
                    widthPx = value
                }
                widthPx = targetPx
                onComplete()
            } finally {
                if (activeAnimJob === self) activeAnimJob = null
            }
        }
        if (job.isActive) activeAnimJob = job
    }

    fun endDrag(
        velocityX: Float, dragRangeDp: IntRange, densityPxPerDp: Float, hasDetailContent: Boolean,
        velocityThresholdPx: Float, reducedMotion: Boolean,
        onPersistSplit: (PaneSplit) -> Unit, onPersistWidth: (Int) -> Unit,
    ) {
        isGestureDragging = false
        val minPx = dragRangeDp.first * densityPxPerDp
        val releasedPx = widthPx.coerceIn(if (hasDetailContent) 0f else minPx, dragRangeDp.last * densityPxPerDp)
        if (releasedPx >= minPx) {
            val widthDp = (releasedPx / densityPxPerDp).roundToInt().coerceIn(dragRangeDp.first, dragRangeDp.last)
            snapTo(widthDp * densityPxPerDp)
            onPersistWidth(widthDp)
        } else {
            val collapse = hasDetailContent && (releasedPx < minPx / 2f || velocityX <= -velocityThresholdPx) && velocityX < velocityThresholdPx
            if (collapse) animateTo(0f, reducedMotion, velocityX) { onPersistSplit(PaneSplit.COLLAPSED) }
            else animateTo(minPx, reducedMotion, velocityX) { onPersistWidth(dragRangeDp.first) }
        }
    }
}

/**
 * 挂在三栏父容器 `Box` 上的横向分隔线连续拖拽门控（闭合 R-E3 B1）：仅当落点位于交界 `48dp` 热区且横向滑动占优时消费事件，
 * 轻点（「更多」/「返回」）与竖滑（列表滚动）100% 透传给底层组件；`[160dp, maxDp]` 松手原地停留，死区 `[0, 160dp)` 按 `HiMotion.spatialSnap()` 收起或弹回。
 */
internal fun Modifier.paneDividerDrag(
    controller: PaneDividerController,
    enabled: Boolean,
    getReducedMotion: () -> Boolean,
    getHasDetailContent: () -> Boolean,
    getDragRangeDp: () -> IntRange,
    getDividerX: () -> Float,
    getContentWidthPx: () -> Float,
    getOnPersistSplit: () -> (PaneSplit) -> Unit,
    getOnPersistWidth: () -> (Int) -> Unit,
): Modifier = if (!enabled) this else pointerInput(controller) {
    val touchSlop = viewConfiguration.touchSlop
    val hitW = PANE_DIVIDER_HIT_WIDTH.toPx()
    val velocityThresholdPx = PANE_DIVIDER_VELOCITY_THRESHOLD.toPx()
    val pxPerDp = density
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val hitLeft = (getDividerX() - hitW / 2f).coerceIn(0f, (getContentWidthPx() - hitW).coerceAtLeast(0f))
        if (down.position.x !in hitLeft..(hitLeft + hitW)) return@awaitEachGesture

        var dragging = false
        var settled = false
        var lastX = down.position.x
        var persistSplit: ((PaneSplit) -> Unit)? = null
        var persistWidth: ((Int) -> Unit)? = null
        val tracker = VelocityTracker()
        try {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                if (!dragging) {
                    if (!change.pressed) break
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    if (abs(dy) > touchSlop && abs(dy) > abs(dx)) break
                    if (abs(dx) <= touchSlop || abs(dx) < abs(dy)) continue
                    dragging = true
                    persistSplit = getOnPersistSplit()
                    persistWidth = getOnPersistWidth()
                    controller.beginDrag()
                    tracker.resetTracking()
                    tracker.addPointerInputChange(down)
                    lastX = down.position.x
                }
                change.consume()
                tracker.addPointerInputChange(change)
                val range = getDragRangeDp()
                val hasDetail = getHasDetailContent()
                val dragMinPx = if (hasDetail) 0f else range.first * pxPerDp
                val maxExpandedPx = range.last * pxPerDp
                val stepDx = change.position.x - lastX
                lastX = change.position.x
                if (stepDx != 0f) {
                    controller.dragBy(stepDx, dragMinPx, maxExpandedPx)
                    Snapshot.sendApplyNotifications()
                }
                if (!change.pressed) {
                    settled = true
                    val vx = tracker.calculateVelocity().x.takeIf { it.isFinite() } ?: 0f
                    controller.endDrag(vx, range, pxPerDp, hasDetail, velocityThresholdPx, getReducedMotion(), requireNotNull(persistSplit), requireNotNull(persistWidth))
                    Snapshot.sendApplyNotifications()
                    break
                }
            }
        } finally {
            if (dragging && !settled) {
                val range = getDragRangeDp()
                val minPx = if (getHasDetailContent()) 0f else range.first * pxPerDp
                controller.cancelDrag(minPx, range.last * pxPerDp)
            }
        }
    }
}

/** 按当前实际宽度与预设档位解析键盘方向键/`Enter`/`Space` 目标档位（自定义宽下严格就近落至左/右侧相邻锚点）。 */
internal fun resolveKeyboardTargetSplit(
    anchorsDp: Map<PaneSplit, Int>,
    currentWidthDp: Float,
    activePresetSplit: PaneSplit?,
    key: Key,
): PaneSplit? {
    if (anchorsDp.isEmpty()) return null
    val ordered = anchorsDp.entries.sortedBy { it.value }
    val refDp = activePresetSplit?.let { anchorsDp[it]?.toFloat() } ?: currentWidthDp
    val target = when (key) {
        Key.DirectionLeft -> ordered.lastOrNull { it.value < refDp - 0.5f }?.key
        Key.DirectionRight -> ordered.firstOrNull { it.value > refDp + 0.5f }?.key
        Key.Enter, Key.NumPadEnter, Key.Spacebar -> ordered.firstOrNull { it.value > refDp + 0.5f }?.key ?: ordered.first().key
        else -> null
    }
    return target?.takeIf { it != activePresetSplit }
}

/** 三栏中右 0.5dp 视觉分隔细线（无指针输入与语义，不阻挡任何点击/滚动）。 */
@Composable
internal fun PaneDividerLine(active: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.width(if (active) PANE_DIVIDER_ACTIVE_LINE_WIDTH else PANE_DIVIDER_LINE_WIDTH).fillMaxHeight().background(if (active) cs.primary else cs.outlineVariant))
}

/** 三栏中右分隔线无障碍与键盘手柄（不挂指针输入、居中避开顶栏/底栏按钮，暴露 `CustomAccessibilityAction` 与键盘切换）。 */
@Composable
fun PaneDividerHandle(
    anchorsDp: Map<PaneSplit, Int>,
    currentWidthDp: Float,
    activePresetSplit: PaneSplit?,
    onSelectSplit: (PaneSplit) -> Unit,
    modifier: Modifier = Modifier,
    isDragged: Boolean = false,
    visualLineOffsetPx: Int = 0,
    onFocusedChanged: (Boolean) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    var isFocused by remember { mutableStateOf(false) }
    val labelDefault = stringResource(R.string.shell_pane_action_default_width)
    val labelBalanced = stringResource(R.string.shell_pane_action_balanced)
    val labelCollapsed = stringResource(R.string.shell_pane_action_collapse_list)
    fun splitLabel(s: PaneSplit) = when (s) {
        PaneSplit.COLLAPSED -> labelCollapsed
        PaneSplit.DEFAULT -> labelDefault
        PaneSplit.BALANCED -> labelBalanced
    }

    val availableSplits = anchorsDp.keys.toList()
    val stateDesc = activePresetSplit?.let(::splitLabel)
        ?: stringResource(R.string.shell_pane_state_custom_width, currentWidthDp.roundToInt())
    val selectAndFlush: (PaneSplit) -> Unit = { target -> onSelectSplit(target); Snapshot.sendApplyNotifications() }
    Box(
        modifier = modifier
            .testTag(HiShellTestTags.PaneDivider)
            .width(PANE_DIVIDER_HIT_WIDTH)
            .height(PANE_DIVIDER_A11Y_HEIGHT)
            .onFocusChanged { isFocused = it.isFocused; onFocusedChanged(it.isFocused) }
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || anchorsDp.isEmpty()) return@onKeyEvent false
                if (e.key != Key.DirectionLeft && e.key != Key.DirectionRight && e.key != Key.Enter && e.key != Key.NumPadEnter && e.key != Key.Spacebar) {
                    return@onKeyEvent false
                }
                resolveKeyboardTargetSplit(anchorsDp, currentWidthDp, activePresetSplit, e.key)?.let(selectAndFlush)
                true
            }
            .semantics {
                stateDescription = stateDesc
                customActions = availableSplits.map { s -> CustomAccessibilityAction(splitLabel(s)) { selectAndFlush(s); true } }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        if (isDragged || isFocused) {
            Box(
                modifier = Modifier
                    .offset { IntOffset((visualLineOffsetPx - 1).coerceAtLeast(0), 0) }
                    .width(PANE_DIVIDER_GRIP_WIDTH)
                    .height(PANE_DIVIDER_GRIP_HEIGHT)
                    .clip(HiShapeTokens.Full)
                    .background(cs.primary),
            )
        }
    }
}
