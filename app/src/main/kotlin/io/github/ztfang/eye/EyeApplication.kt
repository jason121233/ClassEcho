package io.github.ztfang.eye

import android.app.Application
import android.content.Context
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import io.github.ztfang.eye.domain.model.BundledLlmRegistry
import io.github.ztfang.eye.domain.model.LocalLlmModel
import io.github.ztfang.eye.util.LocaleHelper

/**
 * 应用入口类。
 * 启用 Hilt 依赖注入框架，所有 @Inject 和 @Provides 在此初始化。
 */
@HiltAndroidApp
class EyeApplication : Application() {
    override fun attachBaseContext(base: Context) {
        // 读取保存的语言偏好，默认中文
        val prefs = base.getSharedPreferences("eye_opener_settings", Context.MODE_PRIVATE)
        val lang = prefs.getString("interface_language", "zh") ?: "zh"
        super.attachBaseContext(LocaleHelper.wrap(base, lang))
    }

    override fun onCreate() {
        super.onCreate()
        applySavedLocaleIfNeeded()
        registerBundledLlms()
    }

    /**
     * 覆盖安装、系统清理，或用户之前在系统「应用语言」里选过英文时，
     * AppCompat 的 per-app locale 会和 App 内保存的语言偏好不一致，界面会退回
     * 系统语言（底部 Tab 变成 Home / Chat / Settings）。这里不再只在空列表时补，
     * 而是只要和偏好不一致就强制对齐，保证升级后语言不漂移。
     */
    private fun applySavedLocaleIfNeeded() {
        runCatching {
            val prefs = getSharedPreferences("eye_opener_settings", Context.MODE_PRIVATE)
            val lang = prefs.getString("interface_language", "zh") ?: "zh"
            // 每次启动都对齐一次：覆盖安装后 AppCompat 的 per-app locale 可能是旧值，
            // 只比较 getApplicationLocales() 有时拿不到真实资源语言，界面会先闪英文。
            LocaleHelper.updateAppLocale(lang)
        }.onFailure { Log.w(TAG, "恢复界面语言失败：${it.message}") }
    }

    /**
     * 探测安装包里真正内置了哪些 GGUF。
     *
     * 必须在任何界面读取 [LocalLlmModel.bundled] 之前完成：全量版与精简版是同一个
     * applicationId，UI 不能靠编译期常量判断“内置”还是“要下载”，否则精简版会显示
     * “释放到本机”，点下去才发现资产不存在。
     */
    private fun registerBundledLlms() {
        val names =
            runCatching { assets.list("bundled-llm")?.toSet() ?: emptySet() }
                .getOrElse {
                    Log.w(TAG, "读取内置模型清单失败：${it.message}")
                    emptySet()
                }
        BundledLlmRegistry.initialize(names)
        Log.i(TAG, "内置本地模型：${if (names.isEmpty()) "无（全部走下载）" else names.joinToString()}")
    }

    private companion object {
        const val TAG = "EyeApplication"
    }
}
