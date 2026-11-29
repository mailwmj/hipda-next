package net.jejer.hipda.feature.imageviewer

import net.jejer.hipda.feature.common.SafeLinkPolicy
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 长图判定阈值：高宽比 `height / width > 2.5f`（product-design.md §6.3）。 */
const val LONG_IMAGE_HEIGHT_WIDTH_RATIO: Float = 2.5f

/** 看图全链路图片 URL 严格 `http`/`https` 白名单。 */
fun sanitizeViewerImageUrl(rawUrl: String?): String? = SafeLinkPolicy.sanitizeHttpUrl(rawUrl)

/** 根据已校验 URL 路径判断是否为 GIF 动图。 */
fun isGifUrl(rawUrl: String?): Boolean {
    val safeUrl = sanitizeViewerImageUrl(rawUrl) ?: return false
    return safeUrl.toHttpUrlOrNull()?.pathSegments?.lastOrNull().orEmpty().endsWith(".gif", ignoreCase = true)
}

/** 判定是否为长图（高宽比严格大于 [LONG_IMAGE_HEIGHT_WIDTH_RATIO]）。 */
fun isLongImage(width: Int, height: Int): Boolean =
    width > 0 && height > 0 && (height.toFloat() / width.toFloat()) > LONG_IMAGE_HEIGHT_WIDTH_RATIO
