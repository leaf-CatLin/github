package com.github.catlina.data.cache

import java.io.File
import java.io.FileOutputStream
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json
import kotlinx.serialization.serializer

/**
 * 通用 JSON 落盘工具（kotlinx.serialization）。
 *
 * 两个硬性约定（对应任务需求）：
 * 1. **原子写**：先写 `xxx.tmp`，成功后再 rename 覆盖目标文件。
 *    - POSIX（Android/Linux）上 rename 是原子的，直接替换；
 *    - Windows JVM（单元测试跑在宿主机）上 `File.renameTo` 在目标已存在时会失败，
 *      因此退化为「删目标 -> rename」，此时不是严格原子，但**读侧永远看不到写了一半的文件**
 *      （读到的要么是旧文件，要么是完整新文件，或短暂缺失），足以满足缓存场景。
 * 2. **读失败不抛**：文件不存在 / 内容损坏 / 解码异常一律返回 `null`，由上层决定是否重新拉取。
 *    缓存层的原则是「缓存坏了当没缓存」，绝不能因为缓存问题让 App 崩溃。
 *
 * 注意：`JsonStore` 只负责「一个文件 <-> 一个对象」，不理解 TTL / 目录规格，
 * 那是 [CacheEntry] 与 [RepoCache] 的职责。
 */
object JsonStore {

    /** 原子写临时文件后缀：`xxx.json` -> `xxx.json.tmp`。 */
    const val TMP_SUFFIX = ".tmp"

    /** 全局解码配置：GitHub 字段可能为 null / 多字段 / 类型不符，尽量宽容。 */
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
        prettyPrint = false
    }

    /** 串行化所有写入，避免并发写同一目标时临时文件互相覆盖。 */
    private val writeLock = Any()

    // ---------- 读 ----------

    /** 读取并反序列化；任何失败（不存在 / 损坏 / 不兼容）返回 null，绝不抛异常。 */
    fun <T> read(file: File, deserializer: DeserializationStrategy<T>): T? {
        val text = readTextOrNull(file) ?: return null
        return try {
            json.decodeFromString(deserializer, text)
        } catch (e: Exception) {
            // 损坏 / 结构不兼容 / 编码错误：当作没有缓存
            null
        }
    }

    /** reified 便捷读：`JsonStore.read<Issue>(file)`。 */
    inline fun <reified T> read(file: File): T? = read(file, serializer<T>())

    fun readTextOrNull(file: File): String? = try {
        if (!file.isFile) {
            null
        } else {
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) null else text
        }
    } catch (e: Exception) {
        null
    }

    fun readBytesOrNull(file: File): ByteArray? = try {
        if (!file.isFile) null else file.readBytes()
    } catch (e: Exception) {
        null
    }

    // ---------- 写 ----------

    /** 序列化并原子写入；返回是否成功。 */
    fun <T> write(file: File, serializer: SerializationStrategy<T>, value: T): Boolean {
        val text = try {
            json.encodeToString(serializer, value)
        } catch (e: Exception) {
            return false
        }
        return writeTextAtomic(file, text)
    }

    /** reified 便捷写：`JsonStore.write(file, issue)`。 */
    inline fun <reified T> write(file: File, value: T): Boolean = write(file, serializer<T>(), value)

    /** 文本原子写。 */
    fun writeTextAtomic(file: File, text: String): Boolean =
        writeBytesAtomic(file, text.toByteArray(Charsets.UTF_8))

    /**
     * 二进制原子写：写 `xxx.tmp` -> flush -> fsync -> rename。
     * 代码文件也走这条路径，保证 UI 永远不会读到半截源码。
     */
    fun writeBytesAtomic(file: File, bytes: ByteArray): Boolean = synchronized(writeLock) {
        var tmpFile: File? = null
        try {
            val parent = file.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs() && !parent.isDirectory) {
                return@synchronized false
            }
            val tmp = File(parent, file.name + TMP_SUFFIX)
            tmpFile = tmp
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            // POSIX：rename 直接覆盖，原子；Windows：目标存在时 rename 失败，需要先删。
            if (tmp.renameTo(file)) return@synchronized true
            if (file.exists() && !file.delete()) {
                tmp.delete()
                return@synchronized false
            }
            val renamed = tmp.renameTo(file)
            if (!renamed) tmp.delete()
            renamed
        } catch (e: Exception) {
            tmpFile?.delete()
            false
        }
    }

    /** 删除文件（失败不抛）。 */
    fun delete(file: File): Boolean = try {
        !file.exists() || file.delete()
    } catch (e: Exception) {
        false
    }

    /** 静默清理某文件可能遗留的 `.tmp`（上次写入中途被杀进程时会出现）。 */
    fun deleteStaleTmp(file: File) {
        val tmp = File(file.parentFile, file.name + TMP_SUFFIX)
        if (tmp.isFile) tmp.delete()
    }
}
