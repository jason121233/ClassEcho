package io.github.ztfang.eye.domain.model

/** 一条检索到的知识片段。 */
data class KnowledgeSnippet(
    val title: String,
    val content: String,
    val source: String,
    val score: Float,
)

/** 用户导入的讲义文件（只记录展示信息，正文由知识库实现保管）。 */
data class ImportedDocument(
    val name: String,
    val chars: Int,
)

/** 知识库当前规模，用于设置页/模型页展示。 */
data class KnowledgeBaseStats(
    val builtinEntries: Int = 0,
    val sessionChunks: Int = 0,
    val importedDocuments: Int = 0,
    val packEntries: Int = 0,
    val totalChars: Int = 0,
)
