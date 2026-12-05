# 课堂回声 ClassEcho v1.5.8

首个公开版本，重点修复课堂录音“不灵敏、经常停、断断续续”的问题，并保留完整的离线字幕、自动答题和课后处理能力。

## 本次修复

- **锁屏/息屏停录**：课堂前台服务补上 `PARTIAL_WAKE_LOCK`（最长 8 小时），避免 CPU 休眠冻结录音线程。
- **静音 2 秒就暂停识别**：改为连续静音 30 秒才暂停；恢复预卷 1.5 秒；恢复时无论是否有旧半句都回填，避免新句句首丢失。
- **0.6 秒停顿就切句**：Sherpa endpoint 改为停顿 1.8 秒切句、长停顿 2.5 秒收尾、单句上限 30 秒。
- **远场人声被压制 / 解码丢帧**：课堂采集从 `VOICE_RECOGNITION` 改为 `MIC` 原始采集，AudioRecord 缓冲从约 60ms 提高到 2 秒。

## 功能

- 全屏课堂：实时字幕、答案区、暂停/继续/结束
- 离线 ASR：X-ASR 中英模型 + Nemotron 3.5 多语种 + Vosk 小语种兜底
- 实时翻译：ML Kit 本地 / 云端 API / 自选大模型
- 自动答题：partial 稳定 900ms 提前触发，支持从上一问开始的上下文
- 课堂录音：AAC，10 分钟分片，结束后合并 m4a
- 课后：云端精修、Map-Reduce 总结、Markdown 导出、课程管理

## 安装

- Android 7.0（API 24）及以上，arm64-v8a / armeabi-v7a
- 下载 `ClassEcho-v1.5.8.apk`，允许文件管理器安装未知应用
- 首次启动授予麦克风和通知权限

```text
大小：978,047,014 字节（约 932.7 MiB）
SHA-256：0B65EB99599A63945ABCFE6D9A5524D3945835EF55146AF774C797DC1C38585D
```

## 重要说明

- 本仓库只发布 v1.5.8 APK；v1.5.6 / v1.5.7 安装包在本机已不存在，无法原样上传。
- 源码公开，但**不可商用**；原创部分适用 PolyForm Noncommercial 1.0.0，上游 EyeOpener-Translator 部分仍适用 Apache-2.0。
- 开发者不运营云端中转，**API Key 不会上传到开发者云端或代码仓库**；使用在线 AI 功能时，Key 和课堂文本/音频会直接发送给你选择的第三方模型服务商。
- 请自行选择模型、自行注册充值并承担全部调用费用。自动答案可能出错，仅供课堂辅助和个人学习参考。

完整说明见仓库 [README](https://github.com/jason121233/ClassEcho/blob/main/README.md)、[PRIVACY](https://github.com/jason121233/ClassEcho/blob/main/PRIVACY.md) 和 [DISCLAIMER](https://github.com/jason121233/ClassEcho/blob/main/DISCLAIMER.md)。
