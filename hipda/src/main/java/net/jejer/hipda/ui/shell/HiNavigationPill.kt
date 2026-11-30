package net.jejer.hipda.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import net.jejer.hipda.ui.designsystem.HiCappedFontScale
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassRenderTier
import net.jejer.hipda.ui.designsystem.glass.HiGlassState
import net.jejer.hipda.ui.designsystem.glass.HiGlassStyle
import net.jejer.hipda.ui.designsystem.glass.HiGlassSurface
import net.jejer.hipda.ui.designsystem.glass.LocalGlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.LocalHiGlassSuspended
import net.jejer.hipda.ui.designsystem.glass.rememberGlassEnvironmentState
import net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope

val HiNavigationPillMinHeight: Dp = 64.dp
val HiNavigationPillCompactMinHeight: Dp = 48.dp
val HiNavigationPillMaxWidth: Dp = 420.dp
val HiNavigationPillHorizontalMargin: Dp = 16.dp
val HiNavigationPillBottomGap: Dp = 8.dp
val HiNavigationPillDragCancelVerticalDp: Dp = 48.dp
const val HiNavigationPillNarrowGestureExclusionMaxWidthDp: Float = 452f
val HiNavigationPillLeftEdgeGuardDp: Dp = 16.dp

internal fun resolveNavigationPillGlassStyle(
    renderTier: GlassRenderTier,
    glassSuspended: Boolean = false,
): HiGlassStyle = if (!glassSuspended && renderTier == GlassRenderTier.REFRACTION_AND_BLUR) {
    HiGlassStyle.BottomPill
} else {
    HiGlassStyle.Navigation
}

/**
 * 底部悬浮毛玻璃导航胶囊（标准 [ShellNavigationMode.BottomPill] 与紧凑 [ShellNavigationMode.CompactPill]）。
 *
 * 固定 4 项（论坛/消息/搜索/我的，不加 `+`），支持轻点、TalkBack 探索及横向跟手拖拽预选；
 * 窗口宽 `< 452dp` 时在胶囊高度区挂局部 [systemGestureExclusion] 并忽略左缘 16dp 起点拖拽，防止与系统预测性返回冲突。
 */
@Composable
fun HiNavigationPill(
    selected: ShellDestination,
    onSelect: (ShellDestination) -> Unit,
    glassState: HiGlassState,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showUnselectedLabels: Boolean = true,
    unreadMessagesCount: Int = 0,
    suppressed: Boolean = false,
) {
    val mode = if (compact) ShellNavigationMode.CompactPill else ShellNavigationMode.BottomPill
    val windowWidthDp = LocalWindowInfo.current.containerDpSize.width.value
    val isNarrowEdgeRisk = windowWidthDp < HiNavigationPillNarrowGestureExclusionMaxWidthDp
    var previewDestination by remember(mode) { mutableStateOf<ShellDestination?>(null) }

    val environment = LocalGlassEnvironmentState.current ?: rememberGlassEnvironmentState().value
    val glassSuspended = LocalHiGlassSuspended.current
    val renderTier = if (glassSuspended) GlassRenderTier.SOLID_DEGRADED else environment.renderTier
    val pillGlassStyle = resolveNavigationPillGlassStyle(renderTier, glassSuspended)
    val sourceBackdrop = glassState.layerBackdrop
    val lensEnabled = !HiTheme.isReducedMotion && renderTier != GlassRenderTier.SOLID_DEGRADED && !glassSuspended && sourceBackdrop != null
    val geometry = remember(mode) { PillLayoutGeometry() }
    val motionScope = rememberHiMotionCoroutineScope()
    val selectedIndex = ShellDestination.entries.indexOf(selected).coerceAtLeast(0)
    val lensDragState = remember(mode, motionScope) {
        PillDampedDragState(motionScope, selectedIndex.toFloat(), 0f..ShellDestination.entries.lastIndex.toFloat())
    }

    DisposableEffect(lensDragState) { onDispose { lensDragState.cancel() } }
    LaunchedEffect(lensEnabled) { if (!lensEnabled) lensDragState.resetImmediate(selectedIndex.toFloat()) }
    LaunchedEffect(selected, suppressed, lensDragState) {
        val target = selectedIndex.toFloat()
        if (lensDragState.isLensMounted) {
            previewDestination = null
            lensDragState.animateToValue(target)
        } else {
            lensDragState.syncRestingValue(target)
        }
    }

    val pillSizeModifier = Modifier
        .widthIn(max = HiNavigationPillMaxWidth)
        .then(if (compact) Modifier else Modifier.fillMaxWidth())
        .heightIn(min = if (compact) HiNavigationPillCompactMinHeight else HiNavigationPillMinHeight)
    val pillModifier = modifier
        .testTag(if (compact) HiShellTestTags.CompactPill else HiShellTestTags.BottomPill)
        .then(pillSizeModifier)
        .then(if (isNarrowEdgeRisk) Modifier.systemGestureExclusion() else Modifier)

    val renderItems: @Composable (Boolean, (() -> Float)?) -> Unit = { sampling, samplingScale ->
        ShellDestination.entries.forEach { destination ->
            val isSelected = destination == selected
            val isHighlighted = sampling || (previewDestination?.let { it == destination } ?: isSelected)
            ShellNavItem(
                destination = destination,
                selected = isSelected,
                highlighted = isHighlighted,
                showLabel = if (compact) isSelected else (showUnselectedLabels || isSelected),
                mode = mode,
                onSelect = onSelect,
                unreadCount = if (destination == ShellDestination.Messages) unreadMessagesCount else 0,
                sampling = sampling,
                samplingScale = samplingScale,
                showRipple = !lensEnabled,
            )
        }
    }

    HiCappedFontScale {
        Box(modifier = pillModifier, contentAlignment = Alignment.Center) {
            HiGlassSurface(
                state = glassState,
                modifier = pillSizeModifier,
                shape = HiShapeTokens.Full,
                floating = true,
                environment = environment,
                style = pillGlassStyle,
            ) {
                ShellIndicatorLayout(
                    selected = selected,
                    mode = mode,
                    onPreviewChange = { previewDestination = it },
                    onCommitSelection = onSelect,
                    guardLeftEdge = isNarrowEdgeRisk,
                    suppressed = suppressed,
                    geometry = geometry,
                    lensDragState = if (lensEnabled) lensDragState else null,
                    modifier = Modifier
                        .then(if (compact) Modifier else Modifier.fillMaxWidth())
                        .padding(horizontal = PillOuterPadding, vertical = if (compact) 0.dp else PillOuterPadding),
                ) { renderItems(false, null) }
            }

            val activeBackdrop = sourceBackdrop?.takeIf { lensEnabled && lensDragState.isLensMounted }
            if (activeBackdrop != null) {
                val tabsBackdrop = rememberLayerBackdrop()
                val samplingScale: () -> Float = remember(lensDragState) {
                    { lerp(1f, HiNavigationLensTokens.SamplingContentScale, lensDragState.pressProgress) }
                }
                PillLensSamplingLayer(activeBackdrop, tabsBackdrop, geometry, lensDragState, renderTier, pillGlassStyle, compact, Modifier.matchParentSize()) {
                    renderItems(true, samplingScale)
                }
                PillLensOverlay(activeBackdrop, tabsBackdrop, geometry, lensDragState, renderTier, compact, Modifier.align(Alignment.TopStart))
            }
        }
    }
}
