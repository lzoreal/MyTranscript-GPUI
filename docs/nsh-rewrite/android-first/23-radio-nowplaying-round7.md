# 工作流 2：android7-radio-nowplaying（电台在播元数据与歌词）

## 路径
- worktree：`D:\gpui-worktrees\android7-radio-nowplaying`
- 分支：`nsh/android7-radio-nowplaying`
- 可改：`nsh/src/android/player/AndroidRadioPage.tsx`、新增 `nsh/src/android/player/radio/**`（纯规则/抓取/状态/UI 组件均可）、新增测试文件
- 不要改：`nsh/src/store.ts`、`nsh/src/content/radio.ts`、`nsh/App.tsx`、`nsh/src/platform/**`、`nsh/src/android/home/**`、`nsh/src/android/settings/**`、`nsh/src/android/library/**`、`nsh/android-host/**`、`nsh/src/android/player/AndroidPlayerPage.tsx`、其他页面/路由；不要改旧 `android/`
- 先读：`docs/nsh-rewrite/PLAN7.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 旧基准（只读）：`android/app/src/main/java/com/myt/cover/data/RadioNowPlaying.kt`、`data/RadioLyrics.kt`、`data/RadioCatalogSources.kt`（now_playing 配置）、旧 Expressive 电台页/播放器中使用在播与歌词的 UI/状态逻辑（搜索 `RadioNowPlaying`/`RadioLyrics`/`nowPlaying` 调用点）
- 现参考（只读）：`nsh/src/android/player/AndroidRadioPage.tsx`、`nsh/src/data/radio.ts`（`RadioStation.nowPlayingConfig` 等字段）、`nsh/src/content/radio.ts`、`nsh/src/store.ts` 中 `playStation`/`track`/`playback`/`playbackStatus` 等、`nsh/src/content/lrc.ts`（LRCLIB 歌词解析/请求可复用部分，若有）、旧偏好禁止 COOL 回听接口（不得接入 COOL `/api/replay` 等）

## 要求
1. 新增 `player/radio/nowplaying.ts`（可拆文件）纯规则与真实抓取逻辑，对齐旧 `RadioNowPlayingRules`/`RadioNowPlayingClient`：
   - provider 判定（SomaFM、Radio Paradise、SR、自定义 `now_playing_config`、NONE）、轮询间隔配置解析、响应解析（SomaFM channels JSON、Radio Paradise、SR、自定义配置真实协议）、结果归一化、`sameTrack`/`withAnchor`/`merge` 等锚点与合并规则，尽量与旧规则 1:1 对齐；能复用旧解析逻辑/测试用例就移植为 TS 测试。
   - 真实网络请求（`fetch`）：仅在当前电台播放时按配置间隔轮询；请求失败/超时/返回空如实处理，不伪造元数据；切台/暂停/页面销毁/组件卸载时停止或取消过期请求，避免旧台结果覆盖新台。无 provider 或未配置时返回真实空态，不请求无意义接口。
2. 新增歌词查询（对齐旧 `RadioLyrics` 的真实行为，遵守偏好：保留歌词 LRCLIB，不接 COOL 回听）：
   - 有真实在播曲目/艺人/专辑信息时，通过 LRCLIB 搜索/匹配歌词（复用 `content/lrc.ts` 已封装的 LRCLIB 能力，先读清可用函数；LRCLIB API 的真实返回结构按旧 `RadioLyrics.kt` 与现有 lrc.ts 处理），处理同步/纯文本歌词、版本选择、无结果/请求失败/未匹配到曲目时的真实状态；在没有在播曲目信息前不要用电台名瞎搜歌词。
   - 切歌/切台时刷新/清空对应歌词，过期请求不得覆盖当前曲目；歌词非必须时不阻塞元数据展示。
3. 在 `AndroidRadioPage.tsx` 增加真实可用的在播信息与歌词展示（可为在播卡片扩展或展开区，沿用现有冷淡极简视觉 token，不新增装饰细线/边框噪音，亮暗跟随）：
   - 展示当前电台正在播放的曲目/艺人/专辑/封面/来源（有则显示），加载中、未知/空态、错误可用重试或下次轮询恢复等状态如实展示；testID 使用 `android-radio-nowplaying-*` 规范，便于测试。
   - 电台未播放或当前是同在播/其电台时不要显示错台数据；切台后立即切换/清空旧台在播信息；电台播放中页面显示真实的在播变化（轮询更新）。
   - 歌词区展示真实歌词与状态（加载/空/错误/同步或纯文本按现有能力渲染，不伪造歌词）；若本轮只做展示不做逐行高亮，可显示纯文本/当前行但需写清决策与边界。
4. 新增测试覆盖：provider 判定/自定义配置解析/响应解析（用旧样例/真实结构 fixture）、轮询间隔、sameTrack/anchor/merge、切台/暂停取消与旧请求不覆盖、LRCLIB 搜索结果解析与错误/空态、AndroidRadioPage 在播与歌词展示/切台清空（mock fetch/定时器）。测试放新增文件，遵循仓库测试方式；不依赖真实网络。
5. 跑一次 `nsh check` 与少量定向测试，不跑完整套件。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test、不改旧 `android/`。
- 不新增内置音源/插件市场，不接 COOL 回听接口，不伪造数据或成功状态。
- commit 前缀 `[android7/radio-nowplaying]`；最终汇报 commit、修改文件、支持的 provider/配置协议、轮询/取消策略、歌词匹配策略与边界、测试与检查结果。
