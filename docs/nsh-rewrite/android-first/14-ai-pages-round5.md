# 工作流 3：android5-ai-pages（AI/规则/关于 Android 原生页面）

## 路径
- worktree：`D:\gpui-worktrees\android5-ai-pages`
- 分支：`nsh/android5-ai-pages`
- 只改：新增 `nsh/src/android/ai/**`（或 `settings/AndroidAi*`、`AndroidRulesPage.tsx`、`AndroidAboutPage.tsx`）+ `nsh/src/android/shell/routes.tsx` 仅 `ai`/`ai-settings`/`rules`/`about` 四个 case 的 import 与 renderer
- 不要改其他 Android 页面、`store.ts`、共享 `src/pages/**`、运行时、主仓/旧 android
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN5.md`、`docs/nsh-rewrite/android-first/REPORT4.md`
- 参考：共享 `nsh/src/pages/Ai.tsx`、`AiSettings.tsx`、`Rules.tsx`、`About.tsx` 及对应领域状态/逻辑；旧 Android `android/app/.../feature/ai/AIController.kt`、`theme/expressive/ExpressiveSettings.kt` 中关于/更新/开源许可部分

## 要求
1. 实现四个 Android 原生移动端页面并接到 `routes.tsx` 原有四个路由，不再直接渲染共享桌面页面：
   - `ai`：概览/思维导图/问答/资料库等共享 AI 能力的 Android 布局；保留全部真实领域调用（`src/ai/**`、`src/transcript/**` 等），未配置模型时如实显示未配置与去配置入口；不伪造 AI 结果或资料库命中。
   - `ai-settings`：模型服务商/模型/API Key/Base URL、翻译引擎/语言、本地 ASR/转写等真实可用配置；读写现有 `ai/state` 与共享 store；敏感值不额外日志输出。
   - `rules`：智能规则列表、启用/停用、新增/删除（以共享 `rules_state` 实际支持为准），不可用的操作不要做。
   - `about`：Android 移动端版本信息、开源许可/项目信息，以及真实应用更新面板（复用 `desktopUpdate`/`nsh/updater` 能力与错误降级；不显示桌面快捷键/悬浮字幕等桌面专属入口）；关于页打开更新/下载需有真实状态反馈，不能假成功。
2. 统一使用 Android 现有 UI 组件/主题 token（`../../ui`、`../settings/parts`、`../transcript/AndroidUi` 等可取用，但不要修改它们的文件；如需要辅助组件放自己的新目录）。保持冷淡极简、亮暗跟随、滚动底部安全区。
3. 保持与 Android 现有 `ScreenHeader`/`goBack`/返回语义一致；保留共享页面已有能力的 `testID` 语义或提供 `android-*` 新 ID 并在测试覆盖。
4. 新增 `nsh/src/android/tests/android5-ai-about.test.tsx` 做页面渲染/空态/降级/路由冒烟（尽量复用 `nsh/test` 写法）；可做定向测试与一次 `nsh check`。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test。
- commit 前缀 `[android5/ai]`；最终汇报 commit、修改/新增文件、四页能力与未实现边界、测试与检查结果。
