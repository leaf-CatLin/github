package com.github.catlina.data.auth

import com.github.catlina.data.cache.CacheLayout
import com.github.catlina.data.util.Clock
import com.github.catlina.data.util.SystemClock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * [TokenRepository] 的默认实现：多账号 Token 的加密持久化 + 切换。
 *
 * ## 落盘结构
 * 所有账号（含**明文 token**）先序列化成一份 JSON，整体用 AES-256-GCM 密封后写
 * [CacheLayout.tokenFile]（= `filesDir/login/token.json`）。因此：
 * - `login/token.json` 里**没有任何明文 token**，只有一个 `{v,alg,iv,ct}` 密文信封；
 * - 生产实现还会把该密文再存一份进 `EncryptedSharedPreferences`（[TokenCipher.mirrorSnapshot]），
 *   `token.json` 被误删时可恢复。
 *
 * 密钥来源由 [TokenCipher] 抽象：生产用 [KeystoreTokenCipher]（AndroidKeyStore + MasterKey），
 * 单测用 [StaticKeyTokenCipher]（Robolectric 没有 AndroidKeyStore，加密/解密逻辑本身仍被真实执行）。
 *
 * ## 账号标识
 * `Token_ID = SHA-256(明文 token) 前 12 位十六进制`（见 [TokenId]），同时用作：
 * - 账号 id（[TokenAccount.id]）
 * - private 缓存目录名 `tmp/private/{Token_ID}/`
 * - user 缓存目录名 `tmp/user/{Token_ID}/`
 *
 * ## 删除语义
 * [remove] 必须连带清理该 Token_ID 的 `private` 与 `user` 缓存目录，避免换号后残留他人可见数据。
 *
 * @param root 缓存根目录，生产为 `context.filesDir`
 * @param cipher 加解密实现
 * @param clock 时间源（测试可注入）
 */
class TokenStoreImpl(
    private val root: File,
    private val cipher: TokenCipher,
    private val clock: Clock = SystemClock,
) : TokenRepository {

    private val lock = Any()

    /** token.json 文件（规格要求路径）。 */
    private val stateFile: File get() = CacheLayout.tokenFile(root)

    /** 内存态：id -> 明文 token（仅内存，不落明文）。 */
    private val tokenById = HashMap<String, String>()

    private var accounts: MutableList<TokenAccount> = mutableListOf()
    private var activeId: String? = null
    private var loaded = false

    // ---------------------------------------------------------------- 读取 API

    override fun accounts(): List<TokenAccount> = synchronized(lock) {
        ensureLoaded()
        accounts.sortedByDescending { it.lastUsedAtMs }
    }

    override fun activeAccount(): TokenAccount? = synchronized(lock) {
        ensureLoaded()
        val id = activeId ?: return null
        accounts.firstOrNull { it.id == id }
    }

    override fun activeToken(): String? = synchronized(lock) {
        ensureLoaded()
        val id = activeId ?: return null
        tokenById[id]
    }

    /** 指定账号的明文 token（仅内存）；不存在返回 null。 */
    fun tokenOf(id: String): String? = synchronized(lock) {
        ensureLoaded()
        tokenById[id]
    }

    /** 当前激活账号 id（= Token_ID）；未登录返回 null。 */
    fun activeTokenId(): String? = synchronized(lock) {
        ensureLoaded()
        activeId
    }

    // ---------------------------------------------------------------- 写入 API

    override fun addToken(rawToken: String, label: String?): AddTokenResult = synchronized(lock) {
        ensureLoaded()
        TokenId.validate(rawToken)?.let { return AddTokenResult.Invalid(it) }
        val token = rawToken.trim()
        val id = TokenId.of(token)

        accounts.firstOrNull { it.id == id }?.let { existing ->
            // 同一 token 重复添加：把已有账号刷新为激活，语义上等于「登录该账号」。
            activeId = existing.id
            val touched = existing.copy(lastUsedAtMs = clock.nowMs())
            replace(touched)
            persist()
            return AddTokenResult.Duplicate(touched)
        }

        val now = clock.nowMs()
        val account = TokenAccount(
            id = id,
            label = normalizeLabel(label, id),
            kind = TokenKind.detect(token),
            scopes = emptySet(),
            createdAtMs = now,
            lastUsedAtMs = now,
        )
        accounts.add(account)
        tokenById[id] = token
        activeId = id
        persist()
        return AddTokenResult.Ok(account)
    }

    override fun switchTo(id: String): Boolean = synchronized(lock) {
        ensureLoaded()
        val account = accounts.firstOrNull { it.id == id } ?: return false
        val touched = account.copy(lastUsedAtMs = clock.nowMs())
        replace(touched)
        activeId = id
        persist()
        true
    }

    override fun rename(id: String, newLabel: String): Boolean = synchronized(lock) {
        ensureLoaded()
        val trimmed = newLabel.trim()
        if (trimmed.isEmpty()) return false
        val account = accounts.firstOrNull { it.id == id } ?: return false
        replace(account.copy(label = trimmed))
        persist()
        true
    }

    override fun remove(id: String): Boolean = synchronized(lock) {
        ensureLoaded()
        val account = accounts.firstOrNull { it.id == id } ?: return false
        accounts.remove(account)
        tokenById.remove(id)
        if (activeId == id) activeId = null
        // 规范要求：删除账号时连带清掉该 Token_ID 的 private / user 缓存目录。
        AuthFiles.deleteRecursively(privateTokenDir(id))
        AuthFiles.deleteRecursively(CacheLayout.userDir(root, id))
        persist()
        true
    }

    override fun logout(): Unit = synchronized(lock) {
        ensureLoaded()
        // 退出登录只清「激活态」，已保存的账号保留，方便再次切换。
        activeId = null
        persist()
    }

    /**
     * 更新账号的 scopes（由 [ScopeProbe] 探测后回填）。
     * 非 [TokenRepository] 契约方法，供探测流程调用。
     */
    fun updateScopes(id: String, scopes: Set<String>) = synchronized(lock) {
        ensureLoaded()
        val account = accounts.firstOrNull { it.id == id } ?: return
        if (account.scopes == scopes) return
        replace(account.copy(scopes = scopes))
        persist()
    }

    // ---------------------------------------------------------------- 持久化

    private fun replace(account: TokenAccount) {
        val idx = accounts.indexOfFirst { it.id == account.id }
        if (idx >= 0) accounts[idx] = account else accounts.add(account)
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val plain = readPlainState()
        if (plain == null) {
            accounts = mutableListOf()
            activeId = null
            return
        }
        val state = runCatching { json.decodeFromString(StoredState.serializer(), plain) }.getOrNull()
        if (state == null) {
            accounts = mutableListOf()
            activeId = null
            return
        }
        accounts = state.accounts.map { it.toAccount() }.toMutableList()
        tokenById.clear()
        state.accounts.forEach { tokenById[it.id] = it.token }
        activeId = state.activeId?.takeIf { id -> accounts.any { it.id == id } }
    }

    /** 读出并解密状态；`token.json` 缺失时回退到安全偏好里的密文快照。 */
    private fun readPlainState(): String? {
        val fromFile = AuthFiles.readText(stateFile)?.let { cipher.decrypt(it) }
        if (fromFile != null) return fromFile
        val snapshot = cipher.readSnapshot() ?: return null
        val plain = cipher.decrypt(snapshot) ?: return null
        // 文件丢了但偏好还有：立刻补回 token.json，保证规格路径始终存在。
        runCatching { AuthFiles.writeTextAtomic(stateFile, snapshot) }
        return plain
    }

    private fun persist() {
        val state = StoredState(
            activeId = activeId,
            accounts = accounts.map { it.toStored(tokenById[it.id].orEmpty()) },
        )
        val plain = json.encodeToString(StoredState.serializer(), state)
        val sealed = cipher.encrypt(plain)
        AuthFiles.writeTextAtomic(stateFile, sealed)
        cipher.mirrorSnapshot(sealed)
    }

    private fun privateTokenDir(tokenId: String): File =
        File(File(CacheLayout.tmpDir(root), CacheLayout.PRIVATE_DIR), tokenId)

    private fun normalizeLabel(label: String?, id: String): String {
        val trimmed = label?.trim().orEmpty()
        return trimmed.ifEmpty { "Token ${id.take(6)}" }
    }

    companion object {

        /** 生产入口：Root 用 `filesDir`，加密用 AndroidKeyStore 保护密钥的实现。 */
        fun create(context: android.content.Context): TokenStoreImpl =
            TokenStoreImpl(
                root = context.applicationContext.filesDir,
                cipher = KeystoreTokenCipher(context.applicationContext),
            )

        internal val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = false
        }

        /**
         * 落盘（加密前）的状态结构。
         *
         * 注意 `token` 字段是明文，**只存在于内存中的加密前 JSON**，
         * 落盘永远是其 AES-GCM 密文。
         */
        @Serializable
        internal data class StoredState(
            val v: Int = FORMAT_VERSION,
            val activeId: String? = null,
            val accounts: List<StoredAccount> = emptyList(),
        )

        @Serializable
        internal data class StoredAccount(
            val id: String,
            val label: String,
            val kind: String,
            val scopes: List<String> = emptyList(),
            val createdAtMs: Long = 0L,
            val lastUsedAtMs: Long = 0L,
            val token: String = "",
        ) {
            fun toAccount(): TokenAccount = TokenAccount(
                id = id,
                label = label,
                kind = runCatching { TokenKind.valueOf(kind) }.getOrDefault(TokenKind.UNKNOWN),
                scopes = scopes.toSet(),
                createdAtMs = createdAtMs,
                lastUsedAtMs = lastUsedAtMs,
            )
        }

        private fun TokenAccount.toStored(token: String): StoredAccount = StoredAccount(
            id = id,
            label = label,
            kind = kind.name,
            scopes = scopes.toList(),
            createdAtMs = createdAtMs,
            lastUsedAtMs = lastUsedAtMs,
            token = token,
        )

        const val FORMAT_VERSION = 1
    }
}
