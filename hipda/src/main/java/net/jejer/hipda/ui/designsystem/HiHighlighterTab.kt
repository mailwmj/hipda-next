package net.jejer.hipda.ui.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import net.jejer.hipda.ui.designsystem.feedback.hiPressScale
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.motion.HiMotion

val HI_HIGHLIGHTER_TAB_ROW_HEIGHT: Dp = 48.dp
internal val HI_HIGHLIGHTER_TAB_HORIZONTAL_PADDING: Dp = 12.dp
internal val HI_HIGHLIGHTER_TAB_MIN_WIDTH: Dp = 48.dp
internal const val HI_HIGHLIGHTER_TAB_SELECTED_SCALE: Float = 1.07f
private val TabTrailingSpacing: Dp = 6.dp
private val TabTrailingReservedBothSides: Dp = 26.dp

/** 标签荧光笔渐变色：优先 `primaryContainer`，峰值 alpha 严守 `HiGlassTokens.TabHighlighter*` 上限（向下 8-bit 量化避免超界），禁用 `#FFB003`。 */
fun resolveTabHighlighterColors(colorScheme: ColorScheme, darkTheme: Boolean): List<Color> {
    val rawPeak = if (darkTheme) HiGlassTokens.TabHighlighterContainerDarkMaxAlpha else HiGlassTokens.TabHighlighterContainerLightMaxAlpha
    val peak = floor(rawPeak * 255f) / 255f
    val base = colorScheme.primaryContainer
    return listOf(base.copy(alpha = peak * 0.65f), base.copy(alpha = peak), base.copy(alpha = peak), base.copy(alpha = peak * 0.72f))
}

/** 共享荧光笔高光标签（15sp、选中加粗放大 1.07 + 荧光笔底条、48dp 触控高、`Role.Tab`、`hiPressScale`），供论坛版块标签行与消息页标签行复用。 */
@Composable
fun HiHighlighterTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    HiCappedFontScale {
        val interaction = remember { MutableInteractionSource() }
        val cs = MaterialTheme.colorScheme
        val darkTheme = HiTheme.state.darkTheme
        val highlighterColors = remember(cs, darkTheme) { resolveTabHighlighterColors(cs, darkTheme) }
        val scaleState = animateFloatAsState(if (selected) HI_HIGHLIGHTER_TAB_SELECTED_SCALE else 1f, HiMotion.spatialFast(), label = "HiHighlighterTabScale")
        val highlightState = animateFloatAsState(if (selected) 1f else 0f, HiMotion.effectsFast(), label = "HiHighlighterTabHighlight")

        val tabText: @Composable (Modifier) -> Unit = { textModifier ->
            Text(
                text = text,
                style = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                color = if (selected) cs.onSurface else cs.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = textModifier
                    .graphicsLayer { val s = scaleState.value; scaleX = s; scaleY = s }
                    .drawWithCache {
                        val overhang = 2.dp.toPx()
                        val brush = Brush.horizontalGradient(highlighterColors, startX = -overhang, endX = size.width + overhang)
                        val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        onDrawBehind {
                            val alpha = highlightState.value
                            if (alpha > 0.001f) drawRoundRect(brush, Offset(-overhang, size.height * 0.52f), Size(size.width + overhang * 2f, size.height * 0.42f), radius, alpha = alpha)
                        }
                    },
            )
        }

        Box(
            modifier = modifier
                .defaultMinSize(minWidth = HI_HIGHLIGHTER_TAB_MIN_WIDTH, minHeight = HI_HIGHLIGHTER_TAB_ROW_HEIGHT)
                .hiPressScale(interaction)
                .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
                .padding(horizontal = HI_HIGHLIGHTER_TAB_HORIZONTAL_PADDING),
            contentAlignment = Alignment.Center,
        ) {
            if (trailingContent == null) {
                tabText(Modifier)
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (constraints.hasBoundedWidth) {
                        val textMaxWidth = (maxWidth - TabTrailingReservedBothSides).coerceAtLeast(0.dp)
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.weight(1f))
                            tabText(Modifier.widthIn(max = textMaxWidth))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                Box(Modifier.padding(start = TabTrailingSpacing)) { trailingContent() }
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TabTrailingSpacing)) {
                            tabText(Modifier)
                            trailingContent()
                        }
                    }
                }
            }
        }
    }
}
