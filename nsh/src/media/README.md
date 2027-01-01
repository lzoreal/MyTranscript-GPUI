# 媒体能力（ASR / 音频图 / 视频探测与抽帧 / 字幕）

本目录把原桌面端 `src/asr.rs`、`src/audiograph.rs`、`src/video.rs` 的本地媒体能力迁到 nsh：
Rust 扩展 `nsh/ext/myt-core` 暴露 nshm 模块 `MediaAudio` / `MediaVideo` / `MediaAsr`，TS 侧
`src/media/{audio,video,asr,subtitles}.ts` 提供带统一错误形状的 API、可注入后端接口与单测。

| 文件 | 职责 |
| --- | --- |
| `types.ts` | `MediaFailure`、`MediaInput`（bytes/base64/file）与统一 `{ ok:false, error:{code,message} }` 形状 |
| `audio.ts` | 波形/静音/响度增益、16 kHz 单声道 WAV 采样转换；`waveformFromPcm16` 纯 TS 后备；`AudioBackend` 注入 |
| `video.ts` | 媒体元数据探测、ffmpeg 状态、单帧 JPEG 提取；`VideoBackend` 注入 |
| `asr.ts` | 引擎检测、后台转写作业（轮询/取消/进度）、分段转 `Doc`；`AsrBackend` 注入 |
| `subtitles.ts` | SRT 解析（BOM/CRLF/多行/基础标签/英中双语），`looksSrt` 与 `parseSrt` |
| `fixtures.ts` | 测试专用：真实 ffmpeg 生成的 1 秒 H.264+AAC MP4 base64 |
| `index.ts` | 统一出口 |

## nshm 原生面（`myt-core`）

| 模块 | 方法 | 说明 |
| --- | --- | --- |
| `MediaAudio` | `analyzeBase64(base64, bucketMs)` / `analyzeFile(path, bucketMs)` | symphonia 解码（WAV/MP3/AAC-M4A/FLAC/OGG-Vorbis 等），输出每格 RMS 包络、单帧 RMS 峰值、均值、≥1.2s 的静音区间；口径同原 `audiograph.rs` |
| `MediaAudio` | `toWav16kBase64(base64, nameHint)` / `toWav16kFile(inputPath, outputPath)` | 流式线性重采样为 16 kHz 单声道 16-bit WAV；symphonia 解不了时若本机有 ffmpeg 则回退转码（`usedFfmpeg=true`） |
| `MediaVideo` | `probeBase64(base64, nameHint)` / `probeFile(path)` | 纯 Rust 解析 MP4/MOV/M4A/M4V、WebM/MKV、WAV、MP3、FLAC、OGG(Vorbis/Opus) 的时长、轨道、编解码器、分辨率、采样率/声道/位深 |
| `MediaVideo` | `ffmpegInfo()` | 返回本机 ffmpeg 是否可用、路径与版本 |
| `MediaVideo` | `extractFrameBase64(base64, nameHint, timeSecs, maxWidth)` / `extractFrameFile(path, timeSecs, maxWidth)` | 调本机 ffmpeg 提取单帧 JPEG（默认 640 宽等比缩放，20s 超时），返回 base64 与解析出的实际宽高 |
| `MediaAsr` | `detect()` | 探测 Python 3.10 + `faster-whisper`（`MYT_PY310` → Python310 默认安装 → `python3.10`/`python3`/`python`）；只定位模块不导入 torch，成功结果进程内缓存 |
| `MediaAsr` | `startTranscribeBase64(base64, fileName, model, language, maxSecs)` | 单并发后台线程作业：写临时输入 → 解码为 16 kHz WAV（失败回退 ffmpeg）→ 以 `HF_HUB_OFFLINE=1` 启动 faster-whisper；返回 `jobId` |
| `MediaAsr` | `pollTranscribe(jobId)` / `cancelTranscribe(jobId)` | 轮询 `state/phase/pct/atSecs/durationSecs/segments/errorCode/error`；取消会终止子进程并清理临时目录 |

限制：base64/本地文件输入上限约 320 MB；音频分析/转换与 ASR 共用同一解码路径；ASR 同时只允许 1 个运行中作业（第二个返回 `busy`），超时 1 小时；ffmpeg 抽帧单次超时 20 秒；`MYT_FFMPEG` 可指定任意 ffmpeg 路径。

## TS API 与可注入后端

```ts
import {
  analyzeAudio, toWav16k, waveformFromPcm16, loudnessGain,
  probeMedia, extractVideoFrame, ffmpegStatus,
  detectAsrEngine, startAsrJob, transcribeAudio, segmentsToDoc,
  parseSrt, looksSrt,
  setAudioBackend, setVideoBackend, setAsrBackend,
} from "../media";
```

- 输入统一为 `MediaInput`：`{ kind:"bytes", bytes, fileName? } | { kind:"base64", base64, fileName? } | { kind:"file", path }`。
- 默认后端 `nativeAudioBackend` / `nativeVideoBackend` / `nativeAsrBackend` 调用上述 nshm；没有假数据路径。原生模块异常统一映射为 `capability_unavailable`。
- 测试或平台桥接可用 `setAudioBackend/setVideoBackend/setAsrBackend`（传 `null` 恢复原生）或按调用传入 `backend` 覆盖。
- ASR 高层 `transcribeAudio(input, options, callbacks, backend?)` 自动完成“检测 → 启动 → 轮询 → 成功/失败/取消”，`callbacks.shouldCancel` 触发取消；`startAsrJob` 暴露底层句柄。

### 错误码

`invalid_input`（空数据/坏 base64/参数非法）、`input_too_large`、`unsupported_format`、`invalid_media`、`unsupported_codec`、`decode_failed`、`io_error`、`ffmpeg_unavailable`、`ffmpeg_failed`、`timeout`、`engine_unavailable`、`busy`、`cancelled`、`transcription_failed`、`job_not_found`、`capability_unavailable`、`internal`。

## 平台能力矩阵

| 能力 | Windows 桌面 | Android（nsh APK） | Web（wasm） |
| --- | --- | --- | --- |
| 容器探测（MP4/MOV/WebM/MKV/WAV/MP3/FLAC/OGG） | 可用（纯 Rust） | 可用（宿主 `HostMedia.probe`：MediaExtractor + MediaMetadataRetriever，返回显示方向宽高） | 纯 Rust 理论可编入 wasm；本轮未做 Web 打包验证 |
| 音频解码/波形/静音/16k WAV（symphonia） | 可用 | 可用（宿主 `HostMedia.analyze` / `wav16k`：MediaCodec 解码 + 帧 RMS 分桶 + 流式线性重采样，支持 Opus/WebM 等格式；不依赖 ffmpeg） | 同上；子进程能力不可用 |
| 视频单帧提取 | 可用（本机 ffmpeg；支持 WinGet/`MYT_FFMPEG`/`C:\ffmpeg`/PATH） | 可用（宿主 `HostMedia.frame`：MediaMetadataRetriever.getFrameAtTime + 等比缩放 JPEG q85；`ffmpegStatus()` 如实返回 ffmpeg 不可用但 `nativeExtraction:true`） | 返回 `ffmpeg_unavailable`；后续用 WebCodecs/Canvas 注入 `VideoBackend` |
| 16k WAV 转换（ffmpeg 回退） | 可用 | 可用（宿主 MediaCodec 解码 + 重采样，不依赖 ffmpeg；≤16 MiB 回 base64，更大回缓存路径） | 无子进程 |
| 本地 ASR（faster-whisper） | 可用（Python310 + faster-whisper + 本地模型缓存；离线） | 宿主 `HostAsr`：Vosk（反射，APK 未打包 JNI）→ 系统 SpeechRecognizer（Android 13+，设备端识别优先，单段真实文本无逐词时间戳）；都没有时 `engine_unavailable` | 不可用：无子进程，返回 `engine_unavailable`；可注入远程/浏览器 WASM 后端 |
| 字幕 SRT 解析/导出 | 可用（纯 TS） | 可用 | 可用 |
| 纯 TS PCM16 波形 | 可用（`waveformFromPcm16`） | 可用 | 可用 |

### 脱敏与降级说明

- 没有模型/ffmpeg/原生能力时不会返回占位识别文本或空白假帧，只返回上表对应错误码与可读 `message`（例如 `本机没有 ffmpeg，无法提取视频帧`、`本机没有 Python 3.10 + faster-whisper`）。
- Android 端能力全部由 `nsh/android-host` 的 Kotlin 宿主（`HostMedia` / `HostAsr`）提供并经 `src/media/android.ts` 适配；Web 浏览器桥仍未实现，属后续接入点；本轮未修改 `nsh.json` 能力，也不授予 JS 侧 `process` 权限（子进程只存在于 Rust 扩展内部）。

## 已接入的页面调用点

- `src/pages/Transcript.tsx`
  - 「转写音频」(`transcript-asr`)：`Picker.pickFiles`（音频/视频，上限 320 MB）→ `detectAsrEngine` → `transcribeAudio`（默认 `small.en` / `en`）→ `segmentsToDoc` 写入 `transcriptDoc` 与 `transcriptMeta`；运行中显示 `transcript-asr-status` 并可「取消转写」(`transcript-asr-cancel`)；失败写入 `transcript-error`，无引擎/无模型时展示引擎原因。
  - 「导入字幕」(`transcript-import`)：`looksSrt` 命中时走 `parseSrt`，否则沿用 `importExperiment`（VTT/JSON）。
- 播放器页（未在本流改动）接入点：
  - 波形/静音：拿到 PCM 或本地音频字节后调用 `waveformFromPcm16` / `analyzeAudio`，再用 `silenceEndAt`/`loudnessGain` 驱动进度条与跳静音；当前 nsh 播放器未暴露解码 PCM tap，需由平台原生音频回调注入。
  - 视频播客：`probeMedia` 展示元数据、`extractVideoFrame` 取预览图（`dataUrl` 可直接给 nsh `Image`）。
  - 本地转写：`startAsrJob`/`transcribeAudio` 配合 `segmentsToDoc` 即可替换演示稿；相关状态键仍沿用 `mt.nsh.transcript`。

## Android 原生后端（`src/media/android.ts`）

Android 端不依赖 ffmpeg/python：`video.ts` / `audio.ts` 在未显式注入后端时，若 `isAndroid() && hostAvailable()` 成立，自动改用 `androidVideoBackend` / `androidAudioBackend`（`label: "android:host-media"`），通过宿主桥调用系统媒体框架：

- `probe` → `myt.android.media.probe`（MediaExtractor + MediaMetadataRetriever）：容器/MIME/时长/大小/轨道（codec 名映射 h264/hevc/vp9/av1/aac/mp3/opus/vorbis/flac 等）。
- `extractFrame` → `myt.android.media.frame`（MediaMetadataRetriever.getFrameAtTime 优先同步帧回落到最近帧，等比缩放到 `maxWidth`，JPEG q85 base64 + dataUrl）；无视频轨/时间点无帧时分别返回 `unsupported_format` / `no_frame`。
- `analyze` → `myt.android.media.analyze`（MediaCodec 解码 + 帧 RMS 分桶 + 静音区间，口径与 Rust `analyze_bytes` 一致，支持 Opus/WebM 等 symphonia 不覆盖的格式）。
- `toWav16k` → `myt.android.media.wav16k`（MediaCodec 解码 + 流式线性重采样到 16 kHz 单声道 16-bit WAV；≤16 MiB 回 base64，更大文件回缓存路径，文件输入可指定 cache/files 内的 `outputPath`）。
- `ffmpegStatus()` → `{ available:false, backend:"android-media", nativeExtraction:true, error:"…不使用 ffmpeg…" }`：ffmpeg 本身仍不可用（如实上报），但探测/抽帧/音频解码由系统媒体框架提供。
- 降级边界：宿主桥缺失或调用超时（probe/frame 30 s，analyze/wav16k 120 s）返回 `capability_unavailable`；输入为空返回 `invalid_input`；宿主错误码（`unsupported_format`/`unsupported_codec`/`input_too_large`/`decode_failed`/`timeout` 等）原样透传。非 Android 或单测环境（`isAndroid() === false`）不启用该后端，行为与原来完全一致。
- 传入 `MediaInput.kind === "file"` 且路径以 `content://` 开头时按 Android URI 交给宿主解析；普通路径仅允许读取真实存在的文件（≤256 MiB）。

## Android 本地 ASR（`androidAsrBackend`，位于 `src/media/android.ts`）

`asr.ts` 在未显式注入后端时，若 `isAndroid() && hostAvailable()` 成立，自动改用 `androidAsrBackend`（`label: "android:host-asr"`）：

- `detect()` → `myt.android.asr.status`：映射宿主 `{ok, backend, version, reason}` 为 `AsrEngineStatus`（`platform:"android"`）。宿主引擎优先级：Vosk（反射加载 `org.vosk.Model/Recognizer` 且 `files/vosk/model` 模型就绪）→ `android-speech-ondevice`（Android 13+ 且 `isOnDeviceRecognitionAvailable`）→ `android-speech`（Android 13+ 系统识别器、`EXTRA_AUDIO_SOURCE` 喂 16k WAV、`EXTRA_PREFER_OFFLINE`）；都不可用时 `ok:false` 并在 `reason` 说明缺失项（当前 APK 未打包 Vosk JNI，故通常走系统识别器或如实报 `engine_unavailable`；Manifest 已声明 `<queries>` `android.speech.RecognitionService` 以满足 targetSdk 30+ 包可见性）。
- `start(req)` → `myt.android.asr.start`（音频字节 base64 → 宿主先 MediaCodec 解码为 16 kHz 单声道 WAV，按 `maxSecs` 截断）；`poll(jobId)` → `myt.android.asr.poll`（`state/phase/pct/atSecs/durationSecs/segments/error`）；`cancel(jobId)` → `myt.android.asr.cancel`。
- 分段真实性：Vosk 输出逐句词级时间戳分段；系统 `SpeechRecognizer` 只提供整段文本、没有时间戳，因此返回单个 `[0, durationSecs]` 分段（文本真实、时间粗粒度，绝不伪造逐词时间）。系统错误码映射为 `network_unavailable`/`no_speech`/`engine_busy`/`permission_denied`/`language_unavailable`/`speech_service_error` 等。
- 降级边界：宿主桥缺失或超时（status 5 s、start 30 s、poll 5 s、cancel 4 s）返回 `capability_unavailable`；宿主 `engine_unavailable`/`engine_busy`/解码错误码原样透传；同一时刻仅一个系统识别任务（宿主返回 `engine_busy`）。非 Android 或单测环境不启用该后端。

## 测试

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
$env:CARGO_TARGET_DIR='D:\gpui-target-media'
Set-Location D:\gpui-worktrees\media\nsh

# TS：15 项媒体测试（波形、真实 WAV 分析/重采样、真实 MP4 探测/抽帧、SRT、ASR 假后端成功/失败/无模型/取消、原生引擎检测）
nsh test src/media/media.test.ts

# Rust 扩展单测（含媒体探测/解码/ASR 作业形状；live_transcribe_file 默认 ignore）
cargo test --manifest-path ext/myt-core/Cargo.toml --offline

# 手动真实转写冒烟（需本机 Python310 + faster_whisper + 模型缓存）
$env:MYT_ASR_LIVE_WAV='<任意 16k 单声道 WAV 路径>'
cargo test --manifest-path ext/myt-core/Cargo.toml --offline live_transcribe -- --ignored --nocapture
```

已验证：本机（Windows，Python 3.10 + faster-whisper 1.2.1 + `models--Systran--faster-whisper-small.en` 缓存、ffmpeg 9.0.2）对 SAPI 生成的英文语音 WAV 真机跑通完整作业，输出 `Hello, this is a local transcription test for my transcript`。
