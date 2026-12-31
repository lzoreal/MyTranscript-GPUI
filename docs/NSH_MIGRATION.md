# MyTranscript → nsh 迁移说明

本文记录 MyTranscript 从「Android Kotlin/Compose + Windows GPUI 两套 UI」迁移到 [nsh](https://nsh.dev)（Rust 运行时 + TSX 界面）的方案、实际落地结构、响应式编程约定、构建产物与后续路线。

## 1. 为什么迁移

原工程存在两套独立前端：

- Android：Kotlin + Jetpack Compose（`android/`），外加前台服务、MediaSession、通知、小组件、锁屏歌词等原生能力。
- Windows：Rust + GPUI（`src/` 桌面端），与 Android 共用 Rust 核心（`mt-core`）与主题/插件/电台目录模型，但 UI 需要各写一遍。

nsh 提供单一 TSX 界面代码，由各平台宿主渲染（Windows Win32、Android、Web/WASM 等），UI 与业务状态一份代码维护；主题 `theme.json`、播放器/歌词样式、插件声明、电台目录等数据模型保持不变。

## 2. 工程结构（`nsh/`）

```
nsh/
├── nsh.json                 # 应用元数据：MyTranscript / com.myt.cover.nsh / 0.1.1 (build 2)
├── tsconfig.json
├── App.tsx                  # 根组件：bootstrap、深链状态同步、Sidebar/BottomTabs/MiniPlayer/Toast/MainScreen
├── App.test.tsx             # 9 个端到端集成测试（nsh test）
├── assets/
│   ├── icon.svg             # 应用图标
│   └── night-flight.mp3     # 内置试听“夜航”（0:28）
└── src/
    ├── store.ts             # 全局状态：导航/主题/外观/播放/AudioPlayer/MediaSession/Storage 持久化
    ├── ui.tsx               # 基础组件：Txt、Canvas Icon、IconButton、Chip、ScreenHeader、Cover、StationRow
    ├── plugins.ts           # 声明式插件选台与 QuickJS manifest 模拟
    ├── data/
    │   ├── radio.ts         # 252 个电台（Radio Browser 精选子集）
    │   └── content.ts       # 频道分类、内置插件清单
    ├── theme/
    │   ├── types.ts         # theme.json schema v2 类型（与宿主 Rust 模型一致）
    │   ├── builtin.ts       # 6 套内置主题（纸感/苹果播客/Spotify/播控台/海报墙/夜读）
    │   ├── color.ts         # 颜色工具（alpha/lighten/对比度）
    │   └── runtime.ts       # ThemeSpec → ResolvedTheme（调色板、播放器样式、歌词样式、效果降级）
    └── pages/
        ├── Home.tsx         # 首页：搜索、Hero、继续收听、插件插槽、频道、精选/最近
        ├── Radio.tsx        # 电台：搜索、分类筛选、订阅
        ├── Library.tsx      # 资料库：订阅/最近、内置试听、频道分类
        ├── Me.tsx           # 我的：外观/主题/插件/关于入口
        ├── Appearance.tsx   # 外观：显示模式、辅助显示开关、界面字号、重置
        ├── Themes.tsx       # 我的主题：6 套内置 + 导入/导出/移除、播放器样式槽、歌词样式槽与预览
        ├── Plugins.tsx      # 插件：启停开关、导入/移除、QuickJS 占位说明
        ├── Player.tsx       # 播放器：电台直播/内置试听、三种进度条、歌词/转写/队列、样式原型
        └── About.tsx        # 关于：版本、平台、协议版本
```

状态持久化键：`myt.nsh.state.v1`（Storage），保存外观模式、辅助显示、当前主题、独立样式槽、自定义主题、订阅、收藏、历史。

## 3. 关键架构结论：nsh 是 Solid 式细粒度响应式

nsh 0.12 的组件函数**只运行一次**，组件体内的信号读取不会自动追踪，`.map` 结果也是静态的；只有 JSX 表达式绑定、`effect` 以及渲染器跟踪的响应式函数会更新。

迁移中确立的约定（重要，后续新增页面必须遵守）：

1. **组件返回渲染函数**：每个组件写成
   ```tsx
   export function Page() {
     return () => { /* 读取信号、返回 JSX */ };
   }
   ```
   组件体内读取的信号变化时，渲染器会重跑这个函数并更新视图。
2. **不要把输入框/滑杆放进会随输入重建的组件体**：
   - 搜索页（Home/Radio）把 `Input` 留在只读主题的稳定外层；结果区拆成独立组件（`HomeContent` / `RadioResults` / `RadioCount`），只在里面读 `homeQuery()/radioQuery()`。否则每敲一个字符整页重建，输入框失焦丢字。
   - 外观页的 `ToggleRow` 自行读 `a11y()[field]`，`FontScaleSlider` 仅在 JSX 绑定里读 `a11y().fontScale`，避免拖拽时整页重建打断手势。
3. **列表用 JSX `.map` 而不是 `Each`**：当前 nsh 的 `Each` 会缓存行闭包，行内读到的值不会随信号刷新；`key` 属性不受支持（会告警且类型报错），列表更新依赖父组件渲染函数重跑。
4. **高频状态就近订阅**：播放进度（每 250ms 更新）只让 `SeekBar`、`LiveStatus`、`ErrorBlock`、`LyricsView`、`TranscriptView`、`Controls` 等叶子组件重跑；`PlayerScreen` 本身不读 `playback()`，避免整页重建导致 Scroll 复位、封面旋转动画重启、进度条 `onLayout` 宽度丢失。
5. **nsh/base 的 `Switch`、`Slider` 无默认尺寸**：必须显式给 `style={{ width, height }}` 以及 `trackStyle`/`thumbStyle` 宽高，否则布局树里是 0×0，无法点击也无法进入无障碍树。开关的滑块位移用 `transform: translateX(...)` 自行跟随 `checked`。

## 4. 主题系统

- `theme.json schema v2` 原样保留：调色板、`style`、`player_style`、`lyric_style`、`effects`。
- `runtime.ts` 将 `ThemeSpec` 解析为 `ResolvedTheme`：浅色/深色/跟随系统 + 高对比度、E-Ink、减少动效的降级规则。
- 6 套内置主题与 Rust 端 `src/theme/presets.rs` 对齐（纸感、苹果播客、Spotify、播控台、海报墙/ Folia 海报、夜读）。
- 播放器样式（archetype：cover / minimal / vinyl / poster；封面形状、控件集合、进度条 line/segmented/waveform/hidden）与歌词样式（layout/align/highlight/effect/sizes）作为**独立槽位**存在主题之外，可在「我的主题」中单独切换并实时预览；持久化在 `playerStyleSlot` / `lyricStyleSlot`。
- 自定义主题通过「导入 JSON」走文件选择（Picker）与文本校验，导入后进入 `themeSpecs` 并可应用/导出/移除；应用重启从 Storage 恢复。
- 所有 UI 颜色/圆角/字体/动效来自 `ResolvedTheme` token，不在页面里硬编码网络风格 hex。

## 5. 插件系统

当前 nsh 端是**声明式插件 + QuickJS 清单占位**：

- 声明式插件（`runtime: "declarative"`）按 `declarative.slot`（`home.headlines` / `home.picks`）与选台配置（分类/国家/标签/数量）向首页注入插槽；开关即时生效，关闭后插槽从首页消失。
- QuickJS 插件（`runtime: "quickjs"`）在 nsh 端只显示清单信息、开关禁用并标注「需 QuickJS 运行时」，不执行脚本。
- 支持从 JSON 文件导入插件清单、移除自定义插件；内置插件不可移除。
- 约束保持不变：**永不建设插件市场**，只保留本地导入与扩展能力。
- 与 Rust 端 13k 行插件体系的关系：协议字段（id/name/version/runtime/permissions/declarative）对齐；原生 JS 运行时、签名校验与宿主插槽挂载尚未移植到 nsh，需要后续以 Rust native module 或 nsh 资源 API 实现。

## 6. 平台能力映射

| 能力 | 当前 nsh 工程 | 说明 |
| --- | --- | --- |
| 界面/导航/主题/播放器 | 纯 TSX，全端共用 | 9 项集成测试覆盖 |
| 音频播放 | `AudioPlayer` | 电台直播流 + 内置试听 `night-flight.mp3` |
| MediaSession 元数据 | `store.ts` 中已接入 | 真机锁屏/通知展示需宿主验证 |
| 本地持久化 | `Storage` | key `myt.nsh.state.v1`，已测注入恢复 |
| 文件导入（主题/插件） | `Picker.pickFiles` | 已在页面接线，headless 未覆盖系统文件选择 |
| 剪贴板导出 | `Clipboard` | 导出主题 JSON 已测试 |
| Android 原生宿主能力（前台服务保活/通知/小组件/锁屏与灵动岛歌词） | 未实现 | 需 Kotlin 宿主 + NshView/AAR 桥接，见路线 |
| Rust native module（插件运行时、mt-core 复用） | 未实现 | 当前无 NDK 工具链；后续按需接入 |
| 响应式窗口布局 | `windowSize()` | ≥900 宽使用左侧 Sidebar，否则底部 BottomTabs；MiniPlayer 右下悬浮胶囊（宽屏 right 26 bottom 22，窄屏 right 14 bottom 74） |

## 7. 测试与验证

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
Set-Location D:\gpui-probe\nsh
nsh check
nsh test App.test.tsx
```

`App.test.tsx` 9 项测试全部通过：

1. 首页启动：Hero、插件插槽、底部标签、MiniPlayer 初始隐藏、侧栏初始隐藏。
2. 电台：计数、分类筛选、完整关键词搜索（输入不丢字）、清除筛选、订阅并出现在资料库。
3. 电台播放：打开播放器、直播状态、`AudioPlayer open/resume`、暂停/恢复、返回后 MiniPlayer 尺寸/圆角/阴影/位置。
4. 内置试听：歌词高亮、点击歌词 seek 到 16s、转写 tab、点击转写 seek 到 25s。
5. 主题：6 套内置主题可见、切到播控台（minimal + 隐藏封面 + waveform）、独立播放器槽（poster/segmented/square）、独立歌词槽（夜读 glow）、导出 JSON 到剪贴板。
6. 自定义主题：Storage 注入恢复并应用、`已导入 · v2 · user-aurora` 标记、移除后回退。
7. 插件：声明式插件开关状态与无障碍 checked/disabled、关闭后首页插槽消失、QuickJS 插件禁用。
8. 外观：深浅色模式切换、三个辅助开关、重置后回到跟随系统且字号 100%。
9. 宽屏（1200×800）：侧栏替代底部标签、MiniPlayer 右下角坐标（x=854, y=722, 宽 320, 高 56）。

## 8. 全端打包产物（2027-01-01 构建）

前置：安装 nsh CLI 0.12.0 及对应平台构建包到 `%LOCALAPPDATA%\nsh`（本机因直连 GitHub 超时，经 `gh-proxy.com` 镜像下载并做 SHA-256 校验）。

```powershell
# Windows（portable 目录 + zip；如已安装 Inno Setup 6 会额外生成安装器 exe）
nsh package --target windows --icon assets/icon.svg --out dist\windows

# Web（静态站点，含 wasm 运行时）
nsh package --target web --icon assets/icon.svg --out dist\web

# Android（需 ANDROID_HOME / ANDROID_SDK_ROOT / JAVA_HOME）
$env:ANDROID_HOME='D:\Android\Sdk'; $env:ANDROID_SDK_ROOT='D:\Android\Sdk'
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
nsh package --target android --icon assets/icon.svg --out dist\android
```

产物：

| 平台 | 路径 | 说明 |
| --- | --- | --- |
| Windows | `nsh/dist/windows/MyTranscript-setup.exe`（约 10.7 MB）、`nsh/dist/windows/MyTranscript.zip`（约 13.2 MB）、`nsh/dist/windows/MyTranscript/MyTranscript.exe` | 安装器由 Inno Setup 6 生成（本机已装入 `%LOCALAPPDATA%\Programs\Inno Setup 6`）；zip 与目录为免安装便携版 |
| Web | `nsh/dist/web/MyTranscript/`（`index.html` + 带 hash 资源，约 6.9 MB） | 静态站点，任意静态服务器/CDN 可部署；如配置 CSP 需允许 `script-src 'self' 'wasm-unsafe-eval'`、`img-src 'self' blob: data:` |
| Android | `nsh/dist/android/MyTranscript.apk`（约 20.6 MB，arm64-v8a + armeabi-v7a） | 当前使用 debug 签名；上架用 `--keystore/--key-alias/--keystore-password` 或 `--format aab` |

`dist/` 已加入 `nsh/.gitignore`，构建产物不入库。

## 9. 已知限制与后续路线

- **Android 原生宿主桥接**：前台服务保活、通知栏播控、桌面小组件、锁屏/灵动岛/AOD 歌词尚未迁移（当前 APK 为纯 TSX 壳 + 系统媒体会话基础能力）。
- **Rust native module**：插件 JS 运行时、宿主私钥签名校验、mt-core 的 FLAC/转码/下载等能力尚未接入 nsh 工程；目前插件为声明式 + QuickJS 清单占位，播放仅流媒体 URL 与内置 mp3。
- **Windows 安装器**：已在本机装入 Inno Setup 6（per-user），同一打包命令会直接产出 `MyTranscript-setup.exe`；CI 或其他机器需要先安装 Inno Setup 6。
- **Linux / macOS / iOS**：nsh CLI 支持，但需对应宿主系统（macOS 需 Xcode 签名，Linux 需 GTK 依赖）才能打包，本轮未产出。
- **真机验证**：headless 测试覆盖逻辑与布局坐标，Android 真机手感（音频焦点、后台保活、系统返回手势、字体缩放）仍需真机回归。
- **性能**：已隔离播放进度高频重建；`LyricsView` 仍在每秒 4 次的 tick 上重算当前行，后续可在 store 中暴露只含「当前行索引」的派生信号进一步减少重绘。

## 10. 迁移经验（给后续维护者）

- 写新页面前先判断：组件体里读到的信号 = 整个组件重建。把「输入/拖动/高频动画」留在稳定外层，把「派生数据」下沉到叶子组件。
- 不要在组件体里解构组件参数后再期望响应式更新；用 `props.xxx` 在返回的渲染函数里读取。
- 使用 `nsh test` 的 `layoutTree()` 校验位置/尺寸（`viewStyle()` 只给出颜色/透明度/圆角/边框/阴影，不含 position/right/width 等）。
- `Switch`/`Slider` 无默认尺寸，务必显式设置宽高并验证 `accessibility()` 与 `press()` 可用。
