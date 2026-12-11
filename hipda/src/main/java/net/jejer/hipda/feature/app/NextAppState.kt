package net.jejer.hipda.feature.app

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.saveable.listSaver
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.ShellSidebarEntrySaver

/** 源码兼容别名：正式枚举位于 `feature/common/ReadingNavContracts.kt`。 */
typealias SettingsGroup = net.jejer.hipda.feature.common.SettingsGroup

/** 右栏下钻栈最大深度：超出时丢弃最底下（下标 0）的条目。 */
const val MAX_DETAIL_DRILLDOWN_DEPTH: Int = 10

/** 右栏独立下钻栈条目（product-design.md §4.2：帖子 → 用户资料 / 短消息对话 / 站内链接的另一篇帖子）。 */
@Immutable
sealed interface DetailDrilldownEntry {
    @Immutable
    data class UserProfile(val uid: String, val username: String, val openThreadsTab: Boolean = false, val navId: Long = 0L) : DetailDrilldownEntry

    @Immutable
    data class SmsConversation(val args: SmsConversationArgs) : DetailDrilldownEntry

    @Immutable
    data class Thread(val args: ThreadNavArgs) : DetailDrilldownEntry
}

/** 新版应用单一导航与阅读状态源（供单栏、图标轨、铰链双栏与三栏共享，无合成跨形态路由）。 */
@Immutable
data class NextAppState(
    val selectedDestination: ShellDestination = ShellDestination.Forum,
    val selectedSidebarEntry: ShellSidebarEntry = ShellSidebarEntry.Forum(DEFAULT_FORUM_FID),
    val activeForumSource: ForumListSource = ForumListSource.Forum(DEFAULT_FORUM_FID),
    val activeMessageEntry: ShellSidebarEntry = ShellSidebarEntry.Sms,
    val lastVisitedMineEntry: ShellSidebarEntry? = null,
    val activeMineSubPage: ShellSidebarEntry? = null,
    val hingeShowingMineMenu: Boolean = false,
    val selectedThread: ThreadNavArgs? = null,
    val selectedSmsConversation: SmsConversationArgs? = null,
    val selectedSettingsGroup: SettingsGroup = SettingsGroup.Appearance,
    val isSettingsDetailOpen: Boolean = false,
    val detailDrilldownStack: List<DetailDrilldownEntry> = emptyList(),
    val isFullScreenReading: Boolean = false,
    val defaultForumFid: Int = DEFAULT_FORUM_FID,
    val loginOverlayMode: LoginOverlayMode? = null,
) {
    /** 当前右栏是否存在实际内容（非空占位）；决定中右分隔线是否允许 `列表收起`（闭合 B4-E3 ①）。 */
    val hasDetailContent: Boolean
        get() = selectedThread != null ||
            selectedSmsConversation != null ||
            detailDrilldownStack.isNotEmpty() ||
            (selectedSidebarEntry == ShellSidebarEntry.Settings && !hingeShowingMineMenu)

    /** 窄屏单栏当前是否位于二级页面（按 product-design.md §3.1 L38 退场底部导航胶囊）。 */
    val isSinglePaneSecondary: Boolean
        get() = selectedThread != null ||
            selectedSmsConversation != null ||
            detailDrilldownStack.isNotEmpty() ||
            (selectedDestination == ShellDestination.Mine && activeMineSubPage != null) ||
            (selectedSidebarEntry == ShellSidebarEntry.Settings && isSettingsDetailOpen)

    /** 当前对用户可见的帖子：下钻栈顶是帖子时取栈顶，栈空时取根帖子，栈顶是资料/短消息时为 `null`。 */
    val visibleThread: ThreadNavArgs?
        get() = when (val top = detailDrilldownStack.lastOrNull()) {
            null -> selectedThread
            is DetailDrilldownEntry.Thread -> top.args
            is DetailDrilldownEntry.UserProfile,
            is DetailDrilldownEntry.SmsConversation,
            -> null
        }

    /** 收集当前活跃的帖子 `tid`（根帖子与下钻栈内全部帖子），供 `ViewModelStore` 精准清理。 */
    fun activeThreadTids(): Set<String> = buildSet {
        selectedThread?.tid?.let(::add)
        detailDrilldownStack.forEach { entry ->
            if (entry is DetailDrilldownEntry.Thread) add(entry.args.tid)
        }
    }

    companion object {
        const val DEFAULT_FORUM_FID: Int = 2
    }
}

/** 向下钻栈压入条目并遵守 [MAX_DETAIL_DRILLDOWN_DEPTH] 深度上限（超出时丢弃最底下即下标 0 的条目）。 */
internal fun List<DetailDrilldownEntry>.pushDrilldownCapped(entry: DetailDrilldownEntry): List<DetailDrilldownEntry> {
    val next = this + entry
    return if (next.size > MAX_DETAIL_DRILLDOWN_DEPTH) next.drop(next.size - MAX_DETAIL_DRILLDOWN_DEPTH) else next
}

/**
 * 判定单栏满栈压入裁底（栈长 10→10、根详情未变、前栈去掉最底条目等于新栈去掉栈顶条目）是否属于前进过渡。
 * 同深度的其他变化（同帖重定位、截栈、不同根替换等）返回 `false`，避免误判为前进。
 */
internal fun isCappedDrilldownForwardPush(prev: NextAppState, next: NextAppState): Boolean {
    val prevStack = prev.detailDrilldownStack
    val nextStack = next.detailDrilldownStack
    return prevStack.size == MAX_DETAIL_DRILLDOWN_DEPTH &&
        nextStack.size == MAX_DETAIL_DRILLDOWN_DEPTH &&
        prev.selectedThread == next.selectedThread &&
        prev.selectedSmsConversation == next.selectedSmsConversation &&
        prevStack != nextStack &&
        prevStack.subList(1, prevStack.size) == nextStack.subList(0, nextStack.lastIndex)
}

/**
 * 判定单栏满栈压入（10→10）裁底后退回一级（10→9）是否仍回到进入前同一下层页面：
 * 进入前的 10 层下层栈去掉被裁掉的最底项（下标 0）后与返回后的 9 层栈一致，且根详情不变。
 */
internal fun isCappedDrilldownBackToSameUnderlay(enteringUnderlay: NextAppState, backTarget: NextAppState): Boolean {
    val underlayStack = enteringUnderlay.detailDrilldownStack
    val targetStack = backTarget.detailDrilldownStack
    return underlayStack.size == MAX_DETAIL_DRILLDOWN_DEPTH &&
        targetStack.size == MAX_DETAIL_DRILLDOWN_DEPTH - 1 &&
        enteringUnderlay.selectedThread == backTarget.selectedThread &&
        enteringUnderlay.selectedSmsConversation == backTarget.selectedSmsConversation &&
        underlayStack.subList(1, underlayStack.size) == targetStack
}

/**
 * 详情内打开帖子（帖内链接、资料页「TA 的帖子」）纯状态转移：
 * - 空右栏（既无根帖/会话、也无下钻栈）退化为替换根帖子；
 * - 目标 tid 等于根帖或下钻栈内某个帖子时，截断到该层并重盖 [navSeq]（保留原层非空元数据）；
 * - 否则压入栈顶并遵守 [MAX_DETAIL_DRILLDOWN_DEPTH] 裁底规则。
 */
fun applyDetailThreadDrilldown(
    state: NextAppState,
    args: ThreadNavArgs,
    navSeq: Long,
): NextAppState {
    val stamped = args.copy(openLastPage = false, navSeq = navSeq)
    if (state.selectedThread == null && state.selectedSmsConversation == null && state.detailDrilldownStack.isEmpty()) {
        return state.copy(
            selectedThread = stamped,
            selectedSmsConversation = null,
            detailDrilldownStack = emptyList(),
            hingeShowingMineMenu = false,
        )
    }
    if (state.selectedThread?.tid == stamped.tid) {
        return state.copy(
            selectedThread = mergeThreadNavArgs(state.selectedThread, stamped),
            detailDrilldownStack = emptyList(),
            hingeShowingMineMenu = false,
        )
    }
    val existingIdx = state.detailDrilldownStack.indexOfFirst { it is DetailDrilldownEntry.Thread && it.args.tid == stamped.tid }
    if (existingIdx >= 0) {
        val existing = (state.detailDrilldownStack[existingIdx] as DetailDrilldownEntry.Thread).args
        return state.copy(
            detailDrilldownStack = state.detailDrilldownStack.take(existingIdx) +
                DetailDrilldownEntry.Thread(mergeThreadNavArgs(existing, stamped)),
            hingeShowingMineMenu = false,
        )
    }
    return state.copy(
        detailDrilldownStack = state.detailDrilldownStack.pushDrilldownCapped(DetailDrilldownEntry.Thread(stamped)),
        hingeShowingMineMenu = false,
    )
}

private fun mergeThreadNavArgs(existing: ThreadNavArgs, incoming: ThreadNavArgs): ThreadNavArgs = incoming.copy(
    title = incoming.title.ifBlank { existing.title },
    fid = if (incoming.fid > 0) incoming.fid else existing.fid,
    forumName = incoming.forumName?.takeIf { it.isNotBlank() } ?: existing.forumName,
    author = incoming.author?.takeIf { it.isNotBlank() } ?: existing.author,
)

private val AllowAllScope = SaverScope { true }
private fun saveEntry(e: ShellSidebarEntry?): String? = e?.let { with(ShellSidebarEntrySaver) { AllowAllScope.save(it) } }
private fun restoreEntry(raw: Any?): ShellSidebarEntry? = (raw as? String)?.let(ShellSidebarEntrySaver::restore)

/** 供 `rememberSaveable` 与 `StateRestorationTester` 模拟进程回收无损恢复 [NextAppState] 的扁平 Saver。 */
val NextAppStateSaver: Saver<NextAppState, Any> = listSaver(
    save = { s ->
        val t = s.selectedThread
        val sms = s.selectedSmsConversation
        listOf(
            s.selectedDestination.name,
            saveEntry(s.selectedSidebarEntry),
            if (s.activeForumSource is ForumListSource.Forum) s.activeForumSource.fid else -1,
            saveEntry(s.activeMessageEntry),
            saveEntry(s.lastVisitedMineEntry),
            saveEntry(s.activeMineSubPage),
            s.hingeShowingMineMenu,
            s.isFullScreenReading,
            s.defaultForumFid,
            t?.tid, t?.title, t?.fid, t?.forumName, t?.author, t?.targetPid,
            s.detailDrilldownStack.flatMap { e ->
                when (e) {
                    is DetailDrilldownEntry.UserProfile -> listOf(
                        (if (e.openThreadsTab) "ut" else "u") + if (e.navId == 0L) "" else ":${e.navId}",
                        e.uid,
                        e.username,
                    )
                    is DetailDrilldownEntry.SmsConversation -> listOf("s", e.args.uid, "")
                    is DetailDrilldownEntry.Thread -> listOf("t", e.args.tid, e.args.title)
                }
            },
            sms?.uid,
            null,
            s.selectedSettingsGroup.name,
            s.isSettingsDetailOpen,
        )
    },
    restore = { r ->
        val fid = (r.getOrNull(2) as? Int) ?: NextAppState.DEFAULT_FORUM_FID
        val tid = r.getOrNull(9) as? String
        val smsUid = r.getOrNull(16) as? String
        @Suppress("UNCHECKED_CAST")
        val rawDrilldown = (r.getOrNull(15) as? List<String>).orEmpty()
        val drilldown = if (r.size < 20) {
            rawDrilldown.chunked(2).mapNotNull { p ->
                p.getOrNull(0)?.takeIf { it.isNotEmpty() }?.let { DetailDrilldownEntry.UserProfile(it, p.getOrNull(1).orEmpty()) }
            }
        } else {
            rawDrilldown.chunked(3).mapNotNull { p ->
                val id = p.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val name = p.getOrNull(2).orEmpty()
                val rawTag = p.getOrNull(0)
                when {
                    rawTag == "t" -> DetailDrilldownEntry.Thread(ThreadNavArgs(id, name))
                    rawTag == "s" -> DetailDrilldownEntry.SmsConversation(SmsConversationArgs(id, ""))
                    rawTag == "u" -> DetailDrilldownEntry.UserProfile(id, name)
                    rawTag == "ut" -> DetailDrilldownEntry.UserProfile(id, name, openThreadsTab = true)
                    rawTag != null && rawTag.startsWith("u:") -> DetailDrilldownEntry.UserProfile(id, name, false, rawTag.substring(2).toLongOrNull() ?: 0L)
                    rawTag != null && rawTag.startsWith("ut:") -> DetailDrilldownEntry.UserProfile(id, name, true, rawTag.substring(3).toLongOrNull() ?: 0L)
                    else -> null
                }
            }
        }
        NextAppState(
            selectedDestination = (r.getOrNull(0) as? String)?.let { runCatching { ShellDestination.valueOf(it) }.getOrNull() } ?: ShellDestination.Forum,
            selectedSidebarEntry = restoreEntry(r.getOrNull(1)) ?: ShellSidebarEntry.Forum(NextAppState.DEFAULT_FORUM_FID),
            activeForumSource = if (fid < 0) ForumListSource.TodayNew else ForumListSource.Forum(fid),
            activeMessageEntry = restoreEntry(r.getOrNull(3))?.takeIf { it == ShellSidebarEntry.Sms || it == ShellSidebarEntry.Notify } ?: ShellSidebarEntry.Sms,
            lastVisitedMineEntry = restoreEntry(r.getOrNull(4)),
            activeMineSubPage = restoreEntry(r.getOrNull(5)),
            hingeShowingMineMenu = (r.getOrNull(6) as? Boolean) ?: false,
            isFullScreenReading = (r.getOrNull(7) as? Boolean) ?: false,
            defaultForumFid = (r.getOrNull(8) as? Int) ?: NextAppState.DEFAULT_FORUM_FID,
            selectedThread = tid?.let {
                ThreadNavArgs(it, (r.getOrNull(10) as? String).orEmpty(), (r.getOrNull(11) as? Int) ?: 0, r.getOrNull(12) as? String, r.getOrNull(13) as? String, r.getOrNull(14) as? String)
            },
            selectedSmsConversation = smsUid?.let { SmsConversationArgs(it, "") },
            selectedSettingsGroup = (r.getOrNull(18) as? String)?.let { runCatching { SettingsGroup.valueOf(it) }.getOrNull() } ?: SettingsGroup.Appearance,
            isSettingsDetailOpen = (r.getOrNull(19) as? Boolean) ?: false,
            detailDrilldownStack = drilldown,
        )
    },
)
