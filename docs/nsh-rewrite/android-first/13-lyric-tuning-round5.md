# 工作流 2：android5-lyric-tuning（Android 歌词排版微调）

## 路径
- worktree：`D:\gpui-worktrees\android5-lyric-tuning`
- 分支：`nsh/android5-lyric-tuning`
- 只改：`nsh/src/android/player/AndroidPlayerPage.tsx` 与新增 `nsh/src/android/player/lyric/**`（不要改其他页面、`store.ts`、主题编辑器、设置页）
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN5.md`、`docs/nsh-rewrite/android-first/REPORT4.md`

## 旧基准（只读）
- `android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveLyricTuningSheet.kt`（歌词排版微调入口/摘要/浮层、布局/对齐/行距/字号等、恢复默认、持久化）
- `android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveAppleStyle.kt`、`ExpressiveApplePlayer.kt`、`ExpressivePlayerSheets.kt` 中歌词样式消费部分
- 新参考：`nsh/src/android/player/AndroidPlayerPage.tsx`（`LyricsPanel`/`LyricsLineView` 等）、`nsh/src/theme/types.ts` 的 `LyricStyle`、`src/store.ts` 的 `resolvedTheme`/`lyricStyleSlot`

## 要求
1. 对照旧实现与当前 `LyricStyle` schema，定义**用户级歌词排版覆盖**（至少：布局 layout、对齐 align、行距/段间距、字号缩放、高亮方式/效果中 schema 实际支持的项；仅提供当前播放器能真实渲染的控件，不要做无效果开关）。
2. 在 `player/lyric/` 新增纯规则与持久化模块：
   - `effectiveLyricTuning(base, override)` 合并主题歌词样式与用户覆盖；默认/非法值归一化；摘要文案；重置；
   - 使用现有 `Storage`/偏好模式持久化，旧数据/未知值降级不崩；不破坏主题切换与亮暗切换。
3. `AndroidPlayerPage` 的歌词实际使用合并后的排版样式：
   - 歌词行间距/字号/高亮/布局/对齐等真实反映到 `LyricsPanel`/`LyricsLineView` 渲染；
   - 在播放器歌词区域或现有更多浮层/独立浮层提供「歌词排版」入口（`testID` 例如 `android-lyric-tuning-entry`），打开 Android 移动端 sheet：摘要、控件、恢复默认、关闭；可操作且改变立即生效；
   - 空态（无歌词/直播/文字稿回退）不显示无效入口。
4. 保留现有播放器所有既有入口、切歌、倍速、睡眠定时、歌词点击、文字稿切换、`data-testid` 行为；新增测试 `nsh/src/android/tests/lyric-tuning.test.ts` 覆盖合并/归一化/重置/持久化编码；可运行定向测试与一次 `nsh check`。

## 约束
- 不 push、不 merge、不调用子 agent、不改主仓/旧 android、不构建安装包、不跑完整 nsh test。
- commit 前缀 `[android5/lyric]`；最终汇报 commit、修改文件、可用控件与真实渲染点、未覆盖的旧能力、检查与测试结果。
