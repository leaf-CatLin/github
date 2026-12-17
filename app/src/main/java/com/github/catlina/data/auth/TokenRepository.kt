package com.github.catlina.data.auth

/**
 * 一个已保存的登录账号。
 *
 * [id] = Token_ID = SHA-256(明文 token) 前 12 位十六进制。
 * 目录名与账号标识都用它，**不落盘明文 token**。
 */
data class TokenAccount(
    val id: String,
    val label: String,
    val kind: TokenKind,
    val scopes: Set<String>,
    val createdAtMs: Long,
    val lastUsedAtMs: Long,
)

/** 对 UI / 业务暴露的 Token 仓库接口。 */
interface TokenRepository {

    /** 全部已保存账号。 */
    fun accounts(): List<TokenAccount>

    /** 当前激活账号（未登录为 null）。 */
    fun activeAccount(): TokenAccount?

    /** 当前激活账号的明文 token（仅内存，用于请求头）。 */
    fun activeToken(): String?

    /**
     * 新增账号并切换为激活。
     * @return 成功返回账号；token 无效/重复返回错误结果。
     */
    fun addToken(rawToken: String, label: String? = null): AddTokenResult

    /** 切换激活账号。 */
    fun switchTo(id: String): Boolean

    /** 重命名。 */
    fun rename(id: String, newLabel: String): Boolean

    /** 删除账号（同时清理其 private / user 缓存目录）。 */
    fun remove(id: String): Boolean

    /** 退出登录（清激活态，保留已保存账号）。 */
    fun logout()
}

sealed class AddTokenResult {
    data class Ok(val account: TokenAccount) : AddTokenResult()
    data class Duplicate(val existing: TokenAccount) : AddTokenResult()
    data class Invalid(val reason: String) : AddTokenResult()
}
