# gpui-probe — MyTranscript 桌面端「GPUI 复刻」探针

用 [GPUI 0.3](https://github.com/zed-industries/gpui)（Zed 的 Rust GPU UI 框架）把 MyTranscript
的桌面界面**逐页重画一遍**，验证「换掉 Tauri + 原生 JS，UI 与交互能不能做到 1:1」。
数据直接读仓库里的 `D:\MyTranscript\site\catalog.json`，不写回、不改仓库。

> 仓库包含两部分：根目录是**桌面端 gpui-probe**（Rust + GPUI）；`android/` 是**Android 薄壳**
> （Kotlin + Jetpack Compose + 共享 Rust 内核 `mt-mobile`，包名 `com.myt.cover`），构建、验收脚本与
> 页面覆盖见 [`android/README.md`](android/README.md)。

> 定位：桌面端是可行性与复刻度证明，**不替代** Tauri 主线——GPUI 0.3 上游只有 Linux/Windows/macOS
> 桌面后端，主题 CSS / 插件体系 / 24 个 JS 分片到桌面这边全部作废；Android 端不走桌面 GPUI，
> 而是同仓 `android/` 的 Compose 薄壳。

## 接手这个仓库先读什么

| 顺序 | 文档 | 解决什么 |
| --- | --- | --- |
| 1 | [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | 分层/依赖规则、**§3.1 改这个要动哪几个文件**、持久化契约、测试金字塔与提交门槛 |
| 2 | [`docs/adr/`](docs/adr) | 四个已采纳决策（mt-core / AppState 四域 / 服务门面 / **单通道写档**），每条都有迁移检查表 |
| 3 | `AGENTS.md` + `tools/verify.ps1` | 提交前一条命令（15 步，清单见 [`tools/README.md`](tools/README.md)）；巡检协议见 [`docs/playbooks/ui-review.md`](docs/playbooks/ui-review.md) |

约定速记：页面不写裸色值/裸宽度；异步只走通道 + `tick` 消费；hover 不用 `.hover()`（用 `motion::hover_wash` / `hover_fade` / `hover_color` / `hover_lerp`）；写盘只走 `app::writer` 一条队列。这些都由 `tools/*-audit.mjs` 机械守卫。

### 本地门禁与测试覆盖缺口

| 门禁 | 命令 | 说明 |
| --- | --- | --- |
| 格式化 / 静态检查 | `cargo fmt --all -- --check`、`cargo clippy --workspace --all-targets --quiet -- -D warnings` | 0 告警 |
| 单测 | `cargo test --workspace --quiet` | 默认跳过 `#[ignore]` 的 live 用例 |
| 导入 / 存档 / 颜色 | `import-audit --strict`、`schema-audit`、`color-audit` | 颜色体检只放行 `src/theme.rs`、`src/theme/**` 与 `#[cfg(test)]` |
| 架构 / 全局状态 / 内核 / 字面量 / 卫生 | `arch-audit`、`state-audit`、`core-audit`、`literal-audit`、`hygiene-audit` | 逐条规则见 [`tools/README.md`](tools/README.md) |
| 叠图回归 | `node tools/stale.mjs`、`node tools/gate.mjs`（或 `--reuse`） | 全量重截约 2 分钟；自基线在 `shots/self/`，漂移后用 `--update-self --only=<ref>` 刷新 |

- **live 用例覆盖缺口**：`cargo test --workspace` 有 **5 条 `#[ignore]` live 用例**不在本地门禁/CI 自动执行——`asr::tests::{asr_live, asr_cancel_live, asr_progress_live, asr_warm}`（依赖真实音频与 ASR 引擎/模型）与 `translate::tests::tr_live_mymemory`（依赖外网 MyMemory）。改动 ASR/翻译真实网络路径时需手工执行 `cargo test --workspace -- --ignored` 并记录结果；`src/log.rs` 的 `ignore` doctest 只是宏用法示例，不是 live 用例。
- **其它未自动化的验证**：Android 侧 `verify.ps1` 跑 `:app:testDebugUnitTest + :app:lintDebug`；`assembleDebug` 与真机 Macrobenchmark 需单独跑；Gradle 依赖漏洞/许可扫描需手工执行（桌面侧 `cargo audit` 已在门槛内）。

## 跑起来

```powershell
# 目标目录必须是纯 ASCII（中文用户名会让 lld 拿乱码路径）
$env:CARGO_TARGET_DIR='D:\gpui-target'
cargo build --bin app
D:\gpui-target\debug\app.exe
```

窗口按 1440×900 CSS 设计（27" / 150% 缩放下 client 2160×1350）。任意页面都能用环境变量直接落位：

| 变量 | 取值 | 说明 |
| --- | --- | --- |
| `MYT_PAGE` | home / library / files / downloads / discover / radio / search / queue / history / inbox / stats / favorites / notes / modes / settings / episode / reader | 起始页 |
| `MYT_THEME` | 6 个基础主题 id，或 `ct-pack-*` / 包短名 | 基础主题和主题包都收 |
| `MYT_PACK` | liquid-glass / glass2 / minimal-maxi / mono-tech / surveillance / folia-poster | 叠在基础主题上的主题包 |
| `MYT_SIZE` | `1440x900` | 开窗逻辑尺寸；截图脚本用它定版心，别再拿 Win32 改 |
| `MYT_PLAYER` | `1` | 直接打开全屏播放器 |
| `MYT_SEC` | `0..12` | 设置页左侧面板：0 播放设置 1 模块开关 2 底栏 3 侧边栏 4 AI 接口 5 模型管理 6 插件 7 文字稿与字幕 8 外观与主题 9 订阅自动化 10 RSS 与订阅 11 数据管理 12 关于 |
| `MYT_OFF` | `compass,radio` | 启动时关掉这些模块（等同设置里关模块开关） |
| `MYT_SHEET` | chapters / queue / speed / sleep / share / downloads / add / tools | 打开浮层（tools = dock 右下「⋯ 播放工具」） |
| `MYT_SIDEBAR` | `0` | 收起侧栏 |
| `MYT_QUERY` | 任意词 | 搜索页预填 |
| `MYT_TAB` | `0..3` | 播客库页签 |
| `MYT_AT` | 秒 | 播放进度落点（阅读页逐词高亮也吃这个） |
| `MYT_STATION` | `0..2` | 直接调台（BBC / NPR / SRG）；配 `MYT_PLAYER=1` 看直播播放器 |
| `MYT_TOAST` | `1` | 启动即弹一条提示（验收 toast 用） |
| `MYT_READER` | `130,2.0,960,22,70` | 依次是字号% / 行距 / 阅读宽度 / 段间距 / 未读强度 |
| `MYT_CSS` | `--accent: #d2451e;\n--accent2: #b8451f;` | 注入自定义主题 CSS（`\n` 换行） |
| `MYT_HTML` | `<h3>标题</h3><p>正文</p>` | 注入首页底部自定义区块 |
| `MYT_REGION` | `{"home.title":"Listen. Note."}` | 注入区域覆盖（也支持 `catalog.order`） |
| `MYT_AI_BASE` / `MYT_AI_KEY` / `MYT_PROXY` | 任意字符串 | 只用于截图验收；**这些注入值不会写回 `state.json`** |
| `MYT_FIELD` / `MYT_SEL` | `ai_base` / `ask_input` / `8,21` | 预聚焦某个文本框并给出 UTF-16 选区（验收光标与选区高亮） |
| `MYT_WORD` / `MYT_WORD_AT` | `welcome` / `19` | 启动即打开查词面板（`AT` 给「本词 MM:SS」胶囊的时间戳） |
| `MYT_STATE_DIR` | `D:\gpui-probe\out\verify-state` | 把存档目录整体指过去，验收不碰 `%LOCALAPPDATA%\myt-gpui` |
| `MYT_WRITE` | `1` | 验收专用：允许在注入模式下也写档，用来验「点了按钮真的落盘」 |
| `MYT_PAUSE` | `1` | 起来就停在当前句不自动播：练习/复习这类「作答期间当前句不能变」的验收要用它 |
| `MYT_STUDY` | vocab / review / card / practice / ask / episode | 启动即打开 AI 学英语浮层的某个视图（`ask` = 问答，`episode` = 整集） |
| `MYT_QUOTE` | 句下标 | 起来就生成那一句的金句卡并开预览（验收 1080×1350 卡面，等价点「生成卡片」） |

截图（推荐）：`pwsh -File tools/snap.ps1 -Page reader -Theme console -At 600 -Out x.png -SettleMs 6000`
——`ProcessStartInfo` 起进程 + `PrintWindow(PW_RENDERFULLCONTENT)` 抓窗口再按客户区偏移裁掉标题栏；
不依赖前台、不依赖可见。可选 `-Player / -Sheet chapters / -Sec 2 / -Station 1 / -W 2160 -H 1350`。
交互验收用 `-Click "700,300" -ClickWait 2500`：按逻辑像素点一次再截图（内部换算到物理像素发
`WM_LBUTTONDOWN/UP`），用来验「点了有反应」——只比像素的门禁看不见面板和浮层。

键盘：`space` 播放/暂停、`←` −15″、`→` +30″、`Esc` 关浮层/收播放器（根节点 `track_focus` 持有焦点，
搜索框聚焦时让位给输入）。

拖拽验收：`tools/shot.ps1 -DragX1 700 -DragY1 331 -DragX2 700 -DragY2 505 -DragSteps 18 -DragStepMs 55`
（换 env 必须 `-KillFirst`，否则会复用同名的旧进程）。

真站点参考图：`node tools/refshot.mjs "#/home" ref-home.png --width 1440 --height 900`
（内置静态服务器 + Edge headless + CDP；跑完自杀）。

## 仓库结构（长期维护）

- `crates/mt-core/`：领域层（模型 / 解析 / 格式化 / 存档 schema），不依赖 gpui、不做 IO 与网络；`cargo test -p mt-core` 秒级。
- `src/`：应用（外壳、页面、设置、播放器、UI 基础设施、媒体服务），依赖只向下。
- `docs/ARCHITECTURE.md`、`docs/adr/`：分层合同与决策记录；改结构前先读。
- `AGENTS.md`：给下一位 agent 的施工手册（命令、目录、DoD、反模式）。
- `tools/`：截图 / 门禁 / 校验脚本；产物统一写 `out/`（已 gitignore）。
- `shots/`：真壳参考图；`data/`：只读输入。


## 历史记录

逐轮移植/changelog（2026-12-13 ～ 12-15）已归档到 [docs/archive/README-changelog.md](docs/archive/README-changelog.md)，非规范。
