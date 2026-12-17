package com.github.catlina.ui.common

/**
 * 通用 UI 状态：加载 / 错误 / 空 / 内容。
 *
 * [isRefreshing] 与 [loading] 区分：下拉刷新时不应清空已有内容。
 */
data class UiState<T>(
    val data: T? = null,
    val loading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val noPermission: Boolean = false,
    val updatedAtMs: Long? = null,
    val fromCache: Boolean = false,
) {
    val isEmpty: Boolean get() = data == null && error == null && !loading

    fun withLoading(): UiState<T> = copy(loading = data == null, isRefreshing = data != null, error = null)

    fun withRefreshing(): UiState<T> = copy(isRefreshing = true, error = null)

    fun withData(value: T, atMs: Long? = null, cached: Boolean = false): UiState<T> =
        copy(data = value, loading = false, isRefreshing = false, error = null, noPermission = false, updatedAtMs = atMs, fromCache = cached)

    fun withError(message: String): UiState<T> =
        copy(loading = false, isRefreshing = false, error = message)

    fun withNoPermission(): UiState<T> =
        copy(loading = false, isRefreshing = false, error = null, noPermission = true)
}
