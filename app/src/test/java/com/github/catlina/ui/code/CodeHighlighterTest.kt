package com.github.catlina.ui.code

import com.github.catlina.ui.code.CodeHighlighter.Kind
import com.github.catlina.ui.code.CodeHighlighter.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [CodeHighlighter] 纯 JVM 单测：语言识别 + 各类 token 高亮区间。 */
class CodeHighlighterTest {

    // ------------------------------------------------------------ 语言识别

    @Test
    fun `kt extension maps to kotlin`() {
        assertEquals("kotlin", CodeHighlighter.languageForFile("Foo.kt"))
        assertEquals("kotlin", CodeHighlighter.languageForFile("path/To/File.kts"))
    }

    @Test
    fun `common extensions`() {
        assertEquals("java", CodeHighlighter.languageForFile("Main.java"))
        assertEquals("python", CodeHighlighter.languageForFile("main.py"))
        assertEquals("javascript", CodeHighlighter.languageForFile("a.js"))
        assertEquals("typescript", CodeHighlighter.languageForFile("b.ts"))
        assertEquals("go", CodeHighlighter.languageForFile("c.go"))
        assertEquals("rust", CodeHighlighter.languageForFile("d.rs"))
        assertEquals("json", CodeHighlighter.languageForFile("data.json"))
        assertEquals("yaml", CodeHighlighter.languageForFile("conf.yml"))
        assertEquals("shell", CodeHighlighter.languageForFile("run.sh"))
        assertEquals("sql", CodeHighlighter.languageForFile("query.sql"))
        assertEquals("html", CodeHighlighter.languageForFile("index.html"))
        assertEquals("css", CodeHighlighter.languageForFile("style.css"))
        assertEquals("markdown", CodeHighlighter.languageForFile("README.md"))
    }

    @Test
    fun `well-known names without extension`() {
        assertEquals("dockerfile", CodeHighlighter.languageForFile("Dockerfile"))
        assertEquals("makefile", CodeHighlighter.languageForFile("Makefile"))
        assertEquals("plain", CodeHighlighter.languageForFile("LICENSE"))
    }

    @Test
    fun `unknown or extension-less returns null`() {
        assertNull(CodeHighlighter.languageForFile("notes.txt"))
        assertNull(CodeHighlighter.languageForFile("README"))
        assertNull(CodeHighlighter.languageForFile(""))
    }

    // ------------------------------------------------------------ kotlin 行

    @Test
    fun `kotlin keyword highlighted`() {
        val line = "fun main() {"
        val spans = CodeHighlighter.highlightLine(line, "kotlin")
        assertTrue(spans.any { it.kind == Kind.KEYWORD && it.start == 0 && it.end == 3 })
        assertEquals("fun", line.substring(spans.first { it.kind == Kind.KEYWORD }.start, spans.first { it.kind == Kind.KEYWORD }.end))
    }

    @Test
    fun `kotlin string literal`() {
        val line = "val s = \"hello world\""
        val spans = CodeHighlighter.highlightLine(line, "kotlin")
        val str = spans.firstOrNull { it.kind == Kind.STRING }
        assertNotNull("应有字符串高亮", str)
        assertEquals("\"hello world\"", line.substring(str!!.start, str.end))
    }

    @Test
    fun `kotlin comment not merged into string`() {
        val line = "// 注释"
        val spans = CodeHighlighter.highlightLine(line, "kotlin")
        assertTrue(spans.isEmpty() || spans.all { it.kind == Kind.COMMENT })
    }

    @Test
    fun `number literal`() {
        val line = "val count = 42"
        val spans = CodeHighlighter.highlightLine(line, "kotlin")
        assertEquals("42", line.substring(spans.first { it.kind == Kind.NUMBER }.start, spans.first { it.kind == Kind.NUMBER }.end))
    }

    @Test
    fun `annotation on class`() {
        val line = "@Composable fun X() {}"
        val spans = CodeHighlighter.highlightLine(line, "kotlin")
        assertTrue(spans.any { it.kind == Kind.ANNOTATION && it.start == 0 })
    }

    @Test
    fun `spans are sorted and non-overlapping`() {
        val line = "val s = \"a\" // c" + "  42"
        val spans = CodeHighlighter.highlightLine(line, "kotlin")
        var prev = 0
        for (s in spans) {
            assertTrue("span 起点不应小于前一个终点", s.start >= prev)
            prev = s.end
        }
    }

    // ------------------------------------------------------------ 其它语言

    @Test
    fun `java comment and keyword`() {
        val line = "public class Foo { // x"
        val spans = CodeHighlighter.highlightLine(line, "java")
        assertTrue(spans.any { it.kind == Kind.KEYWORD && line.substring(it.start, it.end) == "public" })
        assertTrue(spans.any { it.kind == Kind.COMMENT })
    }

    @Test
    fun `python string`() {
        val line = "print('hi')"
        val spans = CodeHighlighter.highlightLine(line, "python")
        assertTrue(spans.any { it.kind == Kind.STRING })
    }

    @Test
    fun `json key value`() {
        val line = """{"name": "cat"}"""
        val spans = CodeHighlighter.highlightLine(line, "json")
        // 至少两个字符串 token
        val strings = spans.filter { it.kind == Kind.STRING }
        assertTrue(strings.size >= 2)
        val firstText = line.substring(strings[0].start, strings[0].end)
        assertEquals("\"name\"", firstText)
    }

    @Test
    fun `shell comment and string`() {
        val line = "echo \"hello\" # 注释"
        val spans = CodeHighlighter.highlightLine(line, "shell")
        assertTrue(spans.any { it.kind == Kind.STRING })
        assertTrue(spans.any { it.kind == Kind.COMMENT })
    }

    @Test
    fun `sql keyword`() {
        val line = "SELECT * FROM users"
        val spans = CodeHighlighter.highlightLine(line, "sql")
        val first = spans.firstOrNull()
        assertNotNull(first)
        assertTrue(spans.any { it.kind == Kind.KEYWORD && line.substring(it.start, it.end).equals("SELECT", ignoreCase = true) })
    }

    // ------------------------------------------------------------ 边界

    @Test
    fun `empty or null language yields no spans`() {
        assertTrue(CodeHighlighter.highlightLine("val x = 1", null).isEmpty())
        assertTrue(CodeHighlighter.highlightLine("val x = 1", "").isEmpty())
    }

    @Test
    fun `blank line yields no spans`() {
        assertTrue(CodeHighlighter.highlightLine("   ", "kotlin").isEmpty())
    }

    @Test
    fun `unknown language falls back to plain`() {
        val spans = CodeHighlighter.highlightLine("whatever", "nosuchlang")
        // plain 规则应几乎不命中单词
        assertTrue(spans.isEmpty())
    }

    @Test
    fun `span boundaries are sane`() {
        val line = "val s = \"str\""
        for (s in CodeHighlighter.highlightLine(line, "kotlin")) {
            assertTrue(s.start in 0..line.length)
            assertTrue(s.end in s.start..line.length)
            // 对应原文非空
            assertTrue(s.end > s.start)
        }
    }
}