package net.jejer.hipda.testing

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.Uri
import coil3.annotation.InternalCoilApi
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.util.ServiceLoaderComponentRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 验证全局 Coil 3 `ServiceLoader` 测试网络守卫：
 * 1. `OfflineTestCoilNetworkBlockerTarget` 已自动注册且优先级高于 `OkHttpNetworkFetcherServiceLoaderTarget`；
 * 2. 默认 `ImageLoader.Builder(context).build()` 请求外部主机（如 `www.4d4y.com`）时，在到达 OkHttp 前立即被截断；
 * 3. `MockWebServer` 回环地址（`localhost` / `127.0.0.1`）继续正常放行。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class OfflineTestCoilNetworkBlockerTest {

    @OptIn(InternalCoilApi::class)
    @Test
    fun serviceLoaderRegistration_hasHighestPriorityForUri() {
        val uriFetchers = ServiceLoaderComponentRegistry.fetchers.filter { it.type() == Uri::class }
        val blocker = uriFetchers.firstOrNull { it is OfflineTestCoilNetworkBlockerTarget }
        assertTrue("应通过 META-INF/services 注册 OfflineTestCoilNetworkBlockerTarget", blocker != null)
        val others = uriFetchers.filterNot { it is OfflineTestCoilNetworkBlockerTarget }
        assertTrue("测试类路径应包含默认网络 Fetcher 供 MockWebServer 使用", others.isNotEmpty())
        assertTrue(
            "OfflineTestCoilNetworkBlockerTarget 优先级必须严格高于所有其他 Uri Fetcher",
            others.all { blocker!!.priority() > it.priority() },
        )
    }

    @Test
    fun defaultCoilImageLoader_blocksExternal4d4yHostBeforeOkHttp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val targetUrl = "https://www.4d4y.com/forum/uc_server/data/avatar/000/00/00/42_avatar_middle.jpg"
        OfflineTestCoilNetworkBlockerTarget.clearBlockedExternalUrls()
        val loader = ImageLoader.Builder(context).build()
        try {
            val result = loader.execute(ImageRequest.Builder(context).data(targetUrl).build())
            assertTrue("外网请求必须返回 ErrorResult，实际=$result", result is ErrorResult)
            val err = (result as ErrorResult).throwable
            assertTrue(
                "必须由 OfflineTestCoilNetworkBlockerTarget 截断而非放行到 OkHttp，实际异常=$err",
                err is OfflineTestNetworkBlockedException && err.blockedUrl == targetUrl,
            )
            assertTrue(
                "应记录被截断的外部 URL：$targetUrl",
                targetUrl in OfflineTestCoilNetworkBlockerTarget.blockedExternalUrls,
            )
        } finally {
            loader.shutdown()
        }
    }

    @Test
    fun defaultCoilImageLoader_allowsLoopbackMockWebServer() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val server = MockWebServer()
        server.start()
        val pngBytes = ByteArrayOutputStream().use { out ->
            val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF1E88E5.toInt()) }
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
            out.toByteArray()
        }
        val loader = ImageLoader.Builder(context).build()
        try {
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "image/png")
                    .addHeader("Content-Length", pngBytes.size.toString())
                    .body(Buffer().write(pngBytes))
                    .build(),
            )
            val localUrl = server.url("/avatar_loopback.png").toString()
            OfflineTestCoilNetworkBlockerTarget.clearBlockedExternalUrls()

            val result = loader.execute(ImageRequest.Builder(context).data(localUrl).build())
            assertTrue("MockWebServer 回环地址应允许正常加载，实际=$result", result is SuccessResult)
            assertEquals("MockWebServer 应精确收到 1 次请求", 1, server.requestCount)
            assertFalse(
                "回环地址不得进入外网拦截记录",
                localUrl in OfflineTestCoilNetworkBlockerTarget.blockedExternalUrls,
            )
        } finally {
            loader.shutdown()
            server.close()
        }
    }
}
