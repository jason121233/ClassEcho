# 安全政策

## 报告安全漏洞

如果你发现课堂回声存在安全漏洞，请**不要**通过公开 Issue 上报，以免被恶意利用。

请使用 GitHub 的私密报告入口：

- 仓库页面 → **Security** → **Report a vulnerability**
- 或直接访问：`https://github.com/jason121233/ClassEcho/security/advisories/new`

请在报告中说明：受影响版本、复现步骤、影响范围和建议修复方式。不要在报告中附带真实 API Key、课堂录音或他人个人信息。

我们会在合理时间内确认收到，并尽快评估和修复。

## 安全设计

- **API Key 本地加密**：API Key 通过 Android Keystore + AES-256/GCM 加密后存入 DataStore，明文不写入磁盘或日志。
- **开发者不运营云端中转**：项目不内置遥测或数据回传；在线 AI 请求由 App 直接发送给用户选择的第三方服务商。
- **离线优先**：ASR、VAD、录音默认在本地完成；不联网也能使用核心录制和字幕功能。
- **密钥不入库**：`local.properties`、`keystore.properties`、`*.jks`、`*.keystore` 和 API Key 均被 `.gitignore` 排除。

## 第三方依赖

引擎层依赖 sherpa-onnx、ONNX Runtime、Vosk、Silero VAD、Google ML Kit 等第三方库。请保持依赖版本更新，相关版权和许可声明见 `NOTICE` 与 `LICENSES/`。

## 支持范围

仅对仓库中最新 Release 的版本提供安全修复。旧版本、自行修改的版本和第三方重新打包的版本不在支持范围内。
