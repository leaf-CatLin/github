package com.github.catlina.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.github.catlina.ui.markdown.MarkdownParser.Block
import com.github.catlina.ui.markdown.MarkdownParser.Inline

/**
 * Markdown 渲染器：把 [MarkdownParser.parse] 的 AST 渲染成 Compose UI。
 *
 * - 标题 / 段落 / 引用 / 分隔线 / 无序+有序列表 / 围栏代码块 / 表格
 * - 行内：粗体 / 斜体 / 删除线 / 行内代码 / 链接（链接点击走 [onLinkClick]）
 *
 * [scrollable] 为 true 时自带纵向滚动（适合整页使用）；
 * 嵌入已滚动容器时传 false，避免嵌套滚动冲突。
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    onLinkClick: (String) -> Unit = {},
    imageResolver: ((String) -> String?)? = null,
) {
    val blocks = rememberMarkdown(markdown)
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            blocks.forEach { block ->
                MarkdownBlock(block, onLinkClick = onLinkClick, imageResolver = imageResolver)
            }
        }
    }
    if (scrollable) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            content()
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun MarkdownBlock(
    block: Block,
    onLinkClick: (String) -> Unit,
    imageResolver: ((String) -> String?)? = null,
) {
    when (block) {
        is Block.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Text(
                text = buildInline(block.inline, onLinkClick),
                style = style.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            )
        }

        is Block.Paragraph -> {
            // 段落内可能混有图片：把连续文本与图片拆成独立段渲染
            val resolver = imageResolver
            val segments = remember(block.inline, resolver != null) {
                splitParagraphSegments(block.inline, imagesEnabled = resolver != null)
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                segments.forEach { segment ->
                    when (segment) {
                        is ParagraphSegment.Text -> Text(
                            text = buildInline(segment.inlines, onLinkClick),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )

                        is ParagraphSegment.Image -> ImageView(segment.image, resolver, segment.linkUrl)
                    }
                }
            }
        }

        is Block.CodeBlock -> {
            CodeBlockView(block)
        }

        is Block.BlockQuote -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                block.blocks.forEach { MarkdownBlock(it, onLinkClick, imageResolver) }
            }
        }

        is Block.ListBlock -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                block.items.forEachIndexed { index, itemBlocks ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            text = if (block.ordered) "${index + 1}." else "•",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            itemBlocks.forEach { MarkdownBlock(it, onLinkClick, imageResolver) }
                        }
                    }
                }
            }
        }

        is Block.Table -> {
            TableView(block)
        }

        Block.ThematicBreak -> {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

@Composable
private fun CodeBlockView(block: Block.CodeBlock) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (MaterialTheme.colorScheme.background.luminance() > 0.5) {
                    Color(0xFFF0F0F2)
                } else {
                    Color(0xFF17181C)
                }
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (!block.language.isNullOrBlank()) {
            Text(
                text = block.language.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Text(
            text = block.code,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 18.sp,
            ),
        )
    }
}

@Composable
private fun TableView(block: Block.Table) {
    Column(Modifier.fillMaxWidth()) {
        // 表头
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
            block.headers.forEach { header ->
                Text(
                    text = buildInline(listOf(header), onLinkClick = {}),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f).padding(8.dp),
                )
            }
        }
        block.rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { cell ->
                    Text(
                        text = buildInline(listOf(cell), onLinkClick = {}),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f).padding(8.dp),
                    )
                }
            }
        }
    }
}

/** 段落分段：连续文本 / 图片。 */
private sealed interface ParagraphSegment {
    class Text(val inlines: List<Inline>) : ParagraphSegment
    /** [linkUrl] 非空表示图片被链接包裹（徽章语法 `[![alt](img)](url)`），点击打开链接。 */
    class Image(val image: Inline.Image, val linkUrl: String? = null) : ParagraphSegment
}

/**
 * 把段落行内序列切成文本段与图片节点；图片被链接包裹（徽章）时也作为图片段。
 * [imagesEnabled] 为 false（无可解析地址）时图片留在文本段中，按 alt 文本渲染。
 */
private fun splitParagraphSegments(inlines: List<Inline>, imagesEnabled: Boolean): List<ParagraphSegment> {
    val segments = mutableListOf<ParagraphSegment>()
    var buf = mutableListOf<Inline>()
    fun flush() {
        if (buf.isNotEmpty()) {
            segments += ParagraphSegment.Text(buf.toList())
            buf = mutableListOf()
        }
    }
    for (inline in inlines) {
        if (imagesEnabled && inline is Inline.Image) {
            flush()
            segments += ParagraphSegment.Image(inline)
            continue
        }
        if (imagesEnabled && inline is Inline.Link) {
            val badge = inline.children.singleOrNull() as? Inline.Image
            if (badge != null) {
                flush()
                segments += ParagraphSegment.Image(badge, linkUrl = inline.url)
                continue
            }
        }
        buf += inline
    }
    flush()
    return segments
}

/** 渲染单张 Markdown 图片；加载失败或无法解析地址时回退为 alt 文本。 */
@Composable
private fun ImageView(image: Inline.Image, imageResolver: ((String) -> String?)?, linkUrl: String? = null) {
    val resolved = imageResolver?.invoke(image.src).orEmpty()
    var failed by remember(resolved) { mutableStateOf(false) }
    if (resolved.isEmpty() || failed) {
        Text(
            text = image.alt.ifEmpty { image.src },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 2.dp),
        )
    } else {
        val uriHandler = LocalUriHandler.current
        val link = linkUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        AsyncImage(
            model = resolved,
            contentDescription = image.alt.ifEmpty { null },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .then(
                    if (link != null) {
                        Modifier.clickable { uriHandler.openUri(link) }
                    } else {
                        Modifier
                    },
                ),
            contentScale = ContentScale.Fit,
            onError = { failed = true },
        )
    }
}

/** 渲染行内元素序列为单一 AnnotatedString。 */
@Composable
private fun buildInline(inlines: List<Inline>, onLinkClick: (String) -> Unit): androidx.compose.ui.text.AnnotatedString {
    val base = MaterialTheme.typography.bodyMedium
    val builder = androidx.compose.ui.text.AnnotatedString.Builder()
    for (inline in inlines) {
        appendInline(builder, inline, base, onLinkClick)
    }
    return builder.toAnnotatedString()
}

@Composable
private fun appendInline(
    builder: androidx.compose.ui.text.AnnotatedString.Builder,
    inline: Inline,
    base: TextStyle,
    onLinkClick: (String) -> Unit,
) {
    when (inline) {
        is Inline.TextRun -> builder.append(inline.text)

        is Inline.Bold -> {
            builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
            inline.children.forEach { appendInline(builder, it, base, onLinkClick) }
            builder.pop()
        }

        is Inline.Italic -> {
            builder.pushStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
            inline.children.forEach { appendInline(builder, it, base, onLinkClick) }
            builder.pop()
        }

        is Inline.Strike -> {
            builder.pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
            inline.children.forEach { appendInline(builder, it, base, onLinkClick) }
            builder.pop()
        }

        is Inline.InlineCode -> {
            builder.pushStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    background = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                ),
            )
            builder.append(inline.code)
            builder.pop()
        }

        is Inline.Link -> {
            val url = inline.url
            val linkStyle = SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
            // http(s) 链接用 LinkAnnotation.Url 渲染：点击由系统打开浏览器（与 GitHub 行为一致）
            if (url.startsWith("http://") || url.startsWith("https://")) {
                builder.withLink(
                    LinkAnnotation.Url(url = url, styles = TextLinkStyles(style = linkStyle)),
                ) {
                    inline.children.forEach { appendInline(builder, it, base, onLinkClick) }
                }
            } else {
                builder.pushStyle(linkStyle)
                inline.children.forEach { appendInline(builder, it, base, onLinkClick) }
                builder.pop()
            }
        }

        is Inline.Image -> builder.append(inline.alt.ifEmpty { inline.src })
    }
}

/** remember 封装：把 markdown 字符串解析成 AST（避免反复解析）。 */
@Composable
private fun rememberMarkdown(markdown: String): List<Block> {
    return androidx.compose.runtime.remember(markdown) { MarkdownParser.parse(markdown) }
}