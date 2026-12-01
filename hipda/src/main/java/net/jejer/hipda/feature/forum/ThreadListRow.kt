package net.jejer.hipda.feature.forum

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.time.LocalDate
import net.jejer.hipda.R
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.feature.common.SafeLinkPolicy
import net.jejer.hipda.feature.common.currentHiImageLoader
import net.jejer.hipda.feature.threaddetail.body.TextColorContrastAdjuster
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThreadListLayout
import net.jejer.hipda.ui.designsystem.feedback.hiListItemPressIndication
import net.jejer.hipda.ui.shell.ForumVectorIcons

/** 窄中栏紧凑副行排版阈值（product-design.md §4.2：< 300dp 仅显示回复数，消息列表同步沿用）。 */
val FORUM_COMPACT_ROW_WIDTH_THRESHOLD: Dp = 300.dp

/** 头像布局自动退回标准行内 18dp 头像的宽度阈值（< 240dp 退回）。 */
val THREAD_ROW_AVATAR_LAYOUT_MIN_WIDTH: Dp = 240.dp

/** 极窄宽度隐藏全部头像、收窄内边距至 12dp 并精简底行的阈值（< 220dp 触发）。 */
val THREAD_ROW_ULTRA_COMPACT_WIDTH_THRESHOLD: Dp = 220.dp

/** 深色与 OLED 纯黑下已读标题弱化系数（校准 V-C1：全 20 套预设下兼顾视觉弱化与 WCAG ≥ 4.5:1）。 */
const val THREAD_TITLE_READ_DARK_ALPHA: Float = 0.74f

internal const val THREAD_ROW_SELECTED_ALPHA: Float = 0.36f
private const val THREAD_ROW_SELECTED_LIGHT_ALPHA: Float = 0.14f
private const val THREAD_ROW_SELECTED_DARK_ALPHA: Float = 0.14f
private const val STICKY_PIN_INLINE_ID: String = "sticky_pin"
internal val THREAD_ROW_AVATAR_SIZE: Dp = 18.dp
internal val THREAD_ROW_LARGE_AVATAR_SIZE: Dp = 36.dp
internal const val THREAD_AVATAR_PLACEHOLDER_LIGHT_ALPHA: Float = 0.16f
internal const val THREAD_AVATAR_PLACEHOLDER_DARK_ALPHA: Float = 0.22f
private const val THREAD_AVATAR_INITIAL_FONT_RATIO: Float = 0.55f
private const val THREAD_LARGE_AVATAR_INITIAL_FONT_RATIO: Float = 0.45f

private val StickyPinVectorIcon: ImageVector by lazy {
    ImageVector.Builder("ThreadList.StickyPin", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(14.5f, 3.5f); lineTo(20.5f, 9.5f); lineTo(19f, 11f); lineTo(18f, 10f)
            lineTo(14.5f, 13.5f); lineTo(16.5f, 15.5f); lineTo(15f, 17f); lineTo(11.8f, 13.8f)
            lineTo(4.5f, 19.5f); lineTo(10.2f, 12.2f); lineTo(7f, 9f); lineTo(8.5f, 7.5f)
            lineTo(10.5f, 9.5f); lineTo(14f, 6f); lineTo(13f, 5f); close()
        }
    }.build()
}

fun resolveThreadTitleColor(colorScheme: ColorScheme, isVisited: Boolean, darkTheme: Boolean): Color = when {
    !isVisited -> colorScheme.onSurface
    darkTheme -> colorScheme.onSurfaceVariant.copy(alpha = THREAD_TITLE_READ_DARK_ALPHA)
    else -> colorScheme.onSurfaceVariant
}

/**
 * 解析帖子标题最终前景色（支持版主 CSS 高亮色）：
 * [rowBackground] 必须是已合成的不透明底色；无效或空 [rawTitleColor] 直接回退 [resolveThreadTitleColor]。
 */
fun resolveHighlightedThreadTitleColor(
    colorScheme: ColorScheme,
    rawTitleColor: String?,
    rowBackground: Color,
    isVisited: Boolean,
    darkTheme: Boolean,
): Color {
    require(rowBackground.alpha >= 0.999f) { "rowBackground must be an already-composited opaque color" }
    val parsed = TextColorContrastAdjuster.parseCssColor(rawTitleColor)
        ?: return resolveThreadTitleColor(colorScheme, isVisited, darkTheme)
    val unread = TextColorContrastAdjuster.adjustForBackground(
        foreground = parsed,
        background = rowBackground,
        minContrastRatio = TextColorContrastAdjuster.MIN_CONTRAST_RATIO,
    )
    return if (isVisited) {
        TextColorContrastAdjuster.softenForVisited(
            unreadForeground = unread,
            background = rowBackground,
            minContrastRatio = TextColorContrastAdjuster.MIN_CONTRAST_RATIO,
        )
    } else {
        unread
    }
}

fun resolveThreadTitleFontWeight(isVisited: Boolean, isTitleBold: Boolean): FontWeight = when {
    isTitleBold && !isVisited -> FontWeight.Bold
    isTitleBold -> FontWeight.SemiBold
    !isVisited -> FontWeight.Medium
    else -> FontWeight.Normal
}

fun resolveThreadRowBackground(colorScheme: ColorScheme, selected: Boolean): Color =
    if (selected) colorScheme.secondaryContainer.copy(alpha = THREAD_ROW_SELECTED_ALPHA) else colorScheme.surface

/**
 * 帖子列表选中行不透明底色（U26）：
 * 以 `primary @ α`（浅色、深色与纯黑均为 0.14）合成于 `surfaceContainer`，不依赖 `secondaryContainer`。
 */
fun resolveThreadRowSelectedBackground(colorScheme: ColorScheme, isDark: Boolean): Color =
    colorScheme.primary.copy(alpha = if (isDark) THREAD_ROW_SELECTED_DARK_ALPHA else THREAD_ROW_SELECTED_LIGHT_ALPHA)
        .compositeOver(colorScheme.surfaceContainer)

fun resolveThreadRowZebraBackground(
    colorScheme: ColorScheme,
    index: Int,
    pureBlack: Boolean,
    zebraEnabled: Boolean = true,
): Color = if (zebraEnabled && !pureBlack && (index and 1) == 1) colorScheme.surfaceContainer else colorScheme.background

fun resolveThreadRowDividerStartIndent(
    layout: HiThreadListLayout,
    availableWidth: Dp,
    allowAvatarLayout: Boolean,
): Dp = when {
    availableWidth < THREAD_ROW_ULTRA_COMPACT_WIDTH_THRESHOLD -> 12.dp
    allowAvatarLayout &&
        layout == HiThreadListLayout.AVATAR &&
        availableWidth >= THREAD_ROW_AVATAR_LAYOUT_MIN_WIDTH -> 64.dp
    else -> 16.dp
}

internal fun resolveLargeAvatarTopOffset(titleFirstLineHeight: Dp): Dp =
    ((titleFirstLineHeight - THREAD_ROW_LARGE_AVATAR_SIZE) * 0.5f).coerceIn(2.dp, 8.dp)

/** 论坛帖子列表项：支持标准/头像布局、斑马格开关、窄宽度退让与通栏方角选中底色。 */
@Composable
fun ThreadListRow(
    item: ThreadListItem,
    rowIndex: Int,
    selected: Boolean,
    compactLayout: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    referenceDate: LocalDate? = null,
    availableWidth: Dp = Dp.Unspecified,
) {
    if (availableWidth != Dp.Unspecified) {
        ThreadListRowContent(item, rowIndex, selected, compactLayout, availableWidth, onClick, modifier, onLongClick, referenceDate)
    } else {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            ThreadListRowContent(item, rowIndex, selected, compactLayout, maxWidth, onClick, Modifier, onLongClick, referenceDate)
        }
    }
}

@Composable
private fun ThreadListRowContent(
    item: ThreadListItem,
    rowIndex: Int,
    selected: Boolean,
    compactLayout: Boolean,
    availableWidth: Dp,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)?,
    referenceDate: LocalDate?,
) {
    val cs = MaterialTheme.colorScheme
    val themeState = HiTheme.state
    val darkTheme = themeState.darkTheme
    val isUltraNarrow = availableWidth < THREAD_ROW_ULTRA_COMPACT_WIDTH_THRESHOLD
    val useAvatarLayout = themeState.threadListLayout == HiThreadListLayout.AVATAR && availableWidth >= THREAD_ROW_AVATAR_LAYOUT_MIN_WIDTH
    val showInlineAvatar = !isUltraNarrow && !useAvatarLayout
    val horizontalPadding = if (isUltraNarrow) 12.dp else 16.dp
    val effectiveCompactCount = compactLayout || isUltraNarrow
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val longClickLabel = if (onLongClick != null) stringResource(R.string.common_action_open_last_page) else null
    val stickyLabel = stringResource(R.string.forum_badge_sticky)
    val pollLabel = stringResource(R.string.forum_badge_poll)
    val yesterdayLabel = stringResource(R.string.forum_time_yesterday)
    val summary = item.summary
    val rowBg = if (selected) {
        resolveThreadRowSelectedBackground(cs, darkTheme)
    } else {
        resolveThreadRowZebraBackground(cs, rowIndex, pureBlack = false, zebraEnabled = themeState.threadListZebra)
    }
    val titleColor = remember(cs, summary.titleColor, rowBg, item.isVisited, darkTheme) {
        resolveHighlightedThreadTitleColor(cs, summary.titleColor, rowBg, item.isVisited, darkTheme)
    }
    val baseTitleStyle = if (item.isVisited) HiTheme.typography.threadTitleRead else HiTheme.typography.threadTitle
    val titleWeight = resolveThreadTitleFontWeight(item.isVisited, summary.isTitleBold)
    val titleStyle = remember(baseTitleStyle, titleWeight) {
        if (baseTitleStyle.fontWeight == titleWeight) baseTitleStyle else baseTitleStyle.copy(fontWeight = titleWeight)
    }
    val bodySmall = MaterialTheme.typography.bodySmall
    val metaNumericStyle = remember(bodySmall) { bodySmall.copy(fontFeatureSettings = "tnum") }

    val inlineContent = remember(summary.isSticky, stickyLabel, cs.onSurfaceVariant) {
        if (!summary.isSticky) emptyMap()
        else mapOf(
            STICKY_PIN_INLINE_ID to InlineTextContent(Placeholder(14.sp, 14.sp, PlaceholderVerticalAlign.TextCenter)) {
                Icon(StickyPinVectorIcon, contentDescription = stickyLabel, tint = cs.onSurfaceVariant, modifier = Modifier.fillMaxSize())
            },
        )
    }
    val titleAnnotated = remember(summary.title, summary.isSticky) {
        buildAnnotatedString {
            if (summary.isSticky) { appendInlineContent(STICKY_PIN_INLINE_ID, " "); append(" ") }
            append(summary.title)
        }
    }
    val trimmedAuthor = remember(summary.author) { summary.author.trim() }
    val authorMetaText = remember(summary.isPoll, summary.typeName, trimmedAuthor, pollLabel, isUltraNarrow) {
        if (isUltraNarrow) {
            trimmedAuthor
        } else {
            buildList(3) {
                if (trimmedAuthor.isNotEmpty()) add(trimmedAuthor)
                if (summary.isPoll) add(pollLabel)
                summary.typeName?.trim()?.takeIf { it.isNotEmpty() && (!summary.isPoll || it != pollLabel) }?.let(::add)
            }.joinToString(" · ")
        }
    }
    val countText = remember(summary.replyCountText, summary.viewCountText, effectiveCompactCount) {
        formatThreadCountText(summary.replyCountText, summary.viewCountText, effectiveCompactCount)
    }
    val rawTimeText = summary.timeUpdate?.takeIf(String::isNotBlank) ?: summary.timeCreate
    val timeText = remember(rawTimeText, referenceDate, yesterdayLabel, isUltraNarrow) {
        when {
            isUltraNarrow -> ""
            referenceDate != null -> formatThreadTime(rawTimeText, referenceDate, yesterdayLabel)
            else -> rawTimeText.trim()
        }
    }

    val rowModifier = modifier
        .fillMaxWidth()
        .background(rowBg)
        .combinedClickable(
            interactionSource = interaction,
            indication = hiListItemPressIndication(),
            onClick = onClick,
            onLongClickLabel = longClickLabel,
            onLongClick = onLongClick?.let { cb -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); cb() } },
        )
        .padding(horizontal = horizontalPadding, vertical = 12.dp)

    val textContent: @Composable ColumnScope.() -> Unit = {
        Text(
            text = titleAnnotated,
            inlineContent = inlineContent,
            style = titleStyle,
            color = titleColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showInlineAvatar && trimmedAuthor.isNotEmpty()) {
                    ThreadAuthorAvatar(summary.avatarUrl, trimmedAuthor, THREAD_ROW_AVATAR_SIZE, rowBg)
                }
                Text(authorMetaText, style = bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            if (countText.isNotEmpty() || timeText.isNotEmpty()) {
                val reservedLeftPx = if (authorMetaText.isEmpty()) 0 else with(LocalDensity.current) {
                    val avatarAndGap = if (showInlineAvatar && trimmedAuthor.isNotEmpty()) THREAD_ROW_AVATAR_SIZE + 6.dp else 0.dp
                    (avatarAndGap + 8.dp + (bodySmall.fontSize * 3.5f).toDp().coerceAtLeast(48.dp)).roundToPx()
                }
                Row(
                    modifier = Modifier.layout { measurable, constraints ->
                        val maxW = if (constraints.hasBoundedWidth && reservedLeftPx > 0) (constraints.maxWidth - reservedLeftPx).coerceAtLeast(0) else constraints.maxWidth
                        val placeable = measurable.measure(constraints.copy(maxWidth = maxW))
                        layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                    },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (countText.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(ForumVectorIcons.ChatBubble, contentDescription = null, modifier = Modifier.size(14.dp), tint = cs.onSurfaceVariant)
                            Text(countText, style = metaNumericStyle, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (timeText.isNotEmpty()) Text(timeText, style = metaNumericStyle, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
        }
    }

    if (useAvatarLayout) {
        Row(
            modifier = rowModifier,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = resolveLargeAvatarTopOffset(with(LocalDensity.current) { titleStyle.lineHeight.toDp() }))) {
                ThreadAuthorAvatar(summary.avatarUrl, trimmedAuthor, THREAD_ROW_LARGE_AVATAR_SIZE, rowBg)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                content = textContent,
            )
        }
    } else {
        Column(
            modifier = rowModifier,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = textContent,
        )
    }
}

/** 帖子列表首字母占位头像不透明底色：`primary @ α over rowBackground`（浅 0.16、深与纯黑 0.22）。 */
internal fun resolveThreadAvatarPlaceholderBackground(
    colorScheme: ColorScheme,
    rowBackground: Color,
    darkTheme: Boolean,
): Color = colorScheme.primary
    .copy(alpha = if (darkTheme) THREAD_AVATAR_PLACEHOLDER_DARK_ALPHA else THREAD_AVATAR_PLACEHOLDER_LIGHT_ALPHA)
    .compositeOver(rowBackground)

/** 帖子列表首字母占位头像前景色（保证相对占位底色对比度 ≥ 4.5:1）。 */
internal fun resolveThreadAvatarPlaceholderForeground(colorScheme: ColorScheme): Color =
    colorScheme.onPrimaryContainer

@Composable
internal fun ThreadAuthorAvatar(
    avatarUrl: String?,
    author: String,
    size: Dp,
    rowBackground: Color = MaterialTheme.colorScheme.background,
) {
    val cs = MaterialTheme.colorScheme
    val placeholderBg = resolveThreadAvatarPlaceholderBackground(cs, rowBackground, HiTheme.state.darkTheme)
    val placeholderFg = resolveThreadAvatarPlaceholderForeground(cs)
    val initial = remember(author) { author.trim().firstOrNull()?.uppercase() ?: "?" }
    val density = LocalDensity.current
    val sizePx = with(density) { size.roundToPx() }.coerceAtLeast(1)
    val initialRatio = if (size >= THREAD_ROW_LARGE_AVATAR_SIZE) THREAD_LARGE_AVATAR_INITIAL_FONT_RATIO else THREAD_AVATAR_INITIAL_FONT_RATIO
    val initialFontSize = with(density) { (size * initialRatio).toSp() }
    val initialStyle = MaterialTheme.typography.labelMedium.copy(fontSize = initialFontSize, lineHeight = initialFontSize)
    val safeAvatarUrl = remember(avatarUrl) { SafeLinkPolicy.sanitizeHttpUrl(avatarUrl) }
    val context = LocalContext.current
    val imageLoader = currentHiImageLoader()

    Box(
        Modifier.size(size).clip(HiShapeTokens.Full).background(placeholderBg).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, style = initialStyle, color = placeholderFg, maxLines = 1, softWrap = false)
        if (safeAvatarUrl != null) {
            val request = remember(context, safeAvatarUrl, sizePx) { ImageRequest.Builder(context).data(safeAvatarUrl).size(sizePx).build() }
            AsyncImage(model = request, contentDescription = null, imageLoader = imageLoader, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

private fun formatThreadCountText(reply: String, view: String, compactLayout: Boolean): String =
    if (compactLayout) reply.trim() else listOf(reply.trim(), view.trim()).filter(String::isNotEmpty).joinToString("/")
