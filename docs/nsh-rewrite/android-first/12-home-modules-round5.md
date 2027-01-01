# 工作流 1：android5-home-modules（首页模块自定义）

## 路径
- worktree：`D:\gpui-worktrees\android5-home-modules`
- 分支：`nsh/android5-home-modules`
- 只改：`nsh/src/android/home/**`（优先 `AndroidHomePage.tsx`，新增 `modules.ts`、`HomeModulesSheet.tsx` 等；不要改其他目录、`store.ts`、`routes.tsx`）
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN5.md`、`docs/nsh-rewrite/android-first/REPORT4.md`

## 旧基准（只读）
- `android/app/src/main/java/com/myt/cover/data/HomeModule.kt`（`HomeModule` 枚举、分类、默认开启、样式变体、`HomeLayoutRules` 解析/归一化/移动/显隐/样式）
- `android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveHomeModules.kt`（顶栏「自定义首页」入口、布局列表/添加组件画廊、分类胶囊、变体卡）
- 新参考：`nsh/src/android/home/AndroidHomePage.tsx`、`home/adapters.ts`、`home/components.tsx`

## 要求
1. 先对照当前 `AndroidHomePage.tsx` 实际已渲染的首页区块，建立一份 `HomeModule` 映射；**只为已能真实渲染数据的模块提供开关/排序/变体，不要添加点了没内容或假数据的模块**。
2. 在 `home/modules.ts` 实现可单测的纯规则：模块列表、默认顺序/默认隐藏、顺序归一化、显隐切换、移动、样式变体选择、持久化编解码（使用 `Storage` 或 `prefs` 同现有写法；不要破坏旧数据）。
3. 顶栏按旧版增加「自定义首页」入口（`testID` 例如 `android-home-modules-entry`，与现有顶部按钮并排放置），打开 Android 移动端浮层：
   - 「调整布局」：显示当前开启模块，可真实排序、移除（返回添加入口）；首页固定主卡不可移除或按规则保留；
   - 「添加组件」：分类/样式变体选择（有变体的模块：继续收听、接下来播放、更新日历、收听小结等，至少实现已有页面数据支持的变体真实渲染；无法支持的变体不要列出）；
   - 所有操作立即写入偏好并驱动 `AndroidHomePage` 同步重排/换样式；
   - 排序交互要真实可用：优先复用现有拖拽/重排能力或提供明确的移动按钮并带按压反馈；不要放无响应的拖动把手。
4. 现有 `AndroidHomePage` 的既有入口、搜索、空态、导航与 `data-testid` 不得破坏（除模块化后位置由配置决定）。
5. 新增 `nsh/src/android/tests/home-modules.test.ts` 覆盖规则（顺序/隐藏/变体/持久化），可运行定向测试与一次 `nsh check`。

## 约束
- 不 push、不 merge、不调用子 agent、不改主仓/旧 android、不构建安装包、不跑完整 nsh test。
- commit 前缀 `[android5/home]`；最终汇报 commit、修改文件、实现模块/变体列表、未实现旧模块与原因、检查与测试结果。
