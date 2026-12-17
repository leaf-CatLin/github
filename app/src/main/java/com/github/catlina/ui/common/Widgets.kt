package com.github.catlina.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 小号灰色说明文字。 */
@Composable
fun MetaText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 状态徽章（open/closed/merged 等）。 */
@Composable
fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Medium,
    )
}

/** Issue / PR 的标签 chip。 */
@Composable
fun LabelChip(name: String, hexColor: String, modifier: Modifier = Modifier) {
    val color = parseHexColor(hexColor)
    Text(
        text = name,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 解析 `#RRGGBB` / `RRGGBB`，失败回退灰色。 */
fun parseHexColor(hex: String): Color {
    val cleaned = hex.trim().removePrefix("#")
    return runCatching {
        val v = cleaned.toLong(16)
        if (cleaned.length == 6) Color(0xFF000000 or v) else Color(v)
    }.getOrElse { Color(0xFF8B949E) }
}

/** 代码等宽字体片段。 */
@Composable
fun MonoText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
    )
}

/** 语言小圆点 + 名称。 */
@Composable
fun LanguageDot(language: String, modifier: Modifier = Modifier) {
    val color = when (language.lowercase()) {
        "kotlin" -> Color(0xFFA97BFF)
        "java" -> Color(0xFFB07219)
        "python" -> Color(0xFF3572A5)
        "javascript" -> Color(0xFFF1E05A)
        "typescript" -> Color(0xFF3178C6)
        "go" -> Color(0xFF00ADD8)
        "rust" -> Color(0xFFDEA584)
        "c" -> Color(0xFF555555)
        "c++" -> Color(0xFFF34B7D)
        "c#" -> Color(0xFF178600)
        "swift" -> Color(0xFFF05138)
        "ruby" -> Color(0xFF701516)
        "php" -> Color(0xFF4F5D95)
        "html" -> Color(0xFFE34C26)
        "css" -> Color(0xFF563D7C)
        "shell" -> Color(0xFF89E051)
        "dart" -> Color(0xFF00B4AB)
        else -> Color(0xFF8B949E)
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Spacer(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(5.dp))
        MetaText(language)
    }
}

/** 竖向小间距。 */
@Composable
fun Gap(space: Int) {
    Spacer(Modifier.height(space.dp))
}

/** 一行内的等分水平间距。 */
@Composable
fun HGap(space: Int) {
    Spacer(Modifier.width(space.dp))
}

/** 统计数字行。 */
@Composable
fun StatRow(vararg pairs: Pair<String, String>, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        pairs.forEach { (label, value) ->
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                MetaText(label)
            }
        }
    }
}
