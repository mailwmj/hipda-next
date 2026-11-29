package net.jejer.hipda.feature.forum

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import net.jejer.hipda.R
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.ui.designsystem.HI_HIGHLIGHTER_TAB_HORIZONTAL_PADDING
import net.jejer.hipda.ui.designsystem.HI_HIGHLIGHTER_TAB_MIN_WIDTH
import net.jejer.hipda.ui.designsystem.HI_HIGHLIGHTER_TAB_ROW_HEIGHT
import net.jejer.hipda.ui.designsystem.HI_HIGHLIGHTER_TAB_SELECTED_SCALE
import net.jejer.hipda.ui.designsystem.HiCappedFontScale
import net.jejer.hipda.ui.designsystem.HiHighlighterTab
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.feedback.hiPressScale
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.shell.ForumMetadataRegistry

internal val FORUM_TAB_ROW_HEIGHT: Dp = HI_HIGHLIGHTER_TAB_ROW_HEIGHT

@Immutable
internal data class ForumTabEntry(val source: ForumListSource, val label: String)

/** 版块标签荧光笔渐变色：复用设计系统 [net.jejer.hipda.ui.designsystem.resolveTabHighlighterColors]。 */
fun resolveTabHighlighterColors(colorScheme: ColorScheme, darkTheme: Boolean): List<Color> =
    net.jejer.hipda.ui.designsystem.resolveTabHighlighterColors(colorScheme, darkTheme)

/** 自适应吸顶版块标签行：首位固定「今日新帖」+ 关注版块全名 + 右侧固定「管理版块」48dp 钮，放得下等分、放不下横滑，荧光笔选中高光。 */
@Composable
fun BalancedForumTabRow(
    selectedSource: ForumListSource,
    followedForums: List<Int>,
    onSelectSource: (ForumListSource) -> Unit,
    onManageForumsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val todayLabel = stringResource(R.string.shell_sidebar_today_new)
    val tabs = remember(todayLabel, followedForums) {
        buildList(followedForums.size + 1) {
            add(ForumTabEntry(ForumListSource.TodayNew, todayLabel))
            followedForums.forEach { fid -> add(ForumTabEntry(ForumListSource.Forum(fid), ForumMetadataRegistry.resolve(fid).fullName)) }
        }
    }

    HiCappedFontScale {
        val cs = MaterialTheme.colorScheme
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val measureStyle = remember { TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold) }

        Row(modifier = modifier.fillMaxWidth().heightIn(min = FORUM_TAB_ROW_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val tabMinWidths = remember(tabs, measureStyle, density) {
                    tabs.map { entry ->
                        val px = textMeasurer.measure(entry.label, style = measureStyle, maxLines = 1).size.width
                        max(with(density) { (px * HI_HIGHLIGHTER_TAB_SELECTED_SCALE).toDp() } + HI_HIGHLIGHTER_TAB_HORIZONTAL_PADDING * 2, HI_HIGHLIGHTER_TAB_MIN_WIDTH)
                    }
                }
                val fitBalanced = tabs.isNotEmpty() && (tabMinWidths.maxOrNull() ?: HI_HIGHLIGHTER_TAB_MIN_WIDTH) * tabs.size <= maxWidth
                val scrollState = rememberScrollState()
                val trailingPaddingPx = with(density) { (HI_HIGHLIGHTER_TAB_HORIZONTAL_PADDING + 4.dp).roundToPx() }
                val showRightFade by remember(scrollState, trailingPaddingPx) {
                    derivedStateOf { scrollState.maxValue - scrollState.value > trailingPaddingPx }
                }
                val tabBounds = remember { mutableStateMapOf<ForumListSource, Pair<Int, Int>>() }
                val viewportPx = with(density) { maxWidth.roundToPx() }
                val reducedMotion = HiTheme.isReducedMotion

                LaunchedEffect(fitBalanced, selectedSource, viewportPx, tabBounds[selectedSource]) {
                    if (fitBalanced) return@LaunchedEffect
                    val (leftPx, widthPx) = tabBounds[selectedSource] ?: return@LaunchedEffect
                    val target = (leftPx + widthPx / 2 - viewportPx / 2).coerceIn(0, scrollState.maxValue)
                    if (reducedMotion) scrollState.scrollTo(target) else scrollState.animateScrollTo(target, HiMotion.spatialFast())
                }

                Row(
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (fitBalanced) {
                                Modifier
                            } else {
                                Modifier
                                    .graphicsLayer {
                                        compositingStrategy = if (showRightFade) {
                                            CompositingStrategy.Offscreen
                                        } else {
                                            CompositingStrategy.Auto
                                        }
                                    }
                                    .drawWithContent {
                                        drawContent()
                                        if (showRightFade) {
                                            val fadeWidthPx = 24.dp.toPx().coerceAtMost(size.width)
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    colors = listOf(Color.Black, Color.Transparent),
                                                    startX = size.width - fadeWidthPx,
                                                    endX = size.width,
                                                ),
                                                topLeft = Offset(size.width - fadeWidthPx, 0f),
                                                size = Size(fadeWidthPx, size.height),
                                                blendMode = BlendMode.DstIn,
                                            )
                                        }
                                    }
                                    .horizontalScroll(scrollState)
                                    .padding(horizontal = 4.dp)
                            },
                        )
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEach { entry ->
                        ForumTabItem(
                            entry = entry,
                            selected = entry.source == selectedSource,
                            onClick = { onSelectSource(entry.source) },
                            modifier = if (fitBalanced) Modifier.weight(1f)
                            else Modifier.onPlaced { tabBounds[entry.source] = it.positionInParent().x.roundToInt() to it.size.width },
                        )
                    }
                }
            }

            val manageInteraction = remember { MutableInteractionSource() }
            IconButton(onClick = onManageForumsClick, interactionSource = manageInteraction, modifier = Modifier.defaultMinSize(48.dp, 48.dp).hiPressScale(manageInteraction)) {
                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.shell_sidebar_manage_forums), tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
            }
        }
    }
}

@Composable
private fun ForumTabItem(
    entry: ForumTabEntry,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    HiHighlighterTab(
        text = entry.label,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    )
}
