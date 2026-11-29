package net.jejer.hipda.feature.imageviewer

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.jejer.hipda.R
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.hiFullscreenOverlaySafePadding
import net.jejer.hipda.ui.designsystem.feedback.hiPressScale
import net.jejer.hipda.ui.designsystem.motion.HiMotion
import net.jejer.hipda.ui.designsystem.motion.hiFadeIn
import net.jejer.hipda.ui.designsystem.motion.hiFadeOut
import net.jejer.hipda.ui.designsystem.state.HiLoadingSpinner

/** 看图底栏扣除导航栏安全区后的占位高度（顶部渐隐留白 24dp + 48dp 按钮区 + 底部 8dp），供 Snackbar 避让底栏不重叠。 */
internal val ImageViewerBottomBarHeight: Dp = 80.dp

/** 看图浮层专用暗底与渐变遮罩（严格零 `HiGlassSurface`）。 */
internal object ImageViewerPalette {
    val ScrimColor = Color.Black
    val TopBarGradient = Brush.verticalGradient(
        0.00f to Color.Black.copy(alpha = 0.46f),
        0.32f to Color.Black.copy(alpha = 0.34f),
        0.60f to Color.Black.copy(alpha = 0.16f),
        0.84f to Color.Black.copy(alpha = 0.04f),
        1.00f to Color.Transparent,
    )
    val BottomBarGradient = Brush.verticalGradient(
        0.00f to Color.Transparent,
        0.18f to Color.Black.copy(alpha = 0.04f),
        0.42f to Color.Black.copy(alpha = 0.18f),
        0.70f to Color.Black.copy(alpha = 0.36f),
        1.00f to Color.Black.copy(alpha = 0.46f),
    )
    val OriginalPillBackground = Color(0x29FFFFFF)
    val PillBackground = Color(0xCC1B1D22)
    val PillActiveBackground = Color(0xE6283344)
    val MenuSurface = Color(0xF21B1D22)
    val BorderHairline = Color(0x24FFFFFF)
    val ForegroundPrimary = Color(0xFFF5F6F8)
    val ForegroundDisabled = Color(0x66F5F6F8)
    val AccentProgress = Color(0xFF7CB7FF)
    val ProgressTrack = Color(0x47FFFFFF)
}

@Composable
internal fun ImageViewerTopBar(
    title: String?,
    currentPage: Int,
    totalPages: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val closeDesc = stringResource(R.string.image_viewer_action_close)
    val pageText = stringResource(R.string.image_viewer_page_indicator, currentPage + 1, totalPages.coerceAtLeast(1))
    val closeInteraction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth().background(ImageViewerPalette.TopBarGradient).hiFullscreenOverlaySafePadding(includeTop = true, includeBottomNav = false)) {
        Row(
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(HiShapeTokens.Full)
                    .hiPressScale(closeInteraction)
                    .clickable(closeInteraction, indication = LocalIndication.current, role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = closeDesc },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, null, tint = ImageViewerPalette.ForegroundPrimary, modifier = Modifier.size(24.dp)) }
            Spacer(Modifier.width(4.dp))
            Text(
                text = title.orEmpty(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = ImageViewerPalette.ForegroundPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Surface(shape = HiShapeTokens.Full, color = ImageViewerPalette.PillBackground, border = BorderStroke(0.5.dp, ImageViewerPalette.BorderHairline)) {
                Text(pageText, style = MaterialTheme.typography.labelLarge, color = ImageViewerPalette.ForegroundPrimary, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}

@Composable
internal fun ImageViewerBottomBar(
    downloadState: OriginalDownloadState,
    actionsEnabled: Boolean,
    isSaving: Boolean,
    isSharing: Boolean,
    onOriginalClick: () -> Unit,
    onSaveClick: () -> Unit,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fg = if (actionsEnabled) ImageViewerPalette.ForegroundPrimary else ImageViewerPalette.ForegroundDisabled
    val cancelDesc = stringResource(R.string.image_viewer_loading_cancel)
    val saveDesc = stringResource(R.string.image_viewer_action_save)
    val shareDesc = stringResource(R.string.image_viewer_action_share)
    val isCompleted = downloadState is OriginalDownloadState.Completed
    var lastVisibleDownloadState by remember { mutableStateOf(downloadState) }
    if (!isCompleted) lastVisibleDownloadState = downloadState

    val shareEnabled = actionsEnabled && !isSharing
    val shareFg = if (shareEnabled) ImageViewerPalette.ForegroundPrimary else ImageViewerPalette.ForegroundDisabled
    val saveEnabled = actionsEnabled && !isSaving
    val saveFg = if (saveEnabled) ImageViewerPalette.ForegroundPrimary else ImageViewerPalette.ForegroundDisabled

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ImageViewerPalette.BottomBarGradient)
            .hiFullscreenOverlaySafePadding(includeTop = false, includeBottomNav = true),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerIconButton(
                enabled = shareEnabled,
                contentDescription = shareDesc,
                onClick = onShareClick,
            ) {
                if (isSharing) {
                    HiLoadingSpinner(Modifier.size(22.dp), 2.dp, ImageViewerPalette.AccentProgress, ImageViewerPalette.ProgressTrack)
                } else {
                    Icon(Icons.Rounded.Share, null, tint = shareFg, modifier = Modifier.size(24.dp))
                }
            }
            Box(
                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isCompleted,
                    enter = hiFadeIn(HiMotion.effectsFast()),
                    exit = hiFadeOut(HiMotion.exit(HiMotion.effectsFast())),
                    label = "viewerOriginalPill",
                ) {
                    val activeState = if (isCompleted) lastVisibleDownloadState else downloadState
                    val activeDownloading = activeState is OriginalDownloadState.Downloading
                    ViewerOriginalPill(
                        enabled = actionsEnabled && !isCompleted,
                        semanticDescription = if (activeDownloading) cancelDesc else null,
                        onClick = onOriginalClick,
                    ) {
                        if (activeState is OriginalDownloadState.Downloading) {
                            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                                val p = activeState.progress
                                if (p != null) {
                                    CircularProgressIndicator({ p.coerceIn(0f, 1f) }, Modifier.size(20.dp), ImageViewerPalette.AccentProgress, 2.dp, ImageViewerPalette.ProgressTrack)
                                } else {
                                    HiLoadingSpinner(Modifier.size(20.dp), 2.dp, ImageViewerPalette.AccentProgress, ImageViewerPalette.ProgressTrack)
                                }
                                Icon(Icons.Rounded.Close, null, tint = ImageViewerPalette.ForegroundPrimary, modifier = Modifier.size(11.dp))
                            }
                            val pct = activeState.progress?.let { "${(it * 100f).toInt().coerceIn(0, 100)}%" }
                            Text(pct ?: stringResource(R.string.image_viewer_action_view_original), style = MaterialTheme.typography.labelLarge, color = ImageViewerPalette.ForegroundPrimary, maxLines = 1)
                        } else {
                            Text(stringResource(R.string.image_viewer_action_view_original), style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
                        }
                    }
                }
            }
            ViewerIconButton(
                enabled = saveEnabled,
                contentDescription = saveDesc,
                onClick = onSaveClick,
            ) {
                Icon(ImageViewerIcons.Download, null, tint = saveFg, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun ViewerIconButton(
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(HiShapeTokens.Full)
            .hiPressScale(interaction)
            .semantics { this.contentDescription = contentDescription }
            .clickable(interaction, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun ViewerOriginalPill(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    semanticDescription: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(HiShapeTokens.Full)
            .hiPressScale(interaction)
            .then(if (semanticDescription != null) Modifier.semantics(mergeDescendants = true) { contentDescription = semanticDescription } else Modifier)
            .clickable(interaction, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(shape = HiShapeTokens.Full, color = ImageViewerPalette.OriginalPillBackground) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content)
        }
    }
}

/** 左上角 GIF 角标：点一下切播停，动效遵循 `HiMotion.effectsFast()`，触控区 `≥ 48dp`。 */
@Composable
internal fun ImageViewerGifBadge(isPlaying: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val badgeBg by animateColorAsState(if (isPlaying) ImageViewerPalette.PillActiveBackground else ImageViewerPalette.PillBackground, HiMotion.effectsFast(), label = "gifBadgeBg")
    val iconAlpha by animateFloatAsState(if (isPlaying) 1f else 0.85f, HiMotion.effectsFast(), label = "gifBadgeAlpha")
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .hiPressScale(interaction)
            .toggleable(isPlaying, interaction, indication = LocalIndication.current, role = Role.Button, onValueChange = { onToggle() }),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(shape = HiShapeTokens.Small, color = badgeBg, border = BorderStroke(0.5.dp, ImageViewerPalette.BorderHairline)) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Icon(if (isPlaying) ImageViewerIcons.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(16.dp).graphicsLayer { alpha = iconAlpha }, ImageViewerPalette.ForegroundPrimary)
                Text(stringResource(R.string.image_viewer_gif_badge), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = ImageViewerPalette.ForegroundPrimary)
            }
        }
    }
}

/** 长按弹出的保存/分享菜单（标准 Material 3 [DropdownMenu]，触控项 ≥ 48dp，零毛玻璃，R-E14 S4）。 */
@Composable
internal fun ImageViewerLongPressMenu(expanded: Boolean, onSave: () -> Unit, onShare: () -> Unit, onDismiss: () -> Unit) {
    val colors = MenuDefaults.itemColors(textColor = ImageViewerPalette.ForegroundPrimary, leadingIconColor = ImageViewerPalette.ForegroundPrimary)
    val items = listOf(
        Triple(R.string.image_viewer_action_save, ImageViewerIcons.Download) { onDismiss(); onSave() },
        Triple(R.string.image_viewer_action_share, Icons.Rounded.Share) { onDismiss(); onShare() },
        Triple(R.string.image_viewer_action_cancel, Icons.Rounded.Close, onDismiss),
    )
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = ImageViewerPalette.MenuSurface,
        shape = HiShapeTokens.Large,
        border = BorderStroke(0.5.dp, ImageViewerPalette.BorderHairline),
    ) {
        items.forEach { (labelRes, icon, action) ->
            DropdownMenuItem(
                text = { Text(stringResource(labelRes)) },
                leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) },
                colors = colors,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                onClick = action,
            )
        }
    }
}

internal object ImageViewerIcons {
    val Download: ImageVector by lazy {
        ImageVector.Builder("ImageViewerDownload", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 4f); lineTo(12f, 15f)
                moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f)
                moveTo(5f, 19f); lineTo(19f, 19f)
            }
        }.build()
    }
    val Pause: ImageVector by lazy {
        ImageVector.Builder("ImageViewerPause", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.White)) {
                moveTo(7f, 5f); lineTo(10.5f, 5f); lineTo(10.5f, 19f); lineTo(7f, 19f); close()
                moveTo(13.5f, 5f); lineTo(17f, 5f); lineTo(17f, 19f); lineTo(13.5f, 19f); close()
            }
        }.build()
    }
}
