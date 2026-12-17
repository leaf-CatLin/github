package com.github.catlina.data.cache

import kotlinx.serialization.Serializable

/**
 * 缓存信封：`{"fetchedAtMs": 1700000000000, "payload": ...}`。
 *
 * ## TTL 语义（用户原话：「每 60s 重新拉取一次，在下一次拉取之前永久有效」）
 *
 * - **读取时永不因「超过 60s」而失效**：[CacheEntry] 只是数据 + 拉取时间戳，
 *   [RepoCache] 的 `getXxx()` 只要文件存在就返回，不管数据多旧。
 * - 真正的「刷新」由 [CacheScheduler] 每 60s 触发一次；**刷新成功才替换**文件，
 *   刷新失败（网络错误 / 无权限 / 限流）保留旧文件，旧数据继续可用。
 * - [isStale] 不用于数据失效，只给 UI 显示「数据更新时间 / 是否还在等下一次刷新」。
 *
 * 因此 [isStale] 返回 true 不代表数据不可用，只代表「该刷新了」。
 */
@Serializable
data class CacheEntry<T>(
    /** 拉取成功并落盘时的时钟毫秒值（来自注入的 [com.github.catlina.data.util.Clock]）。 */
    val fetchedAtMs: Long = 0L,
    val payload: T,
) {

    /** 数据年龄（毫秒），时钟回拨时按 0 处理。 */
    fun ageMs(nowMs: Long): Long = (nowMs - fetchedAtMs).coerceAtLeast(0L)

    /**
     * 是否「到了下次刷新时间」。**仅用于 UI 展示，不用于丢弃数据。**
     * @param ttlMs 默认 60_000，与 [CacheScheduler] 的默认调度间隔一致。
     */
    fun isStale(nowMs: Long, ttlMs: Long = DEFAULT_TTL_MS): Boolean = ageMs(nowMs) >= ttlMs

    /** 与 [isStale] 相反，便于 UI 写 `if (entry.isFresh(...))`。 */
    fun isFresh(nowMs: Long, ttlMs: Long = DEFAULT_TTL_MS): Boolean = !isStale(nowMs, ttlMs)

    companion object {
        /** 默认刷新间隔：60 秒。 */
        const val DEFAULT_TTL_MS: Long = 60_000L

        fun <T> of(payload: T, fetchedAtMs: Long): CacheEntry<T> = CacheEntry(fetchedAtMs, payload)
    }
}
