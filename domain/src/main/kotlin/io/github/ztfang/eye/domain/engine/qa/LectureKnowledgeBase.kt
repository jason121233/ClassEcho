package io.github.ztfang.eye.domain.engine.qa

import io.github.ztfang.eye.domain.model.ImportedDocument
import io.github.ztfang.eye.domain.model.KnowledgeBaseStats
import io.github.ztfang.eye.domain.model.KnowledgeSnippet

/**
 * 课堂本地知识库。
 *
 * 基础版始终可用：内置学习条目 + 本堂课实时稿 + 用户导入的 txt/md 讲义。
 * 扩展知识包下载后由实现自动挂载，不改变调用方。
 */
interface LectureKnowledgeBase {
    /** 开始新课堂：清空上一节课的实时稿分块，保留内置条目/导入资料/扩展包。 */
    fun startSession()

    /** 写入一句 final 实时稿；实现内部按长度切块。 */
    fun appendTranscript(text: String)

    /** 导入纯文本讲义（UTF-8）。name 用于展示，重名会覆盖。 */
    fun importText(
        name: String,
        content: String,
    ): Result<Unit>

    fun deleteImported(name: String): Result<Unit>

    fun listImported(): List<ImportedDocument>

    /** 重新扫描已下载的扩展知识包（下载/删除后调用）。 */
    fun reloadPacks()

    fun stats(): KnowledgeBaseStats

    /** 按关键词/字符相关度取 top N，内部做中文 bigram + 英文分词。 */
    fun retrieve(
        query: String,
        limit: Int = 4,
    ): List<KnowledgeSnippet>
}
