# 工作流 4：AI / 转写 / 学习工具 能力矩阵与外部依赖

分支 `nsh/stream-ai`，worktree `D:\gpui-worktrees\ai`。全部新增逻辑为纯 TypeScript，位于 `nsh/src/{ai,study,transcript}/`；页面位于 `nsh/src/pages/`；模型与网络调用通过可注入的 `HttpTransport` / `ChatClient` 传入，单元测试使用假传输与假客户端。

## 状态约定

| 标记 | 含义 |
| --- | --- |
| ✅ 纯逻辑已迁移 | mt-core / src 对应纯逻辑已用 TS 重实现，并由 `*.test.ts` 覆盖 |
| ✅ UI 已接入 | 有 nsh 页面与入口，本地状态可交互 |
| ✅ 注入适配器 | 真实调用需要外部模型/网络，接口可注入；测试只验证请求构造与响应解析 |
| ⚠️ 外部依赖 | 依赖远端模型、网络、桌面保存对话框、音视频解码或尚未存在的上游数据源，未伪造完成 |

## 能力矩阵

| 领域 | 源实现（只读参照） | nsh 模块 | 纯逻辑 | 测试 | UI / 入口 | 状态与边界 |
| --- | --- | --- | --- | --- | --- | --- |
| HTTP 传输 | `mt-core/src/llm.rs` 等 | `src/ai/http.ts` | `fetchTransport` / `fakeTransport` | 经 llm/translate/word 测试 | — | ✅ 注入适配器；真实网络需运行时 |
| 模型协议 | `mt-core/src/llm.rs` | `src/ai/llm.rs → llm.ts` | 7 个服务商、OpenAI/Claude/Gemini 协议、URL 策略（仅 HTTPS 或本机 loopback）、请求体、响应解析、模型列表、JSON 提取 | `ai.test.ts` | `AiSettings.tsx` | ✅ 注入适配器；无真实 key 时 UI 明示未配置 |
| 单集问答 | `mt-core/src/ask.rs` | `src/ai/ask.ts` | 中英文分词、cue 检索、上下文挑选、引用拆分、提问模板 | `ai.test.ts` | `Ai.tsx` 问答页、`AiSettings` | ✅ 注入适配器；未配置时显示空态与设置入口，不生成假回答 |
| 跨集问答 | `mt-core/src/crossask.rs` | `src/ai/ask.ts`（`searchLibrary` / `askLibrary` / `splitLibraryCitations`） | 多集检索、库级提示词与引用解析 | `ai.test.ts` | — | ✅ 纯逻辑；⚠️ nsh 尚无真实单集资料库，UI 未接 |
| 广告/推广/寒暄扫描 | `mt-core/src/adscan.rs`、`ai_extra.rs` | `src/ai/adscan.ts` | 关键词/模式启发式、区间合并、手动编辑、AI 区间解析 | `ai.test.ts` | — | ✅ 纯逻辑；⚠️ 未接入播放器自动跳过 |
| 学习 AI 解析 | `mt-core/src/study_ai/*` | `src/ai/study_ai.ts` | 当前句/整集解析、容错 JSON、EpisodeAcc 合并、分块、章节/金句解析与合并、学习问答上下文 | `ai.test.ts` | — | ✅ 纯逻辑；⚠️ 未接真实模型按钮 |
| 概览 | `mt-core/src/overview.rs` | `src/ai/overview.ts` | 抽样、提示词、解析、实体提及提取 | `ai.test.ts` | `Ai.tsx` 概览 | ✅ 本地提炼 + 配置模型后可生成 |
| 思维导图 | `mt-core/src/mindmap.rs` | `src/ai/mindmap.ts` | 章节/句子构树、Markdown、SVG 生成 | `ai.test.ts` | `Ai.tsx` 思维导图 | ✅ 本地生成；SVG 文本复制 |
| 智能规则 | `mt-core/src/rules.rs` | `src/ai/rules.ts` | 预设、状态/排序循环、匹配、应用排序限量、同节目下一集、分组过滤 | `ai.test.ts` | — | ✅ 纯逻辑；⚠️ 未接 UI |
| 文本工具 | `mt-core/src/text.rs` | `src/ai/text.ts` | 截断、XML 转义、媒体清洗、FNV-1a | 经 mindmap/sharecard | — | ✅ 纯逻辑 |
| 转写文档 | `mt-core/src/transcript.rs`、`captions.rs` | `src/transcript/document.ts` | JSON/VTT 解析、双语合并、实验包导入、时间轴、字词时间估算、SRT/VTT/纯文本、统计 | `transcript.test.ts` | `Transcript.tsx`、`Player.tsx` 转写页 | ✅ 本地；导入来源为剪贴板（VTT / 实验 JSON） |
| 说话人 | `mt-core/src/speaker.rs` | `src/transcript/speaker.ts` | 声纹名解析、JSON 说话人、启发式推断、自定义覆盖名 | `transcript.test.ts` | — | ✅ 纯逻辑；⚠️ 自定义命名 UI 未接 |
| 翻译 | `src/translate.rs` | `src/transcript/translate.ts` | 目标语言码、4 引擎（Google / MyMemory / Microsoft / OpenAI 兼容）、缓存（条数/字节上限）、批量去重 | `transcript.test.ts` | `Transcript.tsx`、`AiSettings.tsx` | ✅ 注入适配器；⚠️ 真实翻译需网络与凭证 |
| 词典/生词释义 | `src/word.rs` | `src/transcript/word.ts` | Youdao 词典解析、AI 释义解析、缓存键、混合兜底 | `transcript.test.ts` | — | ✅ 注入适配器；⚠️ 未接词条点击 UI |
| 分享卡片 | `src/sharecard.rs` | `src/transcript/sharecard.ts` | 1080×1080 / 1080×1350 布局、文本折行、SVG 转义、纯文本文案、文件名 | `transcript.test.ts` | `ShareCard.tsx`，转写页与播放器入口 | ✅ SVG 预览/复制/桌面保存；⚠️ PNG 光栅化需平台画布，未实现 |
| 导出 | `src/word.rs`、`mt-core/src/kb.rs` | `src/transcript/export.ts` | 纯文本/SRT/VTT/Markdown、ZIP store 与 CRC32、WordprocessingML（docx）生成、生词 CSV、Obsidian 知识库构建 | `transcript.test.ts` | `Transcript.tsx` 导出 Word/文本；`Study.tsx` 导出 CSV | ✅ 字节生成与桌面保存；⚠️ 非桌面环境回退复制 Markdown/CSV；知识库 buildKb 纯逻辑未接 UI |
| 生词 SRS | `mt-core/src/study.rs`、`study_store.rs` | `src/study/srs.ts`、`store.ts` | 词形清洗、学习阶梯、到期队列、统计、覆盖率、设置/缓存/CSV/持久化适配 | `study.test.ts` | `Study.tsx` 生词/摘录 | ✅ 本地存储 |
| 练习 | `mt-core/src/practice.rs` | `src/study/practice.ts` | 规范化、目标词、填空、判分、听写百分比 | `study.test.ts` | `Study.tsx` 练习 | ✅ 本地；句子来自当前示例转写 |
| 摘录 | `mt-core/src/excerpt.rs`、`excerpts.rs` | `src/study/excerpts.ts` | 定位当前句、上下文窗口、去重 ID、摘录本、Markdown 分组 | `transcript.test.ts` | `Study.tsx`、`Transcript.tsx`、`Player.tsx` 摘录按钮 | ✅ 本地存储 |
| 年度回顾 | `mt-core/src/year_end.rs` | `src/study/yearreview.ts` | 按年聚合分钟/集数/节目/月份/学习/摘录、文本导出、示例数据 | `study.test.ts` | `YearEnd.tsx` | ✅ 页面使用明确标注的“示例数据”；⚠️ 尚无真实年度收听历史接入 |
| 状态与设置 | `study_store.rs` 等 | `src/ai/state.ts`、`src/ai/files.ts` | Storage 适配、设置/生词/摘录/转写/概览/导图 signal、桌面保存封装 | 经 UI 流程测试 | `Me.tsx`、`AiSettings.tsx`、`App.tsx` | ✅ 持久化经 nsh Storage；文件保存经 `nsh/desktop` FileDialog |
| 入口接线 | — | `App.tsx`、`store.ts`、`Me.tsx`、`Player.tsx` | 6 个屏幕：`ai` / `transcript` / `study` / `year-end` / `share` / `ai-settings` | `AiFlow.test.tsx`、`App.test.tsx` | Me 行与播放器转写顶栏/逐句摘录 | ✅ 既有页面与 9 项测试保持通过 |

## 外部依赖与未完成项（不伪造）

1. **真实模型与网络**：`llm`、`translate`、`word`、`ask`、`overview` 的真实结果依赖运行时网络和用户配置的 API Key；测试只注入假客户端/假传输。无 key 或未配置模型时，AI 页只展示本地概览/本地思维导图，问答显示“未配置 AI 模型”与设置入口。
2. **真实 ASR / 音视频解码**：源 `src/asr.rs`、`src/audiograph.rs`、`src/video.rs` 及 `mt-core` 中依赖媒体解码的路径未迁移；nsh 当前无对应本地解码能力。转写页以“导入剪贴板字幕（VTT/实验包 JSON）”与内置示例转写工作，不声称支持音频识别。
3. **PNG 光栅化**：分享卡片仅输出 SVG、纯文本文案与 SVG 文件保存；不生成 PNG，也不声称已完成平台画布渲染。
4. **桌面保存对话框**：Word/CSV/SVG 保存依赖 `FileDialog.saveFile` 与 `fs/promises`；非桌面或取消保存时回退到剪贴板复制（Word 导出回退 Markdown，CSV 回退文本）。
5. **跨集问答 / 智能规则 / 广告跳过 / 说话人重命名 / 知识库导出**：纯逻辑与单测已完成，但 nsh 当前缺少真实多集资料库、播放进度规则持久化与对应设置界面，未接 UI。
6. **年度回顾**：当前页面使用 `sampleListening(2026)` 示例数据并在界面标注“示例数据”；真实收听历史需主流程合并后接入 `buildYearReview`。
7. **Inbox 入口**：nsh 当前无 Inbox 页面，入口按现有信息架构接入 Me 与播放器转写；若后续新增 Inbox，可复用 `ai` / `study` / `transcript` 屏幕路由。
8. **分享卡片预览**：SVG 以 `data:image/svg+xml` 传给 nsh `Image`，UI 测试仅验证节点与页面流程不抛错；不同平台的实际 SVG 渲染效果需在目标端截图抽查。
9. **Android 构建**：按并行规则不在本工作流构建 Android，不涉及 `android/` 目录。
10. **数据存储**：设置、生词、摘录经 nsh `Storage` 持久化；当前转写文档未持久化（每次启动恢复示例转写 + 可重新导入剪贴板），不声称已保存真实转写历史。

## 验证

```powershell
cd D:\gpui-worktrees\ai\nsh
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
nsh check
nsh test
```

新增测试：`src/ai/ai.test.ts`（6 项）、`src/transcript/transcript.test.ts`（11 项）、`src/study/study.test.ts`（5 项）、`AiFlow.test.tsx`（5 项 UI 流程）；既有 `App.test.tsx`（9 项）保持通过。
