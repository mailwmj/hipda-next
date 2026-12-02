package net.jejer.hipda.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.jejer.hipda.ui.shell.SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP

/**
 * 共享内存测试替身：基于 [MutableStateFlow] 完整实现 [SettingsRepository] 全部写方法。
 * 需要记录写入或自定义行为的单测直接继承本类并覆写对应方法即可。
 */
open class FakeSettingsRepository(
    val state: MutableStateFlow<AppSettings>,
) : SettingsRepository {

    constructor(initial: AppSettings = AppSettings()) : this(MutableStateFlow(initial))

    override val settings: StateFlow<AppSettings> = state.asStateFlow()

    override suspend fun setThemeMode(themeMode: ThemeMode) =
        state.update { it.copy(themeMode = themeMode) }

    override suspend fun setPureBlack(enabled: Boolean) =
        state.update { it.copy(pureBlack = enabled) }

    override suspend fun setLightBackground(background: LightBackground) =
        state.update { it.copy(lightBackground = background) }

    override suspend fun setThemeSeed(themeSeed: String) =
        state.update { it.copy(themeSeed = themeSeed) }

    override suspend fun setThreadListLayout(layout: ThreadListLayout) =
        state.update { it.copy(threadListLayout = layout) }

    override suspend fun setThreadListZebra(enabled: Boolean) =
        state.update { it.copy(threadListZebra = enabled) }

    override suspend fun setFontStep(step: Int) =
        state.update { it.copy(fontStep = step) }

    override suspend fun setLineSpacing(lineSpacing: LineSpacing) =
        state.update { it.copy(lineSpacing = lineSpacing) }

    override suspend fun setSwipeBackEnabled(enabled: Boolean) =
        state.update { it.copy(swipeBackEnabled = enabled) }

    override suspend fun setFollowedForums(forumIds: List<Int>) =
        state.update { it.copy(followedForums = forumIds) }

    override suspend fun setForumSwitchStyle(style: ForumSwitchStyle) =
        state.update { it.copy(forumSwitchStyle = style) }

    override suspend fun setShowStickyThreads(show: Boolean) =
        state.update { it.copy(showStickyThreads = show) }

    override suspend fun setSortByPostTime(fid: Int, sortByPostTime: Boolean) =
        state.update { it.copy(sortByPostTime = it.sortByPostTime + (fid to sortByPostTime)) }

    override suspend fun setTailEnabled(enabled: Boolean) =
        state.update { it.copy(tailEnabled = enabled) }

    override suspend fun setTailText(text: String) =
        state.update { it.copy(tailText = text) }

    override suspend fun setTailUrl(url: String) =
        state.update { it.copy(tailUrl = url) }

    override suspend fun setNotificationsEnabled(enabled: Boolean) =
        state.update { it.copy(notificationsEnabled = enabled) }

    override suspend fun setSilentModeEnabled(enabled: Boolean) =
        state.update { it.copy(silentModeEnabled = enabled) }

    override suspend fun setSilentBeginMinutes(minutes: Int) =
        state.update { it.copy(silentBeginMinutes = minutes) }

    override suspend fun setSilentEndMinutes(minutes: Int) =
        state.update { it.copy(silentEndMinutes = minutes) }

    override suspend fun setForumServer(server: String) =
        state.update { it.copy(forumServer = server) }

    override suspend fun setImageCacheLimitMb(limitMb: Int) =
        state.update { it.copy(imageCacheLimitMb = limitMb) }

    override suspend fun setPaneSplitPortrait(split: PaneSplit) =
        state.update { it.copy(paneSplitPortrait = split, paneMiddleWidthPortraitDp = null) }

    override suspend fun setPaneSplitLandscape(split: PaneSplit) =
        state.update { it.copy(paneSplitLandscape = split, paneMiddleWidthLandscapeDp = null) }

    override suspend fun setPaneMiddleWidthPortraitDp(widthDp: Int?) {
        val sanitized = widthDp?.takeIf { it >= SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP }
        state.update {
            if (sanitized != null) it.copy(paneMiddleWidthPortraitDp = sanitized, paneSplitPortrait = PaneSplit.DEFAULT)
            else it.copy(paneMiddleWidthPortraitDp = null)
        }
    }

    override suspend fun setPaneMiddleWidthLandscapeDp(widthDp: Int?) {
        val sanitized = widthDp?.takeIf { it >= SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP }
        state.update {
            if (sanitized != null) it.copy(paneMiddleWidthLandscapeDp = sanitized, paneSplitLandscape = PaneSplit.DEFAULT)
            else it.copy(paneMiddleWidthLandscapeDp = null)
        }
    }

    override suspend fun setSidebarCollapsedPortrait(collapsed: Boolean) =
        state.update { it.copy(sidebarCollapsedPortrait = collapsed) }

    override suspend fun setSidebarCollapsedLandscape(collapsed: Boolean) =
        state.update { it.copy(sidebarCollapsedLandscape = collapsed) }
}
