package com.github.catlina.data.cache

import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** [JsonStore] 的落盘 / 原子写 / 容错读取测试。 */
class JsonStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Serializable
    data class Payload(val id: Int = 0, val name: String = "", val tags: List<String> = emptyList())

    @Test
    fun `写入后可原样读回`() {
        val file = File(tmp.root, "a/b/payload.json")
        val value = Payload(7, "catlina", listOf("x", "y"))
        assertTrue(JsonStore.write(file, value))
        assertTrue(file.isFile)
        assertEquals(value, JsonStore.read<Payload>(file))
    }

    @Test
    fun `读取不存在的文件返回 null 不抛异常`() {
        val file = File(tmp.root, "nope/missing.json")
        assertNull(JsonStore.read<Payload>(file))
        assertNull(JsonStore.read<Payload>(tmp.root))
    }

    @Test
    fun `损坏的 JSON 返回 null 不抛异常`() {
        val file = File(tmp.root, "broken.json")
        file.writeText("{ this is not json ")
        assertNull(JsonStore.read<Payload>(file))

        file.writeText("")
        assertNull(JsonStore.read<Payload>(file))

        // 结构不兼容（字段类型不符）
        file.writeText("""{"id":"not-a-number","name":123}""")
        assertNull(JsonStore.read<Payload>(file))
    }

    @Test
    fun `未知字段被忽略而不是失败`() {
        val file = File(tmp.root, "extra.json")
        file.writeText("""{"id":1,"name":"n","tags":[],"unknownField":{"a":1}}""")
        val value = JsonStore.read<Payload>(file)
        assertNotNull(value)
        assertEquals(1, value!!.id)
    }

    @Test
    fun `写入是原子的_不会残留 tmp 文件`() {
        val file = File(tmp.root, "atomic.json")
        assertTrue(JsonStore.write(file, Payload(1, "one")))
        val leftover = File(file.parentFile, file.name + JsonStore.TMP_SUFFIX)
        assertFalse("原子写应在 rename 后清理临时文件", leftover.exists())
        assertTrue(file.isFile)
    }

    @Test
    fun `重复写入覆盖旧内容且不留下 tmp`() {
        val file = File(tmp.root, "overwrite.json")
        assertTrue(JsonStore.write(file, Payload(1, "one")))
        assertTrue(JsonStore.write(file, Payload(2, "two")))
        val read = JsonStore.read<Payload>(file)
        assertEquals(2, read?.id)
        assertEquals("two", read?.name)
        assertFalse(File(file.parentFile, file.name + JsonStore.TMP_SUFFIX).exists())
    }

    @Test
    fun `写入时自动创建父目录`() {
        val file = File(tmp.root, "deep/deeper/deepest/x.json")
        assertTrue(JsonStore.write(file, Payload(1, "a")))
        assertTrue(file.parentFile.isDirectory)
        assertEquals("a", JsonStore.read<Payload>(file)?.name)
    }

    @Test
    fun `文本与二进制原子写`() {
        val textFile = File(tmp.root, "sub/readme.md")
        assertTrue(JsonStore.writeTextAtomic(textFile, "# hello\n中文内容"))
        assertEquals("# hello\n中文内容", JsonStore.readTextOrNull(textFile))

        val binFile = File(tmp.root, "sub/blob.bin")
        val bytes = byteArrayOf(1, 2, 3, 4, 5)
        assertTrue(JsonStore.writeBytesAtomic(binFile, bytes))
        assertArrayEqualsBytes(bytes, JsonStore.readBytesOrNull(binFile))
        assertFalse(File(binFile.parentFile, binFile.name + JsonStore.TMP_SUFFIX).exists())
    }

    private fun assertArrayEqualsBytes(expected: ByteArray, actual: ByteArray?) {
        assertNotNull(actual)
        assertEquals(expected.toList(), actual!!.toList())
    }

    @Test
    fun `delete 与残留 tmp 清理`() {
        val file = File(tmp.root, "t.json")
        JsonStore.write(file, Payload(1, "a"))
        val staleTmp = File(file.parentFile, file.name + JsonStore.TMP_SUFFIX)
        staleTmp.writeText("garbage")

        JsonStore.deleteStaleTmp(file)
        assertFalse(staleTmp.exists())

        assertTrue(JsonStore.delete(file))
        assertFalse(file.exists())
        // 删除不存在的文件视为成功
        assertTrue(JsonStore.delete(file))
    }

    @Test
    fun `写入后立即读到的一定是完整内容`() {
        // 模拟反复覆盖，读侧不应读到半截 JSON
        val file = File(tmp.root, "flip.json")
        repeat(50) { i ->
            assertTrue(JsonStore.write(file, Payload(i, "v$i")))
            val read = JsonStore.read<Payload>(file)
            assertNotNull("第 $i 次写入后读到损坏内容", read)
            assertEquals(i, read!!.id)
            assertEquals("v$i", read.name)
        }
    }
}
