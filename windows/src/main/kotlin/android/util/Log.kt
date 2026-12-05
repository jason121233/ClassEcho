package android.util

/**
 * 极简 android.util.Log 兼容层。
 *
 * 桌面版直接复用了安卓工程 domain / engine 层的纯 Kotlin 代码，这些代码里有大量
 * Log.d/i/w/e 调用。保留同名 API，避免为了跨平台去改动每一处业务代码。
 */
object Log {
    @JvmStatic
    fun d(tag: String, msg: String): Int = println("D/$tag: $msg").let { 0 }

    @JvmStatic
    fun i(tag: String, msg: String): Int = println("I/$tag: $msg").let { 0 }

    @JvmStatic
    fun w(tag: String, msg: String): Int = println("W/$tag: $msg").let { 0 }

    @JvmStatic
    fun e(tag: String, msg: String): Int = System.err.println("E/$tag: $msg").let { 0 }

    @JvmStatic
    fun d(tag: String, msg: String, tr: Throwable): Int = d(tag, "$msg\n${tr.stackTraceToString()}")

    @JvmStatic
    fun i(tag: String, msg: String, tr: Throwable): Int = i(tag, "$msg\n${tr.stackTraceToString()}")

    @JvmStatic
    fun w(tag: String, msg: String, tr: Throwable): Int = w(tag, "$msg\n${tr.stackTraceToString()}")

    @JvmStatic
    fun e(tag: String, msg: String, tr: Throwable): Int = e(tag, "$msg\n${tr.stackTraceToString()}")
}

/** 兼容 android.text.TextUtils 的一处常用判断（部分复用代码会用到）。 */
object TextUtils {
    @JvmStatic
    fun isEmpty(s: CharSequence?): Boolean = s == null || s.isEmpty()
}
