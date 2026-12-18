package com.github.catlina.ui.code

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.markdown.MarkdownText
import com.github.catlina.ui.markdown.repoImageResolver

/** 代码查看器：Markdown 文件渲染；其他文本带行号 + 语法高亮。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeViewerScreen(
    repoFullName: String,
    branch: String,
    filePath: String,
    content: String?,
    loading: Boolean,
    error: String?,
    wrap: Boolean = false,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            filePath.substringAfterLast('/'),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MetaText("$repoFullName · $branch")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        val text = content
        val owner = repoFullName.substringBefore('/', "")
        val repo = repoFullName.substringAfter('/', "")
        val resolver = remember(owner, repo, branch, filePath) {
            repoImageResolver(owner, repo, branch, filePath)
        }
        when {
            loading -> LoadingView(Modifier.padding(inner))
            error != null -> ErrorView(error, modifier = Modifier.padding(inner))
            text == null -> EmptyView(text = "无法显示该文件")
            isMarkdownFile(filePath) -> MarkdownText(
                markdown = text,
                modifier = Modifier.padding(inner),
                imageResolver = resolver,
            )
            else -> HighlightedSource(text, filePath, wrap = wrap, modifier = Modifier.padding(inner))
        }
    }
}

/** 判断是否为 Markdown 文件（README / .md）。 */
fun isMarkdownFile(path: String): Boolean {
    val name = path.substringAfterLast('/').lowercase()
    return name == "readme" || name == "readme.md" || name.endsWith(".md") || name.endsWith(".markdown")
}

/** 带行号和语法高亮的源码视图。wrap=false（默认）整页左右滚动；wrap=true 行内自动换行。 */
@Composable
private fun HighlightedSource(text: String, filePath: String, wrap: Boolean, modifier: Modifier = Modifier) {
    val language = remember(filePath) { CodeHighlighter.languageForFile(filePath) }
    val scheme = MaterialTheme.colorScheme
    val themeColors = remember(scheme) {
        val dark = scheme.background.luminance() < 0.5
        if (dark) {
            SourceTheme(
                background = Color(0xFF0D1117),
                keyword = Color(0xFFFF7B72),
                string = Color(0xFFA5D6FF),
                comment = Color(0xFF8B949E),
                number = Color(0xFF79C0FF),
                type = Color(0xFFFFA657),
                annotation = Color(0xFFD2A8FF),
            )
        } else {
            SourceTheme(
                background = Color(0xFFFFFFFF),
                keyword = Color(0xFFCF222E),
                string = Color(0xFF0A3069),
                comment = Color(0xFF6E7781),
                number = Color(0xFF0550AE),
                type = Color(0xFF953800),
                annotation = Color(0xFF8250DF),
            )
        }
    }
    val lines = remember(text) { text.lines() }
    val highlights = remember(text, language) {
        lines.map { CodeHighlighter.highlightLine(it, language) }
    }
    val codeStyle = MaterialTheme.typography.bodySmall.copy(
        fontFamily = FontFamily.Monospace,
        lineHeight = 18.sp,
    )
    val lineNumberStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)

    if (wrap) {
        // 换行模式：行内自动换行，无横向滚动
        LazyColumn(modifier = modifier.fillMaxSize()) {
            item {
                if (language != null) {
                    Text(
                        text = language,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            itemsIndexed(lines) { index, line ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = (index + 1).toString(),
                        modifier = Modifier.padding(end = 12.dp),
                        style = lineNumberStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = buildAnnotatedLine(index, line, highlights, themeColors),
                        style = codeStyle,
                        softWrap = true,
                    )
                }
            }
        }
    } else {
        // 默认不换行：整个代码视图共用一条横向滚动（不再逐行滚动），超出屏幕左右滚动
        val hScroll = rememberScrollState()
        val density = LocalDensity.current
        val textMeasurer = rememberTextMeasurer()
        // 预量最长行并给每行固定宽度，避免懒加载时宽度随可见行变化而抖动
        val contentWidthPx = remember(lines, codeStyle, lineNumberStyle, density) {
            val longestIndex = lines.indices.maxByOrNull { lines[it].length } ?: 0
            val codeWidth = textMeasurer.measure(AnnotatedString(lines[longestIndex]), codeStyle).size.width
            val numberWidth = textMeasurer.measure(AnnotatedString(lines.size.toString()), lineNumberStyle).size.width
            numberWidth + codeWidth + with(density) { 12.dp.roundToPx() } + with(density) { 16.dp.roundToPx() }
        }
        val rowWidth = with(density) { contentWidthPx.toDp() }
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .horizontalScroll(hScroll),
        ) {
            item {
                if (language != null) {
                    Text(
                        text = language,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            itemsIndexed(lines) { index, line ->
                Row(
                    modifier = Modifier
                        .width(rowWidth)
                        .padding(horizontal = 8.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = (index + 1).toString(),
                        modifier = Modifier.padding(end = 12.dp),
                        style = lineNumberStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = buildAnnotatedLine(index, line, highlights, themeColors),
                        style = codeStyle,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** 把一行源码按高亮 span 拼成 AnnotatedString。 */
private fun buildAnnotatedLine(
    index: Int,
    line: String,
    highlights: List<List<CodeHighlighter.Span>>,
    themeColors: SourceTheme,
): AnnotatedString {
    val span = highlights[index]
    if (span.isEmpty()) return AnnotatedString(line.ifEmpty { " " })
    return buildAnnotatedString {
        var cursor = 0
        for (s in span) {
            if (s.start > cursor) append(line.substring(cursor, s.start))
            val style = when (s.kind) {
                CodeHighlighter.Kind.KEYWORD -> SpanStyle(color = themeColors.keyword)
                CodeHighlighter.Kind.STRING -> SpanStyle(color = themeColors.string)
                CodeHighlighter.Kind.COMMENT -> SpanStyle(color = themeColors.comment, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                CodeHighlighter.Kind.NUMBER -> SpanStyle(color = themeColors.number)
                CodeHighlighter.Kind.TYPE -> SpanStyle(color = themeColors.type)
                CodeHighlighter.Kind.ANNOTATION -> SpanStyle(color = themeColors.annotation)
            }
            pushStyle(style)
            append(line.substring(s.start, s.end.coerceAtMost(line.length)))
            pop()
            cursor = s.end.coerceAtMost(line.length)
        }
        if (cursor < line.length) append(line.substring(cursor))
    }
}

/** 源码主题色板。 */
data class SourceTheme(
    val background: Color,
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val type: Color,
    val annotation: Color,
)

// 背景层：整页铺底色（与代码块一致）
@Composable
private fun Modifier.sourceBackground(theme: SourceTheme): Modifier =
    this.then(Modifier.background(theme.background))
