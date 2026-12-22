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
| 1 | [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | 分层/依赖规则、模块地图、**§3.1 改这个要动哪几个文件**、动效与持久化契约、测试金字塔 |
| 2 | [`docs/adr/`](docs/adr) | 四个已采纳决策（mt-core / AppState 四域 / 服务门面 / **单通道写档**），每条都有迁移检查表 |
| 3 | `AGENTS.md` + `tools/verify.ps1` | 提交前一条命令（11 步）：fmt → clippy → test → cargo-audit → import-audit → schema-audit → color-audit → arch-audit → stale → gate → android（`testDebugUnitTest + lintDebug`） |

约定速记：页面不写裸色值/裸宽度；异步只走通道 + `tick` 消费；
hover 不用 `.hover()`（用 `motion::hover_wash` / `hover_fade`）；写盘只走 `app::writer` 一条队列。

### 本地门禁与测试覆盖缺口

| 门禁 | 命令 | 说明 |
| --- | --- | --- |
| 格式化 / 静态检查 | `cargo fmt --all -- --check`、`cargo clippy --workspace --all-targets --quiet -- -D warnings` | 0 告警 |
| 单测 | `cargo test --workspace --quiet` | 默认跳过 `#[ignore]` 的 live 用例 |
| 导入 / 存档 / 颜色 | `node tools/import-audit.mjs --strict`、`node tools/schema-audit.mjs`、`node tools/color-audit.mjs` | 颜色体检只放行 `src/theme.rs`、`src/theme/**` 与 `#[cfg(test)]` |
| 叠图回归 | `node tools/stale.mjs`、`node tools/gate.mjs`（或 `--reuse`） | 全量重截约 2 分钟；自基线在 `shots/self/`，漂移后用 `--update-self --only=<ref>` 刷新 |

- **live 用例覆盖缺口**：`cargo test --workspace` 有 **5 条 `#[ignore]` live 用例**不在本地门禁/CI 自动执行——`asr::tests::{asr_live, asr_cancel_live, asr_progress_live, asr_warm}`（依赖真实音频与 ASR 引擎/模型）与 `translate::tests::tr_live_mymemory`（依赖外网 MyMemory）。改动 ASR/翻译真实网络路径时需手工执行 `cargo test --workspace -- --ignored` 并记录结果；`src/log.rs` 的 `ignore` doctest 只是宏用法示例，不是 live 用例。
- **其它未自动化的验证**：Android 侧 `:app:testDebugUnitTest` 之外，`assembleDebug` / `lint` 与真机 Macrobenchmark 需单独跑；依赖漏洞/许可扫描（`cargo audit`、Gradle dependency report）也需手工执行。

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

## 这一版移植了什么

**18 个页面**（侧栏 14 项 + 单集 / 阅读 / 本地文件 / 下载 / 收件箱）：

- **首页**：`Listen. Read.` 衬线主标 + 搜索框、继续收听 2 卡（带进度与剩余）、最近更新 5 行、
  推荐播客 13 行（订阅可切换）、右侧「今日编辑选择」栏；
- **播客库**：4 个页签（全部 / 节目 / 单集 / 文字稿库），节目卡 3 列 330×136，分类单行；
  文字稿库每行「842 篇 · 词级时间轴 · 中英对照 + 打开阅读 →」直接进阅读页；
- **发现**：按官方两张卡重排——「在线搜索并添加」（搜索框 + 五个英文 chip + 说明）+
  「本站目录」（搜索框 + 分类 / 顺序 / 订阅状态三个真过滤下拉 + 4 列封面网格），页头
  `FIND YOUR NEXT LISTEN · 发现好节目` 与右上两颗动作按钮照官方；
- **电台**：页头 `LIVE RADIO · 电台` + 右上搜索药丸 + 五个 chip（精选/本地/分类/收藏/我的电台，
  后四个未接目录点出说明），下面 5 列台卡（268×148，BBC / NPR / 上海经典 947，ON AIR 状态、选中即切台）；
- **搜索**：输入框真接 `on_key_down`，逐字过滤，快捷词 chips；
- **队列**：拖动把手、逐行移除、清空、播放全部、总时长；
- **历史 / 收藏 / 收件箱 / 下载 / 本地文件**：进度条、继续、已读点、下载进度、转写状态；
- **统计**：官方三张 `.stat`（累计收听 / 听过的单集 / 听完）+ 「最近 7 天」柱状（空天画细线、
  今天加粗、柱可点出当天）+ 「听最多的节目 · 全部时间」；
- **笔记**：卡片列表 + 新建（真写进内存列表并重排）；
- **收听模式**：默认 / 通勤 / 简洁驾驶 / 睡前四张卡，当前态高亮；
- **设置**：按官方 `#page-settings` 重做成「左 200px 菜单（13 个 pane）+ 右卡片」，
  播放 / 模块开关 / 侧边栏 / 插件 / 文字稿 / 外观与主题 / 订阅自动化 / 数据管理都真接线，
  AI、识别模型、翻译、底栏按官方行文保留并标「未接入」；详见下面的「设置页」一节；
- **单集页**：封面 196 + 章节 + 双语文字稿 + 「进入阅读」；
- **阅读页**：44px 阅读顶栏（‹ 主页 / READING / 剧集栏·笔记栏·精听·摘录 / NOW PLAYING）+
  720 版心逐句双语 + 当前句左侧竖条与词级高亮 + 底部浮起控制条（1:1 原型 `.rd-bar`：
  margin 0 12 12、高 60、圆角 20、顶部 **2.5px** 进度线，顺序固定为「时间 → ↺15 → ▶48 → ↺30 →
  弹性空 → 中英 / 倍速 / ⋯ / ⌄收起」）；滚动时控制条不随内容走；
- **播放器覆盖层**：300 封面 + 8 枚芯片（章节 / 队列 / 译文 / 收藏 / 分享 / 下载 / 睡眠 / 倍速）——
  芯片按原型 `#pv-cover .chip` 的几何：高 40、圆角 14、左右 12、6% 墨色底、13px/500、图标 16、
  间距 6，一行放得下；可点进度线 + 运输键 + 音量 + 睡眠 + 真实词级文字稿（带「打开阅读」）；
- **浮层**：章节 / 队列 / 倍速 / 睡眠 / 分享 / 下载 / 添加 RSS，居中对话框 + 40% 遮罩 + 投影。

**技术点**

- 图标：`src/icons.rs` 40 个 24×24、`stroke="currentColor"`、`stroke-width 1.9` 的描边 SVG，
  用 `svg().data(bytes).size(...).text_color(...)` 渲染（resvg 按 color 着色）；
- 字距：gpui 0.3 没有 `letter-spacing`，`ui::tracked()` 在字符间插 U+2009 模拟大写小字的 `.18em`；
- 阴影：`BoxShadow::new(dx, dy, Hsla)` 用于药丸、封面、浮层、控制条；
- 播控台版心：官方 `html[data-theme="console"] .page{padding:26px 26px 46px}` 且 max-width 放开，
  所以 `page_body` 在 console 下按 `viewport - 52` 铺满；页头 `h1{font:400 26px/1.12 var(--serif)}`、
  eyebrow 等宽 10.5 加字距、副标 12.5，无底部粗线；顶上多一条官方 44 高 `.topbar`
  （黄字面包屑 + 「搜索我的播客、单集…」输入条 + ⓘ / 滑杆两颗方按钮），CH 条补到 15 格；
- 文本输入：`src/form.rs` 实现 gpui 官方 `EntityInputHandler` + `ElementInputHandler`
  （paint 里 `window.handle_input`），UTF-16 选区换算 + `apply_edit()` 纯函数，单测覆盖中文、代理对、退格与越界；
  单击落点、按住拖选、点空白失焦都真做了——`Geom` 用 `text_system.shape_text` 排同一套自动换行，
  再用 `closest_index_for_position` / `position_for_index` 做「像素 ↔ 字节」双向换算，
  选区按视觉行切片绘制，光标是 1.5px accent 细线；多行框（96 高）**长内容跟光标**：
  `sync_field_scroll()` 用最近一次 paint 记下的框尺寸重排，把光标行夹进可视区，
  文本层、选区、光标同一个 `field_scroll` 一起平移（首帧在 prepaint 里补算一次）；
- 播放条：非播控台主题是你定的右下角悬浮药丸；**播控台按官方 `html[data-theme="console"] .dock`
  拉成贴底全宽直角条**（`left/right:0`、`radius:0`、`border-top:1px`、`bg=panel`、`padding 8/22/10`、
  无阴影），内部就是官方 `skeletons-defaults.js` 里 `footer.dock` 的两段：`pbar`（时间 / 进度轨 / 总时长）
  + `dockrow`（`minmax(0,1fr) auto auto auto`，gap 16）= nowplay（38 方封面 + 标题 + `EPISODE —` 等宽元信息）
  / pcontrols（`PLAY` 标＋上一集 / −15″ / 播放 / +30″ / 下一集）/ dockquick（`READ` 标＋逐词·逐句 / 倍速 / 双语）
  / docktools（`⋯` 打开官方的四块「更多」浮层：剧集信息 / 全部单集 / 播放速度 / 睡眠定时）；
- 变速：`audio.rs` 在解码线程里按 `speed` 做相位连续的线性插值，`written_frames` 计输出帧，进度条同倍速；
- 自定义主题：`theme::Palette::apply_css()` 扫 `--变量: #hex`，`form::html_paragraphs()` 做极简 HTML→段落；
- 主题：`theme::Kind` 的 **6 套官方主题**，一套语义键（bg/panel/panel2/ink/soft/muted/dim/bright/
  line/line2/accent/accent2/accent_ink/on_accent/track/coverbg/nav… + `dark/serif/sharp/shell` 标记），
  色值逐行照抄 `site/player.css` 的 `[data-theme="…"]`；圆角走 `p.r(v)`（报纸/影集/播控台返回 0），
  字体走 `p.font()`（只有苹果播客与 Spotify 把 `--serif` 覆写成无衬线，其余三套衬线）。
- 数据：`src/data.rs` 手工解 `catalog.json`（14 节目 × 最近 20 集），ISO 与 RSS 两种日期格式都收，
  缺文件回落 6 个 demo 节目。

### 六套主题各移植了什么

| 主题 | 配色 | 外壳 | 首页版式 | 全局元素 |
| --- | --- | --- | --- | --- |
| 原型 prototype | 浅紫 `#f5f6fb` / `#6558ee` | 侧栏 | 账簿式（继续 2 卡 + 最近 5 行 + 推荐 13 行） | 圆角 10/8、粉紫 wash、衬线标题 |
| 苹果播客 apple | `#f5f5f7` / `#7d2bbd` | 侧栏 | 同上 | 无衬线、紫色主按钮、卡片轻投影 |
| Spotify | `#121212` / `#1db954` | 侧栏 | 同上 | 深色、绿色圆播放键与进度、行悬停变亮 |
| 报纸 news | `#faf8f3` / `#8a5a15` | 侧栏 | **三栏 1.62/1/1 + 双线报头 + 灰度封面** | 全直角、chip 选中 ink 实心、统计 2px 上墨线、方块「添加 RSS」 |
| 影集 plate | `#15140f` / `#c8b98f` | 侧栏 | **716px 整幅海报 + 右栏 34px 行 + 4 格封面条** | 细线分隔、12px 衬线小节题、无统计区 |
| 播控台 console | `#0f1112` / `#d8a33c` | **顶栏 CH01…CH13** | **16:9 主控卡 + 196px 参数栏 + 366px 右栏** | 全等宽小标签、主按钮 accent 实心、`section-title` 上细线 + 大写、播放键 44 方角金块 |

### 六个主题包（`ct-pack-*`，第二层）

真站的主题是两层：6 套基础主题（换 `data-theme`，调色板 + 圆角 + 字体）+ 9 个主题包
（`themes-defaults.js` 里带整段 CSS，有些还带 HTML 骨架）。9 个包里 `celadon` / `glass-record` /
`cover-tint` 是 `mobileOnly`，桌面这套 1440×900 只接另外 6 个。

| 包 | 配色 | 结构 / 纹理 |
| --- | --- | --- |
| 液态玻璃 liquid-glass | `#060a13` / `#8fe3ff`，面板 5.5% 白 | 浮岛侧栏（196px、20 圆角、12px 外边）+ 药丸顶栏 + 冷光底 + 半透明卡片 |
| 玻璃拟态 2.0 glass2 | `#e9eef7` / `#3356ff`，面板 45% 白 | 同浮岛结构，浅色粉蓝辉光底 |
| 极简放大 minimal-maxi | `#fafaf7` / `#e10d00` | 独立首页：112px 双行标题、300px 封面、编号行列表、纯线分隔统计 |
| 技术单色 mono-tech | `#08090a` / `#c6ff3d` | 全站等宽，荧绿只做强调，小节题等宽大写 |
| 监控美学 surveillance | `#0a0d0c` / `#ff3b30` | 扫描线（每 4px 一条 1px 暗线）+ 绿磷光罩 + 刷新亮带 + 四角机位框 + `REC`/`CAM 01` OSD，字号走 Bahnschrift |
| 海报墙 folia-poster | `#070708` / `#fd5c47` 纸 `#f2ece1` | 独立首页：560×700 丝印主海报（纸面 + 巨字 + 红引文 + 3px 墨线进度）、三张挂墙窄幅、旧海报残片、墙上宣言与编号清单 |

包不继承底座版式：`Palette::with_pack` 会把 `kind` 归到 Prototype（否则从播控台切包会带上三栏首页），
`Palette::font()` 对 surveillance 返回 Bahnschrift、对 mono-tech 返回 Consolas。

纹理是实图层拼的（gpui 没有伪元素/滤镜/混合模式）：

- 玻璃：浮岛顶边 1px 亮线 + 120px 斜向反光 + 冷光底与两团辉光；面板仍是半透明色块，没有真模糊。
- 海报墙：主海报里 48 条纸纤维（1px、6% 墨）+ 150 个纸屑点（确定性伪随机，不随帧跳）。
- 监控：300 条扫描线 + 绿磷光罩 + 刷新亮带（随播放推进）+ 内外双圈玻壳边（模拟曲面厚度）+ 左右红/青色散。

## 中文标题的衬线

Georgia 没有汉字，衬线主题里的中文大标题会回退成系统无衬线、比真站粗一档。
`ui::head_font()` 检测到汉字就换 SimSun（宋体），拉丁仍用 Georgia——等价于真站
`--serif: Georgia, Songti SC` 的回退链。

非首页的差异按真站 CSS 的覆盖范围逐条对齐（真站也只做元素级覆盖、不重排整页）：
`topbar` 底线（news 用 ink、plate/console 用 line2）、`section_head`（console 等宽大写 + 上细线、
plate 12px 衬线 + line2）、`chip/pill`（news 选中 ink 实心、console 透明底金描边、其余 accent 实心）、
`mini-player`/阅读控制条（直角主题去投影）、阅读版心与底部留白。

## 目录

```
crates/mt-core/   领域层：模型 / 解析 / 格式化 / 存档 schema / 学习引擎（study、practice、
                  llm 协议、study_ai 提示词与解析）/ 学习缓存（study_store）
src/lib.rs        模块导出
src/data.rs       catalog 读盘（模型 re-export 自 mt-core）
src/store.rs      原子写档、坏档隔离、学习缓存独立文件
src/ai.rs         LLM 的 HTTP 服务层（chat / models / test_connection）
src/services/     feed（FeedService）、audio、asr、translate、video、audiograph、art
src/app/          外壳：路由、boot、tick、persist、playback、chrome、ai、study_ai、feed_ops…
src/pages/        18 个页面（每页一个目录，按页头 / 网格 / 列表 / 浮层再切）
src/player/       播放器覆盖层 / 浮层 / 单集页 / 阅读页 / 查词面板 / studysheet（AI 学英语）
src/settings/     13 个 pane（各自一文件）+ 声明式控件表
src/ui.rs form.rs theme.rs layout.rs place.rs icons.rs motion.rs   基础设施
tools/            截图（snap/shot）、叠图门禁（gate）、导入审计（import-audit）
```

## 与 Tauri 版的能力对照

| 能力 | GPUI 版现状 |
| --- | --- |
| 音频解码 / 播放 | **真播**：HTTP Range 拉流 → symphonia 解 MP3 → `waveOut` 输出，进度来自解码线程；拖动/暂停/倍速（进度换算）/音量增益全部作用于真实声音 |
| 词级文字稿 | **真数据**：读 `catalog.json` 的 transcript URL，抓一次落盘 `%LOCALAPPDATA%\myt-gpui\transcripts`，之后离线可用；句级时间轴 + 词级高亮 |
| 本地存储 | **落盘**：`%LOCALAPPDATA%\myt-gpui\state.json`，收藏/订阅/下载/队列/进度/笔记/外观/电台都在，每 5 秒与关键操作后写 |
| 队列拖动重排 | **真拖拽**：`on_drag`/`on_drop`，拖动时有预览卡，当前播放跟着同一集走（`reorder()` 有单测） |
| 电台 | **真直播**：BBC / NPR / SRG 三档 MP3 流，共用音量与睡眠定时；无进度的直播播放器 |
| 睡眠定时 | **真生效**：到点自动暂停并提示 |
| 玻璃拟态 | 做不了：gpui 0.3 无 `backdrop-filter`，只能半透明底 |
| AI 学英语 | **真做**：生词本 / 复习 / 当前句分析 / 整集（断点续做）/ 问答（多轮线程）/ 章节 / 金句（1080×1350 卡片，先预览再下载）/ 逐句练习，7 家 LLM 服务商，结果按 key 落盘缓存（`study-cache.json`，与真壳 localStorage 同口径：300 集 / 40 集问答 / 16 轮）|
| 正文生词标记 | **真做**：AI 分析出的 `vocabulary`/`phrases` 落到正文，按 `slang/idiom/phrasal/collocation/phrase` 五色下划线（`site/player.css` 原色，85% 透明），2–6 词短语整段覆盖；key 用宿主 `cleanWord` 口径（去非字母 → 短语连写），与生词本三态共存 |
| 精听复读 | **真做**：`playRange(start, end, loops)` 到句尾倒回重播 / 播完即停（`StudySheet.loop_range`）；练习屏「循环 3 次」、生词卡「▶ 听本句」、复习屏「▶ 听原句」、当前句「＋ 生词本（含原句音频）」。起播阶段用 `loop_armed` 把时间钉在起点——音频线程未起来时的 `seek` 会被丢掉，否则 `elapsed` 被拉回 0 会让练习当场换句 |
| 摘录本 | **真做**：播放器 dock「✎ 摘录」把当前句前后各一句收进摘录本（`mt_core::excerpt` 取窗 + 压空白）；`state.json` 存 `excerpts`（上限 500）；独立页 `#/excerpts`（DISTILL 报头 / 导出 JSON / 清空确认 / 行内删除 / 点行跳集 seek），空态两段文案与真壳逐字一致 |
| Podcasting 2.0 | **真做**：`podcast:person` → 单集页「谁在这集里」（name + role 药丸），`podcast:alternateEnclosure` → 「这一集的其他音源」（音频/视频标 + 标题/类型 + 大小 + 复制直链 → 「已复制直链」） |
| 整集下载 | **真做**：单集页「⤓ 下载」把 `audio_url` 落本机 `media/<safe id>.<ext>`——先写 `<名>.part`、整段收完再改名，半截文件不会被当成「已下载」；后台线程每 256 KB 回传进度，tick 收进度刷 UI、收终态标 `downloaded` + toast 大小；播放时本地文件优先（断网也能听） |
| 下载管理页 | **真做**：以 `media/` 实际文件为唯一事实来源（`library.dl_files` 是扫描缓存，启动 / 下载完成 / 删除 / 点「↻ 刷新」时重扫）。按节目分组（封面 + 节目名 + 「N 集 · 大小」）；行内「大小 · 文字稿 X」或「大小 · 仅音频」，「▷ 播放」进阅读页并放本地文件，「✕ 删除」真删磁盘并清标记；搜索框按「节目 + 单集」过滤，无匹配逐字「没有匹配的下载。换个关键词试试。」；下载中行带进度条 + 「下载中 N% · 已收 / 总量」，失败行带错误文案 + 「↻ 重试」；hint 按「N 集 · M 个节目 · 共 X / 1 个下载中 / 1 个失败」拼，空态「还没有下载到本机的单集。在单集页点「⤓ 整集下载」。」 |
| 广告区间 | **真做**：`mt_core::adscan` 用真壳那 13 条赞助句式（`sponsored by` / `本节目由…赞助` / `优惠码` 等，无 regex 依赖手写判定）扫字幕，间隔 ≤8s 合并、丢短弱段、最多 5 段、两侧外扩 1s；单集页 `episode.body.before` 位置挂面板（疑似 N 段 / 没找到明显的赞助句式 + 自动跳过 + 「跳过这段」「听开头」），tick 里 1s 轮询自动跳过（同一段只跳一次，防无音频源时 `pos()` 回拉反复跳） |
| 本集问答 | **真做**：`mt_core::ask` 复刻真壳检索口径（整句 +100 / 每词 +12 / 全词 +12 / 覆盖率 0–6，非 CJK 去标点切词、CJK 先去「这集/提过/是什么」这类虚词再切块展开 2–4 字子串）；「检索原话」纯本地、命中 6 行带 `mark` 高亮、点行进阅读页 seek 到 `start-0.4` + toast「跳到 m:ss」；「AI 回答」取 8 段原话喂 `ASK_SYSTEM`（只用片段 / 结论标 `[m:ss]` / 无依据说没有 / 中文 ≤5 句），回答里的时间点渲成行内可点引用（`StyledText` 高亮 + `InteractiveText`）；输入即 350ms 防抖检索（`input.oninput`）；四套空态（无稿 / 未配置 + 「去「AI 学英语」设置」跳设置 AI 接口 / 无依据 / 无命中分中英）逐字对齐 |
| 安卓 | 桌面 GPUI 探针不跑安卓（gpui 0.3 上游只有 Linux/Windows/macOS）；Android 端在同仓 `android/` 独立实现（Compose 薄壳 + 共享 Rust 内核），见 [`android/README.md`](android/README.md) |
| 移动形态 | 桌面端只做当前一套 1440×900 版式；移动形态在 `android/`（对齐 `cover-tint-2026` 原型） |

## 踩过的坑（gpui 0.3）

| 坑 | 症状 | 结论 |
| --- | --- | --- |
| 滚动容器内容上的 `pt()` | 视觉正常，但点击/拖动整体偏移一个 padding：点第二行播第一行，拖拽根本起不来（`on_drag` 不触发） | 滚动容器里不要给内容加 `padding-top`；改成在滚动容器前放一个 `div().h(px(30.))` 间隔子元素，命中盒才对得上 |
| `absolute().bottom()` 的浮层 | toast 设了但屏幕上什么都没有 | 只给 `bottom` 不撑高度，容器高度为 0，子元素跑到视口外；改成 `top_0().left_0().size_full()` + `items_end()` + `pb()` |
| 存档里的笔记 | 每启动一次，示例笔记多一条 | 示例只在 `notes.is_empty()` 时放；`restore()` 再按「同标题同正文」去重 |
| 队列章节 | 写死的「冷开场：一块被忽略的路缘」跟实际节目无关 | 章节从文字稿句子时间轴派生：均分六段，段内挑一句 ≥18 字符的当标签，没有文字稿才退回「第 N 段」 |
| 桌面会话不可交互时的截图 | `Start-Process app.exe` 挂死、`calc.exe` 启动即退、`pwsh -File shot.ps1` 超时；但 `CopyFromScreen` 仍能用，说明只是没有可交互桌面 | 换 `tools/snap.ps1`：`ProcessStartInfo(UseShellExecute=false)` 起进程 → 轮询 `MainWindowHandle` → `PrintWindow(h, hdc, 2)`；整窗会连标题栏一起画，按 `ClientToScreen − WindowRect` 的偏移裁掉 |
| 用 Win32 `SetWindowPos` 定客户区 | 150% 缩放下算出 2160×1570，内容溢出、底部被切 | 尺寸交给 app 自己开：`MYT_SIZE=宽x高`（逻辑像素），脚本只抓图 |
| CJK 大标题的衬线 | Georgia, Songti SC → 汉字落宋体 | `ui::has_cjk` / `head_font`：标题含汉字就换 `SimSun`，拉丁仍 Georgia（等价真站回退链） |


- **命中盒 vs 画面**：任何带 `pt()` 的容器都会把子元素 hitbox 往下推，拖拽/点击整体偏移（点第二行播第一行、`on_drag` 完全不触发）。`page_body` 一律 pt=0，30px 顶部间距由滚动容器里 body 之前的 `div().h(px(30.)).flex_none()` 承担。
- **`absolute().bottom(px(96.))` 的 toast 不显示**：容器高度为 0，子元素被排到视口外；改成 `top_0().left_0().size_full().items_end().pb(px(96.))` 才出现在底部中央。
- **章节别硬编码**：`app::chapters()` 从真实文字稿派生（cues ≥6 时均分六段，段内挑 ≥18 字符的句子按词边界截 32 字当标签；无文字稿退回按时长均分）。
- **示例数据每次启动叠加**：构造里 push 一条 + `restore()` 又追加 → 8 条重复；只在 `notes.is_empty()` 时补一条，restore 按「同标题同正文」去重。
- **合成鼠标拖拽不稳**：`mouse_event` 注入时要在起点停 ≥700ms 再按下、`DragSteps 16 / DragStepMs 60`；判生效读 `%LOCALAPPDATA%\myt-gpui\state.json` 的 `queue[0]`，别只看截图。

## 对照数据（1440×900）

| 项 | 真站点 | GPUI |
| --- | --- | --- |
| 侧栏宽 | 220 | 220 |
| 首页 eyebrow 左/右缘 | 314 / 1339 | 313 / 1345 |
| 「最近更新」列左缘 | 768 | 768 |
| 「推荐播客」列左缘 | 1049 | 1049 |
| 播客库卡片 | 330×136 | 330×136 |
| 阅读版心 | `--reader-w: 780` | 默认 720（设置里 560–1100 可调，逐句 21.5/1.78 基准） |

### 播控台六页（库 / 发现 / 电台 / 统计 / 队列 / 历史）

| 项 | 真站点（1440） | GPUI |
| --- | --- | --- |
| 版心 | `.page{padding:26px 26px 46px}`，无 max-width | viewport−52，左右各 26 |
| 页头标题 | `400 26px/1.12` 衬线 | 26px 衬线，无底线、mb 20 |
| eyebrow | 等宽 10.5 + `.18em` | 10.5 + U+2009 |
| 顶栏 | 44 高：黄字面包屑 + 搜索条 + ⓘ/滑杆 | 同结构（搜索条 300×26、两颗 26 方按钮） |
| CH 页签 | 15 格（含 CH14 收听模式 / CH15 设置） | 15 格 |
| 库页头 | YOUR COLLECTION / N 个订阅 / 四动作按钮 / 全宽搜索 | 同（动作按钮真接 toast 或浮层） |
| 发现页 | 在线搜索卡 + 本站目录卡（三下拉）+ 4 列封面 | 同结构；三个下拉真过滤（分类/顺序/订阅状态） |
| 电台页 | LIVE RADIO + 搜索药丸 + 5 chip + 5 列台卡 | 同（3 个真台卡 268×148） |
| 队列 / 历史 | UP NEXT / HISTORY + 右侧直角钮 + 三张 `.stat` | 同（清空队列 / 清除历史真生效） |

### 设置页（`src/settings.rs`）

官方 `#page-settings` 是「左 200px 菜单 + 右卡片」，13 个 pane，行样式 `.setting-row`（上下 14、下 1px 线）。
这边按同一结构重写：

| pane | 落地情况 |
| --- | --- |
| 播放设置 | 默认倍速 / 自动连续播放 / 记住播放位置 / 默认文字稿语言 / 队列顺序 / 音量上限 / 跳过广告章节 全部真接线，落盘后重启仍在；「实时字幕提前量、单流播放、跳过静音、响度均衡」按官方留行，右侧标「未接入」+ 原因 |
| 模块开关 | 11 个页面模块 + 8 个播放器模块；关掉后侧栏入口、CONSOLE 顶栏页签一起消失，直接进该页会被拦下并提示。播放器模块里「文字稿 / 章节 / 离线下载 / 导出与分享」真接线 |
| 底栏 | 桌面不渲染底栏，保留官方 4 槽位只作对照（写明） |
| 侧边栏 | 13 条入口逐行显示/隐藏 + ↑↓ 调序 + 恢复默认，改动立刻作用到侧栏 |
| AI 接口 | 服务商三档芯片（OpenAI / 本地 Ollama / 自定义）+ 地址 / Key / 模型三个真文本框（`src/form.rs`，走系统输入法与剪贴板）；「测试连接」真发 `GET {base}/models`，结果回右下角。讲解语言仍标未接入 |
| 模型管理 | 本机没有识别模型，按官方行文留两行 + 说明 |
| 插件 | 仅保留「打开插件目录」（explorer 打开 `%LOCALAPPDATA%\myt-gpui\plugins`，只供查看/清理）；桌面版不加载第三方 JS 或插件包，已移除导入/重新加载/生成示例入口；8 个内置开关真接线 |
| 文字稿与字幕 | 官方五根 range 全部落地：字号 85–140%、行距 1.4–2.2、阅读宽度 560–1100、段间距 0–32、未读强度 15–80%，阅读页按值排版（有对照截图）；双语对照 / 实时字幕开关真接线；识别模型/自动翻译标未接入 |
| 外观与主题 | 12 张 `theme-card`（4 列，38px 色块 + 8px accent 条），点击即换主题/包；下方三块自定义主题：CSS 变量覆盖（真改色板，立刻重绘）、HTML 区块（首页底部，去标签成段落）、区域覆盖 JSON（`home.kicker` / `home.title` / `catalog.order`） |
| 订阅自动化 | 刷新间隔 8 档 + 立即刷新（重读 catalog，把新增集塞进收件箱） |
| RSS 与订阅 | 订阅清单 + 添加 RSS（开官方浮层）；OPML 导入按 feed/节目名匹配订阅、导出写真实 `https://lzoreal.github.io/MyTranscript/<feed>`；网络代理填 `http://host:port` 立刻作用到音频拉流；健康检查仍标未接入 |
| 数据管理 | 导出 JSON（写 `%LOCALAPPDATA%\myt-gpui\export.json`）、导入 JSON（文件对话框 → 反序列化 → `restore()`）、清除本地数据（删档并清内存）均真做 |
| 关于 | 四行 kv + 说明 |

## 还没做到 / 做不到（诚实清单）

- **CJK 衬线标题**：已按 `Georgia, Songti SC` 的思路做回退（`ui::head_font`），汉字走 `SimSun`；
  字号/字重仍按桌面 1.5 缩放算，和真站 1440 下笔画的粗细会差一点。
- **非播控台主题的 dock 宽度**：真站底座 dock 是 `min(1040px, 100%-40)` 的居中条；这边按你定的偏好
  **保持右下角 360px 悬浮药丸**（位置不动），内部仍是封面 + 标题 + 播放键的精简版；
  播控台则完全照官方全宽直角条做（见上）。
- **主题包里的滤镜**：真站的 `backdrop-filter: blur()`、`mix-blend-mode`、`filter: grayscale/contrast`
  在 gpui 0.3 都没有。玻璃包用「半透明面板 + 冷光渐变」代替真模糊，监控包用「实图层扫描线 + 暗角」
  代替 CRT 滤镜，海报墙的纸纹与丝印网点没有做，只保留纸色、墨线与双色规则。
- **毛玻璃 / 移动端形态**：gpui 0.3 无 `backdrop-filter`；桌面端只做 1440×900 版式。
  Android 端是 `android/` 下的独立 Compose 薄壳（见 [`android/README.md`](android/README.md)），不属于桌面端范围。
- **首次出声 4–9 秒**：`symphonia` 解码 + `waveOut` 起流的固定开销；seek 期间解码线程阻塞约 6 秒，
  这段时间按 `→` 会被 tick 拉回旧进度。
- **键盘焦点**：只在根节点持有焦点时生效，点过搜索框后要先点别处。
- **无障碍**：桌面 gpui 版没有屏幕阅读器语义（无 accessibility role / aria / live region），只保证键盘快捷键与焦点；读屏无障碍以 Android 版（Compose semantics）为准。
- **变速是线性重采样**：不做音高校正（不变调就变音），0.75×–2× 用同一套相位连续的插值；
  超过这个区间听感会发闷，所以设置里只到 2×。
- **HTML 区块只取文本**：`<h1>–<h4>/<p>/<div>/<br>/<li>` 断段，其余标签剥掉、常见实体反转义，
  不渲染 `<img>`、内联样式与脚本。
- **CSS 覆盖只认变量**：`--bg/--panel/--panel2/--ink/--soft/--muted/--dim/--line/--line2/--accent/--accent2/--track/--nav`
  的 `#rgb/#rrggbb/#rrggbbaa`，其余选择器与属性没有 CSS 引擎可落。
- **真实封面图**：已接远端 artwork（`src/art.rs`：`ureq` 拉图 → 落 `%LOCALAPPDATA%\myt-gpui\art\<hash>.img`
  → `gpui::img` 解码），库/发现/首页/播放器/迷你条都优先画真图，取不到才回落渐变首字母。
  两个图床在本机始终不通（`storage.buzzsprout.com`、`pbcdn1.podbean.com`），现在会**按节目名去 Apple
  目录（iTunes Search）找同名节目的封面**（mzstatic 可直连）缓存到同一个 key——algorithms 与 taproot
  已拿到真封面，14/14 档全部为真图。下载按「一节目一线程」并发，原图床只等 8 秒就转镜像，
  不会被慢主机串行堵住。
- **IME 候选窗**：`EntityInputHandler` 五个方法已实现（`bounds_for_range` 按 canvas 记下的
  `field_rect` + 字体度量算光标矩形，`replace_and_mark_text_in_range` 支持组合态），
  但**没在真机中文输入法下验过候选窗落点**（本机桌面接管不可用）；
- **mobileOnly 三套包（celadon / glass-record / cover-tint）**：官方在桌面 1440 的
  `themes` 列表里根本不渲染这三张卡（`mobileOnly`），这边同样不出现——按官方规则这就是 1:1。

## 逐页 1:1 校对记录（2026-12-13 这一轮）

| 项 | 真站事实 | 现状 |
| --- | --- | --- |
| 窗口顶部白边 | Windows 上 gpui 让标题栏跟随系统外观，浅色系统 + 深色 App 就顶一条白带，Win11 还有 DWM 1px 描边 | `src/winchrome.rs`：`EnumWindows` 找自己的 HWND → `DWMWA_USE_IMMERSIVE_DARK_MODE` + `DWMWA_CAPTION_COLOR`（=主题 bg）+ `DWMWA_BORDER_COLOR=NONE`，`append` 时同色去重 |
| 动作按钮 `.btn` | `height:var(--ctl-h) 36px; padding:0 14px; border-radius:8px; font-size:12.5px; font-weight:700`；apple/spotify 覆盖成 999px 胶囊，news/plate 直角 | `ui::pill_button` 按此重写，圆角按 `Kind` 分支；库页「选择导入内置源」恢复 ghost、「＋ 添加播客」恢复 accent 实心 |
| 侧栏分组 | 工作台 = 首页 / 播客库 / 本地文件 / 下载管理 / 发现 / 电台 / 搜索；你的收听 = 收件箱 / 播放队列 / 收听历史 / 统计与回顾 / 收藏 / 笔记 / 收听模式 / 设置 | 拆成两组渲染（此前全在「工作台」，收听模式在两组各出现一次） |
| 播客库封面 | feed artwork | 真图 14/14；两个不通图床走 Apple 目录同名节目的封面兜底 |
| 在线搜索 | Apple 目录检索，结果带封面 + 订阅 | `feed.rs::itunes_search` + 搜索页结果列表（实测 SmartLess 等真结果） |
| OPML | 导入 / 导出 | `settings.rs::opml_import/opml_export`（rfd 对话框；`MYT_OPML_OUT` 可跳过对话框供脚本验收） |
| 播放器八枚芯片 | 原型 `playerCover()`：1× · 睡眠 · 章节 · 队列 · 译文 · 下载 · 分享 · 收藏，`h40/px14/r14/13px/500/gap7/icon18`，容器 gap8 | 一行排开、尺寸与原型一致（gpui 0.3 无横向滚动，去掉了 `flex_wrap`） |
| 统计页 | 3 张 `.stat` → 听最多的节目 → 最近 7 天（日行列表）→ 年度回顾（年份胶囊 + 3 卡 + 年度最常听 + 每月收听） | 整页按此重排；`fmt_hours` 照抄官方口径 |
| 播放器覆盖层 | 桌面站没有 `#pv-cover`（那是移动原型 390×844 的东西） | 按 1440 桌面版式落位；芯片几何对齐原型数值，未做像素叠图 |

### 已知坑（这一轮踩到的）

| 坑 | 规避 |
| --- | --- |
| 这套 CJK 字体下 ASCII 空格 / U+2009 / U+00A0 宽度全是 0：「最近 7 天」渲染成「最近7天」，「1.99% Invisible」粘连 | 独立文本节点 + `mx(4)`/`ml(4)` 拉开；序号与名字拆成两个 child |
| gpui 0.3 没有 `overflow_x_scroll` | 芯片行不放 wrap，按一行宽度排 |
| 大 feed 一次 `read_to_string` 必超时（The Daily 20.8MB） | `timeout_connect(10s)` + `timeout_read(20s)`，64KB 分块读到 4MB 停、截断也解析 |
| Megaphone 封面 URL 带 `&amp;`，直接下载 404 | `feed.rs::unescape` 反转义后再取 |
| `Saved.listen_log` 早期是 3 元组，序列化格式变过 | `#[serde(default, deserialize_with="log_entries")]` 兼容 3/4 元组 |

### 收尾补测（同日）

- 封面镜像兜底后实测：艺术缓存 27 张，`algorithms-data-structures-programs`（112,103 B）与
  `the-taproot-podcast`（36,847 B）都落盘；发现页与播客库 14 张卡片全部真封面。
- 统计页 final 截图：`c-stats.png`（播控台）、`c-stats-apple.png`（苹果播客浅色）；
  库页 `c-library.png`、首页 `c-home.png`、发现页 `b-discover2/3.png`。
- IME 候选窗仍只有单元测试级证据（`form::tests::edits_insert_replace_and_delete_at_caret`、
  `utf16_offsets_land_on_char_boundaries`），本机桌面接管不可用，没能在真输入法下看候选窗落点。

## 参考源：真 Windows 桌面壳（2026-12-13 起，不再用网站当基准）

网站（headless Edge 打开 `D:\MyTranscript\site`）漏掉了桌面壳自己画的三层东西，量出来的「1:1」是对网页版的：
① in-page 窗口标题栏（右上 ⓘ、主题胶囊、`− □ ×` 三颗自绘窗钮）；② `.sidebar` 右内距 132px 给它们让位；
③ 常驻底部播放条（96 = 36 当前句 + 60 mini-main）。

采集方式：
```powershell
# 1) 编译真壳（必须在仓库外 target，仓库内会踩 proc-macro2 os error 145）
cd D:\MyTranscript\apps\windows\src-tauri
$env:CARGO_TARGET_DIR='D:\tmp\myt-app-target'
(Get-Item build.rs).LastWriteTime = Get-Date
cargo build --bin mytranscript-desktop

# 2) 带调试口启动，CDP 9333
$env:WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS='--remote-debugging-port=9333'
Start-Process D:\tmp\myt-app-target\debug\mytranscript-desktop.exe

# 3) 量测 / 截图（视口钉死 CSS 像素，deviceScaleFactor=1）
node appshot.mjs D:\gpui-probe\real-home-1067.png --width 1067 --height 700 --route "#/home"
node dump-home.mjs 1067 700     # 首页结构树（class/rect/字号/内距）
node dump-dock.mjs 1067 700     # 底栏结构
```

真壳实测（1067×700，console 主题）：
- `.sidebar` 62 高、`padding 0 132 0 18`；窄屏 `.nav button` 41×62 / `padding 0 8` / 11px / `ls .66px`，宽屏才出 `CH 01…CH 15`；
- `.topbar` 44 高、`padding 0 22`；面包屑 11px、`ls 2.2px`，console 下 `.search-global{display:none}`；
- `#page-home` 上内距 26，`ledger-mast` 48 高（`padding 0 22`，两行 11px，字距 2.42 / 3.74）；
- 左列 676（继续收听 632×186：封面 329 + 文本 302 `padding 52 20 18`，标题 24px `ls -.48`，播放键 42 在 `right19/bottom18`）；
- 右列固定 392，`最近更新` 行 54 高 / `padding 8 16` / 标题 12.5px / 副标 12px `ls .96`（时间码 `00:42:28`）；
- 底栏 96 = 36（当前句 11px）+ 60（`padding 8 22`、gap 16、封面 46、标题 12.5/600、控制 30/36/30 gap4、轨 357、收起 28）。

对齐状态：外壳（62/44、窗钮三颗、主题胶囊）与首页（报头/双栏/继续收听/最近更新/推荐四列/底栏）已按上表重建；
未对齐：卡片封面暂用黑底 contain（真图仍有部分走 Apple 目录镜像）、`字幕中心` 导航缺一格、其余页面仍是旧结构。

## 播放页（真壳 `body.player-open`）—— 2026-12-13 实测

**先纠正一个方向性错误**：桌面壳的播放页**不是** `#pv-cover` 那种「大封面 + 八枚芯片」覆盖层。
`pv-*` 只存在于 `site/player-mobile.css` 与 `site/player/21-mobile-shell.js`（手机端原型 `playerCover()`）。
桌面点击底栏封面进入的是 `body.player-open`：通道条仍在（它在 `.app` 之外），下面压一条 44 阅读器条，
正文是逐句稿，底部是 95 的 dock。`body.player-open .app{display:none}`，`.reader/.dock/.coverframe` 才显示。

实测（1120×700，console）：

| 区块 | 几何 |
| --- | --- |
| 通道条 | y0..62（与其它页一致，player-open 时**不隐藏**） |
| 阅读器条 | y62..106，左「‹ 主页 / 剧集 / 笔记 / 精听」，右「● 精听刚才 + ⓘ − □ ×」 |
| 正文 | `.reader` 从 y114 起；`.transcript` 列宽 **760**（`padding 60 153.67 96`） |
| 单句 | `padding 16 0 16 26`；时间码 11px 在左 **65 列**（Consolas）；英文 **16px**，行距 **31**（单句 64 高、双句 95 高） |
| 当前句 | 左侧 2px 强调色竖条（距时间码左缘 −35）；已读词点亮，正在读的词加底色 + 2px 下划线 |
| dock | 95 = 时间轴 40（左时间 11px / 轨道 2px / 右总长）+ 主体 55（封面 46、标题 15/600、副标 10 `节目 · #N · YYYY/MM/DD 词级`、控制 32/54×36/32、芯片 逐词·倍速·EN、摘录、⋯） |

`src/player.rs::reader_full` 按上表实现（播控台走独立一屏：通道条 + 阅读器条 + 逐句稿 + dock），
芯片三个都接了真状态（逐句/逐词、1×/1.25×/1.5×/0.75×、EN/中英），摘录写收藏，⋯ 开工具浮层。

行距校准用像素探针 `rows.ps1`（按 x∈[380,900] 扫亮行）：
py16.5 时句距 64（真壳 64）、双句 95；时间码左缘与真壳一致（1120 宽下 206 / 正文 271）。

## 封面真图（art.rs 解码链路）

**问题**：`ui::cover` 之前是 `gpui::img(path)`，而 gpui 的默认 `AssetSource` 是 `impl AssetSource for ()`，`load()` 永远返回 `None`，所以即使 `%LOCALAPPDATA%\myt-gpui\art` 里已经有 27 张图，界面永远画渐变首字母。

**做法**
1. `art::bitmap(key)`：读盘 → `image::load_from_memory` → 缩到 320px → RGBA 转 BGRA → `RenderImage::new(vec![Frame::new(buf)])` → 缓存 `Arc<RenderImage>`；`ui::cover` 直接 `gpui::img(pic).object_fit(Cover)`。
2. 第一版把 3000×3000 原图在 UI 线程解，内存冲到 **954MB 且整窗黑屏**（库页几十张一起解）。
3. 现在按文件大小分流：>200KB 交给后台线程缩成 320px PNG 回写同一个 `.img`，`VERSION += 1` 让 shell 重绘；当帧先画渐变。库页正常出图，WS 101MB。

## 设置页（console）

- 页面加 `px 26 / pt 18 / pb 46`，标题不再贴 x=0。
- `.setting-row` 标题 13/600、行距 17，副标 11/15，行高 64（真壳 64，原 78）。
- 右侧控件改真壳形态：**单颗小按钮**（`1×` / `双语` / `未接入`），点一下换下一档；不再是一排 chip。
- 设置页同宽叠图总体差 **7.42/255**；剩余差主要在整页纵向偏移 ~20px 与真实数据不同。

## 发现页「在线搜索」（真检索，本轮落地）

真壳的在线搜索是去 Apple Podcasts 目录检索、结果可直接订阅；探针同样走真网络：

- `feed::run_search(term)`：后台线程调 `itunes_search`（`https://itunes.apple.com/search?media=podcast&entity=podcast&limit=12&term=…`，无需 key），把 `Hit` 映射成 `Rank`，顺手把前 8 张封面落盘（`art::fetch_one`），结果进 `SEARCH` 缓存 + `art::bump()` 重绘；同一词重复点会被 `SEARCH_BUSY` 挡掉。
- 输入框是真的：`Field::DiscQ` 进 `form::Field` 枚举，`f.inline()` 让它跳过设置页那种「标题 + 副标 + 分隔线」外壳，只出那颗 30 高的框 —— 点击落点、拖选、IME（`EntityInputHandler`）、长内容滚动跟随全都复用同一套实现。
- 结果行：44 封面（真图）+ 标题 13.5 + 作者 10.5 大写带字距，右侧「订阅」直接 `subscribe_feed` 真拉 feed 解析单集；已订阅的显示「已订阅」。
- 卡片头随 tab 变（`排行榜 / APPLE PODCASTS · 总榜 / 分类榜`、`在线搜索 / 目录检索`、`本站目录 / LOCAL CATALOG · 增强源`）。
- 验收开关：`MYT_DISCTAB=1 MYT_DISCQ=design` 启动即预填并真检索（`tools/snap.ps1 -Extra "MYT_DISCTAB=1;MYT_DISCQ=design"`）。

实测（2026-12-13）：`design` 返回 12 条，99% Invisible / Design Better / Design Matters 都带真封面；卡片 17 行结果可滚。

## 逐页叠图门禁 `gate.mjs`

`node tools/gate.mjs --reuse`（几秒）或 `node tools/gate.mjs`（重截，约 2 分钟）——16 页逐一截 1680×1050 → 缩 1120×700 → 对 `shots/*-1120.png` 求平均差，超阈值退出码 1，结果落 `out/gate/gate-report.json`。

阈值不是一刀切：普通页 16，播客库 60（内容数据不同会主导像素差：真壳 15 订阅 / 探针 14 订阅、封面内容完全不同）。

| 页 | 平均差 /255 | 页 | 平均差 /255 |
| --- | --- | --- | --- |
| 播客库 | 53.82（封面内容差异主导） | 电台 | 8.87 |
| 队列 | 10.87 | 本地文件 | 6.68 |
| 历史 | 10.25 | 下载管理 | 7.89 |
| 统计 | 9.30 | 收件箱 | 6.25 |
| 设置 | 7.24 | 收藏 | 5.48 |
| 发现 | 9.25 | 笔记 | 6.43 |
| 收听模式 | 10.17 | 搜索 | 7.97 |
| 播放/阅读 | 10.34 | 单集 | 11.21 |

## 本轮其它对齐

- **默认全订阅**：真壳首次启动就是全部内置节目都已订阅（15 张卡），探针改为 `catalog.shows` 全量入 `subscribed`（原来只取前 3 个），库页订阅数 3 → 14。
- **`.card` 直角**：`pages::card_shell` 在 console 主题下 `radius 0`（真壳实测 `.card` r=0），其它主题保持 8。
- **播放页不高亮导航**：真壳 `body.player-open` 时通道条在但没有高亮格（播放页不是导航项），`nav_active` 对 `Page::Reader` 返回 false。
- **清掉临时计时打印**（`[T] catalog …` / `[T] first render …`）。
- **顶部白边**：像素实测我们首行 `(18,22,23)`、真壳 `(22,26,27)`，都不是白色；DWM 边框色已是 `COLOR_NONE`，标题栏按主题染色。

## 本轮补齐（2026-12-13 第二波）

- **统计「最近 7 天」改成日行**：与真壳 `.stat-bar` 同构 —— 行 `padding 8 0`、行间 0.67px 线（最后一行没有）、
  左侧 `周一…周日` 12.5、右侧 `b` 11 muted（`5 分钟 · 1 集` / `—`），有收听的才画 5px track。
  滚动到该卡实测：`周一 — / 周二 — / … / 周五 10 分钟 · 1 集`，排版与真壳一致。
- **单集页 console 重画**：按真壳 `#/podcast/<slug>` 的 `.detail-hero` 骨架 —— 页头 78（`EPISODE` 11/800 带字距、
  剧名 26 衬线、副标 `date · 时长 · 词级双语`）+ 右侧 36 高 ghost `‹ 播客库`；hero 卡 1068 宽 / pad 22 /
  封面 150 / 元信息 11 mono / 标题 24 衬线 / 摘要 598 宽 / 操作条 36；章节 42 行、文字稿 6 句。
  叠图从 11.21 降到 **9.56**。
- **设置两行真接入**：「实时字幕提前量」变成 `0 秒 / 30 秒 / 1 分钟 / 2 分钟` 的取值行（真壳默认 1 分钟），
  值真的生效：阅读页当前句按 `elapsed + advance_secs` 取，高亮跑在播放前面；「单流播放」是真开关，
  打开时下载提示改「单流：仅音轨」。两行都不再标「未接入」。
- **导航去掉「字幕中心」**：真壳 console 条带最后一格是设置（`#/subtitles` 会回落首页），
  `shown.push(("text","字幕中心",Page::Reader))` 已删；播放页仍从播放器进入。
- **dock 芯片几何对齐**：`逐词 / 1× / EN` 走 `.dockquickbtn`（11px、padding 0 8、边 `#212728` = line2），
  `✂ 摘录` 走 `.btn.ghost.dst-dock`（12px、padding 0 14、边 `#2b3132` = line），控件 32、播放键 54×36。

## 本轮补齐（2026-12-13 第三波：按真壳功能逐项接线）

这一轮不再只对几何，按真壳的控件清单（`audit.mjs`）把「画了但没接」的地方逐个接上：

- **「选择导入内置源」真清单**（库页 / 发现页同一浮层 `Sheet::Builtin`）：14 档内置节目逐行封面 + 名称 +
  `集数 · 分类`，右侧「导入 / 已订阅」点一下真并入/移出订阅（同一份 `subscribed`），底部「全部导入」；
  原先四处 `toast("内置源共 14 个节目…")` 全删。浮层内是真 feed 封面（`art::cover` 解码链路）。
- **节目页 `Page::Show`**（真壳 `#/podcast/<slug>`）：库卡点击、「管理中 / 打开」都进这一页。骨架 =
  `PODCAST` 页头 + `‹ 播客库`、hero 卡（150 封面、`分类 · 集数 · 文字稿` mono、24 衬线标题、摘要、
  `▶ 播放最新 / 加入队列 / 管理中`）、`全部单集` 列表（日期 / 标题 / 时长 / ▶，行可点播）。
  导航仍高亮「播客库」。
- **电台页真接目录**（`feed::radio_{top,country,tag,search}_url` + `AppState::radio_load`）：
  桌面端与 Android 共用仓库根 `assets/radio/catalog_seed.json`（37,444 台去重种子：COOL Radio / radio-browser / deroverda / IPRD / SomaFM，HTTP/HTTPS 均可），并由自研离线分类器 `android/scripts/radio-classify.py` 按 `assets/radio/taxonomy.json`（9 个一级分类 / 146 个二级分类）写回 `categories` / `subcategories` / 中文展示 `tags`，按分类/标签本地筛选并每页限制 48 条；仅当种子缺失时才回落在线 radio-browser。种子重建脚本已自动串接分类器，并在 `taxonomy.json` 写入 `seed_sha256`，Android 缓存据此做版本校验、离线种子秒开与后台在线刷新（详见 `android/README.md` 第四十节）。
  - 「精选」= topclick 24；「本地」= `countrycode=CN`；「分类」= 20 个分类/二级标签行（新闻/音乐/谈话/体育/文化/生活/宗教/娱乐/少儿 + 流行/爵士/古典/摇滚/电子/华语/热歌/怀旧/舞曲/民谣/世界音乐），
    点 tag 精确匹配一级/二级分类；「收藏」/「我的电台」读持久化列表；
  - 右上搜索药丸 → `Sheet::RadioQ` 真检索 `stations/search?name=`，标题变「搜索「jazz」」；
  - 每张卡变成可点播放（`tune_any` 真起流，迷你条显示台名）+ 右侧 ☆ 收藏（`state.json` 里持久化）；
  - 「我的电台」空态给「＋ 添加直播流」→ `Sheet::AddStation`（填 http(s) 流地址，保存后出现在该 tab）。
- **收听模式页重画**（真壳 `#/listening` 结构）：`界面`（默认界面 / 简洁驾驶两张预览卡）、
  `播完行为`（播完即停 / 连续播放 / 节目电台，落 `cont_mode` 且联动 `auto_next`）、
  `睡眠定时`（15/30/45/60 分钟 / 本集结束 / 关闭）、`播放队列`（行内 ▶ / ✕ 真生效）、底部「去播客库」。
- **搜索页索引真建**：新增 `AppState::indexed`，「已索引 N 集」不再写死 `episodes.len()`；
  「索引当前节目 / 索引全部订阅 / 清空索引」三键接线；打开过的单集（磁盘缓存或后台拉到词级稿）自动进索引；
  「当前文字稿 / 文字稿库」两个 scope 真按 `cues.en / cues.zh` 全文过滤；结果里的节目行可点进节目页。
- **历史行 ▶**、「笔记」「本地文件」行本来就是整行委托，复查确认不是死键（`deadkeys2.py` 现在只剩
  `scroller` / `rdx-scroll` 两个滚动容器）。

叠图门禁 16 页全绿（library 53.87 / listening 13.20 / 其余 5–11）。

## 本轮补齐（2026-12-13 第四波：功能复核 + 首页/节目页重画）

- **首页 `#/home` 按真壳重画**：`继续收听` 的 `pod-art` 改成 329×185 真封面铺满（新增 `ui::cover_box`，去掉了压在左上角的 34px 大字母）；
  删掉自造的「推荐播客」单行块，补上真壳的 `div.pod-grid`（676 宽 4 列、卡 169×209、封面 132、名称 11px 两行），点卡进节目页。
- **节目页 `#/podcast/<slug>` 按真壳重画**：`BUILT-IN SHOW / 大标题 / N 集 · 双语词级文字稿 / ‹ 返回首页`；
  hero 卡（左侧 3px 强调条 + 170 封面 + `内容增强 Feed 本站 N 集` + 简介 3 行 + 展开简介 + ▶ 播放最新 + 已订阅·退订）；
  左「单集」卡（最近 20/3038 集 + 加载全部单集 + 全部/未听/已听/收藏/离线 五个筛选 + 行内 ▶/＋），右「节目资料」卡（类型 / Feed / 文字稿）。
  叠图 24.52 → 12.79。
- **精听四步是真浮层**（原来只有一句 toast）：`Sheet::Intensive`，进度 x/4 + 四步（听大意 / 看文字 / 跟读 ×3 / 复述写笔记）+
  清空进度 + 复述输入框 + 保存为笔记；第 3 步真的把当前句连播 3 遍（`repeat_cue` 用 seek 回句首，不靠 UI 假装）；
  进度按 episode id 存进 `state.json` 的 `intensive` 字段。
- **分享浮层三项改成真动作**（原来三行都只弹「已就绪」）：复制单集链接（`cmd /C clip` 真进剪贴板）、
  导出双语文字稿（按 `doc.cues` 写 SRT 到 `%LOCALAPPDATA%\myt-gpui\export\<slug>-<id>.srt`，带中英两行）、
  分享当前句（取正在播的那条 cue，带 `mm:ss` 时间戳）。下载浮层也去掉了「第一行假装已下载」。
- **阅读页底栏对齐真壳 dock**：去掉真壳没有的上一集 / 下一集两颗键，`-15″ / +30″` 补上小字标签
  （真壳是图标 + 等宽小字，不是纯圆钮）；叠图 10.13 → 9.96。
- **门禁加入首页与节目页**：`gate.mjs` 现在 18 页（home 25.90 / show 12.79 / 其余不变），全部在阈值内。

## 仍与真壳有差（如实记录）

1. **手机端 `#pv-cover` 的八枚芯片**不在桌面壳里：桌面真壳的播放页是 `body.player-open`（通道条 + 阅读器条 + dock），
   探针按桌面真壳实现：点单集直接进阅读页（`Page::Reader`），不再弹覆盖层；
   八芯片覆盖层只保留在 `MYT_PLAYER` / `MYT_KEEP_OVERLAY` 下做设计比对，没有桌面基准可叠。
2. **IME 候选窗**是 Windows 系统窗，gpui 只接管 preedit 文本（`EntityInputHandler` 已实现 6 个回调 + marked range），
   候选框的位置/样式不受应用控制。
3. **库页叠图 53.87** 由内容主导：真壳 15 个订阅（封面各不相同）、探针 14 个内置节目；
   卡片几何（336 宽 / 312 封面 / pad 11 / gap 12）与真壳一致。
4. **非 console 主题的发现页 / 电台页已接真数据**：电台页直接复用 `radio_console` 的数据层
   （精选 / 本地 / 分类 / 搜索 / 收藏 / 自建台，全部走 radio-browser，样式由 palette 决定）；
   发现页的「在线搜索」换成真输入框 + `feed::run_search`（Apple 目录）+ 结果行可订阅。
5. **广告区间 ADSCAN**：跳过广告 / 跳过级别 / 跳过广告章节三项按真壳位置挪进「插件」pane 的 ADSCAN 卡，
   播放设置里不再出现（真壳播放设置只有 7 行）。**模型下载/删除**留在真壳里做：模型管理面板读的是 `C:\ProgramData\MyTranscript\models` 真目录
   （本机 4 个：en-mini / en-standard / punct-en / whisper-base-en，含大小与「使用中」），
   能给「打开目录 / 设为实时」，但不做删除，免得动到真壳正在用的模型。
6. **音频图分析类开关**（跳过静音 / 响度均衡）在真壳播放设置里不存在，探针已把这两行从播放设置删掉；
   跳过广告 / 跳过级别 / 跳过广告章节保留（真壳 `prefs` 里有同名键，实现在探针里）。

## 响应式（窄窗不裁切）

- 页面容器宽度从「写死 px」改成 `w_full().max_w(设计宽)`，并按 `视口 - 侧栏(220 或浮岛 228) - 52(页内距)`
  收口；设计宽只是上限，窗口更窄就跟着缩。
- 实测：1440 / 1120 / 900 三档全部不裁；720 内容卡已收进窗口（侧栏仍占 200，属已知限制），
  建议最小窗口 **900×640**；600 档报头右侧信息块与「最近更新」行仍会溢出（已知，未做更窄的版式重排）。
- 三列首页（通用 / 报纸）每列给了可读下限 + `flex_basis` 真实目标宽 + `flex_wrap`：
  1120 下三列并排（`继续收听 / 最近更新 / 推荐播客`），900 下第三列自动折到下一行。
- 影集首页的 716 海报改成 `flex_basis(716)` + `min_w(320)`，窄窗跟随容器收。
- 复验图：`g-news-ok2.png`（1120 报纸三列）、`g-narrow-news5.png`（900 报纸）、
  `g-glass-ok.png`（1120 玻璃三列）、`g-narrow-home9.png`（900 玻璃两行）。

## 设置页对齐（本批）

- 「模型管理」pane 改成真目录列表：4 个真模型 + 大小 + 使用中标记 + 打开目录 + 设为实时（写 `asr_model` 并存档）。
- 「文字稿与字幕」的「识别模型」行显示「本机 N 个」并直达模型管理；「自动翻译」改成真开关（写 `translate_auto`）。
- 「模块开关」7 个播放器模块全部可切（真壳没有「AI 学英语」这一行，已移除）。
- 「播放设置」删掉真壳没有的「跳过静音（实验）」「响度均衡（实验）」，剩 6 行 + 跳过广告组。
- OPML 导入 / 导出本来就是 `rfd::FileDialog` 真对话框（此前 README 第 6 条结论有误，已更正）。

## 全量 1:1 对照（2026-12-13）

- 18 个页面 + 设置 13 个 pane 全部有真壳 1120×700 参考图并进了 `gate.mjs`，连同浮层与裁切共 **43 项**（2026-12-15 补进睡眠/分享/工具/精听四条），当前全绿；
  明细与逐项数值见 `COMPARE-1TO1.md`。
- 设置页补齐每个 pane 顶部的 15px 粗体标题（真壳有、我们原来没有），并删掉头部多余的
  `LOCAL · 无账号 · 数据留在本机`。
- 「外观与主题」按真壳重画：4 列等宽卡（1120 下 196）、卡底色取该主题自身 `--bg`、
  `竖栏档 + 主名` 同行小字、第 13 张 `＋ 存为自定义主题`、表单 6 个字段 + 7 个按钮全部真动作
  （导入/导出主题走 rfd，复制配置走剪贴板），文本框高对齐 150px。
- 持久化新增 `theme_name / theme_mobile / skeleton`（`serde(default)`，旧存档平滑升级）。
- 阅读页 5 个浮层（章节 / 工具 / 睡眠 / 分享 / 精听）已抓参考图并叠图，12.2–14.8。
- 尚未逐像素：队列/倍速/下载/内置源/电台搜索/关联节目/添加电台 7 个浮层、设置 pane 的滚动下半屏、
  主题包在 ≤720 窄窗的列数。

### 本轮补齐（2026-12-13 第二轮）

- 修掉播控台/设置页的**双重内缩**：这两类页面自己画 `padding:26px`，`page_body` 又扣 52，
  1120 下内容只有 1016（真壳 1068）。修完 library 58.09 → 53.86，电台恢复四列。
- **600 逻辑宽首页**改为真壳的单列堆叠（封面整宽 + 标题下移 + 最近更新折到下方），不再压字。
- 「外观与主题」按真壳实测再校：卡 196×75、内距 8、预览 31 高 + 主题包卡专属 `panel2` 侧块、
  accent 5 高、`竖栏档` 与主名同行、网格行距 14，20.82 → 16.24；滚到底与真壳叠图 7.07。
- 电台搜索从「点开浮层的假胶囊」改成**真输入框**（`#radioQuery` 同形态，可打字检索）；
  「我的电台」改内联表单（台名 + 地址 + 加进我的电台），删掉添加直播流浮层入口。
- 播放工具瓦片去掉真壳没有的「播放速度」。

仍非 1:1（见 `COMPARE-1TO1.md` 第五节）：播放工具真壳是右侧抽屉 11 项、封面远端 artwork、
在线搜索 / OPML 文件对话框、IME 候选窗、顶栏「字幕中心」页签、主题缩略图仍为示意块。

### 第三轮（2026-12-13）

- 「更多」改成真壳那套**右上抽屉**：386 宽、四段（播放 / 视图 / 学习与 AI / 声音与识别）、双列 171×35
  瓦片，菜单项全部接真动作（打开播放器 / 章节 / 队列 / 睡眠 / 阅读 / 设置 pane / 壁纸包 / 导出 SRT /
  分享 / 收藏句子）；抽屉区域单独叠图 9.77。
- 新增**字幕中心**页（`Page::Subs`，真壳 `#/plugin/subtitles/center`）：顶栏「设置」后补页签，
  页面按插件骨架画并接真数据（句数 / 词级时间点 / 双语状态 / 当前集），叠图 9.49，入 gate。
- 「收藏句子」落真数据：`cue_favs` 持久化 + 收藏页下半段列表 + 逐条移除。
- 电台搜索/我的电台改内联真控件（输入、表单），不再开浮层。
- 复核：封面 artwork、发现页在线搜索、OPML 导入导出**本来就是真接的**（art.rs / itunes_search / rfd），
  旧清单里那两条描述有误，已在 `COMPARE-1TO1.md` 第四节更正。
- gate 现 32 项（19 页 + 13 pane），全绿。



