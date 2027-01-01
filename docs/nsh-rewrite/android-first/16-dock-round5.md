# 工作流 5：android5-dock（底栏自定义）

## 路径
- worktree：`D:\gpui-worktrees\android5-dock`
- 分支：`nsh/android5-dock`
- 可改：`nsh/src/android/shell/**`、`nsh/src/android/settings/AndroidMePage.tsx`（只添加进入配置的入口）、`nsh/src/android/shell/navigation.test.ts`、`nsh/src/android/tests/android-shell.test.tsx`（与底栏默认值相关需同步更新的断言）
- 不要改其他页面、`store.ts`、`routes.tsx`、运行时、`AndroidSettingsPage.tsx`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN5.md`、`docs/nsh-rewrite/android-first/REPORT4.md`
- 旧基准（只读）：`android/app/src/main/java/com/myt/cover/data/DockLayoutRules.kt`、`theme/expressive/ExpressiveDockConfig.kt`、`ExpressiveDockMenu.kt`；新参考：`nsh/src/android/shell/AndroidDock.tsx`、`AndroidShell.tsx`、`navigation.ts`、`AndroidMePage.tsx`

## 要求
1. 当前 `DOCK_TABS` 是 `home/radio/library/me` 四个页签 + 搜索圆钮/音乐圆钮；本轮不修改 `store.ts` 的 `TabId` 类型，按当前实际页签实现与旧规则同构的配置能力：
   - 纯规则模块 `shell/dockConfig.ts`：默认顺序、固定项（`home` 不可隐藏）、解析/归一化/编码、排序移动、显隐切换、搜索圆钮开关、与音乐插件可用性联动（音乐圆钮仍仅在 `mediaHomeAvailable` 时出现；不要让用户配置一个不可用入口）。
   - 持久化到 `Storage`/现有偏好模式，未知键/重复/脏数据自动归一化；旧用户无配置时保持默认顺序与可见性。
2. `AndroidDock`/`AndroidShell` 按配置渲染实际顺序与显隐、搜索圆钮开关、选中透镜位置、无障碍 selected/label 正确；隐藏当前激活页签时不要出现无选中/异常布局（定义并实现合理回退，例如回首页或保持当前内容但 dock 状态正确，写清决策）。
3. 配置 UI 为真实可操作的 Android 移动端浮层（`DockConfigSheet`，放 `shell/`）：
   - 从「我的」页新增「底栏自定义」入口（`testID="android-me-dock-config"`）打开；浮层内显示可排序/显隐的页签（`home` 固定不可隐藏并说明/禁用开关）、搜索圆钮开关、恢复默认；
   - 排序真实可用：优先复用当前 nsh Android 可用的重排交互或明确的上下移动按钮 + 按压反馈，不要假拖动把手；
   - 改动即时生效并持久化，关闭/返回后状态保留。
4. 更新受默认顺序/结构影响的 `navigation.test.ts` 与 `android-shell.test.tsx`，新增底栏配置规则/交互测试（放 `shell/` 或 `tests/android5-dock.test.tsx` 新文件）；保持其他既有 `testID` 与导航语义（首页/电台/资料库/我的、搜索圆钮、音乐圆钮无插件时不出现）。可做定向测试与一次 `nsh check`。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test。
- commit 前缀 `[android5/dock]`；最终汇报 commit、修改文件、规则/排序交互设计、激活页签被隐藏的回退决策、测试与检查结果。
