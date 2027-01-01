# 主题 / 插件 Agent 开发指南

面向为 MyTranscript 创建主题、播放器样式、歌词样式或插件的 Agent。仓库约定：**默认 GitHub 仓库，镜像走 jsDelivr / fastly / raw.githubusercontent，也可在设置页改成任意 HTTPS 仓库根地址**；应用只展示目录中的预览卡/条目，用户点击后再下载并校验落盘。

## 1. 默认仓库与设置

| 仓库 | 默认地址 | 设置位置（Android） |
| --- | --- | --- |
| 主题 / 样式仓库 | `https://github.com/lzoreal/MyTranscript-Themes` | 设置 → 我的主题 → 主题仓库 |
| 插件仓库 | `https://github.com/lzoreal/MyTranscript-Plugins` | 设置 → 插件 → 插件仓库 |

- 地址必须为 `https://`，不接受凭据、query、fragment；GitHub 地址可带 `/tree/<branch>`（默认分支 `main`），`.git` 后缀会归一化掉。
- 留空保存会恢复默认 GitHub 仓库；切换仓库会清空当前目录缓存与预览缓存，已安装到本地的样式/插件保留。
- 目录缓存 6 小时；手动「刷新」强制联网。网络失败时保留已有目录，不阻塞已有内容使用。
- 单条目录数据非法只跳过该条，不影响其它条目；同名 `id` 只保留第一条。

## 2. 主题 / 样式仓库

### 2.1 目录结构

```
catalog.json
previews/<kind>/<id>.webp.json    预览图（{"schema":1,"mime":"image/webp","data":"<base64>"}）
packages/player/<id>.json         播放页样式包
packages/lyric/<id>.json          歌词样式包
packages/theme/<id>.json 或 .zip  主题包（theme.json，schema v2）
```

### 2.2 `catalog.json`（schema=1）

```json
{
  "schema": 1,
  "updated_at": "2026-12-31T00:00:00Z",
  "items": [
    {
      "kind": "player",
      "id": "circle",
      "name": "圆封面",
      "author": "MyTranscript",
      "version": 1,
      "preview": "previews/player/circle.webp.json",
      "download": "packages/player/circle.json",
      "size": 123,
      "sha256": "<64 位十六进制>"
    }
  ]
}
```

- `kind` 只允许 `player | lyric | theme`；`id` 小写字母/数字/`_`/`-`，不含路径分隔符或 `..`。
- `preview` / `download` 必须是仓库内相对路径（正斜杠、不以 `/` 开头、不含 `..` 或 `\\`）。
- `version` 为正整数，用于预览缓存 key；改包内容必须同时把 `sha256`（以及建议的 `version`）更新。
- 下载后客户端会校验 `size`（若提供）和 `sha256`，不匹配即拒绝应用并保留原选择。

### 2.3 样式包与主题包

- 播放页样式包：`{"schema":1,"kind":"player","id":"<id>","name":"...","style":"apple|circle|immersive|classic|expressive", ...可选 player_style}`；`player_style` 字段约束见 `docs/THEME.md` 的 schema v2。
- 歌词样式包：`{"schema":1,"kind":"lyric","id":"<id>","name":"...","style":"classic|circle|expressive|immersive|...","follow_player":false, ...可选 lyric_style}`；`follow_player=true` 时等价跟随播放页样式。
- 主题包：`theme.json` 遵循 `docs/THEME.md` 的 schema v2（`light`/`dark` 至少一套，含 `bg/panel/ink/accent`；资源引用放在包内并通过 `assets` 声明）。主题只允许声明式颜色/几何/资源/枚举效果，**不得尝试写入 CSS/HTML/JS**。
- 面向用户只保留预览卡上的名称/作者/版本；不要在包内或界面文案里塞教程、口号。

### 2.4 生成与发布

```powershell
python android/scripts/gen_theme_gallery.py
python android/scripts/publish_theme_gallery.py --owner lzoreal --repo MyTranscript-Themes
```

发布脚本通过本机 `git credential` 读取 GitHub 令牌，用 Git Data API 提交 `catalog.json` / 预览图 / 样式包 / 主题包，并在发布后清理 jsDelivr 缓存。

## 3. 插件仓库

### 3.1 目录结构

```
catalog.json
packages/<id>.zip        插件包（根目录含 manifest.json 及入口脚本/资源）
previews/<id>.webp       可选预览图（当前客户端不强制展示）
```

### 3.2 `catalog.json`（schema=1）

```json
{
  "schema": 1,
  "updated_at": "2026-12-31T00:00:00Z",
  "items": [
    {
      "id": "music-home",
      "name": "音乐首页",
      "version": "0.8.0",
      "author": "MyTranscript",
      "description": "网易云 / QQ 音乐登录歌单，并整合 Internet Archive 免费音频检索播放。",
      "download": "packages/music-home.zip",
      "preview": "",
      "size": 25000,
      "sha256": "<64 位十六进制>"
    }
  ]
}
```

- `id` 必须匹配 `^[a-z0-9][a-z0-9_-]{0,63}$`，同一目录内去重。
- `download` 必须是仓库内相对路径且以 `.zip` 结尾；`sha256` 若填写必须为 64 位十六进制。
- 列表只负责展示与下载；插件真实权限、运行时与入口以 zip 内 `manifest.json` 为准。

### 3.3 插件包与清单

- zip 根目录直接放 `manifest.json`（Android `installZip` 不接受外层多套一层目录）；`runtime=quickjs` 时 `entry` 指向的脚本必须存在且在包内。
- 清单示例与字段约束见 `docs/plugin-platform-design.md` 与 `assets/plugin-samples/*/manifest.json`：
  - `manifestVersion: 1`、`id`、`name`、`version`、`apiVersion: "1"`、`runtime`、`permissions`；
  - QuickJS 插件用 `entry`（如 `main.mjs`）；声明式音源用 `audioSource` 且不能有 `entry`。向宿主提供 `MediaProvider` 能力时使用 `provides: ["media.home"]`，脚本通过 `providers.register("media.home", ...)` 注册实现，宿主只调用 `<role>.<method>` 命名空间内的已声明方法。
  - 默认仓库只发布整合后的 `music-home`（清单 `provides: ["media.home"]`）：一个包同时注册 `media.home.*`（网易云 / QQ 音乐）与 `sources`（Internet Archive 免费音频，含「免费音频」平台入口与 `archive` 曲目直链解析）；不再单独发布 `archive-audio`。`media.home.search` 额外支持 `provider = "all"`，供宿主全局搜索并行聚合网易云、QQ 音乐与免费音频结果，并同时返回 `artists`（歌手）与 `albums`（专辑）数组（单来源失败不影响其他来源）；`media.home.artistTracks` / `media.home.albumTracks` 按 `provider + id` 返回歌手热门歌曲或专辑曲目。
  - 权限必须最小化：音源类通常只需要 `audio.music` 或 `audio.audiobook`、`network.http`；用到宿主能力再申请对应权限。
- 安装流程：用户在插件仓库点「安装」→ 客户端下载并校验 `size` / `sha256` → 调插件宿主 `installZip` 安装 → 用户在「已安装插件」中启用并授予权限（权限在启用时确认）。
- 安全边界：插件运行在独立 `:plugin_host` 进程的 QuickJS/声明式宿主内；仓库仅提供包，不执行目录里的任何内容；不要把令牌、私钥或用户数据写进插件包。
- 桌面端 / Android 均**不再提供外部音源文件直接导入入口，也不再内置或单独管理音源**；播放音源全部来自插件管理里启用的插件。

### 3.4 生成与发布

```powershell
python android/scripts/gen_plugin_gallery.py --src assets/plugin-samples
python android/scripts/publish_plugin_gallery.py --owner lzoreal --repo MyTranscript-Plugins
```

`gen_plugin_gallery.py` 会扫描包含 `manifest.json` 的目录（跳过无清单的裸脚本目录），生成确定性 zip（固定时间戳）、`size` 与 `sha256`，并写出 `catalog.json`。

## 4. Agent 工作流（推荐）

1. **确定产物类型**：主题 / 播放页样式 / 歌词样式包 / 插件包，各自遵守上面的目录与 schema。
2. **本地创建源文件**：主题与样式先在开发机编辑；插件至少包含 `manifest.json`，QuickJS 附带 `entry` 脚本。
3. **生成目录与校验**：
   - 主题/样式：运行 `gen_theme_gallery.py`，检查 `catalog.json` 每条 `kind/id/version/size/sha256`；`theme.json` 需通过 `docs/THEME.md` 的 schema v2 约束。
   - 插件：运行 `gen_plugin_gallery.py`，确认 zip 根目录是 `manifest.json`；`id` 不与已有插件冲突。
4. **发布公开仓库**：运行对应 `publish_*.py`，确认 `catalog.json` 可通过 raw/jsDelivr 地址访问。
5. **客户端验收**：设置页填写/保留默认仓库 → 刷新 → 只看到预览/条目 → 点击后下载校验 → 应用/安装生效；断网时旧目录仍可用；切仓库后旧目录不串显。

## 5. 红线清单

- 不提交真实令牌、Cookie、机器路径或用户隐私；仓库为公开只读分发。
- 不绕过客户端校验：`size`、`sha256`、相对路径、id 正则必须与产物一致。
- 主题不使用任意 CSS/HTML/JS；插件不申请与功能无关的权限、不在清单外偷偷运行原生代码。
- 界面文案只留状态、功能标签与错误提示；不添加教程、口号和技术脚注。
- 不新增外部音源文件导入入口；也不内置或单独管理音源，音源统一由插件管理（插件仓库 / 已安装插件）提供。
