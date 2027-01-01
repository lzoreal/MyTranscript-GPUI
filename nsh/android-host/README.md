# MyTranscript Android 原生宿主（nsh/android-host）

`nsh package --target android` 打底的 APK 里，本目录提供一个预构建的 Kotlin 宿主库（AAR），通过
nsh 的 `android.libraries` 并入 APK，并由 `NshView.handle/send` 与应用进程里的 JS 通信。它负责
Android 系统集成：前台服务与播放生命周期、MediaSession 与通知栏播控、桌面小组件、锁屏/灵动岛/AOD
歌词桥接（HyperOS 焦点通知协议）、深链、通知权限请求、文件选择与分享。

TS 适配层在 [`../src/platform/android.ts`](../src/platform/android.ts)，最小接线在
[`../src/store.ts`](../src/store.ts)（MediaSession 所有权护栏）与 [`../App.tsx`](../App.tsx)（会话/歌词同步、
transport/深链监听、首次播放时请求通知权限）。

## 目录

```
android-host/
  build.ps1 / gradlew / gradlew.bat / gradle/    Gradle 9.6.1 wrapper（AGP 9.3.1 + Kotlin 2.2.10）
  settings.gradle.kts / build.gradle.kts / gradle.properties
  nsh-stub/        compileOnly 的 NshView / NshHostReply 编译桩（不打进 AAR）
  host/            Kotlin 宿主库（namespace com.myt.nshhost，compileSdk 36，minSdk 26）
  prebuilt/
    nsh-android-host.aar   宿主库（manifest 组件/权限/queries + layout/drawable/xml/strings）
    kotlin-stdlib.jar      Kotlin 2.2.10 运行时（AAR 不含 stdlib，必须一并列入 libraries）
  host/src/test/...  HostLyricRules / HostMediaRules / HostAsrRules / HostNetworkRules / FloatingSubtitleRules 纯逻辑单测（33 项，JVM 单测，无需设备）
```

## 构建

依赖：JDK 21、Android SDK（build-tools / platform 36）、Gradle 缓存（本机 `GRADLE_USER_HOME=D:\gradle-home`，
离线即可编译）。

```powershell
$env:ANDROID_HOME='D:\Android\Sdk'; $env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'; $env:Path="$env:JAVA_HOME\bin;$env:Path"
$env:GRADLE_USER_HOME='D:\gradle-home'

pwsh -File nsh/android-host/build.ps1 -Tests          # 单测 + 重新导出 prebuilt/
pwsh -File nsh/android-host/build.ps1                 # 只导出 prebuilt/
pwsh -File nsh/android-host/build.ps1 -Online         # 允许联网解析
```

`prebuilt/` 已提交，`nsh package` 不调用 Gradle；改了 Kotlin 才需要重跑 `build.ps1` 并提交
`nsh-android-host.aar`。资源统一用 `resources.getIdentifier(name, type, packageName)` 动态取
（aapt2 合并时重新分配 ID，库代码不生成 R 类）。

打包（在 `nsh/` 下；`nsh.json` 已列 `android.libraries` 与 `capabilities`）：

```powershell
nsh package --target android --abi arm64-v8a,x86_64 --out dist\android\debug     # 调试，含模拟器 x86_64
nsh package --target android --abi arm64-v8a,armeabi-v7a --out dist\android\release
```

不递增 `version`/`build`（仅正式发布才改）。release 默认用 debug key 签名（`--keystore/--key-alias/
--keystore-password` 可换正式签名）。不同产物务必用不同 `--out`。

## 合并进 APK 的组件（来自 AAR manifest）

| 组件 | 权限/导出 | 作用 |
| --- | --- | --- |
| `HostInitProvider` (`${applicationId}.hostinit`) | exported=false | 进程启动即初始化 `HostRuntime`、注册 ActivityLifecycleCallbacks |
| `HostFileProvider` (`${applicationId}.hostfiles`) | exported=false, grantUriPermissions | 分享文件时的 content:// 来源 |
| `PlaybackService` | exported=false, foregroundServiceType=mediaPlayback | 前台服务（通知 id 4201，channel `myt_playback`）；MediaSession（`myt-playback`），处理 prev/play-pause/next/stop 与耳机媒体键；音频变为 noisy 时暂停并回报 |
| `FloatingSubtitleService` | exported=false, foregroundServiceType=specialUse | 系统悬浮字幕窗（通知 id 4217，channel `myt_floating_subtitle`，`PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 声明）；`WindowManager` `TYPE_APPLICATION_OVERLAY` 面板，显示当前句（主字幕）/下一句（副字幕）/时间范围；全屏拖动（纵向夹在屏幕内）；暂停、关闭开关或无权限即停服移除窗口 |
| `TransportReceiver` | exported=false | 通知栏按钮广播 `com.myt.nshhost.action.TRANSPORT`（extra `transport`）与停止/删除通知 |
| `PlaybackWidgetProvider` | exported=true，`APPWIDGET_UPDATE` + `@xml/widget_myt_info` | 桌面小组件（标题/状态 + 上一首/播放暂停/下一首）；自定义动作 `com.myt.nshhost.action.WIDGET_TRANSPORT` |
| `DeepLinkActivity` | exported=true, translucent, scheme `myt` | `myt://` VIEW 入口，转交 `HostRuntime.deliverDeepLink`，回到桌面（back）取消 |
| `HostSaveActivity` | exported=false, translucent | `myt.android.files.save` 的 `ACTION_CREATE_DOCUMENT` 壳，结果回 `HostRuntime.completeSave` |
| `HostPermissionActivity` | exported=false, translucent | 请求 `POST_NOTIFICATIONS` / `RECORD_AUDIO` 的透明壳（不依赖 androidx） |
| `HostPickerActivity` | exported=false, translucent | `ACTION_OPEN_DOCUMENT` 文件选择壳（文本读文本、其他给 base64，默认上限 1 MiB/文件、最多 8 个） |

权限：`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS`、`RECORD_AUDIO`（`uses-feature microphone required=false`）、`SYSTEM_ALERT_WINDOW`（悬浮字幕，`Settings.ACTION_MANAGE_OVERLAY_PERMISSION` 授权，无运行时弹窗）。
`<queries>`：声明 `android.speech.RecognitionService` intent，满足 targetSdk 30+ 包可见性，使 `SpeechRecognizer.isRecognitionAvailable` / `isOnDeviceRecognitionAvailable` 能看到系统识别服务。

## JS ↔ 原生协议

JS 用 `host.call(name, data, {timeout})`，宿主用 `reply.resolve(map)`/`reply.reject(msg)`；宿主用
`NshView.send(event, data)` 推事件，JS 用 `host.on(event, cb)` 订阅。事件在视图未挂载时排队（深链先存
`pendingDeepLink`，`NshView` attach 后发送，nsh 自身也会缓冲给未注册监听的 TS 侧）。

`host.call` 方法：

| 名称 | 入参 | 返回 |
| --- | --- | --- |
| `myt.android.status` | `{}` | 宿主版本、包名、SDK、厂商/型号、`hyperOs`、`focusProtocol`（`none`/`legacy`/`focus_v3`）、`lyricsAvailable`、通知权限、服务/会话状态、深链 scheme、FileProvider authority、当前会话摘要、`limitations[]` |
| `myt.android.system.info` | `{}` | status 全部字段 + `navigationMode`（gesture/gesture_two_button/buttons/unknown）、屏幕 dp/density/locale、当前 Activity 的 `insets{leftDp,topDp,rightDp,bottomDp}`、`windowFocused`、`safeAreaNote` |
| `myt.android.session.update` | `AndroidSessionPayload`（见 `android.ts`） | `{ok, serviceRunning, notificationPermission}`；驱动服务启动/停止、MediaSession 元数据与状态、通知、小组件刷新 |
| `myt.android.session.state` | `{}` | 宿主缓存的最近会话 |
| `myt.android.lyrics.update` | `AndroidLyricsPayload`（`enabled/synced/trackTitle/artist/stationName/positionMs/lines[{timeMs,text}]`） | `{published, protocol, reason, hyperOs, activeLine}`；`enabled=false` 或空行则取消歌词通知 |
| `myt.android.lyrics.state` | `{}` | `{protocol, hyperOs, available}` |
| `myt.android.permissions.status` | `{name:"notifications" \| "microphone"}` | `{name, status:"granted"\|"prompt"\|"unsupported", notificationsEnabled}`；`microphone` 对应 `RECORD_AUDIO` 运行时权限 |
| `myt.android.permissions.request` | `{name:"notifications" \| "microphone"}` | 异步 `{name, status:"granted"\|"denied"\|"cancelled"}`（系统弹窗结果）；已有请求时 reject `permission_request_in_progress`，未知权限 reject `unsupported_permission` |
| `myt.android.lifecycle.state` | `{}` | `{state:"foreground"\|"background"}`（按已 start 的 Activity 计数，辅助透明 Activity 切换不闪烁） |
| `myt.android.files.pick` | `{mimeTypes?, multiple?, maxBytes?, cacheFile?}` | `{files:[{name, size, mime, text? \| base64?, tooLarge?, path?, error?}]}`；取消返回空数组。`cacheFile:true` 时宿主把文件流式复制到 cacheDir/host-import/ 并返回 `path`（单文件默认上限 256 MiB、最高 512 MiB，保留最近 12 个导入），不走 base64 桥；默认仍为 ≤8 MiB 且 base64 ≤512 KiB |
| `myt.android.files.save` | `{name, mime?, text? \| base64? \| path?}` | 拉起系统 `ACTION_CREATE_DOCUMENT`（`HostSaveActivity`，内容保存在宿主 pending 状态不经 Intent 传递），工作线程写入：成功 `{saved:true, uri, name, mime, size}`，取消 `{saved:false, cancelled:true}`，失败 `{saved:false, errorCode:"io_error", error}`；reject `save_in_progress`/`no_content`/`file_too_large`/`file_not_saveable`。上限：base64 64 MiB、text 32 MiB、`path` 仅 cache/files 内 ≤512 MiB |
| `myt.android.share.text` | `{text, title?}` | `{shared, via:"chooser"}` |
| `myt.android.share.file` | `{name, base64 \| path}` | `{shared, uri, name, mime}`；`path` 只允许应用 cache/files 目录内、≤32 MiB |
| `myt.android.deeplink.current` | `{}` | `{url}`（最近一次 `myt://`，无则空串） |
| `myt.android.widget.refresh` | `{}` | `{ok:true}` |
| `myt.android.overlay.status` | `{}` | `{ok, enabled, serviceRunning, overlay:"granted"\|"denied", canDrawOverlays, sanitized?}`；开关持久化在宿主 `overlay_enabled_v1`。若开关开着但悬浮窗权限已被收回：本次读取即把开关落盘为关、停服并清空字幕帧，返回 `enabled:false, sanitized:true` |
| `myt.android.overlay.settings` | `{}` | `{ok, opened}`；`ACTION_MANAGE_OVERLAY_PERMISSION`（带 `package:` URI）→ 无此入口回退不带 URI 的同 action → 再回退 `ACTION_APPLICATION_DETAILS_SETTINGS`；都失败返回 `{ok:false, opened:false, errorCode:"settings_unavailable"}` |
| `myt.android.overlay.setEnabled` | `{enabled:boolean}` | 关：落盘 false、停服、清空字幕帧。开：无悬浮窗权限则拒绝（`ok:false, errorCode:"overlay_permission_missing", enabled:false`，不落盘为开）；有权限则落盘 true 并按当前会话同步服务，返回与 `status` 同形（`ok:true`） |
| `myt.android.overlay.update` | `{title, header, primary, secondary, footer}` | `{ok:true, stored:true, visible}`；`title` 为帧所属曲目标题（宿主只在与会话 `title` 一致时采用该帧），字段压缩空白并截断（title 160 / header 120 / primary 240 / secondary 200 / footer 48），主字幕为空回退 `悬浮字幕已开启`；服务在跑时立即重绘 |
| `myt.android.media.status` | `{}` | `{ok, probe, frame, analyze, wav16k, ffmpeg:false, backend, targetSampleRate}` |
| `myt.android.media.probe` | `{base64 \| path \| uri, name?}` | 工作线程执行 `MediaExtractor`/`MediaMetadataRetriever`，返回 `{ok, errorCode?, error?, format, container, mime, durationSecs, sizeBytes, streams[{kind, codec, durationSecs, width, height, sampleRate, channels, bitDepth, bitrateKbps}]}` |
| `myt.android.media.frame` | `{base64 \| path \| uri, name?, timeSecs, maxWidth?}` | `MediaMetadataRetriever.getFrameAtTime`（优先同步帧，回落最近帧）→ 等比缩放 JPEG(85) base64，返回 `{ok, errorCode?, error?, base64, mime, width, height, timeSecs, bytes}` |
| `myt.android.media.analyze` | `{base64 \| path \| uri, name?, bucketMs?}` | `MediaCodec` 解码 PCM（16-bit/float、多声道下混）→ 与 Rust 同口径的帧 RMS 分桶，返回 `{ok, format, sampleRate, channels, bucketMs, durationSecs, peaks[], peak, rmsMean, silences[{start,end}]}` |
| `myt.android.media.wav16k` | `{base64 \| path \| uri, name?, outputPath?}` | `MediaExtractor`+`MediaCodec` 解码 + 流式线性重采样为 16 kHz 单声道 16-bit WAV，返回 `{ok, base64?, outputPath?, sampleRate:16000, channels:1, samples, durationSecs, peak, usedFfmpeg:false}`；≤16 MiB 直接回 base64，更大时回缓存文件路径；`outputPath` 仅允许 cache/files 目录内 |
| `myt.android.media.*` 降级 | — | 每个入口捕获异常并返回 `{ok:false, errorCode, error}`（`invalid_input`/`input_too_large`/`io_error`/`unsupported_format`/`unsupported_codec`/`invalid_media`/`no_frame`/`decode_failed`/`timeout`），不伪造帧或音频数据 |
| `myt.android.asr.status` | `{}` | `{ok, backend, version, reason, platform:"android"}`；引擎选择：`vosk`（存在 `org.vosk.Recognizer` 且 `files/vosk/model/{am/final.mdl,conf/model.conf}` 就绪）→ `android-speech-ondevice`（Android 13+ API 33 且 `isOnDeviceRecognitionAvailable`）→ `android-speech`（Android 13+ API 33 系统识别器 + `EXTRA_PREFER_OFFLINE`）；都不可用时 `ok:false` 且 `reason` 列出缺失项 |
| `myt.android.asr.start` | `{base64 \| path \| uri, name?, model?, language?, maxSecs?}` | 异步入队；成功 `{ok:true, jobId}`，失败 `{ok:false, errorCode, error}`（`engine_unavailable` / `permission_denied`（系统识别器未授 `RECORD_AUDIO`，先请求 `microphone` 权限）/ `engine_busy` / `invalid_input`）。工作线程先 `HostMedia.prepareWav16k` 解码（按 `maxSecs` 截断），再转写 |
| `myt.android.asr.poll` | `{jobId}` | `{jobId, state:"running"\|"done"\|"error"\|"cancelled"\|"unknown", phase, pct, atSecs, durationSecs, segments[{t,end,text}], errorCode, error, model, language}` |
| `myt.android.asr.cancel` | `{jobId}` | `{ok:true, cancelled:boolean}`；Vosk 在分块间响应取消，系统识别器 `cancel()+destroy()` 并唤醒等待 |
| `myt.android.asr.*` 边界 | — | Vosk 返回逐句词级时间戳；系统 `SpeechRecognizer` 只返回整段文本（无时间戳），返回单个 `[0, durationSecs]` 真实文本分段（时间粗粒度、不伪造）；系统错误码映射为 `network_unavailable`/`no_speech`/`engine_busy`/`permission_denied`/`language_unavailable`/`speech_service_error` 等；当前 APK 未打包 Vosk JNI，默认走系统识别器 |

宿主推给 JS 的事件：

- `myt.android.transport` `{action:"play"|"pause"|"toggle"|"next"|"prev"|"stop"|"seek", positionMs?, at}`：
  来自通知栏按钮、MediaSession 回调（锁屏/蓝牙/媒体键）、小组件（进程不在时先拉起应用再投递）、noisy 暂停。
- `myt.android.audiofocus` `{state:"becomingNoisy"}`（见下方「音频焦点」）。
- `myt.android.lifecycle` `{state:"foreground"|"background", at}`：首个 Activity start 或最后一个 Activity stop 时发送。
- `myt.android.deeplink` `{url}`：`DeepLinkActivity` 收到 `myt://` 后转发。

TS 适配层的降级：非 Android 或 `host.available()` 为假时，`nativeMediaHostActive()` 为假，所有 `sync*`
为空操作；`pickFiles` 退回 nsh `Picker.pickFiles` 并读文本；`shareText` 退回 `Clipboard.writeText`；
`shareFile` 返回 `false`；`onDeepLink` 仍订阅 `UrlScheme.on("open")`；`parseDeepLink`/`parseTransportAction`/
`activeLyricIndex`/`base64Encode` 为纯函数。所有 host.call 带超时并吞掉异常，顶层不调用 `host.post`。

## 深链

`myt://` scheme 由宿主的 `DeepLinkActivity` 接管（没有在 nsh.json 写 `"schemes"`，避免与宿主争同一 scheme）：

- `myt://player` / `myt://now-playing` → 播放器
- `myt://home`、`myt://radio`、`myt://library`、`myt://me`（`settings` 别名）
- `myt://themes`、`myt://plugins`、`myt://appearance`、`myt://about` → 「我的」下对应页面
- `myt://radio?station=<id>` → 切到电台页；若 `stationById(id)` 存在则直接 `playStation(..., {openPlayer:true})`
- 未知 host 回落首页；非 `myt` scheme、超过 2048 字符或含控制字符拒绝

冷启动：`DeepLinkActivity` 把链接存进 `pendingDeepLink` 并唤起 `AppActivity`，`HostRuntime` attach 到
`NshView` 后 `send("myt.android.deeplink", {url})`，由 nsh 缓冲到 App 的 `onDeepLink` 监听注册后送达。

## 桌面小组件

`PlaybackWidgetProvider` 显示标题与状态（播放中/已暂停/已停止），按钮发
`com.myt.nshhost.action.WIDGET_TRANSPORT`（extra `transport` = toggle/prev/next），点击主体打开应用。
数据来自 `HostStore` SharedPreferences（`myt_nsh_host`：`session_v1` / `lyrics_v1` / `last_deeplink_v1` / `overlay_enabled_v1`）。
**限制**：应用进程被杀后小组件只能拉起应用并投递 transport 事件，不能原生直接起播。

## 系统悬浮字幕（TYPE_APPLICATION_OVERLAY）

旧 Android `FloatingSubtitleService` / `FloatingSubtitleBus` / `FloatingSubtitleController` 的 nsh 对应实现：

- **开关与权限**：开关真值是宿主 `HostStore` 的 `overlay_enabled_v1`（对应旧 `prefs.moduleFloat`），TS 不另存一份；
  设置页「设置 → 系统与通知」新增「悬浮字幕」开关、「悬浮窗权限」状态行、「去授权 / 权限设置」按钮与
  「悬浮字幕服务」运行状态行（仅在宿主可用时显示）。旧 Android 的 `moduleTranscript` 开关在 nsh 中不存在
  （文字稿/歌词是核心能力，无模块开关），因此不再作为悬浮字幕的前置条件。
- **生命周期**（对照旧 `FloatingSubtitleController.syncService`）：仅当 `enabled && canDrawOverlays && session.hasTrack && session.isPlaying`
  时驻留前台服务；每次 `myt.android.session.update` 都调用 `HostFloatingOverlay.syncWithSession`，
  所以暂停/停止/切到无曲目即停服移除窗口，恢复播放即重新拉起——不依赖 TS 页面是否挂载。
  `overlay.setEnabled(true)` 也复用同一同步逻辑（暂停时开启只落盘开关，不立即起窗，对齐旧行为）。
- **默认文案**：服务刚起、尚无任何帧时显示旧默认 `悬浮字幕已开启`；无曲目时 TS 帧为 `还没有正在播放的单集`，
  有曲目但无文字稿/歌词时为 `暂无字幕`（不伪造句子）。旧版主/副字幕是「英文原句 + 中文翻译」；
  nsh 文字稿没有译文，因此主字幕 = 当前句，副字幕 = 下一句，页脚 = `m:ss–m:ss`（最后一句无下一句时为起始 + 4s，与桌面字幕一致）。
- **帧来源与优先级**（`FloatingSubtitleRules.resolve`）：
  1. TS `myt.android.overlay.update` 推送的帧（带 `title`，仅当 `title == session.title` 时采用，避免切曲后残留上一首）；
     Android 播放器页 `effect` 在 `track()/playback()` 变化时推送，另在真宿主上安装 500ms 轻轮询
     （`ensureFloatingSubtitleWatcher`，仅在 `hostAvailable()` 时启动），页面卸载/应用退后台后仍能跟随当前句；
  2. 宿主从全局同步的 `lyrics.update`（`lyrics_v1`）+ `session.update` 的 `positionMs` 自行推导当前/下一行歌词，
     用于不挂播放器页时的音乐曲目（`FloatingSubtitleRules.lyricFrame`）；
  3. 以上都没有时回退默认文案。`lyrics.update` 后宿主也会请求服务重绘。
- **窗口与交互**：`TYPE_APPLICATION_OVERLAY`、`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`、`TOP|START`，
  初始 x=18dp、y=屏高 66%，宽 `min(屏宽 92%, 480dp)` 减内边距；深色圆角 16dp 底（`#EB101018` + 1dp 33% 白描边），
  标题 10sp `#8FE4D7` 粗体、主字幕 16sp 白色粗体（最多 2 行）、副字幕 13sp `#D6FFFFFF`（最多 2 行）、页脚 10sp `#99FFFFFF`；
  4dp 拖动阈值，纵向夹在 `[-12dp, 屏高-48dp]`，横向不设限；单击无动作（与旧版一致），通知栏点击打开应用。
- **降级**：非 Android / 无宿主 / Web 下 `overlayStatus()` 返回 `null`、`openOverlaySettings()` 返回 `false`、
  `setFloatingSubtitleEnabled()` 返回 `null`、`syncFloatingSubtitle()` 为空操作且不启动轮询定时器；
  设置页显示权限「不可用 / 未连接宿主」，开关保持关闭，触发开关或「去授权」只给提示，不伪造已开启或运行中。
- **已知限制**：播客文字稿行只由 TS 帧提供——若从未打开过播放器页/设置页（宿主未启用 TS 轮询）就起播，悬浮窗只会显示
  默认文案或已有歌词；应用进程被杀后不自动重建悬浮窗（`START_NOT_STICKY`）；覆盖窗不持久化拖动位置；
  旧版模块开关文案「可在应用设置 → 模块开关中关闭」改为 nsh 实际路径「可在应用设置中关闭」。

## 锁屏 / 灵动岛 / AOD 歌词（HyperOS 焦点通知桥接）

- 标准 Android（非小米或非 HyperOS）：`protocol=none`，锁屏/通知栏仅显示 MediaSession 的标题、歌手、
  播放进度与上一首/暂停/下一首控件，**不发歌词通知**。
- HyperOS 1：`protocol=legacy`，发布普通常驻 BigText 通知（标题=当前歌词行、文本=下一行/曲目信息），
  免 Root 的通知栏/锁屏可见；`miui.focus.param` 只携带基础字段。
- HyperOS 2+：`protocol=focus_v3`，构建 FocusTemplateV3 载荷（含 `aodTitle`、`bigIslandArea`、`smallIslandArea`），
  写到通知的 `miui.focus.param` extra；**是否展示焦点通知/超级岛/灵动岛/AOD 文字取决于系统白名单**，
  结果 reason=`focus_v3_whitelist_dependent`。
- 版本判定用普通反射读 `ro.mi.os.version.name`，失败回退 `Build.DISPLAY`/`Build.INCREMENTAL` 含 `HYPEROS`/`OS`；
  **未移植**旧 Android 工程的 `HiddenApiBypass` 隐藏 API 与 `XiaomiAurogonNetworkGate`（XMSF 校验旁路），
  不修改系统、不阻断/伪造 `com.xiaomi.xmsf` 校验。
- 歌词行由 `HostLyricRules.frameFor` 计算（`activeIndex` 二分，`cleanText` 去控制字符/压缩空白，
  单行裁剪 32 字，AOD 标题为空时回退当前行/曲名）；TS 侧按「当前行索引 + 当前/下一行文本」去重，
  只在换行时调用 `lyrics.update`（每 ~10s 或状态变化才推 `session.update`）。
- `status.limitations[]` 在运行时列出上述限制（含中文说明）。

## 音频焦点与耳机键

- **音频焦点归 nsh `AudioPlayer` 独占**：`AudioPlayer` 播放时自己 `requestAudioFocus(GAIN)`，暂停/结束时释放。
  实测在同一进程里宿主服务再申请一次焦点，会让两个 client 在每次起播时互相抢焦（服务拿到焦点后播放器一申请，
  服务立刻收到 `AUDIOFOCUS_LOSS` 并派发 pause，应用刚播放就被暂停）。因此宿主**不再重复申请焦点**。
  后果：系统级焦点丢失（来电等）由 nsh 播放器自行暂停，但 nsh 不会把这次暂停回写给 store，界面状态可能
  滞后到下一次操作——这是 nsh `AudioPlayer` 的既有边界，列入未解决/设备限制。
- 宿主保留：`ACTION_AUDIO_BECOMING_NOISY` 监听（拔耳机/断蓝牙 → 发 `myt.android.audiofocus{becomingNoisy}`
  与 `transport pause`），以及 MediaSession 的 `onMediaButtonEvent`/`onPlay/onPause/onSkipToNext/onSkipToPrevious/
  onStop/onSeekTo`（耳机线控、蓝牙按键、锁屏控件统一走 `myt.android.transport`）。
- `App.tsx` 对 `transport` 的处理：`play` 仅在未在播时 `togglePlayback()`，`pause` 仅在在播时 `togglePlayback()`，
  `toggle` 直接切，`next`/`prev`/`stop`/`seek(positionMs/1000)` 对应 store 动作；`ended` 状态下收到 `play` 会重播当前曲目。

## 权限请求、文件选择、分享

- **通知权限**：`App.tsx` 在 Android 原生宿主激活且首次进入 `playing` 时调用 `notificationPermission()`；
  状态为 `prompt` 才调用 `requestNotificationPermission()`（每进程一次，不反复弹窗；被拒绝后需去系统设置开启）。
  `HostPermissionActivity` 透明壳内调用 `requestPermissions`，结果回传 `HostRuntime.completePermission`。
- **文件选择**：`pickFiles` 优先原生 `myt.android.files.pick`（`HostPickerActivity` 使用 `ACTION_OPEN_DOCUMENT`，
  按 MIME 过滤；文本类返回 `text`，其余返回 `base64`；单文件默认上限 1 MiB、多选最多 8 个、超限标 `tooLarge`），
  失败或非 Android 降级 nsh `Picker.pickFiles`。
- **分享**：`shareText` 走系统分享面板（`ACTION_SEND text/plain`），无宿主时退回剪贴板并返回 `"clipboard"`；
  `shareFile` 写 cache `host-share/<name>` 后经 `HostFileProvider` 以 `ACTION_SEND` + `FLAG_GRANT_READ_URI_PERMISSION`
  分享（名称去路径分隔符/控制字符，≤32 MiB），无宿主返回 `false`。

## 返回手势与边到边安全区

- 主界面由 nsh 的 `AppActivity` + `NshView` 负责 edge-to-edge 与预测式返回；`App.tsx` 根容器已有
  `safe-area-inset-*` padding。宿主不拦截主界面返回键。
- 宿主导出的辅助 Activity 全部 `translucent` 且不进入最近任务：`DeepLinkActivity` 转发链接后 finish；
  权限/文件选择壳在用户取消或返回时把 `cancelled`/空结果 resolve 回 Promise，back 即取消，不改变应用导航栈。
- `system.info` 提供 `navigationMode`、`insets{leftDp,topDp,rightDp,bottomDp}`（系统栏+刘海，`WindowInsets.Type.systemBars() | displayCutout`）、
  屏幕 dp/density/locale，供 TS 侧按手势/三键与安全区做布局微调；`safeAreaNote` 说明边界归属。

## MediaSession 所有权与 store 护栏

nsh standalone APK 自带一个 Android MediaSession 模块（发静音 MediaStyle 通知、只支持 play/pause/stop，
无前台服务、无上一首/下一首）。Android 原生宿主激活时由 `PlaybackService` 接管唯一 MediaSession 与前台服务：

- `nativeMediaHostActive()` = `platform.os === "android" && host.available()`；
- `store.ts` 在其为真时跳过 nsh `MediaSession` 的 4 处调用（`bindMediaSession`、`syncMediaState`、
  `startTrack` 写 `MediaSession.metadata`、`stopPlayback` 清空），否则原路径不变（桌面/Web/测试行为零变化）。
- 已知边界：若在某个带 libraries 的 `nsh run` 开发宿主里 `host.available()` 为真但原生 handler 未注册，
  `syncSession` 会静默失败且 nsh 内置 MediaSession 被跳过；打包 APK 不受影响。

## 已在设备上验证（Android 15 / API 35 模拟器，Samsung SM-A5360 x86_64，`emulator-5554`）

- `adb install -r dist/android/debug/MyTranscript.apk` 成功（含 arm64-v8a + x86_64）。
- 启动后 logcat：`MytHost: host initialized sdk=35 device=Samsung SM-A5360`、`MytHost: NshView attached (com.longbridge.nsh.AppActivity)`、
  `MytHostLyrics: HyperOS focus protocol=NONE setting=0 os=`。
- 合并清单：9 个宿主组件、4 项权限、`<queries>` `RecognitionService`、`${applicationId}` 已替换为 `com.myt.cover.nsh`（`hostinit`/`hostfiles`）；
  dex `classes2.dex` 含 `com.myt.nshhost` 与 kotlin stdlib；资源 `layout/widget_myt`、`xml/widget_myt_info` 已并入。
- 首页点「播放」：`PlaybackService` 启动（`Background started FGS: Allowed`），MediaSession `com.myt.cover.nsh/myt-playback`
  `state=PLAYING` 且 position 递增，`metadata: 夜航 / MyTranscript Studio · 内置试听 / MyTranscript`；
  通知记录 `id=4201 channel=myt_playback category=transport flags=ONGOING_EVENT|NO_CLEAR|NO_DISMISS`，
  `android.template=android.app.Notification$MediaStyle`，actions 含「暂停」「停止」，`contentIntent` 打开应用。
- 移除宿主侧抢焦后重新安装验证：起播不再被立即暂停（修复前 MediaSession 在起播瞬间被宿主 pause 成 PAUSED）。
- `adb shell cmd media_session dispatch play`（曲目 ended 后）→ 应用重播，MediaSession 回到 PLAYING、position=0；
  `dispatch pause` 的暂停路径亦经同一 `sessionCallback → transport → App` 链路（停止时 `STOPPED` 为曲目结束态）。
- `dumpsys appwidget` 已注册 `com.myt.cover.nsh/com.myt.nshhost.PlaybackWidgetProvider`。
- 通知权限（模拟器上 `POST_NOTIFICATIONS` 初始 `granted=false`）：首次播放进入 `playing` 时自动弹出系统对话框
  「要允许“MyTranscript”向您发送通知吗？」（透明壳 `HostPermissionActivity` 出现在任务栈）；
  点「允许」后 `dumpsys package` 显示 `POST_NOTIFICATIONS: granted=true`，通知变为
  `flags=ONGOING_EVENT|...|FOREGROUND_SERVICE|...`、`actions=3`（上一首/暂停/下一首）。
- 热启动深链：应用在前台时 `adb shell am start -a android.intent.action.VIEW -d "myt://radio?station=cooltv%3As_dd41d8ec_e2a78c50"`
  → 播放器页直接切到「抚州交通音乐广播」，MediaSession 元数据同步为电台名/直播电台，触发 `playStation`。
- 冷启动深链：`am force-stop` 后 `am start -a android.intent.action.VIEW -d "myt://themes"` → 进程冷启动后直接落在
  「我的主题」页（`pendingDeepLink` 在 `NshView` attach 后投递成功）。

## 未验证 / 设备限制（须在真机补测）

- 小米/HyperOS 真机（无设备）：`legacy`（BigText 长驻通知）与 `focus_v3` 的 `miui.focus.param` 焦点通知、
  锁屏歌词、超级岛/灵动岛、AOD 息屏歌词展示效果与白名单命中情况；非小米设备仅验证了 `protocol=none` 不发歌词。
- 实体设备耳机线控/蓝牙媒体键、拔耳机 `ACTION_AUDIO_BECOMING_NOISY`、来电等系统焦点丢失（见「音频焦点」边界）。
- 通知权限的「不允许」与按返回取消两种分支（已实点验证「允许」；拒绝/取消由 `HostPermissionActivity` 的
  `onRequestPermissionsResult`/`completePermission("cancelled")` 处理，未实点）。
- 桌面小组件的添加、点击与三键操作（仅验证了 provider 注册与刷新调用链）。
- 文件选择（`HostPickerActivity`）与文本/文件分享到第三方应用、大于 1 MiB 的 tooLarge 处理（仅静态并入清单与
  TS 降级单测，未在真机 UI 触发）。
- 系统返回手势/预测式返回与三键导航下的辅助 Activity 取消行为；实体刘海/挖孔设备上的 `insets` 数值。
- arm64-v8a 真机运行（模拟器为 x86_64，APK 同时含 arm64-v8a 与 x86_64）。
- 系统悬浮字幕：`SYSTEM_ALERT_WINDOW` 授权页跳转与返回后权限回读、`TYPE_APPLICATION_OVERLAY` 窗口在真机/模拟器上的
  实际显示与层级、全屏拖动与纵向上限、暂停/恢复时前台服务（`specialUse`）启停与 Android 14/15 通知栏呈现、
  悬浮窗开启且应用退后台时继续跟随当前句、`overlay_enabled_v1` 跨进程重启后的行为、撤销权限后 `sanitized` 路径。
- release 变体仅用 debug key 打占位包，未做正式签名与混淆验证。

## 自主设计决策速记

1. AAR + `kotlin-stdlib.jar` 预构建提交到 `prebuilt/` 并经 `nsh.json android.libraries` 引入，而不是让 nsh 解析 Maven 或改 nsh 打包器；本机离线 Gradle 缓存即可重出 AAR。
2. 深链自建 `DeepLinkActivity` trampoline 而非在 nsh.json 写 `"schemes": ["myt"]`：避免与 nsh 自带 scheme 入口抢同一 authority，同时 TS 仍监听 `UrlScheme.on("open")` 以兼容未来官方 schemes。
3. MediaSession 由原生宿主独占，TS `store.ts` 仅在 `nativeMediaHostActive()` 时跳过 nsh 内置 MediaSession 的 4 处调用；首页/播放器/电台页面零改动。
4. 音频焦点不双申请：nsh AudioPlayer 是唯一焦点 client，宿主只做 becoming-noisy 与媒体键；实测双申请会导致起播即暂停。
5. 不移植 `HiddenApiBypass` 与 XMSF 校验旁路，HyperOS 焦点通知只走普通反射 + 公共通知 extra，白名单依赖写入 `limitations` 与 README。
6. 库内资源全部 `getIdentifier` 动态取（aapt2 重新分配 ID，AAR 不带 R 类）；`nsh-stub` 用 `compileOnly`，AAR 不含 `com.longbridge.nsh` 类。
7. 不引入 androidx：权限/文件选择用透明 Activity + 平台 `requestPermissions`/`ACTION_OPEN_DOCUMENT` 实现；通知与小组件用平台 API 与自绘 drawable。
8. `nsh.json` 写宽松显式 capabilities（含 `host: ["myt.android.*"]`），因声明 `host` 后其余能力必须显式列出，否则既有音频/网络/剪贴板等功能会被拒。
9. 通知权限只在首次进入 `playing` 时请求一次（每进程），不在启动时打扰；用户拒绝后不反复弹。
10. debug/release 用不同 `--out`，不递增 `version`/`build`；release 以 debug key 占位签名，正式发布再传 `--keystore` 等参数。
11. 会话/歌词同步在 TS 适配层做去重（会话按 10s 位置桶，歌词按当前行索引与相邻行文本），避免 4Hz 进度事件刷爆 host 通道。
12. 悬浮字幕开关真值放宿主 `overlay_enabled_v1` 而非 TS Storage：暂停/恢复的服务同步发生在宿主 `session.update` 热路径上，单真值可避免双写不一致；TS 只把 `status/sanitized` 如实映射到 UI。帧去重沿用 `syncLyrics` 的 last-key + 单飞行合并写法；TS 侧 500ms 轮询只在真宿主上安装，用于页面卸载后的持续跟随，不作为开关真值。
