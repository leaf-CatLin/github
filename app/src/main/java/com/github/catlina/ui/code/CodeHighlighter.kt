package com.github.catlina.ui.code

/**
 * 极简代码语法高亮器：按语言返回行内 token 区间。
 *
 * 纯 Kotlin 无 Android 依赖，可 JVM 单测。策略：按行用正则提取
 * 注释 / 字符串 / 数字 / 关键字 / 注解 / 类型名，再按「从左到右、先到先占」
 * 合并重叠区间。跨行块注释按「从块注释起始符到行尾」近似处理。
 */
object CodeHighlighter {

    enum class Kind { KEYWORD, STRING, COMMENT, NUMBER, TYPE, ANNOTATION }

    data class Span(val start: Int, val end: Int, val kind: Kind) {
        init {
            require(start in 0..end) { "invalid span $start..$end" }
        }
    }

    // ======================================================================
    // 语言识别（按文件名 / 扩展名）
    // ======================================================================

    private val LANG_BY_EXT = mapOf(
        "kt" to "kotlin", "kts" to "kotlin",
        "java" to "java",
        "py" to "python", "pyw" to "python",
        "js" to "javascript", "jsx" to "javascript", "mjs" to "javascript", "cjs" to "javascript",
        "ts" to "typescript", "tsx" to "typescript",
        "go" to "go",
        "rs" to "rust",
        "c" to "c", "h" to "c",
        "cpp" to "cpp", "cc" to "cpp", "cxx" to "cpp", "hpp" to "cpp", "hh" to "cpp",
        "cs" to "csharp",
        "swift" to "swift",
        "rb" to "ruby",
        "php" to "php",
        "html" to "html", "htm" to "html", "xml" to "html", "svg" to "html",
        "css" to "css",
        "scss" to "css", "less" to "css",
        "sh" to "shell", "bash" to "shell", "zsh" to "shell", "fish" to "shell",
        "json" to "json",
        "yaml" to "yaml", "yml" to "yaml",
        "sql" to "sql",
        "gradle" to "groovy", "groovy" to "groovy",
        "dart" to "dart",
        "md" to "markdown",
        "toml" to "toml",
        "ini" to "ini", "properties" to "ini",
    )

    private val LANG_BY_NAME = mapOf(
        "dockerfile" to "dockerfile",
        "makefile" to "makefile",
        "gradlew" to "shell",
        ".gitignore" to "ini",
        "license" to "plain",
    )

    /** 根据文件路径推断语言名；推断不出返回 null（原样显示）。 */
    fun languageForFile(path: String): String? {
        val name = path.substringAfterLast('/')
        if (name.isBlank()) return null
        val lower = name.lowercase()
        LANG_BY_NAME[lower]?.let { return it }
        val ext = lower.substringAfterLast('.', "")
        if (ext == lower) return null // 无扩展名
        return LANG_BY_EXT[ext]
    }

    // ======================================================================
    // 行内高亮
    // ======================================================================

    /** 返回一行文本的高亮区间（不放缩，位置为原串下标）。 */
    fun highlightLine(line: String, language: String?): List<Span> {
        if (language.isNullOrBlank()) return emptyList()
        val ruleSets = RULES[language] ?: RULES["plain"] ?: return emptyList()

        val candidates = mutableListOf<Triple<Int, Int, Kind>>()
        for (rule in ruleSets) {
            // 按顺序匹配，避免同一位置多重匹配；每种规则用其正则
            val regex = rule.regex
            for (m in regex.findAll(line)) {
                if (!m.value.isNullOrBlank() && m.value.isNotEmpty()) {
                    candidates += Triple(m.range.first, m.range.last + 1, rule.kind)
                }
            }
        }
        if (candidates.isEmpty()) return emptyList()

        // 排序：起点升序，同一起点按优先级（规则顺序）
        candidates.sortWith(
            compareBy({ it.first }, { priority(it.third) }),
        )

        // 贪心去重叠
        val spans = mutableListOf<Span>()
        var cursor = 0
        for ((s, e, kind) in candidates) {
            if (s < cursor) continue
            spans += Span(s, e, kind)
            cursor = e
        }
        return spans
    }

    private fun priority(kind: Kind): Int = when (kind) {
        Kind.STRING -> 0
        Kind.COMMENT -> 1
        Kind.KEYWORD -> 2
        Kind.NUMBER -> 3
        Kind.TYPE -> 4
        Kind.ANNOTATION -> 5
    }

    // ======================================================================
    // 规则定义
    // ======================================================================

    private data class Rule(val kind: Kind, val regex: Regex)

    // 通用正则（跨语言）
    private val reStringDq = Regex("\"(?:\\\\.|[^\"\\\\])*\"")
    private val reStringSq = Regex("'(?:\\\\.|[^'\\\\])*'")
    private val reTemplate = Regex("`(?:\\\\.|[^`\\\\])*`")
    private val reNumber = Regex("""\b0[xX][0-9a-fA-F_]+|\b\d[\d_]*(?:\.[\d_]+)?(?:[eE][+-]?\d+)?(?:[fFdDlLuU])?""")
    private val reAnnotation = Regex("@[A-Za-z_][A-Za-z0-9_]*(?:\\([^)\\n]*\\))?")
    private fun reLineComment(marker: String) = Regex(Regex.escape(marker) + ".*")
    private fun reBlockComment() = Regex("""/\*.*?\*/|/\*.*""")
    private fun reHtmlComment() = Regex("""<!--.*?-->|<!--.*""")
    private fun reHashComment() = Regex("#.*")
    private fun reSqlComment() = Regex("""--.*""")
    private fun reKeywords(vararg words: String) = Regex("""\b(${words.joinToString("|") { Regex.escape(it) }})\b""")
    private fun reType() = Regex("""\b[A-Z][A-Za-z0-9_]*\b""")

    private const val TYPED = true

    private val RULES: Map<String, List<Rule>> = buildMap {
        // ---------- Kotlin ----------
        put(
            "kotlin",
            listOf(
                Rule(Kind.STRING, reTemplate),
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum", "typealias",
                        "if", "else", "when", "for", "while", "do", "return", "break", "continue",
                        "in", "is", "as", "try", "catch", "finally", "throw", "null", "true", "false",
                        "private", "public", "protected", "internal", "override", "open", "abstract", "final",
                        "companion", "init", "constructor", "import", "package", "suspend", "operator",
                        "lateinit", "by", "where", "reified", "inline", "noinline", "crossinline",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.ANNOTATION, reAnnotation),
                if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
            ),
        )

        // ---------- Java ----------
        put(
            "java",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "class", "interface", "enum", "extends", "implements", "new", "return",
                        "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue",
                        "try", "catch", "finally", "throw", "throws", "void", "null", "true", "false",
                        "public", "private", "protected", "static", "final", "abstract", "synchronized",
                        "import", "package", "this", "super", "instanceof", "volatile", "transient", "native",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.ANNOTATION, reAnnotation),
                if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
            ),
        )

        // ---------- Python ----------
        put(
            "python",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reHashComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "def", "class", "return", "if", "elif", "else", "for", "while", "in", "not", "and", "or",
                        "import", "from", "as", "try", "except", "finally", "raise", "with", "lambda", "pass",
                        "break", "continue", "yield", "global", "nonlocal", "del", "assert", "is", "None", "True", "False",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.ANNOTATION, reAnnotation),
            ),
        )

        // ---------- JavaScript / TypeScript ----------
        for (lang in listOf("javascript", "typescript")) {
            put(
                lang,
                listOf(
                    Rule(Kind.STRING, reTemplate),
                    Rule(Kind.STRING, reStringDq),
                    Rule(Kind.STRING, reStringSq),
                    Rule(Kind.COMMENT, reLineComment("//")),
                    Rule(Kind.COMMENT, reBlockComment()),
                    Rule(
                        Kind.KEYWORD,
                        reKeywords(
                            "const", "let", "var", "function", "class", "return", "if", "else", "for", "while",
                            "do", "switch", "case", "break", "continue", "new", "delete", "typeof", "instanceof",
                            "in", "of", "try", "catch", "finally", "throw", "async", "await", "yield", "import",
                            "from", "export", "default", "extends", "super", "this", "null", "undefined", "true", "false",
                            "interface", "type", "enum", "implements", "readonly", "public", "private", "protected",
                        ),
                    ),
                    Rule(Kind.NUMBER, reNumber),
                    Rule(Kind.ANNOTATION, reAnnotation),
                    Rule(Kind.STRING, Regex("/(?![/*])(?:\\\\.|[^/\\n])+/[gimsuy]*")), // 正则字面量（简单）
                ),
            )
        }

        // ---------- Go ----------
        put(
            "go",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.STRING, Regex("`[^`]*`")),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "func", "package", "import", "var", "const", "type", "struct", "interface", "map", "chan",
                        "if", "else", "for", "range", "switch", "case", "default", "break", "continue", "goto",
                        "return", "go", "defer", "select", "fallthrough", "nil", "true", "false",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
            ),
        )

        // ---------- Rust ----------
        put(
            "rust",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.STRING, Regex("b?r#*\"(?:\\\\.|[^\"])*\"#*")),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reLineComment("///")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "fn", "let", "mut", "const", "static", "struct", "enum", "trait", "impl", "mod", "use",
                        "pub", "crate", "self", "Self", "super", "if", "else", "match", "for", "while", "loop",
                        "return", "break", "continue", "where", "type", "ref", "move", "async", "await", "dyn",
                        "true", "false", "in", "unsafe", "extern",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
            ),
        )

        // ---------- C / C++ / C# ----------
        for (lang in listOf("c", "cpp", "csharp")) {
            put(
                lang,
                listOf(
                    Rule(Kind.STRING, reStringDq),
                    Rule(Kind.STRING, reStringSq),
                    Rule(Kind.COMMENT, reLineComment("//")),
                    Rule(Kind.COMMENT, reBlockComment()),
                    Rule(
                        Kind.KEYWORD,
                        reKeywords(
                            "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue",
                            "return", "void", "int", "char", "float", "double", "long", "short", "unsigned",
                            "signed", "const", "static", "struct", "class", "enum", "union", "typedef", "new",
                            "delete", "namespace", "using", "public", "private", "protected", "virtual", "override",
                            "template", "typename", "this", "nullptr", "true", "false", "bool", "auto", "extern",
                            "sizeof", "inline", "try", "catch", "throw", "string", "var", "null",
                        ),
                    ),
                    Rule(Kind.NUMBER, reNumber),
                    Rule(Kind.ANNOTATION, reAnnotation),
                    if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
                ),
            )
        }

        // ---------- Swift / Ruby / PHP / Dart ----------
        put(
            "swift",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "func", "class", "struct", "enum", "protocol", "extension", "let", "var", "if", "else",
                        "for", "while", "repeat", "switch", "case", "return", "guard", "defer", "in", "where",
                        "import", "public", "private", "internal", "fileprivate", "static", "final", "override",
                        "init", "self", "nil", "true", "false", "throws", "async", "await", "typealias",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
            ),
        )

        put(
            "ruby",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reHashComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "def", "class", "module", "end", "if", "elsif", "else", "unless", "while", "until", "for",
                        "in", "do", "return", "yield", "require", "require_relative", "include", "extend", "attr",
                        "new", "nil", "true", "false", "self", "super", "case", "when", "then", "begin", "rescue",
                        "ensure", "raise", "lambda", "proc", "and", "or", "not",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        put(
            "php",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reHashComment()),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "function", "class", "interface", "trait", "extends", "implements", "namespace", "use",
                        "public", "private", "protected", "static", "const", "if", "else", "elseif", "for", "foreach",
                        "while", "switch", "case", "break", "continue", "return", "echo", "print", "new", "try",
                        "catch", "finally", "throw", "true", "false", "null", "isset", "empty", "require", "include",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.ANNOTATION, reAnnotation),
            ),
        )

        // ---------- HTML / CSS ----------
        put(
            "html",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reHtmlComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "html", "head", "body", "div", "span", "a", "img", "p", "h1", "h2", "h3", "h4", "h5", "h6",
                        "ul", "ol", "li", "table", "tr", "td", "th", "form", "input", "button", "select", "option",
                        "textarea", "script", "style", "link", "meta", "title", "nav", "header", "footer", "main",
                        "section", "article", "aside", "br", "hr", "strong", "em", "code", "pre", "blockquote",
                        "iframe", "video", "audio", "canvas", "label", "template", "!DOCTYPE",
                    ),
                ),
                Rule(Kind.ANNOTATION, Regex("</?[A-Za-z][A-Za-z0-9-]*")),
                Rule(Kind.STRING, Regex("[=][^\"]*")),
            ),
        )

        put(
            "css",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.KEYWORD, reKeywords("important", "inherit", "initial", "auto", "none", "flex", "block", "inline", "absolute", "relative", "fixed")),
                Rule(Kind.TYPE, Regex("#[0-9a-fA-F]{3,8}\\b|\\.[A-Za-z_-][A-Za-z0-9_-]*|[A-Za-z_-][A-Za-z0-9_-]*(?=\\s*\\{)")),
            ),
        )

        // ---------- Shell ----------
        put(
            "shell",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.COMMENT, reHashComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "if", "then", "else", "elif", "fi", "for", "while", "until", "do", "done", "case", "esac",
                        "function", "in", "return", "exit", "export", "declare", "local", "readonly", "shift",
                        "set", "unset", "true", "false", "echo", "cd", "mkdir", "rm", "cp", "mv", "ls", "cat",
                        "grep", "sed", "awk", "curl", "wget", "git", "sudo", "source",
                    ),
                ),
                Rule(Kind.STRING, Regex("\\$\\{[^}]*\\}|\\$[A-Za-z_][A-Za-z0-9_]*")),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        // ---------- JSON / YAML / TOML / INI ----------
        put(
            "json",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.KEYWORD, reKeywords("true", "false", "null")),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        put(
            "yaml",
            listOf(
                Rule(Kind.COMMENT, reHashComment()),
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.KEYWORD, reKeywords("true", "false", "null", "yes", "no", "on", "off")),
                Rule(Kind.TYPE, Regex("[A-Za-z_][A-Za-z0-9_-]*(?=:)")),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        put(
            "toml",
            listOf(
                Rule(Kind.COMMENT, reHashComment()),
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.TYPE, Regex("\\[[^\\]]*\\]")),
                Rule(Kind.KEYWORD, reKeywords("true", "false")),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        put(
            "ini",
            listOf(
                Rule(Kind.COMMENT, reHashComment()),
                Rule(Kind.COMMENT, reLineComment(";")),
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.TYPE, Regex("\\[[^\\]]*\\]|^[A-Za-z_][A-Za-z0-9_.-]*(?==)")),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        // ---------- SQL ----------
        put(
            "sql",
            listOf(
                Rule(Kind.COMMENT, reSqlComment()),
                Rule(Kind.COMMENT, reHashComment()),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(Kind.STRING, reStringSq),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
                        "CREATE", "TABLE", "DROP", "ALTER", "ADD", "JOIN", "LEFT", "RIGHT", "INNER", "OUTER",
                        "ON", "AS", "GROUP", "BY", "ORDER", "HAVING", "LIMIT", "OFFSET", "UNION", "ALL",
                        "AND", "OR", "NOT", "NULL", "IS", "IN", "LIKE", "BETWEEN", "EXISTS", "PRIMARY", "KEY",
                        "FOREIGN", "REFERENCES", "INDEX", "VIEW", "DISTINCT", "COUNT", "SUM", "AVG", "MIN", "MAX",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
            ),
        )

        // ---------- Groovy / Gradle ----------
        put(
            "groovy",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.STRING, reTemplate),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "def", "class", "interface", "enum", "trait", "return", "if", "else", "for", "while",
                        "switch", "case", "break", "continue", "try", "catch", "finally", "throw", "new",
                        "import", "package", "public", "private", "protected", "static", "final", "true", "false",
                        "null", "in", "as", "this", "super", "it", "void", "repositories", "dependencies",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.ANNOTATION, reAnnotation),
                Rule(Kind.STRING, Regex("\\$\\{[^}]*\\}")),
            ),
        )

        // ---------- Dart ----------
        put(
            "dart",
            listOf(
                Rule(Kind.STRING, reStringDq),
                Rule(Kind.STRING, reStringSq),
                Rule(Kind.STRING, reTemplate),
                Rule(Kind.COMMENT, reLineComment("//")),
                Rule(Kind.COMMENT, reBlockComment()),
                Rule(
                    Kind.KEYWORD,
                    reKeywords(
                        "void", "class", "extends", "implements", "with", "new", "return", "if", "else", "for",
                        "while", "do", "switch", "case", "break", "continue", "try", "catch", "finally", "throw",
                        "import", "part", "library", "export", "final", "const", "var", "static", "abstract",
                        "this", "super", "true", "false", "null", "int", "double", "String", "bool", "List", "Map",
                    ),
                ),
                Rule(Kind.NUMBER, reNumber),
                Rule(Kind.ANNOTATION, reAnnotation),
                if (TYPED) Rule(Kind.TYPE, reType()) else Rule(Kind.TYPE, Regex("(?!)")),
            ),
        )

        // ---------- Markdown（无高亮，防误染） ----------
        put("markdown", emptyList())

        put("plain", emptyList())

        // 最后兜底：未知语言 = 基础通用着色（字符串/注释/数字）
        put("none", listOf(Rule(Kind.STRING, reStringDq), Rule(Kind.COMMENT, reLineComment("#"))))
    }

    /** 语言是否存在（供 UI 判断是否需要高亮）。 */
    fun isSupported(language: String?): Boolean = !language.isNullOrBlank() && RULES.containsKey(language)
}