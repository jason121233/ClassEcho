package io.github.ztfang.eye.desktop.data

import com.google.gson.GsonBuilder
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.util.Base64

/**
 * Windows DPAPI 加密：等价于安卓版用 Keystore 加密 API Key。
 * 密文只能被当前 Windows 用户解开，复制到别的机器/账户无法解密。
 */
object SecureStore {
    private const val PLAIN_PREFIX = "plain:"

    fun encrypt(plain: String): String {
        if (plain.isBlank()) return ""
        return try {
            val data = Crypt32Util.cryptProtectData(plain.toByteArray(Charsets.UTF_8))
            "dpapi:" + Base64.getEncoder().encodeToString(data)
        } catch (e: Throwable) {
            // 极端情况下（非 Windows / DPAPI 不可用）退回明文标记，保证功能不中断
            PLAIN_PREFIX + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))
        }
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank()) return ""
        return try {
            when {
                stored.startsWith("dpapi:") -> {
                    val bytes = Base64.getDecoder().decode(stored.removePrefix("dpapi:"))
                    String(Crypt32Util.cryptUnprotectData(bytes), Charsets.UTF_8)
                }
                stored.startsWith(PLAIN_PREFIX) -> {
                    String(Base64.getDecoder().decode(stored.removePrefix(PLAIN_PREFIX)), Charsets.UTF_8)
                }
                else -> stored
            }
        } catch (_: Throwable) {
            ""
        }
    }
}

/** 与安卓 DataStore 对应的设置快照；Key 字段落盘时是密文。 */
data class SettingsData(
    val displayMode: String = "BILINGUAL",
    val overlayX: Int = 0,
    val overlayY: Int = 0,
    val overlayWidth: Int = 0,
    val overlayHeight: Int = 0,
    val sourceLanguage: String = "en",
    val targetLanguage: String = "zh",
    val translationEngine: String = "AI",
    val cloudTranslationProvider: String = "PAPAGO",
    val cloudTranslationApiKeyEnc: String = "",
    val openAiKeyEnc: String = "",
    val claudeKeyEnc: String = "",
    val openAiKeyProvider: String = "",
    val accentColorIndex: Int = 5,
    val backgroundTransparency: Float = 1f,
    val fontSize: Float = 16f,
    val audioSource: Int = 0,
    val llmUrl: String = "",
    val llmModel: String = "",
    val llmProvider: String = "OPEN_AI",
    val aiBackend: String = "CLOUD",
    val localLlmModelId: String = "",
    val localCloudFallbackEnabled: Boolean = true,
    val localFallbackThreshold: Float = 0.55f,
    val localAsrCorrectionEnabled: Boolean = true,
    val sharedApiScopes: String = "",
    val cloudAsrBaseUrl: String = "https://api.openai.com/v1",
    val cloudAsrApiKeyEnc: String = "",
    val cloudAsrModel: String = "whisper-1",
    val defaultCourseName: String = "",
    val keepAudioByDefault: Boolean = true,
    val showOnboarding: Boolean = true,
    val interfaceLanguage: String = "zh",
    val micDevice: String = "",
)

/** JSON 文件版设置仓库（%LOCALAPPDATA%\ClassEcho\settings.json）。 */
class SettingsStore(
    private val file: File,
) {
    private val gson = GsonBuilder().setPrettyPrinting().create()

    val data: SettingsData = load()

    private fun load(): SettingsData =
        try {
            if (file.isFile) {
                gson.fromJson(file.readText(Charsets.UTF_8), SettingsData::class.java) ?: SettingsData()
            } else {
                SettingsData()
            }
        } catch (_: Exception) {
            SettingsData()
        }

    @Synchronized
    fun save(value: SettingsData) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(gson.toJson(value), Charsets.UTF_8)
        try {
            java.nio.file.Files.move(
                tmp.toPath(),
                file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            file.writeText(gson.toJson(value), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
