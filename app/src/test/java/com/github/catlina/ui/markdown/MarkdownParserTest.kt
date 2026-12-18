package com.github.catlina.ui.markdown

import com.github.catlina.ui.markdown.MarkdownParser.Block
import com.github.catlina.ui.markdown.MarkdownParser.Inline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [MarkdownParser] 纯 JVM 单测：覆盖标题/代码块/列表/表格/引用/行内强调。 */
class MarkdownParserTest {

    private fun text(str: String) = Inline.TextRun(str)

    // ------------------------------------------------------------------ 标题

    @Test
    fun `heading levels 1 to 6`() {
        val src = (1..6).joinToString("\n") { "#".repeat(it) + " 标题$it" }
        val blocks = MarkdownParser.parse(src)
        assertEquals(6, blocks.size)
        blocks.forEachIndexed { i, b ->
            val h = b as Block.Heading
            assertEquals(i + 1, h.level)
            assertEquals(listOf(text("标题${i + 1}")), h.inline)
        }
    }

    @Test
    fun `heading trailing hashes stripped`() {
        val blocks = MarkdownParser.parse("# 你好 ##")
        val h = blocks.single() as Block.Heading
        assertEquals(1, h.level)
        assertEquals("你好", (h.inline.single() as Inline.TextRun).text)
    }

    @Test
    fun `hash without space is a paragraph`() {
        val blocks = MarkdownParser.parse("#notHeading")
        assertTrue(blocks.single() is Block.Paragraph)
    }

    // ---------------------------------------------------------------- 代码块

    @Test
    fun `fenced code block with language`() {
        val blocks = MarkdownParser.parse(
            """
            ```kotlin
            fun main() {
                println("hi")
            }
            ```
            """.trimIndent(),
        )
        val cb = blocks.single() as Block.CodeBlock
        assertEquals("kotlin", cb.language)
        assertTrue(cb.code.contains("fun main()"))
        assertTrue(cb.code.contains("println"))
    }

    @Test
    fun `fenced code block no language`() {
        val blocks = MarkdownParser.parse("```\nraw text\n```")
        val cb = blocks.single() as Block.CodeBlock
        assertEquals(null, cb.language)
        assertEquals("raw text", cb.code)
    }

    @Test
    fun `tilde fence`() {
        val blocks = MarkdownParser.parse("~~~\ncode\n~~~")
        assertTrue(blocks.single() is Block.CodeBlock)
    }

    @Test
    fun `code fence does not eat following paragraph`() {
        val blocks = MarkdownParser.parse("```\na\n```\n后文")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is Block.CodeBlock)
        assertTrue(blocks[1] is Block.Paragraph)
    }

    // ------------------------------------------------------------------ 列表

    @Test
    fun `unordered list`() {
        val blocks = MarkdownParser.parse("- 苹果\n- 香蕉\n- 橘子")
        val list = blocks.single() as Block.ListBlock
        assertEquals(false, list.ordered)
        assertEquals(3, list.items.size)
        val first = list.items[0].single() as Block.Paragraph
        assertEquals("苹果", (first.inline.single() as Inline.TextRun).text)
    }

    @Test
    fun `ordered list numbers`() {
        val blocks = MarkdownParser.parse("1. 第一\n2. 第二\n3. 第三")
        val list = blocks.single() as Block.ListBlock
        assertTrue(list.ordered)
        assertEquals(3, list.items.size)
    }

    @Test
    fun `list with continuation line`() {
        val blocks = MarkdownParser.parse("- 第一行\n    第二行缩进")
        val list = blocks.single() as Block.ListBlock
        val first = list.items[0]
        // 缩进续行属于同一段落（GitHub 软换行渲染为空格）
        val para = first.single() as Block.Paragraph
        val text = para.inline.joinToString("") { (it as? Inline.TextRun)?.text ?: "" }
        assertEquals("第一行 第二行缩进", text)
    }

    @Test
    fun `list marker with star and plus`() {
        val blocks = MarkdownParser.parse("* 甲\n+ 乙")
        val list = blocks.single() as Block.ListBlock
        assertEquals(2, list.items.size)
    }

    // ------------------------------------------------------------------ 表格

    @Test
    fun `simple table`() {
        val src = """
            | 名称 | 值 |
            | --- | --- |
            | A | 1 |
            | B | 2 |
        """.trimIndent()
        val blocks = MarkdownParser.parse(src)
        val table = blocks.single() as Block.Table
        assertEquals(2, table.headers.size)
        assertEquals("名称", (table.headers[0] as Inline.TextRun).text)
        assertEquals(2, table.rows.size)
        assertEquals("A", (table.rows[0][0] as Inline.TextRun).text)
        assertEquals("2", (table.rows[1][1] as Inline.TextRun).text)
    }

    @Test
    fun `table with alignment separators`() {
        val src = "| a | b |\n| :- | -: |\n| 1 | 2 |"
        val table = MarkdownParser.parse(src).single() as Block.Table
        assertEquals(1, table.rows.size)
    }

    // ------------------------------------------------------------------ 引用

    @Test
    fun `blockquote`() {
        val blocks = MarkdownParser.parse("> 引用的第一行\n> 第二行")
        val q = blocks.single() as Block.BlockQuote
        assertEquals(1, q.blocks.size)
        val para = q.blocks.single() as Block.Paragraph
        assertEquals("引用的第一行 第二行", (para.inline.single() as Inline.TextRun).text)
    }

    // ------------------------------------------------------------------ 分隔线与段落

    @Test
    fun `thematic break`() {
        val blocks = MarkdownParser.parse("---")
        assertTrue(blocks.single() is Block.ThematicBreak)
    }

    @Test
    fun `paragraph merges consecutive lines`() {
        val blocks = MarkdownParser.parse("第一行\n第二行")
        val p = blocks.single() as Block.Paragraph
        assertEquals("第一行 第二行", (p.inline.single() as Inline.TextRun).text)
    }

    // ------------------------------------------------------------------ 行内

    @Test
    fun `bold and italic`() {
        val inline = MarkdownParser.parseInline("**粗体** 和 *斜体*")
        assertEquals(3, inline.size)
        val bold = inline[0] as Inline.Bold
        assertEquals("粗体", (bold.children.single() as Inline.TextRun).text)
        assertEquals(" 和 ", (inline[1] as Inline.TextRun).text)
        val italic = inline[2] as Inline.Italic
        assertEquals("斜体", (italic.children.single() as Inline.TextRun).text)
    }

    @Test
    fun `inline code`() {
        val inline = MarkdownParser.parseInline("用 `code` 表示")
        val code = inline[1] as Inline.InlineCode
        assertEquals("code", code.code)
    }

    @Test
    fun `link parses url and label`() {
        val inline = MarkdownParser.parseInline("[GitHub](https://github.com)")
        assertEquals(1, inline.size)
        val link = inline.single() as Inline.Link
        assertEquals("https://github.com", link.url)
        assertEquals("GitHub", (link.children.single() as Inline.TextRun).text)
    }

    @Test
    fun `strikethrough`() {
        val inline = MarkdownParser.parseInline("~~删除~~")
        val strike = inline.single() as Inline.Strike
        assertEquals("删除", (strike.children.single() as Inline.TextRun).text)
    }

    @Test
    fun `mixed inline emphasis nesting`() {
        val inline = MarkdownParser.parseInline("**加*斜*粗**")
        val bold = inline.single() as Inline.Bold
        assertTrue(bold.children.size == 3)
    }

    @Test
    fun `unterminated emphasis stays literal`() {
        val inline = MarkdownParser.parseInline("**没有闭合")
        assertEquals(1, inline.size)
        assertEquals("**没有闭合", (inline[0] as Inline.TextRun).text)
    }

    // ------------------------------------------------------------------ 综合

    @Test
    fun `full readme sample`() {
        val src = """
            # 标题

            介绍段落，含 **重点** 和 `inline`。

            - 功能一
            - 功能二

            ```kotlin
            val x = 1
            ```

            > 引用块

            | 列1 | 列2 |
            | --- | --- |
            | a | b |
        """.trimIndent()
        val blocks = MarkdownParser.parse(src)
        val types = blocks.map { it::class.simpleName }
        assertTrue(types.contains("Heading"))
        assertTrue(types.contains("Paragraph"))
        assertTrue(types.contains("ListBlock"))
        assertTrue(types.contains("CodeBlock"))
        assertTrue(types.contains("BlockQuote"))
        assertTrue(types.contains("Table"))
    }

    @Test
    fun `crlf normalized`() {
        val blocks = MarkdownParser.parse("# 你好\r\n正文\r\n")
        assertEquals(2, blocks.size)
    }

    @Test
    fun `empty input produces no blocks`() {
        assertTrue(MarkdownParser.parse("").isEmpty())
        assertTrue(MarkdownParser.parse("\n\n").isEmpty())
    }

    @Test
    fun `nested code fence inside paragraph not swallowed`() {
        val blocks = MarkdownParser.parse("段落前\n```\n代码\n```")
        assertEquals(2, blocks.size)
    }

    // ------------------------------------------------------------- 图片 / HTML

    @Test
    fun `markdown image syntax`() {
        val blocks = MarkdownParser.parse("![logo](assets/logo.png)")
        val p = blocks.single() as Block.Paragraph
        assertEquals(listOf(Inline.Image("logo", "assets/logo.png")), p.inline)
    }

    @Test
    fun `image inside paragraph with text`() {
        val blocks = MarkdownParser.parse("前 ![a](x.png) 后")
        val inline = (blocks.single() as Block.Paragraph).inline
        assertEquals(Inline.TextRun("前 "), inline[0])
        assertEquals(Inline.Image("a", "x.png"), inline[1])
        assertEquals(Inline.TextRun(" 后"), inline[2])
    }

    @Test
    fun `image with title keeps url only`() {
        val blocks = MarkdownParser.parse("![a](x.png \"标题\")")
        val p = blocks.single() as Block.Paragraph
        assertEquals(Inline.Image("a", "x.png"), p.inline.single())
    }

    @Test
    fun `badge image inside link`() {
        val blocks = MarkdownParser.parse("[![Build](badge.svg)](https://ci.example.com)")
        val p = blocks.single() as Block.Paragraph
        val link = p.inline.single() as Inline.Link
        assertEquals("https://ci.example.com", link.url)
        assertEquals(listOf(Inline.Image("Build", "badge.svg")), link.children)
    }

    @Test
    fun `html img inside div`() {
        val blocks = MarkdownParser.parse("""<div align="center"><img src="https://x/y.png" alt="logo"></div>""")
        val p = blocks.single() as Block.Paragraph
        assertEquals(listOf(Inline.Image("logo", "https://x/y.png")), p.inline)
    }

    @Test
    fun `html anchor tag`() {
        val blocks = MarkdownParser.parse("""<a href="https://example.com">链接文字</a>""")
        val p = blocks.single() as Block.Paragraph
        val link = p.inline.single() as Inline.Link
        assertEquals("https://example.com", link.url)
        assertEquals(listOf(Inline.TextRun("链接文字")), link.children)
    }

    @Test
    fun `html br and other tags stripped`() {
        val blocks = MarkdownParser.parse("甲<br>乙 <span>丙</span>")
        val p = blocks.single() as Block.Paragraph
        val joined = p.inline.joinToString("") { inline ->
            when (inline) {
                is Inline.TextRun -> inline.text
                is Inline.Image -> "[img]"
                else -> "[?]"
            }
        }
        assertEquals("甲\n乙 丙", joined)
    }

    @Test
    fun `div block around markdown image still parses image`() {
        val blocks = MarkdownParser.parse("<div align=\"center\">\n\n![logo](logo.png)\n\n</div>")
        assertTrue(blocks.any { b ->
            b is Block.Paragraph && b.inline.singleOrNull() == Inline.Image("logo", "logo.png")
        })
        // 起止 div 标签本身不应作为文本出现
        val allText = blocks.filterIsInstance<Block.Paragraph>()
            .flatMap { it.inline }
            .filterIsInstance<Inline.TextRun>()
            .joinToString("") { it.text }
        assertTrue(!allText.contains("div"))
    }

    @Test
    fun `plain less-than is not html`() {
        val blocks = MarkdownParser.parse("a < b 且 c < d")
        val p = blocks.single() as Block.Paragraph
        val joined = p.inline.joinToString("") { (it as? Inline.TextRun)?.text ?: "" }
        assertEquals("a < b 且 c < d", joined)
    }

    @Test
    fun `inline html tag content parses markdown`() {
        val blocks = MarkdownParser.parse("""<sub>赞助 [Vectrust](https://x.test) 与 [我们](mailto:a@b.c)</sub>""")
        val p = blocks.single() as Block.Paragraph
        val link = p.inline.filterIsInstance<Inline.Link>().firstOrNull()
        assertNotNull(link)
        assertEquals("https://x.test", link!!.url)
    }

    @Test
    fun `block html tag content does not parse markdown`() {
        val blocks = MarkdownParser.parse("""<div align="center">[x](https://x.test)</div>""")
        val p = blocks.single() as Block.Paragraph
        assertTrue(p.inline.none { it is Inline.Link })
        val text = p.inline.filterIsInstance<Inline.TextRun>().joinToString("") { it.text }
        assertTrue(text.contains("[x](https://x.test)"))
    }

    @Test
    fun `anchor wrapping picture image`() {
        val blocks = MarkdownParser.parse(
            """<a href="docs/guide.md"><picture><source srcset="a-dark.svg"><img src="assets/hero.svg" alt="hero"></picture></a>""",
        )
        val p = blocks.single() as Block.Paragraph
        val link = p.inline.single() as Inline.Link
        assertEquals("docs/guide.md", link.url)
        assertTrue(link.children.any { it is Inline.Image && it.src == "assets/hero.svg" })
    }

    @Test
    fun `image inside generic anchor link`() {
        val blocks = MarkdownParser.parse("""<a href="https://x.test"><img src="p.png" alt="p"></a>""")
        val p = blocks.single() as Block.Paragraph
        val link = p.inline.single() as Inline.Link
        assertEquals("https://x.test", link.url)
        assertTrue(link.children.single() == Inline.Image("p", "p.png"))
    }
}