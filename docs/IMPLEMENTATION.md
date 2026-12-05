# V1.3 实现对照

需求原文：`课堂语音助手-任务工程书-v1.3.md`。本文件只记录“工程书条目 → 代码位置 / 当前状态”，方便验收和继续改。

## 1. 处理层 / 显示层

| 工程书要求 | 实现 | 状态 |
| --- | --- | --- |
| 处理层决定跑不跑 | `SessionConfig` 的 `recordAudio/transcribe/liveTranslation/liveQa` | ✅ |
| 显示层只决定看不看 | `showOriginal/showTranslation/showAnswer` 只被 UI / 悬浮窗读取，不进入处理分支 | ✅ |
| 纯录音不跑 ASR | `SubtitleManager` 音频循环检测 `!transcribe` 后 `continue`，并跳过 ASR 模型准备 | ✅ |
| 翻译/答题依赖转录 | 开始面板联动开关；`ClassroomSessionManager.startSession` 二次校验 | ✅ |

## 2. 单流音频

| 工程书要求 | 实现 | 状态 |
| --- | --- | --- |
| 16 kHz 单流分流 | 基线 `SubtitleManager` 的 `AudioRecord`，每帧同时 `sessionManager.feedAudio` | ✅ |
| 录音旁路 | `MediaCodecRecorder`：MediaCodec AAC、队列满丢最旧帧并计数 | ✅ |
| 10 分钟分片 | `MediaCodecRecorder` 按 PTS 轮转 `shard_*.m4a` | ✅ |
| 停止合并 | `M4aMerger`（MediaExtractor + MediaMuxer 重封装） | ✅ |
| 进程被杀恢复 | `ClassroomSessionManager.recoverInterruptedSessions()` 启动时扫 `RECORDING`，合并分片并标 `REVIEW` | ✅ |
| 默认 64 kbps / 高音质 | 64 kbps 默认；开始面板“高音质录音”切 128 kbps | ✅ |

## 3. 提问判定

| 工程书要求 | 实现 | 状态 |
| --- | --- | --- |
| L1 规则 | `QuestionRuleFilter`：问号、疑问词、句尾语气词、英文疑问词 | ✅ |
| L2 本地分类 | 预留，未实现 | ⛔ P2 |
| L3 LLM 一次调用 | `LlmQuestionAnswerEngine` + `QaPrompts`，JSON `{is_question, confidence, question, answer}` | ✅ |
| 答案 ≤120 字 | Prompt 约束 + 解析后 `take(120)` | ✅ |
| 90 s 同问题去重 | `QuestionAnswerUseCase.recentQuestions` + 归一化相似度 | ✅ |
| 30 s 最小间隔 | `MIN_INTERVAL_MS` | ✅ |
| 处理中跳过 | `mutex.tryLock()` | ✅ |
| 近 5 条 final 上下文 | `recentFinals`，先取上下文再加入当前句 | ✅ |
| 答题失败不影响字幕 | 三层 try/catch，只在首次失败提示一次 | ✅ |

## 4. 云端精修

| 工程书要求 | 实现 | 状态 |
| --- | --- | --- |
| 手动勾选才上传 | `EndSessionSheet.cloudReTranscribe`、详情页按钮 | ✅ |
| OpenAI 兼容 | `OpenAiCloudTranscriber`，`/v1/audio/transcriptions` | ✅ |
| `verbose_json` + 时间戳 | 解析 `segments`，写 `tb_transcript_segment.refined=1` | ✅ |
| >25 MB 切片 | `splitIfNeeded` 按 10 分钟切片 | ✅ |
| 费用估算 | `whisper-1 $0.006/min × 7.2`，结束面板与完成提示显示 | ✅ |
| 语言 | 默认自动检测（不传 `language`），中英课堂都能用 | ✅ |

## 5. 总结

| 工程书要求 | 实现 | 状态 |
| --- | --- | --- |
| Map-Reduce | `SummarizeLectureUseCase`：3000 字切块 → 逐块 JSON → reduce | ✅ |
| 优先精修稿 | `regenerateSummary` 先 `refinedText`，否则 `realtimeText` | ✅ |
| 解析失败降级大纲 | `SummaryCodec` 失败时把文本行作为 `outline` | ✅ |
| 字段 | `outline/keyPoints/formulas/assignments/questionsAsked/unclear` | ✅ |

## 6. UI

| 工程书要求 | 实现 | 状态 |
| --- | --- | --- |
| 开始面板 | `StartSessionSheet`：课程名、4 预设、处理层、显示层、降噪、ASR 模型 | ✅ |
| 悬浮窗三区 | `floating_subtitle_layout.xml`：原文 / 译文 / 答案物理分离 | ✅ |
| 结束面板四动作 | `EndSessionSheet`：云端精修 / 总结 / 导出 / 删录音，默认全不勾 | ✅ |
| 课程列表 / 详情 | `SessionsScreen` / `SessionDetailScreen`，三轨 + 操作 | ✅ |
| 云端识别设置 | 设置 → API 设置 → 云端识别（Base URL / Key / Model） | ✅ |

## 7. 明确未做（P1，不假装可用）

- 降噪 GTCRN / DPDFNet2：基线 vendored sherpa-onnx 没有 JNI，`PassthroughSpeechDenoiser.isAvailable=false`，开始面板置灰。
- SenseVoice：同上，UI 置灰。
- L2 本地提问分类：预留。
- 课程音频回放：只保存 m4a 路径，详情页暂未集成播放器。
- Markdown 分享：导出到 `files/exports/`，详情页只提示路径，未接系统分享。

这些在工程书里属于 P1/P2；V1.3 的核心闭环（录、转、答、精修、总结）已经可编译运行。
