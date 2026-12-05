package io.github.ztfang.eye.desktop

import io.github.ztfang.eye.desktop.asr.DesktopAsrEngine
import io.github.ztfang.eye.desktop.asr.DesktopCloudTranscriber
import io.github.ztfang.eye.desktop.data.DesktopSessionRepository
import io.github.ztfang.eye.desktop.data.DesktopSettingsRepository
import io.github.ztfang.eye.desktop.session.ClassroomEngine
import io.github.ztfang.eye.domain.engine.translation.TranslationEngine
import io.github.ztfang.eye.domain.model.TranslationEngine as AppTranslationEngine
import io.github.ztfang.eye.domain.model.TranslationResult
import io.github.ztfang.eye.domain.usecase.qa.QuestionAnswerUseCase
import io.github.ztfang.eye.domain.usecase.summary.SummarizeLectureUseCase
import io.github.ztfang.eye.domain.usecase.translation.TranslateUseCase
import io.github.ztfang.eye.engine.qa.LlmQuestionAnswerEngine
import io.github.ztfang.eye.engine.summary.LlmSummaryEngine
import io.github.ztfang.eye.engine.translation.cloud.AzureTranslationEngine
import io.github.ztfang.eye.engine.translation.cloud.BaiduTranslationEngine
import io.github.ztfang.eye.engine.translation.cloud.CloudTranslationEngine
import io.github.ztfang.eye.engine.translation.cloud.DeepLTranslationEngine
import io.github.ztfang.eye.engine.translation.cloud.GoogleCloudTranslationEngine
import io.github.ztfang.eye.engine.translation.cloud.PapagoTranslationEngine
import io.github.ztfang.eye.engine.translation.llm.LLMClient
import io.github.ztfang.eye.engine.translation.llm.LLMTranslationEngine
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 桌面版依赖容器（替代 Hilt）。
 *
 * 复用安卓版的 LLMClient / 云端翻译 / 提问判定 / 总结 / 翻译路由，
 * 只替换 Android 专属的音频、存储与 UI。
 */
class AppContainer {
    val settings = DesktopSettingsRepository(AppPaths.settingsFile)
    val sessions = DesktopSessionRepository(AppPaths.databaseFile)

    val http: OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()

    val llmClient = LLMClient(settings, http)

    val qaEngine = LlmQuestionAnswerEngine(llmClient)
    val qaUseCase = QuestionAnswerUseCase(qaEngine)

    val summarizer = SummarizeLectureUseCase(LlmSummaryEngine(llmClient))
    val transcriber = DesktopCloudTranscriber(settings, http)

    private val cloudTranslation =
        CloudTranslationEngine(
            settings,
            PapagoTranslationEngine(http),
            BaiduTranslationEngine(http),
            DeepLTranslationEngine(http),
            AzureTranslationEngine(http),
            GoogleCloudTranslationEngine(http),
        )

    private val aiTranslation = LLMTranslationEngine(llmClient, settings)

    /**
     * Windows 桌面版暂未内置离线 NMT 模型（安卓用的 ML Kit 是 Google Play 服务专属）。
     * 选择“本地翻译”时给出明确提示，而不是静默失败或伪造译文。
     */
    private val localTranslation =
        object : TranslationEngine {
            override val supportedEngine: AppTranslationEngine = AppTranslationEngine.LOCAL

            override fun supportsLanguage(source: String, target: String): Boolean = false

            override suspend fun translate(
                text: String,
                sourceLanguage: String,
                targetLanguage: String,
            ): Result<TranslationResult> =
                Result.failure(
                    UnsupportedOperationException(
                        "Windows 版暂未内置离线翻译模型，请在 设置 → 翻译 中选择「AI」或「云端」",
                    ),
                )

            override suspend fun release() = Unit
        }

    val translateUseCase =
        TranslateUseCase(
            mapOf(
                AppTranslationEngine.LOCAL to localTranslation,
                AppTranslationEngine.CLOUD to cloudTranslation,
                AppTranslationEngine.AI to aiTranslation,
            ),
        )

    val asr = DesktopAsrEngine()

    val classroom =
        ClassroomEngine(
            settings = settings,
            sessions = sessions,
            asr = asr,
            qa = qaUseCase,
            translate = translateUseCase,
            summarizer = summarizer,
            transcriber = transcriber,
        )

    companion object {
        val instance: AppContainer by lazy { AppContainer() }
    }
}
