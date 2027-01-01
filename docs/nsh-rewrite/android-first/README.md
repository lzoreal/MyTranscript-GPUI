# Android-first 迁移规则（第三轮）

## 唯一基准
- **UI / 功能验收基准**：旧 Android Expressive 实现（`android/app/src/main/java/com/myt/cover/theme/expressive/Expressive*.kt` 与 `ui/*.kt` 中的实际页面行为）。
- **Android 优先**：Android 端逐页、逐项对齐旧版 UI 与功能；Windows 不要求视觉/交互对齐，只保留核心功能可用；Web/iOS/桌面高级特性本轮冻结。
- **不要用共享网页布局冒充 Android**：Android 页面必须走 `src/android/**` 下的 Android 专用实现，由 `AndroidShell` 在 `currentOs() === "android"` 时接管。

## 并行协作契约
- 每个工作流有自己的 worktree 与分支，只能修改自己名下的目录；**禁止改动 `D:\gpui-probe` 主工作区、禁止 push、禁止 merge、禁止修改旧 `android/` 参考工程**。
- 页面占位文件已经建好，路径与导出函数名固定：
  - `nsh/src/android/home/AndroidHomePage.tsx` 等 6 个
  - `nsh/src/android/player/AndroidPlayerPage.tsx` 等 5 个
  - `nsh/src/android/transcript/AndroidTranscriptPage.tsx`、`AndroidStudyPage.tsx`
  - `nsh/src/android/library/AndroidLibraryPage.tsx` 等 9 个
  - `nsh/src/android/settings/AndroidMePage.tsx` 等 8 个
- 除 `android-shell` 外，不要修改 `nsh/App.tsx`、`nsh/src/store.ts`、`nsh/src/ui.tsx`、`nsh/src/theme/**`；需要辅助组件/适配器时放在自己的目录内。
- `android-shell` 独占 `nsh/App.tsx` 与 `nsh/src/android/AndroidShell.tsx`，并负责把全部占位页面按 `ScreenId` 接到 Android 壳里。
- `android-runtime` 独占 `nsh/android-host/**`、`nsh/src/platform/**`、`nsh/src/plugins/**`（运行时部分）、`nsh/src/media/**`、`nsh/ext/myt-core/**`；不要改 TSX 页面。
- **验收只在最终合并后做**：各流不要运行 `nsh package`、不要编译 APK/安装器/Web 包、不要跑真机截图验收、不要跑完整 `nsh test`。允许在提交前做一次轻量 `nsh check`（如资源允许；`$env:RUSTC_WRAPPER=''`，独立 `CARGO_TARGET_DIR=D:\gpui-target-android-<stream>`），也可以只做静态自检并如实汇报。
- 每流独立 commit，消息前缀 `[android/<stream>] ...`；不 push、不 merge。
- 禁止子 agent / `create_agent`；所有实现直接读写文件完成。

## 设计与功能约束
- 复用共享领域逻辑（`src/store`、`src/content`、`src/theme`、`src/plugins`、`src/transcript`、`src/study`、`src/ai`、`src/media` 等）；不要写假数据或空按钮，每个入口要能导航或执行真实动作。
- 导航用 `openScreen` / `navigateTab` / `goBack`（`ScreenId` 已扩展 Android 路由）；当前页面组件不要求知道壳的存在。
- 视觉：冷淡极简，去装饰性细线/分隔线/密集波形；用留白、字号字重、轻微色差建立层级；动效克制；亮暗主题跟随 `resolvedTheme()`；文案只保留状态/功能/错误确认。
- 永不建设插件市场；不接 COOL 回听接口；音源管理并入插件管理，不新增独立外部音源导入或内置音源。
- 不改调试包版本号/versionCode；不做与 Android parity 无关的 Windows UI 重构。

## 合并后验收（主流程统一做）
1. 合并 7 条分支到集成分支，解决冲突。
2. `nsh check` + 一次 `nsh test`（仅合并后跑一次）。
3. 检查 Android 路由 `currentOs()==="android"` 时没有占位页面残留；抽查关键页面与旧 Android 对照。
4. 仅当需要给用户真机/安装包时再构建一次 Android APK；不在每流或本轮重复构建 Windows/Web/安装器。
