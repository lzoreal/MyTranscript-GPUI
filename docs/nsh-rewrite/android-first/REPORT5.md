# 第五轮 Android-first 集成报告（2026-01-01）

第五轮在 `241b20d1` 基础上，通过桌面端 5 个独立对话/分支并行补齐旧 Android 中尚有明显缺口的能力；各流只改各自 worktree，合并到 `nsh/integration5` 后统一验收。**本轮仍未运行 `nsh package`，未构建 APK / Windows / Web 安装包。**

## 提交表

| 工作流 | 分支 | worktree | 提交 | 内容 |
|---|---|---|---|---|
| home-modules | `nsh/android5-home-modules` | `D:\gpui-worktrees\android5-home-modules` | `ea229284` | 首页模块自定义：`home/modules.ts` 规则/持久化、`HomeModulesSheet.tsx` 布局与变体选择浮层、`AndroidHomePage.tsx` 按配置真实重排与样式变体渲染；新增 `home-modules.test.ts` |
| lyric-tuning | `nsh/android5-lyric-tuning` | `D:\gpui-worktrees\android5-lyric-tuning` | `d9028cf8` | Android 播放器歌词排版微调：`player/lyric/**` 覆盖主题样式的合并/归一化/持久化、歌词浮层与真实渲染；新增 `lyric-tuning.test.ts` |
| ai-pages | `nsh/android5-ai-pages` | `D:\gpui-worktrees\android5-ai-pages` | `5769f4de` | Android 原生 AI / AI 设置 / 智能规则 / 关于页面，替换 `routes.tsx` 中四个共享桌面页面；关于页保留真实更新面板并移除桌面专属入口；新增 `android5-ai-about.test.tsx` |
| settings-system | `nsh/android5-settings-system` | `D:\gpui-worktrees\android5-settings-system` | `3e964907` | 设置页新增「系统与通知」：真实通知权限状态/申请、宿主/媒体服务/HyperOS 焦点协议/歌词能力/生命周期展示与手动刷新；新增 `settings-system.test.tsx` |
| dock | `nsh/android5-dock` | `D:\gpui-worktrees\android5-dock` | `975dce1f` | 底栏自定义：`shell/dockConfig.ts` 规则与持久化、`DockConfigSheet.tsx` 配置浮层（排序/显隐/搜索圆钮/恢复默认）、`AndroidDock.tsx` 按配置渲染、「我的」页入口；新增 `dockConfig.test.ts`、`android5-dock.test.tsx` |
| integration | `nsh/integration5` | `D:\gpui-worktrees\integration5` | `20e7a741` + 本报告提交 | 合并 5 条分支，无冲突 |

## 合并后统一验收
- `nsh check`：通过（myt-core 检查/构建通过，无类型错误）。日志：`D:\gpui-target-android5-check.log`
- `nsh test`：**326 tests: 325 passed, 0 failed, 1 skipped (58.3s)**。日志：`D:\gpui-target-android5-test.log`；跳过项仍为既有的 `media_asr::tests::live_transcribe_file`。
- 本轮按用户要求未运行 `nsh package`，未构建任何安装包，未做真机/模拟器 UI 对照。

## 已知边界
- 视频画面解码/渲染仍依赖后续运行时或宿主桥；当前视频页保持真实封面/抽帧预览、音频与字幕降级。
- 底栏配置在现有 4 个页签（首页/电台/资料库/我的）上实现，未修改共享 `TabId`；旧 Android 的「发现/音乐」作为底栏页签的完整迁移仍需单独路由/状态改造。
- AI/规则/关于已改为 Android 移动端页面；真机上的密钥/配置持久化与更新下载安装动作仍需真机验收。
- 首页模块只开放当前能真实渲染数据的模块与变体；旧版全部 18 个模块中尚未落地的数据型/回顾型模块未做假入口。
- 其余真机/APK 打包、媒体/ASR 边界见 `REPORT.md`、`REPORT4.md` 与 `docs/NSH_MIGRATION.md` 第 8 节。
