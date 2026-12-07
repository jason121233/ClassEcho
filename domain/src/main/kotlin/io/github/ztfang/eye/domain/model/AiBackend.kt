package io.github.ztfang.eye.domain.model

/** 课堂 AI 来源三档。默认云端；本地模型完全离线、不产生 API 费用。 */
enum class AiBackend(
    val displayName: String,
    val summary: String,
) {
    LOCAL("全本地", "答题与总结只用机内模型，不联网"),
    HYBRID("混合", "本地先答，把握不足时自动上云补答"),
    CLOUD("全 API", "全部走云端大模型，质量最好但耗额度"),
}
