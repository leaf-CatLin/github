package com.github.catlina.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Token 落盘加密器。
 *
 * 设计目标（对应需求「加密保存 token，不落明文」）：
 * - 生产实现 [KeystoreTokenCipher]：数据密钥由 AndroidKeyStore 中的 `MasterKey(AES256_GCM)` 保护，
 *   并保存在 `EncryptedSharedPreferences` 里（即「用 keystore 加密过的密钥」）；
 *   真正加密 token 状态的是 AES-256-GCM 信封加密。
 * - 单测实现见 `TestTokenCipher`（同一个 [AesGcm] 实现，只是密钥直接注入）——
 *   因为 Robolectric 不提供 `AndroidKeyStore`（`KeyStoreException: AndroidKeyStore not found`），
 *   只有把「密钥来源」抽象出来，加密逻辑本身才能在 JVM 单测里被真实执行与断言。
 *
 * 加密算法细节：
 * - AES-256-GCM，12 字节随机 IV，128bit tag，每次加密都换新 IV；
 * - 落盘格式是 JSON 信封：`{"v":1,"alg":"AES-256-GCM","iv":"<b64>","ct":"<b64>"}`，
 *   既满足「token.json 是 JSON」，又保证整份内容是密文（不含任何明文 token）。
 */
interface TokenCipher {

    /** 明文 -> 可落盘密文（JSON 信封字符串）。 */
    fun encrypt(plain: String): String

    /** 密文 -> 明文；密文损坏 / 密钥不匹配时返回 null（绝不抛异常给上层崩溃）。 */
    fun decrypt(cipherText: String): String?

    /**
     * 可选：把整份密文快照同步写入安全偏好。
     * 生产实现用 `EncryptedSharedPreferences` 存密文串（满足需求里「EncryptedSharedPreferences 加密」）。
     * 默认空实现，便于测试与替换实现。
     */
    fun mirrorSnapshot(sealedJson: String) {}

    /** 读取安全偏好里的密文快照（token.json 丢失时的兜底）。 */
    fun readSnapshot(): String? = null
}

/** 一次 AES-GCM 加密后的 JSON 信封（落盘格式）。 */
@Serializable
internal data class SealedBlob(
    val v: Int = AesGcm.VERSION,
    val alg: String = AesGcm.ALG,
    val iv: String,
    val ct: String,
)

/**
 * AES-256-GCM 信封加密工具。生产与单测共用，保证被测试覆盖的正是线上同一份加密逻辑。
 *
 * 注意：这里的密钥**只存在于内存**，落盘由调用方（[TokenCipher] 实现）负责保护。
 */
object AesGcm {

    const val VERSION = 1
    const val ALG = "AES-256-GCM"

    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        // 必须为 true：SealedBlob 的 v/alg 都带默认值，若不编码默认值，
        // 落盘会变成只有 {"iv":..,"ct":..}，丢掉版本与算法标识（破坏信封格式契约）。
        encodeDefaults = true
    }
    private val rng = SecureRandom()

    /** 生成新的 256bit 数据密钥（Base64 存储形式）。 */
    fun newDataKeyBase64(): String {
        val key = ByteArray(KEY_BYTES).also { rng.nextBytes(it) }
        return Base64.getEncoder().encodeToString(key)
    }

    fun decodeKey(base64Key: String): ByteArray = Base64.getDecoder().decode(base64Key)

    fun seal(key: ByteArray, plain: String): String {
        require(key.size == KEY_BYTES) { "AES-256 需要 32 字节密钥，实际 ${key.size}" }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val blob = SealedBlob(
            iv = Base64.getEncoder().encodeToString(iv),
            ct = Base64.getEncoder().encodeToString(ct),
        )
        return json.encodeToString(SealedBlob.serializer(), blob)
    }

    fun open(key: ByteArray, sealedJson: String): String? = try {
        val blob = json.decodeFromString(SealedBlob.serializer(), sealedJson)
        val iv = Base64.getDecoder().decode(blob.iv)
        val ct = Base64.getDecoder().decode(blob.ct)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    } catch (t: Throwable) {
        // 密文损坏 / 密钥不匹配 / 被篡改：当作「没有可用数据」处理，不要让 App 崩溃。
        null
    }
}

/** 直接使用注入密钥的加密器（单测 / 迁移工具用）。 */
class StaticKeyTokenCipher(base64Key: String) : TokenCipher {

    private val key: ByteArray = AesGcm.decodeKey(base64Key)

    override fun encrypt(plain: String): String = AesGcm.seal(key, plain)

    override fun decrypt(cipherText: String): String? = AesGcm.open(key, cipherText)
}

/**
 * 生产用加密器：AndroidKeyStore 保护的密钥 + AES-256-GCM 数据加密。
 *
 * 密钥链：
 * 1. `MasterKey(AES256_GCM)` —— 不可导出的 AndroidKeyStore 主密钥；
 * 2. `EncryptedSharedPreferences`（key: AES256_SIV，value: AES256_GCM）—— 把随机数据密钥加密后存盘；
 * 3. 数据密钥（32 字节）—— 真正加密 token.json 内容，只存在于内存。
 *
 * 这样即使 `login/token.json` 被带走，没有本机 keystore 主密钥也无法解密。
 *
 * ## 不可用时的降级（fail-safe，很关键）
 * keystore 并非永远可用：Robolectric 单测没有 `AndroidKeyStore`；部分 OEM ROM、以及
 * 「备份恢复 / 换机迁移后 keyset 失效」都会让 `MasterKey` / `EncryptedSharedPreferences`
 * 构造抛 `KeyStoreException` / `InvalidKeyException`（Android 上非常有名的一类崩溃）。
 * 若让它往上抛，`AppContainer` 初始化时就会抛，表现为**一启动就闪退**，用户连登录页都看不到。
 *
 * 因此本类对 keystore 访问全部做了兜底，降级语义：
 * - [readSnapshot] / [mirrorSnapshot]：不抛异常，退化为 no-op（只是失去「文件删了也能恢复」这层冗余）；
 * - 数据密钥：拿不到持久密钥时改用**进程内临时密钥**，
 *   于是 `token.json` 依旧是密文（**绝不写明文**），只是重启后旧密文解不开 → 需要重新登录。
 * - 其余（无 keystore 的纯 JVM 单测）可注入 [StaticKeyTokenCipher]，不走本类。
 */
class KeystoreTokenCipher(context: Context) : TokenCipher {

    private val appContext: Context = context.applicationContext

    /**
     * keystore 不可用时为 `null`。用 lazy 保证「失败只尝试一次」，
     * 否则每次访问都会重新抛一次、白白重试。
     */
    private val prefs: SharedPreferences? by lazy { createPrefsOrNull() }

    /** 数据密钥：优先取持久化的那把；拿不到就退化成本进程临时密钥。 */
    private val dataKey: ByteArray by lazy { loadOrCreateDataKey() }

    private fun createPrefsOrNull(): SharedPreferences? = runCatching {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.onFailure {
        Log.w(TAG, "keystore 不可用，token 加解密降级为进程内临时密钥（不会写明文）", it)
    }.getOrNull()

    private fun loadOrCreateDataKey(): ByteArray {
        // 1) 有持久密钥就直接用；损坏则重建。
        val stored = prefs?.getString(KEY_DATA_KEY, null)
        if (stored != null) {
            runCatching { return AesGcm.decodeKey(stored) }
                .onFailure { Log.w(TAG, "已存数据密钥损坏，重新生成", it) }
        }
        // 2) 生成新密钥。prefs 可用则落盘（持久），不可用则是临时密钥（仅本进程有效）。
        val fresh = AesGcm.newDataKeyBase64()
        prefs?.edit()?.putString(KEY_DATA_KEY, fresh)?.apply()
        return AesGcm.decodeKey(fresh)
    }

    override fun encrypt(plain: String): String = AesGcm.seal(dataKey, plain)

    override fun decrypt(cipherText: String): String? = AesGcm.open(dataKey, cipherText)

    override fun mirrorSnapshot(sealedJson: String) {
        // 密文串落 EncryptedSharedPreferences（其 value 又被 keystore 密钥加密一层）。
        prefs?.edit()?.putString(KEY_SEALED_SNAPSHOT, sealedJson)?.apply()
    }

    override fun readSnapshot(): String? = prefs?.getString(KEY_SEALED_SNAPSHOT, null)

    private companion object {
        const val TAG = "KeystoreTokenCipher"
        const val PREFS_NAME = "catlina_token_store"
        const val KEY_DATA_KEY = "data_key"
        const val KEY_SEALED_SNAPSHOT = "sealed_state"
    }
}
