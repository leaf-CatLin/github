package com.github.catlina.data.auth

import com.github.catlina.data.api.ApiResult
import com.github.catlina.data.api.GitHubApi
import com.github.catlina.data.api.userMessage
import com.github.catlina.data.cache.CacheLayout
import com.github.catlina.data.model.UserInfo
import com.github.catlina.data.util.Clock
import com.github.catlina.data.util.SystemClock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 自动探测 Token 权限（需求①「自动探索 token 权限」的数据来源）。
 *
 * ## 双通道探测
 *
 * ### ① classic PAT / OAuth token —— 读 `X-OAuth-Scopes` 响应头（零额外请求）
 * `GET /user` 成功时，GitHub 会在响应头 `X-OAuth-Scopes` 里返回该 token 已授予的 scope 列表。
 * 只要 `hasOAuthScopesHeader == true`，就按下面的**scope → 权限映射表**换算，无需再发探针请求。
 *
 * ### ② fine-grained PAT —— 无 scope 头，改用「能力探针」
 * fine-grained PAT 不返回 `X-OAuth-Scopes`（`hasOAuthScopesHeader == false`），
 * 因此对每个能力发一次最小代价请求（[GitHubApi.probePermission]）：
 * 2xx → 有权限；403/404 → 明确无权限；网络错误 → 无法判定（不授予也不判定为拒绝）。
 *
 * ## scope → 权限映射表
 *
 * | GitHub scope                | 授予的 [Permission]                                              |
 * |-----------------------------|-----------------------------------------------------------------|
 * | `repo`                      | REPO_READ, ISSUE_READ, ISSUE_WRITE, PR_READ, PR_WRITE, NOTIFICATION_READ, STAR_READ |
 * | `public_repo`               | 同上（仅公开仓库，能力位一致）                                    |
 * | `read:user` / `user`        | USER_READ                                                       |
 * | `read:org`                  | （无对应能力位，忽略）                                            |
 * | `notifications`             | NOTIFICATION_READ                                               |
 * | `repo:status`/`repo_deployment` | （忽略，无对应 UI 能力）                                      |
 * | `read:packages` 等其它      | （忽略）                                                         |
 * | 任意合法 token（兜底）       | USER_READ, SEARCH                                               |
 *
 * 说明：
 * - `repo` 是 GitHub 的「全仓库域」scope，涵盖代码/Issue/PR/通知/Star，因此一次性映射到这些能力位。
 * - `STAR_READ` 归入仓库域：Star 列表接口 `GET /user/starred` 需要 `repo`（公开仓库用 `public_repo` 也够）。
 * - `SEARCH` 没有独立 scope（搜索接口任何合法 token 都可用），故对**任意探测成功的 token** 默认授予。
 * - `USER_READ` 对 classic token 同样兜底：`GET /user` 成功本身就证明能读用户信息。
 *
 * ## 落盘
 * 探测结果与 [UserInfo] 一起以**信封格式**写入
 * [CacheLayout.userInfoFile]（= `tmp/user/{Token_ID}/INFO.json`）：
 * ```json
 * {"user": { ...UserInfo... }, "permissions": { ...PermissionSet 的序列化形式... }}
 * ```
 *
 * @param api API 实现（生产为 `GitHubApiImpl`；测试可注入 fake / MockWebServer 版）
 * @param root 缓存根目录（生产为 `context.filesDir`）
 * @param clock 时间源
 */
class ScopeProbe(
    private val api: GitHubApi,
    private val root: File,
    private val clock: Clock = SystemClock,
) {

    /**
     * 完整探测流程：`GET /user` → 判定通道 → 计算 [PermissionSet] → 落盘 INFO.json。
     *
     * @param tokenId Token_ID（= TokenAccount.id），用于定位 `tmp/user/{Token_ID}/INFO.json`
     * @param token 明文 token（用于 [TokenKind.detect]；只用于判定类型，不落盘）
     * @param owner 可选仓库 owner，用于 fine-grained 探针（null 时探针走「无具体仓库」分支）
     * @param repo 可选仓库名，同上
     * @return 探测结果；网络失败时返回 `resolved = false` 的 [PermissionSet]，且**不覆盖**已有缓存
     */
    suspend fun probe(
        tokenId: String,
        token: String,
        owner: String? = null,
        repo: String? = null,
    ): ProbeResult {
        api.token = token
        val kind = TokenKind.detect(token)

        return when (val result = api.getUser()) {
            is ApiResult.Success -> {
                val payload = result.data
                val meta = payload.meta
                val permissions = if (meta.hasOAuthScopesHeader) {
                    // 通道①：classic PAT —— 直接按 scope 映射，零额外请求。
                    fromScopes(meta.scopes, kind)
                } else {
                    // 通道②：fine-grained PAT —— 逐能力探针。
                    fromProbes(kind, owner, repo)
                }
                val info = UserInfoEnvelope(user = payload.data, permissions = permissions)
                writeEnvelope(tokenId, info)
                ProbeResult(
                    user = payload.data,
                    permissions = permissions,
                    tokenId = tokenId,
                )
            }

            // token 无效：明确「无法读取任何东西」，会被 UI 当作未登录/无权限处理。
            is ApiResult.Unauthorized -> ProbeResult(
                user = null,
                permissions = PermissionSet(
                    granted = emptySet(),
                    scopes = emptySet(),
                    tokenKind = kind,
                    resolved = true,
                    checkedAtMs = clock.nowMs(),
                ),
                tokenId = tokenId,
                error = result.userMessage().ifEmpty { "Token 无效或已过期" },
            )

            else -> {
                // 网络/限流/其它错误：保留上次缓存结果，返回未完成态（UI 不应据此隐藏功能）。
                val cached = readEnvelope(tokenId)
                ProbeResult(
                    user = cached?.user,
                    permissions = cached?.permissionSet ?: PermissionSet.UNRESOLVED,
                    tokenId = tokenId,
                    error = result.userMessage().ifEmpty { "权限探测失败" },
                )
            }
        }
    }

    /**
     * 通道①：classic PAT 的 scope → 权限映射（映射表见类注释）。
     */
    fun fromScopes(scopes: Set<String>, kind: TokenKind = TokenKind.CLASSIC): PermissionSet {
        val normalized = scopes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val granted = linkedSetOf<Permission>()

        val repoDomain = "repo" in normalized || "public_repo" in normalized
        if (repoDomain) {
            granted += Permission.REPO_READ
            granted += Permission.ISSUE_READ
            granted += Permission.ISSUE_WRITE
            granted += Permission.PR_READ
            granted += Permission.PR_WRITE
            granted += Permission.NOTIFICATION_READ
            granted += Permission.STAR_READ
        }
        if ("notifications" in normalized) granted += Permission.NOTIFICATION_READ
        if ("read:user" in normalized || "user" in normalized) granted += Permission.USER_READ

        // 兜底：能读到 /user 就证明 USER_READ；搜索对任意合法 token 可用。
        granted += Permission.USER_READ
        granted += Permission.SEARCH

        return PermissionSet(
            granted = granted,
            scopes = normalized,
            tokenKind = kind,
            resolved = true,
            checkedAtMs = clock.nowMs(),
        )
    }

    /**
     * 通道②：fine-grained PAT 的能力探针。
     *
     * 每个能力调用一次 [GitHubApi.probePermission]：
     * - `true`  → 授予
     * - `false` → 明确无权限（不授予）
     * - `null`  → 无法判定。可能是网络波动，也可能是「该能力本身无法安全探测」
     *   （写权限不能靠只读探针判定，探测写会污染数据；无仓库上下文时不能探仓库内能力）。
     *
     * [PermissionSet.resolved] 的取值规则：**只要有一个探针拿到了确定答案（true/false），
     * 就说明网络与鉴权链路是通的，标记 `resolved = true`**；全部探测都无结论才标记 false。
     *
     * 取舍说明：这会让「无法探测」的能力（如 ISSUE_WRITE/PR_WRITE）在 fine-grained PAT 下
     * 一律不出现在 [PermissionSet.granted] 里，因而被 UI 隐藏。这是刻意选择：
     * 对写权限宁可保守隐藏（用户仍可通过深链进入并看到「无权限」弹窗，见 `PermissionGate.forceShow`），
     * 也不要在界面上摆一个点了必然失败的按钮。
     */
    suspend fun fromProbes(
        kind: TokenKind = TokenKind.FINE_GRAINED,
        owner: String? = null,
        repo: String? = null,
    ): PermissionSet {
        val granted = linkedSetOf<Permission>()
        var definite = 0

        // 探测顺序：先便宜且最能代表性的能力，便于快速短路出可用能力集。
        for (permission in PROBE_ORDER) {
            when (api.probePermission(permission, owner, repo)) {
                true -> { granted += permission; definite++ }
                false -> definite++   // 明确无权限
                null -> Unit          // 无法判定（网络波动 / 该能力不可安全探测）
            }
        }

        return PermissionSet(
            granted = granted,
            scopes = emptySet(), // fine-grained PAT 没有 scope 概念
            tokenKind = kind,
            resolved = definite > 0,
            checkedAtMs = clock.nowMs(),
        )
    }

    // ---------------------------------------------------------------- 落盘

    /** 读取已缓存的 `tmp/user/{Token_ID}/INFO.json`（信封格式），不存在/损坏返回 null。 */
    fun readEnvelope(tokenId: String): UserInfoEnvelope? {
        val text = AuthFiles.readText(CacheLayout.userInfoFile(root, tokenId)) ?: return null
        return runCatching { json.decodeFromString(UserInfoEnvelope.serializer(), text) }.getOrNull()
    }

    /** 写入 `tmp/user/{Token_ID}/INFO.json`（信封格式 `{"user":...,"permissions":...}`）。 */
    fun writeEnvelope(tokenId: String, envelope: UserInfoEnvelope) {
        val text = json.encodeToString(UserInfoEnvelope.serializer(), envelope)
        AuthFiles.writeTextAtomic(CacheLayout.userInfoFile(root, tokenId), text)
    }

    companion object {

        internal val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        /** fine-grained 探针顺序（便于日志与短路）。 */
        internal val PROBE_ORDER: List<Permission> = listOf(
            Permission.USER_READ,
            Permission.REPO_READ,
            Permission.ISSUE_READ,
            Permission.PR_READ,
            Permission.STAR_READ,
            Permission.NOTIFICATION_READ,
            Permission.SEARCH,
            Permission.ISSUE_WRITE,
            Permission.PR_WRITE,
        )
    }
}

/** 探测结果（含取到的用户信息，便于登录流程一次性拿到）。 */
data class ProbeResult(
    val user: UserInfo?,
    val permissions: PermissionSet,
    val tokenId: String,
    val error: String? = null,
) {
    val isOk: Boolean get() = error == null && user != null
}

/** `INFO.json` 的信封格式：用户信息 + 权限，二者一起落盘。 */
@Serializable
data class UserInfoEnvelope(
    val user: UserInfo,
    val permissions: PermissionSetStored,
) {
    constructor(user: UserInfo, permissions: PermissionSet) : this(
        user = user,
        permissions = PermissionSetStored.from(permissions),
    )

    /** 还原成运行时权限模型。 */
    val permissionSet: PermissionSet get() = permissions.toPermissionSet()
}

/**
 * [PermissionSet] 的落盘形态。
 *
 * 单独定义而不是给 [PermissionSet] 加 `@Serializable`：权限模型属于契约层，
 * 落盘格式属于本层，二者解耦后契约文件无需改动（也避免枚举名变更直接污染磁盘格式）。
 */
@Serializable
data class PermissionSetStored(
    val granted: List<String> = emptyList(),
    val scopes: List<String> = emptyList(),
    val tokenKind: String = TokenKind.UNKNOWN.name,
    val resolved: Boolean = false,
    val checkedAtMs: Long = 0L,
) {
    fun toPermissionSet(): PermissionSet = PermissionSet(
        granted = granted.mapNotNull { name -> enumValues<Permission>().firstOrNull { it.name == name } }.toSet(),
        scopes = scopes.toSet(),
        tokenKind = runCatching { TokenKind.valueOf(tokenKind) }.getOrDefault(TokenKind.UNKNOWN),
        resolved = resolved,
        checkedAtMs = checkedAtMs,
    )

    companion object {
        fun from(set: PermissionSet): PermissionSetStored = PermissionSetStored(
            granted = set.granted.map { it.name },
            scopes = set.scopes.toList(),
            tokenKind = set.tokenKind.name,
            resolved = set.resolved,
            checkedAtMs = set.checkedAtMs,
        )
    }
}
