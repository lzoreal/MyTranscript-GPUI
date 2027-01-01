# 工作流 4：android4-tests（Android 自动化测试补齐）

## 工作目录
- worktree：`D:\gpui-worktrees\android4-tests`
- 分支：`nsh/android4-tests`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN4.md`、`docs/nsh-rewrite/android-first/REPORT.md`
- 可改范围：**仅新增**测试文件到 `nsh/src/android/tests/**`（如需测试辅助工具也放此目录）。不要改任何实现文件、`App.tsx`、`store.ts`、旧 android 工程。

## 目标
第三轮只有 `src/android/shell/navigation.test.ts` 一组 Android 专属单测；页面与路由缺少自动化覆盖。请新增可在现有 headless runner 下运行的测试，覆盖纯逻辑与可渲染部分，不要求启动 Android 设备。
1. 先读 `nsh/src/android` 下各目录导出、`shell/routes.tsx`、`shell/navigation.ts`，以及现有 `nsh/src/**/*.test.ts(x)` 写法。
2. 新增测试（尽量覆盖真实逻辑，不写脆弱的纯源码断言）：
   - Android 路由穷尽性：`ScreenId`/`RouteKey` 到路由渲染的覆盖、未知路由编译保护、tab 映射；
   - 各页面导出的纯函数/状态适配器（home adapters、library state、transcript state/playback/transfer、settings stats、player helpers 等）关键分支；
   - 页面安全渲染冒烟：能 headless 渲染的页面在空数据/基础 store 状态下不抛错、不出现“页面迁移中”占位、不出现假成功文案；
   - 关键降级/权限/空态/错误态逻辑（例如无 QuickJS、无 ASR、无媒体 provider）；
   - 如平台 `currentOs()` 在测试环境不可模拟，不要伪造；直接测纯函数/组件导出即可。
3. 发现真实实现缺陷（非测试写法问题）不要越界修改，记录到汇报，并按严重度列位置。
4. 可以运行 `nsh test src/android/tests/xxx.test.ts` 的定向命令（不要跑完整 `nsh test`）；如测试无法编译，请调整测试本身直到通过或明确原因。

## 约束与提交
- 不 push、不 merge、不调用子 agent、不构建安装包。
- 独立 commit 前缀 `[android4/tests]`；最终汇报：commit、新增测试文件、覆盖范围与数量、发现的真实实现缺陷、运行结果。
