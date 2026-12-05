# 课堂回声 ClassEcho · Windows 版 2.0.0

把安卓版 ClassEcho 的课堂链路搬到 Windows：**边听边转写、老师提问时给答案、整节课录音，课后精修、总结、导出**。界面与交互按安卓版复刻，数据全部留在本机。

## 直接运行

1. 解压整个 `ClassEcho` 文件夹（不要只拖出 exe）。
2. 双击 `ClassEcho.exe`。
3. 首次启动跟着三步引导走：选界面语言 → 确认数据目录 → 进课堂。
4. 第一次上课前，到「设置」填一个大模型 API Key（OpenAI / DeepSeek / 智谱 / 通义 / Claude 等 12 家都行），点「测试连接」。
5. 回首页点「开始一节课」，选课程名、模式、开关，点「开始上课」。

> 麦克风：默认跟随系统输入设备；开始课堂弹窗里可以切换。只录麦克风，不录系统声音。

## 和安卓版一致的功能

- 实时字幕：sherpa-onnx + X-ASR 中英混合流式识别，本地推理，不上传音频。
- Silero VAD：自动断句、静音 30 秒暂停识别，恢复时回填 1.5 秒，避免丢句首。
- 课堂录音：16 kHz 单声道 WAV，10 分钟一个分片，结束合并成 `lecture.wav`，崩溃可恢复。
- 自动答题：检测到老师提问，结合最近 14 行上下文让大模型给答案；partial 去抖 900ms，答案串行排队。
- 实时翻译：AI 翻译，或云端五家（Papago / 百度 / DeepL / Azure / Google）。
- 四种课堂模式：全功能、只看答案、静默记录、纯录音机。
- 课后三件套：实时稿 / 云端精修稿 / 总结，三个 Tab 查看；可导出 Markdown、打开录音、删录音、删课程。
- 课程库：SQLite 本地保存，首页最近课堂，详情页可回看。
- 设置：12 家大模型服务商、Base URL、模型名、API Key、测试连接；云端识别；翻译；课堂默认值；麦克风；字号；模型管理；隐私说明。
- 安全：API Key 用 Windows DPAPI 加密后存盘，不落明文。

## 数据在哪

默认 `%LOCALAPPDATA%\ClassEcho`：

```
settings.json      设置（API Key 为 dpapi: 密文）
classecho.db       课程、字幕、答案
recordings/<id>/   录音分片与 lecture.wav
exports/           导出的 Markdown
models/            识别模型与 VAD
native/            运行时解压的 sherpa-onnx DLL
logs/
```

想做成真正绿色版：启动前设 `CLASSEHCO_HOME=D:\某目录`，所有数据就跟着走。

## 模型

- 安装包内已带 **X-ASR 中英流式模型（约 161 MB）**，开箱即用。
- 设置 → 模型管理里可以下载 **Nemotron 3.5 0.6B（约 685 MB，精度更高、更吃内存）**，也可以删除模型。
- 模型目录：`安装目录\models\sherpa-onnx\<modelId>\`。

## 与安卓版不同的地方（先说清楚）

| 项 | Windows 版 | 原因 |
|---|---|---|
| 本地离线翻译（ML Kit） | 不可用；设置里选 LOCAL 会提示改用 AI/云端 | Windows 没有 ML Kit 等价组件 |
| 录音编码 | 无损 WAV，约 115 MB/小时 | 本机没有 ffmpeg，未接 AAC 编码 |
| 后台录音 | 窗口需保持打开 | 没有安卓前台服务/通知栏；托盘常驻未做 |
| Vosk 小语种 | 未接 | 只保留 sherpa-onnx 主链路 |
| English UI | 只有框架与少量文案 | 当前以中文为主 |

## 从源码构建

需要 JDK 17+（本机用 JDK 27）、Gradle Wrapper。

```powershell
cd C:\dev\class-echo\windows
.\gradlew.bat run            # 开发运行
.\gradlew.bat micCheck       # 麦克风自检
.\gradlew.bat sessionE2E     # WAV → VAD → ASR → 字幕 → 录音 → Markdown 全链路
.\gradlew.bat jar collectRuntimeLibs
```

打包（jpackage，无需 WiX）：

```powershell
& "C:\Program Files\Java\jdk-27\bin\jpackage.exe" --type app-image --name ClassEcho `
  --app-version 2.0.0 --input build\package-libs `
  --main-jar class-echo-desktop-2.0.0.jar `
  --main-class io.github.ztfang.eye.desktop.MainKt `
  --add-modules java.base,java.desktop,java.logging,java.management,java.naming,java.prefs,java.sql,java.xml,java.datatransfer,jdk.crypto.ec,jdk.unsupported `
  --java-options "--enable-native-access=ALL-UNNAMED" `
  --java-options "-Dfile.encoding=UTF-8" `
  --dest build\release
```

## 隐私

转写与 VAD 全在本地；只有你主动开「自动答题 / 实时翻译 / 云端精修 / 云端识别」时，才会把对应文本或音频发给你配置的服务商。录音默认只存本机。
