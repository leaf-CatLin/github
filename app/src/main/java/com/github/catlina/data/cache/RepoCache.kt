package com.github.catlina.data.cache

import com.github.catlina.data.model.GitTree
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.PullRequest
import com.github.catlina.data.util.Clock
import com.github.catlina.data.util.SystemClock
import java.io.File
import kotlinx.serialization.KSerializer

/**
 * 仓库数据的缓存门面（Issue / Pull / 分支索引 / 代码文件）。
 *
 * ## 双区策略：private + rope
 *
 * 目录规格里每个仓库有两份缓存：
 * - `tmp/private/{Token_ID}/writer/{repo_name}/...` —— **当前 Token 私有**，按 Token_ID 隔离；
 * - `tmp/rope/writer/{repo_name}/...`            —— **跨 Token 共享**（不区分 Token）。
 *
 * 读写规则（务必遵守，实现见 [writeBoth] / [readPrivateFirst]）：
 * - **写**：private 与 rope **两边都写**。private 保证「用哪个 Token 就看到哪个 Token 能访问到的数据」，
 *   rope 保证换号/新号首次打开时能秒出内容。
 * - **读**：**优先 private**，private 未命中（或文件损坏）再回退 rope。
 *   即 `read = private ?: rope`。
 *
 * 因为 rope 是跨 Token 的，所以 rope 里可能存在「当前 Token 无权访问」的仓库数据；
 * 调用方在按权限过滤时以 private 命中为准，rope 命中仅作为展示兜底。
 *
 * ## TTL 语义
 * 读取**不因超过 60s 而失效**：只要文件在就返回（数据永久有效）；
 * 刷新由 [CacheScheduler] 每 60s 触发，刷新成功才替换，刷新失败保留旧值。
 * 返回的 [CacheEntry.fetchedAtMs] 供 UI 显示「数据更新时间」。
 *
 * 本类不做任何网络请求，只接收已经解析好的 model 对象（保持缓存层纯粹）。
 * 所有方法都不抛异常：失败返回 false / null。
 */
class RepoCache(
    /** 缓存根目录：Android 上是 `context.filesDir`，单测里是临时目录。 */
    val root: File,
    private val clock: Clock = SystemClock,
    /** 供多 Token 场景读取当前 Token_ID；为 null 时视为未登录（只走 rope 区）。 */
    private val tokenIdProvider: () -> String? = { null },
) {

    /** 当前 Token_ID；未登录为 null。 */
    val currentTokenId: String?
        get() = tokenIdProvider()

    // ======================================================================
    // 目录解析
    // ======================================================================

    /** `repo_name` 的目录名：`owner/name` -> `owner_name`，避免多一层目录（规格里 repo_name 是单层）。 */
    fun repoDirName(repoName: String): String {
        val normalized = repoName.replace('\\', '/').trim().trim('/')
        return normalized.replace('/', '_').ifEmpty { "_" }
    }

    /** `tmp/private/{Token_ID}/writer/{repo_name}`；未登录或 tokenId 为空时返回 null。 */
    fun privateRepoDir(repoName: String, tokenId: String? = currentTokenId): File? {
        val id = tokenId?.takeIf { it.isNotBlank() } ?: return null
        return CacheLayout.privateRepoDir(root, id, repoDirName(repoName))
    }

    /** `tmp/rope/writer/{repo_name}`（跨 Token 共享）。 */
    fun ropeRepoDir(repoName: String): File =
        CacheLayout.ropeRepoDir(root, repoDirName(repoName))

    /** 该仓库可用的仓库根目录列表，顺序 = 读优先级（private 先，rope 后）。 */
    fun readOrder(repoName: String): List<File> =
        listOfNotNull(privateRepoDir(repoName), ropeRepoDir(repoName)).distinctBy { it.absolutePath }

    /** 该仓库要写入的仓库根目录列表（private + rope 都写）。 */
    fun writeTargets(repoName: String): List<File> =
        readOrder(repoName)

    // ======================================================================
    // Issue
    // ======================================================================

    /** `tmp/private/{id}/writer/{repo}/Issue/{number}.json`。 */
    fun privateIssueFile(repoName: String, number: Int): File? =
        privateRepoDir(repoName)?.let { CacheLayout.issueFile(it, number) }

    /** `tmp/rope/writer/{repo}/Issue/{number}.json`。 */
    fun ropeIssueFile(repoName: String, number: Int): File =
        CacheLayout.issueFile(ropeRepoDir(repoName), number)

    /**
     * 写 Issue：private + rope 两边都写，信封为 [CacheEntry]（记录拉取时间）。
     * [fetchedAtMs] 默认取注入的 [clock]，刷新场景应传本次拉取时刻。
     */
    fun putIssue(repoName: String, issue: Issue, fetchedAtMs: Long = clock.nowMs()): Boolean =
        writeBoth(
            repoName,
            { CacheLayout.issueFile(it, issue.number) },
            CacheEntry.serializer(Issue.serializer()),
            CacheEntry(fetchedAtMs, issue),
        )

    /** 读 Issue：private 优先，miss 回退 rope；命中即返回（不因超 60s 失效）。 */
    fun getIssue(repoName: String, number: Int): CacheEntry<Issue>? =
        readPrivateFirst(
            repoName,
            { CacheLayout.issueFile(it, number) },
            CacheEntry.serializer(Issue.serializer()),
        )

    // ======================================================================
    // Pull Request
    // ======================================================================

    fun privatePullFile(repoName: String, number: Int): File? =
        privateRepoDir(repoName)?.let { CacheLayout.pullFile(it, number) }

    fun ropePullFile(repoName: String, number: Int): File =
        CacheLayout.pullFile(ropeRepoDir(repoName), number)

    /** 写 Pull：private + rope 两边都写，信封为 [CacheEntry]。 */
    fun putPull(repoName: String, pull: PullRequest, fetchedAtMs: Long = clock.nowMs()): Boolean =
        writeBoth(
            repoName,
            { CacheLayout.pullFile(it, pull.number) },
            CacheEntry.serializer(PullRequest.serializer()),
            CacheEntry(fetchedAtMs, pull),
        )

    /** 读 Pull：private 优先，miss 回退 rope。 */
    fun getPull(repoName: String, number: Int): CacheEntry<PullRequest>? =
        readPrivateFirst(
            repoName,
            { CacheLayout.pullFile(it, number) },
            CacheEntry.serializer(PullRequest.serializer()),
        )

    // ======================================================================
    // 分支索引（文件清单）
    // ======================================================================

    fun privateBranchIndexFile(repoName: String, branch: String): File? =
        privateRepoDir(repoName)?.let { CacheLayout.branchIndexFile(it, branch) }

    fun ropeBranchIndexFile(repoName: String, branch: String): File =
        CacheLayout.branchIndexFile(ropeRepoDir(repoName), branch)

    /**
     * 写分支索引：`code/{branch}/.ghindex.json`，内容是 [GitTree] + fetchedAtMs。
     * 隐藏文件，不会被当作「代码内容」展示。
     */
    fun putBranchIndex(repoName: String, branch: String, tree: GitTree, fetchedAtMs: Long = clock.nowMs()): Boolean =
        writeBoth(
            repoName,
            { CacheLayout.branchIndexFile(it, branch) },
            CacheEntry.serializer(GitTree.serializer()),
            CacheEntry(fetchedAtMs, tree),
        )

    /** 读分支索引：private 优先，miss 回退 rope。 */
    fun getBranchIndex(repoName: String, branch: String): CacheEntry<GitTree>? =
        readPrivateFirst(
            repoName,
            { CacheLayout.branchIndexFile(it, branch) },
            CacheEntry.serializer(GitTree.serializer()),
        )

    // ======================================================================
    // 代码文件
    // ======================================================================

    /**
     * 代码文件落盘：`code/{branch}/` 下**直接铺设真实仓库文件**（按仓库相对路径）。
     *
     * 用户明确澄清：`code/{branch}/code` 里**后面的 `code` 代表仓库代码内容本身**，
     * 不是文件名也不是子目录。所以 `src/main/A.kt` 落成
     * `.../code/{branch}/src/main/A.kt`，**不会**再套一层 `code` 目录。
     *
     * 只会写进当前可用的目录（private 有 Token 时两边都写；未登录只写 rope）。
     * 超过 [MAX_CODE_FILE_BYTES] 或疑似二进制的文件不落盘，返回 false。
     */
    fun saveCodeFile(repoName: String, branch: String, repoRelativePath: String, bytes: ByteArray): Boolean {
        if (isTooLarge(bytes)) return false
        if (isProbablyBinary(bytes)) return false
        val relative = CacheLayout.normalizeRelative(repoRelativePath)
        if (relative.isEmpty()) return false
        var ok = false
        for (repoDir in writeTargets(repoName)) {
            val file = CacheLayout.codeFile(repoDir, branch, relative)
            if (JsonStore.writeBytesAtomic(file, bytes)) ok = true
        }
        return ok
    }

    /** 文本版 [saveCodeFile]（按 UTF-8 落盘）。 */
    fun saveCodeText(repoName: String, branch: String, repoRelativePath: String, text: String): Boolean =
        saveCodeFile(repoName, branch, repoRelativePath, text.toByteArray(Charsets.UTF_8))

    /** 读代码文件：private 优先，miss 回退 rope；返回文本（二进制文件请用 [readCodeBytes]）。 */
    fun readCodeFile(repoName: String, branch: String, repoRelativePath: String): String? {
        val bytes = readCodeBytes(repoName, branch, repoRelativePath) ?: return null
        return try {
            String(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    fun readCodeBytes(repoName: String, branch: String, repoRelativePath: String): ByteArray? {
        val relative = CacheLayout.normalizeRelative(repoRelativePath)
        if (relative.isEmpty()) return null
        for (repoDir in readOrder(repoName)) {
            val file = CacheLayout.codeFile(repoDir, branch, relative)
            val bytes = JsonStore.readBytesOrNull(file)
            if (bytes != null) return bytes
        }
        return null
    }

    /** 代码文件是否已缓存（任一区命中即可）。 */
    fun hasCodeFile(repoName: String, branch: String, repoRelativePath: String): Boolean =
        readCodeBytes(repoName, branch, repoRelativePath) != null

    /** 某分支已落盘的代码文件相对路径清单（不含 `.ghindex.json`）。private 优先，缺失的部分由 rope 补齐。 */
    fun listCachedCodeFiles(repoName: String, branch: String): List<String> {
        val seen = LinkedHashSet<String>()
        for (repoDir in readOrder(repoName)) {
            val dir = CacheLayout.branchDir(repoDir, branch)
            if (!dir.isDirectory) continue
            dir.walkTopDown()
                .filter { it.isFile && it.name != CacheLayout.BRANCH_INDEX_FILE }
                .forEach { file ->
                    seen.add(file.relativeTo(dir).path.replace('\\', '/'))
                }
        }
        return seen.toList()
    }

    /** 代码文件的最后修改时间（毫秒），用于 UI 显示「更新时间」。 */
    fun codeFileUpdatedAtMs(repoName: String, branch: String, repoRelativePath: String): Long? {
        val relative = CacheLayout.normalizeRelative(repoRelativePath)
        if (relative.isEmpty()) return null
        for (repoDir in readOrder(repoName)) {
            val file = CacheLayout.codeFile(repoDir, branch, relative)
            if (file.isFile) return file.lastModified()
        }
        return null
    }

    // ======================================================================
    // 清理
    // ======================================================================

    /** 删除某 Token 的 private/{Token_ID} 与 user/{Token_ID}（rope 跨 Token 共享，不动）。 */
    fun clearForToken(tokenId: String): Boolean {
        val privateDir = File(File(CacheLayout.tmpDir(root), CacheLayout.PRIVATE_DIR), tokenId)
        val userDir = CacheLayout.userDir(root, tokenId)
        return deleteRecursively(privateDir) && deleteRecursively(userDir)
    }

    /** 删除某仓库的缓存（private + rope，两个区都清）。 */
    fun clearRepo(repoName: String): Boolean =
        writeTargets(repoName).fold(true) { acc, dir -> deleteRecursively(dir) && acc }

    /** 清空整个 tmp/（保留 login/token.json）。 */
    fun clearAll(): Boolean = deleteRecursively(CacheLayout.tmpDir(root))

    private fun deleteRecursively(file: File): Boolean = try {
        if (!file.exists()) true else file.deleteRecursively()
    } catch (e: Exception) {
        false
    }

    // ======================================================================
    // 通用读写（private -> rope）
    // ======================================================================

    /** 两边都写；未登录时只写 rope。返回「至少成功写了一个区」。 */
    private fun <T> writeBoth(
        repoName: String,
        fileOf: (File) -> File,
        serializer: KSerializer<T>,
        value: T,
    ): Boolean {
        var ok = false
        for (repoDir in writeTargets(repoName)) {
            if (JsonStore.write(fileOf(repoDir), serializer, value)) ok = true
        }
        return ok
    }

    /** private 优先，miss 回退 rope（读失败/损坏也视为 miss）。 */
    private fun <R> readPrivateFirst(
        repoName: String,
        fileOf: (File) -> File,
        serializer: KSerializer<R>,
    ): R? {
        for (repoDir in readOrder(repoName)) {
            val entry = JsonStore.read(fileOf(repoDir), serializer)
            if (entry != null) return entry
        }
        return null
    }

    // ======================================================================
    // 落盘阈值 / 二进制判定
    // ======================================================================

    /** 单个代码文件超过 1MB 不落盘（规格要求）。 */
    fun isTooLarge(bytes: ByteArray): Boolean = bytes.size.toLong() > MAX_CODE_FILE_BYTES

    fun isTooLarge(file: File): Boolean = try {
        file.isFile && file.length() > MAX_CODE_FILE_BYTES
    } catch (e: Exception) {
        true
    }

    /**
     * 粗略二进制判定：前 8KB 含 NUL 字节，或不可解码为 UTF-8 的字节超过 30%。
     * 缓存层只需「明显不是文本就别落盘」，不需要精确 MIME 嗅探。
     */
    fun isProbablyBinary(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val sample = if (bytes.size > BINARY_SAMPLE_BYTES) bytes.copyOf(BINARY_SAMPLE_BYTES) else bytes
        if (sample.any { it == 0.toByte() }) return true
        var bad = 0
        for (b in sample) {
            val v = b.toInt() and 0xFF
            // 允许 ASCII / 制表 / 换行 / 回车 / UTF-8 多字节高位
            if (v < 0x09 || (v in 0x0E..0x1F) || v == 0x7F) bad++
        }
        return bad > sample.size * BINARY_BAD_RATIO
    }

    companion object {
        /** 1MB。 */
        const val MAX_CODE_FILE_BYTES: Long = 1024L * 1024L

        private const val BINARY_SAMPLE_BYTES = 8 * 1024
        private const val BINARY_BAD_RATIO = 0.30
    }
}
