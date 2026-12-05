package io.github.ztfang.eye.domain.model

/** 课堂答题的 AI 来源。默认云端；本地模型完全离线、不产生 API 费用。 */
enum class AiBackend {
    CLOUD,
    LOCAL,
}
