package io.github.ztfang.eye.engine.qa

/**
 * 一次固定长对话测速的结果。
 *
 * 只统计 decode（生成）阶段的速度，模型加载和长 prompt 的 prefill 不计入 tok/s；
 * [elapsedMs] 仍然保留整次调用的墙钟时间，方便判断用户实际等待多久。
 */
data class LocalModelBenchmark(
    val modelId: String,
    val modelName: String,
    val tokensPerSecond: Double,
    val completionTokens: Int,
    val promptTokens: Int,
    val predictedMs: Long,
    val elapsedMs: Long,
) {
    val grade: SpeedGrade
        get() =
            when {
                tokensPerSecond >= FAST_TPS -> SpeedGrade.FAST
                tokensPerSecond >= CLASSROOM_TPS -> SpeedGrade.OK
                tokensPerSecond >= CRITICAL_TPS -> SpeedGrade.SLOW
                else -> SpeedGrade.CRITICAL
            }

    enum class SpeedGrade {
        /** 远快于课堂要求，可以尝试更大参数。 */
        FAST,

        /** 达到课堂答题要求，保持当前档位。 */
        OK,

        /** 慢于课堂要求，建议换更小档位。 */
        SLOW,

        /** 已经慢到不可接受，强制换更小档位。 */
        CRITICAL,
    }

    companion object {
        /** 课堂答案一般 80–120 token；12 tok/s 时约 7–10 秒出完。 */
        const val FAST_TPS = 12.0

        /** 6 tok/s 时 100 token 约 17 秒，作为课堂可用的下限。 */
        const val CLASSROOM_TPS = 6.0

        /** 低于 2 tok/s 时 100 token 要 50 秒以上，已经无法支撑课堂节奏。 */
        const val CRITICAL_TPS = 2.0

        const val BENCHMARK_MAX_TOKENS = 160

        const val SYSTEM_PROMPT =
            "你是课堂实时答题助手。根据课堂对话回答最后的问题，只给结论和简短理由，不要复述对话。"

        /**
         * 固定长对话：约 1.1k 汉字，模拟一节高数课的连续上下文。
         * 所有模型使用同一段文本、同一道题，保证不同档位的速度可横向比较。
         */
        val USER_PROMPT =
            """
            下面是一节高等数学课的课堂对话。请把它当作完整上下文，不要复述对话。

            老师：上节课我们讲了等价无穷小。当 x→0 时，sin x ~ x，tan x ~ x，1-cos x ~ x²/2。
            学生：这些等价关系在乘除里可以直接替换，加减里不能随便换，对吗？
            老师：对。加减法里要先通分、因式分解，或者用泰勒展开，不能把两项分别换掉后直接相减。
            学生：那如果分子是 sin 3x，分母是 2x，可以直接把 sin 3x 换成 3x 吗？
            老师：可以，因为这里是整体乘积结构。sin 3x ~ 3x，所以原式就是 3x/(2x)=3/2。
            学生：如果分子变成 sin 3x - 3x，还能这样换吗？
            老师：不能。sin 3x - 3x 是无穷小减无穷小，直接换会得到 0，把真正的三阶项丢掉了。这时要用泰勒展开：sin t = t - t³/6 + o(t³)。
            学生：明白了。那 lim x→0 (tan 2x)/(5x) 呢？
            老师：tan 2x ~ 2x，所以是 2/5。关键是先看结构，再决定能不能替换。
            学生：老师，如果式子里同时有 sin、tan，还有常数项，是不是先化简再判断？
            老师：对。先看极限类型，再找等价无穷小；乘除直接换，加减谨慎换。遇到 0/0 但替换后消失的项，就上泰勒。
            学生：所以课堂里判断能不能换，核心是“替换后主部不能抵消”，对吗？
            老师：总结得很准确。替换后如果最高阶主部被减没了，就说明替换不够，要继续展开。
            学生：那我现在做一道练习题：lim x→0 (sin 3x)/(2x) 应该等于多少？
            老师：你先按刚才的方法说一遍思路。
            学生：因为 x→0，所以 3x→0，sin 3x ~ 3x；分母是 2x，因此原式 = 3x/(2x) = 3/2。
            老师：很好。最后再用一句话说明你用了哪条等价无穷小。
            学生：用了当 t→0 时 sin t ~ t。
            老师：对，注意这里 t=3x。

            问题：请回答 lim x→0 (sin 3x)/(2x) 的值，并用一句话说明使用的等价无穷小。请用 80 到 120 个汉字，先给结论，再给理由。
            """.trimIndent()
    }
}
