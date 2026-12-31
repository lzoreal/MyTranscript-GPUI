# nsh 迁移第二轮 QA 报告（工作流 5：稳定性、性能与 QA）

日期：2027-01-01
工作区：`D:\gpui-worktrees\qa`，分支 `nsh/stream-qa`，基线 `main` `7aeb18d1`
隔离 target：`CARGO_TARGET_DIR=D:\gpui-target-qa`

## 1. 基线问题

修复前执行 `nsh test`（首次构建 headless runner 后）：126 项通过 / 0 失败，但输出 109 条 nsh debug 告警（"a signal was written in an effect"）：

| 位置 | 次数 | 原因 |
| --- | --- | --- |
| `src/store.ts` `syncRuntimeTheme`（`setTheme` / `setColorScheme` / `setFontScale`） | 84 | `App.tsx` 的 `effect` 读主题/外观/辅助信号后调用 setter，setter 内部再写 nsh 自身信号，重入响应图 |
| `src/pages/MusicHome.tsx` `loadHome` 与 `effect` | 24 | `effect` 里 `providerSlot.set(provider)`，且同步调用 `loadHome`（它同步写 `loading/error/view/providerKey/title` 等信号） |
| `src/pages/AiSettings.tsx` 渲染函数 | 1 | 渲染期间 `if (draft() === null) draft.set(...)`，属于在响应式 run 中写信号 |

性能问题（高频播放 tick 下）：

1. `LyricsView` 每次 `playback()` 更新都读取 `current` 并重建整段歌词的所有行 JSX；即使当前行索引没变也重建。
2. `PlayerScreen` 自身读取 `playback().buffering` 与 `playback().status`，每个进度 tick 整页（封面/进度条/歌词/控制区）重建。
3. `MiniPlayer`、`ContinueCard`、`StationRow`、`Controls`、`LiveStatus`、`ErrorBlock` 读取整个 `playback()`/`status`，进度 tick（仅 `current` 变化）也会让它们全量重渲；`StationRow` 会让列表中所有电台行随 tick 重渲。
4. `TranscriptView` 与歌词同样逐 tick 重建全部转写行。

## 2. 修复内容与提交

每个独立改动单独提交（前缀 `[nsh/qa]`，未 push、未 merge）：

| 提交 | 改动文件 | 内容 |
| --- | --- | --- |
| `1a0fedf0` fix(theme): sync runtime theme from state mutators instead of an effect | `nsh/App.tsx`、`nsh/src/store.ts`、`nsh/App.test.tsx` | 移除 App 的 `effect(() => syncRuntimeTheme(...))`。保留 `syncRuntimeTheme` 纯函数，新增内部 `applyRuntimeTheme()` 读取当前 `resolvedTheme()/a11y()/appearance()`；在 `setActiveTheme`、`installThemeSpec`、`removeCustomTheme`、`setAppearance`、`updateA11y`、`resetAppearance`（事件入口）以及 `bootstrap` 开头（首帧默认外观）和异步恢复状态之后各调用一次。新增回归测试：切到深色+护眼后首页主色变化，重置后恢复原色 |
| `288720d0` fix(music-home): derive provider slot and schedule home load outside the effect run | `nsh/src/pages/MusicHome.tsx` | `providerSlot` 由 `signal(currentMediaProvider())` 改为 `computed(() => activeMediaProvider() ?? unavailableMediaProvider)`（不再在 effect 写）；effect 只读取 provider 并通过 `queueMicrotask` 调度 `loadHome(provider)`，cleanup 设置 `cancelled` 并递增 `requestSeq` 丢弃过期加载结果，使 `loadHome` 的同步状态写入发生在 effect run 之外 |
| `7a6d53bd` fix(ai-settings): avoid writing draft signal during render | `nsh/src/pages/AiSettings.tsx`、`nsh/AiFlow.test.tsx` | 删除渲染中的 `draft.set(...)`；草稿为 `null` 时渲染只读回退快照 `snapshotSettings(settings())`，用户编辑/重置时才写 `draft`。顺带修复启动慢于进页面时草稿锁死在默认值的问题。新增回归测试：预置 `mt.nsh.ai.config` 后打开 AI 设置页应回显已加载的 key/model/provider |
| `520be350` perf(player): derive active lyric index per line and isolate chrome from playback ticks | `nsh/src/pages/Player.tsx`、`nsh/src/store.ts`、`nsh/App.tsx`、`nsh/src/pages/Home.tsx`、`nsh/src/ui.tsx`、`nsh/App.test.tsx` | `LyricsView` 内用 `computed(() => activeLyricIndex(props.t.lyrics ?? [], playback().current))` 只派生当前行索引，拆出 `LyricRow` 叶子组件逐行订阅（滚动布局父级不再读 `playback`，索引不变时零行重建；焦点布局只渲染 3 行）。store 新增窄选择器 `playbackStatus/playbackActive/playbackBuffering/playbackError`，`PlayerScreen`、`Controls`、`LiveStatus`、`ErrorBlock`、`MiniPlayer`、`ContinueCard`、`StationRow` 改用它们，不再随进度 tick 重建。新增 workCounts 回归测试：同行 seek 的 `textMeasures` 增量为 0 且新增挂载项少于跨行 seek |
| `fe2bb63e` perf(transcript): derive the active cue index instead of rebuilding transcript rows per tick | `nsh/src/pages/Player.tsx` | `TranscriptView` 用 `computed` 只派生当前 cue 索引（阈值仍为 `current + 0.05`），拆出 `TranscriptRow` 叶子组件逐行订阅；父级不再读 `playback()`，tick 不再重建全部转写行/摘录按钮 |
| 本次文档提交 | `docs/nsh-rewrite/qa-report.md`、`docs/NSH_MIGRATION.md` | 本报告 + 性能/告警章节更新 |

### 自主设计取舍

- 主题同步：没有采用"在 effect 里 `queueMicrotask` 延迟写"或渲染期间直接写，而是完全事件化（写入只发生在 store 的状态变更入口与 `bootstrap` 异步恢复之后），从根上避免 effect 重入告警；代价是后续任何直接改 `activeThemeId/themeSpecs/appearance/a11y` 的新入口都必须调用 `applyRuntimeTheme()`（当前所有写入均在 `store.ts` 内，已全部覆盖）。
- `MusicHome` 的 `loadHome` 保留原实现，只在 effect 调度层延迟一个 microtask，不改 async provider 契约与页面状态机；取消保护防抖 `providerSlot`/卸载时的过期回填。
- `AiSettings` 用"可为空的草稿 + 只读回退快照"而不是 `linkedSignal`：保留"用户未编辑时跟随持久化配置更新、编辑后草稿独立"的旧语义，同时修复加载晚到显示默认值的旧问题。
- 歌词/转写行拆为叶子组件：行自定义订阅比"父组件整体重算"更细；代价是当前行变化时仍会遍历 N 个行叶子做一次布尔比较（N 为几十行，成本远低于重建样式与文本测量），且未引入虚拟滚动/key。
- `playbackActive` 合并 `loading` 与 `playing`（与原各处判断一致）；需要区分加载/暂停/错误的地方用 `playbackStatus`，因此不会改变 UI 状态文案。

## 3. 命令与结果

环境：Windows，PowerShell 7；`$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:USERPROFILE\.cargo\bin;$env:Path"`，`$env:CARGO_TARGET_DIR='D:\gpui-target-qa'`；nsh CLI 0.12.0。

| 命令 | 结果 |
| --- | --- |
| `nsh check` | 通过：`Checked myt-core`（约 0.4–7.6s）+ `No type errors in .`（每次修改后均执行，最终一次通过） |
| `nsh test`（修复后全量，共 5 次） | 5/5 次均为 `129 tests: 129 passed, 0 failed`，耗时 10.0s / 9.1s / 8.0s / 8.2s / 15.7s（不含 runner 首次编译；末次为当日 release 构建收尾后的复跑）；每次 grep `^warn` 均为 **0 条**；`ext\myt-core` Rust 单测 8 项全部通过 |
| `nsh check`（最终收尾） | 通过：`Checked myt-core (13.1s)` + `No type errors in .` |
| 定向测试 | `nsh test App.test.tsx` 11/11 通过；`Content.test.tsx` 9/9；`AiFlow.test.tsx` 6/6；每次同样 0 条 `^warn` |
| 基线对比 | 修复前 `nsh test` 126 通过 / 0 失败 / 109 条告警 / 4m35s（含首次 headless runner 编译约 2m44s + myt-core 编译） |
| `nsh package --target windows --icon assets/icon.svg --out dist\windows` | 通过：`Built App.tsx (487.9 KB js, 598.4 KB bytecode)`；`Built the release runner for Windows (11m 16s)`；`Packaged dist\windows\MyTranscript and dist\windows\MyTranscript.zip`（zip 14.76 MB，便携目录含 `MyTranscript.exe` 33.15 MB）；`Built the installer dist\windows\MyTranscript-setup.exe`（12.03 MB）。`nsh/dist` 已 gitignore，未提交任何 dist 产物 |
| Windows 短启动冒烟 | 通过：执行 `dist\windows\MyTranscript\MyTranscript.exe` 后轮询 25s 内进程存活（PID 28592）、`Responding=true`、`MainWindowHandle` 非零、主窗口标题 `MyTranscript`；随后 `CloseMainWindow()` 正常关闭（`after-close alive=False`）。原始记录：`{"pid":28592,"alive":true,"hasExited":false,"exitCode":null,"mainWindowTitle":"MyTranscript","responsive":true}`。仅短启动检查，未验证安装器安装后运行、托盘/媒体键/音频输出 |
| `adb devices -l` + APK 安装启动冒烟 | `adb` 位于 `D:\Android\Sdk\platform-tools\adb.exe`，执行 `adb devices -l` 输出 `List of devices attached` 为空（无真机/模拟器在线），**未执行** APK 安装与启动；未伪造任何日志。`D:\gpui-probe\nsh\dist\android\MyTranscript.apk` 未在本次 QA 中生成/安装 |

## 4. 回归测试补充

- `App.test.tsx`「appearance switches repaint the palette and reset restores it」：覆盖事件驱动的主题同步仍会让组件调色板随外观/护眼模式变化并可重置。
- `App.test.tsx`「lyric highlighting only re-renders rows when the active line index changes」：用 `app.workCounts()` 断言同行 seek `textMeasures` 增量为 0、跨行 seek 才产生文本重测与更多 mountItems；同时断言当前行高亮文本随点击切换。
- `AiFlow.test.tsx`「AI settings page shows persisted config loaded after bootstrap」：覆盖 AI 设置草稿不再在渲染期初始化、能回显 bootstrap 后加载的持久化配置。
- 既有 `Content.test.tsx` 的音乐宿主/搜索/队列用例作为 `MusicHome` 调度改造回归（进入、首次加载、搜索、返回再进入、播放队列/歌词），改造后全部通过。
- 全量测试重复 5 次全部通过，未发现不稳定用例。

## 5. 剩余风险

1. **headless 假播放器不产生周期 progress 事件**：本轮用 `workCounts` + 同行/跨行 seek 模拟进度更新验证歌词行重建边界；真实 AudioPlayer 的高频 tick（桌面/Android/Web）下单帧耗时、滚动/封面动画与耗电需真机或 Windows 冒烟进一步观察。
2. **真机播放路径未回归**：本机无 Android 设备/模拟器，APK 安装、后台播放、通知栏、手势与高刷帧率未验证；需有设备时补跑。
3. **主题同步责任转移**：`applyRuntimeTheme` 依赖状态变更入口显式调用；若后续新增页面直接 `.set` 主题相关信号将漏同步。已写入 `docs/NSH_MIGRATION.md` §5 约定；测试仅能通过 UI 调色板变化间接验证，无法直接断言 nsh 内部 token 值。
4. **启动时主题应用两次**：`bootstrap` 开头先应用默认主题保证首帧，异步恢复状态后再应用一次；若持久化主题与默认差异大，首帧到恢复之间可能有极短的主题切换帧（headless 测试与本次 Windows 冒烟未见异常）。
5. **仍随 tick 订阅的组件（预期）**：`SeekBar`（进度滑杆/时间文字需每 tick 更新）、桌面 `DesktopHost` 的 `applyWindowTitleAndProgress` effect（任务栏进度）、`ShareCard` 页面读取 `playback().current`（仅分享页可见时）、Android 原生宿主桥 effect（位置同步，仅原生宿主激活时）。`TranscriptView`/歌词行在索引不变时不再随 tick 重建。
6. **Windows 冒烟边界**：只验证打包产物能启动、窗口标题/进程存活并在短时间后关闭；未做安装器 Inno Setup 安装后的运行、系统托盘/媒体键/真实音频输出时长验证（见下节实际结果）。
