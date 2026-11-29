package net.jejer.hipda.testing

import coil3.Uri
import coil3.annotation.InternalCoilApi
import coil3.fetch.Fetcher
import coil3.util.FetcherServiceLoaderTarget
import java.io.IOException
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass

/**
 * 单元测试默认 Coil 网络兜底拦截异常：
 * 表明某测试未注入离线 ImageLoader（或误用真实外网 URL）而触碰了外部主机，已在 OkHttp 发出真实网络请求之前被截断。
 */
class OfflineTestNetworkBlockedException(
    val blockedUrl: String,
    message: String,
) : IOException(message)

/**
 * 单元测试全局 Coil 3 `ServiceLoader` 网络守卫（仅打包在 `src/test`，不影响任何生产代码与 APK）：
 *
 * - 以最高优先级（[Int.MAX_VALUE]）注册在 `META-INF/services/coil3.util.FetcherServiceLoaderTarget`，
 *   在任何测试通过默认 `SingletonImageLoader` 或 `ImageLoader.Builder(context).build()` 加载 `http`/`https` 图片时，
 *   始终排在 `OkHttpNetworkFetcherServiceLoaderTarget` 之前；
 * - 放行回环地址（`localhost` / `127.0.0.1` / `::1`），确保 `MockWebServer` 测试不受影响；
 * - 拦截一切外部主机（如 `www.4d4y.com`），记录拦截 URL 并立即抛出 [OfflineTestNetworkBlockedException]，
 *   保证即使未来新增的 `NextAppRoot` 或任意 Compose 测试忘记注入离线加载器，也不会向真实站点发出网络请求。
 */
@OptIn(InternalCoilApi::class)
class OfflineTestCoilNetworkBlockerTarget : FetcherServiceLoaderTarget<Uri> {

    override fun factory(): Fetcher.Factory<Uri> = Fetcher.Factory { data, _, _ ->
        val scheme = data.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return@Factory null
        val host = extractHost(data)
        if (isLoopbackHost(host)) return@Factory null
        val url = data.toString()
        Fetcher {
            blockedExternalUrls += url
            throw OfflineTestNetworkBlockedException(
                blockedUrl = url,
                message = "单元测试禁止通过默认 Coil 网络加载外部主机 ($url)，请显式注入 OfflineTestImageLoader 或改用 MockWebServer（localhost/127.0.0.1）",
            )
        }
    }

    override fun type(): KClass<Uri> = Uri::class

    override fun priority(): Int = Int.MAX_VALUE

    companion object {
        val blockedExternalUrls: CopyOnWriteArrayList<String> = CopyOnWriteArrayList()

        fun clearBlockedExternalUrls() {
            blockedExternalUrls.clear()
        }

        internal fun extractHost(uri: Uri): String? {
            val parsedHost = runCatching { URI(uri.toString()).host }.getOrNull()
            if (!parsedHost.isNullOrBlank()) return parsedHost
            val authority = uri.authority ?: return null
            val withoutUser = authority.substringAfter('@')
            return if (withoutUser.startsWith('[')) {
                withoutUser.substringBefore(']').removePrefix("[")
            } else {
                withoutUser.substringBefore(':')
            }
        }

        internal fun isLoopbackHost(host: String?): Boolean {
            val normalized = host?.trim()?.trim('[', ']')?.lowercase() ?: return false
            return normalized == "localhost" || normalized == "127.0.0.1" || normalized == "::1"
        }
    }
}
