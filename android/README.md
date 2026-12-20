# MyTranscript · Cover-Tint Android MVP

Kotlin + Jetpack Compose + Media3/ExoPlayer 原生复刻 `cover-tint-2026` 封面染色原型，位于 `gpui-probe/android/`，与共享 Rust 内核同仓。

- 包名：`com.myt.cover`
- 版本：`0.1.0-mvp`
- 最低 / 目标 SDK：26 / 37
- 构建产物：`app/build/outputs/apk/debug/app-debug.apk`

## 运行

环境需要 JDK 21、Android SDK（platform 37）与 Gradle wrapper。

```powershell
$env:ANDROID_HOME = 'D:\JDK'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
$env:GRADLE_USER_HOME = 'D:\gradle-home'
.\gradlew.bat :app:assembleDebug
```

安装到已连接设备或模拟器：

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -n com.myt.cover/.MainActivity
```

JVM 单元测试（不依赖设备）：

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

WebDAV 同步成功路径的本机端到端验收（debug-only 回环明文网络配置）：

```powershell
pwsh -NoProfile -File scripts\webdav-sync.ps1
```

脚本会自动启动 `scripts/mock-webdav.py`（仅监听宿主机 `127.0.0.1:<port>`，Basic `alice:secret123`），通过 `adb reverse` 暴露给模拟器，然后走真实界面配置 → 上传 → 远端预置进度/收藏 → 合并应用 → 重启恢复 → 错误密码 401；`app/src/debug/AndroidManifest.xml` 与 `app/src/debug/res/xml/network_security_config.xml` 只对 debug 构建放行 `127.0.0.1 / localhost / 10.0.2.2` 明文 HTTP，release 仍保持 `usesCleartextTraffic="false"` 且不附带该网络配置。

Gemini 成功响应的本机端到端验收（不访问真实 Google、不需要真实 Key）：

```powershell
pwsh -NoProfile -File scripts\ai-success.ps1
```

脚本启动 `scripts/mock-gemini.py`（监听宿主机 `127.0.0.1:18081`，`adb reverse` 暴露给模拟器，校验 `x-goog-api-key` 请求头，非 Gemini GET 透传），在界面把「代理与镜像」设为 `http://127.0.0.1:18081` 使 `NetRoute` 把 Gemini 请求改写到本机 mock，再依次验证：测试连接成功、AI 广告语义扫描（结果标「自我推广 · AI」并落盘 `ai_ads`）、AI 生成章节（3 章落盘 `ai_chapters`）、本集问答 AI 回答（`[0:05]` 解析为「跳到 0:05」引用胶囊）、阅读页查词「用 Gemini 释义」填入可编辑释义框；释放后移除 `adb reverse`、停止 mock 并清理应用数据。

当前覆盖：`TranscriptParser`（真实 1492 段双语稿、简单数组 / `lines` 两种形状、示例稿约束）、`PlaybackRules`（播完自动连播的下一集选择、睡眠/末集/无音频拦截、跳过片头的起始位置、逐句复读 `repeatTick` 回跳/倒数/暂停）、`ReaderStyle`（字号/行距缩放与边界钳制）、`TranscriptSearch`（中英文大小写不敏感查找、不重叠命中、按字段分组、上一处/下一处循环）、`RadioParsing`（HTTPS 电台解析/编解码/分类与内置兜底台）、`OpmlCodec`（嵌套 outline、转义与往返）、`SyncCodec`（导出 JSON 往返、旧 JSON 缺省与容错、合并策略与外部文件拒绝，含广告/摘录/精听/笔记新字段）、`StatsRules`（时长钳制、听完判定、节目 Top 5 与时长文案）、`StudyCards`（真实稿均匀取 4 张卡片、跳过缺译文行）、`PodcastRss`（RSS 频道/单集、audio/video enclosure、内联章节、Podcast Chapters JSON、时间码解析、外部源映射、URL 规范化、`podcast:person` 与 `podcast:alternateEnclosure` 解析）、`DownloadTaskCodec`（任务清单 JSON 往返、损坏条目容错与去重）、`VoskResultParser`/`AsrTranscriptCodec`（Vosk 词级时间戳解析、缺时间戳降级与离线稿缓存编解码）、`AdScan`（中英文广告/自我推广/寒暄规则、短段过滤、同类合并与分级上限、手动修正容差与合并、自动跳过候选、修正编解码）、`EpisodeAsk`（中英文检索词表、打分排序、上下文与提示词拼装、时间码与引用拆分、命中高亮）、`Excerpts`/`Intensive`（摘录取窗与句尾估算、500 上限、id 与导出 JSON、精听四步与进度/笔记编解码）与格式化工具（时长、时钟、剩余时间、倍速文案、其他音源体积），以及 `AiGeminiTest`（… 17 项）与 `DataManagementTest`（插件清单校验/zip/编解码、收听 CSV、笔记书签 Markdown、自动备份每天一份保留 7 份、WebDAV 地址规范化/远端 PUT·GET 往返与 401 认证失败，8 项），当前全工程 30 suites / 166 项，另加 `RustCoreTest`（JVM 无 `.so` 时安全降级并回退纯 Kotlin）。

## 共享 Rust 内核（JNI）

纯逻辑不写两遍：文字稿解析 / 查找 / 学习卡片挑句 / 阅读排版 / 广告区间扫描由同仓库 `crates/` 的 Rust crate 提供，Android 侧只做薄门面与回退。**文字稿解析已收敛到 `mt_core::transcript`**：桌面端 `src/transcript.rs` 只是 IO 薄层（缓存/拉取），解析规则（`parse` / VTT / 词时间戳 / 零时长词簇归一化 / Folia 加权补全）与 Android 共用同一份 Rust 实现。

- Rust 源码：`crates/mt-core/src/transcript.rs`（共享解析）+ `crates/mt-core/src/hash.rs`（`safe_id`，本机缓存文件名口径）+ `crates/mt-mobile`（移动端纯逻辑，复用 `mt-core`，含 `safe_names`）+ `crates/mt-mobile-jni`（JNI 桥，cdylib → `libmt_mobile_jni.so`）
- 编译投放：`pwsh -File ..\tools\build-mobile-core.ps1`（在仓库根执行；`app/src/main/jniLibs/` 已 gitignore，不入库）（NDK 28.2 + `C:\rustup` 的 `aarch64-linux-android` / `x86_64-linux-android`）→ 写入 `app/src/main/jniLibs/{arm64-v8a,x86_64}/libmt_mobile_jni.so`
- Kotlin 门面：`com.myt.cover.rust.RustCore`，加载后校验 ABI（当前 1）；每个方法失败 / 不可用时返回 null，公开入口自动回退 `*Kotlin()` 原实现——JVM 单测没有 `.so`，走的正是回退路径
- 已切到 Rust 的入口：`TranscriptParser.parseLines / sampleLines`、`TranscriptSearch.find`、`StudyCards.pick`、`ReaderStyle.metrics`、`AdScan.analyze / mergeAdRanges / applyAdEdits`、`PlaybackRules.repeatTick / autoNextEpisode / startPositionMs`、`StatsRules.summarize / formatListened`、`OpmlCodec.parse / build`、`SafeNames.stem`（`mt-core::hash::safe_id` 同口径，`stemKotlin` 回退）（Kotlin 实现保留为回退与自检参照，回退口径与共享内核对齐：词文本取 `words` 数组、零时长词簇均分、缺词时间按加权补全）
- 第二批纯逻辑迁移已完成：播放/统计规则在 `mt-mobile::rules`，OPML 在 `mt-mobile::opml`（轻量标签扫描器，不引第三方 XML 库），播客 RSS 解析在 `mt-mobile::podcast`，本集问答在 `mt-mobile::ask`，摘录本 / 精听在 `mt-mobile::excerpt` / `mt-mobile::intensive`，同步快照编解码与合并在 `mt-mobile::sync`；`RustCore` 对应入口优先调 Rust，JVM 无 `.so` 或调用失败时回退 `*Kotlin()` 原实现
- 查找会话：`RustCore.transcriptSearch` 首次查同一份文字稿时调 `nativeTranscriptSearchOpen` 把整份 lines 交给 Rust 打开成句柄（Rust 侧解析并折叠 UTF-16 码元一次），之后每次按键只传 `(handle, query)` 走 `nativeTranscriptSearchHandle`，不再每次编码整份 JSON；切换稿件时 `nativeTranscriptSearchClose` 关旧句柄再开新的；句柄不可用时退回一次性 `nativeTranscriptSearch`
- 真机一致性自检：debug 包启动时 `RustSelfCheck` 用 1492 段真实稿对比 Rust 与 Kotlin 的输出（解析逐字段、8 组查询、查找句柄切换稿件后切回、挑句、广告、示例稿、4 组排版、复读循环 / 自动连播 / 起播位置 / 收听汇总 / 时长文案、OPML 解析与生成、本机缓存文件名 stem），结果看 `adb logcat -s MtRustCore`：`PARITY PASS <N> checks: …`（N 为本次实际检查项数）
- Rust 单测：`cd <仓库根>; $env:CARGO_TARGET_DIR='D:\gpui-target'; cargo test -p mt-mobile`（57 项，覆盖 transcript/search/study/reader/adscan/rules/opml/ask/excerpt/intensive/sync/podcast）；共享内核在 `cargo test -p mt-core`（157 项 + 6 项文档测试，含 `transcript::tests` 7 项）

## 已实现

- **封面墙**：自绘拼贴网格（默认 4 栏，可在 2–8 栏之间调整；首屏 4 行无重复节目）、双指捏合缩放预览最近栏位松手吸附并存偏好、单指拖拽平移、当前节目 hero 继续收听格、hero 移出屏幕后的「继续收听」快捷复位、未读角标、分段「新 7 / 节目 / 单集 / 主播」。
- **播客库固定形态（wall / grid / list）**：对齐原型 `libraryScreen`，底栏长按浏览菜单新增「封面墙 / 网格视图 / 列表视图」并标当前态；网格（2 列、封面未读角标、集数 · 更新频率）与列表（48dp 封面 + 集数 · 频率 + 箭头）均带标题「播客」与「N 个订阅」、搜索框（节目名 + 主播，大小写不敏感）、4 个筛选 chip（全部 / 最近更新 / 有未读 / 按分类，按分类用中文 Collator 排序）；右上角切换网格/列表与「＋」添加订阅浮层（RSS/Atom 输入、OPML 导入入口、The Daily / Hidden Brain 推荐，非法地址留在浮层并 toast）；形态与 chip 落盘 `lib_view` / `lib_chip`，进节目详情、切电台再切回播客仍保持原形态，返回键或菜单「封面墙」才回封面墙；首次安装落原型默认 6 个订阅（hwmym / 99pi / daily / office / hidden / prag）。
- **封面染色与外观**：全屏背景从当前节目封面缩略图自动取色（`CoverTint.kt` OKLCH 聚类：过滤低彩度/过暗过亮像素，24 色相桶按亮度×彩度^1.8×肤色降权累加选主簇；副色簇偏移底色；顶色/底色收敛到深色界面区间并做白字对比度 ≥4.5:1 守门），内置节目读资产封面、外链 RSS 读远程封面，`TintBackground` 首帧读缓存并用 380ms 过渡切换，无可用封面时才回退静态 `c1/c2`；支持 4 种壁纸派生（封面染色 / 暮色 / 分层 / 墨黑）与 3 档染色强度（柔和 / 标准 / 浓郁），外观偏好持久化。
- **外部 RSS 源**：设置 → 订阅与 RSS 可输入任意 RSS/Atom feed URL，后台抓取并解析频道、单集、audio/video enclosure、时长、简介、封面、transcript 与章节字段；feed 与 chapters JSON 缓存到应用私有目录 `files/feeds/` 并持久化源列表，频道/单集封面按 URL 哈希下载到 `files/covers/remote-<hash>.img`（上限 8 MiB、原子落盘、离线复用，移除源时清掉对应封面与取色缓存）；解析成功后自动并入封面墙、订阅、搜索、单集页与下载，节目页/封面墙自动从远程封面取色；失败/加载中明确标注并可刷新重试。OPML 导入未匹配内置节目的源会自动按外部 RSS 源加载。无封面或封面下载失败时生成渐变字母封面。
- **节目 / 单集详情**：模糊封面底纹、简介展开、订阅/收藏、筛选 chips、真实章节列表（见下）；单集页可收藏、分享、从头播放、下载（已下载/下载中百分比）、播放视频；示例节目明确标注「无在线音频」；没有视频源的单集明确显示「视频单集」入口说明，不伪造画面。
- **真实章节**：内置节目按 `show.feedUrl` 抓取镜像 RSS，以单集 guid/标题匹配后读取 `psc:chapter` 内联章节或 `podcast:chapters` 指向的 Podcast Chapters JSON（支持数字秒、`mm:ss`、`hh:mm:ss`）；外部 RSS 直接使用 item 内联章节或 chaptersUrl。章节写入缓存并叠加到单集，加载中 / 失败重试 / 来源标注（`Podcast Chapters JSON（RSS 链接）`、`RSS 内联章节`）都有对应三态；来源未提供章节时明确显示「无章节」与「重新检查章节」，不再按单集时长均分假章节；配置 Gemini 后可点「AI 生成章节」，生成结果标明「Gemini 生成（AI 章节）」并按集持久化，可随时「恢复 RSS」重新检查真实章节。
- **原生播放**：Media3 `MediaSessionService` + `MediaController` + ExoPlayer，真实音频/视频流在线播放、后台播放与媒体通知、播放/暂停、拖动进度、可调步长的快退/快进（默认快退 15″ / 快进 30″，可在设置选 15″/30″ 退与 30″/45″ 进，播放页按钮文案同步）、上一集/下一集、队列切换、章节跳转、自动连播下一集（可关，播完从下一集开头播放；末集/下一集无音频不连播）、跳过片头（默认开，从开头播放时跳过前 15 秒，续播不受影响）、倍速、睡眠定时（倒计时或「播完本集」暂停且不连播）、译文显示、收藏/分享/看文字稿/下载本集/播放视频。
- **真实视频流**：视频页在单集 RSS 提供 `video/*` enclosure 时，用 Media3 `PlayerView` 绑定同一个 `MediaController` 播放真实视频流（如 `https://feeds.twit.tv/twit_video_hd.xml` 的 video/mp4 单集），带真实进度、自绘播放/暂停与缓冲/失败重试控制，音频与字幕继续同步；下载会保存该视频文件，且同源时优先播放本地已下载视频。没有 `video` enclosure 的单集明确显示「该单集 RSS 未提供视频流」，仅保留封面舞台 + 音频同步字幕，不合成或伪造视频画面。
- **电台直播与顶层封面墙（`f06aa23` 起为可捏合无限墙）**：radio-browser HTTPS 目录（全部 / 收藏 / 新闻 / 音乐 / 谈话，仅拉取 `is_https=true`），失败自动回退到内置可播 HTTPS 直播源；页面为顶层电台封面墙（无返回箭头，自绘标题与我的/设置圆钮），与播客墙共用 `WallRules` 的 6 档镜头（8/6/5/4/3/2 栏）、4 栏基准拼贴块、双指捏合锚点守恒与密度分级（tiny 只留缩写大字 + 当前台 2dp 内描边/音柱；mid 单格只留徽标、2 格宽显示台名；big 显示 34dp 徽标 / 两行台名 / 频道格式行），单指拖动为无限 2D 墙，按 `wall_cols` 共享落盘；空/加载中显示明确提示而不崩溃。点瓦片弹出电台详情可收藏（持久化）、收听/暂停直播。播放器识别直播模式：显示电台台标与 LIVE 标识、隐藏进度条与跳转、支持收藏/重试/睡眠定时/分享/返回电台库；直播状态与单集互斥，切回单集自动退出直播。
- **离线下载与断点续传**：单集音频/视频下载到应用私有目录 `files/downloads/`；任务清单持久化在 `tasks.json`，下载先写 `<episodeId>.audio.part`，按已有分片长度发 HTTP `Range` 请求（服务端 206 续传，416 时丢弃分片重下），完成后原子改名。下载进度按百分比回调显示；进程被杀或退出后重新打开应用会自动扫描未完成任务并继续续传（`am force-stop` 后 `.part` 保留且大小继续增长）。失败保留任务与 `.part`；只有显式取消（×）或删除才清理分片与任务。入口在单集页、视频页、单集播放器「更多」、下载管理页、底栏长按菜单与设置 → 数据管理。
- **离线语音转写（Vosk）**：集成 `com.alphacephei:vosk-android:0.3.75`（含 arm64-v8a/armeabi-v7a/x86/x86_64）与英文小模型 `vosk-model-small-en-us-0.15`（约 42 MB，首次需联网下载 `.part` 支持 Range 续传，安全解压到 `files/vosk/model`，可暂停/重试/删除）。模型就绪后，可对**已下载到本机**的单集音频/视频发起离线转写：`MediaExtractor` + `MediaCodec` 解码并重采样为 16 kHz 单声道 PCM，送入 Vosk `Recognizer` 生成带词/句时间戳的 `TranscriptResult`（来源 ASR），按集缓存到 `files/transcripts_asr/`，可在阅读页/视频页随播放高亮。转写不联网、不上传，失败有错误提示与重试。入口：单集页、文字稿/阅读页右上角麦克风按钮、设置 → 离线语音转写。
- **文字稿阅读**：优先读取离线 ASR 缓存，其次内置 1492 段真实双语 JSON（SmartLess · Bill Hader），其余按 catalog / 外部 RSS 的 `transcript.url` 在线拉取并缓存；强制刷新网络失败时回退到 ASR 缓存，仍没有时回退到明确标注的示例稿。支持二分定位当前句、逐词高亮、自动滚动（可关）、点击句子跳转播放、双语/英文切换、重新加载；阅读页右上角 `Aa` 与设置页共用阅读设置（字号 小/标准/大/特大、行距 紧凑/标准/宽松、跟随播放自动滚动）；支持「在本集里查找」中英文关键词，高亮全部命中与当前命中，显示「共 N 处匹配 · 当前第 K 处」并可上一处/下一处循环跳转。
- **广告区间扫描与跳过**：按单集文字稿做本机启发式扫描（对齐桌面端 `adscan` 口径：sponsored by / 本节目由…赞助 / 优惠码 / 广告时间 等命中广告，subscribe / patreon / 周边 / 会员 等命中自我推广，开场客套 / 题外话 命中寒暄），同类间隔 ≤8 秒合并、广告最多 5 段、推广/寒暄各最多 4 段、短于 6 秒仅强广告保留、两侧外扩 1 秒；单集页「广告区间」面板逐段显示时间、标签（广告/自我推广/寒暄）与命中理由，可「跳过这段」（跳到段尾 +0.2 秒）、「听开头」（跳到段首前 1 秒）、✕ 忽略；支持从当前播放时间「标记广告」→「到此为止」（区间至少 1 秒）生成手动区间；自动跳过开关与跳过级别（仅广告 / 广告+推广 / 全部）可在面板与设置页切换，播放时 1 秒节流自动跳段且不重复跳同一段。配置 Gemini 后可在面板点「AI 语义扫描」结合上下文补找规则漏掉的广告/推广，AI 结果合并到同一列表并标「AI」，同样可跳过或忽略，按集缓存并持久化；空结果有 toast 提示，失败在面板内显示可读错误并保留规则结果。
- **本集问答（本地检索 + Gemini 回答）**：单集页与阅读页「本集问答」输入问题后 350ms 防抖，只在本集文字稿（英文原文与中文译文）里检索原话并高亮命中词，展示时间点/原文/译文，点命中行跳到 `start - 0.4s`；空稿、无命中、输入中文/英文有明确空态文案。配置 Gemini 后可点「AI 回答」：只把命中的原话片段和问题交给 Gemini，回答中的 `[m:ss]` 引用渲染为可点「跳到 m:ss」胶囊，不伪造回答；未配置时按钮旁明确提示先配置在线模型。
- **在线 AI（Gemini）**：设置 → AI 接口 → 在线模型服务提供 API Key 密码掩码输入（`PasswordVisualTransformation`，保存后不回显、UI 不出现明文）、AndroidKeyStore AES-256-GCM 加密落盘（别名 `myt_cover_gemini_key_v1`，偏好只存 `ai_key_cipher` 密文，加密失败不回退明文）、模型选择（`gemini-2.5-flash` 默认 / `gemini-2.5-pro` / `gemini-2.0-flash`）、测试连接、清除密钥；Key 只放请求头 `x-goog-api-key`，不进 URL/日志，服务端错误文本也会把 `AIza...` 脱敏。能力入口：AI 广告语义扫描、AI 生成章节（有章节时可随时恢复 RSS 章节，刷新会取消 AI 任务并清缓存）、本集问答的 AI 回答、查词卡「用 Gemini 释义」（填进可编辑释义框，不自动保存生词本）。请求走统一 `NetRoute`（`NetKind.API`），可切换系统代理或自建镜像。
- **摘录本**：单集页与阅读页「摘录当前句」把当前句及前后各一句（压缩空白）收入摘录本，记录起止时间、单集与节目名，新的在最前、上限 500 条；我的页新增「摘录」快捷入口，摘录页可点条目跳到对应单集/时间（跨集会先播放再跳转）、删除单条、确认后清空、导出 `{version:1, exportedAt, cards:[…]}` JSON 文件（空列表不导出）；无稿/未播到有字幕位置有明确提示。
- **精听四步与逐句复读**：阅读页顶栏「精听」展开/收起四步面板（盲听/看稿/跟读/复述，提示文案对齐桌面端），进度按集存本机并显示 `N/4`；盲听步骤把文字稿压暗，看稿步骤恢复文字并滚到当前句，跟读步骤连播当前句 3 遍，复述步骤出现复述输入框并可「存为笔记」到本集笔记；支持「重来」与「收起」，无稿提示先载入文字稿；逐句复读：阅读页「复读当前句」或长按任意句从该句起点连播 3 遍，到句尾自动回跳，最后一遍停在句尾暂停，状态行显示剩余遍数并可停止复读。
- **Podcasting 2.0 扩展**：RSS 提供 `podcast:person`（自闭合或成对标签、支持角色/分组）时单集页显示「谁在这集里」；提供 `podcast:alternateEnclosure` 且带 `<podcast:source uri>` 时显示「这一集的其他音源」（标题为空回退 type、体积按 KB/MB/GB 规则显示、每项可「复制直链」）；两者均无时整块不渲染，不伪造人物或音源。
- **学习卡片与外部插件清单**：学习卡片从当前单集真实文字稿均匀挑 4 句中英文句子，点「去听」跳到对应时间点并打开播放器。设置 → 插件 支持「安装插件 从文件」：读取 `.json` 或含 `plugin.json`/`manifest.json` 的 `.zip` 清单（≤64 KB），校验 id/名称/版本/说明与申请的宿主能力（仅 `ui.page` / `library.read` / `transcript.read` / `player.read` / `notes.read` / `network.fetch`，未知或越权能力如 `secrets.read` 直接拒绝），规范化保存到应用私有 `files/plugins/<id>.json` 并登记到偏好 `plugins`；启动时自动恢复偏好与目录里的合法清单，可在面板停用/启用、移除（同时删清单文件），最多 20 个。第三方插件为声明式清单，不执行任何脚本，拿不到密钥与原始存储；重复 id 拒绝安装。
- **数据管理（自动备份 / 导出 / WebDAV 同步 / 清除）**：对齐原型数据面板：自动备份默认开启，每天最多写一份全部数据快照到 `files/backups/backup-YYYY-MM-DD.json`（原子落盘，保留最近 7 份，启动与跨天 tick 时检查）；导出全部数据分为全部数据 JSON、收听记录 CSV（按天总秒/分钟、单集数、各节目秒数）、笔记与书签 Markdown（含时间点/原文/译文），通过系统文件选择器真实落盘；跨设备同步支持用户自备 WebDAV 目录，配置地址/用户名/应用密码后（密码用 AndroidKeyStore AES-256-GCM 加密只存 `webdav_password_cipher`，界面掩码不回显，错误文本不泄露）开启或点「立即同步」会先 GET 远端 `mytranscript-sync.json`、与本机快照合并（进度取较大值、订阅收藏并集、偏好从远端）后 PUT，再应用到本机；网络失败/401 展示中文错误并保留本机数据。清除本地数据面板提供「清除收听记录」与「清除全部数据」，二者都需二次确认并可取消；清空全部前先把偏好 XML 原样拷到 `files/broken/prefs-bad-<ts>.json`，再清偏好、密钥、缓存与私有文件并用 `CLEAR_TASK` 重启回到首次安装状态。
- **底栏形态与长按菜单**：对齐原型 `.mp-dock`，收起态为左圆钮 + 正在播放胶囊 + 搜索圆钮，点左圆钮展开为 播客 / 电台 / 搜索 三段标签栏（当前页高亮、切回当前标签收起、底栏在搜索页之上保持可见）；长按菜单按当前屏去重：浏览菜单含封面墙 / 网格视图 / 列表视图 / 下载管理 / 收听统计 / 队列 / 收件箱 / 学习卡片 / 视频单集（不再重复电台），播放菜单含睡眠 / 倍速 / 收藏 / 加入或移出队列 / 看文字稿 / 下载 / 视频 / 单集详情（直播为收藏电台 / 暂停直播 / 打开播放页），搜索菜单含清空最近搜索 / 收件箱 / 队列 / 下载管理（不再重复搜索与电台），菜单带全屏 scrim 吞外点、260ms 上浮缩放入场、行级步进与长按触感。
- **收听统计**：按本机保存的单集进度汇总累计收听时长、听过单集、听完单集、有进度单集与节目收听时长 Top 5（每集时长钳制到单集时长，超过 5 秒计入听过，结束时距末尾 15 秒内计听完）。
- **导出 / 导入与同步（文件式 + 自备 WebDAV）**：没有官方账号后端；可用系统文件选择器（SAF）导出全部数据 JSON / 收听记录 CSV / 笔记与书签 Markdown，并导入 JSON 快照合并（进度、订阅、收藏、偏好，以及广告跳过开关与级别、按集手动广告修正、摘录本、精听进度与笔记；进度取较大值、订阅/收藏取并集、偏好以导入文件为准，旧版缺字段按默认值兼容）；也可在 设置 → 数据管理 → WebDAV 配置 填入自己的 WebDAV 目录（如坚果云 / Nextcloud）做跨设备合并同步；自动备份每天写本机私有目录一份并保留最近 7 份。订阅与 RSS 设置支持 OPML 导出（当前订阅的 feed 地址，含外部 RSS）与导入（按 feedURL / 标题 / slug 匹配内置节目并合并订阅，未匹配的源作为外部 RSS 源添加解析）。
- **搜索 / 我的 / 设置**：搜索页 5 作用域 chip（全部 / 节目 / 单集 / 文字稿 / 文字稿库）+ 最近搜索（可重搜/逐条删除）+ 试试搜索；我的页订阅与收藏统计、下载/统计/电台/卡片/摘录/队列/收件箱快捷入口（按模块开关动态隐藏）、收藏单集列表、订阅与全部节目管理；设置页搜索 + 11 组（播放、文字稿与字幕、外观含底栏形态、模块开关、本地模型、自动刷新、订阅与 RSS、AI 接口、插件、数据管理、关于），模块开关真实门控文字稿/笔记书签/学习卡片/统计入口，自动刷新控制外部 RSS 定时刷新、收件箱范围与新单集自动下载；其余设置项均复用现有真实能力（导出/导入 JSON、OPML、下载管理、缓存清理、Vosk 模型管理、广告区间跳过、学习卡片开关等），未接入能力明确标注不提供假开关。
- **本机持久化**：播放进度、上次播放单集、倍速、双语偏好、自动连播、跳过片头、阅读字号/行距/自动滚动、快退/快进步长、封面墙栏数、壁纸、染色强度、订阅（首次安装落原型默认 6 个订阅）、播客库形态与筛选 chip（`lib_view` / `lib_chip`）、收藏、电台收藏、插件开关与外部插件清单、自动备份开关/日期与 WebDAV 配置（密码为 Keystore 密文）、外部 RSS 源列表、ASR 模型确认标记、自动跳过广告开关与级别、按集手动广告修正、摘录本、精听四步进度、精听复述笔记写入 SharedPreferences；后台 500ms tick 定时保存。下载文件按目录扫描 + `tasks.json` 恢复，章节与外部 feed 缓存到 `files/feeds/`。
- **测试与证据**：166 项 JVM 单测通过（30 suites，failures=0）；新增 `android/scripts/settings-data.ps1` 37 项模拟器自动化断言（自动备份落盘与开关、数据面板行、导出 sheet 与 CSV 真实保存、WebDAV 非法地址拒绝/密码掩码/密文落盘/同步失败提示、插件目录清单恢复/停用/移除、清除收听记录与清除全部数据二次确认 + broken 备份 + 重置重启、关于页开源许可/项目主页与许可 sheet）`pass=37 fail=0`，另实测系统文件选择器安装 `plugin-demo.json` 成功；新增 `android/scripts/webdav-sync.ps1`（配合 `scripts/mock-webdav.py`）18 项端到端断言：回环 WebDAV 配置保存且密码只存密文 → 开启同步后远端 404 时上传完整快照并写 `sync_enabled/last_sync_at` → 模拟第二台设备写入远端进度与收藏后「立即同步」合并成功后本机 `progress`/`favorites` 落盘且上传内容仍合法 → 重启恢复配置且密码框为空 → 错误密码触发真实 401 中文提示且不泄露密码，`pass=18 fail=0`，截图 `out/mobile/settings-webdav-success.png`、`settings-webdav-merged.png`、`settings-webdav-401.png`；新增 `android/scripts/ai-success.ps1`（配合 `scripts/mock-gemini.py`，debug-only 回环镜像 + 真实 UI）**30 项**成功路径断言：保存自建镜像并持久化 → 在线模型保存测试 Key 且 UI 不泄露 → 测试连接成功（校验 mock 收到 `generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent` 且 Key 请求头正确）→ AI 广告语义扫描合并显示「0:00–0:05 自我推广 · AI」「AI 模拟：开场赞助口播」并落盘 `ai_ads` → AI 生成 3 章显示「AI 章节 · 3 段 · 来源：Gemini 生成（AI 章节）」并落盘 `ai_chapters` → 本集问答显示模拟回答与「跳到 0:05」引用胶囊 → 阅读页查词「用 Gemini 释义」把结果填入可编辑释义框，`pass=30 fail=0`，截图 `out/mobile/ai-mock-proxy.png`、`ai-mock-connection-success.png`、`ai-mock-adscan-success.png`、`ai-mock-chapters-success.png`、`ai-mock-ask-success.png`、`ai-mock-word-success.png`；回归 `state-matrix.ps1` `pass=20 fail=0`、`polish-menus.ps1` `pass=13 fail=0`；共享 Rust 内核（见上节）在 MuMu 15.0 模拟器加载 `abi=1` 并 `PARITY PASS 17 checks`，阅读页查找经 Rust 内核命中并高亮；已在 MuMu 15.0 模拟器实测封面墙 5 栏 + 暮色 + 浓郁染色、长按三键菜单、外部 RSS 源 `https://feeds.twit.tv/twit_video_hd.xml` 添加/解析 21 集并进入搜索与封面墙、真实视频流单集「Give the Gift of Club TWiT」用 PlayerView 播放（MediaCodec 硬解输出真实画面，进度与字幕同步）、Programming Throwdown 189 通过镜像 RSS 的 `podcast:chapters` 拉取 20 段真实章节并显示来源（无章节单集显示「无章节」）、TWiT 1114 video/mp4 下载 89 MB 后 `am force-stop` 重启自动续传到 109 MB+（`tasks.json` 持久化、取消后 `.part` 与任务清理）、下载真实单集 58.8 MB 并在 iptables 封禁应用 UID 外网时继续从本地音频播放、Office Ladies 在线真实文字稿拉取缓存、radio-browser 拉取 HTTPS 台并播放直播流、学习卡片 4 张及跳转、统计页汇总、JSON/OPML 导出导入、离线 Vosk 模型下载与离线转写、设置各项 Sheet。

## 数据

- `assets/catalog.json` 来自 MyTranscript 真实 catalog：14 个节目 × 20 集真实音频，14 张封面来自 `site/covers`。内置节目镜像 feed 位于 `https://lzoreal.github.io/MyTranscript/<slug>/feed.xml`，用于真实章节与 transcript 地址匹配（catalog 本身不含章节/视频字段）。
- 节目简介在解析时清理 HTML 标签 / 实体（`&nbsp;`、`&amp;` 等）并修复 feed 摘要里粘连的英文句末空格。
- `The Pragmatic Engineer` 不在 catalog 中，使用原型示例单集与封面，仅用于保持 15 个节目的封面墙版式，明确无在线音频。
- `assets/transcripts/smartless_bill_hader.json` 为真实双语文字稿。
- 外部 RSS 测试源推荐 `https://feeds.twit.tv/twit_video_hd.xml`（真实 `video/mp4` enclosure，含短片单集；不要选 2.8 GB 的超长集作为常规测试）。
- 电台目录来自 `https://de1.api.radio-browser.info`（仅 HTTPS 流）；外网不可用时使用内置 HTTPS 直播源。
- 离线 ASR：模型来自 `https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip`，解压后目录为 `vosk-model-small-en-us-0.15/{am,conf,graph,ivector}`；应用只从该官方地址下载。

## 已知限制

- **没有官方云端账号后端**：跨设备同步需用户自备支持 WebDAV 的目录（地址/用户名/密码由用户填写，密码 Keystore 加密）并手动开启或点「立即同步」，没有官方账号、后台常驻自动同步或增量同步；也可用本地 JSON / CSV / Markdown 导出与 JSON 导入合并。WebDAV 快照沿用同步 JSON 字段，不含音频、文字稿缓存、下载文件与密钥，也不包含书签/生词本/收听日志（这些可单独导出 Markdown/CSV）。模拟器无法访问公网 WebDAV，真实公网 WebDAV 成功往返尚未实测；成功路径已由 JVM 本地 HTTP 服务测试与 debug-only 回环 mock WebDAV（`scripts/webdav-sync.ps1`，含上传、远端合并、重启恢复与 401）端到端验证。
- **广告扫描默认仍是文本启发式，AI 语义扫描需自备 Gemini Key 与可用网络**：规则只按固定中英文句式扫描广告/推广/寒暄，可能漏掉主持人软广、品牌口播或误判正常讨论；短于 6 秒的普通广告段会被过滤（强句式除外）；AI 语义扫描只对配置了有效 Key 且网络可达 Gemini 的设备生效，结果与规则合并并标「AI」；自动跳过仅在播放本集且开关开启时生效，可按段忽略或手动标记修正，所有修正只存本机。
- **本集问答的 AI 回答与 AI 释义依赖 Gemini**：未配置 Key 或网络不可达时只有本地原话检索并显示可读错误；AI 回答仅基于命中的原话片段，可能在片段不足时给出不完整回答，所有 `[m:ss]` 引用可点击跳转核对；模拟器直连 Google 443 不通，真实 Google 公网响应仍未实测，但客户端成功响应路径（连接测试、AI 广告扫描、AI 章节、AI 回答与 `[m:ss]` 引用、AI 释义解析与 UI 回填）已由本地 mock Gemini 经 debug 回环自建镜像端到端验证（`scripts/ai-success.ps1`，30 项断言 `pass=30 fail=0`）。
- **摘录本与精听状态只存本机**：摘录上限 500 条，不自动同步或云备份（需手动导出 JSON）；精听四步进度按集记录，复述笔记只保存在本机 SharedPreferences；没有完整的笔记管理页。
- **Podcasting 2.0 数据取决于 RSS**：`podcast:person` 与 `podcast:alternateEnclosure`（须含 `<podcast:source uri>`）只解析 RSS 实际提供的字段，缺失时整块不渲染；其他音源目前仅提供复制直链，不在应用内切换播放非标准音源。
- **离线 ASR 仅支持英文**：使用 Vosk 英文小模型，没有中文识别、没有中文译文；只能转写已完整下载到本机的音频/视频文件，不实时识别流媒体；模型首次需联网下载约 42 MB；识别精度取决于模型与音质，长音频转写耗时较长且期间需保持应用进程存活。
- **真实章节取决于 RSS**：只展示节目 RSS / Podcast Chapters JSON 明确提供的章节；没有章节元数据的单集显示「无章节」；章节加载依赖外网（失败会提示并可重试，缓存成功后可离线查看）。
- **真实视频取决于 RSS**：只有单集 RSS 提供 `video/*` enclosure 时才有视频流（如 TWiT 视频源）；多数音频节目没有视频源，页面明确显示「该单集 RSS 未提供视频流」而不会合成画面；外部 YouTube 等外链不解析。
- `The Pragmatic Engineer` 为示例数据，不能播放；其余 14 个内置节目可播放真实音频。
- 睡眠倒计时为进程内状态，杀进程后不保留；「播完本集」随播放结束触发，并阻止自动连播下一集。电台直播时倒计时到点同样暂停。
- 自动连播仅在同节目内按列表顺序播放下一集（从开头开始，不跨节目）；可在 设置 → 播放 关闭。
- 在线文字稿、真实音频、外部 RSS、章节 JSON、电台目录与直播流依赖外网可达性；网络失败时文字稿优先回退离线 ASR 缓存，否则显示明确标注的示例稿；外部 RSS 解析失败会保留已缓存内容并显示错误与重试。
- 下载的单集文件只存在应用私有目录，清理应用数据会一并删除；JSON 同步快照不包含音频、文字稿缓存与下载文件。下载中断后需重新打开应用自动续传（不做系统级后台下载服务）；服务端不支持 Range 时从头重下。
- 插件页内置「文字稿库」「悬浮字幕」「学习卡片」；第三方插件只支持声明式清单（`.json` 或含 `plugin.json`/`manifest.json` 的 `.zip`），由宿主登记名称/版本/申请能力并显示启停状态，不执行任意插件脚本、不提供脚本运行时；越权能力清单拒绝安装；悬浮字幕使用系统级悬浮窗（需授予“显示在其他应用上层”权限），播放时显示当前句英文与可选中文译文，可拖动，关闭开关即停止前台服务并移除窗口；未授予权限时不会落假开关。
- 电台直播没有固定时长与可拖动进度；暂停直播取决于已缓冲数据，界面隐藏进度条与快进/快退。
- 代理与镜像只影响抓取 RSS、Apple 榜单、电台目录、封面、在线文字稿与 Gemini 请求；音频下载与离线 Vosk 模型仍走系统网络。自建镜像不内置公共网关，需要用户提供可访问的 http/https 镜像地址（支持 `{url}` 占位符、`?url=` 查询参数或路径前缀三种改写方式），镜像网关本身的可用性与转发实现由用户负责；未配置有效地址时不允许启用。系统代理依赖 Android Wi-Fi/移动网络代理设置（如 Clash）。

## 2026-12-20 原型交互补齐（Android）

逐项单独提交（不 push），均经 `:app:testDebugUnitTest :app:assembleDebug` 与 MuMu 15.0（1080×1920）真机页面验收：

- **按压反馈**：`cleanClick` / `cleanCombinedClick` 按下缩放到 0.96（墙格/卡片 0.985）并在 API 31+ 叠 `ColorMatrix` brightness 1.14（`RenderEffect`，无按压时不常驻离屏层）；实测墙格长按区域亮度均值 100.66 → 114.24（约 1.135×）。
- **播放页 8 芯片**：倍速 / 睡眠 / 章节 / 队列 / 译文 / 下载（真实下载或已下载/下载中）/ 分享 / 收藏（已收藏高亮），横向滚动、每枚最小宽 62dp。
- **句子长按卡**：阅读页与视频页任意句长按弹出「第 m:ss 这句」引用卡，含复制 / 记一条笔记 / 加为书签（可再点移除）/ 从这一句朗读 / 跳到这一句；笔记与书签持久化，模块开关可关闭笔记书签入口。
- **播放队列**：新增持久化队列（加入/移出/上下重排/清空）与队列页，单集页、播放页队列面板、我的页快捷入口、底栏浏览菜单均可进入。
- **阅读页 5 标签 + 查词生词本**：文字稿 / 笔记 / 书签 / 生词 / 章节；查词模式点任意英文单词弹查词卡（词形提示、出处英中句、可编辑释义/笔记、加入生词本），生词本按本集出处展示并可切换学习中/已掌握或移除，释义只存用户输入或词形提示、不编造词典释义。
- **收件箱**：汇总订阅节目最新一集（受自动刷新设置控制），支持未读计数、标已读/未读、移除与进入单集页。
- **电台顶层封面墙**与**设置 11 组**见上文对应条目。
- **发现页 / 排行榜 / 全部功能**：底栏浏览/电台/搜索长按菜单新增「发现」「排行榜」；发现页含搜索入口、8 个分类 chips、本地目录排行榜横滑（按节目集数排序）、按分类聚合的精选合集与本站目录；右上角入口打开 **Apple Podcasts 公开 RSS 榜**：`ChartRepository.kt` 实时拉取 `itunes.apple.com` 22 个地区总榜与 11 个分类榜（科技/设计/心理/历史/犯罪/商业/科学/音乐/社会/喜剧；Apple 无独立心理榜，心理取 Health & Fitness 1512 榜并显式标注），支持刷新、加载转圈、错误重试、空态；榜单 JSON 按 `地区码-分类` 原子落盘到 `cache/chart-cache/chart-json`，网络失败/空响应自动回退上次成功缓存，远端封面内存 LRU（16MB）+ 磁盘缓存（最多 300 张，`chart-art`）支持离线显示；订阅时先 `lookup?id=…&entity=podcast` 取真实 `feedUrl`，规范化后走已有外部 RSS 订阅流水线，并把 `appleId → feedUrl` 映射持久化到 `chart_feeds`，重启后仍显示「已订阅」。发现页本地目录榜保留为“按集数”横滑。我的页新增「全部功能」面板，聚合快捷项（播放速度/主题/下载）、浏览/收听/资料与工具/正在播放及 11 组设置深链（直接打开对应设置面板）。
- **自动化与性能抽查**：`android/scripts/state-matrix.ps1` 用 UIAutomator dump 对 17 项关键状态逐一断言（含发现页、真实 Apple 榜 `The Daily`、本地目录榜、全部功能面板、设置深链），当前 `pass=17 fail=0`；`android/scripts/library-view.ps1` 覆盖播客库默认订阅、长按菜单、网格/列表、搜索/筛选、形态保持、添加订阅浮层与返回行为 29 项断言，当前 `pass=29 fail=0`；`android/scripts/empty-error-states.ps1` 覆盖搜索零命中、队列/摘录/下载空态、Debug 强制错误页与重试恢复 6 项，当前 `pass=6 fail=0`；`android/scripts/press-regression.ps1` 对 9 个关键可点元素做按住截屏与中心亮度比回归，当前 9 项全部 PASS（亮度比 1.031–1.135，其中白底主按钮 episode-action 1.086）；60fps 连续操作录屏 `out/mobile/ops-60fps-v3.mp4` 16s/96 帧中位间隔 17ms，contact sheet 逐帧复核未发现空白帧/花屏/层级错乱；`android/scripts/perf-gfxinfo.ps1` 分场景测 `wall-scroll / search-open-close / dock-expand / settings-scroll` 并写 `out/mobile/perf/gfxinfo-report.txt`，最新一轮为 wall 19 帧 / janky 6（31.58%）/ p50 113ms、search 23 帧 / 1（4.35%）、dock 21 帧 / 2（9.52%）、settings 128 帧 / 0（0.00%）。封面墙已改为按格桶静态定位 + 单层 `graphicsLayer` 平移，但仍受 MuMu 软件渲染绘制整屏位图瓦片限制，真机 60fps 待验。
- **悬浮字幕（`bc1f217`）**：`FloatingSubtitleService` 真前台服务（`specialUse`）+ `TYPE_APPLICATION_OVERLAY` 悬浮窗，需 `SYSTEM_ALERT_WINDOW`；`FloatingSubtitleBus` 由播放 tick 驱动，按当前进度选句并显示英文 + 可选中文译文 + 时间区间；可全屏拖动，标题显示节目与单集；`模块开关` 与 `插件` 面板均为真实 ToggleRow，首次开启拉起系统悬浮窗授权，关闭即停服务并移除窗口，状态落盘 `module_float`，重启自动恢复；文字稿模块关闭时拒绝开启并同步关闭悬浮字幕。MuMu 实测：开启后悬浮窗出现在桌面/其他应用上层，播放 7 秒后当前句由 0:00–0:08 推进到 0:09–0:18，拖动有效，关闭后服务停止；`FloatingSubtitleTextTest` 3 项 JVM 单测。
- **播放菜单分享 / 电台菜单强制网格 / 插件文字稿库入口（`dd1e97e`）**：播放页底栏长按菜单新增真实「分享这一集」（系统 Chooser）与直播态「分享电台」；电台底栏长按菜单「播客库」强制把 `lib_view` 切回 `grid`；设置 → 插件新增「文字稿库 / 内置 · 已启用」真实入口直达文字稿阅读页。新增 `android/scripts/polish-menus.ps1` 13 项自动化断言，当前 `pass=13 fail=0`。
- **电台无限墙与播客墙镜头/密度对齐（`f06aa23`）**：新增纯逻辑 `data/WallRules.kt`（6 档镜头、`BLOCK_COLS=4` 块几何、74/118dp 密度阈值、锚点缩放守恒、互质步长与电台内容索引）与 `WallRulesTest.kt` 5 项 JVM 单测；`RadioScreen` 改为自绘无限 2D 墙（4 格拼贴块重复、单指平移 + 双指缩放锚点守恒、Tiny/Mid/Big 三档信息密度），并修复播客墙/电台墙在非 4 栏时只用 `activeCols` 当块宽导致 6 栏只铺半屏的缺口；`WallScreen` 接入同一套块几何、捏合锚点与密度分级（tiny 隐藏编辑卡与角标、hero 进入紧凑态只留继续收听/全部/进度；big 编辑卡放大并增加最新一集标题与时长），删除缩放后强制回首页 hero 的重置。新增/更新截图 `out/mobile/radio-wall-v2-4cols.png`、`radio-wall-v2-6cols-fixed.png`、`radio-wall-v2-2cols.png`、`radio-pinch-after.png`、`wall-podcast-8cols-density.png`、`wall-podcast-2cols-density.png`。
- **真实收听日志 / 我的月卡 / 历史 / 统计 7 天（`ListenLog` 起）**：新增 `playback/ListenLog.kt`（`ListenDay` / `LastPlayed` / `ListenOverview` 纯数据 + `ListenLogRules` 聚合 + `ListenLogCodec` JSON 编解码）与 `ListenLogTest.kt` 7 项 JVM 单测；`AppViewModel` 在 500ms tick 中按墙钟真实播放时长累计到当天、按节目拆分，并记录最近收听/听完/读过文字稿时间（`prefs.listen_log` 落盘，清空进度时一并重置）。我的页改为原型 4×2 快捷宫格（收件箱/队列/历史/下载 + 统计/电台/卡片/摘录，带未读与数量徽标），当月有收听时显示「本月收听」月卡（小时/分、7 天柱、听完的集/连续天数/读过文字稿）；新增 `HistoryScreen`（收听历史：封面、节目标题、节目 · 听到 mm:ss / 已听完、点击进单集，空态提示）；统计页有本月数据时优先显示本月时长/听完/连续三格、「最近 7 天」柱状图（点柱看当天合计或没有收听）、「本月听最多的节目」，并保留原有按进度估算的累计收听与时长榜。新增 `android/scripts/listen-stats.ps1` 9 项自动化断言（空态→注入本机日志→月卡→历史→点行进单集→统计月值/点柱/空日→重启落盘）`pass=9 fail=0`；`state-matrix.ps1` 与 `empty-error-states.ps1` 的「全部功能/队列/收件箱」改为按文本节点定位，已回归通过。
- **资料库独立页（收藏 / 书签 / 笔记）**：对照原型 `favoritesScreen` / `bookmarksScreen` / `notesScreen`，新增 `Screen.Favorites / Bookmarks / Notes` 三个独立页面与 `ui/LibraryScreens.kt`（收藏列表行含取消按钮、书签/笔记引用卡 `QuoteCard`），Me 页在「全部功能」与「收藏单集」之间新增「资料」三段入口卡片并在全部功能面板登记三项。`AppViewModel` 新增 `openFavorites/openBookmarks/openNotes` 与 `openReaderAt(episodeId, startSec)`；阅读页用 `readerJumpSignal` + `findLineIndex` 滚到书签/笔记对应句并高亮，书签与笔记卡点击可直达阅读页。新增 `android/scripts/library-collections.ps1` 7 项自动化断言（Me 资料入口、收藏行、取消收藏空态、书签引用卡、书签跳阅读页定位到 We couldn't be happier.、笔记引用卡、笔记进阅读页）`pass=7 fail=0`，使用内置 SmartLess 真实稿离线可复现；回归全工程 JVM 单测 127 项 / 24 suites / failures=0。
- **年度回顾 12 个月横滑卡**：`ListenDay` 增加当天去重单集集合 `episodes`（`ListenLogCodec` 以 `eps` 数组落盘，旧档无 `eps` 时按节目数兜底），`ListenLogRules.overview` 输出 `year` 与 `yearMonths`（每月总时长、去重集数、收听天数、按当月已过天数均摊的日均时长、当前月标记）；统计页底部新增「年度回顾 2026 ›」与 12 张 168dp 横滑卡（当前月高亮描边、非当前月按真实年份月份展示）。`ListenLogTest` 增加 2 项（年度跨月聚合/去重集数/日均、旧档缺 eps 兜底）至 129 项 / 24 suites；`listen-stats.ps1` 注入上月含 `eps` 的真实日志后新增 4 项断言（年度标题、横滑生效、11 月 3 分钟 2 集、12 月 4 分钟 1 集），`pass=13 fail=0`。
- **统计点柱逐集明细**：`ListenDay` 新增 `episodeMs`（`epms` 落盘，按单集累计真实收听毫秒；旧日志缺 `epms` 时以 `show:<id>` 按节目兜底），`ListenLogRules.dayDetails` 输出按毫秒倒序的当天明细。统计页点 7 天柱后，在柱图下方显示「N 日明细」面板（单集标题截断 + 时长，右上「收起」关闭），标题由目录解析、已移除单集回退 id。`ListenLogTest` 新增 1 项（逐集累计/倒序/旧档兜底）至 133 项 / 25 suites；`listen-stats.ps1` 扩到 14 项断言（今天明细真实单集标题与 1 分钟、点收起后明细消失），`pass=14 fail=0`。
- **本地文件页（对应原型 `localScreen`）**：新增 `data/LocalFiles.kt`（`LocalAudio` + `LocalFilesCodec` + `LocalFilesRules`：名称/扩展名归一化、id 去重、待转写筛选）与 3 项 JVM 单测；`PrefsStore.localFilesJson` 持久化 `local_files`。`AppViewModel` 新增 `openLocalFiles`、`importLocalAudio(uris)`（系统 `OpenMultipleDocuments` 音频选择器 → 复制到 `files/local_audio` → `MediaMetadataRetriever` 读真实时长 → 落盘）、`transcribeLocalFiles`（内置 `OfflineAsrRepository.transcribe` 逐条真实 Vosk 离线转写，保存到 `files/local_transcripts/<id>.json`，支持进度、取消、失败定位）、`removeLocalAudio`（同步清理音频与文字稿）。新增 `ui/LocalFilesScreen.kt` 与 `Screen.LocalFiles` 路由，全部功能「工具」新增「本地文件」；页面含导入音频/批量转写（转写中变取消转写）、进度卡、文件行（真实时长 · 待转写/转写中/已转写）、× 移除、空态与本地转写说明。新增 `android/scripts/local-files.ps1` 8 项自动化断言（空态、注入待转写行、真实 Vosk 转写为已转写、文字稿含 `offline transcription engine / welcome to the show`、落盘、重启保留、移除空态、音频与文字稿清理）`pass=8 fail=0`；系统文件选择器导入实测出现 `第二段.wav` 行并落盘。全工程 JVM 单测 132 项 / 25 suites / failures=0。
- **收听模式（对应原型 `listeningScreen`）**：新增 `Screen.Listening` / `openListening` 与 `ui/ListeningScreen.kt`，全部功能「工具」加入「收听模式」。页面复用原型说明「收听模式：只留播放键与进度，其余界面收起，适合走路或通勤时听。」；有当前单集时显示居中标题、节目名、细进度条与已播/剩余时间、白色大播放/暂停键，无当前单集时给空态提示；底部居中「回到播客」回封面墙。新增 `android/scripts/listening-mode.ps1` 3 项断言（入口/说明/当前单集标题/节目/时间/播放键/回到播客、返回封面墙、无残留）`pass=3 fail=0`，截图 `out/mobile/listening-mode.png`。
- **全部功能面板对齐 `sheetHTML`**：补齐原型「收听」组的「收听历史」与改名为「收藏」；「资料与工具」顺序改为本地文件、下载管理、收听模式、设置；「正在播放」新增「笔记」「分享当前单集」；新增独立「插件」分组（内置插件 → 设置插件 pane、学习卡片页）；底部新增「＋ 添加 RSS」主按钮，直接打开添加订阅浮层（`AddFeedSheet` 上提到 `MainActivity` 全局渲染，不再切走封面墙/改动 `lib_view`）。`state-matrix.ps1` 扩到 19 项（新增底部插件分组/＋ 添加 RSS 断言与打开添订阅浮层断言），并去掉模块开关深链的固定坐标点击；回归 `pass=19 fail=0`，`library-view=29/29`、`local-files=8/8`、`listening-mode=3/3`、`empty-error-states=6/6`。
- **封面自动取色优化（背景染色）**：新增纯算法 `data/CoverTint.kt`：封面缩略图按 OKLCH 取色，只保留有彩度、亮度适中的像素；按 24 个色相桶累计（亮度权重 × 彩度^1.8 权重 × 肤色降权）并做邻桶平滑选主色簇；存在明显副色簇时底部色相偏移最多 ±15.6°，否则做 ±10–12° 冷暖微偏移；导出成深色界面区间（顶色 L 0.385–0.49、彩度 0.06–0.155；底色 L 0.22–0.28、彩度 0.045–0.095），OKLCH→sRGB 做逐级降彩度 gamut 映射，顶色再做白字对比度 ≥4.5:1 守门；灰阶/无封面/缺封面返回空并回退静态 c1/c2。`CoverRepository.tint()` 以 `inSampleSize=8` 解封面并缓存，`TintBackground` 用 `produceState` + 380ms `animateColorAsState` 平滑切换（首帧读 `peekTint` 不闪）。新增 `CoverTintTest` 5 项（红封面色相/白字对比度/底色更深、蓝封面保色相、荧光黄自动压暗、紫+青副色偏移、灰阶/空输入回退），全工程 JVM 单测 138 项 / 26 suites / failures=0；实机截图 `out/mobile/tint-show-hwmym.png`（活力蓝）、`tint-show-office.png`（由红衫取深红，不再被人脸肤色带成棕橙）、`tint-show-casefile.png`（石板蓝灰）、`tint-library.png`；`state-matrix=20/20`、`empty-error-states=6/6` 回归通过。外链 RSS 无本地资产封面仍用原哈希调色板回退。
- **「我的」页补齐原型分组入口**：`MeScreen` 在资料与收藏单集之后新增三张分组卡：「浏览」（首页 → 封面墙、播客库 → 库网格、发现）、「工具」（本地文件、收听模式）、「应用」（主题外观 → 设置外观 pane、设置），对应原型 `meScreen` 的 `浏览 / 工具 / 应用` 行，不再只能经「全部功能」进入。`state-matrix.ps1` 新增 `me-sections` 断言后达 20 项 `pass=20 fail=0`；`library-collections=7/7` 回归通过；截图 `out/mobile/me-sections.png`。
- **代理与镜像（`8fddd6a`）**：`data/NetRoute.kt` 统一出口（直连 `Proxy.NO_PROXY` / 走系统代理 / 自建镜像 URL 改写），接入 `ChartRepository`（榜单、lookup、封面）、`PodcastFeedRepository`（RSS 与章节）、`RadioRepository`、`TranscriptRepository`；`PrefsStore` 持久化 `net_mode` / `mirror_base`；设置 → 订阅与 RSS → 网络 → 代理与镜像面板提供三种模式、镜像网关输入与校验（未配置不允许启用，支持 `{url}` / `?url=` / 路径前缀），当前路由实时显示；`NetRouteTest` 5 项 JVM 单测覆盖改写规则、持久化守卫与本地回环网关真实改写请求；`android/scripts/floating-proxy.ps1` 16 项自动化断言（含悬浮字幕服务/窗口/落盘与代理三模式、镜像保存恢复）当前 `pass=16 fail=0`。全工程 JVM 单测当前 127 项 failures=0；回归 `listen-stats=9/9`、`polish-menus=13/13`、`library-view=29/29`、`state-matrix=17/17`、`empty-error=6/6`、`press=9/9`、`floating-proxy=16/16`。
- **节目详情筛选与搜索入口**：`ShowScreen` 补齐「已下载」筛选（按 `downloadedIds` 过滤；空态「还没有下载这一集的音频。」）与搜索按钮（`contentDescription="搜索节目与单集"`，打开全局 `SearchOverlay`），与原型 `showScreen` 的「最新 / 最早 / 未听 / 已下载」+ 搜索入口对齐（保留产品已有的「已听完」筛选）。新增 `android/scripts/show-filters.ps1` 8 项断言（筛选芯片齐全、无下载时已下载空态且隐藏未下载单集、经 `run-as` 预置 `files/downloads/seed.audio` 与 `.audio.id` 后重启只显示已下载单集、搜索按钮打开搜索页与关闭入口）`pass=8 fail=0`；`state-matrix.ps1`、`press-regression.ps1`、`listening-mode.ps1`、`remote-cover.ps1`、`perf-gfxinfo.ps1` 启动前统一 `pm grant ... POST_NOTIFICATIONS`，避免 `pm clear` 后系统通知权限弹窗挡住用例导致误报；回归 `state-matrix.ps1` `pass=20 fail=0`。
- **外链 RSS 远程封面落盘 + 自动取色**：`CoverRepository` 同时服务资产封面与外部源远程封面：`Show.external` 且 `imageUrl` 为 http/https 时按 URL 哈希落盘 `files/covers/remote-<hash>.img`（`NetRoute` 统一出口、10s/20s 超时、8 MiB 上限、`.tmp` 原子改名、已有非空文件直接复用、移除源时 `forgetRemote` 清理内存/取色/磁盘）；`CoverImage` / `TintBackground` 改用 `repo.peek(show)`、`repo.load(show)`、`repo.tint(show)`，`produceState` key 纳入 `imageUrl`，取色缓存键对外部源为 `show.id|imageUrl`，换图自动重取色；`TintBackground` 对 Planet Money、Office Ladies、How We Made Your Mother 等外部/内置封面都能取到对应主色（如 Planet Money 绿封面取到绿色背景而非哈希调色板棕色）。新增 `android/scripts/remote-cover.ps1`（真实 HTTPS 外链 NPR Planet Money，12 项断言：冷启动进入播客库→添加订阅→feed 落盘→外部源卡片显示远程封面→`remote-*.img` 非空→进入节目页显示 `npr.org · RSS 订阅 · 外部源`→截图像素验证背景绿主导→重启复用磁盘封面缓存），MuMu 实测 `pass=12 fail=0`，截图 `out/mobile/remote-cover-grid.png`、`remote-cover-tint.png`、`remote-cover-cached.png`；重复运行幂等跳过添加路径 `pass=10 fail=0`。注：release 清单 `usesCleartextTraffic="false"` 且不附带 debug 网络配置，明文 HTTP 外链源被系统拒绝且不落假数据，远程封面/订阅验收需使用 HTTPS 源；仅 debug 构建通过 `app/src/debug/res/xml/network_security_config.xml` 放行 `127.0.0.1 / localhost / 10.0.2.2` 回环明文，用于 `scripts/webdav-sync.ps1` 的本机 mock WebDAV 验收。