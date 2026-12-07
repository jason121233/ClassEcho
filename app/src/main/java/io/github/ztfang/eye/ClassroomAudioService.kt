package io.github.ztfang.eye

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.ztfang.eye.viewmodel.SubtitleManager
import javax.inject.Inject

/**
 * 全屏课堂的音频前台服务。
 *
 * 只负责把麦克风采集与 ASR 主循环保活，不再创建任何悬浮窗，也不申请悬浮窗权限。
 * 页面本身通过单例 SubtitleManager / ClassroomSessionManager 读取实时文本与答案。
 */
@AndroidEntryPoint
class ClassroomAudioService : Service() {
    @Inject lateinit var subtitleManager: SubtitleManager

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notification =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_echo)
                .setContentTitle("课堂回声")
                .setContentText("正在记录本节课")
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build()
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
        // startForeground 在以下情况会抛异常而不是返回 false：
        //  · Android 12+ 应用处于后台时启动（START_STICKY 被系统拉起、或页面已不可见）；
        //  · 麦克风权限在课堂暂停期间被用户在系统设置里撤掉（SecurityException）。
        // 以前这里直接崩掉整个进程，课堂文字全部丢失；现在改为放弃前台化并结束服务，
        // 由 LiveClassScreen 的“继续上课”重新拉起（那时会重新校验权限）。
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed, stop service: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
            return
        }
        acquireWakeLock()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // 课堂模式始终走麦克风；应用内声音只在普通字幕模式使用。
        val clearSubtitle = intent?.getBooleanExtra(EXTRA_CLEAR_SUBTITLE, true) ?: true
        subtitleManager.setOverlayActive(true)
        subtitleManager.startAudioProcessing(clearSubtitle = clearSubtitle)
        return START_STICKY
    }

    override fun onDestroy() {
        // 暂停也会走到这里：保留已上屏字幕，只断开麦克风。
        val preserve = preserveSubtitlesOnDestroy
        preserveSubtitlesOnDestroy = false
        subtitleManager.stopAudioProcessing(clearSubtitle = false)
        subtitleManager.setOverlayActive(false, clearSubtitles = !preserve)
        releaseWakeLock()
        super.onDestroy()
    }

    /**
     * 课堂期间持有 PARTIAL_WAKE_LOCK。
     *
     * 全屏课堂没有悬浮窗之后，这个锁一度丢失：屏幕自动熄灭后 CPU 进入休眠，
     * AudioRecord 读线程被冻结，表现就是“录着录着突然不识别了”。
     */
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock =
            pm
                .newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "ClassEcho:ClassroomAudio",
                ).apply {
                    setReferenceCounted(false)
                    acquire(WAKE_LOCK_TIMEOUT_MS)
                }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: RuntimeException) {
            // 已经释放或系统回收，忽略。
        }
        wakeLock = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun openAppIntent(): PendingIntent {
        val intent =
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "课堂录音", NotificationManager.IMPORTANCE_LOW).apply {
                description = "全屏课堂进行中的录音提示"
                setShowBadge(false)
            },
        )
    }

    companion object {
        private const val TAG = "ClassroomAudioService"
        private const val CHANNEL_ID = "classroom_audio"
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_CLEAR_SUBTITLE = "clear_subtitle"
        private const val WAKE_LOCK_TIMEOUT_MS = 8 * 60 * 60 * 1000L

        /** 暂停时 stopService 只关麦克风，不清空已上屏的这节课文字。 */
        @Volatile
        private var preserveSubtitlesOnDestroy = false

        /**
         * 拉起课堂音频服务。
         * @return 服务是否成功启动。startForegroundService 本身也可能抛异常
         *   （Android 12+ 后台启动限制 ForegroundServiceStartNotAllowedException），
         *   以前在“继续上课”时没有麦克风权限会直接崩溃。
         */
        fun start(
            context: Context,
            clearSubtitle: Boolean = true,
        ): Boolean {
            val intent =
                Intent(context, ClassroomAudioService::class.java)
                    .putExtra(EXTRA_CLEAR_SUBTITLE, clearSubtitle)
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "start service failed: ${e.javaClass.simpleName}: ${e.message}")
                false
            }
        }

        fun stop(
            context: Context,
            preserveSubtitles: Boolean = false,
        ) {
            preserveSubtitlesOnDestroy = preserveSubtitles
            context.stopService(Intent(context, ClassroomAudioService::class.java))
        }
    }
}
