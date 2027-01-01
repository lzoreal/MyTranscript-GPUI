# MyTranscript 全量迁移 nsh：并行工作流计划

目标：把 MyTranscript（原 Windows GPUI `src/` + `crates/mt-*`、Android Kotlin `android/`）全量重写迁移到 `nsh/`，保留自定义主题、插件扩展、音频/电台/播客/转写/AI/学习等能力，最终能在本机构建 Windows / Android / Web 全端安装包。**不建设插件市场（含官方市场、社区插件索引/商店）**，插件只保留本地导入与扩展能力。

当前仓库已有上一阶段成果：`nsh/`（纯 TSX 的完整界面壳与 9 个集成测试，见 `docs/NSH_MIGRATION.md`）。本轮是在其之上做**全量功能重写**。

## 并行规则（所有工作流必须遵守）

1. 每个工作流在独立 git worktree 中工作，只改自己的 worktree，不切换、不修改 `D:\gpui-probe` 主工作区，不 push，不 merge 到 main。
2. 每个独立功能点完成即 commit（提交信息带 `[nsh/<stream>]` 前缀），工作区保持可构建、测试通过。
3. 不要修改其他工作流的专属目录；跨流共享接口先写进 `nsh/src/contracts/` 或在阶段总结中列出待集成项，由主 Agent 合并时适配。
4. 遵守 nsh 响应式规则（见 `docs/NSH_MIGRATION.md` 第 3 节）：组件返回渲染函数；输入框/滑杆不要放在随输入重建的组件体；列表用 JSX `.map` 不用 `Each`；不给 JSX 传 `key`；`Switch`/`Slider` 显式设置尺寸；高频状态只让叶子组件订阅。
5. UI 风格遵守既有偏好：冷淡极简、去装饰细线/边框/分隔线/密集波形柱、液态玻璃清透、动效克制 180ms、减少动效为 0；界面文案只留状态/功能标签/错误与确认提示/tooltip，不写口号、教程、脚注。
6. 不提交任何令牌、Cookie、机器路径、用户隐私；不 push。
7. 完成后在对话中给出：改动清单、每个 commit、改动文件、验证命令与结果、当前进度、待做、自主设计决策与备选。

通用验证命令（在各自 worktree 的 `nsh/` 下）：

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
nsh check
nsh test App.test.tsx
```

既有环境：nsh 0.12.0 已装于 `%LOCALAPPDATA%\nsh`；Android SDK `D:\Android\Sdk`，JDK 21 `C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot`；Inno Setup 6 在 `%LOCALAPPDATA%\Programs\Inno Setup 6`；cargo/rust 可用。多流并行时各自设置独立 `CARGO_TARGET_DIR`（如 `D:\gpui-target-<stream>`），避免 target 目录锁冲突；只有 Android 宿主流可以构建 Android APK。

## 工作流 1：Native 核心与共享领域模型（worktree `D:\gpui-worktrees\core`，分支 `nsh/stream-core`）

- 调研 nshm（https://nsh.dev/docs/nshm 、mixed 模板 `nsh init --template mixed`），在 `nsh/ext/` 建立 nshm Rust crate（如 `myt-core`），以路径依赖复用/封装 `crates/mt-core` 的纯逻辑（store/models/text/hash/lyrics/radio_edit/catalog/theme 校验/plugin manifest 校验等，按依赖可行性挑选并裁剪，不碰 UI/IO/网络）。
- 输出 TS 可导入的类型化 API（让 `nsh` TSX 可调用），并在 `nsh/src/` 增加一个薄的 `native.ts` 适配层：原生模块可用时调用 Rust，不可用（如纯 Web）时回退现有 TS 实现，接口一致。
- 把 `nsh/src/store.ts` 与主题/数据层中适合下沉的纯逻辑（筛选、搜索、hash、规范化、校验）接入原生模块，同时保留 fallback 和全部 9 个测试通过。
- 验证 `nsh check`、`nsh test App.test.tsx`、`cargo test -p mt-core`，并至少构建一次 Windows 与 Web 包证明扩展模块可打包；写出 `nsh/ext/README.md`（API、构建、平台限制）。

## 工作流 2：插件平台（worktree `D:\gpui-worktrees\plugins`，分支 `nsh/stream-plugins`）

- 参考 `docs/plugin-platform-design.md`、`crates/mt-plugin-*`、`assets/plugin-samples/`，在 `nsh/src/plugins/` 重写完整插件平台（TS 部分）：manifest 校验与版本规范化、权限模型与授权确认、本地导入 `.zip` / manifest JSON / `.js`、安装/更新/启停/卸载、签名校验（按参考实现可达范围）、声明式音源与 QuickJS 插件清单、`providers.register` 的 media.home 等 provider 契约、`media.home.search/artistTracks/albumTracks` 等适配层、`sources.getStream` 流解析接口。
- **不建设插件市场**：不做在线插件商店/社区索引/仓库目录 UI；只保留本地导入与扩展能力（可保留本地已安装插件的更新检查占位与说明）。
- 重做 `nsh/src/pages/Plugins.tsx` 及入口：已安装列表、权限标签、启停开关（显式尺寸）、导入入口、错误/空态、移除确认；至少内置一个可用的声明式插件（如 deep-night-radio）与 QuickJS manifest 占位说明（QuickJS 执行若需原生运行时，抽象到 `PluginRuntime` 接口，TS 侧提供降级实现并写清与 core 流的集成点）。
- 音频/内容页通过插件 provider 接口获取音源，不硬编码第三方来源；补齐 `nsh/src/plugins/*.test.ts` / 页面测试并保持原 9 项测试通过。
- 更新 `docs/plugin-platform-design.md` 的 nsh 章节或新增 `nsh/src/plugins/README.md`。

## 工作流 3：电台 / 播客 / 资料库 / 播放器（worktree `D:\gpui-worktrees\content`，分支 `nsh/stream-content`）

- 对齐 Android/桌面现有内容能力：完整电台目录（远程目录增量同步、国家/语言/标签/分类筛选、搜索、收藏/历史、排序/分组）、播客 RSS/OPML 导入订阅与单集播放、音乐首页插件宿主页面（只调用插件 provider 接口，具体插件由插件流提供，先以清晰接口 + mock provider 实现）、播放队列/随机/循环/单曲/定时关闭/倍速、内置试听、歌词（LRC 解析、按时间 seek、可选 LRCLIB 接口，保留歌词/EPG/在播元数据/电台目录等第三方接口，不接 COOL 回听接口）、转写列表联动、下载/离线缓存基础能力。
- 扩展 `nsh/src/store.ts` 的播放/队列/内容数据模型，保持持久化 key 兼容并增加版本迁移（`myt.nsh.state.v1` → v2 时不能丢用户数据）；更新 Home/Radio/Library/Me 等页面及新增页面，维持现有 9 项测试并补充新测试。
- 遵守「永不建设插件市场」「无回听接口」约束；电台目录来源与字段对齐 `assets/radio/catalog_seed.json` / `taxonomy.json`。
- 验收：`nsh check`、`nsh test App.test.tsx` 及新增测试全部通过；至少 `nsh package --target web` 成功。

## 工作流 4：AI / 转写 / 学习工具（worktree `D:\gpui-worktrees\ai`，分支 `nsh/stream-ai`）

- 盘点并迁移 `crates/mt-core/src/{ai_extra,ask,crossask,chapters,excerpt,excerpts,study,study_store,study_ai,mindmap,overview,practice,rules,speaker,transcript,translate,word,year_end,adscan,kb,llm}.rs` 与 `src/{ai,asr,captions,transcript,translate,word,sharecard,art,audiograph,video}.rs`、`crates/mt-mobile` 中对应移动端逻辑，优先纯逻辑与本地可测部分；把模型/网络请求封装为可注入客户端，测试用假客户端。
- 在 `nsh/src/` 新增 `ai/`、`study/`、`transcript/` 领域模块与对应页面（AI 摘要/思维导图/问答、转写/字幕、摘录与收集、学习/练习、年度回顾、分享卡片、Word/文本导出、设置与入口），按现有信息架构接入 Me / Inbox / 播放器转写等入口，不破坏既有页面与测试。
- 遵守文案与极简视觉原则；对依赖远端模型/音视频解码而当前 nsh 无法端到端完成的能力，明确分层：本地纯逻辑 + UI 状态 + 可注入适配器，不伪造已完成。
- 验收：`nsh check`、`nsh test App.test.tsx` 与新增单测/集成测试通过，文档列出能力矩阵与未完成外部依赖。

## 工作流 5：主题 / 样式 / 主题仓库（worktree `D:\gpui-worktrees\themes`，分支 `nsh/stream-themes`）

- 对齐 `docs/THEME.md`、`src/theme/presets.rs`、Android 主题实现：补全 theme.json schema v2 全部字段与 6 套内置主题/播放器样式/歌词样式/效果（glass/glow/eink/reduceMotion 等）的运行时解析与降级；自定义主题导入（文件/ZIP 包）、导出、校验、错误提示、持久化恢复。
- 实现主题资源包与多主题仓库：`catalog.json` 解析（kind=player/lyric/theme）、HTTPS 多仓库、GitHub 镜像回退（jsDelivr/fastly/raw.githubusercontent）、缓存（6 小时）、手动刷新、仓库增删/上下排序、切换代际校验（丢弃在飞结果）、部分失败状态行「N 个仓库未连接，已用缓存」、下载校验 size/sha256、预览图加载缓存；默认仓库 `https://github.com/lzoreal/MyTranscript-Themes`。
- 完善 Themes 页：内置/已导入列表、仓库管理、预览卡、独立播放器/歌词样式槽、当前选中态、导入/导出、空态/错误态；重做相关测试，保留原 9 项测试通过；至少用 Windows 真实渲染截图抽查 6 套主题的首页/播放器/主题页。
- 验收：`nsh check`、`nsh test App.test.tsx` 通过；至少 `nsh package --target windows` 成功。

## 工作流 6：Android 原生宿主与系统集成（worktree `D:\gpui-worktrees\android`，分支 `nsh/stream-android`）

- 研究 nsh 的 Android 嵌入方式（`nsh.aar` / `NshView`，nsh.dev 文档与已安装 nsh 包内 Android 模板），在 `nsh/android-host/` 建 Android 宿主工程（或按 nsh 文档结构接入 Gradle），用 `nsh package --target android` 打底后扩展 Kotlin 宿主能力：
  - 前台服务保活与播放生命周期、MediaSession/通知栏播控（上/下一首、播放/暂停、通知权限、音频焦点/耳机键）、桌面小组件、锁屏/灵动岛/AOD 歌词桥接（参考 `android/` 现有实现与 `docs/` 说明，尽力实现可测部分并标明设备限制）、返回手势/边到边安全区、文件选择/分享、权限请求、深链。
  - 通过 nsh 支持的桥接方式（nshm module / platform API / 宿主 JNI 回调，按实际文档落地）让 TSX 调用原生能力，TS 侧放 `nsh/src/platform/android.ts` 适配层与降级实现。
- 构建 debug 与 release（release 签名可用 debug keystore 占位，不递增版本号），验证 APK 产出；真机/模拟器若在线可安装验证，不可用则在文档写清未验证项。
- 专属目录：`nsh/android-host/`、`nsh/src/platform/android.ts`、必要的 `nsh/ext` Android 模块与构建脚本；不要改动其他流页面（通过接口协作）。
- 验收：`nsh check`、`nsh test App.test.tsx` 通过，`nsh package --target android` 产出 APK，写出 `nsh/android-host/README.md`。

## 主 Agent（本对话）负责

- 维护本计划、创建 worktree、监控各对话进展、审阅与合并各分支、处理跨流集成冲突。
- 负责 Windows 桌面壳集成（托盘/全局热键/SMTC/字幕浮窗/壁纸等，按最终剩余范围）、全端打包、最终验收与交付。
- 合并顺序：core → themes → plugins → content → ai → android；每次合并跑 `nsh check` + 全部测试 + 打包。
