# 第八轮集成报告：移动/桌面壳拆分 + 剩余缺口并行收口（2027-01-01）

本轮基于 `f931cc24` 开 4 条并行工作流，先各流独立 commit，之后统一合入 `main` 并在合并后做一次 `nsh check` + 一次完整 `nsh test`；未构建 APK / Windows / Web 安装包。`PLAN8.md` 记录本轮范围与边界。

## 合并内容

| 工作流 | 分支 | 提交 | 主要内容 |
|---|---|---|---|
| 1. 壳层拆分 | `nsh/r8-shell-split` | `43bebcc2` | `UiShell` + `uiShellFor/currentUiShell`：Android/iOS 与手机 UA/idiom 的 Web 走移动壳（复用 `AndroidShell`），Windows/macOS/Linux 走桌面壳；Web 支持 `?shell=mobile|desktop`；桌面/Web 下对 `BackHandler` 与 Android 宿主能力做安全降级；新增 `Shell.test.tsx` 与 adaptation 矩阵测试，清理探针文件。 |
| 2. WebDAV 备份同步 | `nsh/r8-backup-webdav` | `053bd1d9` | 迁移旧 Android WebDAV 规则（仅 https、禁内嵌凭据/query/fragment、固定 `mytranscript-sync.json`、Basic auth 仅内存、同源最多 3 跳重定向、2 MB 上限、401/403/404 区分）；设置页备份区新增配置/上传/下载/清凭据，凭据不写入导出备份或存储；下载合并恢复；`library.records` 播放进度纳入快照并取较大值合并；补 `r8-backup-webdav*.test.*`。 |
| 3. 系统悬浮字幕 | `nsh/r8-android-overlay` | `bca7ba9b` | 补齐旧 Android 的 `TYPE_APPLICATION_OVERLAY` 悬浮字幕前台服务（独立 `FloatingSubtitleBus/Service/Rules`、`HostFloatingOverlay`、Manifest `SYSTEM_ALERT_WINDOW`/`FOREGROUND_SERVICE_SPECIAL_USE`、通知/拖动/权限/回收处理）；重建 `nsh-android-host.aar`；TS 侧桥降级、公开设置开关/权限状态/授权入口、播放器当前句与下一句推送；补 Kotlin JVM 测试与 `android8-floating-subtitle.test.tsx`。 |
| 4. Android 页面巡检 | `nsh/r8-android-pages` | `b82ed818` | 按旧 Android Expressive 页面修复 9 类真实差异：笔记中心合并转写书签/本地笔记并支持编辑删除与正确计数；单集页书签统一到 transcript 存储；电台历史清空确认与状态复位；非当前单集续播「从头播放」；节目空态刷新与取消订阅确认复位；首页收藏合并单集+电台；全部节目播客分页与电台分类隔离；智能规则接入真实收藏/下载/进度上下文；学习页死入口移除与练习状态复位。详见 `round8-pages.md`。 |

## 合并后验收与集成修复

- `nsh check`：通过（myt-core 检查通过，无类型错误）。
- `nsh test`：**446 tests: 445 passed, 0 failed, 1 skipped**（跳过既有 `media_asr::tests::live_transcribe_file`）。
- 合并后发现并修复的集成问题：
  1. **自定义组件保留字 prop 缺陷**：`EpisodePanels` / `EpisodeNoteSection` / `EpisodeRow` 把 `EpisodeRef` 通过 `ref` prop 传入，nsh 将 `ref` 当作节点引用，进入单集/节目页时取值崩溃。已统一改名为 `episode`，并修复节目页单集行同样问题。
  2. 备份纯函数测试中「URL 尾部换行拒绝」与旧 Android `.trim()` 规则冲突：改为校验内部换行拒绝，并显式断言首尾空白按旧规则裁剪。
  3. `round8-pages` 测试仍按旧四页签底栏点击 `android-dock-library`（第七轮已改为顶栏入口）：测试改用 `myt://library` 深层链接进入资料库，不改产品导航。
  4. 笔记测试对受控输入框一次发送多字符，headless 测试驱动只保留首字符；改为按字符逐次输入（与既有搜索输入测试一致），不改产品行为。

## 本轮未做 / 后续边界

- 按要求未运行 `nsh package`，未构建 APK、Windows、macOS、Linux、Web 安装包；跨端安装包与真机/真浏览器验收留待后续合并后的发布阶段。
- Web 壳层目前有 headless 测试覆盖，尚未在真实浏览器对手机/桌面 UA、`?shell=` 覆盖与布局做验收。
- 悬浮字幕窗的 OEM 授权页、`TYPE_APPLICATION_OVERLAY` 实际层级/拖动、Android 14/15 `specialUse` 前台服务限制仍需真机验收（清单见 `24-floating-subtitle-round8.md`）。
- WebDAV 密码仅保存在本次运行内存（nsh 暂无 Keystore/Keychain 抽象）；无后台自动同步；主题/插件配置/本地下发文件仍未纳入备份。
- `round8-pages.md` 记录的跨范围缺口（应用启动层统一初始化本地态、单集笔记与转写笔记存储彻底合并、AI 助手页跨集结果残留、转写空态导入入口、下载/本地文件删除确认）留待后续页面专项。
