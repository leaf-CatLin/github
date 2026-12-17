package com.github.catlina.data.cache

import com.github.catlina.data.util.Clock
import com.github.catlina.data.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 60 秒刷新调度器 —— 实现用户要求的 TTL 语义：
 *
 * > 「每 60s 重新拉取一次，在下一次拉取之前永久有效」
 *
 * 也就是说：**缓存在读取侧永不过期**（[RepoCache] 只要文件在就返回），
 * 由本调度器每 [intervalMs]（默认 60_000ms）发动一次刷新：
 * - 刷新成功 -> 上层用新数据覆盖缓存文件；
 * - 刷新失败（异常 / 网络错误 / 无权限）-> 异常被捕获，**旧缓存原样保留**，下一轮照常继续。
 *
 * ## 典型用法
 * ```
 * val scheduler = CacheScheduler()
 * scheduler.register { issueRepo.refreshOpenIssues() }
 * scheduler.start(lifecycleScope)
 * // 切换账号时：
 * scheduler.restart(scope)
 * // 退出页面时：
 * scheduler.stop()
 * ```
 *
 * ## 可测试性
 * - [clock] 可注入（[com.github.catlina.data.util.MutableClock]），用于断言刷新时间戳；
 * - [delayFn] 可注入，单测里替换成「推进 MutableClock + 立即返回」，无需真等 60 秒；
 * - [refreshNow] 是公开的「立即刷新一次」，pull-to-refresh 可直接复用。
 *
 * 线程安全：注册表用锁保护；[start]/[stop]/[restart] 线程安全可并发调用。
 */
class CacheScheduler(
    private val clock: Clock = SystemClock,
    /** 刷新间隔，默认 60 秒（与 [CacheEntry.DEFAULT_TTL_MS] 一致）。 */
    val intervalMs: Long = CacheEntry.DEFAULT_TTL_MS,
    /** 延迟实现；单测可注入不真等待的版本。 */
    private val delayFn: suspend (Long) -> Unit = { ms -> delay(ms) },
    /** 异常回调（打日志 / 上报），异常本身不会中断循环。 */
    private val onError: (Throwable) -> Unit = {},
) {

    private val lock = Any()
    private val refreshers = LinkedHashMap<Long, suspend () -> Unit>()
    private var nextRefresherId = 1L

    /** 串行化刷新，避免上一轮还没跑完又起一轮。 */
    private val refreshMutex = Mutex()

    @Volatile
    private var job: Job? = null

    @Volatile
    private var loopScope: CoroutineScope? = null

    /** 已完成的刷新轮次（成功或失败都计一次）。 */
    @Volatile
    var tickCount: Long = 0L
        private set

    /** 最近一次成功刷新完成的时间（毫秒，来自 [clock]）；从未成功为 null。 */
    @Volatile
    var lastSuccessAtMs: Long? = null
        private set

    /** 最近一次失败的原因；成功后清空。 */
    @Volatile
    var lastError: Throwable? = null
        private set

    /** 调度器是否在跑。 */
    val isRunning: Boolean get() = job?.isActive == true

    /** 已注册的刷新动作数量。 */
    val refresherCount: Int get() = synchronized(lock) { refreshers.size }

    // ======================================================================
    // 注册刷新动作
    // ======================================================================

    /**
     * 注册一个刷新动作，返回可用于 [unregister] 的 id。
     * 刷新动作应「成功才覆盖缓存」，失败直接抛异常即可（本类会捕获）。
     */
    fun register(refresher: suspend () -> Unit): Long = synchronized(lock) {
        val id = nextRefresherId++
        refreshers[id] = refresher
        id
    }

    /** 注销刷新动作。 */
    fun unregister(id: Long): Boolean = synchronized(lock) { refreshers.remove(id) != null }

    /** 清空全部刷新动作（切换账号时先清再注册，避免旧账号的闭包泄漏）。 */
    fun clear() = synchronized(lock) { refreshers.clear() }

    // ======================================================================
    // 生命周期
    // ======================================================================

    /**
     * 启动 60s 循环。[scope] 为 null 时使用内部的 SupervisorJob 作用域（[stopAndJoin] 会一起取消）。
     * 已经在跑时重复调用是幂等的。
     */
    @Synchronized
    fun start(scope: CoroutineScope? = null) {
        if (isRunning) return
        val parent = if (scope != null) {
            loopScope = null
            scope
        } else {
            // 复用已存在的内部作用域，避免每次 start 都造一个新 scope 泄漏
            val own = loopScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default).also { loopScope = it }
            own
        }
        job = parent.launch { loop() }
    }

    /** 停止循环（取消协程，不等待）。 */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
        loopScope?.cancel()
        loopScope = null
    }

    /** 停止并取消内部作用域（[start] 未传 scope 时使用）。 */
    suspend fun stopAndJoin() {
        val current = synchronized(this) {
            val j = job
            job = null
            j
        }
        current?.cancelAndJoin()
        loopScope?.cancel()
        loopScope = null
    }

    /** 切换 Token 等场景：停掉旧循环，清空刷新动作后重新启动。 */
    @Synchronized
    fun restart(scope: CoroutineScope? = null) {
        job?.cancel()
        job = null
        synchronized(lock) { refreshers.clear() }
        start(scope)
    }

    /** 只重启循环、保留已注册的刷新动作。 */
    @Synchronized
    fun restartLoop(scope: CoroutineScope? = null) {
        job?.cancel()
        job = null
        start(scope)
    }

    // ======================================================================
    // 循环
    // ======================================================================

    private suspend fun loop() {
        while (currentCoroutineContext().isActive) {
            try {
                // 先等一个周期：start 之后立刻刷新一次通常交给调用方自己触发（refreshNow），
                // 避免冷启动和首屏加载撞车。
                delayFn(intervalMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 注入的 delayFn 出错也不能杀死循环
                lastError = e
                onError(e)
                continue
            }
            if (!currentCoroutineContext().isActive) break
            refreshNow()
        }
    }

    // ======================================================================
    // 刷新
    // ======================================================================

    /**
     * 立即执行一轮刷新（同步等待完成）。每个刷新动作独立 try/catch：
     * 一个失败不影响其它，也不会让下一轮停摆。
     *
     * @return 成功执行的刷新动作数量
     */
    suspend fun refreshNow(): Int = refreshMutex.withLock {
        val snapshot = synchronized(lock) { refreshers.values.toList() }
        var success = 0
        var firstError: Throwable? = null
        for (refresher in snapshot) {
            try {
                refresher()
                success++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstError == null) firstError = e
                onError(e)
            }
        }
        tickCount += 1
        if (success > 0) {
            lastSuccessAtMs = clock.nowMs()
            lastError = null
        } else {
            lastError = firstError
        }
        success
    }

    /** 单测/调试用：只跑一轮并返回成功数量（等价于 [refreshNow]）。 */
    suspend fun runOnce(): Int = refreshNow()
}
