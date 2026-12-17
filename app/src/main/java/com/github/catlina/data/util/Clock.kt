package com.github.catlina.data.util

/** 可注入时钟，便于单测控制 60s TTL。 */
interface Clock {
    fun nowMs(): Long
}

object SystemClock : Clock {
    override fun nowMs(): Long = System.currentTimeMillis()
}

/** 测试用可拨动时钟。 */
class MutableClock(private var current: Long = 0L) : Clock {
    override fun nowMs(): Long = current
    fun advanceBy(ms: Long) { current += ms }
    fun set(ms: Long) { current = ms }
}
