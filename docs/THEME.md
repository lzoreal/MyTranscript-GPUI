# 主题平台（schema v1 / v2）

主题是一份声明式 `theme.json` 加可选的 `assets/` 目录；不执行任意 CSS / HTML / 脚本。
领域模型在 `crates/mt-core/src/theme/`（纯 `serde` / `serde_json`），桌面与 CLI 共用同一解析器。

## 文件结构

```json
{
  "schema": 2,
  "id": "night-study",
  "name": "夜读",
  "author": "",
  "readonly": false,
  "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
  "dark":  { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" },
  "style": {
    "radius": 10, "card_radius": 16, "border_width": 1, "shadow": 0.8,
    "blur": 0, "serif": true, "sharp": false,
    "font_ui": "Segoe UI", "font_body": "Georgia", "font_title": "Georgia", "font_mono": "Consolas",
    "card_background": { "asset": "card-nine", "slice": 24, "tile": true, "opacity": 1 }
  },
  "layout": {
    "shell": "top",
    "home": "editorial", "library": "list", "player": "stage",
    "transcript": "paper", "settings": "cards",
    "home_modules": ["hero", "search", "continue", "latest", "shows", "picks"],
    "library_modules": ["search", "tabs", "groups", "shows", "episodes"]
  },
  "assets": [
    { "id": "paper-bg", "kind": "image", "path": "backgrounds/paper.jpg" },
    { "id": "body-font", "kind": "font", "path": "fonts/body.ttf" }
  ],
  "background": {
    "light": { "asset": "paper-bg", "fit": "cover", "opacity": 1, "blur": 0, "dim": 0.1 }
  },
  "effects": { "background": "glow", "intensity": 0.4, "cover_glow": true },
  "recipes": {
    "card": { "surface": "panel", "border": "panel2", "radius": 14, "padding": 12, "font": "body" },
    "button": { "surface": "accent", "text": "panel", "radius": 12 }
  },
  "player_style": {
    "archetype": "vinyl", "cover": "disc",
    "controls": ["prev", "play", "next", "like"],
    "progress": "waveform", "palette": "cover",
    "background": "asset", "background_asset": "paper-bg"
  },
  "lyric_style": {
    "layout": "focus", "align": "center", "font_asset": "body-font",
    "highlight": "word_sweep", "effect": "snow", "effect_intensity": 0.6,
    "sizes": { "current": 1.2, "other": 1.0 }
  }
}
```

- `light` / `dark` 至少给一套；每套只需 `bg`、`panel`、`ink`、`accent`，其余令牌由解析器派生。
- 颜色支持 `#rgb` / `#rrggbb` / `#rrggbbaa`；对比度不足会给出警告但不阻断。
- `readonly: true` 为作者只读：导入后本地库拒绝覆盖、编辑、删除、资源写删与未引用清理（复制副本时清除标记）。
- `assets` 的 `path` 是相对主题包 `assets/` 的正斜杠路径，不能是绝对路径或包含 `..`。
- `background.*.asset` 与 `style.card_background.asset` 只能引用 `kind=image` 的资源。
- `effects.background`：`none | glow | scanlines | grain | ripple`；`intensity` 为 `0..1`。
- `recipes` 允许的插槽：`panel card button chip input nav dock overlay badge tab`；字段可取
  `surface/border/text`（`bg panel panel2 accent accent2 nav track transparent`）、`radius`、
  `border_width`、`shadow`、`blur`、`padding`、`font`（`ui body title mono`）。

## schema v2：播放器与歌词局部样式

`schema: 2` 在 v1 全部字段之上新增两个可选顶层对象，均为受约束枚举/数值与同包资源引用，
不含任意 CSS/HTML/脚本；缺省时与 v1 行为一致。`schema: 1` 继续接受且不得携带这两个字段
（校验报错）；新建主题默认写 `schema: 2`。目录主题包 `manifest.json` 的 `schema` 独立为
`1`，不随主题 schema 升级。

- `player_style`（均可省略）：
  - `archetype`：`cover | vinyl | poster | minimal`（默认 `cover`）
  - `cover`：`square | circle | disc | hidden`（默认 `square`）
  - `controls`：`prev | play | next | shuffle | repeat | like | queue` 的有序数组，非空、不重复、
    必须含 `play`（默认 `["prev", "play", "next"]`）
  - `progress`：`line | waveform | segmented | hidden`（默认 `line`）
  - `palette`：`theme | cover`（默认 `theme`；`cover` 从当前封面取色，仍受高对比/E-Ink 护栏约束）
  - `background`：`theme | cover_blur | asset`（默认 `theme`）；`asset` 时 `background_asset`
    必须引用 `kind=image` 资源
- `lyric_style`（均可省略）：
  - `layout`：`scroll | focus | split | paper`（默认 `scroll`）
  - `align`：`center | left`（默认 `center`）
  - `font_asset`：引用 `kind=font` 资源 id
  - `highlight`：`line | word | word_sweep | gradient`（默认 `line`）
  - `effect`：`none | glow | snow | sand | ripple | wave`（默认 `none`）；`effect_intensity` 为
    `0..1`（默认 `0.5`）
  - `sizes.current` / `sizes.other`：当前句与其余行字号倍数，`0.5..2.5`
    （默认 `1.15` / `1.0`）

v2 字段只描述播放器/歌词局部样式；颜色仍走主题令牌/Recipe，整页背景特效仍由
`effects`/`background` 控制。解析结果 `ResolvedTheme.player_style` / `lyric_style` 仅在
主题声明了对应对象时输出（v1 解析 JSON 形状不变）。Android 的 `ThemeEditorJson`
初始值/回写路径已包含这些字段，编辑旧字段时原样保留；`lyric_style.layout` 与页面骨架
`layout.transcript` 相互独立。

Android 渲染消费（未声明 v2 时保持原版式不变）：
- 播放页：`player_style.archetype` 覆盖主题骨架与用户播放样式（`cover→Apple`、
  `vinyl→圆封面`、`poster→沉浸`、`minimal→经典`）；`cover` 覆盖封面形状或隐藏；
  `progress` 切换线性/波浪/分段/隐藏进度条；`controls` 按声明顺序与成员替换各骨架的
  原生播控行（`prev/play/next/shuffle/repeat/like/queue`，未声明项不渲染，`repeat` 走
  当前句复读、`like` 走喜欢开关、`shuffle` 接线随机播放）；`palette=cover` 在播放/文字稿
  等沉浸视图从当前封面取色（不受用户动态取色开关影响，仅受高对比/E-Ink 约束）；
  `background=asset` 用 `background_asset` 图片、`cover_blur` 用当前封面模糊 + 主题表面
  薄纱作整屏背景，Apple/沉浸骨架不再叠自己的不透明封面色。
- 歌词：`layout=focus` 进入专注歌词，`scroll/split/paper` 保持跟随并调整行距；
  `align` 控制对齐（居中时隐藏时间列）；`font_asset` 按资源 id 加载单独字体；
  `highlight=word/word_sweep` 启用逐词高亮、`gradient` 以强调色高亮当前行；
  `effect` 叠加歌词局部特效，`sizes` 缩放当前句/其余行字号。
- 无障碍优先：高对比/E-Ink 强制 `palette=theme` 并关闭歌词特效与渐变高亮；
  E-Ink 再关闭 `background=asset` 背景图与 `cover_blur`。

## 页面骨架

- `layout.shell`：`side`（左侧栏）或 `top`（顶部导航）。
- `home`：`ledger editorial shelf console spotlight terminal glass`；`ledger` 按
  `layout.home_modules` 顺序渲染 `hero search continue latest shows picks`。
- `library`：`grid list console spotlight terminal glass`；`grid` 按
  `layout.library_modules` 顺序渲染 `search tabs groups shows episodes`。
- `player`：`dock stage split minimal`；非 `dock` 时播放器作为独立全屏层打开。
- `transcript`：`flow split focus paper`。
- `settings`：`sidebar tabs cards`。

## CLI（agent 闭环）

```powershell
$env:CARGO_TARGET_DIR='D:\gpui-target'
cargo build --bin theme
& D:\gpui-target\debug\theme.exe schema
& D:\gpui-target\debug\theme.exe validate out/theme.json
& D:\gpui-target\debug\theme.exe explain out/theme.json --mode dark
& D:\gpui-target\debug\theme.exe audit out/theme.json
& D:\gpui-target\debug\theme.exe fix out/theme.json --out out/theme-fixed.json
& D:\gpui-target\debug\theme.exe diff a.json b.json --mode light
& D:\gpui-target\debug\theme.exe preview out/theme.json --out out/theme-preview/night-study --eink --high-contrast
& D:\gpui-target\debug\theme.exe baseline --out out/theme-baselines
& D:\gpui-target\debug\theme.exe assets out/theme.json
& D:\gpui-target\debug\theme.exe bundle out/theme.json --out out/theme-bundles/night-study --readonly
& D:\gpui-target\debug\theme.exe bundle a.json b.json --archive out/themes.mytz --password secret --readonly --active a
& D:\gpui-target\debug\theme.exe unbundle out/themes.mytz --password secret --out out/theme-import
& D:\gpui-target\debug\theme.exe unbundle out/theme-bundles/night-study --out out/theme-import/night-study
& D:\gpui-target\debug\theme.exe resources "$env:LOCALAPPDATA\myt-gpui\themes" --cleanup
& D:\gpui-target\debug\theme.exe apply out/theme-bundles/night-study --dir "$env:LOCALAPPDATA\myt-gpui\themes"
& D:\gpui-target\debug\theme.exe rollback --dir "$env:LOCALAPPDATA\myt-gpui\themes"
& D:\gpui-target\debug\theme.exe presets
& D:\gpui-target\debug\theme.exe preset builtin-news --out out/news.json
```

- `preview` 生成 `matrix.svg`（五页灰度线框矩阵）、每页 SVG、`index.html`、`preview.json`，
  以及真实彩色 PNG：`preview-light.png` / `preview-dark.png`（可解析的模式各一张）与浅深拼图
  `collage.png` / 主预览 `preview.png`。PNG 使用解析后的令牌、骨架、背景资源与卡片材质绘制。
- `bundle` 生成 `theme.json`、`manifest.json`、`assets/` 与 `preview.png`（浅深都有时为拼图）；
  `assets` 列出声明资源、实际大小与 `sha256` 校验结果。
- `fix` 自动修正对比度警告（`ink`/`muted`/`accent` 对 `bg`、`on_accent` 对 `accent`），
  输出修正记录；不原地覆盖输入文件，`--out` 写出修正后的 `theme.json`。
- `baseline` 为 10 套内置预设生成 PNG 预览与 `manifest.json`（含哈希）；`cargo test --bin theme`
  内置 12 张基线哈希回归。
- `apply` 写 `<dir>/active.json` 与 `active.meta.json`，旧版本按时间压入 `<dir>/history/`；
  带资源时校验并复制到 `<dir>/assets/<theme-id>/<path>`，缺资源明确失败且不覆盖当前主题。
  资源声明若包含 `bytes` / `sha256`，导入、打包与 `apply` 都会核对实际文件，不符明确报错。
  目录默认取 `MYT_THEMES_DIR`，否则 `<MYT_STATE_DIR|LOCALAPPDATA>/myt-gpui/themes`。
- 桌面端在每个 tick 轮询 `active.json` 指纹变化实现热加载；设置页的「导入主题 / 导入主题包 /
  导出主题 / 导出主题包」与之共用同一套校验和资源复制。
- `bundle ... --archive` 导出多主题归档（`format: "myt-theme-archive"`，含 `themes[].spec` 与
  base64 `assets`、可选 `active`、`--readonly` 标记）；`--password` 包进加密信封
  （`format: "myt-theme-envelope"`，PBKDF2-HMAC-SHA256 60k 迭代派生 64 字节 AES/HMAC 密钥，
  AES-256-CTR + HMAC-SHA256，密码按 UTF-8 字节参与派生）。`unbundle` 自动识别单主题包、明文归档
  与加密信封；校验失败或密码错误不落盘。信封/归档格式定义在 `mt-core/theme/archive.rs`。
- `resources <themes-dir>` 统计声明资源、未引用声明与磁盘占用，`--cleanup` 移除未引用声明与
  未声明残留文件（跳过只读主题）。
- `presets` 列出 10 套内置主题（6 个基础 `Kind` + 4 个主题包 `Pack`）的只读预设；
  `src/theme/presets.rs` 内嵌 10 份 `ThemeSpec` 源数据，`Kind::palette` / `Palette::with_pack`
  由解析结果派生颜色并保留旧 `Kind` / `Pack` 标记，内置渲染像素不变。`preset <id> --out`
  可导出为模板 JSON。
- `preview` / `resolve` 支持 `--eink` 与 `--high-contrast` 无障碍开关；桌面设置页可开高对比、
  E-Ink 与 80%–160% 全局字体缩放（默认关闭时像素不变）。

## 兼容与迁移

- 旧单槽 `css_override` 在启动恢复（`AppState::restore_from`）时自动迁成主题库里的
  `legacy-css` 主题并清空旧字段；没有有效变量或当前已启用自定义主题时不迁移。
- 旧 `theme_pair.json` 启动时迁入主题库的 `light_pair` / `dark_pair`（内置引用 `kind|pack`
  或自定义主题 `theme:<id>`），随后移除旧文件；工具抽屉明暗快切优先读写主题库配对。
- 既有 `Saved.theme_library` 主题库继续用；当前激活自定义主题时 `Palette` 由
  `ThemeSpec::resolve(mode)` 得到，不再叠 `with_pack` / `apply_css`。
- 桌面设置页「我的主题」提供结构化可视化编辑器：字段路径来自
  `mt_core::theme::THEME_EDIT_FIELDS`（`apply_edit` / `edit_values`），保存时保留 `assets` /
  `recipes` 等未展示声明并走完整校验；旧 CSS / HTML / 区域 JSON 表单已移除，旧主题 JSON 导入会
  转为正式主题对象迁入主题库。桌面渲染已支持背景 `tile` / `blur` 与卡片九宫格 `slice` / `tile`。

## Android

Android 与桌面共用同一份 schema / 解析器，不另起一套主题格式：

- `crates/mt-mobile/src/theme.rs` 是纯 Rust 门面：`schema()` 输出 JSON Schema，
  `check()` 返回 id/name 与问题列表，`resolve(mode)` 返回与桌面一致的 `ResolvedTheme`；
- JNI 入口 `nativeThemeSchema` / `nativeThemeCheck` / `nativeThemeResolve` 经
  `libmt_mobile_jni.so` 暴露给 `com.myt.cover.rust.RustCore`（`themeSchema` / `themeCheck` /
  `themeResolve`）；
- Kotlin 消费入口是 `com.myt.cover.theme.schema.ThemeSchema`：
  `schemaJson()` / `check()` / `validate()` / `resolveRaw()` / `resolve()`（`SCHEMA_VERSION = 2`，
  同时接受 schema 1 与 2；JSON Schema 为 `theme-v2.json`）。
  内核不可用（JVM 单测、ABI 不符、JNI 失败）时回退 `ThemeSchemaKotlin`，校验规则、颜色派生、
  对比度警告与 `ResolvedTheme` JSON 形状与 `mt-core` 对齐，`RustSelfCheck` 在调试包做 parity；
- `ExpressiveThemePalettes.fromTheme(resolved)` / `fromJson(themeJson, mode)` 把解析后的颜色令牌
  映射到 `ExpressivePalette`（表现力主题色板），不引入第二套主题颜色事实来源。
- 主题库 `com.myt.cover.theme.store.ThemeStore` 把主题存到 `filesDir/themes/<id>/theme.json` +
  `assets/`，`SharedPreferences(myt_themes)` 保存激活 id。导入支持单文件 `theme.json` 或
  zip 主题包（根目录或单层目录里的 `theme.json` + `assets/`），校验 schema、声明资源齐全、
  声明的 `bytes` / `sha256` 与实际文件一致及路径安全；导出 JSON 或含 `theme.json` +
  `manifest.json` + `assets/` 的 zip 主题包。
- 设置页 → 外观 →「我的主题」提供导入主题 / 启用 / 停用 / 编辑 / 资源 / 分享预览 / 导出 JSON /
  导出主题包 / 删除；结构化编辑器由 `ThemeEditorJson` 映射 `THEME_EDIT_FIELDS` 并保留未展示声明，
  已包含 `player_style.*` 与 `lyric_style.*` 字段（在 schema 1 主题上写入 v2 字段会自动升到
  schema 2）；资源图库支持搜索、按大小/路径排序、SAF 导入、移除、未引用清理与主题库占用统计；
  「分享预览」用 `ThemeShareCard` 生成 1080×1920 竖版 PNG 并走系统分享。
  结构化编辑器顶部带实时缩略预览：草稿经 `ThemeEditorJson.apply` + `ThemeSchema.resolve` 即时解析，
  播放器缩略随 `player_style` 的封面形状/进度条/播控顺序变化，歌词缩略随对齐、高亮、特效与布局变化
  （`testTag`：`ex-theme-style-preview` / `ex-theme-preview-player` / `ex-theme-preview-lyric`）。
  激活主题时颜色、背景图、装饰特效与字体优先于封面动态取色。
- 独立局部样式槽位：`ThemeStore` 持久化 `playerStyleId` / `lyricStyleId`
  （`setStyleSlot(context, slot, themeId)`，传 null 恢复跟随当前主题），设置页「局部样式」
  只列出声明了对应 `player_style` / `lyric_style` 的已安装主题；`effectiveStyleTheme(slot)`
  返回来源主题及其自己的 `assetsId`。渲染时 `overlayExPlayerTheme` / `overlayExLyricTheme`
  把来源主题的局部样式与资源声明叠加到基础主题，颜色与页面骨架仍取当前主题，来源主题的
  图片/字体从来源主题 `assets/` 读取（`LocalExPlayerTheme` / `LocalExLyricTheme` 与对应
  `AssetsDir` 组合局部）；来源主题未声明该样式或已被删除时自动回落当前主题。
  分享当前激活主题时，`ThemeShareCard` 同步套用独立播放器/歌词样式槽位（底部 dock 按封面形状、
  进度条与播控数量绘制，声明了 `lyric_style` 时增加歌词条预览）；分享其他非当前主题不改用当前库槽位。
- 作者只读与桌面一致：`StoredTheme.readonly` 来自 `theme.json.readonly`，覆盖安装、编辑、删除、
  资源增删、未引用清理、同步合入均拒绝并保留原文；资源中心汇总 `resourceCenter` / `cleanupResources`
  在安装页展示并支持清理未引用资源。
- 多主题归档与会话互通：`ThemeStore.exportArchive` / `importArchive` 使用与桌面相同的
  `myt-theme-archive` / `myt-theme-envelope` 结构（PBKDF2-HMAC-SHA256 + AES-256-CTR + HMAC-SHA256，
  UTF-8 密码）；支持明文/加密、整包校验后落盘、`active` 自动激活与 `readonly` 标记保留。
  归档顶层可选的 `playerStyleId` / `lyricStyleId` 在导出时仅当槽位来源包含在导出主题内且确实声明
  对应样式才写入；导入时若携带则必须指向归档内声明了对应样式的主题，否则整包拒绝（不落盘）。
- 无障碍：`ExpressivePrefs` 持久化 `highContrast` / `eink` / `fontScale`（0.8–1.6）；
  `ExpressiveA11y.apply` 在解析后的 `ExpressivePalette` 上提高对比度、E-Ink 灰度化并关闭
  玻璃/背景图/装饰特效，字体缩放通过缩放 `LocalDensity.fontScale` 全局生效；设置页外观卡片
  提供「高对比度」「E-Ink 模式」开关与「界面字号」滑杆（80%–160%）。默认关闭时外观不变。
- 渲染扩展（`ExpressiveThemeRuntime.kt`）：
  - `background`：`cover` / `contain` / `stretch` / `tile`，支持 `opacity`、`dim`、`blur`；
  - `effects`：`glow` / `scanlines` / `grain` / `ripple`，关闭界面动效时隐藏；
  - `style`：`sharp` 与 `radius` / `card_radius` / `border_width` 覆盖卡片、面板、芯片等圆角与描边；
  - `recipes`：`panel` / `card` / `button` / `chip` 等插槽的表面、描边、文字角色、圆角、描边宽度与
    内边距覆盖（`panel`/`card` 覆盖玻璃面板与卡片，`button`/`chip` 覆盖芯片、设置页胶囊按钮与
    设置卡片）；
  - `style.card_background`：铺在卡片表面之上并按卡片形状裁剪，`exGlass` 按 slot（`card` / `panel`）
    以九宫格切片（`slice`）或平铺（`tile`）自绘，受 `opacity` 控制；
  - `assets` 中 `kind=font` 的字体文件（TTF/OTF 魔数校验）加载为界面字体族，无法解析时回退
    `style.serif` / `font_ui` 或默认 Poppins / 系统族；
  - `layout.home_modules` 可重排或显式展示首页模块；
  - 页面骨架映射：
    - 首页：`ledger` 保持现有首页，`editorial` / `shelf` / `console` / `spotlight` / `terminal` /
      `glass` 按预设重排模块并应用模块默认样式（用户非默认样式优先）；
    - 资料库：`list` / `console` / `terminal` 走列表，`spotlight` / `glass` 走网格（`grid` 保留
      用户列表/网格切换），`layout.library_modules` 控制搜索框与筛选芯片显隐；
    - 播放器：`stage` 走 Expressive，`split` 走 Classic，`minimal` 走 Circle（`dock` 保持用户偏好）；
    - 文字稿：`paper` / `split` 使用独立的纸页/分栏文字稿骨架，`focus` 强制专注模式；
    - 设置：`tabs` 用顶部分段分类，`cards` 展示全部设置卡片，`sidebar` 保持默认设置页。

### 同步元数据

同步快照（`SyncCodec` / `crates/mt-mobile/src/sync.rs` / `RustCore` 回退解码）在既有备份、
自动备份与 WebDAV 同步中额外携带：

- `themes`：自定义主题声明列表（`id` + `themeJson` + 可选 `assets`：`path` + `base64` 原始字节），
  输出按 `id` 排序，重复 id 后者覆盖；旧快照缺省为空。
- `activeThemeId`：当前激活的自定义主题 id，可为 `null`。
- `playerStyleId` / `lyricStyleId`：独立播放器/歌词样式槽位来源主题 id，可为 `null`（跟随当前主题）。

合并时主题声明取本地与导入的并集，同 id 以导入文件为准；导入条目 `assets` 为空时保留本地资源
列表；激活 id 以导入文件有值为准，缺省保留本地。Android 合入后调用
`ThemeStore.applySyncThemes` 写入通过 schema 校验的主题声明与携带资源（base64 解码后按声明
`bytes`/`sha256` 校验，空/非法资源跳过，本地已有 `assets/` 保留，本地只读主题跳过覆盖）并切换
激活状态（激活 id 指向本地不存在主题时停用）；`ThemeStore.syncThemes` 导出时收集已落盘的声明资源。
槽位字段合并语义同激活 id（导入有值覆盖本地、缺省保留本地）；合入写入前校验来源主题存在且声明
对应 `player_style` / `lyric_style`，否则清空槽位回落跟随当前主题。

改完 JNI 后用 `tools/build-mobile-core.ps1` 重新交叉编译 `.so`，真机/模拟器才会走到新的 Rust 入口；
JVM 单测始终走 Kotlin 回退。主题库与渲染测试见
`ThemeStoreTest` / `ThemeSchemaTest` / `ThemeEditorJsonTest` / `ExpressiveThemeStyleTest` /
`ExpressiveThemeRuntimeTest` / `ExpressiveThemeLibraryUiTest` / `ExpressiveApplePlayerUiTest`，
同步元数据测试见 `SyncCodecTest` / `SyncPayloadTest` / `RustSelfCheck` 与 `mt-mobile` 的 `sync` 测试。
