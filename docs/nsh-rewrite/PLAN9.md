# 第九轮：Android 页面专项、笔记存储统一与启动/内容交互收口（2027-01-01）

第八轮已合并 `main`（`7a6bf25a`），合并后 `nsh check` 通过，完整 `nsh test` 为 446 项（445 通过、0 失败、1 跳过）。本轮继续围绕 `REPORT8.md`、`round8-pages.md`、`NSH_MIGRATION.md` 中已经记录的 Android 优先缺口，开 4 条文件范围尽量不重叠的并行工作流；**验收只在合并后进行，各流不打包 APK/Windows/Web 安装包、不跑完整 `nsh test`、不 push、不 merge、禁止子 agent**。

## 工作流（4 条）

| # | 分支 | worktree | 负责范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/r9-ai-page` | `D:\gpui-worktrees\r9-ai-page` | `nsh/src/android/ai/AndroidAiPage.tsx`、`nsh/src/android/ai/parts.tsx`、必要时 `nsh/src/android/ai/AndroidAiSettingsPage.tsx`；新增 AI 页测试；不改其它页面、state/store | Android AI 助手页专项：解决模块级信号导致切换单集后 `question/answer/lib*/overview*` 残留上一集内容的问题；在单集或当前转写文档变化、离开再进入页面时正确重置或按单集隔离状态；为在途问答/概览/资料库请求加代次校验，晚到响应不得覆盖新单集；对照旧 Android AI 页检查空态/未配置/错误/加载/重试/复制等真实交互缺口并只修可证实差异；补充切换单集、在途竞态与核心路径测试 |
| 2 | `nsh/r9-notes-store` | `D:\gpui-worktrees\r9-notes-store` | `nsh/src/android/library/state.ts`、`nsh/src/android/transcript/transcriptState.ts`、`nsh/src/android/library/AndroidNotesPage.tsx`、`nsh/src/android/settings/backup.ts`、相关测试；不改 AI/播放器/App.tsx/下载本地文件/转写页面组件 | 统一单集笔记（`library/state.note` 旧路径）与转写句子/精听笔记的底层存储与查询：先对照旧 Android 笔记/摘录/书签模型与现有两套持久化口径，设计兼容旧存储键与旧备份快照的规范化模型；提供一次性幂等迁移/读取兼容，不丢旧数据、不重复计数；笔记中心继续合并展示但写入走统一来源，编辑/删除同步正确；备份导出/恢复纳入并保持对旧快照兼容；补迁移、幂等、删除、备份往返测试与必要的存储版本说明 |
| 3 | `nsh/r9-android-player` | `D:\gpui-worktrees\r9-android-player` | `nsh/src/android/player/**`（`AndroidPlayerPage.tsx`、队列、视频、直播、电台页）、仅在确需桥接时改 `nsh/src/platform/android.ts`；新增播放器相关测试；不改 `ai/**`、`library/**`、`transcript/**`、`App.tsx`、悬浮字幕 Kotlin/已有测试 | 对照旧 Android Expressive 播放器/队列/视频/直播/电台页面做真实缺口巡检并修复可证实项：播放页信息层级与操作（收藏、倍速、定时、睡眠、队列、字幕/AI 入口按实际能力）、队列空态/当前项/删除与续播、视频/直播/电台页空态加载失败重试与状态复位、跨单集切换残留状态、返回行为、错误提示；不引入假入口、不伪造数据；每个修复附测试或可复核验证说明，发现跨范围缺口写进提交说明 |
| 4 | `nsh/r9-bootstrap-content` | `D:\gpui-worktrees\r9-bootstrap-content` | `nsh/App.tsx`、`nsh/src/android/transcript/AndroidTranscriptPage.tsx`、`nsh/src/android/transcript/TranscriptPanels.tsx`、`nsh/src/android/transcript/TranscriptMoreSheet.tsx`、`nsh/src/android/library/AndroidDownloadsPage.tsx`、`nsh/src/android/library/AndroidLocalFilesPage.tsx`；新增测试；不改 `library/state.ts`、`transcriptState.ts`、`AndroidNotesPage.tsx`、`backup.ts` | 应用启动层统一初始化资料库/转写本地态，避免各页首次进入时各自拉起或桌面/Web 壳遗漏初始化，且不得重复加载或在响应式求值里写入信号；转写空态补“导入字幕/离线转写”等已有真实能力的直达按钮并复用现有流程；下载页单条删除、本地文件移除改为与旧 Android 一致的确认流程（二次确认/取消复位），补取消/确认/状态复位测试 |

## 共同约束
- 唯一 UI/功能基准仍是旧 Android Expressive 实现；Windows 只要求核心功能可用，不追视觉；插件市场永不建设；音源管理并入插件管理；不接 COOL 回听接口；亮暗跟随、冷淡极简 token、动效克制原则继续适用。
- 各流只改自己范围；测试放各自新增或明确的既有相关文件。**不运行 `nsh package`、不构建 APK/Windows/Web 安装包、不跑完整 `nsh test`**；可按需跑很轻的定向测试（如 `nsh test --filter <关键词>`）和一次轻量 `nsh check`（`RUSTC_WRAPPER=''`、独立 `CARGO_TARGET_DIR`，结束后删除临时 target 目录）；合并后统一验收。
- 独立 commit，前缀 `[r9/<stream>]`；不 push、不 merge、不改 `D:\gpui-probe` 主工作区、不改旧 `android/`、不修改其他 worktree。
- 先读本计划、`REPORT8.md`、`round8-pages.md`、`NSH_MIGRATION.md` 及旧 Android 对应参考实现，再动手；发现跨范围问题只记录在提交说明/报告中，不去改其他流文件。
- 每流完成后把改动与验证结果写进自己的提交说明（或新增范围明确的 `docs/nsh-rewrite/android-first/round9-*.md`），便于合并验收。

## 合并后统一验收（主流程）
1. 4 条分支合入 `nsh/integration9`，处理冲突。
2. 一次 `nsh check` + 一次完整 `nsh test`；只在需要真机验证时再构建一次 APK，Web/桌面安装包本轮不编译。
3. 更新 `docs/nsh-rewrite/android-first/REPORT9.md` 与必要的 README/矩阵；清理本轮 worktree、临时 target 与日志，工作区保持干净。
