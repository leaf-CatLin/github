package com.github.catlina.di

import android.content.Context
import com.github.catlina.data.api.ApiClientFactory
import com.github.catlina.data.api.GitHubApi
import com.github.catlina.data.api.GitHubApiImpl
import com.github.catlina.data.auth.ScopeProbe
import com.github.catlina.data.auth.TokenStoreImpl
import com.github.catlina.data.cache.CacheScheduler
import com.github.catlina.data.cache.RepoCache
import com.github.catlina.data.settings.SettingsStore
import com.github.catlina.data.util.SystemClock

/**
 * 极简依赖容器（手工 DI）。
 *
 * 组装关系：
 * ```
 * TokenStoreImpl(filesDir)                     ← login/token.json（AES-256-GCM 加密）
 *      ↓ activeToken()
 * GitHubApiImpl(token)                          ← REST 调用
 *      ↓
 * ScopeProbe(api, filesDir)                     ← tmp/user/{Token_ID}/INFO.json
 *      ↓
 * RepoCache(filesDir, tokenIdProvider)          ← tmp/private|rope/...
 * CacheScheduler(60s)                           ← 每 60s 重拉
 * ```
 *
 * [TokenStoreImpl.activeTokenId] 作为 `Token_ID` 传给缓存层，
 * 保证 `tmp/private/{Token_ID}/` 与 `tmp/user/{Token_ID}/` 一致。
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    /** 缓存根目录 = filesDir（规格里的 login/ 与 tmp/ 都在它下面）。 */
    val filesDir = appContext.filesDir

    /** 加密 Token 存储（多账号）。构造期不访问 AndroidKeyStore。 */
    val tokenStore: TokenStoreImpl = TokenStoreImpl.create(appContext)

    /** REST 客户端；token 在登录/切换时由 [syncApiToken] 同步写入。 */
    val api: GitHubApi = GitHubApiImpl(
        token = tokenStore.activeToken(),
        baseUrl = ApiClientFactory.DEFAULT_BASE_URL,
    )

    /** 权限自动探测（需求①）。 */
    val scopeProbe: ScopeProbe = ScopeProbe(api = api, root = filesDir)

    /** 缓存门面：private 优先、rope 兜底；tokenId 始终取当前激活账号。 */
    val cache: RepoCache = RepoCache(
        root = filesDir,
        clock = SystemClock,
        tokenIdProvider = { tokenStore.activeTokenId() },
    )

    /** 60 秒刷新调度器（需求③）。 */
    val scheduler: CacheScheduler = CacheScheduler(clock = SystemClock)

    /** 应用偏好设置（普通 SharedPreferences，非敏感数据）。 */
    val settings: SettingsStore = SettingsStore(appContext)

    /** 切换账号后同步 API 的 token。 */
    fun syncApiToken() {
        api.token = tokenStore.activeToken()
    }
}
