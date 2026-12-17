package com.github.catlina.data.api

/** 一次 HTTP 响应的元信息，供权限探测与限流处理使用。 */
data class ResponseMeta(
    val statusCode: Int = 0,
    val scopes: Set<String> = emptySet(),
    val acceptedScopes: Set<String> = emptySet(),
    val rateLimitRemaining: Int = -1,
    val rateLimitReset: Long = 0L,
    val hasOAuthScopesHeader: Boolean = false,
)

/** [ApiResult.Success] 携带元信息的变体载荷。 */
data class MetaPayload<T>(val data: T, val meta: ResponseMeta)
