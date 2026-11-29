package net.jejer.hipda.feature.common

import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Dimension
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U17 验收 1（地址派生）& 验收 4（`AccountAvatarImage` URL 白名单校验）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class AccountAvatarTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun accountAvatarUrl_derivesDiscuzAvatarAndRejectsInvalidInputs() {
        assertEquals(
            "https://forum.example.invalid/forum/uc_server/data/avatar/000/00/00/42_avatar_middle.jpg",
            accountAvatarUrl("42", "https://forum.example.invalid"),
        )
        assertEquals(
            "https://forum.example.invalid/forum/uc_server/data/avatar/000/00/00/07_avatar_middle.jpg",
            accountAvatarUrl("7", "https://forum.example.invalid/forum/"),
        )

        assertNull(accountAvatarUrl("", "https://forum.example.invalid"))
        assertNull(accountAvatarUrl("not_a_uid", "https://forum.example.invalid"))
        assertNull(accountAvatarUrl("42", ""))

        listOf(
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "  javascript:alert(1)",
            "java\u0000script:alert(1)",
            "\u0000https://forum.example.invalid",
            "https://forum.example.invalid\n/evil",
            "file:///etc/passwd",
            "content://net.jejer.hipda/secret",
            "data:image/png;base64,iVBORw0KGgo=",
            "intent://example.com/#Intent;end",
            "mailto:user@example.com",
        ).forEach { badServer ->
            assertNull("危险 forumServer ($badServer) 必须返回 null", accountAvatarUrl("42", badServer))
        }
    }

    @Test
    fun accountAvatarImage_blocksDangerousSchemesWhitespaceAndControlChars_andRequestsValidUrl() {
        val requested = CopyOnWriteArrayList<ImageRequest>()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val testLoader = ImageLoader.Builder(context)
            .components {
                add(
                    Interceptor { chain ->
                        requested += chain.request
                        SuccessResult(ColorImage(AndroidColor.MAGENTA, 64, 64), chain.request)
                    },
                )
            }
            .build()

        var avatarUrl by mutableStateOf<String?>(null)
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalHiImageLoader provides testLoader) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.size(32.dp)) {
                            AccountAvatarImage(avatarUrl = avatarUrl, size = 32.dp)
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            assertTrue("null URL 不得发出图片请求", requested.isEmpty())

            val disallowedUrls = listOf(
                "",
                "   ",
                "javascript:alert(1)",
                "JAVASCRIPT:alert(1)",
                "  javascript:alert(1)",
                "  https://forum.example.invalid/leading_space.jpg",
                "\thttps://forum.example.invalid/tab_prefix.jpg",
                "https://forum.example.invalid/trailing_space.jpg ",
                "\u0000https://forum.example.invalid/null_prefix.jpg",
                "java\u0000script:alert(1)",
                "https://forum.example.invalid/ctrl\nnewline.jpg",
                "https://forum.example.invalid/ctrl\u0007bell.jpg",
                "file:///etc/passwd",
                "content://net.jejer.hipda/secret",
                "data:image/png;base64,iVBORw0KGgo=",
                "intent://example.com/#Intent;end",
                "mailto:user@example.com",
                "https://user:pass@forum.example.invalid/avatar.jpg",
            )
            disallowedUrls.forEach { badUrl ->
                requested.clear()
                avatarUrl = badUrl
                composeRule.waitForIdle()
                assertTrue("非法或危险地址 ($badUrl) 不得发出图片请求，实际=$requested", requested.isEmpty())
            }

            // 正例：合法 https 地址按 32dp 像素解码并发出请求
            val validUrl = requireNotNull(accountAvatarUrl("42", "https://forum.example.invalid"))
            requested.clear()
            avatarUrl = validUrl
            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 5_000L) { requested.isNotEmpty() }
            composeRule.waitForIdle()

            assertEquals(listOf(validUrl), requested.map { it.data.toString() }.distinct())
            val expectedPx = with(composeRule.density) { 32.dp.roundToPx() }
            val resolvedSize = runBlocking { requested.first().sizeResolver.size() }
            assertEquals(Dimension.Pixels(expectedPx), resolvedSize.width)
            assertEquals(Dimension.Pixels(expectedPx), resolvedSize.height)
        } finally {
            testLoader.shutdown()
        }
    }
}
