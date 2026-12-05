package io.github.ztfang.eye.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 扩展知识包的枚举元数据完整性测试，防止新增学科时漏字段或重复 id。 */
class KnowledgePackTest {
    @Test
    fun `ids and file names are unique`() {
        assertEquals(
            KnowledgePack.entries.size,
            KnowledgePack.entries.map { it.id }.distinct().size,
        )
        assertEquals(
            KnowledgePack.entries.size,
            KnowledgePack.entries.map { it.fileName }.distinct().size,
        )
    }

    @Test
    fun `every pack has display metadata and positive count`() {
        KnowledgePack.entries.forEach { pack ->
            assertTrue("${pack.id} 缺少显示名", pack.displayName.isNotBlank())
            assertTrue("${pack.id} 缺少描述", pack.description.isNotBlank())
            assertTrue("${pack.id} 条目数应为正", pack.entryCount > 0)
            assertTrue("${pack.id} 文件名应以 .json 结尾", pack.fileName.endsWith(".json"))
        }
    }

    @Test
    fun `all categories have at least one pack`() {
        val categories = KnowledgePack.entries.map { it.category }.toSet()
        assertEquals(KnowledgeCategory.entries.toSet(), categories)
    }
}
