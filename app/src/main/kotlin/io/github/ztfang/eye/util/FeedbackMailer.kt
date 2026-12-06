package io.github.ztfang.eye.util

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.github.ztfang.eye.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 意见反馈：把用户输入 + 设备信息 + 最近崩溃摘要拼成一封邮件，
 * 交给系统邮件客户端预填收件人/主题/正文，用户确认后自己发出。
 *
 * 为什么不内置 SMTP：QQ 邮箱 SMTP 需要授权码，而 APK 是公开分发的，
 * 授权码写进包里等于公开，被拿去群发只能自认。走 ACTION_SENDTO 零密钥、
 * 也符合“用户知情后才发信”的隐私习惯。
 *
 * 收件人来自 BuildConfig.FEEDBACK_TO（由本地 feedback.properties 注入，不进仓库）。
 */
object FeedbackMailer {
    /** 正文上限，避免 mailto: 链接过长被客户端截断 */
    const val MAX_USER_TEXT = 2000

    /** 展示用收件邮箱；为空表示没注入，退回「复制到剪贴板」通道 */
    fun address(): String = BuildConfig.FEEDBACK_TO.trim()

    fun subject(): String =
        "[ClassEcho 反馈] v${BuildConfig.VERSION_NAME} · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"

    fun buildBody(
        context: Context,
        userText: String,
        contact: String,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("【问题描述】")
        sb.appendLine(userText.trim().ifBlank { "（未填写）" }.take(MAX_USER_TEXT))
        sb.appendLine()
        if (contact.isNotBlank()) {
            sb.appendLine("【联系方式】")
            sb.appendLine(contact.trim().take(120))
            sb.appendLine()
        }
        sb.appendLine("---------- 以下信息由 App 自动附带 ----------")
        sb.appendLine("App：ClassEcho ${BuildConfig.VERSION_NAME}（versionCode ${BuildConfig.VERSION_CODE}）")
        sb.appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL}")
        sb.appendLine("系统：Android ${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）")
        sb.appendLine("ABI：${Build.SUPPORTED_ABIS.joinToString(", ")}")
        sb.appendLine("时间：${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())}")
        sb.appendLine("包名：${context.packageName}")
        val crash = crashDigest()
        if (crash.isNotBlank()) {
            sb.appendLine()
            sb.appendLine("【最近崩溃日志（截断）】")
            sb.appendLine(crash)
        }
        return sb.toString()
    }

    /**
     * 打开系统邮件客户端并预填。
     * @return false 表示设备上没有能处理 mailto: 的客户端
     */
    fun openMailApp(
        context: Context,
        body: String,
    ): Boolean {
        val to = BuildConfig.FEEDBACK_TO.trim()
        val uri = Uri.parse(if (to.isBlank()) "mailto:" else "mailto:${Uri.encode(to)}")
        val intent =
            Intent(Intent.ACTION_SENDTO, uri).apply {
                putExtra(Intent.EXTRA_SUBJECT, subject())
                putExtra(Intent.EXTRA_TEXT, body)
                if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /**
     * 备用通道：手机没配邮箱时，把整段反馈放进剪贴板，
     * 用户粘到 QQ / 微信里发过来即可，不需要任何第三方问卷。
     */
    fun copyToClipboard(
        context: Context,
        text: String,
    ): Boolean =
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("ClassEcho 反馈", text))
            true
        }.getOrDefault(false)

    /**
     * 只读取本应用的崩溃缓冲区。Android 10+ 已限制跨应用 logcat，
     * 拿到的必然是本进程自己的记录，不会牵扯用户其他 App 的隐私。
     */
    private fun crashDigest(): String =
        runCatching {
            val process =
                ProcessBuilder("logcat", "-b", "crash", "-d", "-t", "120")
                    .redirectErrorStream(true)
                    .start()
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            text.trim().takeLast(2500)
        }.getOrDefault("")
}
