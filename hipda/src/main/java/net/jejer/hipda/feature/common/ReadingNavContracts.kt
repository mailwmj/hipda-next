package net.jejer.hipda.feature.common

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import net.jejer.hipda.R
import net.jejer.hipda.ui.designsystem.HiCappedFontScale
import net.jejer.hipda.ui.designsystem.feedback.HiCountBadge
import net.jejer.hipda.ui.designsystem.feedback.hiPressScale
import net.jejer.hipda.ui.designsystem.glass.HiGlassState

/** 论坛列表页单一列表来源（供 `NextAppState` 与 `ForumPane`/`E1` 共享，统一宽屏左栏与窄屏标签行）。 */
@Immutable
sealed interface ForumListSource {
    data object TodayNew : ForumListSource
    data class Forum(val fid: Int) : ForumListSource
}

/** 已选中「论坛」重选后发给列表面板的一次性指令（无重放）。 */
@Immutable
sealed interface ForumReselectCommand {
    data object ScrollToTop : ForumReselectCommand
    data object ScrollToTopAndRefresh : ForumReselectCommand
}

@Immutable
data class ThreadNavArgs(
    val tid: String,
    val title: String = "",
    val fid: Int = 0,
    val forumName: String? = null,
    val author: String? = null,
    val targetPid: String? = null,
    val openLastPage: Boolean = false,
    val navSeq: Long = 0L,
)

@Immutable
data class SmsConversationArgs(
    val uid: String,
    val username: String,
)

/** 设置 5 个顶层分组（docs/design/copy.md §设置、product-design.md §7.10）。 */
enum class SettingsGroup {
    Appearance,
    ForumAndPost,
    Notification,
    NetworkAndCache,
    About,
}

@Immutable
data class ForumChromeSpec(
    val showForumTabs: Boolean,
    val useGlassTopBar: Boolean,
    val externalGlassState: HiGlassState? = null,
    val onOpenSidebar: (() -> Unit)? = null,
    val sidebarUnreadCount: Int = 0,
)

/** 窄屏侧边栏模式根页面顶栏菜单入口与未读数（供论坛、消息、搜索、我的四个根页共享）。 */
@Immutable
data class RootSidebarMenuSpec(
    val onOpenSidebar: () -> Unit,
    val unreadCount: Int = 0,
)

val LocalRootSidebarMenuSpec = compositionLocalOf<RootSidebarMenuSpec?> { null }

/** 窄屏侧边栏模式四个根页面共用的 48×48dp 顶栏菜单按钮（复用论坛顶栏图标，未读 > 0 时右上角显示与胶囊同款角标）。 */
@Composable
fun RootSidebarMenuButton(
    onClick: () -> Unit,
    unreadCount: Int = 0,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    val interaction = remember { MutableInteractionSource() }
    val expandLabel = stringResource(R.string.shell_sidebar_expand)
    val safeUnread = unreadCount.coerceAtLeast(0)
    val accessibilityDesc = if (safeUnread > 0) {
        stringResource(R.string.shell_sidebar_unread_cd, expandLabel, safeUnread)
    } else {
        expandLabel
    }
    HiCappedFontScale {
        Box(
            modifier = modifier
                .size(48.dp)
                .hiPressScale(interaction),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(
                onClick = onClick,
                interactionSource = interaction,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Menu,
                    contentDescription = accessibilityDesc,
                    tint = tint,
                    modifier = Modifier.size(22.dp),
                )
            }
            HiCountBadge(
                count = safeUnread,
                compact = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 4.dp)
                    .clearAndSetSemantics {},
            )
        }
    }
}

@Immutable
data class FullScreenToggle(val isFullScreen: Boolean, val onToggle: () -> Unit)

@Immutable
data class DetailChromeSpec(
    val showBack: Boolean,
    val fullScreenState: FullScreenToggle? = null,
    val suppressBottomGlass: Boolean = false,
)

@Immutable
data class ImageViewerPageMeta(
    val floorNumber: Int? = null,
    val author: String? = null,
    val boundsKey: String? = null,
)

@Immutable
data class ImageViewerLaunchArgs(
    val urls: List<String>,
    val initialIndex: Int = 0,
    val sourceBoundsInWindow: Rect? = null,
    val floorNumber: Int? = null,
    val author: String? = null,
    val pageMeta: List<ImageViewerPageMeta> = emptyList(),
    val thumbnailUrls: List<String?> = emptyList(),
) {
    fun floorNumberForPage(page: Int): Int? =
        if (page in pageMeta.indices) pageMeta[page].floorNumber else floorNumber

    fun authorForPage(page: Int): String? =
        if (page in pageMeta.indices) pageMeta[page].author else author

    fun boundsKeyForPage(page: Int): String? =
        pageMeta.getOrNull(page)?.boundsKey
}

@Immutable
data class ReplyRequest(
    val tid: String,
    val quotePid: String? = null,
    val quoteAuthor: String? = null,
    val quoteFloor: Int? = null,
)

enum class PaneSnackbarTarget { DetailPane, ContentArea }

@Stable
interface PaneSnackbarController {
    suspend fun show(
        message: String,
        target: PaneSnackbarTarget = PaneSnackbarTarget.ContentArea,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    )
}

object NoOpPaneSnackbarController : PaneSnackbarController {
    override suspend fun show(message: String, target: PaneSnackbarTarget, actionLabel: String?, onAction: (() -> Unit)?) = Unit
}

class SingleHostPaneSnackbarController(private val hostState: SnackbarHostState) : PaneSnackbarController {
    override suspend fun show(message: String, target: PaneSnackbarTarget, actionLabel: String?, onAction: (() -> Unit)?) {
        val duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
        if (hostState.showSnackbar(message = message, actionLabel = actionLabel, duration = duration) == SnackbarResult.ActionPerformed) {
            onAction?.invoke()
        }
    }
}

val LocalPaneSnackbarController = staticCompositionLocalOf<PaneSnackbarController> { NoOpPaneSnackbarController }
