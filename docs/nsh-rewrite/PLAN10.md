# 第十轮：AI 共享链收口 + Android 设置/转写专项巡检 + 桌面更新发布链路（2027-01-01）

第九轮已合入 `main`（`09b594dc`），完整 `nsh test` 467 项通过。本轮继续按“Android UI/功能对齐最优先、Windows 功能可用即可、验收只在合并后统一做”的原则，开 4 条文件范围互不重叠的并行工作流；**各流不运行 `nsh package`、不构建任何安装包、不跑完整 `nsh test`、不 push、不 merge、不使用子 agent**。完成后合入 `nsh/integration10`，统一执行一次 `nsh check` + 一次完整 `nsh test`。

## 工作流（4 条）

| # | 分支 | worktree | 可改范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/r10-ai` | `D:\gpui-worktrees\r10-ai` | `nsh/src/ai/**`、`nsh/src/android/ai/**`、相关新增/既有 AI 测试（如 `android5-ai-about.test.tsx`、`r9-ai-page.test.tsx` 的适配）；不改 settings/transcript/player/library/App.tsx/旧 android | AI 共享链收口：1) 对照旧 Android `EpisodeAsk`/`AiClient`/`AIController`，修复当前 `src/ai/ask.ts`/Android AI 页在“检索原话为空”时仍带空片段请求模型的问题，按旧规则直接给出“文字稿里没有检索到相关原话，换个关键词再试”且不发起模型请求；2) 为 `src/ai/http.ts`/`llm.ts`/`ask.ts` 与 `AndroidAiPage` 补真实 `AbortSignal` 取消链路，切换单集/换请求/离开页面时 abort 在途请求，配合已有代次校验确保晚到响应不污染状态、忙碌态不泄漏；3) 核对旧 Android 的搜索/提问防抖与取消行为，缺则补并测；4) 保持 `AiFlow`、`android5-ai-about`、`r9-ai-page` 既有行为兼容（需要时同步更新断言），新增定向测试覆盖空检索不调模型、abort 取消与防抖/切集取消 |
| 2 | `nsh/r10-android-settings` | `D:\gpui-worktrees\r10-android-settings` | `nsh/src/android/settings/**`、相关新增/既有设置页测试；不改 `nsh/src/android/ai/**`、transcript/player/library/App.tsx/旧 android/根脚本 | 对照旧 Android Expressive 的 `ExpressiveMe`、`ExpressiveSettings`、`ExpressivePluginManagement`、`ExpressiveAudioSources`、`ExpressiveThemeEditor`、`ExpressiveThemePalette`、`ExpressiveRepoSection`、`ExpressiveThemeStyle`、`ExpressiveShare`、`ExpressiveStats`、`ExpressiveYearEnd`、`PlatformPluginsSection` 等，巡检并修复真实交互/状态缺口：Me 入口是否有旧版入口遗漏（尤其 AI 助手等可路由页面的真实入口）、设置项读数/导航/确认/复位、插件管理权限/启用/错误/空态（永不建设插件市场，音源并入插件管理，不新增独立音源）、主题仓库/编辑/删除确认/预览状态、收藏统计/年度回顾真实数据与空态、关于/更新/备份页真实状态与错误；不造假入口、不伪造数据，补定向测试；跨范围问题只记录 |
| 3 | `nsh/r10-android-transcript` | `D:\gpui-worktrees\r10-android-transcript` | `nsh/src/android/transcript/**`、相关新增/既有转写测试；不改 `nsh/src/ai/**`、settings/library/player/App.tsx/旧 android | 对照旧 Android `ExpressiveTranscript`、`ExpressiveTranscriptMore`、`ExpressiveTranscriptPanels`、`ExpressiveWord`、`ExpressiveStudy`、`ui/ReaderScreen`、`ReaderSettings`、`WordLookupSheet`、`WordSelection`、`AsrUi`、`AsrController`、`reader/Intensive` 等，巡检并修复转写/精听/查词/学习页的真实缺口：阅读设置（字号/行距/双语/高亮等已有能力）、转录搜索与跳转、逐句操作（收藏/笔记/复制/摘录/查词/分享）、单词查询与生词本/学习卡片写入、精听四步/盲听/练习状态复位、ASR 面板状态与错误/重试、导出/分享入口和空态/加载/错误；不造假入口，补定向测试；跨范围问题只记录 |
| 4 | `nsh/r10-release` | `D:\gpui-worktrees\r10-release` | `.github/workflows/release.yml`、必要时 `.github/workflows/nsh-package.yml`、`docs/auto-update.md`、`docs/nsh-rewrite/packaging.md`；不改 `nsh/src/**` 页面与 Rust | 收口桌面（nsh）自动更新发布链路：阅读 `docs/auto-update.md`、现有 `.github/workflows/release.yml`、`scripts/nsh-package.ps1`、`nsh/nsh.json`、`docs/nsh-rewrite/packaging.md`；在保留现有 Android release 逻辑的前提下，让 release workflow 同时构建 Windows nsh 安装/便携包，调用 `nsh update-manifest` 生成 `latest.json`（有签名 secret 时生成 `.sig` 与 notes），把 Windows zip/安装器/更新清单与 SHA256SUMS 上传到同一个 GitHub Release；版本号从 tag/手输注入构建，不伪造未执行结果；同步更新文档说明，并做 YAML/脚本级静态校验（不实际运行打包或发布） |

## 共同约束
- 唯一 UI/功能基准：旧 Android Expressive；Windows 只要求核心功能可用，不追视觉；永不建设插件市场；音源管理并入插件管理；不接 COOL 回听接口；亮暗跟随、冷淡极简 token、动效克制原则继续适用。
- 各流只改自己范围；测试放各自新增或明确的既有相关测试。**不跑 `nsh package`、不构建 APK/Windows/Web 安装包、不跑完整 `nsh test`**；可按需跑轻量定向测试（`nsh test --filter <关键词>`）和一次 `nsh check`（`$env:RUSTC_WRAPPER=''`、独立 `CARGO_TARGET_DIR`，结束后清理临时 target）；合并后统一验收。
- 独立 commit，前缀 `[r10/<stream>]`；不 push/merge、不改 `D:\gpui-probe` 主工作区、不改旧 `android/`、不改其他 worktree。
- 每流先读本计划、`REPORT9.md`、`docs/NSH_MIGRATION.md`、`round8-pages.md` 及旧 Android 对应参考实现，再动手；完成后在自己的提交说明（或 `docs/nsh-rewrite/android-first/round10-*.md`）写清改动、验证、发现但未改的跨范围问题。
- 注意 `docs/NSH_MIGRATION.md` 中部分平台能力描述可能落后于代码（例如 Android QuickJS/媒体桥已在 `nsh/ext/myt-core`、`nsh/src/media/android.ts`、`nsh/android-host` 中实现），动手前以当前代码为准，必要时在汇报中记录文档偏差，不要按旧文档做重复实现。

## 合并后统一验收（主流程）
1. 4 条分支合入 `nsh/integration10`，处理冲突。
2. 一次 `nsh check` + 一次完整 `nsh test`；本轮仍不构建安装包，不在分支持续打包。
3. 更新 `docs/nsh-rewrite/android-first/REPORT10.md`，清理本轮 worktree、临时 target 与任务标签页。
