package net.jejer.hipda.ui.designsystem

import android.app.Application
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import net.jejer.hipda.testing.withAnimatorDurationScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class HiFilledTextFieldTest {

    @Test
    fun hiFilledFieldColor_mapsNonModalModalAndErrorTones() {
        for (dark in listOf(false, true)) {
            val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = dark)
            assertEquals(cs.surfaceContainerLow, cs.hiFilledFieldColor(inModal = false, isError = false))
            assertEquals(cs.surfaceContainerHigh, cs.hiFilledFieldColor(inModal = true, isError = false))
            assertEquals(cs.errorContainer.copy(alpha = 0.35f), cs.hiFilledFieldColor(inModal = false, isError = true))
            assertEquals(cs.errorContainer.copy(alpha = 0.35f), cs.hiFilledFieldColor(inModal = true, isError = true))
        }
    }

    @Test
    fun stringOverload_supportsInputClearIconsPasswordToggleErrorLifecycleAnd48dpTouch() = withAnimatorDurationScale(0f) {
        var latestValue = ""
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                var value by remember { mutableStateOf("") }
                var visible by remember { mutableStateOf(false) }
                var error by remember { mutableStateOf<String?>("不能为空") }
                Column {
                    HiFilledTextField(
                        value = value,
                        onValueChange = {
                            value = it
                            latestValue = it
                            error = if (it.isBlank()) "不能为空" else null
                        },
                        label = "密码",
                        errorText = error,
                        singleLine = true,
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "前导") },
                        trailingIcon = {
                            IconButton(
                                onClick = { visible = !visible },
                                modifier = Modifier.defaultMinSize(48.dp, 48.dp),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = if (visible) "隐藏密码" else "显示密码")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        waitForIdle()

        val minTouchPx = with(density) { 48.dp.toPx() } - 0.5f
        val field = onNode(hasSetTextAction() and hasText("密码"))
        assertTrue(field.fetchSemanticsNode().touchBoundsInRoot.height >= minTouchPx)
        onNodeWithContentDescription("前导").assertIsDisplayed()
        onNodeWithText("不能为空").assertIsDisplayed()
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.Error, "不能为空")).assertExists()

        // Input clears error and keeps password masked until toggled
        field.performTextInput("topSecret")
        waitForIdle()
        assertEquals("topSecret", latestValue)
        onNodeWithText("不能为空").assertDoesNotExist()
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error)).assertDoesNotExist()

        val toggle = onNodeWithContentDescription("显示密码")
        assertTrue(toggle.fetchSemanticsNode().touchBoundsInRoot.width >= minTouchPx)
        assertTrue(toggle.fetchSemanticsNode().touchBoundsInRoot.height >= minTouchPx)
        toggle.performClick()
        waitForIdle()
        onNodeWithContentDescription("隐藏密码").assertIsDisplayed()
        onNodeWithText("topSecret").assertIsDisplayed()

        // Clearing input restores error state
        field.performTextClearance()
        waitForIdle()
        assertEquals("", latestValue)
        onNodeWithText("不能为空").assertIsDisplayed()
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.Error, "不能为空")).assertExists()
    }

    @Test
    fun textFieldValueAndStateOverloads_supportMultilineInputAnd48dpMinTouch() = withAnimatorDurationScale(0f) {
        var latestSms = ""
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                var smsValue by remember { mutableStateOf(TextFieldValue()) }
                val subjectState = rememberTextFieldState()
                val interaction = remember { MutableInteractionSource() }
                Column {
                    HiFilledTextField(
                        value = smsValue,
                        onValueChange = {
                            smsValue = it
                            latestSms = it.text
                        },
                        placeholder = { Text("发短消息") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "短消息输入" },
                    )
                    HiFilledTextField(
                        state = subjectState,
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "标题输入" },
                        textStyle = MaterialTheme.typography.titleMedium,
                        placeholder = { Text("标题") },
                        errorText = "标题至少 6 个字",
                        inModal = true,
                        keyboardOptions = KeyboardOptions.Default,
                        lineLimits = TextFieldLineLimits.MultiLine(1, 2),
                        interactionSource = interaction,
                    )
                }
            }
        }
        waitForIdle()

        val minTouchPx = with(density) { 48.dp.toPx() } - 0.5f
        val smsField = onNode(hasSetTextAction() and SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("短消息输入")))
        val subjectField = onNode(hasSetTextAction() and SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("标题输入")))
        assertTrue(smsField.fetchSemanticsNode().touchBoundsInRoot.height >= minTouchPx)
        assertTrue(subjectField.fetchSemanticsNode().touchBoundsInRoot.height >= minTouchPx)

        smsField.performTextInput("第一行\n第二行")
        waitForIdle()
        assertEquals("第一行\n第二行", latestSms)
        onNodeWithText("标题至少 6 个字").assertIsDisplayed()
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.Error, "标题至少 6 个字")).assertExists()
    }

    @Test
    fun labeledField_appliesCallerWidthPaddingAndRowWeightToOuterContainer_andFocusRequesterWorks() = withAnimatorDurationScale(0f) {
        val outerFocus = FocusRequester()
        val innerFocus = FocusRequester()
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                Column(Modifier.fillMaxWidth()) {
                    HiFilledTextField(
                        value = "",
                        onValueChange = {},
                        label = "宽度内距",
                        modifier = Modifier.width(180.dp).padding(horizontal = 12.dp).focusRequester(outerFocus),
                    )
                    Row(Modifier.width(320.dp)) {
                        HiFilledTextField(
                            value = "",
                            onValueChange = {},
                            label = "左栏",
                            modifier = Modifier.weight(1f),
                            fieldModifier = Modifier.focusRequester(innerFocus),
                        )
                        HiFilledTextField(
                            value = "",
                            onValueChange = {},
                            label = "右栏",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        waitForIdle()

        val sizedBounds = onNode(hasSetTextAction() and hasText("宽度内距")).fetchSemanticsNode().boundsInRoot
        assertEquals(156f, with(density) { sizedBounds.width.toDp().value }, 1.5f)
        assertEquals(12f, with(density) { sizedBounds.left.toDp().value }, 1.5f)

        val leftBounds = onNode(hasSetTextAction() and hasText("左栏")).fetchSemanticsNode().boundsInRoot
        val rightBounds = onNode(hasSetTextAction() and hasText("右栏")).fetchSemanticsNode().boundsInRoot
        assertEquals(160f, with(density) { leftBounds.width.toDp().value }, 1.5f)
        assertEquals(160f, with(density) { rightBounds.width.toDp().value }, 1.5f)
        assertTrue("Row 内两个带 label 输入框应水平并排", leftBounds.right <= rightBounds.left + 1f)

        runOnIdle { outerFocus.requestFocus() }
        waitForIdle()
        onNode(hasSetTextAction() and hasText("宽度内距")).assertIsFocused()

        runOnIdle { innerFocus.requestFocus() }
        waitForIdle()
        onNode(hasSetTextAction() and hasText("左栏")).assertIsFocused()
    }
}
