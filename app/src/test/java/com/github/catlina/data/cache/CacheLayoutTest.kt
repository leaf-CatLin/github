package com.github.catlina.data.cache

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 目录规格严格对照测试 —— 缓存目录规格的唯一基准是 [CacheLayout]，
 * 本测试用字符串断言把「规格」钉死，任何改动导致路径变形都会失败。
 *
 * 规格原文：
 * ```
 * ├─login
 * │      token.json
 * └─tmp
 *     ├─private
 *     │  └─Token_ID
 *     │      └─writer
 *     │          └─rope_name
 *     │              ├─code/{分支名}/    ← 该分支真实的仓库代码内容
 *     │              ├─Issue/#Issue号.json
 *     │              └─pull/#Pr号.json
 *     ├─rope
 *     │  └─writer
 *     │      └─rope_name
 *     │          ├─code/{分支名}/
 *     │          ├─Issue/#Issue号.json
 *     │          └─pull/#Pr号.json
 *     └─user
 *         └─Token_ID
 *                 INFO.json
 * ```
 */
class CacheLayoutTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File

    private val tokenId = "a1b2c3d4e5f6"

    /**
     * 注意：`CacheLayout` 是**原始构造器**，不做 `owner/name` 折叠
     * （折叠成 `owner_name` 是 [RepoCache.repoDirName] 的职责），
     * 所以这里用单层 repo_name 断言层级，避免把两层路径混进层级断言。
     */
    private val repoName = "rope_name"

    @Before
    fun setUp() {
        root = tmp.newFolder("files")
    }

    /** 相对 root 的路径，统一成正斜杠（Windows 上是 `\`）。 */
    private fun rel(file: File): String = file.relativeTo(root).path.replace('\\', '/')

    private fun absOf(relative: String): File = File(root, relative)

    // ==================================================================
    // login
    // ==================================================================

    @Test
    fun `login 目录与 token 文件路径与规格一致`() {
        assertEquals("login", rel(CacheLayout.loginDir(root)))
        assertEquals("login/token.json", rel(CacheLayout.tokenFile(root)))
        // 绝对路径也要落对
        assertEquals(absOf("login/token.json").absolutePath, CacheLayout.tokenFile(root).absolutePath)
    }

    @Test
    fun `tmp 根目录与规格一致`() {
        assertEquals("tmp", rel(CacheLayout.tmpDir(root)))
    }

    // ==================================================================
    // private/{Token_ID}/writer/{rope_name}
    // ==================================================================

    @Test
    fun `private 仓库目录严格为 tmp private Token_ID writer rope_name`() {
        val dir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        assertEquals("tmp/private/$tokenId/writer/$repoName", rel(dir))
    }

    @Test
    fun `private 缓存按 Token_ID 隔离`() {
        val a = CacheLayout.privateRepoDir(root, "tokenA", repoName)
        val b = CacheLayout.privateRepoDir(root, "tokenB", repoName)
        assertNotEquals(a.absolutePath, b.absolutePath)
        assertTrue(rel(a).startsWith("tmp/private/tokenA/"))
        assertTrue(rel(b).startsWith("tmp/private/tokenB/"))
    }

    @Test
    fun `reader 固定层级名 writer 与规格字面量一致`() {
        val dir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        // 层级顺序：tmp / private / {Token_ID} / writer / {rope_name}
        assertEquals(repoName, dir.name)
        assertEquals("writer", dir.parentFile?.name)
        assertEquals("writer", CacheLayout.WRITER_LEVEL)
        assertEquals(tokenId, dir.parentFile?.parentFile?.name)
        assertEquals("private", dir.parentFile?.parentFile?.parentFile?.name)
        assertEquals("tmp", dir.parentFile?.parentFile?.parentFile?.parentFile?.name)
    }

    // ==================================================================
    // code/{branch}/  —— 目录本身即代码内容
    // ==================================================================

    @Test
    fun `code 目录与分支目录与规格一致`() {
        val privateDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        assertEquals("tmp/private/$tokenId/writer/$repoName/code", rel(CacheLayout.codeDir(privateDir)))
        assertEquals("tmp/private/$tokenId/writer/$repoName/code/main", rel(CacheLayout.branchDir(privateDir, "main")))
    }

    /**
     * 用户特别澄清：`code/{分支名}/` 后面的 `code` 代表**仓库代码内容本身**，
     * 不是文件名也不是文件夹。所以真实文件要按仓库相对路径直接铺在 branchDir 下，
     * 不能再套一层名为 `code` 的目录/文件。
     */
    @Test
    fun `分支目录本身即代码内容_不再多套一层 code`() {
        val repoDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        val branchDir = CacheLayout.branchDir(repoDir, "main")

        // 仓库文件 `app/build.gradle.kts` -> code/main/app/build.gradle.kts
        val real = CacheLayout.codeFile(repoDir, "main", "app/build.gradle.kts")
        assertEquals("tmp/private/$tokenId/writer/$repoName/code/main/app/build.gradle.kts", rel(real))
        assertEquals(branchDir.absolutePath, real.parentFile!!.parentFile!!.absolutePath)

        // 仓库里真有个叫 `code` 的文件时，它就该是 branchDir 下的一个文件，而不是额外一层目录
        val literalCodeFile = CacheLayout.codeFile(repoDir, "main", "code")
        assertEquals(branchDir.absolutePath, literalCodeFile.parentFile!!.absolutePath)
        assertEquals("code", literalCodeFile.name)

        // 顶层相对文件直接落在 branchDir 下
        assertEquals(
            File(branchDir, "README.md").absolutePath,
            CacheLayout.codeFile(repoDir, "main", "README.md").absolutePath,
        )
    }

    @Test
    fun `分支索引为 code 分支下的隐藏文件`() {
        val repoDir = CacheLayout.ropeRepoDir(root, repoName)
        val index = CacheLayout.branchIndexFile(repoDir, "dev")
        assertEquals("tmp/rope/writer/$repoName/code/dev/.ghindex.json", rel(index))
        assertEquals(".ghindex.json", CacheLayout.BRANCH_INDEX_FILE)
        assertTrue(index.name.startsWith("."))
    }

    @Test
    fun `分支名含斜杠时被净化_保证 code branch 恒为单层`() {
        val repoDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        val branchDir = CacheLayout.branchDir(repoDir, "feature/login-page")
        // 不能变成 code/feature/login-page（多一层）
        assertEquals("feature_login-page", branchDir.name)
        assertEquals(CacheLayout.codeDir(repoDir).absolutePath, branchDir.parentFile!!.absolutePath)
        assertEquals("tmp/private/$tokenId/writer/$repoName/code/feature_login-page", rel(branchDir))
    }

    // ==================================================================
    // Issue / pull
    // ==================================================================

    @Test
    fun `Issue 目录与文件名与规格一致_井号只是编号标记`() {
        val repoDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        assertEquals("tmp/private/$tokenId/writer/$repoName/Issue", rel(CacheLayout.issueDir(repoDir)))
        val f = CacheLayout.issueFile(repoDir, 123)
        assertEquals("tmp/private/$tokenId/writer/$repoName/Issue/123.json", rel(f))
        assertEquals("123.json", f.name)
        assertFalse("规格里的 # 只是编号标记，不能进文件名", f.name.contains("#"))
        assertEquals("Issue", CacheLayout.ISSUE_DIR)
    }

    @Test
    fun `pull 目录与文件名与规格一致`() {
        val repoDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        assertEquals("tmp/private/$tokenId/writer/$repoName/pull", rel(CacheLayout.pullDir(repoDir)))
        val f = CacheLayout.pullFile(repoDir, 7)
        assertEquals("tmp/private/$tokenId/writer/$repoName/pull/7.json", rel(f))
        assertEquals("7.json", f.name)
        assertEquals("pull", CacheLayout.PULL_DIR)
    }

    // ==================================================================
    // rope（跨 Token 共享）
    // ==================================================================

    @Test
    fun `rope 仓库目录严格为 tmp rope writer rope_name 且不含 Token_ID`() {
        val dir = CacheLayout.ropeRepoDir(root, repoName)
        assertEquals("tmp/rope/writer/$repoName", rel(dir))
        assertFalse("rope 为跨 Token 共享区，路径里不应出现 Token_ID", rel(dir).contains(tokenId))
    }

    @Test
    fun `rope 下 Issue pull code 路径与规格一致`() {
        val ropeDir = CacheLayout.ropeRepoDir(root, repoName)
        assertEquals("tmp/rope/writer/$repoName/Issue/42.json", rel(CacheLayout.issueFile(ropeDir, 42)))
        assertEquals("tmp/rope/writer/$repoName/pull/42.json", rel(CacheLayout.pullFile(ropeDir, 42)))
        assertEquals("tmp/rope/writer/$repoName/code/分支名/code", rel(CacheLayout.codeFile(ropeDir, "分支名", "code")))
    }

    // ==================================================================
    // user/{Token_ID}/INFO.json
    // ==================================================================

    @Test
    fun `user 目录与 INFO 文件路径与规格一致`() {
        assertEquals("tmp/user/$tokenId", rel(CacheLayout.userDir(root, tokenId)))
        assertEquals("tmp/user/$tokenId/INFO.json", rel(CacheLayout.userInfoFile(root, tokenId)))
        assertEquals("INFO.json", CacheLayout.INFO_FILE)
    }

    // ==================================================================
    // specRelativePaths 与构造函数一一对应
    // ==================================================================

    @Test
    fun `specRelativePaths 清单与规格字面量完全一致`() {
        assertEquals(
            listOf(
                "login/token.json",
                "tmp/private/Token_ID/writer/rope_name/code/分支名/code",
                "tmp/private/Token_ID/writer/rope_name/Issue/#Issue号.json",
                "tmp/private/Token_ID/writer/rope_name/pull/#Pr号.json",
                "tmp/rope/writer/rope_name/code/分支名/code",
                "tmp/rope/writer/rope_name/Issue/#Issue号.json",
                "tmp/rope/writer/rope_name/pull/#Pr号.json",
                "tmp/user/Token_ID/INFO.json",
            ),
            CacheLayout.specRelativePaths("Token_ID", "rope_name", "分支名"),
        )
    }

    @Test
    fun `specRelativePaths 每一项都能由构造函数生成`() {
        val spec = CacheLayout.specRelativePaths(tokenId, repoName, "main")
        assertEquals(8, spec.size)

        val privateDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        val ropeDir = CacheLayout.ropeRepoDir(root, repoName)

        assertEquals(spec[0], rel(CacheLayout.tokenFile(root)))
        // 规格里 code/{branch}/ 后面的 code 代表「代码内容」：落到 branchDir 下的相对路径就是它
        assertEquals(spec[1], "${rel(CacheLayout.branchDir(privateDir, "main"))}/code")
        assertEquals(spec[2].replace("#Issue号", "123"), rel(CacheLayout.issueFile(privateDir, 123)))
        assertEquals(spec[3].replace("#Pr号", "7"), rel(CacheLayout.pullFile(privateDir, 7)))
        assertEquals(spec[4], "${rel(CacheLayout.branchDir(ropeDir, "main"))}/code")
        assertEquals(spec[5].replace("#Issue号", "123"), rel(CacheLayout.issueFile(ropeDir, 123)))
        assertEquals(spec[6].replace("#Pr号", "7"), rel(CacheLayout.pullFile(ropeDir, 7)))
        assertEquals(spec[7], rel(CacheLayout.userInfoFile(root, tokenId)))
    }

    @Test
    fun `规格要求的中间目录名逐字一致`() {
        assertEquals("login", CacheLayout.LOGIN_DIR)
        assertEquals("token.json", CacheLayout.TOKEN_FILE)
        assertEquals("tmp", CacheLayout.TMP_DIR)
        assertEquals("private", CacheLayout.PRIVATE_DIR)
        assertEquals("rope", CacheLayout.ROPE_DIR)
        assertEquals("user", CacheLayout.USER_DIR)
        assertEquals("writer", CacheLayout.WRITER_LEVEL)
        assertEquals("code", CacheLayout.CODE_DIR)
        assertEquals("Issue", CacheLayout.ISSUE_DIR)
        assertEquals("pull", CacheLayout.PULL_DIR)
        assertEquals("INFO.json", CacheLayout.INFO_FILE)
    }

    // ==================================================================
    // 工具函数
    // ==================================================================

    @Test
    fun `sanitizeSegment 处理空值与分隔符`() {
        assertEquals("feature_x", CacheLayout.sanitizeSegment("feature/x"))
        assertEquals("a_b", CacheLayout.sanitizeSegment("a\\b"))
        assertEquals("_", CacheLayout.sanitizeSegment(""))
        assertEquals("_", CacheLayout.sanitizeSegment("   "))
        assertEquals("main", CacheLayout.sanitizeSegment("  main "))
    }

    @Test
    fun `normalizeRelative 去掉前导斜杠并统一分隔符`() {
        assertEquals("a/b/c", CacheLayout.normalizeRelative("a/b/c"))
        assertEquals("a/b/c", CacheLayout.normalizeRelative("/a/b/c"))
        assertEquals("a/b/c", CacheLayout.normalizeRelative("\\a\\b\\c"))
        assertEquals("a/b/c", CacheLayout.normalizeRelative("/a\\b/c"))
    }

    @Test
    fun `private 与 rope 是互相独立的两个区域`() {
        val privateDir = CacheLayout.privateRepoDir(root, tokenId, repoName)
        val ropeDir = CacheLayout.ropeRepoDir(root, repoName)
        assertNotEquals(privateDir.absolutePath, ropeDir.absolutePath)
        // 同一个相对路径在两区得到不同文件
        assertNotEquals(
            CacheLayout.issueFile(privateDir, 1).absolutePath,
            CacheLayout.issueFile(ropeDir, 1).absolutePath,
        )
    }
}
