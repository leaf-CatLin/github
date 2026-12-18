package com.github.catlina.ui.markdown

/**
 * 轻量 Markdown 解析器：把 Markdown 文本解析成块级 + 行内 AST。
 *
 * 覆盖常见 GitHub 语法（README / Issue / PR 正文够用）：
 *  - ATX 标题 `#`~`######`
 *  - 围栏代码块 ```` ``` ```` / `~~~`（带语言名）
 *  - 无序列表 `-` / `*` / `+`，有序列表 `1.`
 *  - 引用 `>`
 *  - 分隔线 `---`
 *  - 表格 `| a | b |`（含对齐分隔行 `|---|`）
 *  - 行内：`**粗体**` / `*斜体*` / `~~删除线~~` / `` `行内代码` `` / `[链接](url)`
 *
 * 纯 Kotlin，无 Android 依赖，可 JVM 单测。
 */
object MarkdownParser {

    // ======================================================================
    // AST
    // ======================================================================

    sealed class Block {
        data class Heading(val level: Int, val inline: List<Inline>) : Block()
        data class Paragraph(val inline: List<Inline>) : Block()
        data class CodeBlock(val language: String?, val code: String) : Block()
        data class BlockQuote(val blocks: List<Block>) : Block()
        data class ListBlock(val ordered: Boolean, val items: List<List<Block>>) : Block()
        data class Table(val headers: List<Inline>, val rows: List<List<Inline>>) : Block()
        object ThematicBreak : Block()
    }

    sealed class Inline {
        data class TextRun(val text: String) : Inline()
        data class Bold(val children: List<Inline>) : Inline()
        data class Italic(val children: List<Inline>) : Inline()
        data class Strike(val children: List<Inline>) : Inline()
        data class InlineCode(val code: String) : Inline()
        data class Link(val url: String, val children: List<Inline>) : Inline()
        data class Image(val alt: String, val src: String) : Inline()
    }

    // ======================================================================
    // 入口
    // ======================================================================

    /** 解析生成块列表；`crlf` 归一到 `\n`。 */
    fun parse(source: String): List<Block> {
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<Block>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            when {
                // 围栏代码块
                isFence(trimmed) -> {
                    val lang = trimmed.dropWhile { it == '`' || it == '~' }.trim().ifBlank { null }
                    val fenceChar = trimmed.first()
                    val fenceLen = trimmed.takeWhile { it == fenceChar }.length
                    val buf = StringBuilder()
                    i++
                    while (i < lines.size && !(lines[i].trim().all { it == fenceChar } && lines[i].trim().length >= fenceLen)) {
                        buf.append(lines[i]).append('\n')
                        i++
                    }
                    i++ // 跳过结束围栏
                    blocks += Block.CodeBlock(lang, buf.toString().trimEnd('\n'))
                }

                // ATX 标题
                isHeading(trimmed) -> {
                    val level = trimmed.takeWhile { it == '#' }.length
                    val text = trimmed.drop(level).trimStart().trimEnd { it == '#' || it == ' ' }
                    blocks += Block.Heading(level, parseInline(text))
                    i++
                }

                // 分隔线（---、***、___，且至少 3 个）
                isThematicBreak(trimmed) -> {
                    blocks += Block.ThematicBreak
                    i++
                }

                // 引用
                trimmed.startsWith(">") -> {
                    val quoteLines = mutableListOf<String>()
                    while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                        quoteLines += lines[i].trim().removePrefix(">").trimStart()
                        i++
                    }
                    blocks += Block.BlockQuote(parse(quoteLines.joinToString("\n")))
                }

                // 表格（当前行含 | 且下一行是分隔行）
                trimmed.contains("|") && i + 1 < lines.size && isTableSeparator(lines[i + 1].trim()) -> {
                    val headerCells = splitTableRow(trimmed)
                    i += 2
                    val rows = mutableListOf<List<Inline>>()
                    while (i < lines.size && lines[i].trim().contains("|")) {
                        rows.add(splitTableRow(lines[i].trim()).flatMap { parseInline(it) })
                        i++
                    }
                    blocks += Block.Table(
                        headers = headerCells.flatMap { parseInline(it) },
                        rows = rows,
                    )
                }

                // 列表
                listMarker(trimmed) != null -> {
                    val (ordered, marker) = listMarker(trimmed)!!
                    val items = mutableListOf<List<Block>>()
                    while (i < lines.size) {
                        val m = listMarker(lines[i].trim()) ?: break
                        if (m.first != ordered) break
                        val content = lines[i].trim().removePrefix(m.second).trimStart()
                        val itemLines = mutableListOf(content)
                        i++
                        // 缩进续行（4 空格或 tab 开头，或非列表空内容）
                        while (i < lines.size) {
                            val t = lines[i]
                            if (listMarker(t.trim()) != null && listMarker(t.trim())!!.first == ordered) break
                            if (t.isBlank()) { i++; continue }
                            if (t.startsWith("    ") || t.startsWith("\t")) {
                                itemLines += t.removePrefix("    ").removePrefix("\t")
                                i++
                            } else if (t.trimStart().startsWith(">")) {
                                itemLines += t.trimStart()
                                i++
                            } else break
                        }
                        items += parse(itemLines.joinToString("\n"))
                    }
                    blocks += Block.ListBlock(ordered, items)
                }

                // 空行
                trimmed.isEmpty() -> i++

                // 普通段落（连续非空非特殊行）
                else -> {
                    val buf = StringBuilder()
                    while (i < lines.size) {
                        val t = lines[i].trim()
                        if (t.isEmpty()) break
                        if (isFence(t) || isHeading(t) || isThematicBreak(t) || listMarker(t) != null) break
                        if (t.startsWith(">")) break
                        if (buf.isNotEmpty()) buf.append(' ')
                        buf.append(t)
                        i++
                    }
                    blocks += Block.Paragraph(parseInline(buf.toString()))
                }
            }
        }
        return blocks
    }

    // ======================================================================
    // 块级判定
    // ======================================================================

    private fun isFence(trimmed: String): Boolean {
        if (trimmed.length < 3) return false
        val c = trimmed.first()
        if (c != '`' && c != '~') return false
        // 开围栏允许带语言名（```kotlin）；结束围栏在块内单独判定（纯围栏字符）
        return trimmed.takeWhile { it == c }.length >= 3
    }

    private fun isHeading(trimmed: String): Boolean {
        val hashCount = trimmed.takeWhile { it == '#' }.length
        return hashCount in 1..6 && (trimmed.length == hashCount || trimmed[hashCount] == ' ')
    }

    private fun isThematicBreak(trimmed: String): Boolean {
        if (trimmed.length < 3) return false
        val c = trimmed.first()
        if (c != '-' && c != '*' && c != '_') return false
        return trimmed.all { it == c || it == ' ' }
    }

    private fun isTableSeparator(trimmed: String): Boolean {
        if (!trimmed.contains('-')) return false
        val cells = trimmed.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (cells.isEmpty()) return false
        return cells.all { cell ->
            val c = cell.trim().trimStart(':').trimEnd(':').trim()
            c.isNotEmpty() && c.all { it == '-' }
        }
    }

    private fun splitTableRow(trimmed: String): List<String> {
        val row = trimmed.trim().trim('|')
        return row.split('|').map { it.trim() }
    }

    /** 返回 (ordered, marker)，如 ("- " 无序 / "1. " 有序)。 */
    private fun listMarker(trimmed: String): Pair<Boolean, String>? {
        val m = Regex("""^([-*+]|\d+[.)])\s+""").find(trimmed) ?: return null
        val marker = m.value.trim()
        val ordered = marker.any { it.isDigit() }
        return ordered to "$marker "
    }

    // ======================================================================
    // 行内解析
    // ======================================================================

    /** 解析行内元素：粗体/斜体/删除线/行内代码/链接。 */
    fun parseInline(text: String): List<Inline> {
        val out = mutableListOf<Inline>()
        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            when (ch) {
                '`' -> {
                    // 行内代码：`` `...` ``
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        out += Inline.InlineCode(text.substring(i + 1, end))
                        i = end + 1
                    } else {
                        out += Inline.TextRun("`")
                        i++
                    }
                }

                '!' -> {
            // 图片 ![alt](src)
            if (i + 1 < n && text[i + 1] == '[') {
                val img = tryParseImage(text, i)
                if (img != null) {
                    out += Inline.Image(img.alt, img.src)
                    i = img.endIndex
                } else {
                    out += Inline.TextRun("!")
                    i++
                }
            } else {
                out += Inline.TextRun("!")
                i++
            }
        }

        '<' -> {
            // HTML 行内/块级标签：a -> 链接，img -> 图片，br -> 换行，其余标签剥掉并递归处理内部 HTML。
            // GitHub 原始 HTML 语义：HTML 内的 Markdown 不再解析，但嵌套 HTML 标签照常生效。
            val tag = tryParseHtmlTag(text, i)
            if (tag != null) {
                when (tag.kind) {
                    HtmlKind.IMAGE -> out += Inline.Image(tag.alt.orEmpty(), tag.src.orEmpty())
                    HtmlKind.BREAK -> out += Inline.TextRun("\n")
                    // 行内 HTML 标签（a/sub/sup/span/...）内的 Markdown 继续解析（对齐 GitHub）；
                    // 块级标签（div/p/table/...）内按原始 HTML 内容处理。
                    HtmlKind.LINK -> out += Inline.Link(
                        tag.href.orEmpty(),
                        if (tag.markdown) parseInline(tag.content.orEmpty()) else parseHtmlInline(tag.content.orEmpty()),
                    )

                    HtmlKind.RAW -> out += if (tag.markdown) {
                        parseInline(tag.content.orEmpty())
                    } else {
                        parseHtmlInline(tag.content.orEmpty())
                    }
                }
                i = tag.endIndex
            } else {
                out += Inline.TextRun("<")
                i++
            }
        }

        '[' -> {
                    // 链接 [text](url)：保留 Link 节点（渲染为可点击链接）
                    val link = tryParseLink(text, i)
                    if (link != null) {
                        out += Inline.Link(link.url, link.children)
                        i = link.endIndex
                    } else {
                        out += Inline.TextRun("[")
                        i++
                    }
                }

                '*' -> {
                    if (i + 1 < n && text[i + 1] == '*') {
                        // **bold**
                        val end = text.indexOf("**", i + 2)
                        if (end > i) {
                            out += Inline.Bold(parseInline(text.substring(i + 2, end)))
                            i = end + 2
                        } else {
                            // 未闭合：其余部分按字面文本（GitHub 同样不解析）
                            out += Inline.TextRun(text.substring(i))
                            i = n
                        }
                    } else {
                        // *italic*
                        val end = findDelim(text, i + 1, '*')
                        if (end > i) {
                            out += Inline.Italic(parseInline(text.substring(i + 1, end)))
                            i = end + 1
                        } else {
                            out += Inline.TextRun("*")
                            i++
                        }
                    }
                }

                '_' -> {
                    if (i + 1 < n && text[i + 1] == '_') {
                        // __bold__
                        val end = text.indexOf("__", i + 2)
                        if (end > i) {
                            out += Inline.Bold(parseInline(text.substring(i + 2, end)))
                            i = end + 2
                        } else {
                            out += Inline.TextRun("__")
                            i += 2
                        }
                    } else {
                        out += Inline.TextRun("_")
                        i++
                    }
                }

                '~' -> {
                    if (i + 1 < n && text[i + 1] == '~') {
                        // ~~strike~~
                        val end = text.indexOf("~~", i + 2)
                        if (end > i) {
                            out += Inline.Strike(parseInline(text.substring(i + 2, end)))
                            i = end + 2
                        } else {
                            out += Inline.TextRun("~~")
                            i += 2
                        }
                    } else {
                        out += Inline.TextRun("~")
                        i++
                    }
                }

                else -> {
                    // 收集普通文本直到下一个特殊字符
                    val start = i
                    while (i < n && text[i] != '`' && text[i] != '[' && text[i] != '*' && text[i] != '_' && text[i] != '~' && text[i] != '!' && text[i] != '<') {
                        i++
                    }
                    if (i > start) out += Inline.TextRun(text.substring(start, i))
                }
            }
        }
        return out
    }

    private fun findDelim(text: String, from: Int, ch: Char): Int {
        var i = from
        while (i < text.length) {
            if (text[i] == ch && (i == 0 || text[i - 1] != ch)) return i
            i++
        }
        return -1
    }

    private data class ParsedLink(val url: String, val children: List<Inline>, val endIndex: Int)

    private data class ParsedImage(val alt: String, val src: String, val endIndex: Int)

    private enum class HtmlKind { IMAGE, BREAK, LINK, RAW }

    private data class ParsedHtml(
        val kind: HtmlKind,
        val endIndex: Int,
        val content: String? = null,
        val src: String? = null,
        val alt: String? = null,
        val href: String? = null,
        /** true = content 按 Markdown 解析（行内 HTML 标签）；false = 按原始 HTML 解析（块级标签）。 */
        val markdown: Boolean = false,
    )

    /**
     * CommonMark 块级 HTML 标签：这些标签包裹的内容不按 Markdown 解析（与 GitHub 一致）。
     * 不在列表中的行内标签（a / sub / sup / span / strong / em / code / kbd / picture ...）内容仍按 Markdown 解析。
     */
    private val BLOCK_TAGS = setOf(
        "address", "article", "aside", "base", "basefont", "blockquote", "body", "caption", "center", "col",
        "colgroup", "dd", "details", "dialog", "dir", "div", "dl", "dt", "fieldset", "figcaption", "figure",
        "footer", "form", "frame", "frameset", "h1", "h2", "h3", "h4", "h5", "h6", "head", "header", "hr",
        "html", "iframe", "legend", "li", "link", "main", "menu", "menuitem", "nav", "noframes", "ol",
        "optgroup", "option", "p", "param", "search", "section", "summary", "table", "tbody", "td", "tfoot",
        "th", "thead", "title", "tr", "track", "ul",
    )

    private fun tryParseLink(text: String, start: Int): ParsedLink? {
        // 支持嵌套方括号：徽章语法 [![alt](img)](url)
        val close = findMatchingBracket(text, start)
        if (close < 0) return null
        if (close + 1 >= text.length || text[close + 1] != '(') return null
        val parenEnd = text.indexOf(')', close + 2)
        if (parenEnd < 0) return null
        val url = text.substring(close + 2, parenEnd).trim()
        if (url.isEmpty()) return null
        val label = text.substring(start + 1, close)
        return ParsedLink(
            url = url,
            children = parseInline(label),
            endIndex = parenEnd + 1,
        )
    }

    /** 从 `[` 开始找与之配对的 `]`（支持嵌套）；找不到返回 -1。 */
    private fun findMatchingBracket(text: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    /** 解析 `![alt](src)`；`start` 指向 `!`。失败返回 null（调用方按普通文本处理）。 */
    private fun tryParseImage(text: String, start: Int): ParsedImage? {
        val link = tryParseLink(text, start + 1) ?: return null
        val close = findMatchingBracket(text, start + 1)
        if (close < 0) return null
        // 去掉可选的 title：![alt](src "title")
        val src = link.url.substringBefore(' ').substringBefore('\t').trim()
        if (src.isEmpty()) return null
        return ParsedImage(
            alt = text.substring(start + 2, close),
            src = src,
            endIndex = link.endIndex,
        )
    }

    /**
     * 解析 `<...>` HTML 标签。
     * 返回 null 表示不是可识别的标签（调用方按普通文本 `<` 处理）。
     *
     * 语义（对齐 GitHub 原始 HTML）：
     *  - `img` -> IMAGE；`br` -> BREAK；
     *  - `a href` -> LINK（内容递归按 HTML 解析）；
     *  - 其它任意标签 -> RAW（剥掉标签，内部再按 HTML 递归解析，Markdown 不解析）；
     *  - 单独出现的闭合标签 / 无闭合的开标签 -> RAW 空内容（仅剥离标签）。
     */
    private fun tryParseHtmlTag(text: String, start: Int): ParsedHtml? {
        val close = text.indexOf('>', start + 1)
        if (close < 0) return null
        val raw = text.substring(start + 1, close)
        val trimmedRaw = raw.trimStart()
        // 注释 <!-- ... -->
        if (trimmedRaw.startsWith("!--")) {
            val end = text.indexOf("-->", start + 4)
            return if (end >= 0) ParsedHtml(HtmlKind.RAW, end + 3) else null
        }
        // 闭合标签：只剥离
        if (trimmedRaw.startsWith("/")) return ParsedHtml(HtmlKind.RAW, close + 1)
        val tagName = Regex("""^([a-zA-Z][a-zA-Z0-9-]*)""").find(trimmedRaw)?.groupValues?.get(1)?.lowercase() ?: return null
        if (tagName == "img") {
            val src = Regex("""src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
            val alt = Regex("""alt\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
            return ParsedHtml(HtmlKind.IMAGE, close + 1, src = src, alt = alt)
        }
        if (tagName == "br") return ParsedHtml(HtmlKind.BREAK, close + 1)
        // 查找闭合标签（忽略大小写；同名嵌套只处理最简单情况）
        val endTag = findCloseTag(text, close + 1, tagName)
        var endIndex = close + 1
        var content: String? = null
        if (endTag > close) {
            val endGt = text.indexOf('>', endTag)
            if (endGt > endTag) {
                content = text.substring(close + 1, endTag)
                endIndex = endGt + 1
            }
        }
        if (tagName == "a") {
            val href = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
            return if (href != null) {
                ParsedHtml(HtmlKind.LINK, endIndex, content = content, href = href, markdown = true)
            } else {
                ParsedHtml(HtmlKind.RAW, endIndex, content = content, markdown = true)
            }
        }
        return ParsedHtml(HtmlKind.RAW, endIndex, content = content, markdown = tagName !in BLOCK_TAGS)
    }

    private fun findCloseTag(text: String, from: Int, tagName: String): Int {
        val needle = "</$tagName"
        var i = text.indexOf(needle, from, ignoreCase = true)
        while (i >= 0) {
            val after = i + needle.length
            if (after >= text.length || text[after] == '>' || text[after].isWhitespace()) return i
            i = text.indexOf(needle, after, ignoreCase = true)
        }
        return -1
    }

    /** 按 HTML 语义解析片段内容：识别嵌套标签（img/br/a 等），其余字符按文本；不解析 Markdown。 */
    private fun parseHtmlInline(text: String): List<Inline> {
        val out = mutableListOf<Inline>()
        var i = 0
        val n = text.length
        var textStart = 0
        while (i < n) {
            val lt = text.indexOf('<', i)
            if (lt < 0) break
            val tag = tryParseHtmlTag(text, lt)
            if (tag == null) {
                i = lt + 1
                continue
            }
            if (lt > textStart) out += Inline.TextRun(text.substring(textStart, lt))
            when (tag.kind) {
                HtmlKind.IMAGE -> out += Inline.Image(tag.alt.orEmpty(), tag.src.orEmpty())
                HtmlKind.BREAK -> out += Inline.TextRun("\n")
                HtmlKind.LINK -> out += Inline.Link(
                    tag.href.orEmpty(),
                    if (tag.markdown) parseInline(tag.content.orEmpty()) else parseHtmlInline(tag.content.orEmpty()),
                )

                HtmlKind.RAW -> out += if (tag.markdown) {
                    parseInline(tag.content.orEmpty())
                } else {
                    parseHtmlInline(tag.content.orEmpty())
                }
            }
            i = tag.endIndex
            textStart = i
        }
        if (textStart < n) out += Inline.TextRun(text.substring(textStart))
        return out
    }
}