package net.jejer.hipda.ui.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import net.jejer.hipda.ui.designsystem.motion.HiMotion

/** Equal-width radio options with a shared sliding selection indicator. */
@Composable
internal fun HiSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val clampedIndex = selectedIndex.coerceIn(0, labels.lastIndex)
    val colors = MaterialTheme.colorScheme
    val trackColor = colors.surfaceContainer
    val thumbColor = if (HiTheme.state.darkTheme) colors.surfaceContainerHighest else colors.surfaceContainerLowest
    val selectedPosition = if (HiTheme.isReducedMotion) {
        null
    } else {
        animateFloatAsState(clampedIndex.toFloat(), HiMotion.spatialFast(), label = "Segment position")
    }
    HiCappedFontScale {
        Row(
            modifier.fillMaxWidth().selectableGroup()
                .clip(HiShapeTokens.Full).background(trackColor).padding(3.dp)
                .drawBehind {
                    val width = size.width / labels.size
                    val position = selectedPosition?.value ?: clampedIndex.toFloat()
                    val index = if (layoutDirection == LayoutDirection.Ltr) position else labels.lastIndex - position
                    drawRoundRect(
                        thumbColor,
                        topLeft = Offset(index * width, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                },
        ) {
            labels.forEachIndexed { index, label ->
                val selected = index == clampedIndex
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(HiShapeTokens.Full)
                        .selectable(selected, role = Role.RadioButton) { onSelect(index) }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = if (selected) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
