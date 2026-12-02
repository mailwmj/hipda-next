package net.jejer.hipda.feature.compose

import android.app.Application
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.jejer.hipda.data.local.DraftEntity
import net.jejer.hipda.data.local.DraftKey
import net.jejer.hipda.data.post.ImageUploadError
import net.jejer.hipda.data.post.ImageUploadInput
import net.jejer.hipda.data.post.ImageUploadProgress
import net.jejer.hipda.data.post.PostRepository
import net.jejer.hipda.data.post.PostSubmitRequest
import net.jejer.hipda.data.post.PostSubmitResult
import net.jejer.hipda.data.post.PrePostRequest
import net.jejer.hipda.data.post.PrePostResult
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.ui.shell.ShellHingeBoundsDp
import net.jejer.hipda.ui.shell.calculateShellPaneLayout
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * E6 单元测试：
 * - `EditorBodyDocument` 双射解析/序列化、光标插图、删图合段、安全回删、0 `[attachimg]` 暴露与 URI scheme 白名单反例；
 * - `FullEditorViewModel` 发新帖 R-D1 版块必选与分类、草稿恢复与 R-D6 S2 清空/删空必调 `deleteDraft`（撤回即红）；
 * - 快速回复 0 丢失交接、内联校验文案、0ms 提交/冷却/失败保输入；
 * - §4.2 多栏投放纯函数矩阵与 `FullEditorSavedStateSaver` 进程重建往返。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class FullEditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun editorBodyDocument_roundTripsAttachImgTags_insertsAtCursor_andNeverExposesRawTags() {
        val doc0 = EditorBodyDocument.parse("前文内容后文", selectionStart = 4, selectionEnd = 4)
        assertEquals(1, doc0.blocks.size)
        assertEquals(4, doc0.activeSelectionStart)
        assertEquals(4, doc0.activeSelectionEnd)

        val doc1 = doc0.insertImageAtCursor("1721001")
        assertEquals(3, doc1.blocks.size)
        assertEquals("前文内容", (doc1.blocks[0] as EditorBodyBlock.Text).text)
        assertEquals("1721001", (doc1.blocks[1] as EditorBodyBlock.Image).imageId)
        assertEquals("后文", (doc1.blocks[2] as EditorBodyBlock.Text).text)
        assertEquals(setOf("1721001"), doc1.insertedImageIds())
        assertEquals(6, doc1.plainTextTrimmedCodePoints())

        val serialized = doc1.serialize()
        assertEquals("前文内容\n[attachimg]1721001[/attachimg]\n后文", serialized)

        val reparsed = EditorBodyDocument.parse(serialized)
        assertEquals(3, reparsed.blocks.size)
        assertEquals("前文内容", (reparsed.blocks[0] as EditorBodyBlock.Text).text)
        assertEquals("1721001", (reparsed.blocks[1] as EditorBodyBlock.Image).imageId)
        assertEquals("后文", (reparsed.blocks[2] as EditorBodyBlock.Text).text)
        assertTrue(
            "UI 文本块严禁残留原始 [attachimg] 标签",
            reparsed.blocks.filterIsInstance<EditorBodyBlock.Text>().none { it.text.contains("[attachimg]") },
        )

        // 连续两张图片 + 段首 Backspace 删除前图合段
        val doc2 = reparsed.updateSelection(reparsed.lastTextBlockId, 0, 0).insertImageAtCursor("1721002")
        assertEquals("前文内容\n[attachimg]1721001[/attachimg]\n[attachimg]1721002[/attachimg]\n后文", doc2.serialize())
        val afterBackspace = doc2.backspaceAtCursor()
        assertEquals(setOf("1721001"), afterBackspace.insertedImageIds())
        assertEquals("前文内容\n[attachimg]1721001[/attachimg]\n后文", afterBackspace.serialize())

        // 粘贴含 [attachimg] 文本也立即透明转为缩略图块
        val pasted = EditorBodyDocument.empty().updateTextBlock("t0", "图文[attachimg]9988[/attachimg]混排", 0, 0)
        assertEquals(setOf("9988"), pasted.insertedImageIds())
        assertTrue(pasted.blocks.filterIsInstance<EditorBodyBlock.Text>().none { it.text.contains("[attachimg]") })
    }

    @Test
    fun uploadContentUriWhitelist_allowsValidContentUri_andRejectsAllDangerousSchemes() {
        assertTrue(isAllowedUploadContentUri(Uri.parse("content://media/external/images/media/42")))
        assertTrue(isAllowedUploadContentUri(Uri.parse("content://com.android.providers.media.documents/document/image%3A101")))

        val dangerous = listOf(
            null,
            Uri.parse(""),
            Uri.parse("file:///etc/passwd"),
            Uri.parse("file:///sdcard/DCIM/a.jpg"),
            Uri.parse("javascript:alert(1)"),
            Uri.parse("intent://scan/#Intent;scheme=zxing;end"),
            Uri.parse("data:image/png;base64,AAAA"),
            Uri.parse("http://example.com/a.jpg"),
            Uri.parse("https://example.com/a.jpg"),
            Uri.parse("mailto:user@example.com"),
            Uri.parse("android.resource://net.jejer.hipda/drawable/ic_launcher"),
            Uri.parse("content:///missing_authority"),
            Uri.parse("content://media/path with space"),
        )
        for (bad in dangerous) {
            assertFalse("不安全或非法 URI 必须被拦截: $bad", isAllowedUploadContentUri(bad))
        }
    }

    @Test
    fun newThreadFromTodayNew_rD1_requiresPositiveFidBeforeDraftAndPrePost() = runTest(testDispatcher) {
        val draftFid6 = DraftEntity(DraftKey.newThread("6").value, subject = "旧草稿标题六字以上", typeId = "12", content = "这是之前保存的交易区草稿正文内容", updatedAt = 1_000L)
        val postRepo = FakePostRepository(initialDrafts = mapOf(draftFid6.key to draftFid6)).apply {
            prePostHandler = { req ->
                val fid = (req as PrePostRequest.NewThread).fid
                PrePostResult.Success(
                    defaultSamplePrePostInfo(
                        typeOptions = if (fid == 6) linkedMapOf("0" to "分类", "12" to "出二手", "13" to "求购") else emptyMap(),
                        typeId = "0",
                    ),
                )
            }
        }
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }

        // 从今日新帖打开（initialFid = null）：未选版块，0 次 PrePost，0 次草稿读写
        vm.open(FullEditorRequest.NewThread(initialFid = null))
        advanceUntilIdle()
        assertNull("R-D1：今日新帖打开时版块必须未选中", vm.uiState.value.selectedFid)
        assertTrue("R-D1：未选版块前不得发起 fetchPrePost", postRepo.prePostRequests.isEmpty())

        // 直接点发送 -> 内联校验「请选择版块」
        vm.submit()
        assertEquals(FullEditorValidationError.SelectForum, vm.uiState.value.validationError)
        assertTrue(postRepo.submitRequests.isEmpty())

        // 未选版块时退出 -> 不得写入任何非法草稿
        vm.onSubjectChanged("临时输入未选版块")
        vm.requestClose()
        advanceUntilIdle()
        assertTrue("R-D1：未选版块退出不得写草稿", postRepo.saveDraftCalls.isEmpty())

        // 重新打开并选择正整数版块 fid=6 -> 立即加载 new:6 草稿并预取 PrePost 分类
        vm.open(FullEditorRequest.NewThread(initialFid = null))
        advanceUntilIdle()
        vm.selectForum(6)
        advanceUntilIdle()
        assertEquals(6, vm.uiState.value.selectedFid)
        assertEquals(1, postRepo.prePostRequests.size)
        assertEquals(PrePostRequest.NewThread(6), postRepo.prePostRequests.single())
        assertEquals("旧草稿标题六字以上", vm.uiState.value.subject)
        assertEquals("12", vm.uiState.value.selectedTypeId)
        assertTrue(vm.uiState.value.showDraftRestoredBanner)
        assertTrue(vm.uiState.value.hasSelectableCategories)
    }

    /**
     * 闭合 R-D6 S2（撤回即红）：
     * 1. 恢复已有草稿后手动删空内容退出 -> 必须显式调用 `deleteDraft`，下次重开绝不复活；
     * 2. 恢复已有草稿后点横条「清空」-> 必须显式调用 `deleteDraft`；
     * 3. 快速回复交接带入已有 `reply:<tid>` 草稿后手动删空退出 -> 同样必须显式调用 `deleteDraft`。
     */
    @Test
    fun rD6S2_clearingOrEmptyingRestoredDraft_explicitlyCallsDeleteDraftAndNeverResurrects() = runTest(testDispatcher) {
        val newKey = DraftKey.newThread("2")
        val replyKey = DraftKey.reply("2608001")
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(
                newKey.value to DraftEntity(newKey.value, subject = "老草稿标题测试", content = "老草稿正文内容测试", updatedAt = 1_000L),
                replyKey.value to DraftEntity(replyKey.value, content = "快速回复遗留草稿", updatedAt = 1_000L),
            ),
        )
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }
        val events = mutableListOf<FullEditorEvent>()
        val collectJob = launch { vm.events.collect { events += it } }

        // 1. 发新帖恢复旧草稿 -> 手动删空标题与正文 -> 退出必须调用 deleteDraft(new:2) 且不弹已保存草稿
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.hadPersistedDraft)
        vm.onSubjectChanged("")
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "", 0, 0)
        vm.requestClose()
        advanceUntilIdle()
        assertTrue("R-D6 S2：手动删空旧草稿退出必须显式调用 deleteDraft", newKey in postRepo.deleteDraftCalls)
        assertNull("删除后草稿表内不得残留 new:2", postRepo.draftFor(newKey))
        assertTrue("清空旧草稿退出不得弹已保存草稿", events.none { it is FullEditorEvent.DraftSaved })

        // 重开验证绝不复活
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertEquals("", vm.uiState.value.subject)
        assertTrue(vm.uiState.value.body.isVisuallyEmpty())
        assertFalse(vm.uiState.value.showDraftRestoredBanner)
        vm.requestClose()
        advanceUntilIdle()

        // 2. 点横条「清空」同样显式 deleteDraft
        postRepo.saveDraft(newKey, subject = "第二份草稿标题", content = "第二份草稿正文内容")
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.showDraftRestoredBanner)
        vm.clearRestoredDraft()
        advanceUntilIdle()
        assertNull(postRepo.draftFor(newKey))
        assertFalse(vm.uiState.value.hadPersistedDraft)
        vm.requestClose()
        advanceUntilIdle()

        // 3. 快速回复交接存在 reply:2608001 持久化草稿 -> 手动删空退出必须显式调用 deleteDraft(reply:2608001)
        vm.open(
            FullEditorRequest.fromHandoff(
                FullEditorHandoff(tid = "2608001", fid = 2, text = "快速回复遗留草稿", selectionStart = 8, selectionEnd = 8),
            ),
        )
        advanceUntilIdle()
        assertTrue("交接时应侦测到已有 reply 草稿以守住 R-D6 S2", vm.uiState.value.hadPersistedDraft)
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "   ", 0, 0)
        vm.requestClose()
        advanceUntilIdle()
        assertTrue("R-D6 S2：回复交接删空旧草稿退出必须显式调用 deleteDraft", replyKey in postRepo.deleteDraftCalls)
        assertNull(postRepo.draftFor(replyKey))

        collectJob.cancel()
    }

    @Test
    fun validationSubmitCooldownAndFailurePreservation_matchCopyAndDesignSpec() = runTest(testDispatcher) {
        val nowMs = { 10_000L + testScheduler.currentTime }
        val submitGate = CompletableDeferred<PostSubmitResult>()
        val postRepo = FakePostRepository(nowMs = nowMs).apply {
            prePostHandler = {
                PrePostResult.Success(
                    defaultSamplePrePostInfo(
                        typeOptions = linkedMapOf("0" to "分类", "56" to "Discovery"),
                        typeId = "0",
                    ),
                )
            }
            submitHandler = { submitGate.await() }
        }
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository(), nowMs)

        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()

        // 依次触发：请选择分类 -> 请输入标题 -> 标题至少 6 个字 -> 内容至少 6 个字
        vm.submit()
        assertEquals(FullEditorValidationError.SelectCategory, vm.uiState.value.validationError)

        vm.selectCategory("56")
        vm.submit()
        assertEquals(FullEditorValidationError.EnterTitle, vm.uiState.value.validationError)

        vm.onSubjectChanged("五字短标题")
        vm.submit()
        assertEquals(FullEditorValidationError.TitleTooShort, vm.uiState.value.validationError)

        vm.onSubjectChanged("满六个字的完整标题")
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "短正文", 3, 3)
        vm.submit()
        assertEquals(FullEditorValidationError.ContentTooShort, vm.uiState.value.validationError)

        // 合法输入 -> 0ms 进入 isSubmitting，失败留原地保输入
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "这是一段超过六个字的完整帖子正文内容", 18, 18)
        vm.submit()
        assertTrue("点击发送必须 0ms 进入提交中状态", vm.uiState.value.isSubmitting)

        submitGate.complete(PostSubmitResult.NetworkError("SocketTimeoutException"))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isSubmitting)
        assertTrue(vm.uiState.value.isOpen)
        assertEquals("满六个字的完整标题", vm.uiState.value.subject)
        assertEquals("这是一段超过六个字的完整帖子正文内容", vm.uiState.value.body.serialize())
        assertNotNull(vm.uiState.value.inlineError)

        // 服务器返回冷却 -> 进入倒计时，期间输入不丢失且仍可编辑；18s 倒计时归零后恢复可提交
        postRepo.submitHandler = { PostSubmitResult.CooldownActive(18) }
        vm.submit()
        runCurrent()
        assertEquals(18, vm.uiState.value.cooldownSeconds)
        assertEquals(18, vm.uiState.value.inlineError?.cooldownMessageSeconds)
        vm.onSubjectChanged("冷却期间继续完善标题内容")
        assertEquals("冷却期间继续完善标题内容", vm.uiState.value.subject)
        advanceTimeBy(18_000L)
        runCurrent()
        assertEquals(0, vm.uiState.value.cooldownSeconds)
    }

    @Test
    fun placementRulesAndSavedStateSaver_matchSection42AndPreserveOpenEditorAcrossProcessDeath() {
        // 单栏 411×891 -> FullScreen
        assertEquals(FullEditorPlacement.FullScreen, resolveFullEditorPlacement(calculateShellPaneLayout(411f, 891f), 891f))
        // 矮屏 891×411 -> FullScreen
        assertEquals(FullEditorPlacement.FullScreen, resolveFullEditorPlacement(calculateShellPaneLayout(891f, 411f), 411f))
        // 2 栏 640×1024 -> CenteredModal, 宽 min(640-48, 680)=592dp
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(calculateShellPaneLayout(640f, 1024f), 1024f))
        assertEquals(592f, calculateCenteredModalWidthDp(640f).value, 0.1f)
        // 物理铰链双栏 749×559 -> CenteredModal
        val hinge = calculateShellPaneLayout(749f, 559f, hingeBoundsDp = ShellHingeBoundsDp(371f, 378f))
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(hinge, 559f))
        // 三栏 749×559（右栏 411 < 560）-> CenteredModal, 宽 680dp
        val fold8 = calculateShellPaneLayout(749f, 559f)
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(fold8, 559f, fold8.rightPaneWidthDp.toFloat()))
        assertEquals(680f, calculateCenteredModalWidthDp(749f).value, 0.1f)
        // 三栏 933×696（右栏 448 < 560）-> CenteredModal, 宽 680dp
        val w933 = calculateShellPaneLayout(933f, 696f)
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(w933, 696f, w933.rightPaneWidthDp.toFloat()))
        // 平板 1280×800（右栏 680 ≥ 560）-> RightPane
        val w1280 = calculateShellPaneLayout(1280f, 800f)
        assertEquals(FullEditorPlacement.RightPane, resolveFullEditorPlacement(w1280, 800f, w1280.rightPaneWidthDp.toFloat()))

        // FullEditorSavedStateSaver 进程恢复往返
        val original = FullEditorSavedState(
            isOpen = true,
            mode = FullEditorMode.QuotePost("2609001", 2, "502", "alice", 2, "linus_hi"),
            selectedFid = 2,
            selectedTypeId = "56",
            subject = "",
            serializedBody = "第一段\n[attachimg]7788[/attachimg]\n第二段",
            selectionStart = 2,
            selectionEnd = 3,
            uploadedImageIds = listOf("7788", "7789"),
            hadPersistedDraft = true,
            showDraftRestoredBanner = true,
            activeTextBlockOrdinal = 1,
        )
        val allowAll = androidx.compose.runtime.saveable.SaverScope { true }
        val saved = with(FullEditorSavedStateSaver) { allowAll.save(original) }
        val restored = FullEditorSavedStateSaver.restore(requireNotNull(saved))
        assertEquals(original, restored)

        // quoteRestoredFromDraft = true 往返保真（B1）
        val draftRestoredQuote = original.copy(
            mode = FullEditorMode.QuotePost("2609001", 2, "502", "alice", 2, "linus_hi", quoteRestoredFromDraft = true),
        )
        val savedDraftQuote = with(FullEditorSavedStateSaver) { allowAll.save(draftRestoredQuote) }
        assertEquals(draftRestoredQuote, FullEditorSavedStateSaver.restore(requireNotNull(savedDraftQuote)))

        // QuickReplyTargetSaver 往返保真 quoteRestoredFromDraft（B1）
        val qrDraftTarget = QuickReplyTarget("2609001", 2, QuickReplyMode.QuotePost, "502", "alice", 2, "linus_hi", quoteRestoredFromDraft = true)
        val savedQr = with(QuickReplyTargetSaver) { allowAll.save(qrDraftTarget) }
        assertEquals(qrDraftTarget, QuickReplyTargetSaver.restore(requireNotNull(savedQr)))
    }

    @Test
    fun activeOrFailedUploads_blockSubmitInPlaceWithoutLosingInput_untilResolved() = runTest(testDispatcher) {
        val stream1 = MutableSharedFlow<ImageUploadProgress>(extraBufferCapacity = 4)
        val stream2 = MutableSharedFlow<ImageUploadProgress>(extraBufferCapacity = 4)
        val uri1 = Uri.parse("content://net.jejer.hipda.test/media/p1.jpg")
        val uri2 = Uri.parse("content://net.jejer.hipda.test/media/p2.jpg")
        val uploadRepo = FakeImageUploadRepository { input, _, _, _ ->
            val u = (input as ImageUploadInput.ContentUri).uri
            if (u == uri1) stream1 else stream2
        }
        val postRepo = FakePostRepository()
        val vm = FullEditorViewModel(postRepo, uploadRepo, FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }

        vm.open(FullEditorRequest.fromHandoff(FullEditorHandoff(tid = "2608009", fid = 2, text = "带图回复测试文本", selectionStart = 8, selectionEnd = 8)))
        advanceUntilIdle()

        vm.onPickImages(listOf(uri1, uri2))
        advanceUntilIdle()
        assertEquals(1 to 2, vm.uiState.value.uploadSummaryProgress)
        // 上传中点发送 -> 原地提示且不丢输入
        vm.submit()
        assertTrue(postRepo.submitRequests.isEmpty())
        assertEquals(net.jejer.hipda.R.string.compose_upload_in_progress_hint, vm.uiState.value.inlineError?.uiError?.messageRes)
        assertEquals("带图回复测试文本", vm.uiState.value.body.serialize())

        // 第一张成功、第二张失败 -> 汇总消失但仍因失败图拦截发送
        stream1.emit(ImageUploadProgress.Succeeded("9001", 1024L, true))
        stream2.emit(ImageUploadProgress.Failed(ImageUploadError.NetworkError("timeout")))
        advanceUntilIdle()
        assertNull(vm.uiState.value.uploadSummaryProgress)
        vm.submit()
        assertTrue(postRepo.submitRequests.isEmpty())
        assertEquals(net.jejer.hipda.R.string.compose_upload_has_failed_hint, vm.uiState.value.inlineError?.uiError?.messageRes)

        // 移除失败项后即可正常发送，并带上第一张图片附件
        val failedId = vm.uiState.value.uploads.first { it.isFailed }.localId
        vm.removeUpload(failedId)
        vm.submit()
        advanceUntilIdle()
        assertEquals(1, postRepo.submitRequests.size)
        assertEquals(listOf("9001"), postRepo.submitRequests.single().newAttachments)
    }

    /**
     * B1 ① 撤回即红：
     * - 已打开状态下收到同一草稿键的重复 `open()` 请求（如 1280dp 右栏编辑时误点中栏「发新帖」）：不重置标题/正文/已传图，仅递增聚焦信号；
     * - 收到不同草稿键请求：先按退出规则保存旧会话草稿并发送「已保存草稿」事件（或空旧草稿调 `deleteDraft`），再切到新会话并加载其草稿。
     */
    @Test
    fun b1_openWhileOpen_sameDraftKeyPreservesAndFocuses_differentDraftKeySavesAndSwitches() = runTest(testDispatcher) {
        val keyFid2 = DraftKey.newThread("2")
        val keyFid6 = DraftKey.newThread("6")
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(
                keyFid6.value to DraftEntity(keyFid6.value, subject = "交易区已有草稿标题", content = "交易区旧草稿正文内容", updatedAt = 1_000L),
            ),
        )
        val uploadRepo = FakeImageUploadRepository()
        val vm = FullEditorViewModel(postRepo, uploadRepo, FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }
        val events = mutableListOf<FullEditorEvent>()
        val job = launch { vm.events.collect { events += it } }

        // 1. 打开 fid=2 发新帖，填写标题、正文并上传一张图片
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        vm.onSubjectChanged("在编 Discovery 标题")
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "在编 Discovery 正文内容", 14, 14)
        vm.onPickImages(listOf(Uri.parse("content://net.jejer.hipda.test/media/stay1.jpg")))
        advanceUntilIdle()
        val focusBefore = vm.uiState.value.focusRequestVersion
        val sessionBefore = vm.uiState.value.sessionId
        assertEquals(listOf("1721001"), vm.uiState.value.uploadedImageIds)

        // 2. 同一草稿键再次请求 open(NewThread(2)) -> 不重置任何内容，仅触发重新聚焦
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertEquals("同草稿键不得重建会话", sessionBefore, vm.uiState.value.sessionId)
        assertTrue("同草稿键应触发重新聚焦现有编辑器", vm.uiState.value.focusRequestVersion > focusBefore)
        assertEquals("在编 Discovery 标题", vm.uiState.value.subject)
        assertEquals("在编 Discovery 正文内容", vm.uiState.value.body.serialize())
        assertEquals(listOf("1721001"), vm.uiState.value.uploadedImageIds)
        assertTrue("同草稿键幂等不得保存/弹草稿", events.isEmpty())

        // 3. 切换到不同草稿键 NewThread(6) -> 先存 new:2 草稿并弹「已保存草稿」，再载入 new:6 既有草稿
        vm.open(FullEditorRequest.NewThread(initialFid = 6))
        advanceUntilIdle()
        val savedFid2 = postRepo.draftFor(keyFid2)
        assertNotNull("跨会话切换前必须先保存前序草稿 new:2", savedFid2)
        assertEquals("在编 Discovery 标题", savedFid2?.subject)
        assertEquals("在编 Discovery 正文内容", savedFid2?.content)
        assertEquals(listOf("1721001"), savedFid2?.attachments)
        assertTrue("跨会话保存前序非空草稿必须发出 DraftSaved 事件", events.any { it is FullEditorEvent.DraftSaved && it.draftKey == keyFid2 })
        assertEquals(6, vm.uiState.value.selectedFid)
        assertEquals("交易区已有草稿标题", vm.uiState.value.subject)
        assertEquals("交易区旧草稿正文内容", vm.uiState.value.body.serialize())
        assertTrue(vm.uiState.value.showDraftRestoredBanner)

        // 4. 在 fid=6 删空已恢复草稿后切回 fid=2 -> 必须按 R-D6 S2 删除 new:6 且恢复刚保存的 new:2
        vm.onSubjectChanged("")
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "", 0, 0)
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertTrue("切离已删空的旧草稿会话必须调用 deleteDraft(new:6)", keyFid6 in postRepo.deleteDraftCalls)
        assertNull(postRepo.draftFor(keyFid6))
        assertEquals("在编 Discovery 标题", vm.uiState.value.subject)
        assertEquals("在编 Discovery 正文内容", vm.uiState.value.body.serialize())
        assertEquals(listOf("1721001"), vm.uiState.value.uploadedImageIds)

        job.cancel()
    }

    /**
     * B1 ② 撤回即红：
     * 在 `QuickReplySheet` 恢复既有 `reply:<tid>` 草稿后手动删空为 `""`，再点「展开全屏 / 插入图片」交接完整编辑器：
     * 1. `handoff.text == ""` 是权威内容，完整编辑器绝不得从数据库重新覆盖/复活旧草稿；
     * 2. `hadPersistedDraft` 随 `handoff` 透传，随后退出空编辑器必须按 `R-D6 S2` 显式调用 `deleteDraft(reply:<tid>)`。
     */
    @Test
    fun b1_quickReplyEmptyHandoff_neverResurrectsOldDraft_andDeletesOnClosePerRD6S2() = runTest(testDispatcher) {
        val tid = "2608099"
        val replyKey = DraftKey.reply(tid)
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(
                replyKey.value to DraftEntity(replyKey.value, content = "上次未发出的旧草稿", attachments = listOf("7011"), updatedAt = 1_000L),
            ),
        )
        val authRepo = FakeQuickReplyAuthRepository()
        val qrVm = QuickReplyViewModel(postRepo, authRepo) { 10_000L }
        val editorVm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }
        val editorEvents = mutableListOf<FullEditorEvent>()
        val collectJob = launch { editorVm.events.collect { editorEvents += it } }

        // 1. 快速回复恢复旧草稿，用户手动删空为 "" 后点击「插入图片」交接
        qrVm.open(QuickReplyTarget(tid = tid, fid = 2))
        advanceUntilIdle()
        assertEquals("上次未发出的旧草稿", qrVm.uiState.value.text)
        assertTrue(qrVm.uiState.value.hadPersistedDraft)

        qrVm.onTextChanged("")
        val handoff = qrVm.onHandoffToFullEditor(text = "", selectionStart = 0, selectionEnd = 0, openImagePickerImmediately = true)
        assertEquals("", handoff.text)
        assertTrue("handoff 必须透传 hadPersistedDraft=true", handoff.hadPersistedDraft)
        assertFalse("空正文交接不应展示已恢复草稿横条", handoff.showDraftRestoredBanner)

        // 2. 完整编辑器承接：正文必须保持空串（绝不复活旧草稿），也不复活旧附件
        editorVm.open(FullEditorRequest.fromHandoff(handoff))
        advanceUntilIdle()
        assertEquals("快速回复删空交接后绝不得复活旧草稿正文", "", editorVm.uiState.value.body.serialize())
        assertTrue("空正文交接不得复活旧草稿附件", editorVm.uiState.value.uploads.isEmpty())
        assertTrue("必须保留 hadPersistedDraft=true 以守住 R-D6 S2", editorVm.uiState.value.hadPersistedDraft)
        assertFalse(editorVm.uiState.value.showDraftRestoredBanner)

        // 3. 退出空编辑器 -> 按 R-D6 S2 显式 deleteDraft 且不弹「已保存草稿」
        editorVm.requestClose()
        advanceUntilIdle()
        assertTrue("空退时必须显式删除被快速回复删空的旧草稿", replyKey in postRepo.deleteDraftCalls)
        assertNull("旧草稿必须已从草稿表彻底清除", postRepo.draftFor(replyKey))
        assertTrue(editorEvents.none { it is FullEditorEvent.DraftSaved })

        // 4. 再次重开确认旧草稿彻底消失、绝不复活
        qrVm.open(QuickReplyTarget(tid = tid, fid = 2))
        advanceUntilIdle()
        assertEquals("", qrVm.uiState.value.text)
        assertFalse(qrVm.uiState.value.hadPersistedDraft)

        collectJob.cancel()
    }

    /** U32 验收 4（完整编辑器路径）：草稿 `quotePid = "p9"` 使整帖回复恢复成 `QuotePost` 并交接至完整编辑器，点 `清空` 还原为 `ReplyThread` 并提交 `PostSubmitRequest.ReplyThread`。 */
    @Test
    fun u32_clearRestoredQuoteDraft_restoresReplyThreadAndSubmitsReplyThread() = runTest(testDispatcher) {
        val tid = "2608199"
        val replyKey = DraftKey.reply(tid)
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(
                replyKey.value to DraftEntity(replyKey.value, content = "半截引用草稿正文", quotePid = "p9", updatedAt = 1_000L),
            ),
        )
        val authRepo = FakeQuickReplyAuthRepository()
        val qrVm = QuickReplyViewModel(postRepo, authRepo) { 10_000L }
        val editorVm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }

        // 1. 底部回复以 ReplyThread 打开，被草稿 quotePid="p9" 恢复为 QuotePost，再展开至完整编辑器
        qrVm.open(QuickReplyTarget(tid = tid, fid = 2, mode = QuickReplyMode.ReplyThread, threadAuthor = "楼主A")) { pid ->
            if (pid == "p9") 9 to "末楼作者" else null
        }
        advanceUntilIdle()
        assertEquals(QuickReplyMode.QuotePost, qrVm.uiState.value.target.mode)
        val handoff = qrVm.onHandoffToFullEditor(qrVm.uiState.value.text, 4, 4, openImagePickerImmediately = false)

        editorVm.open(FullEditorRequest.fromHandoff(handoff))
        advanceUntilIdle()
        val openedMode = editorVm.uiState.value.mode
        assertTrue("交接进入完整编辑器时应处于草稿恢复的 QuotePost", openedMode is FullEditorMode.QuotePost && openedMode.targetPid == "p9")
        assertTrue(editorVm.uiState.value.showDraftRestoredBanner)

        // 2. 点横条「清空」：删除草稿并将模式还原为 ReplyThread，且不重拉 PrePost（B2）
        val prePostCountBeforeClear = postRepo.prePostRequests.size
        editorVm.clearRestoredDraft()
        advanceUntilIdle()
        val clearedMode = editorVm.uiState.value.mode
        assertTrue("点清空后模式必须还原为 ReplyThread，实际：$clearedMode", clearedMode is FullEditorMode.ReplyThread)
        assertEquals(tid, (clearedMode as FullEditorMode.ReplyThread).tid)
        assertFalse(editorVm.uiState.value.showDraftRestoredBanner)
        assertNull(postRepo.draftFor(replyKey))
        assertEquals("B2：清空还原为 ReplyThread 不得增加 PrePost 请求次数", prePostCountBeforeClear, postRepo.prePostRequests.size)

        // 3. 重新输入正文并提交：必须捕获 PostSubmitRequest.ReplyThread
        editorVm.onTextBlockChanged(editorVm.uiState.value.body.firstTextBlockId, "清空引用草稿后单独回复主帖", 13, 13)
        editorVm.submit()
        advanceUntilIdle()
        val submitted = postRepo.submitRequests.single()
        assertTrue("完整编辑器清空后再提交必须为 ReplyThread，实际：$submitted", submitted is PostSubmitRequest.ReplyThread)
        assertEquals(tid, (submitted as PostSubmitRequest.ReplyThread).tid)
        assertEquals("清空引用草稿后单独回复主帖", submitted.content)

        // 4. 反例：显式引用楼层 p5 且库中旧草稿来自不同楼层 p3 时，点清空保留 QuotePost(p5)
        val tid2 = "2608200"
        val key2 = DraftKey.reply(tid2)
        postRepo.saveDraft(key2, content = "另一楼层草稿", quotePid = "p3")
        editorVm.open(
            FullEditorRequest.fromHandoff(
                FullEditorHandoff(
                    tid = tid2, fid = 2, text = "另一楼层草稿", selectionStart = 6, selectionEnd = 6,
                    quotePid = "p5", quoteAuthor = "某人", quoteFloor = 5, hadPersistedDraft = true, showDraftRestoredBanner = true,
                ),
            ),
        )
        advanceUntilIdle()
        editorVm.clearRestoredDraft()
        advanceUntilIdle()
        val keptMode = editorVm.uiState.value.mode
        assertTrue("非草稿恢复来源的 QuotePost(p5) 清空后应保持 QuotePost(p5)", keptMode is FullEditorMode.QuotePost && keptMode.targetPid == "p5")
    }

    /** U32 修改轮 B1 反例 1：同楼存有引用草稿后显式长按该楼引用回复 → 展开全屏 → 清空，仍必须保持 QuotePost。 */
    @Test
    fun u32_b1_explicitQuoteSameFloorWithSavedQuoteDraft_clearKeepsQuotePost() = runTest(testDispatcher) {
        val tid = "2608210"
        val replyKey = DraftKey.reply(tid)
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(
                replyKey.value to DraftEntity(replyKey.value, content = "半截同楼草稿", quotePid = "p5", updatedAt = 1_000L),
            ),
        )
        val authRepo = FakeQuickReplyAuthRepository()
        val qrVm = QuickReplyViewModel(postRepo, authRepo) { 10_000L }
        val editorVm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }

        // 显式长按第 5 楼点「引用回复」→ 恢复文本后展开全屏 → 点「清空」
        qrVm.open(QuickReplyTarget(tid = tid, fid = 2, mode = QuickReplyMode.QuotePost, targetPid = "p5", targetAuthor = "某人", targetFloor = 5, threadAuthor = "楼主A"))
        advanceUntilIdle()
        val handoff = qrVm.onHandoffToFullEditor(qrVm.uiState.value.text, 6, 6, openImagePickerImmediately = false)
        editorVm.open(FullEditorRequest.fromHandoff(handoff))
        advanceUntilIdle()

        editorVm.clearRestoredDraft()
        advanceUntilIdle()

        val modeAfterClear = editorVm.uiState.value.mode
        assertTrue("B1 反例 1：显式引用同楼展开后点清空不得误降级为 ReplyThread，实际：$modeAfterClear", modeAfterClear is FullEditorMode.QuotePost && modeAfterClear.targetPid == "p5")
        assertNull(postRepo.draftFor(replyKey))

        editorVm.onTextBlockChanged(editorVm.uiState.value.body.firstTextBlockId, "重写对第 5 楼的引用回复", 12, 12)
        editorVm.submit()
        advanceUntilIdle()
        val req = postRepo.submitRequests.single()
        assertTrue("B1 反例 1 提交必须仍为 QuotePost(p5)，实际：$req", req is PostSubmitRequest.QuotePost && req.pid == "p5")
    }

    /** U32 修改轮 B1 反例 2：存有回复草稿时显式引用回复、在草稿元数据读取完成前点清空，仍必须保持 QuotePost。 */
    @Test
    fun u32_b1_explicitQuoteWithPendingDraftRead_clearBeforeSyncCompletesKeepsQuotePost() = runTest(testDispatcher) {
        val tid = "2608211"
        val replyKey = DraftKey.reply(tid)
        val draftGate = CompletableDeferred<DraftEntity?>()
        val baseRepo = FakePostRepository(
            initialDrafts = mapOf(
                replyKey.value to DraftEntity(replyKey.value, content = "旧整帖回复草稿", quotePid = null, updatedAt = 1_000L),
            ),
        )
        val delayedRepo = object : PostRepository by baseRepo {
            override fun observeDraft(key: DraftKey): Flow<DraftEntity?> =
                if (key == replyKey) flow { emit(draftGate.await()) } else baseRepo.observeDraft(key)
        }
        val editorVm = FullEditorViewModel(delayedRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }

        editorVm.open(
            FullEditorRequest.fromHandoff(
                FullEditorHandoff(
                    tid = tid, fid = 2, text = "旧整帖回复草稿", selectionStart = 7, selectionEnd = 7,
                    quotePid = "p5", quoteAuthor = "某人", quoteFloor = 5,
                    hadPersistedDraft = true, showDraftRestoredBanner = true,
                ),
            ),
        )
        // 在 observeDraft 尚未返回前立即点清空
        editorVm.clearRestoredDraft()
        draftGate.complete(baseRepo.draftFor(replyKey))
        advanceUntilIdle()

        val modeAfterClear = editorVm.uiState.value.mode
        assertTrue("B1 反例 2：草稿读取未完成前点清空不得将显式 QuotePost 误降级为 ReplyThread，实际：$modeAfterClear", modeAfterClear is FullEditorMode.QuotePost && modeAfterClear.targetPid == "p5")
        assertNull(baseRepo.draftFor(replyKey))
    }

    /** U32 修改轮 B2：草稿恢复的 QuotePost 点清空还原为 ReplyThread 时，不置空 prePostInfo 且不增加 PrePost 请求次数。 */
    @Test
    fun u32_b2_clearRestoredQuoteDraft_doesNotRefetchPrePost() = runTest(testDispatcher) {
        val tid = "2608212"
        val replyKey = DraftKey.reply(tid)
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(
                replyKey.value to DraftEntity(replyKey.value, content = "草稿引用内容", quotePid = "p9", updatedAt = 1_000L),
            ),
        )
        val authRepo = FakeQuickReplyAuthRepository()
        val qrVm = QuickReplyViewModel(postRepo, authRepo) { 10_000L }
        val editorVm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }

        qrVm.open(QuickReplyTarget(tid = tid, fid = 2, mode = QuickReplyMode.ReplyThread, threadAuthor = "楼主A"))
        advanceUntilIdle()
        val handoff = qrVm.onHandoffToFullEditor(qrVm.uiState.value.text, 6, 6, openImagePickerImmediately = false)
        editorVm.open(FullEditorRequest.fromHandoff(handoff))
        advanceUntilIdle()

        val prePostCountBefore = postRepo.prePostRequests.size
        val prePostInfoBefore = editorVm.uiState.value.prePostInfo
        assertEquals(1, prePostCountBefore)
        assertNotNull(prePostInfoBefore)

        editorVm.clearRestoredDraft()
        advanceUntilIdle()

        assertTrue(editorVm.uiState.value.mode is FullEditorMode.ReplyThread)
        assertEquals("B2：清空后 PrePost 请求次数不得增加", prePostCountBefore, postRepo.prePostRequests.size)
        assertEquals("B2：清空后应保留已有 prePostInfo", prePostInfoBefore, editorVm.uiState.value.prePostInfo)
    }

    @Test
    fun u3_hasSendableContent_coversEmptyWhitespaceTextInlineImageAndUploadedAttachments_withoutChangingCanTapSend() = runTest(testDispatcher) {
        val uploadStream = MutableSharedFlow<ImageUploadProgress>(extraBufferCapacity = 4)
        val uri = Uri.parse("content://net.jejer.hipda.test/media/u3_sendable.jpg")
        val uploadRepo = FakeImageUploadRepository { _, _, _, _ -> uploadStream }
        val postRepo = FakePostRepository()
        val vm = FullEditorViewModel(postRepo, uploadRepo, FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }

        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertTrue("空内容发新帖仍应可点发送以触发内联校验", vm.uiState.value.canTapSend)
        assertFalse("空正文无附件时 hasSendableContent 必须为 false", vm.uiState.value.hasSendableContent)

        // 仅填标题或纯空白正文仍为 false
        vm.onSubjectChanged("只填标题不填正文")
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "   \n\t  ", 0, 0)
        assertTrue(vm.uiState.value.canTapSend)
        assertFalse("纯空白正文时 hasSendableContent 必须为 false", vm.uiState.value.hasSendableContent)

        // 有效文本 -> true；删空 -> false
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "有效", 2, 2)
        assertTrue("有效文本时 hasSendableContent 必须为 true", vm.uiState.value.hasSendableContent)
        vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, "", 0, 0)
        assertFalse(vm.uiState.value.hasSendableContent)

        // 上传中/失败不计入可发送内容；上传成功（即使尚未插入正文）-> true；移除后回 false
        vm.onPickImages(listOf(uri))
        advanceUntilIdle()
        assertFalse("压缩/上传中尚未拿到 imageId 时应为 false", vm.uiState.value.hasSendableContent)
        uploadStream.emit(ImageUploadProgress.Uploading(50L, 100L, 0.5f))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasSendableContent)
        uploadStream.emit(ImageUploadProgress.Succeeded("88001", 1024L, true))
        advanceUntilIdle()
        assertTrue("已上传图片附件时 hasSendableContent 必须为 true", vm.uiState.value.hasSendableContent)

        val localId = vm.uiState.value.uploads.single().localId
        vm.onInsertUploadedImage(localId)
        assertTrue("仅含已插入内联图片块时 hasSendableContent 必须为 true", vm.uiState.value.hasSendableContent)
        vm.removeUpload(localId)
        assertFalse("移除唯一图片后 hasSendableContent 必须回到 false", vm.uiState.value.hasSendableContent)

        // 回复态仅含内联图片块交接 -> true
        vm.open(FullEditorRequest.fromHandoff(FullEditorHandoff("2609999", 2, "[attachimg]77001[/attachimg]", 0, 0, threadAuthor = "linus_hi")))
        advanceUntilIdle()
        assertTrue(vm.uiState.value.hasSendableContent)
    }

    /** U5a 验收 2：referenceRightPaneWidthDp + resolveFullEditorPlacement 单测表（正常 / 全屏阅读 / COLLAPSED / BALANCED）。 */
    @Test
    fun u5a_referenceRightPaneWidthDp_andPlacementMatrix_consistentAcrossRightPaneOnlyStates() {
        // 749×559 (64 / 274 / 411)
        val w749 = calculateShellPaneLayout(749f, 559f, hasDetailContent = true)
        assertEquals(411.dp, referenceRightPaneWidthDp(w749, w749.middlePaneWidthDp.dp, PaneSplit.DEFAULT, null))
        assertEquals(411.dp, referenceRightPaneWidthDp(w749, 0.dp, PaneSplit.DEFAULT, null))
        assertEquals(411.dp, referenceRightPaneWidthDp(w749, 0.dp, PaneSplit.COLLAPSED, null))
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(w749, 559f, referenceRightPaneWidthDp(w749, w749.middlePaneWidthDp.dp, PaneSplit.DEFAULT, null).value))
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(w749, 559f, referenceRightPaneWidthDp(w749, 0.dp, PaneSplit.DEFAULT, null).value))
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(w749, 559f, referenceRightPaneWidthDp(w749, 0.dp, PaneSplit.COLLAPSED, null).value))

        // 933×696 (187 / 298 / 448; BALANCED middle=373, right=373)
        val w933 = calculateShellPaneLayout(933f, 696f, hasDetailContent = true)
        assertEquals(448.dp, referenceRightPaneWidthDp(w933, w933.middlePaneWidthDp.dp, PaneSplit.DEFAULT, null))
        assertEquals(448.dp, referenceRightPaneWidthDp(w933, 0.dp, PaneSplit.DEFAULT, null))
        assertEquals(448.dp, referenceRightPaneWidthDp(w933, 0.dp, PaneSplit.COLLAPSED, null))
        assertEquals(373.dp, referenceRightPaneWidthDp(w933, 373.dp, PaneSplit.BALANCED, null))
        assertEquals(373.dp, referenceRightPaneWidthDp(w933, 0.dp, PaneSplit.BALANCED, null))
        for ((mid, split) in listOf(w933.middlePaneWidthDp.dp to PaneSplit.DEFAULT, 0.dp to PaneSplit.DEFAULT, 0.dp to PaneSplit.COLLAPSED, 373.dp to PaneSplit.BALANCED, 0.dp to PaneSplit.BALANCED)) {
            assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(w933, 696f, referenceRightPaneWidthDp(w933, mid, split, null).value))
        }

        // 1280×800 (220 / 380 / 680; BALANCED middle=480, right=580)
        val w1280 = calculateShellPaneLayout(1280f, 800f, hasDetailContent = true)
        assertEquals(680.dp, referenceRightPaneWidthDp(w1280, w1280.middlePaneWidthDp.dp, PaneSplit.DEFAULT, null))
        assertEquals(680.dp, referenceRightPaneWidthDp(w1280, 0.dp, PaneSplit.DEFAULT, null))
        assertEquals(680.dp, referenceRightPaneWidthDp(w1280, 0.dp, PaneSplit.COLLAPSED, null))
        assertEquals(580.dp, referenceRightPaneWidthDp(w1280, 0.dp, PaneSplit.BALANCED, null))
        for ((mid, split) in listOf(w1280.middlePaneWidthDp.dp to PaneSplit.DEFAULT, 0.dp to PaneSplit.DEFAULT, 0.dp to PaneSplit.COLLAPSED, 0.dp to PaneSplit.BALANCED)) {
            assertEquals(FullEditorPlacement.RightPane, resolveFullEditorPlacement(w1280, 800f, referenceRightPaneWidthDp(w1280, mid, split, null).value))
        }

        // 手机单栏 411×891 -> FullScreen；铰链双栏 749×559 -> CenteredModal & 371dp
        val phone = calculateShellPaneLayout(411f, 891f, hasDetailContent = true)
        assertEquals(0.dp, referenceRightPaneWidthDp(phone, 0.dp, PaneSplit.DEFAULT, null))
        assertEquals(FullEditorPlacement.FullScreen, resolveFullEditorPlacement(phone, 891f, referenceRightPaneWidthDp(phone, 0.dp, PaneSplit.DEFAULT, null).value))

        val hinge = calculateShellPaneLayout(749f, 559f, hingeBoundsDp = ShellHingeBoundsDp(371f, 378f), hasDetailContent = true)
        assertEquals(371.dp, referenceRightPaneWidthDp(hinge, 0.dp, PaneSplit.DEFAULT, null))
        assertEquals(FullEditorPlacement.CenteredModal, resolveFullEditorPlacement(hinge, 559f, referenceRightPaneWidthDp(hinge, 0.dp, PaneSplit.DEFAULT, null).value))
    }

    /** U5a 验收 1(e)：新会话 / 延迟非空草稿标题 / EditPost 原文完成均递增 focusRequestVersion，未登录不递增，同目标重开保持递增。 */
    @Test
    fun u5a_focusRequestVersion_tracksNewSessionDraftTitleEditLoad_andPreservesSameTargetReopen() = runTest(testDispatcher) {
        val draftFid2 = DraftEntity(DraftKey.newThread("2").value, subject = "有标题草稿", content = "正文内容", updatedAt = 1_000L)
        val draftFid6 = DraftEntity(DraftKey.newThread("6").value, subject = "", content = "仅有正文无标题", updatedAt = 1_000L)
        val postRepo = FakePostRepository(initialDrafts = mapOf(draftFid2.key to draftFid2, draftFid6.key to draftFid6)).apply {
            prePostHandler = { req ->
                if (req is PrePostRequest.EditPost) {
                    PrePostResult.Success(defaultSamplePrePostInfo().copy(subject = "原标题", text = "原正文"))
                } else {
                    PrePostResult.Success(defaultSamplePrePostInfo())
                }
            }
        }
        val authRepo = FakeQuickReplyAuthRepository(initialAccount = null)
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }

        // 未登录开新会话不递增 focusRequestVersion
        vm.open(FullEditorRequest.NewThread(initialFid = 7))
        advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.focusRequestVersion)
        vm.requestClose(emitSavedSnackbar = false)

        // 登录后开无草稿新会话：递增 1 次
        authRepo.setSignedIn()
        advanceUntilIdle()
        vm.open(FullEditorRequest.NewThread(initialFid = 7))
        assertEquals(1L, vm.uiState.value.focusRequestVersion)
        advanceUntilIdle()
        assertEquals(1L, vm.uiState.value.focusRequestVersion)

        // 同目标重开：再递增 1 次（既有行为不回归）
        vm.open(FullEditorRequest.NewThread(initialFid = 7))
        assertEquals(2L, vm.uiState.value.focusRequestVersion)

        // 带非空草稿标题的新会话：resetSession +1，loadNewThreadDraft 再 +1
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        assertEquals(3L, vm.uiState.value.focusRequestVersion)
        advanceUntilIdle()
        assertEquals(4L, vm.uiState.value.focusRequestVersion)

        // 仅正文无标题的草稿：resetSession +1，loadNewThreadDraft 不额外递增
        vm.open(FullEditorRequest.NewThread(initialFid = 6))
        assertEquals(5L, vm.uiState.value.focusRequestVersion)
        advanceUntilIdle()
        assertEquals(5L, vm.uiState.value.focusRequestVersion)

        // EditPost：resetSession +1，原文加载完成后再 +1
        vm.open(FullEditorRequest.EditPost(fid = 2, tid = "2607001", pid = "5501"))
        assertEquals(6L, vm.uiState.value.focusRequestVersion)
        advanceUntilIdle()
        assertEquals(7L, vm.uiState.value.focusRequestVersion)
    }

    /** 修复轮 1（B1 + S1）：restoreSavedStateIfFresh 不递增 focusRequestVersion；访客原地登录对 NewThread/Reply 递增，EditPost 等原文加载后递增。 */
    @Test
    fun u5a_fix1_restoreSavedStateDoesNotBumpFocus_andGuestInPlaceLoginBumpsForNewThreadAndReply() = runTest(testDispatcher) {
        val postRepo = FakePostRepository().apply {
            prePostHandler = { req ->
                if (req is PrePostRequest.EditPost) {
                    PrePostResult.Success(defaultSamplePrePostInfo().copy(subject = "原标题", text = "原正文"))
                } else {
                    PrePostResult.Success(defaultSamplePrePostInfo())
                }
            }
        }
        val authRepo = FakeQuickReplyAuthRepository(initialAccount = null)
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }

        // S1: 访客态开 NewThread -> focusRequestVersion == 0；原地登录 -> +1
        vm.open(FullEditorRequest.NewThread(initialFid = 2))
        advanceUntilIdle()
        assertEquals(0L, vm.uiState.value.focusRequestVersion)
        authRepo.setSignedIn()
        advanceUntilIdle()
        assertEquals(1L, vm.uiState.value.focusRequestVersion)

        // S1: 登出后访客态开 Reply -> 不递增；原地登录 -> +1
        vm.requestClose(emitSavedSnackbar = false)
        authRepo.setSignedOut()
        advanceUntilIdle()
        vm.open(FullEditorRequest.Reply(FullEditorHandoff(tid = "1001", fid = 2, text = "abc", selectionStart = 3, selectionEnd = 3)))
        advanceUntilIdle()
        assertEquals(1L, vm.uiState.value.focusRequestVersion)
        authRepo.setSignedIn()
        advanceUntilIdle()
        assertEquals(2L, vm.uiState.value.focusRequestVersion)

        // B1: 进程重建恢复已有打开会话（restoreSavedStateIfFresh）不触发初次打开聚焦版本递增
        val exported = vm.exportSavedState()
        val freshVm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), authRepo, FakeComposeSettingsRepository()) { 10_000L }
        freshVm.restoreSavedStateIfFresh(exported)
        advanceUntilIdle()
        assertTrue(freshVm.uiState.value.isOpen)
        assertEquals("进程重建恢复既有会话不应主动推进 focusRequestVersion", 0L, freshVm.uiState.value.focusRequestVersion)
    }
}
