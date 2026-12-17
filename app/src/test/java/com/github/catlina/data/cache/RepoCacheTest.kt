package com.github.catlina.data.cache

import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.PullRequest
import com.github.catlina.data.util.MutableClock
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * [RepoCache] 测试：private/rope 双区读写 + 代码真实落盘。
 */
class RepoCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var clock: MutableClock

    private val tokenId = "abc123def456"
    private val repoName = "catlina/github"

    @Before
    fun setUp() {
        root = tmp.newFolder("files")
        clock = MutableClock(50_000L)
    }

    private fun cache(token: String? = tokenId) =
        RepoCache(root = root, clock = clock, tokenIdProvider = { token })

    private fun rel(file: File): String = file.relativeTo(root).path.replace('\\', '/')

    private fun issue(number: Int, title: String = "t$number") =
        Issue(id = number.toLong(), number = number, title = title)

    private fun pull(number: Int, title: String = "p$number") =
        PullRequest(id = number.toLong(), number = number, title = title)

    // ==================================================================
    // 目录解析
    // ==================================================================

    @Test
    fun `private 与 rope 仓库目录解析正确`() {
        val repoCache = cache()
        assertEquals("tmp/private/$tokenId/writer/catlina_github", rel(repoCache.privateRepoDir(repoName)!!))
        assertEquals("tmp/rope/writer/catlina_github", rel(repoCache.ropeRepoDir(repoName)))
    }

    @Test
    fun `repo_name 含斜杠时压成单层目录`() {
        val repoCache = cache()
        val dir = repoCache.ropeRepoDir("owner/sub/repo")
        assertEquals("owner_sub_repo", dir.name)
        assertEquals(
            "tmp/rope/writer/owner_sub_repo",
            rel(dir),
        )
    }

    @Test
    fun `未登录时只写 rope 区`() {
        val repoCache = cache(token = null)
        assertNull(repoCache.privateRepoDir(repoName))
        assertTrue(repoCache.putIssue(repoName, issue(1, "匿名")))

        val ropeFile = CacheLayout.issueFile(CacheLayout.ropeRepoDir(root, "catlina_github"), 1)
        assertTrue("未登录也要能落盘到共享区", ropeFile.isFile)
        assertEquals("匿名", repoCache.getIssue(repoName, 1)?.payload?.title)

        // private 区不应出现该 Token 之外的目录
        assertFalse(File(CacheLayout.tmpDir(root), "private").exists() &&
            File(CacheLayout.tmpDir(root), "private").listFiles().orEmpty().isNotEmpty())
    }

    // ==================================================================
    // 写入双区 / 读取 private 优先
    // ==================================================================

    @Test
    fun `写入时 private 与 rope 两边都写`() {
        val repoCache = cache()
        assertTrue(repoCache.putIssue(repoName, issue(42, "双写")))

        val privateFile = CacheLayout.issueFile(
            CacheLayout.privateRepoDir(root, tokenId, "catlina_github"), 42,
        )
        val ropeFile = CacheLayout.issueFile(
            CacheLayout.ropeRepoDir(root, "catlina_github"), 42,
        )
        assertTrue("private 必须写", privateFile.isFile)
        assertTrue("rope 必须写", ropeFile.isFile)
        assertEquals("tmp/private/$tokenId/writer/catlina_github/Issue/42.json", rel(privateFile))
        assertEquals("tmp/rope/writer/catlina_github/Issue/42.json", rel(ropeFile))
    }

    @Test
    fun `读取优先 private_miss 时回退 rope`() {
        // 1) 先用 tokenA 写（两区都有）
        val cacheA = cache(token = "tokenA")
        cacheA.putIssue(repoName, issue(1, "来自 tokenA"))

        // 2) 换 tokenB：private 无该仓库缓存，应回退 rope
        val cacheB = cache(token = "tokenB")
        val viaRope = cacheB.getIssue(repoName, 1)
        assertNotNull("private 未命中应回退 rope", viaRope)
        assertEquals("来自 tokenA", viaRope!!.payload.title)

        // 3) tokenB 自己写一份：之后读到的应是它自己的 private 版本（优先）
        cacheB.putIssue(repoName, issue(1, "来自 tokenB"))
        val viaPrivate = cacheB.getIssue(repoName, 1)
        assertEquals("private 命中应优先于 rope", "来自 tokenB", viaPrivate!!.payload.title)

        // tokenA 读到的仍是自己的 private
        assertEquals("来自 tokenA", cacheA.getIssue(repoName, 1)!!.payload.title)
    }

    @Test
    fun `private 文件损坏时回退 rope`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(5, "正常数据"))

        val privateFile = repoCache.privateIssueFile(repoName, 5)!!
        privateFile.writeText("{ 坏掉的 json ")

        val entry = repoCache.getIssue(repoName, 5)
        assertNotNull("private 损坏应回退 rope", entry)
        assertEquals("正常数据", entry!!.payload.title)
    }

    @Test
    fun `两个区都未命中返回 null`() {
        val repoCache = cache()
        assertNull(repoCache.getIssue(repoName, 999))
        assertNull(repoCache.getPull(repoName, 999))
        assertNull(repoCache.getBranchIndex(repoName, "main"))
    }

    @Test
    fun `Pull 同样双写并 private 优先`() {
        val repoCache = cache()
        assertTrue(repoCache.putPull(repoName, pull(7, "PR7")))

        assertTrue(repoCache.privatePullFile(repoName, 7)!!.isFile)
        assertTrue(repoCache.ropePullFile(repoName, 7).isFile)
        assertEquals("PR7", repoCache.getPull(repoName, 7)?.payload?.title)

        val other = cache(token = "other")
        assertEquals("跨 Token 可从 rope 读到", "PR7", other.getPull(repoName, 7)?.payload?.title)
    }

    @Test
    fun `Issue 与 Pull 落盘路径符合规格`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(123))
        repoCache.putPull(repoName, pull(456))

        assertEquals(
            "tmp/private/$tokenId/writer/catlina_github/Issue/123.json",
            rel(repoCache.privateIssueFile(repoName, 123)!!),
        )
        assertEquals(
            "tmp/private/$tokenId/writer/catlina_github/pull/456.json",
            rel(repoCache.privatePullFile(repoName, 456)!!),
        )
        assertEquals(
            "tmp/rope/writer/catlina_github/Issue/123.json",
            rel(repoCache.ropeIssueFile(repoName, 123)),
        )
        assertEquals(
            "tmp/rope/writer/catlina_github/pull/456.json",
            rel(repoCache.ropePullFile(repoName, 456)),
        )
    }

    // ==================================================================
    // 代码真实落盘（核心）
    // ==================================================================

    @Test
    fun `saveCodeFile 后文件真实存在于 code 分支 下且内容正确`() {
        val repoCache = cache()
        val source = """
            package com.example
            
            fun main() {
                println("你好，世界")
            }
        """.trimIndent()

        assertTrue(repoCache.saveCodeText(repoName, "main", "app/src/main/java/A.kt", source))

        // 真实文件位置：code/main/app/src/main/java/A.kt
        val expected = File(
            root,
            "tmp/private/$tokenId/writer/catlina_github/code/main/app/src/main/java/A.kt",
        )
        assertTrue("代码文件必须真实落盘在 code/{branch}/ 下的相对路径", expected.isFile)
        assertEquals(source, expected.readText())
        assertEquals(
            "tmp/private/$tokenId/writer/catlina_github/code/main/app/src/main/java/A.kt",
            rel(expected),
        )

        // rope 区也有一份
        val ropeExpected = File(root, "tmp/rope/writer/catlina_github/code/main/app/src/main/java/A.kt")
        assertTrue("代码同样双写 rope 区", ropeExpected.isFile)

        // 读回内容一致
        assertEquals(source, repoCache.readCodeFile(repoName, "main", "app/src/main/java/A.kt"))
        assertTrue(repoCache.hasCodeFile(repoName, "main", "app/src/main/java/A.kt"))
    }

    @Test
    fun `code 分支目录下不额外套一层 code 目录`() {
        val repoCache = cache()
        repoCache.saveCodeText(repoName, "main", "README.md", "# hi")

        val branchDir = File(root, "tmp/rope/writer/catlina_github/code/main")
        assertTrue(branchDir.isDirectory)

        // 顶层文件直接就是 code/main/README.md
        assertTrue(File(branchDir, "README.md").isFile)
        // 不允许存在 code/main/code 这种多余一层
        assertFalse("不应出现 code/main/code 目录", File(branchDir, "code").isDirectory)

        // 若仓库里真有个叫 `code` 的文件，它就该是 code/main/code 这个文件本身
        repoCache.saveCodeText(repoName, "main", "code", "#!/bin/sh\necho hi\n")
        val literal = File(branchDir, "code")
        assertTrue("仓库里的 code 文件应直接落为 code/main/code", literal.isFile)
        assertFalse("且它不能是目录", literal.isDirectory)
        assertEquals("#!/bin/sh\necho hi\n", literal.readText())
    }

    @Test
    fun `分支名含斜杠时落盘仍为单层目录`() {
        val repoCache = cache()
        assertTrue(repoCache.saveCodeText(repoName, "feature/login", "a.txt", "内容"))
        val expected = File(root, "tmp/rope/writer/catlina_github/code/feature_login/a.txt")
        assertTrue(expected.isFile)
        assertEquals("内容", repoCache.readCodeFile(repoName, "feature/login", "a.txt"))
    }

    @Test
    fun `代码文件私钥区优先读取_miss 回退 rope`() {
        val cacheA = cache(token = "tokenA")
        cacheA.saveCodeText(repoName, "main", "f.txt", "A 版本")

        val cacheB = cache(token = "tokenB")
        assertEquals("private miss 应回退 rope", "A 版本", cacheB.readCodeFile(repoName, "main", "f.txt"))

        cacheB.saveCodeText(repoName, "main", "f.txt", "B 版本")
        assertEquals("private 命中优先", "B 版本", cacheB.readCodeFile(repoName, "main", "f.txt"))
        assertEquals("A 的 private 不受影响", "A 版本", cacheA.readCodeFile(repoName, "main", "f.txt"))
    }

    @Test
    fun `保存二进制内容返回 false 且不落盘`() {
        val repoCache = cache()
        val binary = ByteArray(64) { 0 }
        assertFalse("含 NUL 的二进制不应落盘", repoCache.saveCodeFile(repoName, "main", "logo.png", binary))
        assertNull(repoCache.readCodeFile(repoName, "main", "logo.png"))
    }

    @Test
    fun `超过 1MB 的文件不落盘`() {
        val repoCache = cache()
        val big = ByteArray((RepoCache.MAX_CODE_FILE_BYTES + 1).toInt()) { 'a'.code.toByte() }
        assertTrue(repoCache.isTooLarge(big))
        assertFalse(repoCache.saveCodeFile(repoName, "main", "big.txt", big))
        assertNull(repoCache.readCodeFile(repoName, "main", "big.txt"))

        // 恰好 1MB 以内可以落盘
        val ok = ByteArray(1024) { 'b'.code.toByte() }
        assertFalse(repoCache.isTooLarge(ok))
        assertTrue(repoCache.saveCodeFile(repoName, "main", "small.txt", ok))
    }

    @Test
    fun `文本与二进制判定工具`() {
        val repoCache = cache()
        assertFalse(repoCache.isProbablyBinary("hello 世界\n".toByteArray()))
        assertTrue(repoCache.isProbablyBinary(byteArrayOf(0x4B, 0x00, 0x01)))
        assertFalse(repoCache.isProbablyBinary(ByteArray(0)))
        assertFalse("纯 ASCII 控制字符外的文本不算二进制", repoCache.isProbablyBinary("a\tb\nc\r\n".toByteArray()))
        assertTrue(repoCache.isProbablyBinary(ByteArray(100) { 0x01 }))
    }

    @Test
    fun `跨目录嵌套代码路径正确落盘`() {
        val repoCache = cache()
        val paths = listOf(
            "app/build.gradle.kts" to "plugins {}",
            "app/src/main/AndroidManifest.xml" to "<manifest/>",
            "gradle/wrapper/gradle-wrapper.properties" to "distributionUrl=x",
        )
        paths.forEach { (p, content) -> assertTrue(repoCache.saveCodeText(repoName, "dev", p, content)) }

        paths.forEach { (p, content) ->
            val file = File(root, "tmp/rope/writer/catlina_github/code/dev/$p")
            assertTrue("$p 应落盘", file.isFile)
            assertEquals(content, file.readText())
            assertEquals(content, repoCache.readCodeFile(repoName, "dev", p))
        }
        assertEquals(3, repoCache.listCachedCodeFiles(repoName, "dev").size)
    }

    @Test
    fun `代码文件列表排除隐藏索引文件`() {
        val repoCache = cache()
        repoCache.saveCodeText(repoName, "main", "a.txt", "x")
        repoCache.saveCodeText(repoName, "main", "dir/b.txt", "y")
        repoCache.putBranchIndex(
            repoName, "main",
            com.github.catlina.data.model.GitTree(sha = "s", tree = emptyList()),
        )

        val files = repoCache.listCachedCodeFiles(repoName, "main")
        assertEquals(setOf("a.txt", "dir/b.txt"), files.toSet())
        assertFalse(".ghindex.json 不应出现在代码文件列表", files.any { it.contains(".ghindex.json") })
    }

    @Test
    fun `代码文件更新时间来自文件本身`() {
        val repoCache = cache()
        repoCache.saveCodeText(repoName, "main", "a.txt", "x")
        val ts = repoCache.codeFileUpdatedAtMs(repoName, "main", "a.txt")
        assertNotNull(ts)
        assertNull(repoCache.codeFileUpdatedAtMs(repoName, "main", "nope.txt"))
    }

    // ==================================================================
    // 清理
    // ==================================================================

    @Test
    fun `clearForToken 删除 private 与 user 但保留 rope`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1))
        repoCache.saveCodeText(repoName, "main", "a.txt", "x")

        // 模拟 user/{Token_ID}/INFO.json 存在
        val infoFile = CacheLayout.userInfoFile(root, tokenId)
        infoFile.parentFile!!.mkdirs()
        infoFile.writeText("{\"user\":{}}")
        assertTrue(infoFile.isFile)

        val ropeFile = repoCache.ropeIssueFile(repoName, 1)
        assertTrue(ropeFile.isFile)

        assertTrue(repoCache.clearForToken(tokenId))

        assertFalse(File(root, "tmp/private/$tokenId").exists())
        assertFalse(CacheLayout.userDir(root, tokenId).exists())
        assertTrue("rope 跨 Token 共享，不应被清掉", ropeFile.isFile)
        assertEquals("private 已清，读回退 rope 仍可读", "t1", repoCache.getIssue(repoName, 1)?.payload?.title)
    }

    @Test
    fun `clearForToken 不影响其它 Token`() {
        val a = cache(token = "tokenA")
        val b = cache(token = "tokenB")
        a.putIssue(repoName, issue(1, "A"))
        b.putIssue(repoName, issue(1, "B"))

        a.clearForToken("tokenA")

        assertEquals("B 的 private 不该被删", "B", b.getIssue(repoName, 1)?.payload?.title)
        assertEquals("A 清掉后回退 rope（rope 里最后写的是 B）", "B", a.getIssue(repoName, 1)?.payload?.title)
    }

    @Test
    fun `clearAll 清空 tmp 保留 login`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1))
        val tokenFile = CacheLayout.tokenFile(root)
        tokenFile.parentFile!!.mkdirs()
        tokenFile.writeText("{}")

        assertTrue(repoCache.clearAll())
        assertFalse(CacheLayout.tmpDir(root).exists())
        assertTrue("login/token.json 不属于 tmp，不应被清", tokenFile.isFile)
    }

    @Test
    fun `clearRepo 清掉两个区`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1))
        assertTrue(repoCache.clearRepo(repoName))
        assertFalse(File(root, "tmp/rope/writer/catlina_github").exists())
        assertFalse(File(root, "tmp/private/$tokenId/writer/catlina_github").exists())
    }

    // ==================================================================
    // 布局一致性交叉检查
    // ==================================================================

    @Test
    fun `RepoCache 生成的路径全部落在 CacheLayout 规格内`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1))
        repoCache.putPull(repoName, pull(2))
        repoCache.saveCodeText(repoName, "main", "x/y.txt", "z")
        repoCache.putBranchIndex(repoName, "main", com.github.catlina.data.model.GitTree())

        val expected = setOf(
            "tmp/private/$tokenId/writer/catlina_github/Issue/1.json",
            "tmp/rope/writer/catlina_github/Issue/1.json",
            "tmp/private/$tokenId/writer/catlina_github/pull/2.json",
            "tmp/rope/writer/catlina_github/pull/2.json",
            "tmp/private/$tokenId/writer/catlina_github/code/main/x/y.txt",
            "tmp/rope/writer/catlina_github/code/main/x/y.txt",
            "tmp/private/$tokenId/writer/catlina_github/code/main/.ghindex.json",
            "tmp/rope/writer/catlina_github/code/main/.ghindex.json",
        ).map { rel(File(root, it)) }.toSet()

        val actual = root.walkTopDown().filter { it.isFile }.map { rel(it) }.toSet()
        assertTrue("实际落盘文件应等于预期集合，缺少：${expected - actual}", actual.containsAll(expected))
        assertEquals("不应有超出规格的落盘文件，多出：${actual - expected}", expected, actual)
    }

    @Test
    fun `issue 与 pull 编号独立不冲突`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "issue-1"))
        repoCache.putPull(repoName, pull(1, "pull-1"))
        assertEquals("issue-1", repoCache.getIssue(repoName, 1)?.payload?.title)
        assertEquals("pull-1", repoCache.getPull(repoName, 1)?.payload?.title)
        assertNotEquals(
            repoCache.privateIssueFile(repoName, 1)!!.absolutePath,
            repoCache.privatePullFile(repoName, 1)!!.absolutePath,
        )
    }
}
