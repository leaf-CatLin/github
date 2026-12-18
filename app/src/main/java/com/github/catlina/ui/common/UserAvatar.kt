package com.github.catlina.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/**
 * 圆形用户头像。
 *
 * - 有 `avatar_url` 时走 Coil（全局 ImageLoader 自带内存 + 磁盘缓存，同一 URL 不会重复下载；SVG 头像也能解码）；
 * - 加载中显示首字母占位，加载失败或地址为空时同样回退为首字母圆形占位。
 */
@Composable
fun UserAvatar(
    avatarUrl: String?,
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val url = avatarUrl?.takeIf { it.isNotBlank() }
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        // 底图：首字母占位（图片加载成功后被覆盖；失败时保留）
        Text(
            text = name.take(1).uppercase().ifEmpty { "?" },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = name,
                modifier = Modifier.matchParentSize().clip(CircleShape),
                contentScale = ContentScale.Crop,
                onError = { failed = true },
            )
        }
    }
}
