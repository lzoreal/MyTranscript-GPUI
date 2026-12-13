//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::icons;
use crate::theme::{Kind, Pack, Palette};
use crate::ui;

/// 官方面板顺序（`#settingsMenu button[data-pane]`）
pub const PANES: [(&str, &str); 13] = [
    ("play", "播放设置"),
    ("modules", "模块开关"),
    ("nav", "底栏"),
    ("sidebar", "侧边栏"),
    ("study", "AI 接口"),
    ("models", "模型管理"),
    ("plugins", "插件"),
    ("reader", "文字稿与字幕"),
    ("theme", "外观与主题"),
    ("auto", "订阅自动化"),
    ("rss", "RSS 与订阅"),
    ("data", "数据管理"),
    ("about", "关于"),
];

/// 页面模块（可开关，关闭后侧栏入口与整页一起隐藏）
pub const PAGE_MODULES: [(&str, &str, &str); 13] = [
    (
        "compass",
        "发现",
        "在线目录、在线搜索、添加 RSS 与 OPML 导入",
    ),
    ("search", "搜索", "全局搜索；包含「文字稿库」索引搜索"),
    (
        "folder",
        "本地文件",
        "本地音频/视频扫描、播放列表、离线单集",
    ),
    ("inbox", "收件箱", "订阅刷新发现的新单集列表"),
    ("list", "播放队列", "待播队列与自动续播顺序"),
    ("history", "收听历史", "播放过的单集记录"),
    (
        "chart",
        "统计与年度回顾",
        "收听时长、节目分布、连续天数与年度总结",
    ),
    ("star", "收藏", "收藏的单集列表"),
    ("bookmarks", "书签", "按句收藏与跳回"),
    ("note", "笔记", "单集笔记"),
    ("modes", "收听模式", "连续播放、单集、电台等模式选择"),
    (
        "radio",
        "电台",
        "全球直播电台目录、收藏与自建电台；播放走底栏和迷你窗",
    ),
    ("video", "视频播放页", "本地视频与 RSS 视频单集的播放页"),
];

/// 播放器模块（前四个已接线，其余本机没有引擎，行内标「未接入」）
pub const PLAYER_MODULES: [(&str, &str, &str, bool); 7] = [
    (
        "transcript",
        "文字稿",
        "关闭后播放器不再下载和显示逐词字幕，只保留音频播放",
        true,
    ),
    ("chapters", "章节", "章节列表与章节跳转", true),
    (
        "offline",
        "离线下载",
        "单集下载按钮与离线列表；整集下载会同时保存词级文字稿",
        true,
    ),
    ("exportShare", "导出与分享", "字幕导出和当前句分享图", true),
    ("liveAsr", "实时识别", "实时 ASR、提前识别与模型管理", true),
    (
        "translate",
        "自动翻译",
        "字幕与实时识别结果的自动翻译",
        true,
    ),
    ("floatWindow", "悬浮窗", "桌面悬浮文字稿窗口", true),
];

/// 主题卡缩略图取真壳自己的 `--sw-bg` / `--sw-accent`（`site/player.css` 的
/// `.swatch[data-theme=…]` 与骨架里自定义包的内联色），不是「近似调色板」。
fn sw_of_kind(k: Kind) -> (u32, u32) {
    match k {
        Kind::Prototype => (0xf5f6fb, 0x6558ee),
        Kind::Apple => (0xffffff, 0x7d2bbd),
        Kind::Spotify => (0x121212, 0x1db954),
        Kind::News => (0xfaf8f3, 0x8a5a15),
        Kind::Plate => (0x15140f, 0xc8b98f),
        Kind::Console => (0x0f1112, 0xd8a33c),
    }
}

fn sw_of_pack(k: Pack) -> (u32, u32, u32) {
    match k {
        Pack::None => (0x0f1112, 0xd8a33c, 0x8fa8c8),
        Pack::LiquidGlass => (0x060a13, 0x8fe3ff, 0xc9b4ff),
        Pack::Glass2 => (0xe9eef7, 0x3356ff, 0xff9ec7),
        Pack::MinimalMaxi => (0xfafaf7, 0xe10d00, 0x0b0b0c),
        Pack::MonoTech => (0x08090a, 0xc6ff3d, 0x8fa8c8),
        Pack::Surveillance => (0x0a0d0c, 0xff3b30, 0x9fb3a8),
        Pack::FoliaPoster => (0x070708, 0xfd5c47, 0x6a48ff),
    }
}

/// 单选项的键：点一下就落到 `apply_pick` 里对应的状态字段。
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Pick {
    Speed,
    QueueOrder,
    VolCap,
    SkipLevel,
    Lang,
    Advance,
    Font,
    Refresh,
}

/// 滑杆的键：官方阅读面板的五根 range。
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Slide {
    Scale,
    Lh,
    Width,
    Gap,
    Pending,
}

fn slide_steps(s: Slide) -> &'static [f32] {
    match s {
        Slide::Scale => &[
            85., 90., 95., 100., 105., 110., 115., 120., 125., 130., 135., 140.,
        ],
        Slide::Lh => &[1.4, 1.5, 1.6, 1.7, 1.78, 1.9, 2.0, 2.1, 2.2],
        Slide::Width => &[560., 620., 680., 720., 780., 840., 900., 960., 1020., 1100.],
        Slide::Gap => &[0., 4., 8., 12., 16., 20., 24., 32.],
        Slide::Pending => &[15., 25., 35., 45., 55., 65., 80.],
    }
}

/// 开关项的键。
#[derive(Clone)]
pub enum Togg {
    AutoNext,
    Remember,
    SkipAds,
    SkipChapterAds,
    SkipSilence,
    Loudness,
    SingleStream,
    Bilingual,
    Subtitles,
    Translate,
    Module(&'static str),
}

fn card(p: &Palette) -> Div {
    div()
        .w_full()
        .bg(p.panel)
        .border_1()
        .border_color(p.line)
        .rounded(p.r(if p.sharp { 0. } else { 14. }))
        .p(px(18.))
        .flex()
        .flex_col()
}

/// `.setting-row`：左 strong 12.5 + p 11 muted，右控件；下 1px 线，最后一行无线。
pub fn row(p: &Palette, title: &str, sub: &str, control: impl IntoElement) -> Div {
    div()
        .flex()
        .items_center()
        .justify_between()
        .gap(px(16.))
        .py(px(if p.kind == Kind::Console { 12. } else { 14. }))
        .border_b_1()
        .border_color(p.line)
        .child(
            div()
                .flex_1()
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(px(13.))
                        .font_weight(FontWeight::SEMIBOLD)
                        .line_height(px(17.))
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .mt(px(4.))
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .line_height(px(if p.kind == Kind::Console { 15. } else { 17.6 }))
                        .child(sub.to_string()),
                ),
        )
        .child(control)
}

/// `.section-title`：13px 800 + 右侧 small；news / plate / console 换成「上细线 + 小字等宽」。
pub fn section(p: &Palette, title: &str, small: &str) -> Div {
    let head = div()
        .flex()
        .items_baseline()
        .justify_between()
        .gap(px(12.))
        .child(
            div()
                .text_size(px(if p.sharp { 11. } else { 13. }))
                .font_weight(if p.sharp {
                    FontWeight::NORMAL
                } else {
                    FontWeight::EXTRA_BOLD
                })
                .text_color(if p.sharp { p.muted } else { p.ink })
                .child(if p.sharp {
                    ui::tracked(title)
                } else {
                    title.to_string()
                }),
        )
        .child(
            div()
                .text_size(px(11.))
                .text_color(p.muted)
                .child(small.to_string()),
        );
    head.when(p.sharp, |d| {
        d.pt(px(8.))
            .border_t_1()
            .border_color(if p.kind == Kind::News { p.ink } else { p.line })
    })
    .mb(px(6.))
}

fn note(p: &Palette, text: &str) -> Div {
    div()
        .mt(px(10.))
        .text_size(px(11.))
        .text_color(p.muted)
        .line_height(px(17.6))
        .child(text.to_string())
}

/// 本机没有对应引擎的行：控件画成灰掉的胶囊，右侧跟一句原因。
fn unsupported(p: &Palette, why: &str) -> Div {
    div()
        .flex()
        .items_center()
        .gap(px(8.))
        .child(
            div()
                .px(px(10.))
                .py(px(5.))
                .rounded(p.r(999.))
                .border_1()
                .border_color(p.line)
                .text_size(px(10.5))
                .text_color(p.dim)
                .child("未接入"),
        )
        .child(
            div()
                .text_size(px(10.5))
                .text_color(p.dim)
                .child(why.to_string()),
        )
}

// ---------------- 文件对话框 / OPML ----------------

fn pick_file(exts: &[&str], title: &str) -> Option<std::path::PathBuf> {
    let mut d = rfd::FileDialog::new().set_title(title);
    for e in exts {
        d = d.add_filter(e.to_uppercase(), &[*e]);
    }
    d.pick_file()
}

fn pick_dir(title: &str) -> Option<std::path::PathBuf> {
    rfd::FileDialog::new().set_title(title).pick_folder()
}

fn save_file(ext: &str, default_name: &str, title: &str) -> Option<std::path::PathBuf> {
    rfd::FileDialog::new()
        .set_title(title)
        .add_filter(ext.to_uppercase(), &[ext])
        .set_file_name(default_name)
        .save_file()
}

fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}

/// 从 OPML 里捞 (text, xmlUrl)，够用即可（嵌套 outline 也能捞到）。
fn opml_outlines(xml: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for tag in xml.split("<outline").skip(1) {
        let attr = |k: &str| {
            tag.split(&format!("{}=\"", k))
                .nth(1)
                .map(|rest| rest.split('"').next().unwrap_or("").to_string())
        };
        if let Some(url) = attr("xmlUrl") {
            if !url.is_empty() {
                out.push((attr("text").unwrap_or_default(), url));
            }
        }
    }
    out
}

fn plugins_dir() -> std::path::PathBuf {
    crate::store::dir().join("plugins")
}

fn scan_plugins() -> Vec<String> {
    let mut v: Vec<String> = std::fs::read_dir(plugins_dir())
        .map(|rd| {
            rd.filter_map(|e| e.ok())
                .map(|e| e.file_name().to_string_lossy().to_string())
                .filter(|n| n.ends_with(".json") || n.ends_with(".js") || n.ends_with(".css"))
                .collect()
        })
        .unwrap_or_default();
    v.sort();
    v
}

impl AppState {
    /// OPML 导入（库页 / 设置页同一个实现）：
    /// 目录里有的直接订阅；没有的排进后台队列，真去拉 feed、解析出单集。
    pub fn opml_import(&mut self, cx: &mut gpui::Context<Self>) {
        let Some(path) = pick_file(&["opml", "xml"], "导入 OPML") else {
            return;
        };
        let xml = match std::fs::read_to_string(&path) {
            Ok(x) => x,
            Err(e) => {
                self.toast(&format!("读不了文件：{e}"), cx);
                return;
            }
        };
        let pairs = opml_outlines(&xml);
        let mut hit = 0;
        let mut queued = 0;
        for (text, url) in pairs.iter() {
            let matched = self.library.catalog.shows.iter().find(|sh| {
                (!sh.feed.is_empty() && url.ends_with(&sh.feed.replace("%25", "%")))
                    || (!text.is_empty()
                        && sh.name.to_lowercase().contains(
                            &text
                                .to_lowercase()
                                .trim_end_matches(" (unofficial) - transcripts")
                                .to_string(),
                        ))
            });
            match matched {
                Some(sh) => {
                    self.library.subscribed.insert(sh.slug.clone());
                    hit += 1;
                }
                None => {
                    if url.starts_with("http") && !self.rt.pending_feeds.iter().any(|u| u == url) {
                        self.rt.pending_feeds.push(url.clone());
                        queued += 1;
                    }
                }
            }
        }
        self.pump_feed_queue(cx);
        self.save();
        self.toast(
            &format!(
                "读了 {} 条：{} 档内置源，{} 档在后台拉取",
                pairs.len(),
                hit,
                queued
            ),
            cx,
        );
    }

    /// OPML 导出（库页 / 设置页同一个实现）：内置订阅 + 自定义订阅都写出去。
    pub fn opml_export(&mut self, cx: &mut gpui::Context<Self>) {
        // 验收注入：给了落盘路径就不弹对话框（脚本里没法点原生另存为）
        let path = match std::env::var("MYT_OPML_OUT") {
            Ok(p) => std::path::PathBuf::from(p),
            Err(_) => {
                let Some(path) = save_file("opml", "myt-subscriptions.opml", "导出 OPML") else {
                    return;
                };
                path
            }
        };
        self.opml_write(&path, cx);
    }

    pub fn opml_write(&mut self, path: &std::path::Path, cx: &mut gpui::Context<Self>) {
        let mut xml = String::from(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n<head><title>MyTranscript 订阅</title></head>\n<body>\n",
        );
        let mut n = 0;
        for sh in self.library.catalog.shows.iter() {
            if !self.library.subscribed.contains(&sh.slug) || sh.feed.is_empty() {
                continue;
            }
            let abs = if sh.feed.starts_with("http") {
                sh.feed.clone()
            } else {
                format!("{}{}", crate::data::SITE, sh.feed)
            };
            xml.push_str(&format!(
                "  <outline type=\"rss\" text=\"{}\" title=\"{}\" xmlUrl=\"{}\"/>\n",
                xml_escape(&sh.name),
                xml_escape(&sh.name),
                xml_escape(&abs)
            ));
            n += 1;
        }
        for c in self.library.custom.iter() {
            if !self.library.subscribed.contains(&c.slug()) {
                continue;
            }
            xml.push_str(&format!(
                "  <outline type=\"rss\" text=\"{}\" title=\"{}\" xmlUrl=\"{}\"/>\n",
                xml_escape(&c.name),
                xml_escape(&c.name),
                xml_escape(&c.feed)
            ));
            n += 1;
        }
        xml.push_str("</body>\n</opml>\n");
        let msg = match std::fs::write(path, xml) {
            Ok(_) => format!("已导出 {n} 条订阅到 {}", path.display()),
            Err(e) => format!("写不进去：{e}"),
        };
        self.toast(&msg, cx);
    }

    /// 模块关掉时把元素换成空 div（gpui 0.3 没有 `display:none` 的 builder）。
    pub fn gate<E: IntoElement>(&self, on: bool, el: E) -> AnyElement {
        if on {
            el.into_any_element()
        } else {
            div().into_any_element()
        }
    }

    pub fn module_on(&self, id: &str) -> bool {
        !self.prefs.off_modules.iter().any(|m| m == id)
    }

    /// 官方 13 个面板顺序里，`set_sec` 是下标；0 是播放设置。
    pub fn pane_of(&self) -> &'static str {
        PANES.get(self.ui.set_sec).map(|x| x.0).unwrap_or("play")
    }

    fn pick_now(&self, f: Pick) -> usize {
        match f {
            Pick::Speed => [0.75f32, 1., 1.25, 1.5, 1.75, 2.]
                .iter()
                .position(|s| (self.prefs.speed - s).abs() < 0.01)
                .unwrap_or(1),
            Pick::QueueOrder => match self.prefs.queue_order.as_str() {
                "unplayed" => 1,
                "shuffle" => 2,
                _ => 0,
            },
            Pick::VolCap => [1.0f32, 0.9, 0.8, 0.7]
                .iter()
                .position(|v| (self.prefs.vol_cap - v).abs() < 0.01)
                .unwrap_or(0),
            Pick::SkipLevel => (self.prefs.skip_level.max(1) - 1) as usize,
            Pick::Advance => match self.prefs.advance_secs {
                0 => 0,
                15 => 1,
                30 => 2,
                120 => 4,
                300 => 5,
                _ => 3,
            },
            Pick::Lang => match self.prefs.lang.as_str() {
                "en" => 0,
                "zh" => 1,
                _ => 2,
            },
            Pick::Font => [15.0f32, 16., 17., 18., 19.]
                .iter()
                .position(|v| (self.prefs.font_size - v).abs() < 0.01)
                .unwrap_or(2),
            Pick::Refresh => match self.prefs.auto_refresh_h {
                1 => 1,
                2 => 2,
                4 => 3,
                8 => 4,
                12 => 5,
                24 => 6,
                72 => 7,
                _ => 0,
            },
        }
    }

    fn apply_pick(&mut self, f: Pick, i: usize) {
        match f {
            Pick::Speed => {
                self.prefs.speed = [0.75f32, 1., 1.25, 1.5, 1.75, 2.]
                    .get(i)
                    .copied()
                    .unwrap_or(1.);
                self.rt.audio.set_speed(self.prefs.speed);
            }
            Pick::QueueOrder => {
                self.prefs.queue_order = ["sequential", "unplayed", "shuffle"]
                    .get(i)
                    .unwrap_or(&"sequential")
                    .to_string()
            }
            Pick::VolCap => {
                self.prefs.vol_cap = [1.0f32, 0.9, 0.8, 0.7].get(i).copied().unwrap_or(1.);
                let v = self.rt.volume.min(self.prefs.vol_cap);
                self.rt.audio.set_volume(v);
            }
            Pick::SkipLevel => self.prefs.skip_level = (i as u8 + 1).min(3),
            Pick::Lang => {
                self.prefs.lang = ["en", "zh", "both"].get(i).unwrap_or(&"both").to_string();
                self.prefs.bilingual = self.prefs.lang != "en";
            }
            Pick::Font => {
                self.prefs.font_size = [15.0f32, 16., 17., 18., 19.].get(i).copied().unwrap_or(17.)
            }
            Pick::Advance => {
                self.prefs.advance_secs =
                    [0u32, 15, 30, 60, 120, 300].get(i).copied().unwrap_or(60);
            }
            Pick::Refresh => {
                self.prefs.auto_refresh_h =
                    [0u32, 1, 2, 4, 8, 12, 24, 72].get(i).copied().unwrap_or(0)
            }
        }
    }

    fn slide_now(&self, s: Slide) -> usize {
        let steps = slide_steps(s);
        let cur = match s {
            Slide::Scale => self.prefs.reader_scale,
            Slide::Lh => self.prefs.reader_lh,
            Slide::Width => self.prefs.reader_w,
            Slide::Gap => self.prefs.reader_gap,
            Slide::Pending => self.prefs.reader_pending,
        };
        steps
            .iter()
            .enumerate()
            .min_by(|a, b| {
                (a.1 - cur)
                    .abs()
                    .partial_cmp(&(b.1 - cur).abs())
                    .unwrap_or(std::cmp::Ordering::Equal)
            })
            .map(|(i, _)| i)
            .unwrap_or(0)
    }

    fn apply_slide(&mut self, s: Slide, i: usize) {
        let v = *slide_steps(s).get(i).unwrap_or(&0.);
        match s {
            Slide::Scale => self.prefs.reader_scale = v,
            Slide::Lh => self.prefs.reader_lh = v,
            Slide::Width => self.prefs.reader_w = v,
            Slide::Gap => self.prefs.reader_gap = v,
            Slide::Pending => self.prefs.reader_pending = v,
        }
    }

    /// 官方 `<input type="range">` 的样子：150×18 的轨道，填充到当前档，
    /// 上面一个 16px 圆钮；整条按档位切成可点格子，点哪儿就到哪档。
    fn slider_row(
        &mut self,
        p: &Palette,
        s: Slide,
        title: &'static str,
        sub: &'static str,
        value: &str,
        cx: &mut Context<Self>,
    ) -> Div {
        let steps = slide_steps(s);
        let n = steps.len();
        let idx = self.slide_now(s);
        let w = 150.0f32;
        let cell = w / n as f32;
        let frac = idx as f32 / (n - 1) as f32;
        let control = div()
            .flex()
            .items_center()
            .gap(px(10.))
            .child(
                div()
                    .relative()
                    .w(px(w))
                    .h(px(18.))
                    .child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .right(px(0.))
                            .top(px(7.))
                            .h(px(4.))
                            .rounded_full()
                            .bg(p.track),
                    )
                    .child(
                        div()
                            .absolute()
                            .left(px(0.))
                            .top(px(7.))
                            .h(px(4.))
                            .w(px(w * frac))
                            .rounded_full()
                            .bg(p.accent),
                    )
                    .child(
                        div()
                            .absolute()
                            .left(px((w * frac - 6.).max(-2.)))
                            .top(px(1.))
                            .size(px(16.))
                            .rounded_full()
                            .bg(p.accent)
                            .border_2()
                            .border_color(p.panel),
                    )
                    .children((0..n).map(|i| {
                        div()
                            .id(("sl", i))
                            .absolute()
                            .left(px(cell * i as f32))
                            .top(px(0.))
                            .w(px(cell))
                            .h(px(18.))
                            .cursor_pointer()
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.apply_slide(s, i);
                                this.save();
                                cx.notify();
                            }))
                    })),
            )
            .child(
                div()
                    .w(px(52.))
                    .text_align(TextAlign::Right)
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .child(value.to_string()),
            );
        row(p, title, sub, control)
    }

    fn apply_togg(&mut self, t: Togg, cx: &mut Context<Self>) {
        match t {
            Togg::AutoNext => self.prefs.auto_next = !self.prefs.auto_next,
            Togg::Remember => self.prefs.remember = !self.prefs.remember,
            Togg::SingleStream => {
                self.prefs.single_stream = !self.prefs.single_stream;
            }
            Togg::SkipAds => {
                self.prefs.skip_ads = !self.prefs.skip_ads;
                self.toast(
                    if self.prefs.skip_ads {
                        "已开启跳过：只对「离线音频 + 本机文字稿」的单集生效；误判可在播放器里手动拖回。"
                    } else {
                        "已关闭跳过。"
                    },
                    cx,
                );
                self.save();
                cx.notify();
                return;
            }
            Togg::SkipChapterAds => {
                self.prefs.skip_chapter_ads = !self.prefs.skip_chapter_ads;
                self.toast(
                    if self.prefs.skip_chapter_ads {
                        "已开启广告章节跳过。"
                    } else {
                        "已关闭广告章节跳过。"
                    },
                    cx,
                );
            }
            Togg::SkipSilence => {
                self.prefs.skip_silence = !self.prefs.skip_silence;
                self.rt.graph = None;
                self.rt.graph_key.clear();
                self.rt.graph_fail.clear();
                self.toast(
                    if self.prefs.skip_silence {
                        "已开启跳过静音：正在分析当前集音频图。"
                    } else {
                        "已关闭跳过静音。"
                    },
                    cx,
                );
            }
            Togg::Loudness => {
                self.prefs.loudness = !self.prefs.loudness;
                self.rt.graph = None;
                self.rt.graph_key.clear();
                self.rt.graph_fail.clear();
                if !self.prefs.loudness {
                    self.rt.audio.set_volume(self.rt.volume);
                }
                self.toast(
                    if self.prefs.loudness {
                        "已开启响度均衡：正在分析当前集音频图。"
                    } else {
                        "已关闭响度均衡。"
                    },
                    cx,
                );
            }
            Togg::Bilingual => {
                self.prefs.bilingual = !self.prefs.bilingual;
                self.prefs.lang = if self.prefs.bilingual { "both" } else { "en" }.to_string();
            }
            Togg::Subtitles => self.prefs.subtitles_on = !self.prefs.subtitles_on,
            Togg::Translate => self.prefs.translate_auto = !self.prefs.translate_auto,
            Togg::Module(id) => {
                let was = self.module_on(id);
                if was {
                    self.prefs.off_modules.push(id.to_string());
                } else {
                    self.prefs.off_modules.retain(|m| m != id);
                }
                // 悬浮窗是「开窗」而不是纯开关：打开时真开迷你窗，关掉时真关窗口
                if id == "floatWindow" {
                    if was {
                        cx.spawn(async move |_, cx| {
                            cx.update(|app| crate::floatwin::close(app));
                        })
                        .detach();
                    } else {
                        self.toggle_float(cx);
                    }
                }
            }
        }
        self.save();
        cx.notify();
    }

    /// 单选项：真壳是原生 `<select>`（58×32、字 12.5、padding 9/11、无圆角、右侧小箭头），
    /// 点开在下方弹一列选项。这里按同一尺寸画 select 壳，选项用 deferred 浮层。
    fn pick_row(
        &mut self,
        p: &Palette,
        f: Pick,
        title: &'static str,
        sub: &'static str,
        opts: &[&'static str],
        cx: &mut Context<Self>,
    ) -> Div {
        let now = self.pick_now(f);
        let label = opts.get(now).copied().unwrap_or("").to_string();
        let id = f as u8;
        let n = opts.len().max(1);
        // 真壳 `.setting-row select` 是内容宽度、`max-width:230px`，不是固定 58
        let widest = opts.iter().map(|o| o.chars().count()).max().unwrap_or(1) as f32;
        let sel_w = (widest * 7.6 + 42.).clamp(58., 230.);
        let mut control = div()
            .id(("pick-sel", id as usize))
            .relative()
            .flex()
            .items_center()
            .gap(px(6.))
            .w(px(sel_w))
            .h(px(32.))
            .px(px(11.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .rounded(px(if p.sharp { 0. } else { 4. }))
            .text_size(px(12.5))
            .text_color(p.ink)
            .cursor_pointer()
            .hover(|s| s.border_color(p.dim))
            .child(div().flex_1().child(label.clone()))
            .child(icons::icon("chev-d", 10., p.muted))
            .on_click(cx.listener(move |this, ev: &gpui::ClickEvent, window, cx| {
                let pos = ev.position();
                // 弹层定位交给 place：能放下就落在下方，下方放不下自动翻到上方，
                // 最后夹进窗口（原来的写死 (x-40, y+14) 在贴边时会伸出窗/压到迷你条）。
                let mw = sel_w.max(88.);
                let mh = 8. + n as f32 * 27.;
                let vp = (
                    f32::from(window.viewport_size().width).max(320.),
                    f32::from(window.viewport_size().height).max(240.),
                );
                let anchor =
                    crate::place::Rect::new(pos.x.as_f32() - 40., pos.y.as_f32(), sel_w, 0.);
                let pl = crate::place::place(
                    anchor,
                    (mw, mh),
                    vp,
                    crate::place::Side::Bottom,
                    crate::place::AlignX::Start,
                    8.,
                    14.,
                );
                this.ui.sel_menu = Some((id, pl.x, pl.y));
                this.ui.sel_rect = Some((pl.x, pl.y, pl.w, pl.h));
                cx.notify();
            }));
        if let Some((open_id, x, y)) = self.ui.sel_menu {
            if open_id == id {
                let mut menu = div()
                    .flex()
                    .flex_col()
                    .py(px(4.))
                    .w(px(sel_w.max(88.)))
                    .bg(p.panel)
                    .border_1()
                    .border_color(p.line)
                    .rounded(px(if p.sharp { 0. } else { 4. }));
                if !p.sharp {
                    menu = menu.shadow(vec![
                        BoxShadow::new(px(0.), px(10.), p.shadow().into()).blur_radius(px(26.)),
                    ]);
                }
                for (i, opt) in opts.iter().enumerate() {
                    let on = i == now;
                    menu = menu.child(
                        div()
                            .id(("pick-opt", i))
                            .h(px(27.))
                            .px(px(10.))
                            .flex()
                            .items_center()
                            .text_size(px(12.5))
                            .text_color(if on { p.accent } else { p.ink })
                            .when(on, |d| d.bg(p.accent.opacity(0.12)))
                            .cursor_pointer()
                            .hover(|s| s.bg(p.wash()))
                            .on_click(cx.listener(move |this, _, _, cx| {
                                this.apply_pick(f, i);
                                this.ui.sel_menu = None;
                                this.save();
                                cx.notify();
                            }))
                            .child((*opt).to_string()),
                    );
                }
                // 关闭交给根节点（按真实落点判别，见 app.rs 的 sel_rect），
                // 这里只负责在 place 算好的坐标把菜单画出来。
                control = control.child(
                    gpui::deferred(gpui::anchored().position(point(px(x), px(y))).child(menu))
                        .with_priority(41),
                );
            }
        }
        row(p, title, sub, control)
    }

    fn toggle_row(
        &mut self,
        p: &Palette,
        t: Togg,
        title: &'static str,
        sub: &'static str,
        on: bool,
        cx: &mut Context<Self>,
    ) -> Div {
        let sw = ui::switch(p, on)
            .id(title)
            .cursor_pointer()
            .on_click(cx.listener(move |this, _, _, cx| {
                this.apply_togg(t.clone(), cx);
            }));
        row(p, title, sub, sw)
    }

    pub fn page_settings(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let head = ui::page_head(
            p,
            "SETTINGS",
            "设置",
            "播放、文字稿、外观、RSS 与本地数据。",
            div(),
        );

        // ---- 左菜单：官方 `.card.settings-menu`，200px 一列 ----
        let menu_card = p.pack == Pack::FoliaPoster || p.sharp;
        let mut rail = div()
            .w(px(200.))
            .flex_shrink_0()
            .flex()
            .flex_col()
            .gap(px(2.))
            .bg(p.panel)
            .border_1()
            .border_color(p.line)
            .rounded(p.r(if p.sharp { 0. } else { 14. }))
            .p(px(if menu_card { 8. } else { 10. }))
            .self_start();
        for (i, (_, name)) in PANES.iter().enumerate() {
            let on = self.ui.set_sec == i;
            let hard = matches!(p.kind, Kind::News | Kind::Plate | Kind::Console);
            let bar = if p.kind == Kind::News {
                p.ink
            } else {
                p.accent_ink
            };
            rail = rail.child(
                div()
                    .id(("sec", i))
                    .h(px(if menu_card { 38. } else { 44. }))
                    .px(px(if menu_card { 12. } else { 11. }))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .rounded(p.r(if hard { 0. } else { 8. }))
                    .cursor_pointer()
                    .text_size(px(if menu_card {
                        13.5
                    } else if p.kind == Kind::Console {
                        11.
                    } else {
                        12.5
                    }))
                    .when(p.kind == Kind::Console, |d| d.font_family("Consolas"))
                    .when(hard, |d| {
                        d.border_l_2()
                            .border_color(if on { bar } else { rgba(0x00000000) })
                    })
                    .when(on, |d| {
                        d.text_color(if hard { p.accent_ink } else { p.accent_ink })
                            .font_weight(FontWeight::BOLD)
                            .bg(if p.kind == Kind::News {
                                p.panel2
                            } else if p.kind == Kind::Plate {
                                rgba(0xc8b98f1a)
                            } else if p.kind == Kind::Console {
                                rgba(0xd8a33c14)
                            } else {
                                p.wash_strong()
                            })
                    })
                    .when(!on, |d| {
                        d.text_color(if matches!(p.kind, Kind::Plate | Kind::Console) {
                            p.dim
                        } else {
                            p.muted
                        })
                        .hover(|s| s.text_color(p.ink).bg(p.wash()))
                    })
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.ui.set_sec = i;
                        cx.notify();
                    })),
            );
        }

        // ---- 右面板 ----
        let pane = match self.pane_of() {
            "play" => self.pane_play(p, cx),
            "modules" => self.pane_modules(p, cx),
            "nav" => self.pane_nav(p, cx),
            "sidebar" => self.pane_sidebar(p, cx),
            "study" => self.pane_study(p, cx),
            "models" => self.pane_models(p, cx),
            "plugins" => self.pane_plugins(p, cx),
            "reader" => self.pane_reader(p, cx),
            "theme" => self.pane_theme(p, cx),
            "auto" => self.pane_auto(p, cx),
            "rss" => self.pane_rss(p, cx),
            "data" => self.pane_data(p, cx),
            _ => Self::pane_about(p),
        };

        div()
            .flex()
            .flex_col()
            // 官方 console：`.page{padding:26px 26px 46px}`（这里是设置页自己画的外层）
            .px(px(26.))
            .pt(px(26.))
            .pb(px(46.))
            .child(head)
            .child(
                div()
                    .mt(px(0.))
                    .flex()
                    .w_full()
                    .min_w(px(0.))
                    .items_start()
                    .gap(px(16.))
                    .child(rail)
                    .child({
                        let name = PANES
                            .iter()
                            .find(|(k, _)| *k == self.pane_of())
                            .map(|(_, n)| *n)
                            .unwrap_or("");
                        card(p)
                            .flex_1()
                            .min_w(px(0.))
                            .child(
                                div()
                                    .text_size(px(15.))
                                    .font_weight(FontWeight::BOLD)
                                    .line_height(px(20.))
                                    .mb(px(8.))
                                    .child(name.to_string()),
                            )
                            .child(pane)
                    }),
            )
    }

    fn pane_play(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(
            p,
            Pick::Speed,
            "默认播放速度",
            "新单集开始播放时使用",
            &["0.75×", "1×", "1.25×", "1.5×", "1.75×", "2×"],
            cx,
        ));
        let auto_next = self.prefs.auto_next;
        out = out.child(self.toggle_row(
            p,
            Togg::AutoNext,
            "自动连续播放",
            "等于「播完之后：连续播放」，关掉就是播完即停",
            auto_next,
            cx,
        ));
        let remember = self.prefs.remember;
        out = out.child(self.toggle_row(
            p,
            Togg::Remember,
            "记住播放位置",
            "下次打开单集从上次位置继续",
            remember,
            cx,
        ));
        out = out.child(self.pick_row(
            p,
            Pick::Lang,
            "默认文字稿语言",
            "进入播放器时显示的语言",
            &["English", "中文", "双语"],
            cx,
        ));
        out = out.child(self.pick_row(
            p,
            Pick::Advance,
            "实时字幕提前量",
            "识别跑到播放前面多少秒；0 表示只跟随播放",
            &[
                "0 秒（跟随播放）",
                "15 秒",
                "30 秒",
                "1 分钟",
                "2 分钟",
                "5 分钟",
            ],
            cx,
        ));
        let single = self.prefs.single_stream;
        out = out.child(self.toggle_row(
            p,
            Togg::SingleStream,
            "单流播放",
            "播放和识别共用同一份音频字节；视频集只下音轨",
            single,
            cx,
        ));
        out = out.child(self.pick_row(
            p,
            Pick::QueueOrder,
            "队列顺序",
            "自动续播和队列取集时的顺序",
            &["顺序", "优先未听", "随机"],
            cx,
        ));
        out = out.child(self.pick_row(
            p,
            Pick::VolCap,
            "音量上限（均衡）",
            "把过大音量压到统一上限；不改变单集响度曲线",
            &["100%", "90%", "80%", "70%"],
            cx,
        ));
        let ads = self.prefs.skip_ads;
        out = out.child(self.toggle_row(
            p,
            Togg::SkipAds,
            "自动跳过广告（实验）",
            "总开关：按逐句标签和广告区间跳过；只对「离线音频 + 本机文字稿」的单集生效，可能误判",
            ads,
            cx,
        ));
        out = out.child(self.pick_row(
            p,
            Pick::SkipLevel,
            "跳过级别",
            "1 只跳广告；2 加自我推广（订阅/周边/巡演）；3 再加寒暄跑题（高误判档）",
            &["1 · 只跳广告", "2 · 广告 + 推广", "3 · 再加寒暄"],
            cx,
        ));
        let sil = self.prefs.skip_silence;
        out = out.child(self.toggle_row(
            p,
            Togg::SkipSilence,
            "跳过静音（实验）",
            "仅本地/离线音频可分析；静音超过 1.2 秒时跳过，可能吃掉停顿",
            sil,
            cx,
        ));
        let loud = self.prefs.loudness;
        out = out.child(self.toggle_row(
            p,
            Togg::Loudness,
            "响度均衡（实验）",
            "用动态压缩压低忽大忽小；仅本地/离线音频，跨域音频不启用",
            loud,
            cx,
        ));
        let chad = self.prefs.skip_chapter_ads;
        out = out.child(self.toggle_row(
            p,
            Togg::SkipChapterAds,
            "跳过广告章节（实验）",
            "章节标题包含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章",
            chad,
            cx,
        ));
        out
    }

    fn pane_modules(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(section(p, "页面模块", "关闭后侧边栏入口和整页一起隐藏"));
        for (id, name, sub) in PAGE_MODULES {
            let on = self.module_on(id);
            out = out.child(self.toggle_row(p, Togg::Module(id), name, sub, on, cx));
        }
        out = out.child(div().mt(px(18.)).child(section(
            p,
            "播放器模块",
            "关闭后入口和后台能力一起停用",
        )));
        for (id, name, sub, wired) in PLAYER_MODULES {
            let on = self.module_on(id);
            if wired {
                out = out.child(self.toggle_row(p, Togg::Module(id), name, sub, on, cx));
            } else {
                out = out.child(row(p, name, sub, unsupported(p, "本机没有对应引擎")));
            }
        }
        out.child(note(
            p,
            "首页、播客库、播放器、设置是核心模块，不提供关闭。",
        ))
    }

    fn pane_nav(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(section(p, "底栏", "4 个主槽，最右固定「更多」"));
        for (i, name) in ["首页", "播客库", "搜索", "更多"].into_iter().enumerate() {
            // 槽位胶囊原来只有样式没有监听，点下去零反应。底栏属于手机形态，
            // 桌面这一格改成「看得懂 + 点了有反馈」：点击说明为什么这里不渲染。
            let fixed = i == 3;
            out = out.child(row(
                p,
                &format!("槽 {}", i + 1),
                if fixed {
                    "固定槽，不可改"
                } else {
                    "仅移动端渲染 · 桌面用左侧工作台切换"
                },
                div()
                    .id(("nav-slot", i))
                    .px(px(10.))
                    .py(px(5.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(11.))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.ink).text_color(p.ink))
                    .child(name.to_string())
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.toast(
                            if fixed {
                                "底栏第 4 槽固定是「更多」，桌面形态不渲染底栏。"
                            } else {
                                "底栏只在手机形态渲染；桌面请在左侧工作台切换页面。"
                            },
                            cx,
                        );
                    })),
            ));
        }
        out.child(note(
            p,
            "底栏属于移动端形态：桌面 1440×900 没有底栏，这里保留官方槽位只作对照。",
        ))
    }

    fn pane_sidebar(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        // 顺序表按官方做法存 id 序列，缺的按默认补齐
        if self.prefs.sidebar_order.is_empty() {
            self.prefs.sidebar_order = crate::app::AppState::nav_items()
                .iter()
                .map(|(id, _, _)| id.to_string())
                .collect();
        }
        let mut out = div().flex().flex_col();
        out = out.child(section(
            p,
            "工作台",
            "拖动排序暂未启用，用 ↑↓ 调整；右侧开关管显示",
        ));
        let items = crate::app::AppState::nav_items();
        let order = self.prefs.sidebar_order.clone();
        for (pos, id) in order.iter().enumerate() {
            let Some((_icon, label, _)) = items.iter().find(|(i, _, _)| i == id) else {
                continue;
            };
            let shown = !self.prefs.nav_hidden.iter().any(|h| h == id);
            let id_owned = id.clone();
            let id_up = id.clone();
            let id_dn = id.clone();
            let controls = div()
                .flex()
                .items_center()
                .gap(px(6.))
                .child(
                    div()
                        .id(("up", pos))
                        .size(px(24.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()))
                        .child(div().text_size(px(12.)).text_color(p.muted).child("↑"))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if let Some(i) =
                                this.prefs.sidebar_order.iter().position(|x| x == &id_up)
                            {
                                if i > 0 {
                                    this.prefs.sidebar_order.swap(i, i - 1);
                                    this.save();
                                    cx.notify();
                                }
                            }
                        })),
                )
                .child(
                    div()
                        .id(("dn", pos))
                        .size(px(24.))
                        .flex()
                        .items_center()
                        .justify_center()
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .cursor_pointer()
                        .hover(|s| s.bg(p.wash()))
                        .child(div().text_size(px(12.)).text_color(p.muted).child("↓"))
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let n = this.prefs.sidebar_order.len();
                            if let Some(i) =
                                this.prefs.sidebar_order.iter().position(|x| x == &id_dn)
                            {
                                if i + 1 < n {
                                    this.prefs.sidebar_order.swap(i, i + 1);
                                    this.save();
                                    cx.notify();
                                }
                            }
                        })),
                )
                .child(
                    ui::switch(p, shown)
                        .id(("sh", pos))
                        .cursor_pointer()
                        .on_click(cx.listener(move |this, _, _, cx| {
                            let has = this.prefs.nav_hidden.iter().any(|h| h == &id_owned);
                            if has {
                                this.prefs.nav_hidden.retain(|h| h != &id_owned);
                            } else {
                                this.prefs.nav_hidden.push(id_owned.clone());
                            }
                            this.save();
                            cx.notify();
                        })),
                );
            out = out.child(row(p, label, "", controls));
        }
        out = out.child(
            div().mt(px(14.)).flex().justify_end().child(
                div()
                    .id("side-reset")
                    .px(px(12.))
                    .py(px(7.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(11.5))
                    .text_color(p.muted)
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.ink).text_color(p.ink))
                    .child("恢复默认")
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.sidebar_order.clear();
                        this.prefs.nav_hidden.clear();
                        this.save();
                        cx.notify();
                    })),
            ),
        );
        out.child(note(
            p,
            "模块开关关闭时，入口仍会隐藏；这里只控制侧边栏顺序和显示。",
        ))
    }

    fn pane_study(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let base = self.prefs.ai_base.clone();
        let provider = if base.contains("openai.com") {
            0
        } else if base.contains("localhost") || base.contains("127.0.0.1") {
            1
        } else if base.is_empty() {
            usize::MAX
        } else {
            2
        };
        let mut chips = div().flex().gap(px(8.));
        for (i, (label, url)) in [
            ("OpenAI", "https://api.openai.com/v1"),
            ("本地 Ollama", "http://127.0.0.1:11434/v1"),
            ("自定义", ""),
        ]
        .iter()
        .enumerate()
        {
            let on = provider == i;
            let url = url.to_string();
            chips = chips.child(
                div()
                    .id(("prov", i))
                    .px(px(12.))
                    .py(px(6.))
                    .rounded(p.r(6.))
                    .when(on, |el| el.bg(p.accent).text_color(p.on_accent))
                    .when(!on, |el| {
                        el.border_1().border_color(p.line).text_color(p.muted)
                    })
                    .text_size(px(11.5))
                    .cursor_pointer()
                    .child(*label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        if i < 2 {
                            this.prefs.ai_base = url.clone();
                            this.after_field_edit(crate::form::Field::AiBase);
                        }
                        cx.notify();
                    })),
            );
        }
        out = out.child(row(
            p,
            "服务商",
            "选服务商会自动填默认地址；也可点「自定义」后手填完整 endpoint",
            chips,
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::AiBase,
            "AI 接口地址",
            "OpenAI 兼容的 /v1 根地址",
            260.,
            cx,
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::AiKey,
            "API Key",
            "只存在本机存档里，不写日志",
            260.,
            cx,
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::AiModel,
            "模型",
            "建议支持中文的通用模型，如 gpt-4o-mini",
            260.,
            cx,
        ));
        let probing = self.rt.ai_probe.is_some();
        out = out.child(row(
            p,
            "连接测试",
            "真发一次 GET {base}/models，带 Bearer Key，结果显示在右下角",
            div()
                .id("ai-probe")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .bg(p.accent)
                .text_color(p.on_accent)
                .text_size(px(11.5))
                .cursor_pointer()
                .child(if probing {
                    "连接中…"
                } else {
                    "测试连接"
                })
                .on_click(cx.listener(|this, _, _, cx| {
                    this.probe_ai(cx);
                    cx.notify();
                })),
        ));
        // 官方是原生 select；这里做成点击轮转的芯片，落盘 state.json（study_lang）
        let lang = self.prefs.study_lang.min(2);
        let label = ["简体中文", "繁體中文", "English"][lang as usize];
        out = out.child(row(
            p,
            "讲解语言",
            "释义、语法与整集摘要使用的语言",
            div()
                .id("study-lang")
                .flex()
                .items_center()
                .gap(px(8.))
                .h(px(30.))
                .px(px(10.))
                .border_1()
                .border_color(p.line)
                .rounded(p.r(6.))
                .text_size(px(11.5))
                .text_color(p.ink)
                .cursor_pointer()
                .child(label)
                .child(icons::icon("chevron_down", 11., p.muted))
                .on_click(cx.listener(|this, _, _, cx| {
                    this.prefs.study_lang = (this.prefs.study_lang + 1) % 3;
                    cx.notify();
                })),
        ));
        out.child(note(
            p,
            "Key 与地址存在本机 state.json；这个探针只做「连得通吗」的真请求，不内置逐句讲解的提示词。",
        ))
    }

    fn pane_models(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let dirs = model_dirs();
        let here = model_root();
        let used = dirs
            .iter()
            .find(|(n, _)| *n == self.prefs.asr_model)
            .map(|(n, _)| n.clone());
        out = out.child(row(
            p,
            "本机识别模型",
            "实时字幕用流式模型；整集预转写用离线 Whisper。与真壳共用同一目录",
            div()
                .text_size(px(10.5))
                .text_color(p.muted)
                .child(if dirs.is_empty() {
                    "未安装".to_string()
                } else {
                    format!("已安装 {} 个", dirs.len())
                }),
        ));
        for (i, (name, size)) in dirs.iter().enumerate() {
            let title = model_label(name);
            let on = used.as_deref() == Some(name.as_str());
            let path = here.join(name);
            let pick_name = name.clone();
            let mut right = div().flex().items_center().gap(px(8.));
            if on {
                right = right.child(
                    div()
                        .px(px(8.))
                        .py(px(3.))
                        .rounded(p.r(5.))
                        .bg(p.accent)
                        .text_size(px(10.))
                        .text_color(p.panel)
                        .child("使用中"),
                );
            }
            right = right
                .child(
                    div()
                        .id(("md-open", i))
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("打开目录")
                        .on_click(move |_, _, _| {
                            let _ = std::process::Command::new("explorer")
                                .arg(path.to_string_lossy().to_string())
                                .spawn();
                        }),
                )
                .child(
                    div()
                        .id(("md-use", i))
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.))
                        .text_color(if on { p.muted } else { p.ink })
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink))
                        .child(if on { "已选用" } else { "设为实时" })
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.prefs.asr_model = pick_name.clone();
                            this.save();
                            cx.notify();
                        })),
                );
            out = out.child(row(
                p,
                &title,
                &format!("{} · {}", name, human(*size)),
                right,
            ));
        }
        // 整集预转写：真壳靠 WebView 里的 WASM，本机没有 WebView —— 走同一条管线的
        // Python 3.10 + faster-whisper（AGENTS.md 指定），有引擎就真转，没有就照实说原因。
        let eng = crate::asr::engine();
        let (asr_txt, asr_bad) = self.rt.asr_status.clone().unwrap_or_else(|| {
            if eng.ok {
                (format!("引擎就绪 · {}", eng.why), false)
            } else {
                (eng.why.clone(), true)
            }
        });
        let mut asr_right = div().flex().items_center().gap(px(10.)).child(
            div()
                .text_size(px(10.5))
                .text_color(if asr_bad { p.accent } else { p.muted })
                .child(asr_txt),
        );
        if eng.ok {
            asr_right = asr_right.child(
                div()
                    .id("asr-run")
                    .px(px(10.))
                    .py(px(5.))
                    .rounded(p.r(6.))
                    .border_1()
                    .border_color(p.line)
                    .text_size(px(11.))
                    .text_color(if self.rt.asr_busy { p.dim } else { p.ink })
                    .cursor_pointer()
                    .hover(|s| s.border_color(p.ink))
                    .child(if self.rt.asr_busy {
                        "转写中…"
                    } else {
                        "转写当前集"
                    })
                    .on_click(cx.listener(|this, _, _, cx| {
                        this.transcribe_current(cx);
                    })),
            );
        }
        out = out.child(row(
            p,
            "整集预转写（离线）",
            "独立于实时字幕模型；整集离线跑完写进本集文字稿，缺中文的句子可接着自动翻译",
            asr_right,
        ));
        out = out.child(row(
            p,
            "模型来源",
            "官方：模型管理只在桌面版可用；网页版固定使用内置的 WASM 模型。",
            div()
                .text_size(px(10.5))
                .text_color(p.muted)
                .child("共享真壳目录"),
        ));
        out.child(note(
            p,
            "这一栏读的是真壳已经装好的模型目录，两边同一份文件；下载与删除留在真壳里做，免得动到真壳正在用的模型。词级文字稿在本探针里直接读站点转好的 JSON。",
        ))
    }

    fn pane_plugins(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(row(
            p,
            "本机插件",
            "桌面版随应用内置若干官方插件，可在这里逐个开关；网页版不加载本地插件",
            div()
                .flex()
                .gap(px(8.))
                .child(
                    div()
                        .id("plug-in")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("导入插件")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let Some(dir) = pick_dir("选一个插件目录") else {
                                return;
                            };
                            let files: Vec<String> = std::fs::read_dir(&dir)
                                .map(|rd| {
                                    rd.filter_map(|e| e.ok())
                                        .map(|e| e.file_name().to_string_lossy().to_string())
                                        .filter(|n| {
                                            n.ends_with(".json")
                                                || n.ends_with(".js")
                                                || n.ends_with(".css")
                                        })
                                        .collect()
                                })
                                .unwrap_or_default();
                            let dst = plugins_dir();
                            let _ = std::fs::create_dir_all(&dst);
                            let mut copied = 0;
                            for f in files.iter() {
                                if std::fs::copy(dir.join(f), dst.join(f)).is_ok() {
                                    copied += 1;
                                }
                            }
                            this.toast(
                                &format!(
                                    "复制 {copied} 个文件到本机插件目录（共 {}）",
                                    scan_plugins().len()
                                ),
                                cx,
                            );
                        })),
                )
                .child(
                    div()
                        .id("plug-dir")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("打开插件目录")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let dir = plugins_dir();
                            let _ = std::fs::create_dir_all(&dir);
                            let _ = std::process::Command::new("explorer").arg(&dir).spawn();
                            this.toast(&format!("已打开 {}", dir.display()), cx);
                        })),
                )
                .child(
                    div()
                        .id("plug-reload")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("重新加载")
                        .on_click(cx.listener(|this, _, _, cx| {
                            let list = scan_plugins();
                            this.toast(&format!("扫到 {} 个本机插件文件", list.len()), cx);
                        })),
                ),
        ));
        // 内置插件＝播放器那几个可开关模块，开关直接复用模块表
        for (id, name, sub) in [
            (
                "transcript",
                "字幕与文字稿",
                "关闭后书签/生词入口收起，但已有数据仍可看",
            ),
            ("exportShare", "导出与分享", "字幕导出与当前句分享图"),
            ("chapters", "章节", "章节列表与跳转"),
            ("offline", "离线下载", "下载按钮与离线列表"),
        ] {
            let on = self.module_on(id);
            out = out.child(self.toggle_row(p, Togg::Module(id), name, sub, on, cx));
        }
        // 广告区间 ADSCAN：真壳把这三项放在插件里（纯文本启发式，不碰音频指纹）。
        out = out.child(section(
            p,
            "广告区间 ADSCAN",
            "用字幕里的赞助句式找出疑似广告区间；纯文本启发式，不碰音频指纹",
        ));
        let skip_ads = self.prefs.skip_ads;
        out = out.child(self.toggle_row(
            p,
            Togg::SkipAds,
            "自动跳过广告（实验）",
            "总开关：按逐句标签和广告区间跳过；只对「离线音频 + 本机文字稿」的单集生效，可能误判",
            skip_ads,
            cx,
        ));
        out = out.child(self.pick_row(
            p,
            Pick::SkipLevel,
            "跳过级别",
            "1 只跳广告；2 加自我推广（订阅/周边/巡演）；3 再加寒暄跑题（高误判档）",
            &["1 · 只跳广告", "2 · 广告 + 推广", "3 · 再加寒暄"],
            cx,
        ));
        let skip_chapters = self.prefs.skip_chapter_ads;
        out = out.child(self.toggle_row(
            p,
            Togg::SkipChapterAds,
            "跳过广告章节（实验）",
            "章节标题包含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章",
            skip_chapters,
            cx,
        ));
        out.child(note(
            p,
            "插件状态跟播放器模块共用一份开关，改完立刻生效，不需要重新加载。",
        ))
    }

    fn pane_reader(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        let scale = format!("{:.0}%", self.prefs.reader_scale);
        out = out.child(self.slider_row(p, Slide::Scale, "字号", "文字稿缩放", &scale, cx));
        let lh = format!("{:.2}", self.prefs.reader_lh);
        out = out.child(self.slider_row(p, Slide::Lh, "行距", "行与行之间的距离", &lh, cx));
        let w = format!("{:.0}", self.prefs.reader_w);
        out = out.child(self.slider_row(p, Slide::Width, "阅读宽度", "正文最大宽度", &w, cx));
        let gap = format!("{:.0}", self.prefs.reader_gap);
        out = out.child(self.slider_row(p, Slide::Gap, "段间距", "句子之间的空隙", &gap, cx));
        let pend = format!("{:.0}%", self.prefs.reader_pending);
        out = out.child(self.slider_row(
            p,
            Slide::Pending,
            "未读文字强度",
            "未读词的不透明度",
            &pend,
            cx,
        ));
        let bi = self.prefs.bilingual;
        out = out.child(self.toggle_row(
            p,
            Togg::Bilingual,
            "双语对照",
            "中文行来自词级稿的 zh 字段",
            bi,
            cx,
        ));
        let subs = self.prefs.subtitles_on;
        out = out.child(self.toggle_row(
            p,
            Togg::Subtitles,
            "实时字幕",
            "播放器的逐词滚动条",
            subs,
            cx,
        ));
        let models_n = model_dirs().len();
        out = out.child(row(
            p,
            "识别模型",
            "实时字幕与整集预转写使用的模型，可下载、导入、删除",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    div()
                        .text_size(px(10.5))
                        .text_color(p.muted)
                        .child(format!("本机 {} 个", models_n)),
                )
                .child(
                    div()
                        .id("go-models")
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("模型管理")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.set_sec = 5;
                            cx.notify();
                        })),
                ),
        ));
        let tr = self.prefs.translate_auto;
        out = out.child(self.toggle_row(
            p,
            Togg::Translate,
            "自动翻译",
            "实时识别与缺失中文的句子自动译成目标语言（桌面版可用，网页版受跨域限制）",
            tr,
            cx,
        ));
        // ---- 翻译引擎（真壳 `TR.engine`：mymemory / google / azure / openai 兼容）----
        let engines: [(&str, &str); 4] = [
            ("mymemory", "MyMemory"),
            ("google", "Google"),
            ("azure", "Azure"),
            ("openai", "兼容接口"),
        ];
        let mut echips = div().flex().items_center().gap(px(6.));
        for (i, (id, label)) in engines.iter().enumerate() {
            let on = self.prefs.tr_engine == *id;
            let val = id.to_string();
            echips = echips.child(
                div()
                    .id(("tr-eng", i))
                    .px(px(11.))
                    .py(px(6.))
                    .rounded(p.r(6.))
                    .when(on, |el| el.bg(p.accent).text_color(p.on_accent))
                    .when(!on, |el| {
                        el.border_1().border_color(p.line).text_color(p.muted)
                    })
                    .text_size(px(11.5))
                    .cursor_pointer()
                    .child(*label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.tr_engine = val.clone();
                        this.save();
                        cx.notify();
                    })),
            );
        }
        out = out.child(row(
            p,
            "翻译引擎",
            "MyMemory / Google 免 Key；Azure 要 Key + 区域；兼容接口走 /chat/completions",
            echips,
        ));
        let mut tchips = div().flex().items_center().gap(px(6.));
        for (i, label) in ["简体中文", "繁體中文", "English"].into_iter().enumerate() {
            let on = self.prefs.tr_target == label;
            tchips = tchips.child(
                div()
                    .id(("tr-tgt", i))
                    .px(px(11.))
                    .py(px(6.))
                    .rounded(p.r(6.))
                    .when(on, |el| el.bg(p.accent).text_color(p.on_accent))
                    .when(!on, |el| {
                        el.border_1().border_color(p.line).text_color(p.muted)
                    })
                    .text_size(px(11.5))
                    .cursor_pointer()
                    .child(label)
                    .on_click(cx.listener(move |this, _, _, cx| {
                        this.prefs.tr_target = label.to_string();
                        this.save();
                        cx.notify();
                    })),
            );
        }
        out = out.child(row(p, "目标语言", "缺失中文的句子译成哪种语言", tchips));
        if self.prefs.tr_engine == "azure" || self.prefs.tr_engine == "openai" {
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrEndpoint,
                "翻译接口地址",
                if self.prefs.tr_engine == "openai" {
                    "OpenAI 兼容的 /v1 根地址（留空用 AI 接口那栏）"
                } else {
                    "Azure 翻译资源地址（留空用官方 global 端点）"
                },
                260.,
                cx,
            ));
            out = out.child(self.input_row(
                p,
                crate::form::Field::TrKey,
                "翻译 Key",
                "只存在本机存档里；Azure 与兼容接口必填",
                260.,
                cx,
            ));
            if self.prefs.tr_engine == "openai" {
                out = out.child(self.input_row(
                    p,
                    crate::form::Field::TrModel,
                    "翻译模型",
                    "留空用 gpt-4o-mini",
                    260.,
                    cx,
                ));
            } else {
                out = out.child(row(
                    p,
                    "Azure 区域",
                    "资源所在区域，如 eastasia；全球资源可留空",
                    div()
                        .id("tr-region")
                        .px(px(10.))
                        .py(px(6.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(if self.prefs.tr_region.is_empty() {
                            p.dim
                        } else {
                            p.ink
                        })
                        .cursor_text()
                        .child(if self.prefs.tr_region.is_empty() {
                            "eastasia".to_string()
                        } else {
                            self.prefs.tr_region.clone()
                        })
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.prefs.tr_region = if this.prefs.tr_region.is_empty() {
                                "eastasia".into()
                            } else {
                                String::new()
                            };
                            this.save();
                            cx.notify();
                        })),
                ));
            }
        }
        let cache_n = crate::translate::cache_len();
        out = out.child(row(
            p,
            "翻译缓存",
            "译过的句子落本机 translate-cache.json，跨集复用；清空后下次播放重新翻",
            div()
                .flex()
                .items_center()
                .gap(px(8.))
                .child(
                    div()
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .child(format!("{cache_n} 条")),
                )
                .child(
                    div()
                        .id("tr-clear")
                        .px(px(10.))
                        .py(px(5.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("清空")
                        .on_click(cx.listener(|this, _, _, cx| {
                            crate::translate::clear_cache();
                            this.toast("翻译缓存已清空", cx);
                            cx.notify();
                        })),
                ),
        ));
        let probing = self.rt.tr_probe.is_some();
        let (status, bad) = self.rt.tr_status.clone().unwrap_or_else(|| {
            if !self.prefs.translate_auto {
                ("未开启".to_string(), false)
            } else if !self.tr_ready() {
                ("还缺 API Key".to_string(), true)
            } else {
                ("就绪".to_string(), false)
            }
        });
        let mut test = div().flex().items_center().gap(px(10.)).child(
            div()
                .id("tr-probe")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .bg(p.accent)
                .text_color(p.on_accent)
                .text_size(px(11.5))
                .cursor_pointer()
                .child(if probing {
                    "翻译中…"
                } else {
                    "测试翻译"
                })
                .on_click(cx.listener(|this, _, _, cx| {
                    this.probe_translate(cx);
                })),
        );
        test = test.child(
            div()
                .text_size(px(11.))
                .text_color(if bad { p.accent } else { p.muted })
                .child(status),
        );
        out = out.child(row(
            p,
            "翻译测试",
            "真发一次请求，翻一句固定英文；结果显示在右侧",
            test,
        ));
        out
    }

    fn pane_theme(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let now_kind = self.prefs.kind;
        let now_pack = self.prefs.pack;
        // 官方 `.theme-grid`：4 列等宽（卡宽 = (面板宽 - 3×10) / 4，1120 下 196），
        // 12 张内置卡 + 第 4 行第 1 张「存为自定义主题」。
        type Card = (
            &'static str,
            Option<&'static str>,
            Palette,
            bool,
            Option<Kind>,
            Option<Pack>,
        );
        let mut cards: Vec<Card> = vec![];
        for k in Kind::ALL {
            cards.push((
                k.label(),
                None,
                k.palette(),
                now_pack == Pack::None && now_kind == k,
                Some(k),
                None,
            ));
        }
        for pk in Pack::PACKS {
            cards.push((
                pk.label(),
                Some("竖栏档"),
                now_kind.palette().with_pack(pk),
                now_pack == pk,
                None,
                Some(pk),
            ));
        }
        let mut groups: Vec<Vec<AnyElement>> = Vec::new();
        for (i, (label, eyebrow, kp, on, kk, pp)) in cards.iter().enumerate() {
            let label = *label;
            let eyebrow = *eyebrow;
            let kp = kp.clone();
            let on = *on;
            let kk = *kk;
            let pp = *pp;
            let (sw_bg, sw_accent, sw_a2) = match (kk, pp) {
                (Some(k), _) => {
                    let (b, a) = sw_of_kind(k);
                    (b, a, a)
                }
                (_, Some(pk)) => sw_of_pack(pk),
                _ => sw_of_pack(Pack::None),
            };
            // 官方两套外观：
            //  - 基础主题卡 = `.theme-card`，底色 `--panel`、边线 `--line`、名字 `--muted` 全部取该主题自己的变量；
            //  - 主题包卡 = `.theme-card.custom-card`，卡壳取**当前**主题（播控台）的 panel/line/muted，
            //    只有预览条 `.sw` 用它自己的底色（`data-custom-preset` 内联 style），右侧 `b` 块 = 包 accent2 @ .85、宽 26%。
            let (card_bg, card_line, card_ink) = if pp.is_some() {
                (p.panel, p.line, p.muted)
            } else {
                (kp.panel, kp.line, kp.muted)
            };
            let card_ink = if on && pp.is_none() { kp.ink } else { card_ink };
            let cell = div()
                .relative()
                .id(("thc", i))
                .flex_1()
                .min_w(px(0.))
                .h(px(82.5))
                .p(px(9.))
                .flex()
                .flex_col()
                .items_center()
                .justify_center()
                .gap(px(8.))
                .rounded(p.r(if p.sharp { 0. } else { 11. }))
                .bg(card_bg)
                .border_1()
                .border_color(if on { p.accent_ink } else { card_line })
                .cursor_pointer()
                .when(on, |d| {
                    // 真壳：`box-shadow: inset 0 0 0 1px var(--accent)`
                    d.shadow(vec![BoxShadow {
                        color: p.accent.opacity(0.9).into(),
                        blur_radius: px(0.),
                        spread_radius: px(1.),
                        inset: true,
                        offset: point(px(0.), px(0.)),
                    }])
                })
                .child(
                    div()
                        .w_full()
                        .h(px(38.))
                        .relative()
                        .rounded(p.r(7.))
                        .bg(rgb(sw_bg))
                        .border_1()
                        .border_color(if kp.dark {
                            rgba(0xffffff30)
                        } else {
                            kp.ink.opacity(0.18)
                        })
                        // 包卡右侧 `b` 块：top/bottom 都贴边（压在 accent 条上也照样叠），宽 26%，opacity .85
                        .when(pp.is_some(), |d| {
                            d.child(
                                div()
                                    .absolute()
                                    .top(px(0.))
                                    .right(px(0.))
                                    .bottom(px(0.))
                                    .w(relative(0.26))
                                    .bg(rgb(sw_a2).opacity(0.85)),
                            )
                        })
                        .child(
                            div()
                                .absolute()
                                .left(px(0.))
                                .right(px(0.))
                                .bottom(px(0.))
                                .h(px(8.))
                                .bg(rgb(sw_accent)),
                        ),
                )
                .child(
                    div().h(px(13.75)).w_full().flex().justify_center().child(
                        div()
                            .text_size(px(11.))
                            .text_color(card_ink)
                            .child(label.to_string()),
                    ),
                )
                // 包卡的小标「竖栏档」绝对贴在卡片左下（left 8 / bottom 7，11px 600，字距 .08em）
                .when_some(eyebrow, |d, e| {
                    d.child(
                        div()
                            .absolute()
                            .left(px(8.))
                            .bottom(px(7.))
                            .text_size(px(11.))
                            .text_color(p.muted)
                            .child(ui::tracked(e)),
                    )
                })
                .on_click(cx.listener(move |this, _, _, cx| {
                    if let Some(k) = kk {
                        this.prefs.kind = k;
                        this.prefs.pack = Pack::None;
                    }
                    if let Some(pk) = pp {
                        this.prefs.pack = pk;
                    }
                    this.save();
                    cx.notify();
                }));
            if i % 4 == 0 {
                groups.push(Vec::new());
            }
            groups.last_mut().unwrap().push(cell.into_any_element());
        }
        let mut rows: Vec<Div> = Vec::new();
        for g in groups {
            let mut line = div().flex().w_full().gap(px(10.));
            for c in g {
                line = line.child(c);
            }
            rows.push(line);
        }
        // 第 13 张：与卡片同宽同高
        let custom = div()
            .id("theme-custom")
            .w(px(196.))
            .h(px(82.5))
            .flex()
            .flex_col()
            .items_center()
            .justify_center()
            .gap(px(4.))
            .rounded(p.r(if p.sharp { 0. } else { 11. }))
            .border_1()
            .border_color(p.line2)
            .cursor_pointer()
            .hover(|s| s.border_color(p.muted))
            .child(div().text_size(px(20.)).text_color(p.muted).child("＋"))
            .child(
                div()
                    .text_size(px(10.5))
                    .text_color(p.muted)
                    .child("存为自定义主题"),
            )
            .on_click(cx.listener(|this, _, _, cx| {
                this.ui.field_focus = Some(crate::form::Field::ThemeName);
                cx.notify();
            }));
        rows.push(div().flex().w_full().gap(px(10.)).child(custom));

        // 真壳网格：列间 10、行间 14
        // 真壳 `.theme-grid` 顶边在 271（标题 baseline 253、行高 20、标题底距 6）；
        // 通用标题的 mb 是 8，这里把网格上提 4px 让首行卡顶边落在 271。
        let mut grid = div().flex().flex_col().w_full().gap(px(10.)).mt(px(-4.));
        for r in rows {
            grid = grid.child(r);
        }

        // ---- 自定义主题表单（官方 #themeForm 的字段顺序）----
        let mut chips = div().flex().items_center().gap(px(6.));
        for (id, key, label) in [
            ("base", "skel-base", "默认结构 base"),
            ("a", "skel-a", "变体 a"),
            ("b", "skel-b", "变体 b"),
            ("c", "skel-c", "变体 c"),
        ] {
            let on = self.prefs.skeleton == id;
            chips = chips.child(ui::chip(p, label, on).id(key).cursor_pointer().on_click(
                cx.listener(move |this, _, _, cx| {
                    this.prefs.skeleton = id.to_string();
                    this.save();
                    cx.notify();
                }),
            ));
        }

        let btn = |label: &'static str, key: &'static str, filled: bool| {
            ui::pill_button(p, label, filled).id(key).cursor_pointer()
        };

        let form = div()
            .mt(px(12.))
            .flex()
            .flex_col()
            .child(section(p, "自定义主题", "桌面读「CSS 覆盖」＋「手机 CSS」；手机只读「手机 CSS」。"))
            .child(self.input_row(
                p,
                crate::form::Field::ThemeName,
                "主题名称",
                "存成网格卡片时用这个名字；留空自动编号",
                300.,
                cx,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::Css,
                "CSS 覆盖",
                "桌面与手机共用；手机版式是独立骨架，建议把手机专用的写进下一格",
                800.,
                cx,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::ThemeMobile,
                "手机 CSS",
                "只作用于手机版；留空则沿用来源主题的手机层",
                800.,
                cx,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::Html,
                "HTML 区块",
                "显示在首页顶部；给顶层元素加 data-zone=\"reader\" / \"player\" 可分别投到阅读页、手机播放页，不加标记仍进首页",
                800.,
                cx,
            ))
            .child(row(
                p,
                "结构（骨架）",
                "整块换掉区域；保存后会重载页面。",
                chips,
            ))
            .child(self.input_row(
                p,
                crate::form::Field::Region,
                "区域覆盖 JSON",
                "可空：shell / topbar / home / reader-top / dock",
                800.,
                cx,
            ))
            .child(
                div()
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .py(px(14.))
                    .child(btn("保存并应用", "thb-save", true).on_click(cx.listener(
                        |this, _, _, cx| {
                            this.save();
                            this.toast("已保存并应用自定义主题", cx);
                        },
                    )))
                    .child(btn("停用", "thb-off", false).on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.css_override.clear();
                        this.prefs.theme_mobile.clear();
                        this.prefs.html_override.clear();
                        this.prefs.region_json.clear();
                        this.save();
                        this.toast("已停用自定义主题，回到内置主题", cx);
                        cx.notify();
                    })))
                    .child(btn("插入模板", "thb-tpl", false).on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.css_override =
                            ":root{\n  --accent:#8fb3ff;\n  --surface-1:#141821;\n}".to_string();
                        cx.notify();
                    })))
                    .child(btn("导入主题", "thb-in", false).on_click(cx.listener(|this, _, _, cx| {
                        if let Some(path) = pick_file(&["json"], "导入主题（theme.json）") {
                            if let Ok(text) = std::fs::read_to_string(&path) {
                                match serde_json::from_str::<serde_json::Value>(&text) {
                                    Ok(v) => {
                                        let get = |k: &str| {
                                            v.get(k).and_then(|x| x.as_str()).unwrap_or("").to_string()
                                        };
                                        this.prefs.theme_name = get("name");
                                        this.prefs.css_override = v
                                            .get("css")
                                            .and_then(|x| x.as_str())
                                            .unwrap_or("")
                                            .to_string();
                                        this.prefs.theme_mobile = v
                                            .get("mobileCss")
                                            .and_then(|x| x.as_str())
                                            .unwrap_or("")
                                            .to_string();
                                        this.prefs.html_override = get("html");
                                        this.prefs.region_json = get("region");
                                        let sk = get("skeleton");
                                        if !sk.is_empty() {
                                            this.prefs.skeleton = sk;
                                        }
                                        this.save();
                                        this.toast("已导入主题并应用", cx);
                                    }
                                    Err(e) => {
                                        this.toast(&format!("主题文件解析失败：{e}"), cx);
                                    }
                                }
                            }
                        }
                        cx.notify();
                    })))
                    .child(btn("导出主题", "thb-out", false).on_click(cx.listener(|this, _, _, cx| {
                        let payload = serde_json::json!({
                            "name": this.prefs.theme_name,
                            "css": this.prefs.css_override,
                            "mobileCss": this.prefs.theme_mobile,
                            "html": this.prefs.html_override,
                            "region": this.prefs.region_json,
                            "skeleton": this.prefs.skeleton,
                        });
                        let name = if this.prefs.theme_name.is_empty() {
                            "my-theme.json".to_string()
                        } else {
                            format!("{}.json", this.prefs.theme_name)
                        };
                        if let Some(path) = save_file("json", &name, "导出主题") {
                            let _ = std::fs::write(
                                &path,
                                serde_json::to_string_pretty(&payload).unwrap_or_default(),
                            );
                            this.toast("主题已导出", cx);
                        }
                    })))
                    .child(btn("复制配置", "thb-copy", false).on_click(cx.listener(|this, _, _, cx| {
                        let payload = serde_json::json!({
                            "name": this.prefs.theme_name,
                            "css": this.prefs.css_override,
                            "mobileCss": this.prefs.theme_mobile,
                            "html": this.prefs.html_override,
                            "region": this.prefs.region_json,
                            "skeleton": this.prefs.skeleton,
                        });
                        crate::app::copy_to_clipboard(&payload.to_string());
                        this.toast("配置 JSON 已复制", cx);
                    })))
                    .child(btn("恢复默认", "thb-reset", false).on_click(cx.listener(|this, _, _, cx| {
                        this.prefs.theme_name.clear();
                        this.prefs.css_override.clear();
                        this.prefs.theme_mobile.clear();
                        this.prefs.html_override.clear();
                        this.prefs.region_json.clear();
                        this.prefs.skeleton = "base".to_string();
                        this.save();
                        this.toast("已恢复默认主题配置", cx);
                        cx.notify();
                    }))),
            )
            .child(note(
                p,
                "桌面读「CSS 覆盖」＋「手机 CSS」，手机只读「手机 CSS」（留空则用来源主题的手机层）。HTML 只接受静态标记：script / iframe / 内联事件会被移除。CSS 写坏导致界面不可读时，点「停用」即可立刻回到当前主题。",
            ));

        div().flex().flex_col().child(grid).child(form)
    }

    fn pane_auto(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(self.pick_row(
            p,
            Pick::Refresh,
            "定时刷新订阅",
            "按间隔在后台读取 feed，新单集进入收件箱；关闭则不自动刷新",
            &[
                "关闭",
                "每 1 小时",
                "每 2 小时",
                "每 4 小时",
                "每 8 小时",
                "每 12 小时",
                "每天",
                "每 3 天",
            ],
            cx,
        ));
        let subs = self.library.subscribed.len();
        out = out.child(row(
            p,
            "立即刷新",
            "手动检查所有订阅的新单集",
            div()
                .id("refresh-now")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(p.line)
                .text_size(px(11.5))
                .cursor_pointer()
                .hover(|s| s.border_color(p.ink))
                .child("立即刷新")
                .on_click(cx.listener(|this, _, _, cx| {
                    let before = this.library.episodes.len();
                    let fresh = crate::data::load();
                    let mut added = 0usize;
                    for e in fresh.episodes.iter() {
                        if !this.library.episodes.iter().any(|x| x.id == e.id) {
                            this.library.episodes.push(e.clone());
                            added += 1;
                        }
                    }
                    this.library.catalog = fresh;
                    if added > 0 {
                        this.library.inbox_read = false;
                    }
                    let msg = if added > 0 {
                        format!("刷新完成：新增 {added} 集（原来 {before} 集）")
                    } else {
                        "刷新完成：没有新单集".to_string()
                    };
                    this.toast(&msg, cx);
                })),
        ));
        out.child(note(
            p,
            &format!(
                "当前订阅 {subs} 档；刷新读的是本机 catalog.json，所以「新增」只会出现在目录文件被换掉的时候。新单集先进入「收件箱」。"
            ),
        ))
    }

    /// 订阅健康检查（本机、无网络）：重复 feed、非法地址、超过 90 天没更新。
    /// 90 天线按今天 2026-12-13 往前推，`latest` 是 ISO 日期，按字符串比较足够。
    pub fn check_subscriptions(&mut self, cx: &mut Context<Self>) {
        const CUTOFF: &str = "2026-09-14";
        let shows = self.library.catalog.shows.clone();
        let mut seen = std::collections::HashSet::new();
        let mut dup = 0;
        let mut bad = 0;
        let mut stale = 0;
        for s in shows.iter() {
            if !seen.insert(s.feed.clone()) {
                dup += 1;
            }
            if !s.feed.starts_with("http") {
                bad += 1;
            }
            // 没有 feed 的 lastBuildDate 时用最近一集日期兜底
            if let Some(ep) = self.library.episodes.iter().find(|e| e.slug == s.slug) {
                if ep.date.len() >= 10 && ep.date.as_str() < CUTOFF {
                    stale += 1;
                }
            }
        }
        self.toast(
            format!(
                "{} 个节目：重复 feed {}，非法地址 {}，超过 90 天没更新 {}",
                shows.len(),
                dup,
                bad,
                stale
            ),
            cx,
        );
    }

    fn pane_rss(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let mut out = div().flex().flex_col();
        out = out.child(
            div()
                .flex()
                .gap(px(8.))
                .mb(px(14.))
                .child(
                    div()
                        .id("rss-add")
                        .px(px(14.))
                        .py(px(8.))
                        .rounded(p.r(6.))
                        .bg(p.accent)
                        .text_color(p.on_accent)
                        .text_size(px(12.))
                        .font_weight(FontWeight::BOLD)
                        .cursor_pointer()
                        .child("＋ 添加 RSS")
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.ui.sheet = Some(crate::app::Sheet::AddRss);
                            cx.notify();
                        })),
                )
                .child(
                    div()
                        .id("opml-in")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("⇧ OPML 导入")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_import(cx))),
                )
                .child(
                    div()
                        .id("opml-out")
                        .px(px(12.))
                        .py(px(7.))
                        .rounded(p.r(6.))
                        .border_1()
                        .border_color(p.line)
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .cursor_pointer()
                        .hover(|s| s.border_color(p.ink).text_color(p.ink))
                        .child("⇩ OPML 导出")
                        .on_click(cx.listener(|this, _, _, cx| this.opml_export(cx))),
                ),
        );

        // 订阅清单：官方渲染成一行行 feed 卡片
        let subs: Vec<(String, String)> = self
            .library
            .catalog
            .shows
            .iter()
            .filter(|s| self.library.subscribed.contains(&s.slug))
            .map(|s| {
                (
                    s.name.clone(),
                    format!("已订阅 · {} 集 · {} 篇文字稿", s.episodes, s.transcripts),
                )
            })
            .collect();
        if subs.is_empty() {
            out = out.child(note(
                p,
                "还没有订阅。播客库里点「订阅」，或从上面的按钮加一个 feed。",
            ));
        }
        for (i, (title, author)) in subs.iter().enumerate() {
            out = out.child(
                row(
                    p,
                    title,
                    author.as_str(),
                    div().text_size(px(10.5)).text_color(p.muted).child("RSS"),
                )
                .id(("sub", i)),
            );
        }
        out = out.child(row(
            p,
            "订阅健康检查",
            "检查失效、重复和超过 90 天没更新的 feed",
            div()
                .id("sub-health")
                .flex()
                .items_center()
                .h(px(30.))
                .px(px(12.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(p.line)
                .text_size(px(11.5))
                .text_color(p.muted)
                .cursor_pointer()
                .child("检查")
                .on_click(cx.listener(|this, _, _, cx| this.check_subscriptions(cx))),
        ));
        out = out.child(self.input_row(
            p,
            crate::form::Field::Proxy,
            "网络代理",
            "音频与 feed 的 HTTP 请求都走它；留空直连",
            260.,
            cx,
        ));
        out.child(note(
            p,
            "桌面端没有跨域限制，这一行在官方是给浏览器用的 CORS 代理；这里改成真代理：填 http://host:port 后立刻作用到音频拉流。",
        ))
    }

    fn pane_data(&mut self, p: &Palette, cx: &mut Context<Self>) -> Div {
        let path = crate::store::path();
        let mut out = div().flex().flex_col();
        out = out.child(row(
            p,
            "导出本地数据",
            "订阅、进度、笔记、主题与排版设置",
            div()
                .id("data-export")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(p.line)
                .text_size(px(11.5))
                .cursor_pointer()
                .hover(|s| s.border_color(p.ink))
                .child("导出 JSON")
                .on_click(cx.listener(|this, _, _, cx| {
                    this.save();
                    let src = crate::store::path();
                    let dst = crate::store::dir().join("export.json");
                    let msg = match std::fs::copy(&src, &dst) {
                        Ok(_) => format!("已导出到 {}", dst.display()),
                        Err(e) => format!("导出失败：{e}"),
                    };
                    this.toast(&msg, cx);
                })),
        ));
        out = out.child(row(
            p,
            "从文件同步",
            "导入另一台设备导出的 JSON；合并订阅、进度、收藏和已听记录",
            div()
                .id("data-import")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(p.line)
                .text_size(px(11.5))
                .cursor_pointer()
                .hover(|s| s.border_color(p.ink))
                .child("导入 JSON")
                .on_click(cx.listener(|this, _, _, cx| {
                    let Some(path) = pick_file(&["json"], "导入本地数据") else {
                        return;
                    };
                    let msg = match std::fs::read_to_string(&path)
                        .map_err(|e| e.to_string())
                        .and_then(|t| {
                            serde_json::from_str::<crate::store::Saved>(&t)
                                .map_err(|e| e.to_string())
                        }) {
                        Ok(saved) => {
                            let subs = saved.subscribed.len();
                            let favs = saved.favorites.len();
                            this.rt.saved = saved;
                            this.restore();
                            this.save();
                            format!("已导入：{subs} 档订阅、{favs} 条摘录")
                        }
                        Err(e) => format!("导入失败：{e}"),
                    };
                    this.toast(&msg, cx);
                })),
        ));
        out = out.child(row(
            p,
            "清除本地数据",
            "只影响本机这份数据，不会动站点上的内容",
            div()
                .id("data-clear")
                .px(px(12.))
                .py(px(7.))
                .rounded(p.r(6.))
                .border_1()
                .border_color(p.line)
                .text_size(px(11.5))
                .text_color(p.muted)
                .cursor_pointer()
                .hover(|s| s.border_color(p.accent).text_color(p.ink))
                .child("清除")
                .on_click(cx.listener(|this, _, _, cx| {
                    let _ = std::fs::remove_file(crate::store::path());
                    this.library.favorites.clear();
                    this.library.downloaded.clear();
                    this.library.subscribed.clear();
                    this.library.notes.clear();
                    this.prefs.off_modules.clear();
                    this.prefs.nav_hidden.clear();
                    this.prefs.sidebar_order.clear();
                    this.prefs.auto_next = false;
                    this.prefs.remember = true;
                    this.prefs.skip_ads = false;
                    this.prefs.skip_chapter_ads = false;
                    this.prefs.lang = "both".into();
                    this.prefs.queue_order = "sequential".into();
                    this.prefs.vol_cap = 1.;
                    this.prefs.skip_level = 2;
                    this.prefs.auto_refresh_h = 0;
                    this.rt.saved = Default::default();
                    this.save();
                    this.toast("本机数据已清除（存档文件已删）", cx);
                })),
        ));
        out.child(note(p, &format!("存档位置：{}", path.display())))
    }

    fn pane_about(p: &Palette) -> Div {
        let kv = |k: &'static str, v: &'static str| {
            div()
                .flex()
                .justify_between()
                .gap(px(12.))
                .py(px(9.))
                .border_b_1()
                .border_color(p.line)
                .text_size(px(12.5))
                .text_color(p.muted)
                .child(k)
                .child(
                    div()
                        .font_weight(FontWeight::BOLD)
                        .text_color(p.ink)
                        .child(v),
                )
        };
        div()
            .flex()
            .flex_col()
            .child(kv("站点", "MyTranscript"))
            .child(kv("数据来源", "非官方 transcript 增强 RSS"))
            .child(kv("播放与订阅", "全部保存在本机"))
            .child(kv("重制", "GPUI 探针 · 1440×900"))
            .child(note(
                p,
                "站外播客的 feed 需要允许跨域；不允许时可在 RSS 设置里配置代理，或导入时粘贴 feed 内容。",
            ))
    }
}

/// 真壳的模型目录（与探针共用同一份）。
pub fn model_root() -> std::path::PathBuf {
    std::path::PathBuf::from(r"C:\ProgramData\MyTranscript\models")
}

fn dir_size(p: &std::path::Path) -> u64 {
    let Ok(rd) = std::fs::read_dir(p) else {
        return 0;
    };
    let mut n = 0u64;
    for e in rd.flatten() {
        let q = e.path();
        if q.is_dir() {
            n += dir_size(&q);
        } else if let Ok(m) = e.metadata() {
            n += m.len();
        }
    }
    n
}

fn human(b: u64) -> String {
    let mb = b as f64 / 1048576.0;
    if mb >= 1024. {
        format!("{:.1} GB", mb / 1024.)
    } else {
        format!("{:.0} MB", mb.max(1.))
    }
}

fn model_label(name: &str) -> String {
    match name {
        "en-mini" => "英文 · 迷你（实时）".into(),
        "en-standard" => "英文 · 标准（实时）".into(),
        "punct-en" => "英文标点模型".into(),
        "whisper-base-en" => "英文 · Whisper Base（离线）".into(),
        _ => name.to_string(),
    }
}

/// 列出模型目录里的真实模型（跳过隐藏目录与空目录）。
pub fn model_dirs() -> Vec<(String, u64)> {
    let root = model_root();
    let Ok(rd) = std::fs::read_dir(&root) else {
        return vec![];
    };
    let mut v: Vec<(String, u64)> = rd
        .flatten()
        .filter(|e| e.path().is_dir())
        .filter_map(|e| {
            let name = e.file_name().to_string_lossy().to_string();
            if name.starts_with('.') {
                return None;
            }
            let size = dir_size(&e.path());
            if size == 0 {
                return None;
            }
            Some((name, size))
        })
        .collect();
    v.sort_by(|a, b| a.0.cmp(&b.0));
    v
}

#[cfg(test)]
mod opml_tests {
    use super::{opml_outlines, xml_escape};

    #[test]
    fn reads_flat_and_nested_outlines() {
        let xml = r#"<?xml version="1.0"?>
<opml version="2.0"><head><title>t</title></head><body>
  <outline text="A &amp; B" title="A &amp; B" type="rss" xmlUrl="https://a.example/feed.xml"/>
  <outline text="分组">
    <outline text="C" type="rss" xmlUrl="https://c.example/rss"/>
  </outline>
</body></opml>"#;
        let pairs = opml_outlines(xml);
        assert_eq!(pairs.len(), 2, "{pairs:?}");
        assert_eq!(pairs[0].1, "https://a.example/feed.xml");
        assert_eq!(pairs[0].0, "A &amp; B"); // 只取原文，转义留给写回
        assert_eq!(pairs[1].1, "https://c.example/rss");
        assert!(pairs.iter().all(|(_, u)| u.starts_with("https://")));
    }

    #[test]
    fn escapes_roundtrip() {
        let name = "A & B <tag> \"q\"";
        let esc = xml_escape(name);
        assert!(esc.contains("&amp;") && esc.contains("&lt;") && esc.contains("&quot;"));
        // 写回后能被同一个解析器读出来（这里只校验属性不被提前截断）
        let xml = format!("<outline text=\"{esc}\" type=\"rss\" xmlUrl=\"https://x/y\"/>");
        let p = opml_outlines(&xml);
        assert_eq!(p.len(), 1);
        assert_eq!(p[0].1, "https://x/y");
    }
}
