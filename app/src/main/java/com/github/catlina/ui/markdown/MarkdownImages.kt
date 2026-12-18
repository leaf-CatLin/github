package com.github.catlina.ui.markdown

/**
 * Markdown 图片地址解析（GitHub 仓库内文件）：
 * - `http(s)://` / `//` / `data:` 绝对地址直通；
 * - 以 `/` 开头视为仓库根路径；
 * - 其余相对路径按 [filePath] 所在目录解析为仓库内路径；
 * - 最终拼成 `https://raw.githubusercontent.com/{owner}/{repo}/{branch}/{path}`。
 *
 * 无法解析时返回 null（渲染器回退为 alt 文本）。
 */
fun repoImageResolver(
    owner: String,
    repo: String,
    branch: String,
    filePath: String,
): (String) -> String? {
    val baseDir = filePath.substringBeforeLast('/', "")
    return { raw ->
        val src = raw.trim()
        when {
            src.isEmpty() -> null
            src.startsWith("http://") || src.startsWith("https://") || src.startsWith("data:") -> src
            src.startsWith("//") -> "https:$src"
            owner.isBlank() || repo.isBlank() -> null
            else -> {
                val path = if (src.startsWith("/")) {
                    resolveRepoPath("", src)
                } else {
                    resolveRepoPath(baseDir, src)
                }
                if (path.isEmpty()) null
                else "https://raw.githubusercontent.com/$owner/$repo/$branch/$path"
            }
        }
    }
}

/** 把相对路径按 [baseDir] 归一化（处理 `.` / `..` / 多余斜杠），返回仓库内路径。 */
private fun resolveRepoPath(baseDir: String, src: String): String {
    val parts = mutableListOf<String>()
    if (baseDir.isNotBlank()) {
        baseDir.split('/').forEach { if (it.isNotBlank()) parts += it }
    }
    src.split('/').forEach { seg ->
        when (seg) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts += seg
        }
    }
    return parts.joinToString("/")
}
