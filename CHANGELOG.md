# 变更日志

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 格式，版本号遵循 [Semantic Versioning](https://semver.org/lang/zh-CN/)。

## [1.8.3] - 2026-12-15

### Added
- 课程详情「更多 → 导出录音」：把一节课合并好的 m4a 复制到 `Exports/课堂_课程名_日期_录音.m4a`，并交给系统分享面板，可发微信/QQ/邮件，或选「保存到文件」落到自己的目录
- 课程详情信息行显示录音文件大小，便于判断是否有录音、占多少空间

### Fixed
- 录音原文件在被「删除录音」清空 `audioPath` 后仍可从 `files/recordings/<id>/lecture.m4a` 找回并导出

## [1.7.1] - 2026-12-06

### Added
- 设置页「意见反馈」改为直接唤起邮件 App，收件人预填作者 QQ 邮箱，正文自动带上问题描述、联系方式、App 版本、机型、Android 版本、ABI、时间和最近一段崩溃日志
- 新手引导最后一页新增「补齐推荐模型」：先询问再静默下载 FireRed 高精度语音识别（约 740 MB）与 Qwen2.5-1.5B（约 1.1 GB），页面内显示实时进度
- 下载完成后 FireRed 自动成为默认语音识别，1.5B 自动成为默认答题模型

### Changed
- 检查更新改为拉取 `jason121233/ClassEcho` 的最新 Release，不再指向旧仓库
- 新手引导全部文案与当前版本对齐：欢迎页三张功能卡、语言提示、语音识别路径、实时字幕与悬浮窗步骤
- 设置后的模型说明改为跟随安装包实际内置内容生成：全量版显示「已内置 0.5B / 1.5B」，精简版只显示 0.5B
- 「（默认）」标记改为跟随当前可用档位，精简版标在 0.5B 上
- 全量版与精简版共用同一 versionCode，安装包名称带 `full` / `slim` 后缀

### Fixed
- 底部导航栏在桌面模拟器等把 IME insets 长期报为可见的环境下永久隐藏；现在只在对话页且键盘真正弹出时收起
- 多处过时路径「设置 → 模型下载」统一为「设置 → 本地模型 → 语音识别」
- 本地模型页脚注写死「0.5B / 1.5B 已内置」，精简版显示错误

### Build
- minSdk 由 24 提到 28，去掉 `tools:overrideLibrary` 强绕 llama AAR 的写法
- 只打包 `arm64-v8a`，不再产出缺少 llama 原生库的 armeabi-v7a 变体
- 对外分发改为 release 签名（沿用 v1.7.0 的调试证书，可覆盖升级），不再是 `debuggable=true` 的调试包
- 新增 `feedback.properties` 注入反馈收件人，新增 `-PclassEchoApkName` 控制产物文件名

## [1.7.0] - 2026-12-05

### Added
- 开始课堂页在“实时翻译”下新增翻译后端选择：本地 ML Kit、云端翻译 API、AI 大模型；选择随 `SessionConfig` 持久化，并在开始课堂时写回全局设置
- 结束课堂与课程详情页生成总结前新增“本地 / 云端”选择；本地总结复用已启用的 Qwen GGUF，离线运行、不计费
- 本地总结按 1400 字分块、1200 token 输出，适配手机端 3072 token 上下文；云端总结仍按 3000 字分块

### Changed
- 结束课堂不再根据“是否配置了云端 Key”自动生成总结；由用户在结束弹窗显式选择“不生成 / 本地总结 / 云端总结”
- 选云端翻译但未填 API Key、或选 AI 翻译但未配置大模型时，开始课堂前直接拦截并跳到对应设置页
- 课程详情“生成总结”按钮改为先弹本地/云端选择，不再直接调用云端

## [1.6.0] - 2026-12-05

### Added
- 扩展知识库从 4 个扩充到 26 个可选学科包，覆盖数学、自然科学、工程与计算机、人文社科、语言写作、通识健康
- 新增大学物理、大学化学、离散数学、复变函数、大学语文、经济管理、法律基础、心理学与教育学、医学与生物、环境与地球、军事理论、体育与健康等通识课程
- 新增数据结构与算法、操作系统与计算机网络、数据库与软件工程、数字逻辑与计算机组成、电路与模拟电子、信号与系统/通信、自动控制、嵌入式与单片机、工程制图与材料等工程课程
- 设置页知识库支持按学科筛选，并显示已启用数量与分类条目数

### Changed
- 新知识包与 APK 一起打包，点“启用”即可从安装包复制，不额外耗流量
- 知识包仍按需启用，不启用不会增加检索负担或内存占用

## [1.5.9] - 2026-12-05

### Added
- 本地 ASR 成句纠错：用已加载的 Qwen2.5 结合前 3 行课堂上下文，修正同音字、近音字、专业术语、明显漏字/多字和标点
- 设置页新增“语音识别智能纠错”开关，默认开启；关闭后完全保持原始 ASR 字幕
- 本地校对输出安全护栏：只接受单行 `FIX:`/`修正：` 结果，长度变化、编辑距离相似度、解释性措辞任一不过就保留原文

### Changed
- 字幕仍先实时显示原始识别；成句后 1–4 秒内用校对本替换历史行，再把校对文本交给课堂实时稿、翻译和答题上下文
- 纠错开启且本地模型已加载时，不再用未校对的 partial 提前答题，等成句校对完成后再判题
- 停止课堂时最多等待 2 秒让在途校对收尾；超时用 epoch 丢弃旧结果，避免串到下一场

### Fixed
- 旧会话的校对结果不会写入新课堂
- 队列积压时直接提交原文，不阻塞字幕主链路

## [Unreleased]

### Added
- 本地 AI 答题：内置 Qwen2.5-0.5B/1.5B Q4_K_M，3B 可选下载，支持完全离线课堂答题
- 本地知识库：内置 25 条基础条目，扩展知识包按需启用，支持导入 txt/markdown 讲义
- 本地模型自评 `CONF` + 云端补答：默认阈值 55%，可在设置页用滑杆调 30%–90%
- 本地不确定/加载失败时，若云端 API 已配置且开启补答，自动调用云端并标记“云端补答”
- 设置页“测试”按钮：真正加载一次本地模型并生成一句话，便于安装后自检

### Changed
- 本地答题从“失败不回退”改为“可控回退”：补答开关、阈值、未配置 Key 时的降级路径均可控
- 课堂答案卡显示本地把握度、引用资料条数、云端补答/未配云端状态

### Fixed
- 低置信度本地答案不再被云端 0.4 阈值误判为非提问而丢弃
- 本地模型复制/下载使用 `NonCancellable`，离开设置页不会中断 1.1 GB 资产准备

## [1.5.8] - 2026-12-05

### Added
- 全屏课堂下方改为可上下滚动的“问答记录 · N”，保留最近 40 条问答
- 答题上下文：从上一问开始累积最近 14 行 / 1800 字，partial 与 final 都携带上下文
- 课堂服务 `PARTIAL_WAKE_LOCK`，避免息屏后 CPU 休眠导致录音停止

### Changed
- VAD 连续静音暂停阈值 2 秒 → 30 秒；恢复预卷 1.5 秒；恢复时无论是否有旧半句都回填
- VAD 阈值 0.5 → 0.35；起始防抖 5 帧 → 3 帧
- Sherpa endpoint：rule2 0.6 秒 → 1.8 秒，rule1 2.5 秒，单句上限 30 秒
- 课堂采集从 `VOICE_RECOGNITION` 改为 `MIC` 原始采集；AudioRecord 缓冲约 60ms → 2 秒

### Fixed
- 锁屏/息屏后识别停止
- 恢复识别时新句句首被“补 final 后跳过预卷”逻辑丢掉
- 老师换气、看 PPT 时被 0.6 秒 endpoint 判句尾导致字幕断断续续
- 系统 AGC/AEC/NS 压掉远场人声、解码抖动丢帧

## [1.5.7] - 2026-12

### Changed
- partial 字幕稳定 900ms 即触发本地规则识别并提前答题，不再等整句 final
- 取消答题最小间隔；底部由“等待老师提问”改为可滚动问答记录

## [1.5.6] - 2026-12

### Added
- 全屏课堂页：上方实时转录、下方上一问答案、暂停/结束
- 青蓝主题与自适应书本图标

## [1.3.3] - 2026-09-15

### Added
- README 顶部增加悬浮字幕效果截图
- 隐私政策（`PRIVACY.md`）
- 贡献指南（`CONTRIBUTING.md`）
- GitHub Actions CI（构建 + detekt 检查）
- Issue 模板（Bug Report / Feature Request）
- ktlint + detekt 代码静态检查
- domain 层单元测试
- `GoogleReachabilityChecker`：Google 服务可达性探测。判据为 **TLS 证书校验**——真 Google 的
  证书由 Google Trust Services 签发且 SAN 覆盖目标域名，被污染/劫持的地址无法伪造，因此
  既不依赖任何特定代理工具，也无需维护 Google IP 段列表。区分「可达 / 有响应但不是 Google /
  完全连不上」三态，用于把"下载失败"还原成可行动的诊断
- `TranslationPrepPhase`（engine 模块）：翻译模型准备阶段（IDLE / CHECKING / DOWNLOADING /
  READY），驱动 UI 的非模态下载状态条
- `TranslationPrepException` / `TranslationPrepFailureKind`（engine 模块）：离线翻译模型失败的
  **分类**（GMS 不可用 / 网络不可达 / 下载未完成 / 未分类）。分类给用户看一句人话，
  技术细节（域名 / IP / 证书结论 / 原始异常）单独承载，进日志与诊断入口
- 「设置 → 翻译模型诊断」：呈现最近一次离线模型失败的技术细节，可清空记录
- release 签名改为由仓库根目录的 `keystore.properties` 驱动（已 gitignore，不落密文）：
  提供该文件即启用签名，缺失时保持未签名，CI 仍可只做构建验证

### Changed
- README 语言数口径修正为 41（Vosk 32 + Nemotron-only 9）
- 精简核心文件注释（5 头部 + 2 函数）
- 修复 `com.example.eye` 包名遗留（data/domain/engine consumer-rules.pro + push_x_asr_model.ps1）
- `.gitignore` 排除内部材料（参考图/code_review_report/PRD文档/eyeopener-website 等）
- 实时链路性能与稳定性修复（详见 `docs/code-review-fixes-applied.md`）：
  - `audioProcessingJob` 正确登记句柄，停止/重启/重载不再依赖空操作的 `cancel()`
  - `isRecording` / `audioRecord` / `inputModeEngine` 加 `@Volatile`，消除停止信号不被观察的卡死路径
  - 录音循环缓存引擎解析结果，去掉每帧重复的 map 查找
  - VAD 软静音改为提交"当前显示行"，修复重复行 / 首句永不提交 / 历史行不累积
  - Vosk `decodeAndGetResult()` 不再重复解析同一份 partial
  - VAD / Sherpa 引擎复用帧缓冲，消除每帧数组分配
  - 助手流式回复改 `StringBuilder` + 100ms 合并刷新，去掉 O(n²) 拼接
  - 历史表加 `timestamp` 索引（数据库 v1→v2 + `MIGRATION_1_2`）
  - Keystore 解密结果按密文缓存，拖拽/调参不再触发多次 IPC 级解密
  - 导出功能移出主线程；历史页改用 `rememberCoroutineScope()`
  - Zip / Tar 解压增加 canonicalPath 校验，修复路径穿越（Zip Slip）
  - `LLMClient` 复用共享 `OkHttpClient` 的连接池与线程池；日志拦截器对凭据做脱敏
  - 热路径全文日志（含 `TranslateUseCase`）统一用 `BuildConfig.DEBUG` 包裹
  - 过滤 ASR 在噪声/静音段吐出的纯标点 final（实测历史中出现过 `"？"`/`"。"`/`" ，"` 三条
    垃圾行，且每条都会白跑一次翻译请求）
  - **ABI 策略：arm64-v8a + armeabi-v7a 双支持**。中途曾一度仅保留 arm64-v8a
    （32 位 native 库缺失会让 32 位设备启动即崩 `UnsatisfiedLinkError`），随后补全 32 位
    native 库（`engine/src/main/jniLibs/armeabi-v7a/` 下的 `libonnxruntime.so` +
    `libsherpa-onnx-jni.so`）恢复双 ABI；engine 初始化处的 `catch (Throwable)` 作为兜底保留，
    防止未来任何 native 库缺失或加载异常导致进程崩溃
  - **native 库加载失败不再崩溃**：`SherpaOnnxAsrEngine` / `SileroVadEngine` / `VoskAsrEngine`
    的初始化由 `catch (e: Exception)` 改为 `catch (e: Throwable)`（并放行 `CancellationException`）。
    `System.loadLibrary` 失败抛的是 `Error`，原写法捕不到 → 会逃出协程导致进程崩溃
  - **Release 包本地翻译必崩（`NoClassDefFoundError`）修复**：`app/proguard-rules.pro` 的
    ML Kit keep 规则写成了不存在的包名 `com.google.mlkit.translate.**`（真实为
    `com.google.mlkit.nl.translate.**` + `com.google.mlkit.common.**`），规则命中 0 个类 →
    R8 把 ML Kit 公开 API 全删。debug 包因 `isMinifyEnabled=false` 无法复现，只在 release 暴露。
    已在 `app/proguard-rules.pro` 与 `engine/consumer-rules.pro` 补入真实包名规则
    （`nl.translate` / `nl.languageid` / `common`，另加 `vision.text` 兜底）
  - `MainActivity` 增加 `android:launchMode="singleTask"`：此前为默认 `standard`，悬浮窗以
    `NEW_TASK | CLEAR_TOP` 反复拉起会无限堆叠 Activity（实测 26 个实例）并丢失导航栈
  - 深链导航改为冷/热启动统一：新增 `onNewIntent()`，读取后立即从 intent 删除 `navigate_to`。
    此前 extra 残留在 intent 且未声明 `configChanges`，导致每次 Activity 重建都重复导航、
    导航栈越堆越深（实测切 6 次深色后需按 6 次返回键才能退出设置页）；同时应用存活时携带该
    extra 启动不跳转 —— 悬浮窗「设置」按钮点不动，只把应用切到前台
  - API 配置「保存」与「连通性测试」解耦：保存只做本地非空校验、不再要求联网测试返回 200
    （此前 `testApi` 非 200 则配置永不落盘，用户以为已保存、实则 DataStore 为空，直接表现为
    「翻译没反应」）；测试改为独立可选按钮，并补 10s 连接 / 15s 读超时，失败时回显响应体前 200 字
  - AI 流式超时改为**首 token 超时（TTFT，15s）**，替换原先包住整条 `chatStream` 的 7s 总时长
    上限（旧逻辑会在长句/慢模型上中途掐断，并把半截译文当成功结果写入历史）
  - AI 失败原因可见化：按超时 / 401 / 403 / 404 / 429 分类给出可行动文案；流式已吐出内容时
    不再降级重试（避免同一行叠加重复译文）；配置级错误直接上抛、不做无意义的降级
  - `LLMClient` 补 `@Singleton`：内部 `OkHttpClient` 的连接池与线程池不再被多个注入点各自复制
  - **深色模式收敛为「仅浅色」**：`EyeTheme` 固定浅色 ColorScheme，XML 父主题改为
    `Theme.Material3.Light.NoActionBar`。应用内本无任何深色开关（设置页各分组均与主题无关），
    深色仅由系统设置被动触发；而 `GradientBackground` 与 58 处 `Color.White` 硬编码浅色，与
    深色 ColorScheme 组合会产生「浅色文字压浅色底」的不可读界面（真机上标题 / 章节名 /
    提示语几乎不可见）
  - **本地翻译（ML Kit）模型下载链路修复**（真机 vivo V2505A / Android 16 实测）：
    - `ModelPreparer` 的 CLOUD 分支不再预热 ML Kit。原先 `LOCAL, CLOUD ->` 合并处理，导致
      选「云端翻译」也会去下载本地离线模型，失败即弹「翻译模型未就绪」（纯误伤）；现改为
      只校验云端 API Key（新增 `CloudTranslationEngine.validateConfig()`）
    - 下载超时 60s → **180s**，并新增 **120s 轮询窗口**。GMS 的模型下载**不随协程取消而停止**，
      实测 60s 超时报失败后模型仍在后台下载完成，原逻辑把「正在下载」误判为「失败」
    - 新增离线模型下载的**非模态状态条**。ML Kit 无下载进度回调，故用「不确定进度圈 +
      已等待时长」呈现；超过 30s 自动切换为「网络较慢，下载仍在继续」
    - `MlKitTranslationEngine` 抽出 `preparePair()` / `downloadAndWait()` /
      `isModelDownloadedFresh()`（绕过进程缓存直查 GMS），不再用 `translate("hello")` 蹭下载路径
    - 冷启动预热改用 DataStore 的当前语言值。原先读 `_subtitleState` 快照，init 阶段各
      collect 执行顺序不定，可能用默认 en/zh 下载与用户设置无关的语言对
    - 实测踩坑记录：`dl.google.com` 被解析到国内 IP（211.95.34.129，0.55s 返回 404）而
      `play.googleapis.com` 正常时，ML Kit 模型下载必然挂死超时——代理分流规则需覆盖
      Google 的下载域名，`GoogleReachabilityChecker` 会把这种情况直接指出来
    - **提示文案精简：弹窗只留一句人话，技术细节移出**
      - 新增 `TranslationPrepException` / `TranslationPrepFailureKind`（engine 模块）：
        把失败原因从"一个长字符串"改为「分类 + 技术细节」两段。分类给用户看，
        细节（下载域名 / 解析到的 IP / 证书结论 / 原始异常）进日志与诊断入口
      - 失败弹窗从「标题 + 三四行长文 + 提示句 + 两个按钮」缩到「标题 + 一行 + 两个按钮」。
        原先正文里塞着 `dl.google.com`、解析到的 IP、`Timed out waiting for 300000 ms`
        这类内容，用户看不懂，开发者又只能在日志里翻
      - 新增「设置 → 翻译模型诊断」入口：呈现最近一次失败的技术细节，可清空
      - **移除「离线翻译模型已就绪」Toast**：下载完成是预期结果，字幕正常出现即是信号，
        成功提示属于噪音（尤其用户已切到别的 App 时）
      - 移除写进 `runtimeError` 的「翻译模型未就绪」长文案——那条通道在主屏是 Toast，
        会把整段技术细节弹出来，既与弹窗重复又是用户看不懂的内容。随之删除已无写入方的
        `clearTranslationModelError()` 与 `TRANSLATION_MODEL_ERROR_PREFIX`
      - 悬浮窗状态提示文案改紧凑：下载中显示「下载中 · 1m12s」（原「离线翻译模型下载中，
        已等待 1 分 12 秒」），失败显示「离线翻译模型未就绪」。优先级：失败 > 其它错误 > 下载中

### Removed
- 删除 `res/values-night/themes.xml`（内容与 `values/` 版逐项相同的空壳资源）——深色模式彻底下线
- `EyeTheme` 移除深色分支：`DarkColors` 配色、`isSystemInDarkTheme()` 判定、`darkColorScheme` /
  `dynamicDarkColorScheme` 引用，以及随之失去引用的 `EyeTeal80` / `EyeAmber80` / `NeutralVariantDark`
- 删除旧包遗留文件 `app/src/main/java/com/example/eye/floatingsubtitleservice.kt`
- 清理无用代码：已放弃的应用内手动深色模式（太阳/月亮）残留、`polishVoiceInput()`、
  `translationResult`、`SubtitleState.asrEngineType`、`TranscriptionResult`、
  `HistoryDao` 收藏/按 id 查询链、`AudioData`、`VoiceSegment`、`AsrEngine.isEndpoint()` 等
- 删除自研 JNI 死代码：`NativeAudioProcessor`（全项目无实例化点）+ `engine/src/main/cpp/`
  （CMake 目标 `eye_native`）+ `externalNativeBuild` 配置 + 两处 ProGuard keep 规则 +
  `engine/.cxx/` 缓存；README 的原生库表与 NDK 前置条件同步更新

### Fixed
- 代码审查 + 真机回归发现的问题：
  - **可达性探测的结论与下载结果脱节（本次最关键）**：探测目标只有 `dl.google.com`，
    但 ML Kit 的模型数据**不是**从它传的——实测完整链路是
    `dl.google.com`（重定向器，根路径返回 404）→ `redirector.gvt1.com`
    → `rN---sn-*.gvt1-cn.com`（真正的数据源）。两个域名的分流结果可以完全相反：
    入口命中 `DomainKeyword(google)` 走了代理，数据源命中 `GeoIP(cn)` 被放走直连。
    只探入口会得出"网络没问题"的错误结论，把用户引向无意义的重试。
    现新增 `checkAll()` 并行探测入口与数据源，失败详情里两条都写出
  - **把本地解析 IP 写成"解析为"会误导**：TUN/VPN 代理下 `InetAddress.getByName`
    返回的只是本地 DNS 结果，实际出口由代理规则决定。实测本地解析 `211.95.34.129`
    而实际走的是日本节点——用户据此会误判成"分流没生效"去乱改配置。
    文案统一改为"本地解析为"，并追加说明澄清该 IP 不代表实际出口
  - **`Reachable` 丢失解析 IP**：原为 `data object`，改为携带 `host` / `resolvedIp`
    的 `data class`，失败详情里始终写出本地解析结果（在非 TUN 代理场景下仍是有效线索）
  - **探测结果不含耗时，无法定位瓶颈**：实测两个域名都 TLS 通过、都判定 `Reachable`，
    但 `dl.google.com` 走代理用了 2045ms、`redirector.gvt1.com` 直连只用 179ms——
    相差一个数量级却完全看不出来。现给三种探测结果加上 `elapsedMs`，文案里写出
    "耗时 xxxxms"（未测量时不显示，避免 0ms 噪音）
  - **诊断文案去掉 Markdown 与成因分析**：诊断弹窗是纯文本渲染，原文案里的
    `**本地 DNS**` 会把星号原样显示给用户；同时分流规则的成因分析（`GeoIP(cn)`、
    `gvt1-cn.com` 等）对用户没有操作价值，只保留"两个域名的探测结果 +
    本地解析 IP 不代表实际出口 + 原始错误"。成因分析留在 CHANGELOG 与代码注释里
  - **DNS 解析不受超时约束**：`resolveHost` 是阻塞调用且在 `downloadAndWait` 里**下载前**
    同步执行，DNS 不响应时会白等数秒把下载往后推。现包在 5s 的 `withTimeoutOrNull` 内，
    超时返回 null（该结果只影响提示文案，不阻断主流程）
  - **不支持的语言对被归入 `UNKNOWN`**：弹窗只显示泛化的"模型未能就绪，可重试"，而重试
    永远不会成功（改动前反而会显示"ML Kit 不支持语言对 X → Y"，属于回退）。新增
    `UNSUPPORTED_LANGUAGE` 分类，弹窗给出"请改用云端或 AI 翻译"并**隐藏重试按钮**
  - `dismissTranslationModelError()` 只重置 `status` 未清 `failureKind`，会残留过期分类
  - `GoogleReachabilityChecker.describe()` 的 `Intercepted` 分支在解析不到 IP 时会输出
    `dl.google.com但对方不是 Google`（域名与后续文字之间缺分隔符），已补逗号
- **真机回归实测数据**（vivo V2505A / Android 16；Wi-Fi + Clash Meta TUN 模式）：
  - 完整下载链路耗时：单个语言模型（冰岛语）**154s** 完成
    （超时窗口 180s + 120s 轮询确认，已用掉 86%）
  - Clash 实际规则命中（`adb logcat` 可见）：`dl.google.com` →
    `DomainKeyword(google)` → 代理节点；`redirector.gvt1.com` → `GeoIP(cn)` → DIRECT；
    `rN---sn-*.gvt1-cn.com`（真正的数据源）→ `GeoIP(cn)` → **DIRECT**
  - 并行探测耗时对比：`dl.google.com` 走代理 **2045ms** / `redirector.gvt1.com` 直连
    **179ms**——延迟维度上代理慢一个数量级
  - 但带宽维度代理并不差：`curl` 经代理下载 3MB 实测 **1.17MB/s**，
    而模型下载全程平均仅约 200KB/s → 瓶颈更可能在数据源那一侧
  - 本地 DNS 把两个域名都解析为 `211.95.34.129`，但 `dl.google.com` 实际走代理——
    再次印证"本地解析 IP 不等于实际出口"

### Tests
- 新增 `engine` 模块单元测试基础设施（此前该模块既无测试目录也无测试依赖）：
  `engine/src/test/kotlin/io/github/ztfang/eye/engine/network/GoogleReachabilityDescribeTest.kt`
  共 11 个用例，覆盖三种探测结果的文案契约，把这几条不变量钉死：
  「`Reachable` 必须写出本地解析 IP 且标明它来自本地 DNS」、
  「探测列表必须同时覆盖入口域名与真正的数据源域名」、
  「有耗时时必须写出、未测量时不得出现 0ms 噪音」、
  「纯文本渲染，不得包含 Markdown 标记」

## [1.3.0] - 2026-09-07

> 说明：本段落为事后补录——原 CHANGELOG 只记录了 `[1.3.2]` 与 `[1.0.0]`，
> 中间版本未写。以下条目依据 git 提交历史整理，可能不完整。
> 另外 `[1.3.1]` 这个版本**从未发布**（无对应提交与 tag），其链接定义已移除。

### Added
- 自定义服务商、下载中途取消、模型状态自愈与精准 logcat
- 模型列表支持从服务商 API 实时拉取 + 服务商下拉无缝拼接 UI

### Fixed
- 模型卡片假下载——`isAvailable` 改为状态与目录同时满足
- 放宽下载读超时并增加断点续传重试
- ASR 路由抽源 + 智谱/OpenRouter provider + P0 修复

### Changed
- 清理死代码 + ASR 弹窗精准化 + CI 收紧
- 仓库瘦身：移除开发辅助脚本与站点代码；README 中英文同步

## [1.0.0] - 2026-07-30

### Added
- 全局悬浮字幕（可拖拽/缩放/拖拽热区）
- 41 种语言 ASR：Sherpa-ONNX X-ASR（zh/en）+ Nemotron 3.5（26 语种）+ BN Vosk（孟加拉语）+ Vosk（33 语种兜底）
- 三档翻译引擎：LOCAL（ML Kit 离线）/ CLOUD（Papago/百度/DeepL/Azure/Google）/ AI（7 家 LLM Provider）
- AI 助手多轮对话
- 历史记录（Room 本地存储，收藏/导出）
- 个性化设置（颜色/字号/透明度/显示模式）
- 应用内声音采集（AudioPlaybackCapture，Android 10+）
- API Key AES/GCM 加密存储
- Silero VAD（assets 内置，32ms 窗口）
- 首次使用引导页
- 中英文双语 README

### Architecture
- MVVM + Clean Architecture（app / domain / engine / data 四模块）
- Jetpack Compose + Material 3 + Design Token
- Hilt 依赖注入
- Kotlin Coroutines + Flow
- Room + DataStore 本地存储

[Unreleased]: https://github.com/zt-Fang/EyeOpener-Translator/compare/v1.3.3...HEAD
[1.3.3]: https://github.com/zt-Fang/EyeOpener-Translator/compare/v1.3.2...v1.3.3
[1.3.2]: https://github.com/zt-Fang/EyeOpener-Translator/releases/tag/v1.3.2
[1.3.1]: https://github.com/zt-Fang/EyeOpener-Translator/releases/tag/v1.3.1
[1.3.0]: https://github.com/zt-Fang/EyeOpener-Translator/releases/tag/v1.3.0
[1.0.0]: https://github.com/zt-Fang/EyeOpener-Translator/releases/tag/v1.0.0
