package net.jejer.hipda.ui.designsystem

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
class HingeReadoutScreenshotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<PreviewActivity>()

    @Test
    fun previewShowsBothReadoutsWithoutHinges() {
        composeRule.onNodeWithText("铰链读数").performClick()

        composeRule.onNodeWithText("WindowInfoTracker · FoldingFeature").assertIsDisplayed()
        composeRule.onNodeWithText("WindowPosture · hingeList").assertIsDisplayed()
        composeRule.onAllNodesWithText("无").assertCountEquals(2)
        composeRule.onRoot().captureHiSnapshot("preview_hinge_readout")
    }
}
