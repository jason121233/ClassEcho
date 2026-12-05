# ClassEcho · 课堂回声

**Turn classroom speech into live subtitles, answers, and after-class notes — on an Android phone.**

ClassEcho is a classroom assistant for Android. It records the lecture, runs offline speech recognition on the device, scrolls live subtitles, and can optionally call a model provider that **you** choose and pay for. The source is public, but **commercial use is not permitted**.

> Current version: **v1.7.0** (versionCode 22)  
> Download: [GitHub Releases](https://github.com/jason121233/ClassEcho/releases/latest)  
> License: [PolyForm Noncommercial 1.0.0](LICENSE) — source-available, not OSI open source

## What it does

- **Full-screen classroom mode** — live transcript on top, latest Q&A answer below; pause/resume/end.
- **Offline ASR** — sherpa-onnx streaming Zipformer for Chinese/English; Nemotron 3.5 for 26 languages; Vosk fallback for smaller languages. Audio stays on device for recognition.
- **VAD and endpointing** — tolerates natural pauses; 1.5 s pre-roll on resume; 1.8 s endpoint; 30 s max utterance.
- **Lecture recording** — AAC, 64 kbps default / 128 kbps optional, 10-minute segments merged into m4a.
- **Live translation** — choose on-device ML Kit, a cloud translation API (DeepL / Google / Azure / Baidu / Papago), or your own LLM when starting a class.
- **Automatic Q&A** — local question detection plus an LLM; keeps the last 14 lines / 1800 characters of context so follow-up questions such as “它一共包括哪几个阶段？” work.
- **Local ASR correction** — after a sentence is finalized, the loaded Qwen model fixes homophones, terminology, missing/extra characters, and punctuation using the previous lines as context; raw ASR is shown first and the corrected sentence replaces it, then feeds translation and Q&A context.
- **Post-class tools** — cloud re-transcription, Map-Reduce summary with an explicit local/cloud choice, Markdown export, course list/detail, delete recording or course.
- **Local-first** — no developer-operated cloud relay, no telemetry; API keys are encrypted locally with Android Keystore + AES-256/GCM.

## Install

Requirements: Android 7.0+ (API 24), arm64-v8a or armeabi-v7a, about 933 MB for the standard APK.

For the offline build with bundled Qwen2.5-0.5B/1.5B models, local ASR correction, on-device translation/summary choices, and 26 optional subject knowledge packs, use `ClassEcho-local-ai-v1.7.0.apk` (about 2.45 GiB). The standard APK remains v1.5.8.

1. Download `ClassEcho-v1.5.8.apk` from Releases.
2. Allow installation from the file manager if Android asks.
3. Grant microphone and notification permissions.
4. The APK includes the Chinese/English and multilingual models; no model download is normally needed.

SHA-256: `0B65EB99599A63945ABCFE6D9A5524D3945835EF55146AF774C797DC1C38585D`

## AI providers and cost

ClassEcho does **not** sell API access, top up accounts, or provide shared keys. You must choose a provider, create an account, pay for usage, and enter your own key. Supported providers include OpenAI, Claude, DeepSeek, OpenRouter, Zhipu, Qwen, MiniMax, Xiaomi MiMo, Gemini, SiliconFlow, and custom OpenAI-compatible endpoints.

Live Q&A, live translation, cloud re-transcription, and summaries may all incur provider charges. The project does not participate in billing and cannot query your balance.

## Privacy in one paragraph

The developer does not operate a cloud relay and does not collect or host your API key, recordings, subtitles, or Q&A. The key is encrypted on your device. When you enable an online AI feature, the app sends the relevant text/audio and your key **directly to the provider you selected**; that provider processes the data under its own policy. Offline ASR, VAD, and recording stay local.

Read [PRIVACY.md](PRIVACY.md) and [DISCLAIMER.md](DISCLAIMER.md) before use.

## Build

Requirements: JDK 17, Android SDK 36, Gradle Wrapper.

```bash
git clone https://github.com/jason121233/ClassEcho.git
cd ClassEcho
./gradlew :app:assembleDebug
```

The repository does not include the ~808 MB model assets. The release APK already contains them. To build a bundled-model APK from source:

```powershell
pwsh -File tools/fetch-bundled-models.ps1
.\gradlew.bat :app:assembleDebug --console=plain
```

## License

Original code and documentation: **PolyForm Noncommercial License 1.0.0**. Personal study, research, teaching, and other noncommercial use are permitted; commercial use is prohibited. This is source-available, not OSI open source.

The project is based on [EyeOpener-Translator](https://github.com/zt-Fang/EyeOpener-Translator), whose code remains under Apache-2.0. See [NOTICE](NOTICE) and [LICENSES/Apache-2.0.txt](LICENSES/Apache-2.0.txt).

## Disclaimer

This is a personal project, not an official school product. Speech recognition, translation, answers, and summaries can be wrong. Output is for classroom assistance and personal study only, not for exams, appeals, or legal/medical/financial decisions. The software is provided “as is”, without warranty. See [DISCLAIMER.md](DISCLAIMER.md) for the full text.

**API key note:** the key is not uploaded to the developer’s cloud or this repository. Online features necessarily send it, together with the relevant classroom text/audio, directly to the third-party provider you choose. You are responsible for that provider’s fees and privacy terms.
