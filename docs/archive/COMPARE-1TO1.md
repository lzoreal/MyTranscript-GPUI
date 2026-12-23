> **历史，非规范。2026-12-13 ～ 12-15 的逐页对照明细；现行门禁以 `tools/gate.mjs` 与 `shots/` 为准。**

# MyTranscript：GPUI 重写 vs Windows 真壳 全量 1:1 对照

口径：真壳 = `D:\MyTranscript`（Tauri v2 + WebView2）当前运行实例，CDP 钉 1120×700、DPR=1 截图；
我们 = `D:\gpui-probe` 的 `app.exe`，1680×1050 抓图后降采样到 1120×700。
数值 = 两张 1120×700 逐像素平均差（0–255，越小越像）；阈值按「结构坏了必超」设定。

## 一、19 个页面（gate.mjs，全绿）

| 页面 | 平均差 | 阈值 |
|---|---|---|
| home 首页 | 25.90 | 30 |
| show 节目页 | 12.79 | 20 |
| library 播客库 | 53.87 | 60 |
| queue 播放队列 | 10.92 | 16 |
| history 收听历史 | 10.30 | 16 |
| stats 统计与回顾 | 9.07 | 16 |
| settings 设置 | 7.03 | 16 |
| discover 发现 | 9.30 | 16 |
| radio 电台 | 9.03 | 16 |
| files 本地文件 | 6.73 | 16 |
| downloads 下载管理 | 7.93 | 16 |
| inbox 收件箱 | 6.29 | 16 |
| favorites 收藏 | 5.52 | 16 |
| notes 笔记 | 7.23 | 16 |
| listening 收听模式 | 13.21 | 16 |
| search 搜索 | 8.00 | 16 |
| reader 阅读页 | 9.97 | 16 |
| episode 单集页 | 9.28 | 16 |
| subs 字幕中心 | 9.49 | 16 |

library 53.87 的残余是内容差（真壳 15 个订阅 vs 探针 14 个内置源，封面张数不同），骨架与卡片几何一致。

## 二、设置页 13 个 pane（参考图 + 入 gate）

| pane | 平均差 | 阈值 |
|---|---|---|
| 播放设置 | 6.96 | 14 |
| 模块开关 | 6.59 | 14 |
| 底栏 | 5.50 | 14 |
| 侧边栏 | 6.10 | 14 |
| AI 接口 | 6.31 | 14 |
| 模型管理 | 10.11 | 14 |
| 插件 | 7.72 | 14 |
| 文字稿与字幕 | 6.64 | 14 |
| 外观与主题 | 16.24 | 24 |
| 订阅自动化 | 8.14 | 14 |
| RSS 与订阅 | 6.95 | 14 |
| 数据管理 | 6.79 | 14 |
| 关于 | 6.69 | 14 |

滚动下半屏单独核过：主题 pane 滚到底（手机 CSS / HTML 区块 / 结构下拉 / 7 个按钮 / 脚注）与真壳叠图 **7.07**，字段顺序一致。

## 三、本轮修掉的差（都是量过再改）

1. **播控台页面宽度双重内缩**：播控台与设置页自己画了 `padding:26px`（真壳 `.page`），`page_body` 外层又扣 52，1120 下内容只有 1016 而真壳 1068——电台四列被折成三列、设置右侧少 30px。修完 library 58.09 → **53.87**，queue / history / files / downloads 同步下降。
2. **600 逻辑宽首页压字**：可用宽 <680 时进单列——「继续收听」卡片改成封面整宽 + NOW PLAYING + 标题 + meta + 进度 + 播放键上下排，「最近更新」整块折到下方；真壳 600×700 也是单列堆叠。
3. **外观与主题 20.82 → 16.24**：卡 196×75、内距 8、预览 31 高；预览右侧 `panel2` 色块只在主题包卡片上；accent 5 高压在预览底；网格行距 14、列距 10；`竖栏档` 与主题名同行（小标贴左、名字居中）；第 13 张 `＋ 存为自定义主题` 同宽同高。
4. **「更多」从居中弹层改成右侧抽屉**：右上角 386 宽，播放 / 视图 / 学习与 AI / 声音与识别 四段，双列 171×35 瓦片，与真壳抽屉同骨架（抽屉区域单独叠图 **9.77**）。原三瓦片里真壳没有的「播放速度」已删。
5. **新增「字幕中心」页**（真壳 `#/plugin/subtitles/center`，不是核心路由）：顶栏「设置」后补页签；页面按真壳插件页画——PLUGIN 眉标 / 字幕中心 / 副标 / 卡片（SUBTITLES PLUGIN、字幕已由插件接管、`N 句 · N 个词级时间点 · 高亮模式 · 语言`、当前集、五个按钮、桌面字幕状态、插件停用说明），叠图 9.49。按钮都是真动作：打开播放器 / 字幕与阅读设置 / 切换双语 / 更多（开抽屉）。
6. **电台搜索改真输入框**：删掉「点开浮层」的假胶囊，胶囊内直接打字（走 `radio-browser`）；「我的电台」改内联表单（台名 + 直播地址 + 加进我的电台），删掉添加直播流浮层入口。
7. **「收藏句子」落成真数据**：新增 `cue_favs` 持久化（`serde(default)`，旧存档平滑升级），收藏页下半段列「收藏的句子」，可逐条移除。

## 四、已确认本来就是真的（旧清单里写错了）

- **封面远端 artwork**：`art.rs` 已实现「远端下载 → 本地 `art/*.img` → 缩到 320 → 解码 BGRA → `img()` 渲染」，启动 `hydrate` + `fetch_missing`，本机缓存已有 41 张；library / discover 现在画的就是真封面（library 截图逐张可辨）。
- **在线搜索**：发现页「在线搜索」走 `feed::itunes_search`（Apple Podcasts Search API），结果行「订阅」直接 `subscribe_feed` 真拉 feed。
- **OPML 导入 / 导出**：已经走 `rfd` 文件对话框（`pick_file` / `save_file`）+ 真解析 outlines / 真写 XML。

## 五、仍不是 1:1 的部分（明确列出，不含美化）

1. **5 处我们仍是浮层、真壳是内联控件**：笔记「关联节目」（`#noteShow` select）、下载（独立页面）、倍速（`#setSpeed` 下拉）、加入队列（行内 mini-btn）、以及队列/倍速的入口按钮形态。
2. **封面抓取依赖网络**：图床不通时退回 Apple 目录镜像；都失败才画渐变首字母，属于环境差异不是骨架差。
3. **IME 候选窗仍是 `None`**：搜索框与文本框打字不走输入法候选。
4. **主题缩略图是示意块**（底色 + 预览 + accent + panel2），不是每个主题的真实渲染。
5. **浮层未逐像素**：章节 12.76 / 睡眠 12.28 / 分享 12.16 / 精听 13.13 / 内置源 20.67，都是几何等价而非逐像素叠图；内置源模态宽 560 vs 真壳 588、标题 15 vs 16。

## 六、复跑方式

```
cd D:\gpui-probe
node gate.mjs            # 32 项：19 页 + 13 pane，重新截图并叠图
node gate.mjs --reuse    # 复用现有 g-*.png，只比对
```

参考图：`shots/<page>-1120.png`、`shots/set-<pane>-1120.png`、`shots/sheet-<name>-1120.png`、`shots/subs4-1120.png`；
真壳截图脚本：`appshot.mjs` / `refcap-set.mjs` / `refcap-sheet.mjs` / `probe-btns.mjs`；
600 宽对照：`shots/home-600.png` + `g-c600h-600.png`。


## 追加：浮层真实形态对齐（本轮）

| 浮层 | 真壳实测 | 现在 | 裁切叠图 |
|---|---|---|---|
| 章节 `#chapterSheet` | fixed 798,58 / 300×129 / radius 0 / header 11 14 + 底边 | 右上浮层 300 宽、顶部 58、右 22.4 | **6.60** |
| 剧集 `#drawer` | 368×700 右侧整高、`EPISODES` accent2 22/700、节目行 + 搜索 + `#num` mono + 标题衬线 14 + 日期 mono 11 | 同骨架，标题改 accent2、行字体/色阶/日期格式对齐 | **21.42** |
| 内置源 `.modal` | 600 宽 / padding 20 / radius 8 / 「所有内置源都已订阅。」 | 600/20/8，标题「导入内置源」，无尾部计数 | **8.79** |
| 睡眠 `#dockSleepBtn` | 循环 关→30→60→本集 + toast | `sleep_cycle` 同序 toast | 行为一致 |
| 分享 `#shareCueBtn` | canvas 1080×1080 出图 + toast「分享图已保存。」 | `sharecard.rs`（GDI）真出图 + toast | 尺寸/版式对齐 |
| 关联节目 | 原生 `<select>` 内联 | 原位内联展开列表 | 形态一致 |

门禁 32 项全绿（本轮）：home 25.90 / library 53.87 / show 12.79 / listening 13.21，theme 6.64（修前 16.24），其余 ≤ 10.2。

已知残差：抽屉列表数据 280 vs 真壳 269（条目源不同）；抽屉背后左侧底图与真壳不完全同态。

## 追加：桌面迷你窗（floatwin）

真壳 `open_mini`（`lib.rs:284`）：344×132、无边框、`always_on_top`、`skip_taskbar`、不可缩放；`mini.html` 20 高拖动条 + 44 封面 + 标题/meta + 字幕区（`字` 开关）+ `−15s ‹ ▶ › +30s` + `pos/track/dur`，直播态收底栏；窗口高由 `mini_fit` 跟着字幕开关变。

我们的实现（`src/floatwin.rs`）：
- 独立 `WindowKind::Normal` 窗口，参数照抄；gpui 没有 always_on_top/skip_taskbar 选项，首帧用 Win32 补 `WS_EX_TOOLWINDOW | WS_EX_TOPMOST`，并把 `WS_CAPTION/WS_THICKFRAME/...` 换成 `WS_POPUP`（无边框）。
- 状态用「快照 + 命令队列」：主窗 `tick()` 每 250ms `publish()`，迷你窗每 120ms 重绘；按钮只入队，由主窗执行（真壳 Tauri event 的等价物）。
- `字` 开关按 `mini_fit` 改窗高（146 / 186）；`✕` 关窗并把 `OPEN` 复位。
- 入口：播放器「更多 › 悬浮窗」与 设置 › 模块开关 › 悬浮窗（开=真开窗，关=真关窗）。
- 验收注入 `MYT_MINI=1` 启动即开；实测 344×178、无标题栏、置顶，字幕/中文/控制条全部渲染。

剧集抽屉：行内编号改成真集号（`#269 = total - i`），日期补年份（`2026/11/13`），行字体衬线 14、日期 mono 11 与真壳一致；裁切叠图 21.43（残余主要是背景页与条目源差异）。

## 追加：本轮五项（倍速 select / typesheet / rd-bar / 芯片逐像素 / 主题缩略图 / 浮层门禁）

| 项 | 真壳实测 | 现在 | 结果 |
|---|---|---|---|
| 倍速 `#setSpeed` | 58×31.83、12.5px、padding 9/11、`appearance:none`、border .67 `#2b3132`、无箭头 | 设置 · 播放行改成同尺寸 select 壳，点开 `gpui::deferred + anchored` 出 27 高选项列（选中 accent 12% 底），全屏点击层关闭 | 行位/尺寸/文字一致 |
| `#typeSheet` | 777,125 320×462、pad 14/16/6、bg `#161a1b`、radius 0、六个滑杆行距 38.4、`.importrow` y=507 | 320×462 锚定右下（top 125 / right 23），六个滑杆 y=275/314/352/391/430/469（真 277/315/354/392/430/469）、import 508 | 裁切叠图 **8.41**（残差含数据态：真壳 EN / 我们双语） |
| `rd-bar` | h60 / r20 / margin 0 12 12 / 进度线 2.5px / 顺序 时间→↺15→▶48→↺30→收起 | 同几何，删掉多出的双语/倍速/更多三枚；console 阅读页实际可见的是 dock（`#pfill` 3px），顺序 prev/−15″/play44/+30″/next/逐词/1×/EN/摘录/… 与真壳一致 | 结构一致 |
| `#pv-cover` 八芯片 | 原型（390×844@2x）40 高 / pad 14 / r14 / gap 7 / 字 13·500 / 底 `t1 6%`；四枚逻辑宽 73/78.5/78.5/76.5，gap 8 | 40 高 / pad 14 / r14 / gap 7 / 13·500 / 底 `ink 6%`（ΔRGB≤1）；宽 65/78/78/77，gap 9 | **逐芯片对齐叠图**（首四枚，左缘各自对齐）：10.81 / 9.51 / 10.66 / 13.44，均值 ≈11.1；整条不位移对齐 20.76（差值来自第一枚窄 8.5px 造成的累积位移） |
| 芯片图标 | `i-sleep` 月牙+Z、`i-queue` 三行+右三角、`i-list` 圆点行、`i-gauge` 表盘 | `MOON` 改原型路径（加 Z）、新增 `QUEUE` 常量并把「队列」芯片切过去 | 字形一致 |
| 主题缩略图 | `.theme-card .sw` 38 高：`--sw-bg` 底 + 8px `--sw-accent` 条；自定义包 `<i>` accent / `<b>` accent2 26% | `sw_of_kind/sw_of_pack` 内建真实三色（prototype/apple/spotify/news/plate/console + 六个包），卡内按同结构画 | 与 `shots/set-theme-1120.png` 裁片一致 |
| 浮层门禁 | 章节 / EPISODES 抽屉 / 内置源 | `gate.mjs` 新增 `{sheet}` 条目 + `crop`；`--only=` 过滤 | 13.87 / 21.35 / 6.99，门禁 32→35 项 |

已知残差：第一枚芯片（`1×`）文字比真壳窄 8.5px —— 同为 13px Segoe UI，`×` 字形宽度差；其余三枚宽差 ≤1px。逐芯片左缘对齐后残差 ≈11/255，为文字抗锯齿与 1px 基线差。

## 追加：设置页「未接入」三项接后端（本轮）

| 项 | 真壳做法 | GPUI 现在 | 验证 |
|---|---|---|---|
| 自动翻译 | `host.core.invoke('tr_translate')`，引擎 mymemory / google / azure / openai 兼容，`TR_CACHE` 内存缓存，`trPrimeCues` 预翻当前句后三句 | 新增 `src/translate.rs`：四个引擎都发真请求（MyMemory 免 Key 实测 200；Google 国内被墙如实报错；Azure 走 Key+Region；兼容接口走 `/chat/completions` 并解析 JSON 数组）。译文落 `translate-cache.json`，`tr_prime` 每 1.5s 预翻缺中文的句子并回填 `cue.zh` | 单测 `tr_live_mymemory` 真网络："Good morning, and welcome to the show." → "早上好，欢迎收看本节目。"；设置页「测试翻译」实测显示「可用：早上好，欢迎收看本节目。（0 ms）」，缓存 1 条 |
| 设置 UI | `TR` 六字段（engine / target / endpoint / key / region / model）+ 状态行（未开启 / 还缺 API Key / 上次结果） | 设置 · 文字稿与字幕：引擎四芯片、目标语言三芯片、按引擎展开 endpoint / key / 区域 / 模型输入框、缓存条数 + 清空、测试翻译 + 状态 | `g-tr4-1120.png` |
| 整集预转写（离线 ASR） | 真壳实时字幕在 WebView 内跑 WASM；整集预转写也是同一套引擎 | GPUI 没有 WebView：走仓库同一条管线（AGENTS.md 指定）—— Python 3.10 + faster-whisper。新增 `src/asr.rs`：`engine()` 真探测、下载/本地文件、子进程转写、段落 JSON、按集缓存；结果装成 `Doc` 直接进阅读页，缺中文可接自动翻译 | `asr_live` 真跑：SAPI 合成 8s 人声 → 两段完全正确（"This is a test of the offline transcription engine." / "Hello world, and welcome to the show."），9.4s |
| 实时识别（流式） | WebView + WebCodecs + WASM 流式模型 | **仍未接**：GPUI 侧没有 WASM 运行时；要真做需要引入 sherpa-rs（onnxruntime）并自己做 VAD/流式解码。设置页照实显示引擎状态，不做假开关 | — |

`cargo test --lib` 现有 12 条：`target_codes` / `extract_json_array_from_fence` 常驻，`tr_live_mymemory` / `asr_live` 标 `#[ignore]`（要网络 / 要音频，手工跑）。

## 追加：设置页剩余行 + 音频图分析（本轮）

| 项 | 真壳做法 | GPUI 现在 | 验证 |
|---|---|---|---|
| 播放设置 13 行 | `#pane-play`：默认速度 / 自动连续 / 记住位置 / 默认语言 / 提前量（0·15·30·60·120·300）/ 单流 / 队列顺序 / 音量上限 / 自动跳过广告 / 跳过级别 / 跳过静音 / 响度均衡 / 跳过广告章节 | 之前只有前 8 行；本轮补齐后 5 行（含两个新开关），顺序与文案照抄，提前量补 15 秒 / 5 分钟两档 | `g-play3-1120.png`；`gate --only=set-play` 7.02/14 ok |
| `.setting-row select` 宽度 | `padding:var(--input-pad)`、`max-width:230px`，宽度随内容 | 原先写死 58（console）/88；改成按最长选项算 `len*7.6+42`，夹在 58~230，下拉菜单同宽 | 之前「2 · 广告 + 推广」溢出卡片，现在收在卡内 |
| 跳过静音（实验） | WebAudio `AnalyserNode` 采样，静音 >1.2s 直接跳过 | 新增 `src/audiograph.rs`：symphonia 解码整条音轨 → 50ms RMS 包络（-45dBFS 阈值）→ ≥1.2s 静音区间；tick 里命中区间就 `set_elapsed(end)`，与真壳同语义（含 `暂停也分析`、按集缓存 `graph/<id>.json`） | 造 2s 声 + 2.5s 静音 + 1.5s 声：日志 `skip 2.00 -> 4.50`，与构造完全一致 |
| 响度均衡（实验） | WebAudio 动态压缩压忽大忽小 | `Graph::gain_at`：按当前秒 RMS 拉向 -18dBFS，增益夹 0.25~2.0；tick 每 50ms 级别更新，走现成 `set_volume`（真乘在解码输出上），关掉即复位用户音量 | 日志 `gain 0.49 @ 0.2s → gain 1.00 @ 6.0s`（有声段压、静音段回 1） |
| 单测 | — | `silences_need_1_2s`（1.5s 静音命中、0.8s 不命中）、`wav_analysis_finds_gap`（自造 WAV 真解码，1.0→3.0s）、`gain_moves_toward_target` | `cargo test --lib` 13 passed / 2 ignored |

### 顺带修掉的翻译端到端断点

- `tr_prime` 原来只在 `playing` 时触发，而阅读页停在暂停态（或本地音源缺 `audio_url` 时 `play_current` 会把 `playing` 置 false）→ 一次都不翻。改成与真壳一致：按「当前句」触发，暂停也预翻。
- 缓存命中的句子原来只跳过、不回填 `cue.zh` → 之前翻过一次的句子第二次进阅读页仍无中文。现在命中即写回 doc 并重绘。
- 回填成功补 `cx.notify()`（原来缺重绘，数据变了画面不更新）。
- 验证：`MYT_ASR_TEST=1 + MYT_TR_ON=1 + MYT_BILINGUAL=1` 阅读页两行 ASR 英文下出现中文（"大家好，欢迎收看本节目。"），`translate-cache.json` 同步落盘。

已知残差：`ensure_graph` 对远端单集要先整条下载（真壳受 CORS 限制只允许本地/离线），首次开启会等下载；界面不显示分析进度，只在完成后生效。
