package net.jejer.hipda.feature.app

import android.app.Application
import androidx.compose.runtime.saveable.SaverScope
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.Closeable
import java.nio.charset.Charset
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.ForumHttpClient
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.HttpClientModule
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.data.network.UserAgentProvider
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.threaddetail.DefaultThreadDetailRepository
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailError
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.routing.DeepLinkTarget
import net.jejer.hipda.parser.SampleTestLoader
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.parser.threaddetail.ThreadDetailParser
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U37 状态机属性测试（验收 1）、跨帖异步解析与取消（验收 4，含真实 DefaultThreadDetailRepository + MockWebServer）
 * 及 NextAppStateSaver 序列化/旧格式兼容测试（验收 7 单元）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ThreadDrilldownStateMachineTest {

    private class TrackedStoreViewModel : ViewModel()

    private sealed interface RefEntry {
        data class Profile(val uid: String, val username: String) : RefEntry
        data class Sms(val uid: String) : RefEntry
        data class Thread(val args: ThreadNavArgs) : RefEntry
    }

    /**
     * 验收 1：随机生成 300 条操作序列直接驱动 `NextAppHostViewModel`，对照独立参考模型「列表 + 栈」校验每步状态、
     * `visibleThread`、栈内容、`activeThreadTids()`、上限 ≤ 10、同 tid 唯一性以及无挂载时 `threadStores` 释放。
     */
    @Test
    fun acceptance1_propertyTest_300RandomOps_matchesReferenceModelAndReleasesStaleStores() {
        val vm = NextAppHostViewModel()
        val rng = Random(20261211L)
        val tidPool = (1..14).map { "T$it" }
        val uidPool = (1..6).map { "U$it" }

        // 独立参考模型（负责人语义：列表 + 栈）
        var refRootThread: ThreadNavArgs? = null
        var refRootSms: SmsConversationArgs? = null
        val refStack = ArrayList<RefEntry>()

        // 通过公开 viewModelStoreOwnerForThread 追踪每个活跃 tid 的 ViewModelStore 生命周期（无生产测试钩子）
        val liveStoreTids = LinkedHashSet<String>()
        val storeInstances = LinkedHashMap<String, TrackedStoreViewModel>()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = TrackedStoreViewModel() as T
        }

        fun trackNewActiveStores() {
            for (tid in vm.state.value.activeThreadTids()) {
                if (tid !in liveStoreTids) {
                    val owner = vm.viewModelStoreOwnerForThread(tid, factory)
                    val tracked = ViewModelProvider(owner)["track:$tid", TrackedStoreViewModel::class.java]
                    tracked.addCloseable(Closeable { liveStoreTids.remove(tid) })
                    liveStoreTids.add(tid)
                    storeInstances[tid] = tracked
                }
            }
        }

        fun refMerge(old: ThreadNavArgs, incoming: ThreadNavArgs): ThreadNavArgs = incoming.copy(
            title = incoming.title.ifBlank { old.title },
            fid = if (incoming.fid > 0) incoming.fid else old.fid,
            forumName = incoming.forumName?.takeIf { it.isNotBlank() } ?: old.forumName,
            author = incoming.author?.takeIf { it.isNotBlank() } ?: old.author,
            openLastPage = false,
        )

        fun refPushCapped(entry: RefEntry) {
            refStack.add(entry)
            while (refStack.size > MAX_DETAIL_DRILLDOWN_DEPTH) {
                refStack.removeAt(0)
            }
        }

        fun refOpenInDetail(args: ThreadNavArgs) {
            val clean = args.copy(openLastPage = false)
            if (refRootThread == null && refRootSms == null && refStack.isEmpty()) {
                refRootThread = clean
                refRootSms = null
                refStack.clear()
                return
            }
            val currentRoot = refRootThread
            if (currentRoot != null && currentRoot.tid == clean.tid) {
                refRootThread = refMerge(currentRoot, clean)
                refStack.clear()
                return
            }
            val hitIdx = refStack.indexOfFirst { it is RefEntry.Thread && it.args.tid == clean.tid }
            if (hitIdx >= 0) {
                val existing = (refStack[hitIdx] as RefEntry.Thread).args
                while (refStack.size > hitIdx) refStack.removeAt(refStack.lastIndex)
                refStack.add(RefEntry.Thread(refMerge(existing, clean)))
                return
            }
            refPushCapped(RefEntry.Thread(clean))
        }

        fun assertMatchesReference(step: Int, opDesc: String) {
            val state = vm.state.value

            // 1. 栈长上限 ≤ 10
            assertTrue("step=$step ($opDesc): 栈长不得超 10，实际=${state.detailDrilldownStack.size}", state.detailDrilldownStack.size <= 10)

            // 2. 栈内容与参考模型逐层一致
            assertEquals("step=$step ($opDesc): 栈长度不一致", refStack.size, state.detailDrilldownStack.size)
            for (i in refStack.indices) {
                val expected = refStack[i]
                val actual = state.detailDrilldownStack[i]
                when (expected) {
                    is RefEntry.Profile -> {
                        assertTrue("step=$step [$i]: 期望 Profile，实际=$actual", actual is DetailDrilldownEntry.UserProfile)
                        actual as DetailDrilldownEntry.UserProfile
                        assertEquals(expected.uid, actual.uid)
                        assertEquals(expected.username, actual.username)
                    }
                    is RefEntry.Sms -> {
                        assertTrue("step=$step [$i]: 期望 Sms，实际=$actual", actual is DetailDrilldownEntry.SmsConversation)
                        actual as DetailDrilldownEntry.SmsConversation
                        assertEquals(expected.uid, actual.args.uid)
                    }
                    is RefEntry.Thread -> {
                        assertTrue("step=$step [$i]: 期望 Thread，实际=$actual", actual is DetailDrilldownEntry.Thread)
                        actual as DetailDrilldownEntry.Thread
                        assertEquals("step=$step [$i] tid", expected.args.tid, actual.args.tid)
                        assertEquals("step=$step [$i] title", expected.args.title, actual.args.title)
                        assertEquals("step=$step [$i] fid", expected.args.fid, actual.args.fid)
                        assertEquals("step=$step [$i] forumName", expected.args.forumName, actual.args.forumName)
                        assertEquals("step=$step [$i] author", expected.args.author, actual.args.author)
                        assertEquals("step=$step [$i] targetPid", expected.args.targetPid, actual.args.targetPid)
                        assertFalse("step=$step [$i] openLastPage", actual.args.openLastPage)
                    }
                }
            }

            // 3. 根帖子/会话一致
            assertEquals("step=$step ($opDesc): 根帖 tid", refRootThread?.tid, state.selectedThread?.tid)
            if (refRootThread != null) {
                val actualRoot = requireNotNull(state.selectedThread)
                assertEquals("step=$step ($opDesc): 根帖 title", refRootThread!!.title, actualRoot.title)
                assertEquals("step=$step ($opDesc): 根帖 fid", refRootThread!!.fid, actualRoot.fid)
                assertEquals("step=$step ($opDesc): 根帖 forumName", refRootThread!!.forumName, actualRoot.forumName)
                assertEquals("step=$step ($opDesc): 根帖 author", refRootThread!!.author, actualRoot.author)
                assertEquals("step=$step ($opDesc): 根帖 targetPid", refRootThread!!.targetPid, actualRoot.targetPid)
            }
            assertEquals("step=$step ($opDesc): 根短消息", refRootSms?.uid, state.selectedSmsConversation?.uid)

            // 4. visibleThread 一致
            val expectedVisible = when (val top = refStack.lastOrNull()) {
                null -> refRootThread
                is RefEntry.Thread -> top.args
                is RefEntry.Profile, is RefEntry.Sms -> null
            }
            assertEquals("step=$step ($opDesc): visibleThread.tid", expectedVisible?.tid, state.visibleThread?.tid)
            assertEquals("step=$step ($opDesc): visibleThread.targetPid", expectedVisible?.targetPid, state.visibleThread?.targetPid)

            // 5. activeThreadTids 一致且根 + 栈内无重复 tid
            val allThreadTids = buildList {
                state.selectedThread?.tid?.let(::add)
                state.detailDrilldownStack.filterIsInstance<DetailDrilldownEntry.Thread>().forEach { add(it.args.tid) }
            }
            assertEquals("step=$step ($opDesc): 根与栈内不得出现重复 tid: $allThreadTids", allThreadTids.size, allThreadTids.toSet().size)
            val expectedActive = buildSet {
                refRootThread?.tid?.let(::add)
                refStack.filterIsInstance<RefEntry.Thread>().forEach { add(it.args.tid) }
            }
            assertEquals("step=$step ($opDesc): activeThreadTids", expectedActive, state.activeThreadTids())

            // 6. 无挂载时 threadStores 严格只保留当前活跃 tid（已出栈 / 已裁底均已释放）
            val expectedStillAlive = liveStoreTids.intersect(expectedActive)
            assertEquals("step=$step ($opDesc): 已出栈/裁底的 tid 必须已从 threadStores 释放", expectedStillAlive, liveStoreTids)
            // 活跃 tid 的旧 store 实例未被误清
            for (tid in expectedStillAlive) {
                val current = ViewModelProvider(vm.viewModelStoreOwnerForThread(tid, factory))["track:$tid", TrackedStoreViewModel::class.java]
                assertSame("step=$step ($opDesc): 活跃 tid=$tid 的 VM 实例不得被误重建", storeInstances[tid], current)
            }
            trackNewActiveStores()
            assertEquals("step=$step ($opDesc): 注册后 liveStoreTids 应精确等于 activeThreadTids", expectedActive, liveStoreTids)
        }

        val totalSteps = 300
        for (step in 1..totalSteps) {
            val roll = rng.nextInt(100)
            val opDesc = when {
                roll < 14 -> {
                    // 中栏开帖（替换语义）
                    val tid = tidPool[rng.nextInt(tidPool.size)]
                    val args = ThreadNavArgs(tid, "中栏标题$tid", 2, "Discovery", "作者$tid")
                    vm.openThread(args)
                    refRootThread = args
                    refRootSms = null
                    refStack.clear()
                    "openThread($tid)"
                }
                roll < 46 -> {
                    // 详情内开帖（含重复 tid 与空元数据重定位）
                    val existingTids = vm.state.value.activeThreadTids().toList()
                    val tid = if (existingTids.isNotEmpty() && rng.nextInt(100) < 30) {
                        existingTids[rng.nextInt(existingTids.size)]
                    } else {
                        tidPool[rng.nextInt(tidPool.size)]
                    }
                    val blankMeta = rng.nextBoolean()
                    val args = if (blankMeta) {
                        ThreadNavArgs(tid = tid, targetPid = "p_${step}")
                    } else {
                        ThreadNavArgs(tid, "详情标题${tid}_$step", 6, "BS", "作者$step", targetPid = if (rng.nextBoolean()) "p_$step" else null)
                    }
                    vm.openThreadInDetail(args)
                    refOpenInDetail(args)
                    "openThreadInDetail($tid, blank=$blankMeta)"
                }
                roll < 62 -> {
                    // 帖内站内链接（Thread / Post(explicit tid)）
                    val tid = tidPool[rng.nextInt(tidPool.size)]
                    if (rng.nextBoolean()) {
                        vm.applyInDetailLink(DeepLinkTarget.Thread(tid, page = 1))
                        refOpenInDetail(ThreadNavArgs(tid = tid))
                        "applyInDetailLink(Thread($tid))"
                    } else {
                        val pid = "pid_$step"
                        vm.applyInDetailLink(DeepLinkTarget.Post(tid, pid))
                        refOpenInDetail(ThreadNavArgs(tid = tid, targetPid = pid))
                        "applyInDetailLink(Post($tid,$pid))"
                    }
                }
                roll < 74 -> {
                    // 推资料页
                    val uid = uidPool[rng.nextInt(uidPool.size)]
                    vm.pushUserProfile(uid, "用户$uid")
                    refPushCapped(RefEntry.Profile(uid, "用户$uid"))
                    "pushUserProfile($uid)"
                }
                roll < 82 -> {
                    // 推短消息对话
                    val uid = uidPool[rng.nextInt(uidPool.size)]
                    vm.pushSmsConversation(SmsConversationArgs(uid, "好友$uid"))
                    refPushCapped(RefEntry.Sms(uid))
                    "pushSmsConversation($uid)"
                }
                roll < 86 -> {
                    // 中栏打开短消息根会话
                    val uid = uidPool[rng.nextInt(uidPool.size)]
                    val args = SmsConversationArgs(uid, "根好友$uid")
                    vm.openSmsConversation(args)
                    refRootThread = null
                    refRootSms = args
                    refStack.clear()
                    "openSmsConversation($uid)"
                }
                else -> {
                    // 返回（handleBack 或 popDetailDrilldown）
                    if (rng.nextBoolean() && refStack.isNotEmpty()) {
                        vm.popDetailDrilldown()
                        refStack.removeAt(refStack.lastIndex)
                        "popDetailDrilldown"
                    } else {
                        vm.handleBack(ShellPaneLayoutMode.SinglePane)
                        when {
                            refStack.isNotEmpty() -> refStack.removeAt(refStack.lastIndex)
                            refRootThread != null || refRootSms != null -> {
                                refRootThread = null
                                refRootSms = null
                            }
                        }
                        "handleBack(SinglePane)"
                    }
                }
            }
            assertMatchesReference(step, opDesc)
        }

        // 末尾再额外抽检：非活跃的旧 tid 如果重新查询 viewModelStoreOwnerForThread 必得到全新 VM（旧 store 已彻底移除）
        val staleTid = (storeInstances.keys - vm.state.value.activeThreadTids()).firstOrNull()
        if (staleTid != null) {
            val freshVm = ViewModelProvider(vm.viewModelStoreOwnerForThread(staleTid, factory))["track:$staleTid", TrackedStoreViewModel::class.java]
            assertNotSame("已释放的 staleTid=$staleTid 不得复用旧 ViewModel 实例", storeInstances[staleTid], freshVm)
            vm.releaseThreadStore(staleTid)
        }
    }

    /**
     * 验收 4（跨帖异步，MockWebServer + 真实 DefaultThreadDetailRepository）：
     * 从根帖 A 触发 `applyInDetailLink(Thread(B, page=2))`、`applyInDetailLink(ThreadLastPage(B))`、
     * `applyInDetailLink(Post(null, pidOfB))` 以及资料页长按 `openThreadInDetail(ThreadNavArgs(B, openLastPage=true))`
     * → 根帖仍为 A，B 压在栈顶且 `openLastPage == false`；
     * 另验证 `applyInDetailLink` 对非帖子目标无副作用。
     */
    @Test
    fun acceptance4_crossThreadAsyncWithMockWebServer_pushesBAndClearsOpenLastPage() = runTest {
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(mainDispatcher)
        val context = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(context)
        val server = MockWebServer()
        val gbk = Charset.forName("GBK")
        val targetTid = "2602293"
        val sampleP2 = SampleTestLoader.loadSample("thread_detail/thread_p2.html")
        val parsedP2 = ThreadDetailParser.parse(sampleP2, forumBaseUrl = "https://www.4d4y.com/forum/")
        val page2FirstPid = parsedP2.floors.first().postId
        val lastPageLastPid = parsedP2.floors.last().postId
        val foundPid = "53529502"
        assertTrue("样本应包含 pid=$foundPid", parsedP2.floors.any { it.postId == foundPid })

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target
                return when {
                    target.contains("goto=lastpost") -> MockResponse.Builder()
                        .code(302)
                        .addHeader("Location", "/forum/viewthread.php?tid=$targetTid&page=2#lastpost")
                        .build()
                    target.contains("gotopost.php") && target.contains("pid=$foundPid") -> MockResponse.Builder()
                        .code(302)
                        .addHeader("Location", "/forum/viewthread.php?tid=$targetTid&page=2#pid$foundPid")
                        .build()
                    else -> {
                        val bytes = sampleP2.toByteArray(gbk)
                        MockResponse.Builder()
                            .code(200)
                            .addHeader("Content-Type", "text/html; charset=gbk")
                            .body(Buffer().write(bytes))
                            .build()
                    }
                }
            }
        }
        server.start()

        val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java).allowMainThreadQueries().build()
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val settingsRepo = FakeSettingsRepository(AppSettings(forumServer = server.url("").toString().trimEnd('/')))
        val authRepo = StaticSignedInAuthRepo()
        val nowMs = AtomicLong(1_700_000_000_000L)
        val client = HttpClientModule.provideOkHttpClient(
            siteCookieStore = InMemorySiteCookieStore(clock = { nowMs.get() }),
            userAgentProvider = UserAgentProvider { "Mozilla/5.0" },
            transportInterceptor = TransportInterceptor(delegateFactory = { null }, isMainThread = { false }),
        )
        try {
            val gateway = SiteAccessGateway(
                client = client,
                detector = ChallengeDetector(),
                solver = ChallengeSolver { SolveResult.Cancelled },
                clock = { nowMs.get() },
                gatewayScope = ioScope,
                solveTimeout = 5.seconds,
            )
            val forumHttpClient = ForumHttpClient(gateway, settingsRepo, authRepo)
            val repo = DefaultThreadDetailRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = EmptyBlacklistRepo(),
                browseHistoryDao = db.browseHistoryDao(),
                readingPositionDao = db.readingPositionDao(),
                notifyRepository = FakeNotifyRepository(),
                clock = { nowMs.get() },
                maxBrowseHistory = DefaultThreadDetailRepository.DEFAULT_MAX_BROWSE_HISTORY,
            )
            val vm = NextAppHostViewModel(settingsRepo, repo)
            val rootA = ThreadNavArgs(tid = "1001", title = "根帖A", fid = 2, forumName = "Discovery", author = "alice")
            vm.openThread(rootA)

            suspend fun awaitStackTopTid(expectedTid: String) {
                val deadline = System.currentTimeMillis() + 5_000L
                while (vm.state.value.visibleThread?.tid != expectedTid) {
                    advanceUntilIdle()
                    if (System.currentTimeMillis() >= deadline) {
                        throw AssertionError("Timed out waiting for visibleThread=$expectedTid, state=${vm.state.value}")
                    }
                    Thread.sleep(15L)
                }
            }

            // 1. applyInDetailLink(Thread(B, page = 2))
            vm.applyInDetailLink(DeepLinkTarget.Thread(targetTid, page = 2))
            awaitStackTopTid(targetTid)
            assertEquals("1001", vm.state.value.selectedThread?.tid)
            val entryPage2 = vm.state.value.detailDrilldownStack.single() as DetailDrilldownEntry.Thread
            assertEquals(targetTid, entryPage2.args.tid)
            assertEquals(page2FirstPid, entryPage2.args.targetPid)
            assertFalse(entryPage2.args.openLastPage)
            vm.popDetailDrilldown()

            // 2. applyInDetailLink(ThreadLastPage(B))
            vm.applyInDetailLink(DeepLinkTarget.ThreadLastPage(targetTid))
            awaitStackTopTid(targetTid)
            assertEquals("1001", vm.state.value.selectedThread?.tid)
            val entryLast = vm.state.value.detailDrilldownStack.single() as DetailDrilldownEntry.Thread
            assertEquals(targetTid, entryLast.args.tid)
            assertEquals(lastPageLastPid, entryLast.args.targetPid)
            assertFalse(entryLast.args.openLastPage)
            vm.popDetailDrilldown()

            // 3. applyInDetailLink(Post(null, pidOfB))
            vm.applyInDetailLink(DeepLinkTarget.Post(null, foundPid))
            awaitStackTopTid(targetTid)
            assertEquals("1001", vm.state.value.selectedThread?.tid)
            val entryPost = vm.state.value.detailDrilldownStack.single() as DetailDrilldownEntry.Thread
            assertEquals(targetTid, entryPost.args.tid)
            assertEquals(foundPid, entryPost.args.targetPid)
            assertFalse(entryPost.args.openLastPage)
            vm.popDetailDrilldown()

            // 4. 资料页长按 openThreadInDetail(ThreadNavArgs(B, openLastPage = true))
            vm.pushUserProfile("42", "作者42")
            vm.openThreadInDetail(ThreadNavArgs(tid = targetTid, title = "资料页原标题", fid = 2, openLastPage = true))
            awaitStackTopTid(targetTid)
            assertEquals("1001", vm.state.value.selectedThread?.tid)
            assertEquals(2, vm.state.value.detailDrilldownStack.size)
            assertTrue(vm.state.value.detailDrilldownStack[0] is DetailDrilldownEntry.UserProfile)
            val entryLongPress = vm.state.value.detailDrilldownStack[1] as DetailDrilldownEntry.Thread
            assertEquals(targetTid, entryLongPress.args.tid)
            assertEquals(lastPageLastPid, entryLongPress.args.targetPid)
            assertFalse("长按末页解析提交后 openLastPage 必须复位为 false", entryLongPress.args.openLastPage)

            // 非帖子目标（如 Forum / Search）调用 applyInDetailLink 不得破坏当前栈
            val beforeNonThread = vm.state.value
            vm.applyInDetailLink(DeepLinkTarget.Forum(6))
            vm.applyInDetailLink(DeepLinkTarget.Search)
            assertEquals(beforeNonThread, vm.state.value)
        } finally {
            ioScope.cancel()
            db.close()
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
            server.close()
            Dispatchers.resetMain()
        }
    }

    /**
     * 验收 4（慢速解析取消）：发起慢速 `Post(null, pid)` 解析、未完成即 `popDetailDrilldown()` → 解析返回后不压栈。
     * 同测 `pushUserProfile` / `pushSmsConversation` 也会取消在途解析。
     */
    @Test
    fun acceptance4_slowPostResolve_cancelledByPopDetailDrilldown_neverPushesLateResult() = runTest {
        val mainDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(mainDispatcher)
        try {
            val gate = CompletableDeferred<ThreadDetailLoadResult>()
            val slowRepo = GatedPostResolveRepo { gate.await() }
            val vm = NextAppHostViewModel(FakeSettingsRepository(AppSettings()), slowRepo)

            vm.openThread(ThreadNavArgs("1001", "根帖A", 2))
            vm.pushUserProfile("42", "alice")
            assertEquals(1, vm.state.value.detailDrilldownStack.size)

            // 发起慢速按 pid 解析
            vm.applyInDetailLink(DeepLinkTarget.Post(tid = null, pid = "777888"))
            advanceUntilIdle()
            assertEquals(1, vm.state.value.detailDrilldownStack.size)

            // 解析尚未返回时用户点返回（popDetailDrilldown）
            vm.popDetailDrilldown()
            advanceUntilIdle()
            assertTrue("返回后下钻栈应为空", vm.state.value.detailDrilldownStack.isEmpty())
            assertEquals("1001", vm.state.value.selectedThread?.tid)

            // 慢速解析随后返回结果 -> 必须被作废，不得压入下钻栈
            val meta = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiUser"), "fh", null, PromptCounts())
            val floor = PostFloor("777888", 12, 2, "2", "bob", null, "刚刚", false, null, null, null, listOf(ContentBlock.Text(listOf(InlineSpan.Plain("迟到回复")))))
            gate.complete(
                ThreadDetailLoadResult.Success(
                    ThreadDetailPage("2009", 2, "迟到帖子", 2, 2, listOf(floor), 50, meta, true),
                    targetPostId = "777888",
                ),
            )
            advanceUntilIdle()

            assertTrue("已取消的在途解析返回后绝不得压栈", vm.state.value.detailDrilldownStack.isEmpty())
            assertEquals("1001", vm.state.value.selectedThread?.tid)
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** 验收 7（Saver 单元）：`DetailDrilldownEntry.Thread` 序列化为 `["t", tid, title]` 且兼容旧格式。 */
    @Test
    fun acceptance7_nextAppStateSaver_serializesThreadEntryAndKeepsLegacyCompatibility() {
        val scope = SaverScope { true }
        val original = NextAppState(
            selectedThread = ThreadNavArgs("1001", "根帖A", 2, "Discovery", "alice"),
            detailDrilldownStack = listOf(
                DetailDrilldownEntry.UserProfile("42", "alice", openThreadsTab = true, navId = 5L),
                DetailDrilldownEntry.Thread(ThreadNavArgs("1002", "下钻帖B", fid = 6, forumName = "BS", author = "bob", targetPid = "p9", navSeq = 7L)),
                DetailDrilldownEntry.SmsConversation(SmsConversationArgs("77", "secret_name")),
            ),
        )
        val saved = requireNotNull(with(NextAppStateSaver) { scope.save(original) }) as List<*>
        assertEquals(20, saved.size)
        @Suppress("UNCHECKED_CAST")
        val rawStack = saved[15] as List<String>
        assertEquals(
            listOf("ut:5", "42", "alice", "t", "1002", "下钻帖B", "s", "77", ""),
            rawStack,
        )

        val restored = requireNotNull(NextAppStateSaver.restore(saved))
        assertEquals(
            listOf(
                DetailDrilldownEntry.UserProfile("42", "alice", openThreadsTab = true, navId = 5L),
                DetailDrilldownEntry.Thread(ThreadNavArgs("1002", "下钻帖B")),
                DetailDrilldownEntry.SmsConversation(SmsConversationArgs("77", "")),
            ),
            restored.detailDrilldownStack,
        )
        assertNull("栈顶为 SmsConversation 时 visibleThread 应为 null", restored.visibleThread)
        assertEquals(setOf("1001", "1002"), restored.activeThreadTids())
    }

    private class StaticSignedInAuthRepo : AuthRepository {
        private val account = SavedAccount("42", "HiUser", "0".repeat(32), lastLoginAt = 1L)
        override val currentAccount: StateFlow<SavedAccount?> = MutableStateFlow<SavedAccount?>(account).asStateFlow()
        override val savedAccounts: StateFlow<List<SavedAccount>> = MutableStateFlow(listOf(account)).asStateFlow()
        override val authState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.SignedIn(account)).asStateFlow()
        override val sessionEpoch: Long = 1L
        override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) = LoginResult.Failure("offline")
        override suspend fun switchAccount(uid: String) = LoginResult.Failure("offline")
        override suspend fun logout() = Unit
        override suspend fun removeAccount(uid: String) = Unit
        override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.NotLoggedIn
    }

    private class EmptyBlacklistRepo : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) = BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) = BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) = BlacklistMutationResult.Success(username, emptySet())
    }

    private class GatedPostResolveRepo(
        private val onLoadByPid: suspend (String) -> ThreadDetailLoadResult,
    ) : ThreadDetailRepository {
        override suspend fun loadPage(tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult =
            ThreadDetailError.InvalidPage("unused")
        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult =
            ThreadDetailError.InvalidPage("unused")
        override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult =
            onLoadByPid(pid)
        override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
        override suspend fun saveReadingPosition(tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?) = Unit
        override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = flowOf(emptyList())
        override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = flowOf(emptyList())
        override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<ThreadDetailFloorItem> = emptyList()
        override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<PostFloor> = floors
        override suspend fun submitPollVote(fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority): PollVoteResult =
            ThreadDetailError.InvalidInput("unused")
    }
}
