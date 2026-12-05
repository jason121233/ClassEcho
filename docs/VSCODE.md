# 在 VS Code 里开发 / 调试 课堂回声

项目根目录：`C:\dev\class-echo`

## 1. 一次性准备

本机已装好：

| 组件 | 路径 |
| --- | --- |
| JDK 17 | `C:\dev\_setup\jdk17\jdk-17.0.21.1+2` |
| Android SDK | `C:\dev\android-sdk` |
| adb | `C:\dev\android-sdk\platform-tools\adb.exe` |
| Gradle | 项目自带 `gradlew.bat`（9.4.1） |

`local.properties` 已写好 `sdk.dir`，不要提交到 Git。

VS Code 扩展（已安装，换机器可重装）：

```powershell
code --install-extension fwcd.kotlin
code --install-extension vscjava.vscode-java-pack
code --install-extension vscjava.vscode-gradle
```

打开方式：

```powershell
code C:\dev\class-echo
```

首次打开后等右下角 Java/Gradle 导入完成。若没有自动导入，命令面板执行 `Java: Clean Java Language Server Workspace` 或 `Gradle: Refresh Gradle Project`。

## 2. 最常用：编译 + 装到手机 + 启动

1. 手机开启「开发者选项 → USB 调试」，插 USB，手机上点允许。
2. VS Code 终端执行 `adb devices -l`，能看到 `device` 即成功。
3. `Ctrl+Shift+B` 执行默认构建任务 `android: build debug`。
4. 命令面板 → `Tasks: Run Task`：
   - `android: install debug` 安装到手机
   - `android: launch` 启动 App
   - 或直接 `android: deploy debug` 一次完成构建、安装、启动

APK 输出：`app\build\outputs\apk\debug\app-debug.apk`

## 3. 调试

`.vscode/launch.json` 有两个配置：

- **Android: 调试课堂回声（真机/模拟器）**：先执行 `android: deploy debug`，再让 Java 调试器附加到 `localhost:8700`。
- **Android: 仅附加到已运行的 App**：App 已在运行时，先执行 `adb forward` 再附加。

原理：Android App 运行时暴露 JDWP，`tools/vscode/forward-jdwp.ps1` 会执行

```powershell
adb forward tcp:8700 jdwp:<app-pid>
```

然后 VS Code 的 Java 调试器以 attach 方式连上去。

> 说明：VS Code 不是 Android 官方 IDE，Java 调试器对 ART/JDWP 的兼容性不如 Android Studio。断点能命中时很好用；如果遇到断点不生效、变量看不到，优先用 `android: logcat` + 代码日志定位，或临时用 Android Studio 只做调试、日常改代码仍在 VS Code。

## 4. 测试与静态检查

- `android: unit test` → `gradlew testDebugUnitTest`
- `android: lint` → `gradlew :app:lintDebug`
- `android: clean` → 清理构建产物
- `android: logcat` → 实时日志（后台任务，停止用终端里的停止按钮）

## 5. 常用目录

```
app/      Compose UI、MainActivity、悬浮窗 Service、ClassroomSessionManager
domain/   领域模型与接口（SessionConfig、LectureSession、Repository 接口）
data/     Room、DataStore、录音 MediaCodec、仓库实现
engine/   ASR 云端精修、LLM 答题/总结、降噪占位
docs/     文档
tools/    VS Code 辅助脚本
```

V1.3 的关键文件：

- `app/src/main/kotlin/io/github/ztfang/eye/session/ClassroomSessionManager.kt`
- `app/src/main/kotlin/io/github/ztfang/eye/ui/session/StartSessionSheet.kt`
- `app/src/main/kotlin/io/github/ztfang/eye/ui/session/SessionScreens.kt`
- `data/src/main/kotlin/io/github/ztfang/eye/data/recording/MediaCodecRecorder.kt`
- `engine/src/main/kotlin/io/github/ztfang/eye/engine/asr/OpenAiCloudTranscriber.kt`
- `engine/src/main/kotlin/io/github/ztfang/eye/engine/qa/LlmQuestionAnswerEngine.kt`
- `engine/src/main/kotlin/io/github/ztfang/eye/engine/summary/LlmSummaryEngine.kt`

## 6. 常见问题

**Gradle 找不到 SDK / JDK**

`.vscode/settings.json` 和每个 task 都已经显式设置 `JAVA_HOME`、`ANDROID_HOME`。如果仍然报错，检查 `local.properties` 的 `sdk.dir` 是否是 `C:\dev\android-sdk`。

**Gradle 要求 JDK 21**

项目 `gradle/gradle-daemon-jvm.properties` 指定 toolchain 21，Gradle 会自动下载到 `%USERPROFILE%\.gradle\jdks`；不要手动改成本机 JDK 17。

**手机装不上**

- `adb devices` 不是 `device`：重新插拔、换数据线、在手机上撤销 USB 调试授权后重试。
- vivo/ iQOO：需要允许「后台弹出界面」「自启动」，否则悬浮窗/录音会被系统杀。

**悬浮窗不显示**

首次开始课堂会依次申请：悬浮窗权限 → 录音权限。任一拒绝都会回到系统设置页，授权后重新点开始。

**云端精修按钮置灰**

到「设置 → API 设置 → 云端识别」填 Base URL、API Key、模型并保存。只支持 OpenAI 兼容的 `/audio/transcriptions`。

**降噪 / SenseVoice 置灰**

V1.3 工程书里它们是 P1，当前基线 vendored 的 sherpa-onnx 没有对应 JNI，代码里明确标记不可用，没有假装能用。
