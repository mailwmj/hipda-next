package net.jejer.hipda.feature.common

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import net.jejer.hipda.data.message.deriveAvatarBaseUrl
import net.jejer.hipda.parser.common.DiscuzUrlHelper

/** 由账号 UID 与论坛服务器地址派生并经白名单校验的真实头像 URL；地址无效或非 http(s) 时返回 `null`。 */
internal fun accountAvatarUrl(uid: String, forumServer: String): String? =
    SafeLinkPolicy.sanitizeHttpUrl(DiscuzUrlHelper.avatarUrlForUid(uid, deriveAvatarBaseUrl(forumServer)))

/** 账号头像叠加层：白名单校验通过后按 [size] 像素解码并铺满占位 [BoxScope]，加载中或失败时透出下层占位。 */
@Composable
fun BoxScope.AccountAvatarImage(avatarUrl: String?, size: Dp) {
    val safeUrl = SafeLinkPolicy.sanitizeHttpUrl(avatarUrl) ?: return
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    val request = remember(context, safeUrl, sizePx) { ImageRequest.Builder(context).data(safeUrl).size(sizePx).build() }
    AsyncImage(model = request, contentDescription = null, imageLoader = currentHiImageLoader(), contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
}
