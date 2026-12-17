package com.github.catlina.data.auth

/**
 * 由 Token 自动探测出的能力位。
 *
 * 探测来源（双通道）：
 * 1) classic PAT —— `GET /user` 响应头 `X-OAuth-Scopes`
 * 2) fine-grained PAT —— 该头不存在，改用能力探针（对每个功能发最小代价请求，看 2xx/403/404）
 */
enum class Permission(val label: String) {
    /** 读取仓库 / 分支 / 代码内容 */
    REPO_READ("读取仓库与代码"),

    /** 读取 Issue */
    ISSUE_READ("读取 Issue"),

    /** 写 Issue（评论 / 开关） */
    ISSUE_WRITE("操作 Issue"),

    /** 读取 Pull Request */
    PR_READ("读取 Pull Request"),

    /** 写 Pull Request（评论 / 合并） */
    PR_WRITE("操作 Pull Request"),

    /** 读取当前登录用户信息 */
    USER_READ("读取用户信息"),

    /** 搜索仓库 / Issue / 用户 */
    SEARCH("搜索"),

    /** 读取通知 */
    NOTIFICATION_READ("读取通知"),

    /** 读取 Star 列表 */
    STAR_READ("读取 Star 列表"),
}

/**
 * 一次探测得到的能力集合。
 *
 * [resolved] 表示探测是否完成（网络失败时为 false，此时 UI 不应据此隐藏功能）。
 */
data class PermissionSet(
    val granted: Set<Permission> = emptySet(),
    val scopes: Set<String> = emptySet(),
    val tokenKind: TokenKind = TokenKind.UNKNOWN,
    val resolved: Boolean = false,
    val checkedAtMs: Long = 0L,
) {
    operator fun contains(permission: Permission): Boolean = permission in granted

    fun has(permission: Permission): Boolean = permission in granted

    /** 只有探测完成且确实没有该权限时，才算「无权限」（避免网络失败误隐藏）。 */
    fun isDenied(permission: Permission): Boolean = resolved && permission !in granted

    companion object {
        val UNRESOLVED = PermissionSet()
    }
}

enum class TokenKind {
    CLASSIC,        // ghp_ / 40位hex
    FINE_GRAINED,   // github_pat_
    OAUTH,          // gho_ / ghu_ 等
    UNKNOWN,
    ;

    companion object {
        fun detect(rawToken: String): TokenKind = when {
            rawToken.startsWith("github_pat_") -> FINE_GRAINED
            rawToken.startsWith("ghp_") -> CLASSIC
            rawToken.startsWith("gho_") || rawToken.startsWith("ghu_") ||
                rawToken.startsWith("ghs_") || rawToken.startsWith("ghr_") -> OAUTH
            rawToken.length == 40 && rawToken.all { it in "0123456789abcdefABCDEF" } -> CLASSIC
            else -> UNKNOWN
        }
    }
}
