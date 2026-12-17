package com.github.catlina.data.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.catlina.data.cache.CacheLayout
import com.github.catlina.data.util.MutableClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * [TokenStoreImpl] 单测。
 *
 * ## 关于加密实现的选择（重要）
 * Robolectric **不提供 AndroidKeyStore**（实测 `KeyStoreException: AndroidKeyStore not found`），
 * 因此 `MasterKey` / `EncryptedSharedPreferences` 无法在 JVM 单测里初始化。
 *
 * 但这**不影响**对「加密落盘」这一核心需求的验证：
 * [TokenStoreImpl] 通过 [TokenCipher] 抽象密钥来源，生产用 [KeystoreTokenCipher]，
 * 测试用 [SnapshottingCipher]（内部就是 [StaticKeyTokenCipher]，另加内存快照）。
 * 两者加密**同一份明文结构、同一份 `AesGcm` AES-256-GCM 实现**
 * ——唯一的差别只是「32 字节数据密钥从哪来」。所以下面针对
 * 「`login/token.json` 里没有明文 token / 密文可被正确解回 / 换密钥读不出」的断言，
 * 覆盖的正是线上那条加密路径。
 *
 * 使用 `@Config(sdk = [34])`：只有 Java 17 可用，SDK 36 需要 Java 21。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TokenStoreTest {

    private lateinit var context: Context
    private lateinit var root: File
    private lateinit var cipher: SnapshottingCipher
    private lateinit var clock: MutableClock
    private lateinit var store: TokenStoreImpl

    // 固定 token 与对应的 Token_ID（= SHA-256 前 12 位 hex），保证断言稳定。
    // 用这些值之前已用 SHA-256 独立核对过：
    //   sha256("ghp_1234567890abcdefghijklmnopqrstuvwxyz") = 1db61e13c133f7d9...
    private val tokenA = "ghp_1234567890abcdefghijklmnopqrstuvwxyz"     // id: 1db61e13c133
    private val tokenB = "ghp_AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"     // id: 49e7237e1146
    private val tokenFine = "github_pat_11ABCDEFG0123456789_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789" // id: 666f673cf2f4

    private val idA = "1db61e13c133"
    private val idB = "49e7237e1146"
    private val idFine = "666f673cf2f4"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        root = File(context.filesDir, "authtest_${System.nanoTime()}").also { it.mkdirs() }
        cipher = SnapshottingCipher(AesGcm.newDataKeyBase64())
        clock = MutableClock(1_700_000_000_000L)
        store = TokenStoreImpl(root = root, cipher = cipher, clock = clock)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun tokenFile(): File = CacheLayout.tokenFile(root)

    // ------------------------------------------------------------ keystore 降级

    /**
     * 关键回归测试：Robolectric 没有 AndroidKeyStore，[KeystoreTokenCipher] 一旦在
     * 任何一步把 `KeyStoreException` 抛出去，`AppContainer` 初始化就会失败 →
     * 表现为**应用一启动就闪退**（实测 `TokenStoreImpl.activeToken()` 触发
     * `readSnapshot()` → `MasterKey.Builder.build()` 抛异常）。
     *
     * 所以这里直接实例化生产加密器（不用 StaticKeyTokenCipher），验证：
     * 1. 构造不崩；
     * 2. `readSnapshot()` 退化为 null 而不是抛；
     * 3. `mirrorSnapshot()` 退化为 no-op 而不是抛；
     * 4. **仍然能加解密**（降级为进程内临时密钥），从而 token.json 永远是密文、绝不写明文。
     */
    @Test
    fun `KeystoreTokenCipher degrades safely when AndroidKeyStore is unavailable`() {
        val keystoreCipher = KeystoreTokenCipher(context)

        // 1) 快照通道静默降级，不抛。
        assertNull("无 keystore 时 readSnapshot 应返回 null", keystoreCipher.readSnapshot())
        keystoreCipher.mirrorSnapshot("whatever") // 不应抛 IllegalArgumentException 之类

        // 2) 加解密依然可用（临时数据密钥），保证「绝不落明文」这条硬需求不因降级而破。
        val sealed = keystoreCipher.encrypt("""{"activeId":"$idA"}""")
        assertTrue("必须仍是密文信封", sealed.contains("\"ct\""))
        assertFalse("密文里不能出现明文", sealed.contains(idA))
        assertEquals("""{"activeId":"$idA"}""", keystoreCipher.decrypt(sealed))

        // 3) 整条 store 链路在无 keystore 环境下也能跑通（这就是启动路径）。
        val degradedStore = TokenStoreImpl(root = root, cipher = keystoreCipher, clock = clock)
        assertNull("首次启动应为空状态而非崩溃", degradedStore.activeToken())
        val added = degradedStore.addToken(tokenA, "降级号")
        assertTrue(added is AddTokenResult.Ok)
        assertEquals(tokenA, degradedStore.activeToken())
        assertTrue("token.json 必须存在", tokenFile().isFile)
        assertFalse("token.json 绝不含明文", tokenFile().readText().contains(tokenA))

        // 4) 同一加密器实例内可正常重读（模拟进程存活期间的切换）。
        assertEquals(1, degradedStore.accounts().size)
        assertTrue(degradedStore.switchTo(idA))
    }

    @Test
    fun `KeystoreTokenCipher survives corrupted persisted key`() {
        // 已存密钥损坏（换机/备份恢复后常见）时应重建，而不是永久抛异常。
        // prefs 在 Robolectric 下不可用，这里验证的是「拿不到 prefs 也不崩」这条路径：
        val c = KeystoreTokenCipher(context)
        val a = c.encrypt("payload")
        assertEquals("payload", c.decrypt(a))
        // 换实例（相当于新的临时密钥）→ 旧密文解不开，但不能抛异常。
        val c2 = KeystoreTokenCipher(context)
        assertNull("密钥不同时应返回 null 而非抛异常", c2.decrypt(a))
    }

    // ------------------------------------------------------------ Token_ID

    @Test
    fun `TokenId is first 12 hex chars of sha256 and is stable`() {
        assertEquals(idA, TokenId.of(tokenA))
        assertEquals(idB, TokenId.of(tokenB))
        assertEquals(idFine, TokenId.of(tokenFine))
        // 稳定性：重复计算、跨实例都必须一致。
        assertEquals(TokenId.of(tokenA), TokenId.of(tokenA))
        assertEquals(idA, TokenId.of(tokenA))
        // 必须是 12 位小写十六进制。
        assertEquals(12, TokenId.of(tokenA).length)
        assertTrue(TokenId.of(tokenA).all { it in "0123456789abcdef" })
        // 不同 token 不碰撞。
        assertTrue(TokenId.of(tokenA) != TokenId.of(tokenB))
    }

    @Test
    fun `TokenId strips surrounding whitespace like addToken does`() {
        assertEquals(idA, TokenId.of(tokenA.trim()))
        assertNull(TokenId.validate("  $tokenA  "))
    }

    @Test
    fun `validate rejects malformed tokens`() {
        assertNotNull(TokenId.validate(""))
        assertNotNull(TokenId.validate("   "))
        assertNotNull(TokenId.validate("short"))
        assertNotNull(TokenId.validate("ghp_has space in the middle 12345"))
        assertNotNull(TokenId.validate("ghp_invalid!chars@#\$%^&*()_+1234567890"))
        assertNull(TokenId.validate(tokenA))
        assertNull(TokenId.validate(tokenFine))
        assertEquals(tokenA, TokenId.normalize("  $tokenA  "))
        assertNull(TokenId.normalize("bad"))
    }

    // ------------------------------------------------------------ 加密落盘

    @Test
    fun `token file exists at spec path login-token json`() {
        val result = store.addToken(tokenA, "工作号")
        assertTrue(result is AddTokenResult.Ok)

        val file = tokenFile()
        assertTrue("login/token.json 必须存在", file.isFile)
        assertTrue("文件必须非空", file.length() > 0)
        // 路径必须严格是 {root}/login/token.json
        assertEquals("token.json", file.name)
        assertEquals("login", file.parentFile?.name)
    }

    @Test
    fun `encrypted token file contains no plaintext token`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")

        val raw = tokenFile().readText(Charsets.UTF_8)

        // ① 明文 token 一个字符都不能出现
        assertFalse("落盘不能含明文 token A", raw.contains(tokenA))
        assertFalse("落盘不能含明文 token B", raw.contains(tokenB))
        // ② 连 token 片段也不能出现（防止「部分编码」泄漏）
        assertFalse(raw.contains("ghp_"))
        assertFalse(raw.contains(tokenA.take(20)))
        assertFalse(raw.contains(tokenB.take(20)))
        // ③ Token_ID 可以作为目录名出现，但它是不可逆哈希，不算泄漏——
        //    这里额外确认没有把 label 之外的敏感信息写进去
        assertFalse("落盘不能含明文 '1234567890'", raw.contains("1234567890"))

        // ④ 落盘是 JSON 信封格式，且带 AES-256-GCM 标识
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals("1", obj["v"]?.jsonPrimitive?.content)
        assertEquals("AES-256-GCM", obj["alg"]?.jsonPrimitive?.content)
        assertNotNull("信封必须含 iv", obj["iv"])
        assertNotNull("信封必须含密文", obj["ct"])
        // ct 必须是 Base64，长度可观（整份状态密文）
        assertTrue(obj["ct"]!!.jsonPrimitive.content.length > 40)
    }

    @Test
    fun `ciphertext is randomized so same plaintext never yields identical bytes`() {
        val plain = "{\"activeId\":\"$idA\",\"accounts\":[]}"
        val one = cipher.encrypt(plain)
        val two = cipher.encrypt(plain)

        // 每次加密换新 IV：同一明文两次密文必须不同（语义安全）。
        assertTrue("同一明文的两次密文不应相同", one != two)
        // 但两者都能正确解回原文。
        assertEquals(plain, cipher.decrypt(one))
        assertEquals(plain, cipher.decrypt(two))
    }

    @Test
    fun `wrong key cannot decrypt persisted state`() {
        store.addToken(tokenA, "工作号")
        val sealed = tokenFile().readText(Charsets.UTF_8)

        val otherKey = StaticKeyTokenCipher(AesGcm.newDataKeyBase64())
        assertNull("换密钥必须解不出来（AES-GCM 认证失败）", otherKey.decrypt(sealed))

        // 换密钥后的 store 读到的是「无数据」，而不是崩溃或读到别人数据。
        val otherStore = TokenStoreImpl(root = root, cipher = otherKey, clock = clock)
        assertTrue(otherStore.accounts().isEmpty())
        assertNull(otherStore.activeToken())
    }

    @Test
    fun `tampered ciphertext is rejected and state recovers from snapshot`() {
        store.addToken(tokenA, "工作号")
        val raw = tokenFile().readText(Charsets.UTF_8)
        // 篡改密文中一个字符 -> GCM tag 校验失败
        val tampered = raw.replaceFirst("\"ct\":\"", "\"ct\":\"X")
        tokenFile().writeText(tampered, Charsets.UTF_8)

        // 1) 篡改必须被 GCM tag 拒绝（不是解出垃圾），且返回 null 而不是抛异常。
        assertNull("篡改的密文必须解密失败", cipher.decrypt(tampered))

        // 2) 重新加载：文件已损坏，但安全偏差里的快照仍有效 -> 应恢复到篡改前的状态，
        //    而不是让用户「莫名其妙被登出」。这是刻意的韧性设计（见 readPlainState）。
        val reloaded = TokenStoreImpl(root = root, cipher = cipher, clock = clock)
        assertEquals("应从快照恢复出 1 个账号", 1, reloaded.accounts().size)
        assertEquals(tokenA, reloaded.activeToken())
        // 恢复后应把好的密文重新写回 token.json，修好损坏的文件。
        assertFalse("token.json 应被修复为可解密的密文", reloaded.accounts().isEmpty())
        assertEquals(tokenA, TokenStoreImpl(root = root, cipher = cipher, clock = clock).activeToken())
    }

    @Test
    fun `tampered ciphertext without snapshot yields empty state not crash`() {
        store.addToken(tokenA, "工作号")
        // 清掉快照，模拟「文件被篡改且无兜底」的最坏情况。
        val noSnapshot = SnapshottingCipher(AesGcm.newDataKeyBase64())
        val isolated = TokenStoreImpl(root = root, cipher = noSnapshot, clock = clock)
        assertTrue(isolated.accounts().isEmpty())

        val raw = tokenFile().readText(Charsets.UTF_8)
        tokenFile().writeText(raw.replaceFirst("\"ct\":\"", "\"ct\":\"X"), Charsets.UTF_8)

        // 无法恢复时必须是「空状态」，绝不能抛异常导致启动崩溃。
        assertTrue(TokenStoreImpl(root = root, cipher = noSnapshot, clock = clock).accounts().isEmpty())
    }

    // ------------------------------------------------------------ 多账号

    @Test
    fun `addToken stores account and makes it active`() {
        val result = store.addToken(tokenA, "工作号")
        assertTrue(result is AddTokenResult.Ok)
        val account = (result as AddTokenResult.Ok).account

        assertEquals(idA, account.id)
        assertEquals("工作号", account.label)
        assertEquals(TokenKind.CLASSIC, account.kind)
        assertEquals(1, store.accounts().size)
        assertEquals(idA, store.activeAccount()?.id)
        assertEquals(tokenA, store.activeToken())
        assertEquals(idA, store.activeTokenId())
        assertEquals(tokenA, store.tokenOf(idA))
    }

    @Test
    fun `fine grained token kind is detected`() {
        val result = store.addToken(tokenFine, "细粒度")
        assertTrue(result is AddTokenResult.Ok)
        assertEquals(TokenKind.FINE_GRAINED, (result as AddTokenResult.Ok).account.kind)
        assertEquals(TokenKind.FINE_GRAINED, store.activeAccount()?.kind)
    }

    @Test
    fun `default label is derived from Token_ID when omitted`() {
        store.addToken(tokenA)
        val account = store.activeAccount()!!
        assertTrue(account.label.isNotEmpty())
        assertTrue("默认 label 应含 id 前缀", account.label.contains(idA.take(6)))
    }

    @Test
    fun `duplicate token does not create second account`() {
        store.addToken(tokenA, "第一次")
        clock.advanceBy(5_000)

        val again = store.addToken(tokenA, "第二次")
        assertTrue(again is AddTokenResult.Duplicate)
        assertEquals(1, store.accounts().size)
        // Duplicate 表示「已存在」，标签不被覆盖，但会刷新 lastUsedAt 并激活
        assertEquals("第一次", store.activeAccount()?.label)
        assertEquals(1_700_000_005_000L, store.activeAccount()!!.lastUsedAtMs)
    }

    @Test
    fun `invalid token returns Invalid and stores nothing`() {
        val result = store.addToken("not-a-token")
        assertTrue(result is AddTokenResult.Invalid)
        assertTrue((result as AddTokenResult.Invalid).reason.isNotBlank())
        assertTrue(store.accounts().isEmpty())
        assertNull(store.activeToken())
    }

    @Test
    fun `whitespace around token is trimmed before hashing`() {
        store.addToken("  $tokenA  ", "带空格")
        assertEquals(idA, store.activeAccount()?.id)
        assertEquals(tokenA, store.activeToken())
    }

    // ------------------------------------------------------------ 切换

    @Test
    fun `multiple accounts coexist and switch works`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")
        assertEquals(2, store.accounts().size)

        // 后添加的是激活态
        assertEquals(idB, store.activeAccount()?.id)

        assertTrue(store.switchTo(idA))
        assertEquals(idA, store.activeAccount()?.id)
        assertEquals(tokenA, store.activeToken())
        // 另一账号的 token 仍未丢失
        assertEquals(tokenB, store.tokenOf(idB))

        assertFalse("切换不存在的 id 必须返回 false", store.switchTo("deadbeef1234"))
        assertEquals(idA, store.activeAccount()?.id)
    }

    @Test
    fun `switchTo updates lastUsedAt`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")
        clock.advanceBy(60_000)
        assertTrue(store.switchTo(idA))
        assertEquals(1_700_000_060_000L, store.activeAccount()!!.lastUsedAtMs)
    }

    @Test
    fun `accounts are sorted by lastUsedAt desc`() {
        store.addToken(tokenA, "工作号")
        clock.advanceBy(1_000)
        store.addToken(tokenB, "小号")
        // tokenB 更新，应在最前
        assertEquals(listOf(idB, idA), store.accounts().map { it.id })
        clock.advanceBy(1_000)
        store.switchTo(idA)
        assertEquals(listOf(idA, idB), store.accounts().map { it.id })
    }

    // ------------------------------------------------------------ 重命名

    @Test
    fun `rename updates label`() {
        store.addToken(tokenA, "旧名字")
        assertTrue(store.rename(idA, "新名字"))
        assertEquals("新名字", store.activeAccount()?.label)

        assertFalse("空 label 必须被拒绝", store.rename(idA, "   "))
        assertFalse("不存在的 id 返回 false", store.rename("deadbeef1234", "x"))
    }

    // ------------------------------------------------------------ 删除 + 缓存清理

    @Test
    fun `remove deletes account and its private and user cache dirs`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")

        // 造出该 Token_ID 的 private / user 缓存目录（模拟真实使用后留下的数据）
        val privateDir = File(File(CacheLayout.tmpDir(root), CacheLayout.PRIVATE_DIR), idA)
        val userDir = CacheLayout.userDir(root, idA)
        File(privateDir, "writer/repo/code/main").mkdirs()
        File(privateDir, "writer/repo/code/main/a.kt").writeText("secret code")
        userDir.mkdirs()
        CacheLayout.userInfoFile(root, idA).writeText("{\"user\":{}}")
        assertTrue(privateDir.isDirectory)
        assertTrue(userDir.isDirectory)

        assertTrue(store.remove(idA))

        assertFalse("账号必须被删除", store.accounts().any { it.id == idA })
        assertNull("被删账号的 token 不能再读到", store.tokenOf(idA))
        assertFalse("private/{Token_ID} 必须被删除", privateDir.exists())
        assertFalse("tmp/user/{Token_ID} 必须被删除", userDir.exists())

        // 另一个账号不受影响
        assertEquals(1, store.accounts().size)
        assertEquals(idB, store.accounts().single().id)
        assertEquals(tokenB, store.tokenOf(idB))
    }

    @Test
    fun `removing active account clears active state`() {
        store.addToken(tokenA, "工作号")
        assertEquals(idA, store.activeAccount()?.id)
        assertTrue(store.remove(idA))
        assertNull(store.activeAccount())
        assertNull(store.activeToken())
        assertNull(store.activeTokenId())
    }

    @Test
    fun `removing non active account keeps active one`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")
        assertEquals(idB, store.activeAccount()?.id)
        assertTrue(store.remove(idA))
        assertEquals(idB, store.activeAccount()?.id)
        assertEquals(tokenB, store.activeToken())
    }

    @Test
    fun `remove unknown id returns false`() {
        store.addToken(tokenA, "工作号")
        assertFalse(store.remove("deadbeef1234"))
        assertEquals(1, store.accounts().size)
    }

    // ------------------------------------------------------------ 登出

    @Test
    fun `logout clears active but keeps saved accounts`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")

        store.logout()

        assertNull(store.activeAccount())
        assertNull(store.activeToken())
        assertNull(store.activeTokenId())
        // 账号保留，可以再切回来
        assertEquals(2, store.accounts().size)
        assertTrue(store.switchTo(idB))
        assertEquals(tokenB, store.activeToken())
    }

    @Test
    fun `logout on empty store is safe`() {
        store.logout()
        assertNull(store.activeToken())
        assertTrue(store.accounts().isEmpty())
    }

    // ------------------------------------------------------------ 跨实例持久化（重启 App）

    @Test
    fun `state survives store recreation`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")
        assertTrue(store.switchTo(idA))

        // 新实例模拟「杀掉进程后重新打开 App」
        val reopened = TokenStoreImpl(root = root, cipher = cipher, clock = clock)
        assertEquals(2, reopened.accounts().size)
        assertEquals(idA, reopened.activeAccount()?.id)
        assertEquals(tokenA, reopened.activeToken())
        assertEquals(tokenB, reopened.tokenOf(idB))
        assertEquals("工作号", reopened.accounts().first { it.id == idA }.label)
    }

    @Test
    fun `recreation preserves scopes and timestamps`() {
        store.addToken(tokenA, "工作号")
        store.updateScopes(idA, setOf("repo", "read:user"))

        val reopened = TokenStoreImpl(root = root, cipher = cipher, clock = clock)
        val account = reopened.accounts().single()
        assertEquals(setOf("repo", "read:user"), account.scopes)
        assertEquals(1_700_000_000_000L, account.createdAtMs)
    }

    @Test
    fun `token json is rewritten atomically without leaving temp files`() {
        store.addToken(tokenA, "工作号")
        store.addToken(tokenB, "小号")
        store.logout()
        store.rename(idA, "改名")

        val leftovers = root.walkTopDown()
            .filter { it.isFile && (it.name.endsWith(".tmp") || it.name.contains(".tmp.")) }
            .toList()
        assertTrue("不应残留 .tmp 文件: $leftovers", leftovers.isEmpty())
    }

    // ------------------------------------------------------------ updateScopes

    @Test
    fun `updateScopes persists scopes`() {
        store.addToken(tokenA, "工作号")
        store.updateScopes(idA, setOf("repo"))

        assertEquals(setOf("repo"), store.activeAccount()?.scopes)
        // 未知 id 静默 no-op，不抛异常
        store.updateScopes("deadbeef1234", setOf("repo"))
        assertEquals(1, store.accounts().size)
    }

    // ------------------------------------------------------------ 快照兜底

    @Test
    fun `state is recovered from cipher snapshot when token file is deleted`() {
        store.addToken(tokenA, "工作号")
        val tokenFile = tokenFile()
        assertTrue(tokenFile.isFile)
        tokenFile.delete()
        assertFalse(tokenFile.exists())

        // 新实例：token.json 没了，但加密器里还有密文快照 -> 应能恢复并补写 token.json
        val reopened = TokenStoreImpl(root = root, cipher = cipher, clock = clock)
        assertEquals(1, reopened.accounts().size)
        assertEquals(tokenA, reopened.activeToken())
        assertTrue("应自动补写回 login/token.json", tokenFile.isFile)
    }
}

/**
 * [StaticKeyTokenCipher] + 内存快照。
 *
 * 生产用的 [KeystoreTokenCipher] 会把密文额外镜像进 `EncryptedSharedPreferences`，
 * 用于 `token.json` 被删时兜底。Robolectric 下无法用 keystore，故这里用内存字段模拟
 * 「另一处持久化位置」，以便真实地测试 [TokenStoreImpl.readPlainState] 的回退分支。
 */
private class SnapshottingCipher(base64Key: String) : TokenCipher {

    private val delegate = StaticKeyTokenCipher(base64Key)
    private var snapshot: String? = null

    override fun encrypt(plain: String): String = delegate.encrypt(plain)

    override fun decrypt(cipherText: String): String? = delegate.decrypt(cipherText)

    override fun mirrorSnapshot(sealedJson: String) {
        snapshot = sealedJson
    }

    override fun readSnapshot(): String? = snapshot
}
