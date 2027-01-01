# 第七轮补充并行工作流：底栏四页签全量对齐 + 电台在播/歌词（2026-01-01）

第六轮 5 条工作流（host-media、home-data、backup、downloads-net、search-music）已启动并在独立 worktree 中运行。为继续利用并行对话补齐旧 Android 仍有明确差距、且与第六轮文件范围不重叠的能力，本轮追加 2 条工作流；同样只在合并后统一验收，不构建安装包。

## 工作流（2 条）

| # | 分支 | worktree | 负责范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/android7-dock-tabs` | `D:\gpui-worktrees\android7-dock-tabs` | `nsh/src/store.ts`（仅导航 TabId/ScreenId 必要修改）、`nsh/src/android/shell/**`、`nsh/src/android/shell/routes.tsx`、相关既有 shell/navigation/content/navigation 测试、新增测试 | 对照旧 `DockLayoutRules.kt`/`ExpressiveDockConfig.kt` 将底栏从当前 home/radio/library/me 改为旧版四页签 播客/电台/发现/音乐，支持顺序/显隐/搜索钮持久化，发现跟随发现模块开关、音乐跟随插件音源可用性；资料库/我的保留为可通过顶栏进入的非底栏页面，并迁移旧底栏配置 |
| 2 | `nsh/android7-radio-nowplaying` | `D:\gpui-worktrees\android7-radio-nowplaying` | `nsh/src/android/player/AndroidRadioPage.tsx`、新增 `player/radio/**`、新增测试 | 对照旧 `data/RadioNowPlaying.kt`/`data/RadioLyrics.kt` 与旧电台页，实现真实电台在播元数据（SomaFM/Radio Paradise/SR/自定义 `now_playing_config`）与基于真实曲目信息查询歌词（LRCLIB，不接 COOL 回听），在 Android 电台页展示加载/空/错误/歌词状态并随播放轮询 |

## 共同规则
- 继承 `docs/nsh-rewrite/PLAN6.md` 与 Android-first 约束：旧 Android 为唯一基准，Windows 不追视觉；不 push、不 merge、不改主工作区、不改旧 `android/`、禁止子 agent/create_agent。
- 只改各自范围；不构建 APK/Windows/Web 安装包、不运行 `nsh package`、不跑完整 `nsh test`；各流一次轻量 `nsh check` + 少量定向测试。
- 独立 commit，前缀 `[android7/<stream>]`；测试放各自新增或明确的既有相关文件。
- 合并到 `nsh/integration6`/最终集成分支后统一做 `nsh check` + 一次 `nsh test`。
