# 工作流 4：android-transcript（转写/精听/学习）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-transcript`
- 分支：`nsh/android3-transcript`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`
- 可改范围：仅 `nsh/src/android/transcript/**`（替换 2 个占位文件 + 本目录子组件/适配器）。不要改 `App.tsx`、`src/store.ts`、`src/ui.tsx`、其他目录。

## 目标
把旧 Android 的转写/精听/查词/更多面板/学习能力完整落到 Android 专用页面，优先覆盖旧 Android `ExpressiveTranscript` 与 `ExpressiveTranscriptMore/Panels` 的核心交互，保证真实 seek/导出/导入/查词/学习动作。

## 旧 Android 基准（只读参考）
- `theme/expressive/ExpressiveTranscript.kt`、`ExpressiveTranscriptMore.kt`、`ExpressiveTranscriptPanels.kt`、`ExpressiveWord.kt`、`ExpressiveTranscript` 相关状态在 `ExpressiveState.kt`/`ExpressiveVmAdapter.kt` 的段落（只读理解行为）
- 经典参考：`ui/ReaderScreen.kt`、`ui/ReaderSettings.kt`、`ui/WordLookupSheet.kt`、`ui/WordSelection.kt`、`ui/AsrUi.kt`、`ui/ExcerptsScreen.kt`
- 旧功能参考：`feature/playback/AsrController.kt`、`TranscriptCacheController.kt`、`ai/AIController.kt`、`media/MediaArtworkLoader.kt`
- 新 nsh 参考：`src/pages/Transcript.tsx`、`src/pages/Study.tsx`、`src/pages/Ai.tsx`、`src/transcript/**`、`src/study/**`、`src/ai/**`、`src/store.ts`、`src/ui.tsx`。

## 必须实现
1. `AndroidTranscriptPage.tsx`：
   - 顶部节目/集信息、返回/返回播放；转写正文按时间轴分段/说话人/双语显示、当前行跟随与点击 seek、自动滚动开关、字号/行距/翻译/显示模式等阅读设置（与旧版对齐的可用项）。
   - 查词：点英文单词/选择文本 → 查词面板/词典结果（复用现有 dictionary/word 逻辑或本地数据结构），无结果如实提示。
   - 更多面板/Export/Ask/Ads/ASR 子面板：导出 SRT/VTT/TXT/JSON、复制、分享/保存（按现有平台能力，Android 走宿主/剪贴板）、转写音频/导入字幕入口；空稿/失败真实提示。
   - 精听/学习工具：复读、盲听遮稿、逐句循环/四步面板等，旧版有且现有能力支持的要实现；不支持的按钮不要伪造成功。
2. `AndroidStudyPage.tsx`：学习/精听/生词/摘录/笔记入口（按旧 Android 以及现有 `src/study` 能力）；真实数据、空态、点击回到转写对应句/播放。
3. 为转写页拆子组件放本目录（如 `TranscriptRow.tsx`、`TranscriptMoreSheet.tsx`、`WordSheet.tsx` 等），保持移动端单列/底部留白；不要自己渲染底栏/迷你播放器。
4. 复用现有 `src/transcript`/`src/study`/`src/ai` 导出；缺字段在本目录适配并汇报，不改共享文件。

## 完成标准与提交
- 2 个占位全部替换为真实实现，导出函数名不变。
- 不运行打包/安装器/完整验收；可做一次轻量 `nsh check`（`$env:RUSTC_WRAPPER=''`）。
- 独立 commit，前缀 `[android/transcript]`；不 push、不 merge。
- 最终汇报：commit、修改文件、已覆盖交互、未覆盖项/接口缺口、是否运行检查。
