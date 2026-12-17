package com.github.catlina.data.cache

import com.github.catlina.data.model.GitTree
import com.github.catlina.data.model.GitTreeEntry
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.PullRequest
import com.github.catlina.data.util.MutableClock
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * TTL 语义测试。
 *
 * 用户原话：「每 60s 重新拉取一次，**在下一次拉取之前永久有效**」
 * 所以这里重点断言的是「**不失效**」而不是「过期」：
 * 1. 60s 内命中缓存（不发第二次「网络」请求）；
 * 2. 即使超过 60s、甚至超过很多，缓存依然返回旧值（读取侧永不失效）；
 * 3. 调度器每 60s 触发一次刷新（用 MutableClock + 测试调度器驱动，不真等 60 秒）；
 * 4. 刷新失败 -> 旧值保留，且不影响下一轮；
 * 5. 刷新成功 -> 新值替换；
 * 6. isStale 只用于 UI 展示更新时间，不影响 get() 返回。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CacheTtlTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var clock: MutableClock

    private val tokenId = "token0000001"
    private val repoName = "catlina/github"

    /** 每 tick 60s 的虚拟时间推进常量，与 [CacheEntry.DEFAULT_TTL_MS] 一致。 */
    private val period = CacheEntry.DEFAULT_TTL_MS

    @Before
    fun setUp() {
        root = tmp.newFolder("files")
        clock = MutableClock(1_000_000L)
    }

    private fun cache(token: String? = tokenId) =
        RepoCache(root = root, clock = clock, tokenIdProvider = { token })

    private fun issue(number: Int, title: String) = Issue(id = number.toLong(), number = number, title = title)

    private fun pull(number: Int, title: String) = PullRequest(id = number.toLong(), number = number, title = title)

    /**
     * 构造一个「注入的 delayFn 同时推进 MutableClock」的调度器。
     *
     * 关键细节：必须是 **先 delay、再推进时钟**（而不是先推进再 delay）。
     * 因为 `delayFn` 返回后循环会立刻进入 `refreshNow()`，若在 delay 之前就推进时钟，
     * 那么「刷新动作里读到的 clock」就等于下一个周期的时刻，断言时间戳会整体错一个周期。
     * 先 delay 后推进，语义也更贴近真实：时间是在「等待过程中」流逝的。
     */
    private fun scheduler(
        interval: Long = CacheEntry.DEFAULT_TTL_MS,
        onError: (Throwable) -> Unit = {},
    ) = CacheScheduler(
        clock = clock,
        intervalMs = interval,
        delayFn = { ms ->
            delay(ms)
            clock.advanceBy(ms)
        },
        onError = onError,
    )

    /**
     * 推进一个刷新周期。
     *
     * 注意：`advanceTimeBy` **不会**执行「正好落在新当前时间」的任务（文档明确如此），
     * 所以必须再 `runCurrent()` 把边界的那个任务跑掉。
     */
    private fun TestScope.tickPeriod(periodMs: Long = period) {
        advanceTimeBy(periodMs)
        runCurrent()
    }

    // ==================================================================
    // 1) 命中：60s 内不重复拉取
    // ==================================================================

    @Test
    fun `60s 内命中缓存不发第二次请求`() {
        val repoCache = cache()
        val networkCalls = AtomicInteger(0)

        // 模拟「拉取 + 落盘」的完整流程
        fun fetchAndStore(number: Int): Issue? {
            networkCalls.incrementAndGet()
            repoCache.putIssue(repoName, issue(number, "第一次拉取"))
            return repoCache.getIssue(repoName, number)?.payload
        }

        val first = fetchAndStore(1)
        assertEquals(1, networkCalls.get())
        assertEquals("第一次拉取", first?.title)

        // 60s 内（含 59.999s）都应命中缓存，不再拉取
        clock.advanceBy(59_999)
        val cached = repoCache.getIssue(repoName, 1)
        assertNotNull(cached)
        assertEquals("第一次拉取", cached!!.payload.title)
        assertEquals("不应产生第二次网络请求", 1, networkCalls.get())
        assertFalse("60s 内不该标记为 stale", cached.isStale(clock.nowMs()))
    }

    // ==================================================================
    // 2) 读取侧永不失效（核心语义）
    // ==================================================================

    @Test
    fun `超过 60s 缓存依然返回旧值_读取侧永不失效`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "旧数据"))

        // 拨到很久以后：1 分钟 / 10 分钟 / 1 天 / 30 天
        for (advance in listOf(60_000L, 10 * 60_000L, 24L * 60 * 60 * 1000, 30L * 24 * 60 * 60 * 1000)) {
            clock.advanceBy(advance)
            val entry = repoCache.getIssue(repoName, 1)
            assertNotNull("超过 60s 后缓存必须仍然可读（在下一次拉取前永久有效）", entry)
            assertEquals("旧数据", entry!!.payload.title)
            assertTrue("确实已经过了刷新时间", entry.isStale(clock.nowMs()))
        }
    }

    @Test
    fun `isStale 仅用于展示更新时间_不影响数据可用性`() {
        val repoCache = cache()
        val fetchedAt = clock.nowMs()
        repoCache.putIssue(repoName, issue(1, "数据"))

        val at59 = fetchedAt + 59_999
        val at60 = fetchedAt + 60_000
        val at61 = fetchedAt + 61_000

        val entry59 = repoCache.getIssue(repoName, 1)!!
        assertFalse(entry59.isStale(at59))
        assertTrue(entry59.isFresh(at59))
        assertEquals(59_999, entry59.ageMs(at59))

        assertTrue("满 60s 应视为该刷新了", entry59.isStale(at60))
        assertTrue(entry59.isStale(at61))
        assertFalse(entry59.isStale(at61, ttlMs = 120_000))

        // 关键：stale 不代表读不到
        clock.set(at61)
        assertEquals("数据", repoCache.getIssue(repoName, 1)?.payload?.title)
    }

    @Test
    fun `时钟回拨时 age 不会为负`() {
        val entry = CacheEntry.of("x", fetchedAtMs = 1_000L)
        assertEquals(0L, entry.ageMs(500L))
        assertFalse(entry.isStale(500L))
    }

    // ==================================================================
    // 3) 调度器每 60s 触发刷新
    // ==================================================================

    @Test
    fun `调度器每 60s 触发一次刷新`() = runTest {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "v0"))

        val refreshCount = AtomicInteger(0)
        val sched = scheduler()
        sched.register {
            refreshCount.incrementAndGet()
            repoCache.putIssue(repoName, issue(1, "v${refreshCount.get()}"))
        }
        sched.start(this)

        // 未满 60s 不刷新
        advanceTimeBy(59_999)
        runCurrent()
        assertEquals("未满 60s 不该刷新", 0, refreshCount.get())

        tickPeriod()
        assertEquals("满 60s 应刷新一次", 1, refreshCount.get())
        assertEquals("v1", repoCache.getIssue(repoName, 1)?.payload?.title)

        tickPeriod()
        assertEquals("第二个周期再刷新一次", 2, refreshCount.get())

        tickPeriod()
        assertEquals(3, refreshCount.get())
        assertEquals("v3", repoCache.getIssue(repoName, 1)?.payload?.title)

        sched.stop()
        advanceUntilIdle()
    }

    @Test
    fun `调度器 tick 与时间戳用注入的 Clock`() = runTest {
        val sched = scheduler()
        sched.register { /* 成功 */ }
        sched.start(this)

        tickPeriod()
        assertEquals(1L, sched.tickCount)
        assertEquals(1_000_000L + 60_000L, sched.lastSuccessAtMs)
        assertNull(sched.lastError)
        sched.stop()
        advanceUntilIdle()
    }

    @Test
    fun `自定义间隔按自定义周期触发`() = runTest {
        val hits = AtomicInteger(0)
        val sched = scheduler(interval = 5_000)
        sched.register { hits.incrementAndGet() }
        sched.start(this)

        tickPeriod(5_000)
        assertEquals(1, hits.get())
        tickPeriod(5_000)
        assertEquals(2, hits.get())

        sched.stop()
        advanceUntilIdle()
    }

    // ==================================================================
    // 4) 刷新失败保留旧值
    // ==================================================================

    @Test
    fun `刷新失败保留旧值不失效`() = runTest {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "旧值-珍贵"))

        var shouldFail = true
        val attempts = AtomicInteger(0)
        val sched = scheduler()
        sched.register {
            attempts.incrementAndGet()
            if (shouldFail) throw java.io.IOException("模拟网络断开")
            repoCache.putIssue(repoName, issue(1, "新值-成功"))
        }
        sched.start(this)

        tickPeriod()
        assertEquals("应尝试刷新一次", 1, attempts.get())
        assertNotNull("刷新失败要记录错误", sched.lastError)
        assertEquals("刷新失败必须保留旧值", "旧值-珍贵", repoCache.getIssue(repoName, 1)?.payload?.title)

        // 继续失败几轮，旧值一直在
        tickPeriod()
        tickPeriod()
        assertEquals("失败不应中断后续轮次", 3, attempts.get())
        assertEquals("旧值-珍贵", repoCache.getIssue(repoName, 1)?.payload?.title)

        // 恢复后下一轮成功替换
        shouldFail = false
        tickPeriod()
        assertEquals(4, attempts.get())
        assertEquals("新值-成功", repoCache.getIssue(repoName, 1)?.payload?.title)
        assertNull("成功后清空错误", sched.lastError)

        sched.stop()
        advanceUntilIdle()
    }

    @Test
    fun `一个刷新动作失败不影响其它动作与下一轮`() = runTest {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "issue-old"))
        repoCache.putPull(repoName, pull(9, "pull-old"))

        val sched = scheduler()
        sched.register { throw RuntimeException("issue 刷新炸了") }
        sched.register { repoCache.putPull(repoName, pull(9, "pull-new")) }
        sched.start(this)

        tickPeriod()
        assertEquals(1L, sched.tickCount)
        assertEquals("失败的动作保留旧值", "issue-old", repoCache.getIssue(repoName, 1)?.payload?.title)
        assertEquals("成功的动作照常替换", "pull-new", repoCache.getPull(repoName, 9)?.payload?.title)

        // 下一轮仍会同时跑两个动作
        tickPeriod()
        assertEquals(2L, sched.tickCount)

        sched.stop()
        advanceUntilIdle()
    }

    // ==================================================================
    // 5) 刷新成功替换
    // ==================================================================

    @Test
    fun `刷新成功替换为新值并更新时间戳`() = runTest {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "v1"))
        val firstFetchedAt = repoCache.getIssue(repoName, 1)!!.fetchedAtMs
        assertEquals(1_000_000L, firstFetchedAt)

        val sched = scheduler()
        sched.register { repoCache.putIssue(repoName, issue(1, "v2")) }
        sched.start(this)

        tickPeriod()
        val refreshed = repoCache.getIssue(repoName, 1)!!
        assertEquals("v2", refreshed.payload.title)
        assertEquals("时间戳应更新为刷新时刻", 1_060_000L, refreshed.fetchedAtMs)
        assertTrue("刚刷新完不应 stale", refreshed.isFresh(clock.nowMs()))

        sched.stop()
        advanceUntilIdle()
    }

    @Test
    fun `手动 refreshNow 立即刷新一次`() = runTest {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(1, "手动前"))
        val sched = CacheScheduler(clock = clock)
        sched.register { repoCache.putIssue(repoName, issue(1, "手动刷新后")) }

        val ok = sched.refreshNow()
        assertEquals(1, ok)
        assertEquals("手动刷新后", repoCache.getIssue(repoName, 1)?.payload?.title)
        assertEquals(1L, sched.tickCount)
    }

    @Test
    fun `start stop restart 生命周期`() = runTest {
        val sched = scheduler()
        val hits = AtomicInteger(0)
        sched.register { hits.incrementAndGet() }

        assertFalse(sched.isRunning)
        sched.start(this)
        assertTrue(sched.isRunning)

        tickPeriod()
        assertEquals(1, hits.get())

        sched.stop()
        assertFalse(sched.isRunning)
        advanceUntilIdle()

        // 重启后保留已注册动作，继续按 60s 触发
        sched.restartLoop(this)
        assertTrue(sched.isRunning)
        tickPeriod()
        assertEquals(2, hits.get())

        sched.stop()
        advanceUntilIdle()
    }

    @Test
    fun `restart 清空已注册刷新动作_用于切换账号`() = runTest {
        val sched = scheduler()
        sched.register { /* 旧账号的刷新闭包 */ }
        assertEquals(1, sched.refresherCount)

        sched.restart(this)
        assertEquals("切换账号应清掉旧闭包", 0, sched.refresherCount)
        assertEquals("新账号需重新 register", 0, sched.refreshNow())

        sched.register { /* 新账号 */ }
        assertEquals(1, sched.refresherCount)
        assertEquals(1, sched.refreshNow())

        sched.stop()
        advanceUntilIdle()
    }

    // ==================================================================
    // 6) 缓存信封格式
    // ==================================================================

    @Test
    fun `磁盘上的 Issue 信封格式为 fetchedAtMs 加 payload`() {
        val repoCache = cache()
        repoCache.putIssue(repoName, issue(3, "信封"))

        val file = repoCache.privateIssueFile(repoName, 3)
        assertNotNull(file)
        val raw = file!!.readText()
        assertTrue("应有 fetchedAtMs 字段", raw.contains("\"fetchedAtMs\""))
        assertTrue("应有 payload 字段", raw.contains("\"payload\""))
        assertTrue("应包含 payload 内容", raw.contains("信封"))
        assertEquals(1_000_000L, repoCache.getIssue(repoName, 3)!!.fetchedAtMs)
    }

    @Test
    fun `分支索引存 GitTree 与拉取时间`() {
        val repoCache = cache()
        val tree = GitTree(
            sha = "abc123",
            truncated = false,
            tree = listOf(
                GitTreeEntry(path = "README.md", mode = "100644", type = "blob", sha = "s1", size = 10),
                GitTreeEntry(path = "src", mode = "040000", type = "tree", sha = "s2"),
            ),
        )
        clock.advanceBy(500)
        assertTrue(repoCache.putBranchIndex(repoName, "main", tree))

        val entry = repoCache.getBranchIndex(repoName, "main")
        assertNotNull(entry)
        assertEquals(1_000_500L, entry!!.fetchedAtMs)
        assertEquals("abc123", entry.payload.sha)
        assertEquals(2, entry.payload.tree.size)
        assertEquals("src", entry.payload.tree[1].path)
        assertTrue("type=tree 应识别为目录", entry.payload.tree[1].isDir)
    }
}
