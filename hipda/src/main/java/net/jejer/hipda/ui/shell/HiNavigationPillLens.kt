/*
 * Adapted from Kyant0/AndroidLiquidGlass catalog and woliubang256/kudo-android (Apache License 2.0).
 * https://github.com/Kyant0/AndroidLiquidGlass
 * https://github.com/woliubang256/kudo-android
 * Changes: backdrop 2.0.1 APIs, HiMotion tokens, symmetric abs(velocity) deformation,
 * PillLayoutGeometry alignment for BottomPill/CompactPill, left-edge guard & vertical cancel,
 * lazy sampling/lens mount and accessibility/glass-tier degradation.
 */
package net.jejer.hipda.ui.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.RuntimeShader
import com.kyant.backdrop.RuntimeShaderCache
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassRenderTier
import net.jejer.hipda.ui.designsystem.glass.resolveHiGlassStyleSpec
import net.jejer.hipda.ui.designsystem.glass.toBackdropConfig
import net.jejer.hipda.ui.designsystem.motion.HiMotion

/** 底部导航液态透镜光学与形变调参常量表（集中管理，便于真机调参）。 */
@Immutable
object HiNavigationLensTokens {
    const val PressedScaleX: Float = 1.24f
    const val PressedScaleY: Float = 1.38f
    const val SamplingContentScale: Float = 1.2f
    val ReferenceLensHeight: Dp = 56.dp
    val LensRefractionHeight: Dp = 10.dp
    val LensRefractionAmount: Dp = 14.dp
    val LensInnerShadowRadius: Dp = 8.dp
    val LensBlurOnlyRadius: Dp = 4.dp
    const val LensSurfaceTintAlpha: Float = 0.03f
    const val VelocityScaleDivisor: Float = 10f
    const val VelocityStretchXFactor: Float = 0.75f
    const val VelocityStretchXMax: Float = 0.2f
    const val VelocitySquashYFactor: Float = 0.25f
    const val VelocitySquashYMax: Float = 0.2f
}

private const val LensValueThreshold = 0.001f
private const val LensVelocityThreshold = 0.01f
private const val VelocityIdleSettleDelayMs = 100L
private const val ReleaseSettleThresholdFraction = 0.025f

private object SafeDefaultHighlightStyle : HighlightStyle by HighlightStyle.Default {
    override fun DrawScope.createShader(shape: Shape, runtimeShaderCache: RuntimeShaderCache): RuntimeShader? =
        try {
            with(HighlightStyle.Default) { createShader(shape, runtimeShaderCache) }
        } catch (_: IllegalArgumentException) {
            null
        }
}

/** 底部导航透镜阻尼拖动状态机：拖动期同步写位置，落位与缩放走 `HiMotion.liquidLens*` 弹簧并在归零后卸载。 */
@Stable
internal class PillDampedDragState(
    private val scope: CoroutineScope,
    initialValue: Float,
    private val valueRange: ClosedFloatingPointRange<Float>,
) {
    private val valueAnim = Animatable(initialValue, LensValueThreshold)
    private val velocityAnim = Animatable(0f, LensVelocityThreshold)
    private val pressAnim = Animatable(0f, LensValueThreshold)
    private val scaleXAnim = Animatable(1f, LensValueThreshold)
    private val scaleYAnim = Animatable(1f, LensValueThreshold)
    private var liveDragValue by mutableStateOf<Float?>(null)
    private var pointerPressed by mutableStateOf(false)
    private var lensMounted by mutableStateOf(false)
    private var positionJob: Job? = null
    private var velocityJob: Job? = null
    private var shapeJob: Job? = null
    private val velocityTracker = VelocityTracker()

    val value: Float get() = liveDragValue ?: valueAnim.value
    val targetValue: Float get() = liveDragValue ?: valueAnim.targetValue
    val pressProgress: Float get() = pressAnim.value
    val scaleX: Float get() = scaleXAnim.value
    val scaleY: Float get() = scaleYAnim.value
    val velocity: Float get() = velocityAnim.value
    val isPressed: Boolean get() = pointerPressed
    val isLensMounted: Boolean get() = lensMounted

    fun press(fromIndex: Float, toIndex: Float) {
        val wasMounted = lensMounted
        pointerPressed = true
        lensMounted = true
        velocityTracker.resetTracking()
        velocityJob?.cancel()
        velocityJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { velocityAnim.snapTo(0f) }
        shapeJob?.cancel()
        shapeJob = scope.launch {
            launch { pressAnim.animateTo(1f, HiMotion.liquidLensPress(LensValueThreshold)) }
            launch { scaleXAnim.animateTo(HiNavigationLensTokens.PressedScaleX, HiMotion.liquidLensScaleX(LensValueThreshold)) }
            launch { scaleYAnim.animateTo(HiNavigationLensTokens.PressedScaleY, HiMotion.liquidLensScaleY(LensValueThreshold)) }
        }
        animatePressedValue(toIndex, startOverride = if (wasMounted) null else fromIndex)
    }

    fun updateDragValue(target: Float, uptimeMillis: Long) {
        val clamped = target.coerceIn(valueRange)
        liveDragValue = clamped
        positionJob?.cancel()
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
        velocityTracker.addPosition(uptimeMillis, Offset(clamped, 0f))
        val rawVelocity = velocityTracker.calculateVelocity().x / span
        velocityJob?.cancel()
        velocityJob = scope.launch { velocityAnim.animateTo(rawVelocity, HiMotion.liquidLensVelocity(LensVelocityThreshold)) }
        positionJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            valueAnim.snapTo(clamped)
            delay(VelocityIdleSettleDelayMs)
            settleVelocity()
        }
    }

    fun animatePressedValue(target: Float, startOverride: Float? = null) {
        val clamped = target.coerceIn(valueRange)
        val start = startOverride?.coerceIn(valueRange) ?: liveDragValue
        if (start == null && valueAnim.isRunning && valueAnim.targetValue == clamped) return
        positionJob?.cancel()
        if (start != null) liveDragValue = start
        positionJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (start != null && valueAnim.value != start) valueAnim.snapTo(start)
                liveDragValue = null
                if (valueAnim.value != clamped) valueAnim.animateTo(clamped, HiMotion.liquidLensPosition(LensValueThreshold))
            } finally {
                if (liveDragValue == start) liveDragValue = null
            }
        }
    }

    fun animateToValue(target: Float) {
        animatePressedValue(target)
        release()
    }

    fun release(recheckSelectedProvider: (() -> Float)? = null) {
        pointerPressed = false
        settleVelocity()
        shapeJob?.cancel()
        shapeJob = scope.launch {
            withFrameNanos {}
            recheckSelectedProvider?.invoke()?.coerceIn(valueRange)?.let { settled ->
                if (abs(targetValue - settled) > 0.01f) animatePressedValue(settled)
            }
            val threshold = (valueRange.endInclusive - valueRange.start) * ReleaseSettleThresholdFraction
            snapshotFlow { abs(value - targetValue) <= threshold }.filter { it }.first()
            coroutineScope {
                launch { pressAnim.animateTo(0f, HiMotion.liquidLensPress(LensValueThreshold)) }
                launch { scaleXAnim.animateTo(1f, HiMotion.liquidLensScaleX(LensValueThreshold)) }
                launch { scaleYAnim.animateTo(1f, HiMotion.liquidLensScaleY(LensValueThreshold)) }
            }
            positionJob?.join()
            velocityJob?.join()
            if (!pointerPressed) lensMounted = false
        }
    }

    fun syncRestingValue(index: Float) {
        if (lensMounted || pointerPressed) return
        val clamped = index.coerceIn(valueRange)
        if (valueAnim.value == clamped && liveDragValue == null) return
        positionJob?.cancel()
        positionJob = scope.launch(start = CoroutineStart.UNDISPATCHED) { liveDragValue = null; valueAnim.snapTo(clamped) }
    }

    fun cancel() {
        pointerPressed = false; lensMounted = false; liveDragValue = null
        positionJob?.cancel(); velocityJob?.cancel(); shapeJob?.cancel()
    }

    fun resetImmediate(index: Float) {
        val clamped = index.coerceIn(valueRange)
        cancel()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            valueAnim.snapTo(clamped); velocityAnim.snapTo(0f); pressAnim.snapTo(0f); scaleXAnim.snapTo(1f); scaleYAnim.snapTo(1f)
        }
    }

    private fun settleVelocity() {
        velocityJob?.cancel()
        velocityJob = scope.launch { velocityAnim.animateTo(0f, HiMotion.liquidLensVelocity(LensVelocityThreshold)) }
    }
}

/** 隐藏离屏放大采样层：按 [PillLayoutGeometry] 精确格位录制主色放大项，屏蔽无障碍语义且不挂 `HiGlassMarker`。 */
@Composable
internal fun PillLensSamplingLayer(
    sourceBackdrop: Backdrop,
    tabsBackdrop: LayerBackdrop,
    geometry: PillLayoutGeometry,
    dragState: PillDampedDragState,
    renderTier: GlassRenderTier,
    compact: Boolean,
    modifier: Modifier = Modifier,
    itemsContent: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val dark = HiTheme.state.darkTheme
    val style = HiTheme.glass
    val config = remember(cs, dark, renderTier, style) {
        resolveHiGlassStyleSpec(cs, dark, renderTier, floating = false, style = style).toBackdropConfig(renderTier)
    }
    val indicatorColor = cs.primary.copy(alpha = style.indicatorAlpha.coerceIn(0f, 1f))
    val verticalPad = if (compact) 0.dp else PillOuterPadding
    Layout(
        content = itemsContent,
        modifier = modifier
            .clearAndSetSemantics { hideFromAccessibility() }
            .alpha(0f)
            .layerBackdrop(tabsBackdrop)
            .drawBackdrop(
                backdrop = sourceBackdrop,
                shape = { HiShapeTokens.Full },
                effects = {
                    val sat = config.effectiveSaturation
                    if (config.vibrancyEnabled && config.saturation == 1f) vibrancy()
                    else if (sat != 1f) colorControls(saturation = sat)
                    if (config.blurRadius > 0.dp) blur(config.blurRadius.toPx())
                },
                highlight = null,
                shadow = null,
                onDrawBehind = {
                    val restAlpha = (1f - dragState.pressProgress).coerceIn(0f, 1f)
                    if (restAlpha > 0f) {
                        val radius = size.minDimension / 2f
                        drawRoundRect(cs.background.copy(alpha = restAlpha), cornerRadius = CornerRadius(radius, radius))
                    }
                },
                onDrawSurface = {
                    drawRect(config.tintColor)
                    val restAlpha = (1f - dragState.pressProgress).coerceIn(0f, 1f)
                    if (restAlpha > 0f) drawRect(indicatorColor.copy(alpha = indicatorColor.alpha * restAlpha))
                },
            ),
    ) { measurables, constraints ->
        geometry.revision
        val padH = PillOuterPadding.roundToPx()
        val padV = verticalPad.roundToPx()
        val w = constraints.maxWidth.coerceAtLeast(0)
        val h = constraints.maxHeight.coerceAtLeast(0)
        if (!geometry.isValid || measurables.size != geometry.widths.size) return@Layout layout(w, h) {}
        val placeables = measurables.mapIndexed { i, m ->
            m.measure(Constraints.fixed(geometry.widths[i].coerceIn(0, w), geometry.layoutHeight.coerceIn(0, h)))
        }
        layout(w, h) {
            placeables.forEachIndexed { i, p ->
                p.placeRelative(padH + geometry.offsets[i], padV + ((geometry.layoutHeight - p.height) / 2).coerceAtLeast(0))
            }
        }
    }
}

/** 未被 `HiGlassSurface` 裁切的前景液态透镜层：按压膨胀、API 33+ 折射色散与左右对称速度形变。 */
@Composable
internal fun PillLensOverlay(
    sourceBackdrop: Backdrop,
    tabsBackdrop: LayerBackdrop,
    geometry: PillLayoutGeometry,
    dragState: PillDampedDragState,
    renderTier: GlassRenderTier,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val combinedBackdrop = rememberCombinedBackdrop(sourceBackdrop, tabsBackdrop)
    val canRefract = renderTier == GlassRenderTier.REFRACTION_AND_BLUR
    val verticalPad = if (compact) 0.dp else PillOuterPadding
    val density = LocalDensity.current
    val baseHighlight = remember { Highlight.Default.copy(style = SafeDefaultHighlightStyle) }
    val lensRect by remember(geometry, dragState) {
        derivedStateOf {
            geometry.revision
            if (geometry.isValid) geometry.rectAtFractionalIndex(dragState.value) else null
        }
    }

    Box(
        modifier = modifier
            .clearAndSetSemantics { hideFromAccessibility() }
            .layout { measurable, _ ->
                val rect = lensRect ?: return@layout layout(0, 0) {}
                val w = rect.width.roundToInt().coerceAtLeast(1)
                val h = rect.height.roundToInt().coerceAtLeast(1)
                val p = measurable.measure(Constraints.fixed(w, h))
                layout(w, h) { p.place(0, 0) }
            }
            .graphicsLayer {
                val rect = lensRect ?: return@graphicsLayer
                translationX = PillOuterPadding.toPx() + rect.left
                translationY = verticalPad.toPx() + rect.top
            }
            .drawBackdrop(
                backdrop = combinedBackdrop,
                shape = { HiShapeTokens.Full },
                effects = {
                    val p = dragState.pressProgress
                    if (p <= 0f) return@drawBackdrop
                    if (canRefract) {
                        val s = (size.height / HiNavigationLensTokens.ReferenceLensHeight.toPx()).coerceIn(0.5f, 1.5f)
                        try {
                            lens(HiNavigationLensTokens.LensRefractionHeight.toPx() * s * p, HiNavigationLensTokens.LensRefractionAmount.toPx() * s * p, chromaticAberration = true)
                        } catch (_: IllegalArgumentException) {
                            // RuntimeShader 在不支持 AGSL eval() 的环境会抛出 IllegalArgumentException，仅捕获该异常以免吞掉其他错误。
                        }
                    } else {
                        val blurPx = HiNavigationLensTokens.LensBlurOnlyRadius.toPx() * p
                        if (blurPx > 0f) blur(blurPx)
                    }
                },
                highlight = { dragState.pressProgress.takeIf { it > 0f }?.let { baseHighlight.copy(alpha = it) } },
                shadow = { dragState.pressProgress.takeIf { it > 0f }?.let { Shadow(alpha = it) } },
                innerShadow = {
                    dragState.pressProgress.takeIf { it > 0f }?.let { p ->
                        val s = ((geometry.indicatorBottom - geometry.indicatorTop).coerceAtLeast(1f) / with(density) { HiNavigationLensTokens.ReferenceLensHeight.toPx() }).coerceIn(0.5f, 1.5f)
                        InnerShadow(radius = HiNavigationLensTokens.LensInnerShadowRadius * s * p, alpha = p)
                    }
                },
                layerBlock = {
                    val speed = abs(dragState.velocity) / HiNavigationLensTokens.VelocityScaleDivisor
                    val stretchX = (speed * HiNavigationLensTokens.VelocityStretchXFactor).coerceIn(-HiNavigationLensTokens.VelocityStretchXMax, HiNavigationLensTokens.VelocityStretchXMax)
                    val squashY = (speed * HiNavigationLensTokens.VelocitySquashYFactor).coerceIn(-HiNavigationLensTokens.VelocitySquashYMax, HiNavigationLensTokens.VelocitySquashYMax)
                    scaleX = dragState.scaleX / (1f - stretchX)
                    scaleY = dragState.scaleY * (1f - squashY)
                },
                onDrawSurface = {
                    val p = dragState.pressProgress
                    if (p > 0f) drawRect(Color.Black.copy(alpha = HiNavigationLensTokens.LensSurfaceTintAlpha * p))
                },
            ),
    )
}
