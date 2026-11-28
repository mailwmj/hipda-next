package net.jejer.hipda.feature.compose

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import net.jejer.hipda.feature.app.MultiPaneResizableWindowHost
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.withWindowLayoutFlow
import net.jejer.hipda.feature.app.verticalHingeLayoutInfo
import kotlinx.coroutines.flow.MutableStateFlow
import net.jejer.hipda.feature.compose.emoji.EmojiPanelRendererImpl
import net.jejer.hipda.ui.designsystem.glass.*
import net.jejer.hipda.data.post.PrePostResult
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
class V_U6IndependentProbesTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val harness = MultiPaneTestHarness()
    private val repo = FakePostRepository()
    private val editor = FullEditorViewModel(repo, FakeImageUploadRepository(), harness.authRepo, harness.settingsRepo) { 10_000L }
    private var size by mutableStateOf(DpSize(1280.dp, 800.dp))
    private lateinit var focusManager: FocusManager
    private var sessions = 0
    private lateinit var back: OnBackPressedDispatcher
    private val keyboard = object : SoftwareKeyboardController {
        var shows = 0
        override fun show() { shows++ }
        override fun hide() {}
    }
    private val subject = hasSetTextAction() and SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("标题"))
    private val body = hasSetTextAction() and hasText("移动保活选区")
    private fun setup() {
        val store = ViewModelStore()
        val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = store
            override val defaultViewModelProviderFactory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(QuickReplyViewModel::class.java) -> QuickReplyViewModel(repo, harness.authRepo, clockMs = { 10_000L }) as T
                    modelClass.isAssignableFrom(FullEditorViewModel::class.java) -> editor as T
                    else -> harness.vmFactory.create(modelClass)
                }
            }
        }
        val interceptor = PlatformTextInputInterceptor { request, next ->
            sessions++
            next.startInputMethod(request)
        }
        rule.setContent {
            focusManager = LocalFocusManager.current
            back = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            MultiPaneResizableWindowHost(size) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner, LocalSoftwareKeyboardController provides keyboard) {
                    InterceptPlatformTextInput(interceptor) {
                        ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                            NextAppRoot(settingsFlow = harness.settingsRepo.settings, currentAccountFlow = harness.authRepo.currentAccount,
                                smsUnreadCountFlow = harness.smsUnread, notifyUnreadCountFlow = harness.notifyUnread,
                                hostViewModel = harness.hostViewModel, forumViewModel = harness.forumViewModel,
                                fullEditorViewModel = editor, emojiPanelSlot = { EmojiPanelRendererImpl().Content(it, Modifier) })
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }
    private fun move(w: Int, h: Int) { rule.runOnIdle { size = DpSize(w.dp, h.dp) }; rule.waitForIdle() }
    private fun focused(m: SemanticsMatcher) = rule.onNode(m).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Focused) { false }
    private fun selection(m: SemanticsMatcher) = rule.onNode(m).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
    private fun reply() { rule.runOnIdle { editor.open(FullEditorRequest.Reply(FullEditorHandoff("1001", 2, "移动保活选区", 2, 4, threadAuthor = "linus_hi"))) }; rule.waitForIdle() }

    @Test fun titleAndBodyKeepFocusAndSelectionAcrossPlacements() {
        setup()
        rule.runOnIdle { editor.open(FullEditorRequest.NewThread(2)) }; rule.waitForIdle()
        rule.onNode(subject).performTextInput("标题保焦")
        keyboard.shows = 0
        for ((w,h) in listOf(749 to 559, 411 to 891)) {
            move(w,h); assertTrue("title $w", focused(subject)); assertEquals(TextRange(4), selection(subject))
        }
        assertEquals(0, keyboard.shows)
        rule.runOnIdle { editor.requestClose(emitSavedSnackbar = false) }; rule.waitForIdle()
        reply(); rule.onNode(body).performSemanticsAction(SemanticsActions.SetSelection) { it(2, 4, false) }; rule.waitForIdle()
        keyboard.shows = 0
        for ((w,h) in listOf(749 to 559,1280 to 800,749 to 559,411 to 891,1280 to 800,411 to 891)) {
            move(w,h); assertTrue("body $w", focused(body)); assertEquals("selection $w", TextRange(2,4), selection(body))
        }
        assertEquals(0, keyboard.shows)
    }
    @Test fun emojiMoveDoesNotStartInputButExplicitKeyboardAndBodyTapDo() {
        setup(); reply()
        rule.onNodeWithContentDescription("表情").performClick(); rule.waitForIdle()
        assertEquals("panel opened", 1, rule.onAllNodesWithContentDescription("键盘").fetchSemanticsNodes().size)
        sessions = 0; keyboard.shows = 0
        for ((w,h) in listOf(411 to 891,749 to 559,1280 to 800,749 to 559,411 to 891,1280 to 800,411 to 891)) {
            move(w,h)
            assertEquals("panel at $w", 1, rule.onAllNodesWithContentDescription("键盘").fetchSemanticsNodes().size)
            assertEquals("platform session on move to $w", 0, sessions)
            assertEquals(TextRange(2,4), selection(body))
        }
        assertEquals(0, keyboard.shows)
        rule.onNodeWithContentDescription("键盘").performClick(); rule.waitForIdle()
        assertTrue("keyboard button starts input session", sessions > 0)
        assertTrue("keyboard button shows keyboard", keyboard.shows > 0)
        rule.onNodeWithContentDescription("表情").performClick(); rule.waitForIdle()
        sessions = 0; keyboard.shows = 0
        rule.onNode(body).performClick(); rule.waitForIdle()
        assertTrue("body tap starts input session", sessions > 0)
        assertTrue("body tap shows keyboard", keyboard.shows > 0)
    }
    @Test fun switchedNewThreadRetainsFocusAndFreshUnfocusedSessionStaysUnfocused() {
        setup()
        rule.runOnIdle { editor.open(FullEditorRequest.NewThread(2)) }; rule.waitForIdle()
        rule.runOnIdle { editor.open(FullEditorRequest.NewThread(3)) }; rule.waitForIdle()
        assertTrue(focused(subject)); move(411,891); assertTrue("switched forum title", focused(subject))
        rule.runOnIdle { editor.requestClose(emitSavedSnackbar = false) }; rule.waitForIdle()
        rule.runOnIdle { editor.open(FullEditorRequest.NewThread(2)) }; rule.waitForIdle()
        rule.runOnIdle { focusManager.clearFocus(force = true) }; rule.waitForIdle()
        assertFalse(focused(subject)); move(1280,800); assertFalse("fresh session must not restore stale focus", focused(subject))
    }
    @Test fun editorHasExactlyOneInputOnEachFrameInBothDirections() {
        setup(); reply()
        rule.mainClock.autoAdvance = false
        try {
            for ((w,h) in listOf(411 to 891, 1280 to 800)) {
                rule.runOnUiThread { size = DpSize(w.dp,h.dp) }
                repeat(20) { frame ->
                    rule.mainClock.advanceTimeByFrame()
                    assertEquals("$w frame $frame", 1, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
                }
            }
        } finally { rule.mainClock.autoAdvance = true }
    }
    @Test fun secondTextBlockKeepsFocusAcrossMoves() {
        setup()
        rule.runOnIdle { editor.open(FullEditorRequest.Reply(FullEditorHandoff("1001", 2, "第一段正文\n[attachimg]1721001[/attachimg]\n第二段正文", 0, 0, threadAuthor = "linus_hi"))) }; rule.waitForIdle()
        val first = hasSetTextAction() and hasText("第一段正文")
        val second = hasSetTextAction() and hasText("第二段正文")
        rule.onNode(second).performClick()
        rule.onNode(second).performSemanticsAction(SemanticsActions.SetSelection) { it(1, 3, false) }
        rule.waitForIdle(); keyboard.shows = 0
        for ((w,h) in listOf(411 to 891, 749 to 559, 1280 to 800)) {
            move(w,h); assertTrue(focused(second)); assertFalse(focused(first)); assertEquals(TextRange(1,3), selection(second))
        }
        assertEquals(0, keyboard.shows)
    }
    @Test fun hingeToSingleAndBackHasOneInputEveryFrame() {
        val hinge = verticalHingeLayoutInfo(371f, 378f, 559f, 2f, true)
        val layout = MutableStateFlow(hinge)
        withWindowLayoutFlow(layout) {
            size = DpSize(749.dp,559.dp); setup(); reply()
            rule.mainClock.autoAdvance = false
            try {
                for ((w,h) in listOf(411 to 891, 749 to 559)) {
                    rule.runOnUiThread { size = DpSize(w.dp,h.dp) }
                    repeat(20) { frame ->
                        rule.mainClock.advanceTimeByFrame()
                        assertEquals("hinge transition $w frame $frame", 1, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
                    }
                }
            } finally { rule.mainClock.autoAdvance = true }
        }
    }

    @Test fun systemBackClosesEmojiWithoutStartingInputThenClosesEditor() {
        setup(); reply()
        assertTrue("reply focused before emoji", focused(body))
        rule.onNodeWithContentDescription("表情").performClick(); rule.waitForIdle()
        assertEquals("emoji open", 1, rule.onAllNodesWithContentDescription("键盘").fetchSemanticsNodes().size)
        sessions = 0
        rule.runOnIdle { back.onBackPressed() }; rule.waitForIdle()
        assertEquals("back closes emoji", 1, rule.onAllNodesWithContentDescription("表情").fetchSemanticsNodes().size)
        assertTrue("first back leaves editor open", editor.uiState.value.isOpen)
        val sessionCount = sessions
        rule.runOnIdle { back.onBackPressed() }; rule.waitForIdle()
        assertFalse("second back closes editor", editor.uiState.value.isOpen)
        assertEquals("back must not start platform input", 0, sessionCount)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun autoFocusRegressionExpandNewThreadAndLoadedEdit() {
        size = DpSize(411.dp,891.dp)
        repo.prePostHandler = { PrePostResult.Success(defaultSamplePrePostInfo().copy(subject = "原题", text = "原文内容")) }
        setup()
        rule.onNodeWithText("测试帖子标题 1001").performClick(); rule.waitForIdle()
        rule.onNodeWithText("回复").performClick(); rule.waitForIdle()
        rule.onNode(hasSetTextAction()).performTextInput("交接")
        rule.onNodeWithContentDescription("展开全屏").performClick(); rule.waitForIdle()
        assertTrue("expanded reply autofocus", focused(hasSetTextAction() and hasText("交接")))
        rule.runOnIdle { editor.requestClose(emitSavedSnackbar = false) }; rule.waitForIdle()
        rule.runOnIdle { editor.open(FullEditorRequest.NewThread(2)) }; rule.waitForIdle()
        rule.onNode(subject).performTextInput("首")
        assertTrue("new thread first character", focused(subject))
        rule.runOnIdle { editor.requestClose(emitSavedSnackbar = false) }; rule.waitForIdle()
        rule.runOnIdle { editor.open(FullEditorRequest.EditPost(2, "1001", "5001", 1, true, 1, "linus_hi")) }
        rule.waitUntil(3000) { editor.uiState.value.editOriginal != null }; rule.waitForIdle()
        assertTrue("loaded original autofocus", focused(hasSetTextAction() and hasText("原文内容")))
    }
    @Test @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun quickReplyWidthRemainsSameInFullScreenReading() {
        size = DpSize(749.dp,559.dp); setup()
        rule.onNodeWithText("测试帖子标题 1001").performClick(); rule.waitForIdle()
        rule.onNodeWithText("回复").performClick(); rule.waitForIdle()
        fun width() = with(rule.density) { rule.onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true).fetchSemanticsNodes().last().boundsInRoot.width.toDp().value }
        val normal = width()
        rule.onNodeWithContentDescription("收起回复面板").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("全屏阅读").performClick(); rule.waitForIdle()
        rule.onNodeWithText("回复").performClick(); rule.waitForIdle()
        assertEquals(411f, normal, 1.5f)
        assertEquals(normal, width(), 1.5f)
    }

    @Test fun closingEmojiThenChangingBetweenTitleAndBodyStartsKeyboard() {
        setup()
        rule.runOnIdle { editor.open(FullEditorRequest.NewThread(2)) }; rule.waitForIdle()
        val newBody = hasSetTextAction() and !subject
        assertTrue("title initially focused", focused(subject))
        rule.onNodeWithContentDescription("表情").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("键盘").assertExists()
        rule.runOnIdle { back.onBackPressed() }; rule.waitForIdle()
        assertTrue("title remains focused after closing panel", focused(subject))
        sessions = 0
        rule.onNode(newBody).performClick(); rule.waitForIdle()
        assertTrue("body focused after tapping", focused(newBody))
        assertTrue("title to body starts platform input", sessions > 0)
        rule.onNodeWithContentDescription("表情").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("键盘").assertExists()
        rule.runOnIdle { back.onBackPressed() }; rule.waitForIdle()
        assertTrue("body remains focused after closing panel", focused(newBody))
        sessions = 0
        rule.onNode(subject).performClick(); rule.waitForIdle()
        assertTrue("title focused after tapping", focused(subject))
        assertTrue("body to title starts platform input", sessions > 0)
    }
    @Test fun closingEmojiThenMovingAndTappingBodyStartsKeyboard() {
        setup(); reply()
        rule.onNodeWithContentDescription("表情").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("键盘").assertExists()
        rule.runOnIdle { back.onBackPressed() }; rule.waitForIdle()
        sessions = 0
        move(411,891)
        assertEquals("movement after panel close does not start input", 0, sessions)
        rule.onNode(body).performClick(); rule.waitForIdle()
        assertTrue("body tap after move starts platform input", sessions > 0)
    }

}
