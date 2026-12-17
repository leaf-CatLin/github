package com.github.catlina.data.api

/** 统一的 API 结果封装。 */
sealed class ApiResult<out T> {

    data class Success<T>(val data: T, val fromCache: Boolean = false) : ApiResult<T>()

    /** 该 Token 对该功能无权限（403 / 404 探测判定）。UI 据此隐藏入口 / 弹「无权限」。 */
    data class NoPermission(val message: String = "无权限") : ApiResult<Nothing>()

    /** 限流。resetEpochSec 为 GitHub 给出的重置时间（秒）。 */
    data class RateLimited(val resetEpochSec: Long, val remaining: Int = 0) : ApiResult<Nothing>()

    /** Token 无效或过期。 */
    data class Unauthorized(val message: String = "Token 无效或已过期") : ApiResult<Nothing>()

    data class NetworkError(val message: String) : ApiResult<Nothing>()

    data class HttpError(val code: Int, val message: String) : ApiResult<Nothing>()

    val isSuccess: Boolean get() = this is Success

    fun dataOrNull(): T? = (this as? Success)?.data
}

inline fun <T> ApiResult<T>.onSuccess(block: (T) -> Unit): ApiResult<T> {
    if (this is ApiResult.Success) block(data)
    return this
}

/** 给 UI 用的用户可读消息。 */
fun ApiResult<*>.userMessage(): String = when (this) {
    is ApiResult.Success -> ""
    is ApiResult.NoPermission -> "无权限"
    is ApiResult.RateLimited -> "API 请求次数已达上限，请稍后重试"
    is ApiResult.Unauthorized -> "Token 无效或已过期"
    is ApiResult.NetworkError -> "网络连接失败"
    is ApiResult.HttpError -> "请求失败（$code）"
}
