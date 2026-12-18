package com.github.catlina.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * 页面停留期间每 60s 拉一次「当前页面」的内容（V3 缓存刷新策略第 3 条）。
 *
 * - 仅当页面处于 RESUMED（可见且在前台）时计时；离开页面 / 切后台自动暂停；
 * - [onTick] 内应调用对应页面的 force 刷新（拉取 → 与现有数据对比 → 有差异才增量更新）；
 * - 缓存刷新策略第 2 条（打开页面且距上次获取超过 60s 才刷新）由 ViewModel 的 TTL 判断负责；
 * - 第 1 条（用户手动刷新）由各页面的下拉刷新 / 重试按钮传 force=true 负责。
 */
@Composable
fun PollRefresh(intervalMs: Long = 60_000L, onTick: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val tick by rememberUpdatedState(onTick)
    LaunchedEffect(lifecycleOwner, intervalMs) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(intervalMs)
                tick()
            }
        }
    }
}
