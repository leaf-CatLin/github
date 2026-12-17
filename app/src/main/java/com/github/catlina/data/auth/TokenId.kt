package com.github.catlina.data.auth

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Token_ID 与 token 校验。
 *
 * `Token_ID = SHA-256(明文 token) 前 12 位十六进制` —— 同时作为账号 ID 与缓存目录名，
 * 因此任何落盘位置都不需要出现明文 token。
 */
object TokenId {

    /** 取前 12 位十六进制（48 bit），碰撞概率对个人账号规模完全可忽略。 */
    const val LENGTH = 12

    private val HEX = "0123456789abcdef".toCharArray()

    /** 计算 Token_ID；调用方需自行保证 token 已 trim。 */
    fun of(rawToken: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawToken.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(LENGTH)
        for (i in 0 until LENGTH / 2) {
            val b = digest[i].toInt() and 0xFF
            sb.append(HEX[b ushr 4]).append(HEX[b and 0x0F])
        }
        return sb.toString()
    }

    /** GitHub token 允许的字符集：大小写字母、数字、下划线。 */
    private fun isTokenChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_'

    /**
     * 校验并规范化 token。
     * @return 合法返回 trim 后的 token；非法返回 `null`。具体原因用 [validate] 获取。
     */
    fun normalize(raw: String): String? =
        if (validate(raw) == null) raw.trim() else null

    /** @return 错误原因；合法返回 null。 */
    fun validate(raw: String): String? {
        val token = raw.trim()
        return when {
            token.isEmpty() -> "Token 不能为空"
            token.any { it.isWhitespace() } -> "Token 不能包含空白字符"
            token.length < 20 -> "Token 长度不正确（至少 20 个字符）"
            token.length > 255 -> "Token 过长"
            !token.all(::isTokenChar) -> "Token 含非法字符"
            else -> null
        }
    }
}

/**
 * auth 层内部的文件工具：原子写（先写 .tmp 再替换），读失败返回 null 不抛异常。
 *
 * 说明：`File.renameTo` 在 Windows 上不能覆盖已存在文件，所以这里优先用
 * `Files.move(..., REPLACE_EXISTING[, ATOMIC_MOVE])`，失败再退回「删除 + rename」。
 */
internal object AuthFiles {

    fun readText(file: File): String? = try {
        if (file.isFile && file.length() > 0) file.readText(Charsets.UTF_8) else null
    } catch (t: Throwable) {
        null
    }

    fun writeTextAtomic(file: File, text: String) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (t: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (t: Throwable) {
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun deleteRecursively(file: File?): Boolean {
        if (file == null || !file.exists()) return false
        return try {
            file.deleteRecursively()
        } catch (t: Throwable) {
            false
        }
    }
}
