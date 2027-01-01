# 工作流 4：AI / 转写 / 学习工具 能力矩阵与外部依赖

分支 `nsh/stream-ai2`（第二轮收尾），worktree `D:\gpui-worktrees\ai2`。全部新增逻辑为纯 TypeScript，位于 `nsh/src/{ai,study,transcript}/`；页面位于 `nsh/src/pages/`；模型与网络调用通过可注入的 `HttpTransport` / `ChatClient` 传入，单元测试使用假传输与假客户端。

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
| 跨集问答 | `mt-core/src/crossask.rs` | `src/ai/ask.ts`（`searchLibrary` / `askLibrary` / `splitLibraryCitations`）、`src/ai/library.ts` | 多集检索、库级提示词与引用解析；本地资料库聚合（当前真实转写 + 被新导入替换后归档的转写，按 show/title/date 去重，最多 6 集 / 2M 字符） | `ai.test.ts` | `Ai.tsx`「资料库」页：空态、集数、检索来源（节目/标题/时间/原文/译文）、未配置模型时仅检索来源 | ✅ UI 已接入；资料库来自本地真实转写（内置示例不计入）；未配置模型时不生成回答；⚠️ 真实模型回答需网络与凭证 |
| 广告/推广/寒暄扫描 | `mt-core/src/adscan.rs`、`ai_extra.rs` | `src/ai/adscan.ts`、`src/ai/adplayer.ts`、`src/ai/adplayer_state.ts` | 关键词/模式启发式、区间合并、手动编辑、AI 区间解析；播放器跳过闸门（默认关闭；仅在连续前进播放跨过区间起点且命中级别、强匹配/AI 置信时跳到区间尾；跳转/暂停/从区间内开始不跳过）、逐句标记、设置解析与持久化 | `ai.test.ts` | `Player.tsx` 转写面板：广告段数/未检测到广告摘要、逐句「广告/推广/填充」标记、自动跳过开关、标记开关、级别循环（仅广告→广告+推广→含填充→已关闭）、仅强匹配开关 | ✅ UI 已接入，`mt.nsh.adplayer` 持久化；默认不跳过；⚠️ 仅对含转写（track.transcript）的曲目生效 |
| 学习 AI 解析 | `mt-core/src/study_ai/*` | `src/ai/study_ai.ts` | 当前句/整集解析、容错 JSON、EpisodeAcc 合并、分块、章节/金句解析与合并、学习问答上下文 | `ai.test.ts` | — | ✅ 纯逻辑；⚠️ 未接真实模型按钮 |
| 概览 | `mt-core/src/overview.rs` | `src/ai/overview.ts` | 抽样、提示词、解析、实体提及提取 | `ai.test.ts` | `Ai.tsx` 概览 | ✅ 本地提炼 + 配置模型后可生成 |
| 思维导图 | `mt-core/src/mindmap.rs` | `src/ai/mindmap.ts` | 章节/句子构树、Markdown、SVG 生成 | `ai.test.ts` | `Ai.tsx` 思维导图 | ✅ 本地生成；SVG 文本复制 |
| 智能规则 | `mt-core/src/rules.rs` | `src/ai/rules.ts`、`src/ai/rules_state.ts` | 预设、状态/排序循环、匹配、应用排序限量、同节目下一集、分组过滤；规则列表条目（新增/删除/启停/上下移/编辑/优先级/持久化解析），默认「最近未听」「短集优先」 | `ai.test.ts` | `Rules.tsx`（Me → 智能规则）：列表、启停、上移/下移优先级、状态/排序/时间/时长/集数循环、当前生效标记、按真实订阅单集池实时计算命中集数与前 3 条结果 | ✅ UI 已接入，`mt.nsh.rules` 持久化；真实节目池来自已订阅播客；无订阅时显示空态；收藏/下载/进度集合当前为空（未持久化这些状态） |
| 文本工具 | `mt-core/src/text.rs` | `src/ai/text.ts` | 截断、XML 转义、媒体清洗、FNV-1a | 经 mindmap/sharecard | — | ✅ 纯逻辑 |
| 转写文档 | `mt-core/src/transcript.rs`、`captions.rs` | `src/transcript/document.ts`、`src/transcript/persist.ts` | JSON/VTT 解析、双语合并、实验包导入、时间轴、字词时间估算、SRT/VTT/纯文本、统计；文档校验/序列化（1.5M 字符上限）与 KV 持久化 | `transcript.test.ts` | `Transcript.tsx`、`Player.tsx` 转写页 | ✅ 本地；`mt.nsh.transcript` 持久化，启动恢复；「选择文件」通过 nsh Picker 导入 `.vtt`/JSON（文件主名作标题、今日日期），剪贴板导入保留原元信息；翻译/说话人重命名会写回持久化 |
| 说话人 | `mt-core/src/speaker.rs` | `src/transcript/speaker.ts` | 声纹名解析、JSON 说话人、启发式推断、自定义覆盖名 | `transcript.test.ts` | `Transcript.tsx` 说话人区：逐说话人输入重命名（防抖 450ms 保存，回车立即保存），逐句显示覆盖后的说话人名 | ✅ 本地，`mt.nsh.speakers` 持久化 |
| 翻译 | `src/translate.rs` | `src/transcript/translate.ts` | 目标语言码、4 引擎（Google / MyMemory / Microsoft / OpenAI 兼容）、缓存（条数/字节上限）、批量去重 | `transcript.test.ts` | `Transcript.tsx`、`AiSettings.tsx` | ✅ 注入适配器；⚠️ 真实翻译需网络与凭证 |
| 词典/生词释义 | `src/word.rs` | `src/transcript/word.ts`、`src/pages/Dictionary.tsx` | Youdao 词典解析、AI 释义解析、缓存键、混合兜底、`splitWordTokens` 可点英文词切分 | `transcript.test.ts` | 转写句子的英文词可点查词；学习页生词条点击查词；面板显示音标/释义/例句/来源（AI 或词典）并可加入生词本 | ✅ 注入适配器；⚠️ 真实查词需网络或配置模型；无结果/失败显示错误态 |
| 分享卡片 | `src/sharecard.rs` | `src/transcript/sharecard.ts`、`src/transcript/sharepng.ts` | 1080×1080 / 1080×1350 布局、文本折行、SVG 转义、纯文本文案、文件名；同一布局的 Canvas 2D 绘制与 PNG 文件名 | `transcript.test.ts` | `ShareCard.tsx`，转写页与播放器入口；SVG 预览/复制/保存 +「保存 PNG」 | ✅ PNG 优先走 nsh `OffscreenCanvas.convertToBlob({type:"image/png"})` 并由桌面保存；无离屏画布平台（含 headless 测试）显示「当前平台不支持画布导出，已保留 SVG」并保留 SVG；⚠️ 真机/桌面实际 PNG 保存需在带画布渲染的平台验证 |
| 导出 | `src/word.rs`、`mt-core/src/kb.rs` | `src/transcript/export.ts`、`src/ai/kbexport.ts` | 纯文本/SRT/VTT/Markdown、ZIP store 与 CRC32、WordprocessingML（docx）生成、生词 CSV、Obsidian 知识库构建；本地资料库 → 知识库输入、Markdown 合集、ZIP 打包 | `transcript.test.ts`、`study.test.ts` | `Transcript.tsx` 导出 Word/文本；`Study.tsx` 导出 CSV 与「导出知识库」（ZIP，失败回退复制 Markdown） | ✅ 字节生成与桌面保存；⚠️ 非桌面环境回退复制 Markdown/CSV/知识库文本 |
| 生词 SRS | `mt-core/src/study.rs`、`study_store.rs` | `src/study/srs.ts`、`store.ts` | 词形清洗、学习阶梯、到期队列、统计、覆盖率、设置/缓存/CSV/持久化适配 | `study.test.ts` | `Study.tsx` 生词/摘录 | ✅ 本地存储 |
| 练习 | `mt-core/src/practice.rs` | `src/study/practice.ts` | 规范化、目标词、填空、判分、听写百分比 | `study.test.ts` | `Study.tsx` 练习 | ✅ 本地；句子来自当前示例转写 |
| 摘录 | `mt-core/src/excerpt.rs`、`excerpts.rs` | `src/study/excerpts.ts` | 定位当前句、上下文窗口、去重 ID、摘录本、Markdown 分组 | `transcript.test.ts` | `Study.tsx`、`Transcript.tsx`、`Player.tsx` 摘录按钮 | ✅ 本地存储 |
| 年度回顾 | `mt-core/src/year_end.rs` | `src/study/yearreview.ts`、`src/study/listening.ts`、`src/study/listening_store.ts` | 按年聚合分钟/集数/节目/月份/学习/摘录、文本导出、示例数据；真实收听聚合（仅非直播曲目、仅正常前进播放秒数，暂停/跳转不计，按单集+本地日期合并，≥92% 或播完记完成，年份列表与门槛） | `study.test.ts` | `YearEnd.tsx`：有真实数据时标题标注「真实收听记录」并按年份切换；无真实数据时标注「示例数据」 | ✅ 真实收听来自播放器 progress/end，`mt.nsh.listening` 持久化；⚠️ 不导入旧 Android 端收听历史；无真实数据才显示示例 |
| 状态与设置 | `study_store.rs` 等 | `src/ai/state.ts`、`src/ai/files.ts`、`src/ai/{rules_state,adplayer_state}.ts` | Storage 适配、设置/生词/摘录/转写/资料库/说话人/规则/广告跳过/收听历史 signal、桌面保存封装 | 经 UI 流程测试与单测 | `Me.tsx`、`AiSettings.tsx`、`App.tsx` | ✅ 持久化经 nsh Storage（键：`mt.nsh.transcript` / `mt.nsh.library` / `mt.nsh.speakers` / `mt.nsh.rules` / `mt.nsh.adplayer` / `mt.nsh.listening` 等）；文件保存经 `nsh/desktop` FileDialog |
| 入口接线 | — | `App.tsx`、`store.ts`、`Me.tsx`、`Player.tsx` | 7 个屏幕：`ai` / `transcript` / `study` / `year-end` / `share` / `ai-settings` / `rules` | `AiFlow.test.tsx`、`App.test.tsx` | Me 行（AI 助手/智能规则/转写/学习/年度回顾）与播放器转写顶栏/逐句摘录/广告控制 | ✅ 既有页面与测试保持通过 |

## 外部依赖与未完成项（不伪造）

1. **真实模型与网络**：`llm`、`translate`、`word`、`ask`、`overview` 的真实结果依赖运行时网络和用户配置的 API Key；测试只注入假客户端/假传输。无 key 或未配置模型时，AI 页只展示本地概览/本地思维导图，问答与资料库显示未配置入口（资料库仍可检索来源）。
2. **真实 ASR / 音视频解码**：源 `src/asr.rs`、`src/audiograph.rs`、`src/video.rs` 及 `mt-core` 中依赖媒体解码的路径未迁移；nsh 当前无对应本地解码能力。转写页以「选择文件导入 `.vtt`/JSON」「剪贴板导入」与内置示例转写工作，不声称支持音频识别。
3. **PNG 输出**：`sharepng.ts` 通过 nsh `OffscreenCanvas` + `convertToBlob({type:"image/png"})` 原生光栅化，保存走桌面 `FileDialog`；`nsh test` 的 headless 运行不提供离屏画布，会在页面显示「当前平台不支持画布导出，已保留 SVG」并保留 SVG 保存/复制；真实平台的 PNG 字节与字体渲染需在目标端实测（单元测试用假 ctx 验证绘制调用与布局参数一致）。
4. **桌面保存对话框**：Word/CSV/SVG/PNG/知识库 ZIP 保存依赖 `FileDialog.saveFile` 与 `fs/promises`；非桌面或取消保存时回退到剪贴板复制（Word 导出回退 Markdown，CSV 回退文本，知识库回退 Markdown 合集）。
5. **跨集资料库的数据范围**：资料库仅由本地实际转写构成：当前转写（非内置示例）与之后被新导入替换并归档的转写（`mt.nsh.library`，最多 6 集、2M 字符，归档同样占用 5MB Storage 预算）；不抓取远端转写、不把示例转写当作真实资料。
6. **年度回顾的数据范围**：真实数据来自 nsh 播放器非直播曲目的 progress 秒数聚合（`mt.nsh.listening`）；不读取旧 Android 端历史、不统计直播电台时长；首次无播放记录时明确显示「示例数据」。
7. **智能规则的应用范围**：规则对当前订阅播客单集池实时计算；收藏/已下载/已索引集合当前未持久化（已索引按当前真实转写标题匹配），因此依赖这些条件的规则可能命中 0 集；规则只展示命中结果，尚未接入播放器队列自动编排。
8. **广告跳过的边界**：仅对带 `track.transcript` 的曲目做启发式扫描并展示标记/跳过；默认关闭自动跳过且开启仅强匹配；AI 语义扫描协议已有纯逻辑，但未在播放器里自动调用模型；已跳过区间不再二次跳过，用户手动回听广告不会被强行跳走。
9. **Inbox 入口**：nsh 当前无 Inbox 页面，入口按现有信息架构接入 Me 与播放器转写；若后续新增 Inbox，可复用 `ai` / `study` / `transcript` 屏幕路由。
10. **分享卡片预览**：SVG 以 `data:image/svg+xml` 传给 nsh `Image`，UI 测试仅验证节点与页面流程不抛错；不同平台的实际 SVG/PNG 渲染效果需在目标端截图抽查。
11. **Android 构建**：按并行规则不在本工作流构建 Android，不涉及 `android/` 目录。
12. **数据存储**：设置、生词、摘录、转写、资料库、说话人重命名、智能规则、广告跳过设置、收听历史均经 nsh `Storage` 持久化；转写单条上限 1.5M 字符/资料库 2M 字符，超出时保留内存状态并显示未保存状态；共享 5MB 配额下的极端多集场景未做分页清理。

## 验证

```powershell
cd D:\gpui-worktrees\ai2\nsh
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
$env:CARGO_TARGET_DIR = "D:\gpui-target-ai2"
nsh check
nsh test
```

测试覆盖：`src/ai/ai.test.ts`（9 项）、`src/transcript/transcript.test.ts`（15 项）、`src/study/study.test.ts`（7 项）、`AiFlow.test.tsx`（7 项 UI 流程）；既有 `App.test.tsx` 等保持通过。
