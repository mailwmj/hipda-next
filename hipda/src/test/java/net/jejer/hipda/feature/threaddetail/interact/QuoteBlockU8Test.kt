package net.jejer.hipda.feature.threaddetail.interact

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertWcagContrastAtLeast
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 验收 1 & 3（引用块去 AI 味）：
 * - 浅色、深色、纯黑三种主题下（全 20 套预设）引用底 `surfaceContainerLow` 与背景 `surface` 可区分，引用正文 `onSurfaceVariant` 对比度 ≥ 4.5:1；
 * - 去掉左侧 3dp 主色竖条；
 * - 浅色、深色、纯黑主题各一张 Roborazzi 截图（含折叠态长引用与楼层正文层次对照）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class QuoteBlockU8Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val shortQuote = ContentBlock.Quote(
        authorAndTime = "linus_hi 发表于 2026-11-29 09:00",
        contentHtml = "简短引用正文：去掉左侧主色竖条后视觉更克制，依靠圆角浅底与字色层次自然区分。",
        contentText = "简短引用正文：去掉左侧主色竖条后视觉更克制，依靠圆角浅底与字色层次自然区分。",
        targetTid = "2602293",
        targetPid = "53529001",
    )

    private val longQuoteText = (1..6).joinToString("\n") {
        "第 $it 行长引用内容：默认折叠至四行并保留主色「展开」按钮，折叠、跳楼与链接白名单行为保持不变。"
    }
    private val longQuote = ContentBlock.Quote(
        authorAndTime = "geek_reader 发表于 2026-11-29 09:12",
        contentHtml = longQuoteText,
        contentText = longQuoteText,
        targetTid = "2602293",
        targetPid = "53529002",
    )

    @Test
    fun u8_quoteBlock_surfaceDistinctionAndContrastAtLeast4_5_acrossAll20PresetsAndThreeThemes() {
        HiColorPresets.ALL.forEach { preset ->
            listOf(
                "light" to hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false),
                "dark" to hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false),
                "pureBlack" to hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true),
            ).forEach { (mode, scheme) ->
                assertNotEquals(
                    "${preset.id}/$mode 引用底 surfaceContainerLow 必须与页面背景 surface 区分",
                    scheme.surface.toArgb(),
                    scheme.surfaceContainerLow.toArgb(),
                )
                assertWcagContrastAtLeast(
                    minRatio = 4.5f,
                    surface = scheme.surfaceContainerLow,
                    foreground = scheme.onSurfaceVariant,
                    label = "${preset.id}/$mode QuoteBlock onSurfaceVariant on surfaceContainerLow",
                )
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h360dp-xhdpi")
    fun u8_quoteBlock_hasNoPrimaryAccentLeftBar() {
        var expectedSurfaceLow = 0
        var forbiddenPrimary = 0
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                expectedSurfaceLow = cs.surfaceContainerLow.toArgb()
                forbiddenPrimary = cs.primary.toArgb()
                Column(Modifier.fillMaxWidth().background(cs.surface).padding(16.dp)) {
                    QuoteBlock(quote = shortQuote)
                }
            }
        }
        composeRule.waitForIdle()

        val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val density = composeRule.density.density
        // 引用块位于 (16dp, 16dp) 起，检查原 3dp 竖条位置（x = 17.5dp，y = 32dp）呈 surfaceContainerLow 而非 primary
        val sampleX = (17.5f * density).roundToInt()
        val sampleY = (32f * density).roundToInt()
        val pixel = bmp.getPixel(sampleX, sampleY)
        val deltaToSurfaceLow = maxOf(
            abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(expectedSurfaceLow)),
            abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(expectedSurfaceLow)),
            abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(expectedSurfaceLow)),
        )
        val deltaToPrimary = maxOf(
            abs(android.graphics.Color.red(pixel) - android.graphics.Color.red(forbiddenPrimary)),
            abs(android.graphics.Color.green(pixel) - android.graphics.Color.green(forbiddenPrimary)),
            abs(android.graphics.Color.blue(pixel) - android.graphics.Color.blue(forbiddenPrimary)),
        )
        assertTrue("引用块左缘应为 surfaceContainerLow（delta=$deltaToSurfaceLow），不再绘制主色竖条（deltaPrimary=$deltaToPrimary）", deltaToSurfaceLow <= 4 && deltaToPrimary >= 20)
    }

    @Test
    @Config(qualifiers = "w411dp-h420dp-xhdpi")
    fun u8_quote_block_light() = captureQuote("u8_quote_block_light", HiThemeMode.LIGHT, pureBlack = false)

    @Test
    @Config(qualifiers = "w411dp-h420dp-xhdpi")
    fun u8_quote_block_dark() = captureQuote("u8_quote_block_dark", HiThemeMode.DARK, pureBlack = false)

    @Test
    @Config(qualifiers = "w411dp-h420dp-xhdpi")
    fun u8_quote_block_pure_black() = captureQuote("u8_quote_block_pure_black", HiThemeMode.DARK, pureBlack = true)

    private fun captureQuote(name: String, themeMode: HiThemeMode, pureBlack: Boolean) {
        composeRule.setContent {
            HiTheme(themeMode = themeMode, pureBlack = pureBlack, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                Column(
                    modifier = Modifier.fillMaxWidth().background(cs.surface).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    QuoteBlock(quote = shortQuote)
                    QuoteBlock(quote = longQuote)
                    Text(
                        text = "楼层自身正文使用 onSurface 颜色，与上方引用块的 onSurfaceVariant 拉开清晰的阅读层次。",
                        style = HiTheme.typography.postBody,
                        color = cs.onSurface,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("展开").assertIsDisplayed()
        composeRule.onRoot().captureHiSnapshot(name)
    }
}
