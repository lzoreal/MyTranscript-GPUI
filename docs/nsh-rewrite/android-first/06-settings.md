# 工作流 6：android-settings（我的/设置/插件/主题/其他）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-settings`
- 分支：`nsh/android3-settings`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`
- 可改范围：仅 `nsh/src/android/settings/**`（替换 8 个占位文件 + 本目录子组件/适配器）。不要改 `App.tsx`、`src/store.ts`、`src/ui.tsx`、其他目录。

## 目标
按旧 Android Expressive 版完成 Android「我的」、设置、插件管理、音源、主题编辑、分享、统计、年度回顾 8 页。**最新产品决策必须遵守：音源管理并入插件管理，不提供独立外部音源导入/内置音源，播放音源只由插件管理；永不建设插件市场。**

## 旧 Android 基准（只读参考）
- `theme/expressive/ExpressiveMe.kt`、`ExpressiveSettings.kt`、`ExpressivePrefs.kt`、`ExpressivePluginManagement.kt`、`ExpressiveAudioSources.kt`、`ExpressiveThemeEditor.kt`、`ExpressiveThemePalette.kt`、`ExpressiveRepoSection.kt`、`ExpressiveThemeStyle.kt`、`ExpressiveThemeRuntime.kt`、`ExpressiveShare.kt`、`ExpressiveStats.kt`、`ExpressiveYearEnd.kt`
- 经典参考：`ui/MeScreen.kt`、`SettingsScreen.kt`、`PlatformPluginsSection.kt`、`PluginCardsScreen.kt`、`ShareSheet.kt`、`StatsScreen.kt`
- 旧功能参考：`feature/settings/SettingsController.kt`、`PluginController.kt`、`AndroidPluginGateway.kt`、`BackupSyncController.kt`、`feature/library/ListenStatsController.kt`、`feature/yearend/YearEndRepository.kt`
- 新 nsh 参考：`src/pages/Me.tsx`、`Settings` 相关页面、`src/pages/Themes.tsx`、`src/pages/Appearance.tsx`、`src/pages/Plugins.tsx`、`src/pages/About.tsx`、`src/pages/ShareCard.tsx`、`src/pages/YearEnd.tsx`、`src/store.ts`、`src/theme/**`、`src/plugins/**`、`src/ui.tsx`。

## 必须实现（逐页）
1. `AndroidMePage.tsx`：我的页：头像/昵称或本地信息、会员/同步/插件入口（按现有能力）、收听统计摘要、功能入口列表（历史/收藏/下载/笔记/设置等）、版本信息；点击跳转对应 Android 路由。
2. `AndroidSettingsPage.tsx`：设置/偏好：外观（亮暗/跟随系统/主题/字体/字号/动效/减少动态）、播放与下载、AI/转写设置、数据/存储、关于；所有开关写真实 store/appearance 配置，不要假开关。
3. `AndroidPluginManagementPage.tsx`：插件管理：已安装插件状态/权限/签名/错误、启用/禁用/移除/导入（本地文件/zip/洛雪 js 按现有能力）、权限确认/移除确认、空态；QuickJS 不可用时如实显示原因（Android 运行时由另一流补齐，但页面不能崩）；**无插件市场入口**。
4. `AndroidAudioSourcesPage.tsx`：仅展示插件提供的音源/Provider 合约状态与跳转插件管理；不新增独立音源导入、不恢复内置音源、不出现外部音源商店。
5. `AndroidThemeEditorPage.tsx`：Android 主题/样式编辑：主题列表/选择、调色板、player/lyric style、背景/effects、主题仓库设置（默认 GitHub 仓库、拉取预览/应用）、导入导出（按现有能力）；保持 theme.json schema v2 与现有主题运行时；不绕过 store 写假主题。
6. `AndroidSharePage.tsx`：分享卡片/分享文本/保存（Android 走现有平台分享/剪贴板/宿主保存能力）、预览、空态。
7. `AndroidStatsPage.tsx`：收听统计：总时长/节目/单集/连续天数/热力图或列表摘要（按现有统计能力），空态。
8. `AndroidYearEndPage.tsx`：年度回顾：复用现有 year-end 数据/视图，移动端单列布局，空态/错误态真实。
9. 复用现有 store/theme/plugins 导出；缺字段在本目录适配并汇报，不改共享文件。

## 完成标准与提交
- 8 个占位全部替换为真实实现，导出函数名不变。
- 不运行打包/安装器/完整验收；可做一次轻量 `nsh check`（`$env:RUSTC_WRAPPER=''`）。
- 独立 commit，前缀 `[android/settings]`；不 push、不 merge。
- 最终汇报：commit、修改文件、每页覆盖功能、未覆盖项/缺口、是否运行检查。
