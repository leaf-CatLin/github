package com.github.catlina.data.cache

import java.io.File

/**
 * 缓存目录布局 —— 严格对照需求规格：
 *
 * ```
 * ├─login
 * │      token.json
 * │
 * └─tmp
 *     ├─private
 *     │  └─Token_ID
 *     │      └─writer
 *     │          └─rope_name
 *     │              ├─code
 *     │              │  └─分支名
 *     │              │          code        ← 该分支真实的仓库代码内容
 *     │              ├─Issue
 *     │              │      #Issue号.json
 *     │              └─pull
 *     │                      #PR号.json
 *     │
 *     ├─rope
 *     │  └─writer
 *     │      └─rope_name
 *     │          ├─code
 *     │          │  └─分支名
 *     │          │          code          ← 该分支真实的仓库代码内容
 *     │          ├─Issue
 *     │          │      #Issue号.json
 *     │          └─pull
 *     │                  #PR号.json
 *     │
 *     └─user
 *         └─Token_ID
 *                 INFO.json
 * ```
 *
 * 说明：
 * - `private/` 为「当前 Token 私有」缓存（按 Token_ID 隔离）。
 * - `rope/`   为「跨 Token 共享」缓存（不区分 Token）。
 * - `writer` 为固定的层级名（按规格字面量保留）。
 * - `rope_name` 为仓库名。
 * - `code/{branch}/` 目录本身就是该分支的代码内容（"code" 是内容语义，不是文件名/文件夹）。
 * - `#Issue号.json` / `#PR号.json` 中的 `#` 只是规格里的编号标记，落盘文件名就是 `123.json`。
 */
object CacheLayout {

    // ---------- 规格字面量 ----------
    const val LOGIN_DIR = "login"
    const val TOKEN_FILE = "token.json"
    const val TMP_DIR = "tmp"

    const val PRIVATE_DIR = "private"
    const val ROPE_DIR = "rope"
    const val USER_DIR = "user"

    /** 规格中的固定层级名。 */
    const val WRITER_LEVEL = "writer"

    const val CODE_DIR = "code"
    const val ISSUE_DIR = "Issue"
    const val PULL_DIR = "pull"
    const val INFO_FILE = "INFO.json"

    /** `code/{branch}/` 目录内的隐藏索引文件（记录文件树 + 拉取时间），不会作为代码展示。 */
    const val BRANCH_INDEX_FILE = ".ghindex.json"

    // ---------- 根 ----------
    fun loginDir(root: File): File = File(root, LOGIN_DIR)

    fun tokenFile(root: File): File = File(loginDir(root), TOKEN_FILE)

    fun tmpDir(root: File): File = File(root, TMP_DIR)

    // ---------- private/{Token_ID}/writer/{rope_name} ----------
    fun privateRepoDir(root: File, tokenId: String, repoName: String): File =
        File(File(File(File(tmpDir(root), PRIVATE_DIR), tokenId), WRITER_LEVEL), repoName)

    // ---------- rope/writer/{rope_name} ----------
    fun ropeRepoDir(root: File, repoName: String): File =
        File(File(File(tmpDir(root), ROPE_DIR), WRITER_LEVEL), repoName)

    // ---------- user/{Token_ID} ----------
    fun userDir(root: File, tokenId: String): File =
        File(File(tmpDir(root), USER_DIR), tokenId)

    fun userInfoFile(root: File, tokenId: String): File =
        File(userDir(root, tokenId), INFO_FILE)

    // ---------- 代码：code/{branch}/ ----------
    fun codeDir(repoDir: File): File = File(repoDir, CODE_DIR)

    fun branchDir(repoDir: File, branch: String): File =
        File(codeDir(repoDir), sanitizeSegment(branch))

    fun branchIndexFile(repoDir: File, branch: String): File =
        File(branchDir(repoDir, branch), BRANCH_INDEX_FILE)

    /** 分支内某个仓库相对路径对应的本地文件（代码真实落盘位置）。 */
    fun codeFile(repoDir: File, branch: String, repoRelativePath: String): File =
        File(branchDir(repoDir, branch), repoRelativePath.replace('\\', '/'))

    // ---------- Issue / pull ----------
    fun issueDir(repoDir: File): File = File(repoDir, ISSUE_DIR)

    fun issueFile(repoDir: File, number: Int): File =
        File(issueDir(repoDir), "$number.json")

    fun pullDir(repoDir: File): File = File(repoDir, PULL_DIR)

    fun pullFile(repoDir: File, number: Int): File =
        File(pullDir(repoDir), "$number.json")

    /**
     * 目录/文件名净化：Git 分支名可能含 `/`（如 `feature/x`），
     * 直接当目录名会意外多出层级，这里替换为 `_`，保证 `code/{branch}` 恒为单层。
     */
    fun sanitizeSegment(raw: String): String {
        val cleaned = raw.trim()
            .replace('/', '_')
            .replace('\\', '_')
            .replace("\u0000", "")
        return cleaned.ifEmpty { "_" }
    }

    /** 相对路径的规范化（去掉前导 `/`，统一分隔符）。 */
    fun normalizeRelative(path: String): String =
        path.replace('\\', '/').trimStart('/')

    /**
     * 规格对照用的完整相对路径清单（供单元测试与文档核对）。
     * 与上面的构造函数一一对应。
     */
    fun specRelativePaths(tokenId: String = "TOKEN_ID", repoName: String = "rope_name", branch: String = "分支名"): List<String> = listOf(
        "login/token.json",
        "tmp/private/$tokenId/$WRITER_LEVEL/$repoName/$CODE_DIR/$branch/$CODE_DIR",
        "tmp/private/$tokenId/$WRITER_LEVEL/$repoName/$ISSUE_DIR/#Issue号.json",
        "tmp/private/$tokenId/$WRITER_LEVEL/$repoName/$PULL_DIR/#Pr号.json",
        "tmp/$ROPE_DIR/$WRITER_LEVEL/$repoName/$CODE_DIR/$branch/$CODE_DIR",
        "tmp/$ROPE_DIR/$WRITER_LEVEL/$repoName/$ISSUE_DIR/#Issue号.json",
        "tmp/$ROPE_DIR/$WRITER_LEVEL/$repoName/$PULL_DIR/#Pr号.json",
        "tmp/$USER_DIR/$tokenId/$INFO_FILE",
    )
}
