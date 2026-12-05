package io.github.ztfang.eye.engine.qa

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ztfang.eye.domain.engine.qa.LectureKnowledgeBase
import io.github.ztfang.eye.domain.model.ImportedDocument
import io.github.ztfang.eye.domain.model.KnowledgeBaseStats
import io.github.ztfang.eye.domain.model.KnowledgePack
import io.github.ztfang.eye.domain.model.KnowledgeSnippet
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * 基础版本地知识库。
 *
 * 组成：
 * 1. APK 内置的 `assets/knowledge/basic.json`（学习方法 + 各科高频结论）；
 * 2. 本堂课实时稿：final 行累积到约 420 字切一块，权重最高；
 * 3. 用户导入的 txt/md 讲义：落在 filesDir/local_ai/imports/；
 * 4. 可选下载的扩展知识包：落在 filesDir/local_ai/knowledge/ 下的 json 文件，启动/下载后自动挂载。
 *
 * 检索不依赖向量模型：中文按「单字 + 相邻双字」、英文按单词建 token，
 * 用 TF-IDF 思想打分。对课堂问答这种短查询够用，而且零额外内存。
 */
@Singleton
class LocalLectureKnowledgeBase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : LectureKnowledgeBase {
        private data class Entry(
            val title: String,
            val content: String,
            val source: String,
            val weight: Float,
        )

        private val lock = Any()
        private val sessionEntries = mutableListOf<Entry>()
        private val importedEntries = mutableListOf<Entry>()
        private val packEntries = mutableListOf<Entry>()
        private var basicEntries: List<Entry> = emptyList()
        private val sessionBuffer = StringBuilder()
        private var sessionChunkSeq = 0
        private var loaded = false

        private val importsDir: File get() = File(context.filesDir, "local_ai/imports")
        private val packsDir: File get() = File(context.filesDir, "local_ai/knowledge")

        private fun ensureLoaded() {
            synchronized(lock) {
                if (loaded) return
                basicEntries = loadBasic()
                importedEntries.clear()
                importedEntries += loadImported()
                packEntries.clear()
                packEntries += loadPacks()
                loaded = true
                Log.i(TAG, "知识库初始化：基础=${basicEntries.size} 导入=${importedEntries.size} 扩展=${packEntries.size}")
            }
        }

        override fun startSession() {
            ensureLoaded()
            synchronized(lock) {
                sessionEntries.clear()
                sessionBuffer.setLength(0)
                sessionChunkSeq = 0
            }
        }

        override fun appendTranscript(text: String) {
            val clean = text.trim()
            if (clean.isEmpty()) return
            ensureLoaded()
            synchronized(lock) {
                if (sessionBuffer.isNotEmpty()) sessionBuffer.append(' ')
                sessionBuffer.append(clean)
                while (sessionBuffer.length >= CHUNK_SIZE) {
                    val cut = findCut(sessionBuffer, CHUNK_SIZE)
                    val chunk = sessionBuffer.substring(0, cut).trim()
                    if (chunk.isNotEmpty()) {
                        sessionChunkSeq++
                        sessionEntries +=
                            Entry(
                                title = "本堂课 · 第${sessionChunkSeq}段",
                                content = chunk,
                                source = "本堂课",
                                weight = 1.45f,
                            )
                        // 只保留最近 240 块（约 10 万字），防止超长课堂无限吃内存。
                        while (sessionEntries.size > MAX_SESSION_CHUNKS) sessionEntries.removeAt(0)
                    }
                    sessionBuffer.delete(0, cut)
                }
            }
        }

        override fun importText(
            name: String,
            content: String,
        ): Result<Unit> =
            runCatching {
                val cleanName = safeName(name).ifBlank { "导入讲义" }
                val clean = content.trim()
                require(clean.isNotEmpty()) { "文件是空的" }
                require(clean.length <= MAX_IMPORT_CHARS) { "文件过大，请控制在 1MB 以内" }
                importsDir.mkdirs()
                File(importsDir, "$cleanName.txt").writeText(clean)
                synchronized(lock) {
                    importedEntries.clear()
                    importedEntries += loadImported()
                }
                Log.i(TAG, "导入讲义：$cleanName, ${clean.length} 字")
            }

        override fun deleteImported(name: String): Result<Unit> =
            runCatching {
                val cleanName = safeName(name)
                File(importsDir, "$cleanName.txt").delete()
                synchronized(lock) {
                    importedEntries.clear()
                    importedEntries += loadImported()
                }
            }

        override fun listImported(): List<ImportedDocument> {
            ensureLoaded()
            synchronized(lock) {
                return importedEntries
                    .groupBy { it.title.substringBefore(" · ") }
                    .map { (title, entries) ->
                        ImportedDocument(title, entries.sumOf { it.content.length })
                    }.sortedBy { it.name }
            }
        }

        override fun reloadPacks() {
            ensureLoaded()
            synchronized(lock) {
                packEntries.clear()
                packEntries += loadPacks()
            }
            Log.i(TAG, "扩展知识包重载：${packEntries.size} 条")
        }

        override fun stats(): KnowledgeBaseStats {
            ensureLoaded()
            synchronized(lock) {
                val importedDocs = importedEntries.map { it.title.substringBefore(" · ") }.distinct().size
                return KnowledgeBaseStats(
                    builtinEntries = basicEntries.size,
                    sessionChunks = sessionEntries.size,
                    importedDocuments = importedDocs,
                    packEntries = packEntries.size,
                    totalChars =
                        basicEntries.sumOf { it.content.length } +
                            sessionEntries.sumOf { it.content.length } +
                            importedEntries.sumOf { it.content.length } +
                            packEntries.sumOf { it.content.length } +
                            sessionBuffer.length,
                )
            }
        }

        override fun retrieve(
            query: String,
            limit: Int,
        ): List<KnowledgeSnippet> {
            ensureLoaded()
            val q = query.trim()
            if (q.length < 2) return emptyList()
            val queryTokens = tokenize(q)
            if (queryTokens.isEmpty()) return emptyList()

            val entries =
                synchronized(lock) {
                    buildList {
                        addAll(sessionEntries)
                        addAll(importedEntries)
                        addAll(packEntries)
                        addAll(basicEntries)
                    }
                }
            if (entries.isEmpty()) return emptyList()

            val tokenWeights = queryTokens.groupingBy { it }.eachCount()
            val df = HashMap<String, Int>()
            val tokenized = entries.map { tokenize("${it.title} ${it.content}") }
            tokenized.forEach { tokens ->
                tokenWeights.keys.forEach { token ->
                    if (tokens.contains(token)) df[token] = (df[token] ?: 0) + 1
                }
            }

            val scored =
                entries.mapIndexedNotNull { index, entry ->
                    val tokens = tokenized[index]
                    if (tokens.isEmpty()) return@mapIndexedNotNull null
                    var score = 0f
                    tokenWeights.forEach { (token, count) ->
                        val tf = tokens.count { it == token }
                        if (tf > 0) {
                            val idf = ln((entries.size + 1.0) / ((df[token] ?: 0) + 1.0)).toFloat() + 1f
                            val base = if (token.length >= 2) 1.8f else 1f
                            score += base * count * (1f + ln(tf.toDouble()).toFloat()) * idf
                        }
                    }
                    if (score <= 0f) return@mapIndexedNotNull null
                    // 长文天然命中更多 token，做长度归一，避免整段讲义永远压过短条目。
                    score /= sqrt((entry.content.length / 120f) + 1f)
                    score *= entry.weight
                    KnowledgeSnippet(entry.title, entry.content, entry.source, score)
                }

            val selected = mutableListOf<KnowledgeSnippet>()
            val perSource = HashMap<String, Int>()
            for (item in scored.sortedByDescending { it.score }) {
                if (item.score < MIN_SCORE) continue
                val used = perSource[item.source] ?: 0
                if (used >= MAX_PER_SOURCE) continue
                selected += item
                perSource[item.source] = used + 1
                if (selected.size >= limit) break
            }
            if (selected.isNotEmpty()) {
                Log.d(TAG, "检索「${q.take(30)}」命中 ${selected.size} 条：" + selected.joinToString { "${it.source}/${it.title}=${"%.2f".format(it.score)}" })
            }
            return selected
        }

        private fun loadBasic(): List<Entry> =
            runCatching {
                val text = context.assets.open("knowledge/basic.json").bufferedReader().use { it.readText() }
                parseEntries(text, "基础")
            }.onFailure { Log.w(TAG, "内置知识库读取失败：${it.message}") }.getOrDefault(emptyList())

        private fun loadImported(): List<Entry> {
            val dir = importsDir
            if (!dir.isDirectory) return emptyList()
            return dir.listFiles { f -> f.isFile && f.extension.lowercase(Locale.ROOT) in setOf("txt", "md") }
                .orEmpty()
                .sortedBy { it.name }
                .flatMap { file ->
                    runCatching {
                        val body = file.readText()
                        chunkDocument(file.nameWithoutExtension, body, "导入", 1.25f)
                    }.getOrDefault(emptyList())
                }
        }

        private fun loadPacks(): List<Entry> {
            val dir = packsDir
            if (!dir.isDirectory) return emptyList()
            return dir.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }
                .orEmpty()
                .sortedBy { it.name }
                .flatMap { file ->
                    val id = file.nameWithoutExtension
                    val label = KnowledgePack.fromId(id)?.displayName ?: id
                    runCatching {
                        parseEntries(file.readText(), label)
                    }.onFailure { Log.w(TAG, "知识包解析失败 ${file.name}: ${it.message}") }
                        .getOrDefault(emptyList())
                }
        }

        private fun parseEntries(
            json: String,
            source: String,
        ): List<Entry> {
            val array =
                runCatching { JSONArray(json) }.getOrElse {
                    val obj = JSONObject(json)
                    obj.optJSONArray("entries") ?: JSONArray()
                }
            return buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val title = obj.optString("title").ifBlank { "条目 ${i + 1}" }
                    val content = obj.optString("content").ifBlank {
                        obj.optString("text").ifBlank { obj.optString("body") }
                    }.trim()
                    if (content.isEmpty()) continue
                    add(Entry(title.trim(), content, source, 1f))
                }
            }
        }

        private fun chunkDocument(
            title: String,
            body: String,
            source: String,
            weight: Float,
        ): List<Entry> {
            val clean = body.trim()
            if (clean.isEmpty()) return emptyList()
            if (clean.length <= CHUNK_SIZE) return listOf(Entry(title, clean, source, weight))
            val result = mutableListOf<Entry>()
            var start = 0
            var seq = 0
            while (start < clean.length) {
                val end = (start + CHUNK_SIZE).coerceAtMost(clean.length)
                var cut = end
                if (end < clean.length) {
                    val windowStart = (end - 80).coerceAtLeast(start + 1)
                    val window = clean.substring(windowStart, end)
                    val lastPunct = window.indexOfLast { it in SENTENCE_END }
                    if (lastPunct >= 0) cut = windowStart + lastPunct + 1
                }
                seq++
                result += Entry("$title · $seq", clean.substring(start, cut).trim(), source, weight)
                start = cut
            }
            return result
        }

        /** 从 [limit] 附近向前找句末标点，避免把一句话从中间切断。 */
        private fun findCut(
            buffer: CharSequence,
            limit: Int,
        ): Int {
            val end = limit.coerceAtMost(buffer.length)
            val windowStart = (end - 90).coerceAtLeast(1)
            for (i in end - 1 downTo windowStart) {
                if (buffer[i] in SENTENCE_END) return i + 1
            }
            return end
        }

        private fun safeName(name: String): String =
            name.trim()
                .replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_")
                .take(60)

        private fun tokenize(text: String): List<String> {
            val lower = text.lowercase(Locale.ROOT)
            val result = ArrayList<String>(lower.length)
            Regex("[a-z0-9_]+").findAll(lower).forEach { result += it.value }
            Regex("[\\u4e00-\\u9fff]+").findAll(lower).forEach { match ->
                val run = match.value
                for (i in run.indices) {
                    result += run[i].toString()
                    if (i + 1 < run.length) result += run.substring(i, i + 2)
                }
            }
            return result
        }

        private companion object {
            const val TAG = "LocalKnowledgeBase"
            const val CHUNK_SIZE = 420
            const val MAX_SESSION_CHUNKS = 240
            const val MAX_IMPORT_CHARS = 1_000_000
            const val MIN_SCORE = 0.9f
            const val MAX_PER_SOURCE = 2
            val SENTENCE_END = charArrayOf('。', '！', '？', '；', '.', '!', '?', ';', '\n')
        }
    }
