# 第六轮 Android-first 集成报告（2027-01-01）

第六轮在 `a19a8797` 基础上，通过桌面端 7 个独立对话/分支并行补齐旧 Android 的宿主播放桥、首页数据模块、本地备份、Wi-Fi-only 下载、音乐全局搜索、四页签底栏与电台在播/歌词；各流只改各自 worktree，合并到 `nsh/integration6` 后统一验收。**本轮仍未运行 `nsh package`，未构建 APK / Windows / Web 安装包。**

## 提交表

| 工作流 | 分支 | worktree | 提交 | 内容 |
|---|---|---|---|---|
| host-media | `nsh/android6-host-media` | `D:\gpui-worktrees\android6-host-media` | `586581a4` | Android 宿主桥接 store 播放状态/当前曲目/进度/歌词/传输控制/音频焦点；修改 `nsh/App.tsx`，新增 `src/platform/androidHostPlayback.ts` 与测试 |
| home-data | `nsh/android6-home-data` | `D:\gpui-worktrees\android6-home-data` | `b4281ede` | 首页补齐 Heatmap、Milestone、Categories、Achievements、YearMonths、RandomPick 六个真实数据/回顾模块与模块面板接入 |
| backup | `nsh/android6-backup` | `D:\gpui-worktrees\android6-backup` | `29592636` | 设置页本地备份导出与严格合并恢复；新增 `settings/backup.ts`、`backupActions.ts`、`backupRuntime.ts` 与页面/单元测试；未迁 WebDAV |
| downloads-net | `nsh/android6-downloads-net` | `D:\gpui-worktrees\android6-downloads-net` | `34c3dff1` | 宿主真实网络类型查询与 Wi-Fi-only 下载修复；新增 `HostNetwork.kt`、`HostNetworkRules.kt` 与 Kotlin 单测，重建 AAR，TS 侧接入网络状态与下载页提示 |
| search-music | `nsh/android6-search-music` | `D:\gpui-worktrees\android6-search-music` | `e4105703` | 音乐插件可用时把音乐搜索接入 Android 全局搜索；新增 `home/searchMusic.ts` 与测试 |
| dock-tabs | `nsh/android7-dock-tabs` | `D:\gpui-worktrees\android7-dock-tabs` | `e6b5931e` | 底栏对齐旧版四页签 home/radio/discover/music；`library`/`me` 改为顶栏可进入页面；新增底栏可用性回退与 v1→v2 配置迁移 |
| radio-nowplaying | `nsh/android7-radio-nowplaying` | `D:\gpui-worktrees\android7-radio-nowplaying` | `093ed554` | Android 电台页接入真实在播元数据（SomaFM/Radio Paradise/SR/自定义 `now_playing_config`）与 LRCLIB 歌词；不接 COOL 回听 |
| integration | `nsh/integration6` | `D:\gpui-worktrees\integration6` | 合并 `28f38bca` + 集成修复提交 | 7 条分支均无冲突合并；修复底栏改造后旧测试仍点击 `android-dock-me` 的集成回归 |

## 合并后统一验收
- 构建环境：D 盘空间耗尽（os error 112），改在 C 盘 detached worktree `C:\Users\游梦\gpui-integration6`（同 `28f38bca`）运行，`CARGO_TARGET_DIR=C:\Users\游梦\gpui-target-android6`、`RUSTC_WRAPPER=''`。
- `nsh check`：通过（myt-core 检查/构建通过，无类型错误）。日志：`gpui-integration6-check.log`
- 首次 `nsh test`：**407 tests: 402 passed, 4 failed, 1 skipped**，4 个失败全部为 `android-dock-me` 已随四页签底栏移除导致的旧测试引用（`android6-backup-page.test.tsx` 3 项、`downloads-network.test.tsx` 1 项）。
- 集成修复：两处测试改为点击顶栏「我的」入口 `android-topbar-me`。
- 修复后 `nsh test`：**407 tests: 406 passed, 0 failed, 1 skipped (27.7s)**。跳过项仍为既有的 `media_asr::tests::live_transcribe_file`。日志：`gpui-integration6-test.log`
- 本轮按用户要求未运行 `nsh package`，未构建任何安装包，未做真机/模拟器逐页 UI 对照。

## 已知边界
- 本地备份仅覆盖本机导出/导入，WebDAV 远端同步未迁移。
- 电台在播仅保留 LRCLIB、EPG、在播元数据与电台目录，明确不接 COOL `/api/replay` 回听接口。
- 视频画面解码/渲染、AI/规则/关于真机密钥持久化与更新下载安装仍未真机验收。
- 四页签底栏已对齐旧版，但 `library`/`me` 以顶栏入口进入；真机上的手势、安全区与逐页像素对齐仍需验收。
- 打包（APK / Windows / Web）与合并后的安装包验收仍待用户明确要求后执行。
