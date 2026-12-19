//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use gpui::prelude::*;
use gpui::*;

use crate::theme::{Kind, Palette};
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

/// 页面模块（可开关，关闭后侧栏入口与整页一起隐藏）。
/// id 与真壳 `data-module` 一一对应，落盘 `off_modules` 与真壳同义。
pub const PAGE_MODULES: [(&str, &str, &str); 13] = [
    (
        "discover",
        "发现",
        "在线目录、在线搜索、添加 RSS 与 OPML 导入",
    ),
    ("search", "搜索", "全局搜索；包含「文字稿库」索引搜索"),
    ("local", "本地文件", "本地音频/视频扫描、播放列表、离线单集"),
    ("inbox", "收件箱", "订阅刷新发现的新单集列表"),
    ("queue", "播放队列", "待播队列与自动续播顺序"),
    ("history", "收听历史", "播放过的单集记录"),
    (
        "stats",
        "统计与年度回顾",
        "收听时长、节目分布、连续天数与年度总结",
    ),
    ("favorites", "收藏", "收藏的单集列表"),
    ("bookmarks", "书签", "按句收藏与跳回"),
    ("notes", "笔记", "单集笔记"),
    ("listening", "收听模式", "连续播放、单集、电台等模式选择"),
    (
        "radio",
        "电台",
        "全球直播电台目录、收藏与自建电台；播放走底栏和迷你窗",
    ),
    ("video", "视频播放页", "本地视频与 RSS 视频单集的播放页"),
];

/// 播放器模块（顺序与真壳 `#pane-modules` 下半段一致）。
pub const PLAYER_MODULES: [(&str, &str, &str, bool); 8] = [
    (
        "transcript",
        "文字稿",
        "关闭后播放器不再下载和显示逐词字幕，只保留音频播放",
        true,
    ),
    ("liveAsr", "实时识别", "实时 ASR、提前识别与模型管理", true),
    (
        "translate",
        "自动翻译",
        "字幕与实时识别结果的自动翻译",
        true,
    ),
    ("floatWindow", "悬浮窗", "桌面悬浮文字稿窗口", true),
    ("chapters", "章节", "章节列表与章节跳转", true),
    (
        "offline",
        "离线下载",
        "单集下载按钮与离线列表；整集下载会同时保存词级文字稿",
        true,
    ),
    ("exportShare", "导出与分享", "字幕导出和当前句分享图", true),
    (
        "study",
        "AI 学英语",
        "句子学习卡、整集总结与主题时间戳、生词本；关闭后不显示入口、不发起 LLM 请求",
        true,
    ),
];

/// 旧版界面拿图标名当模块 id（`compass` / `folder` / `list` ...），
/// 载入老存档或在导航里按图标判断时统一折到真壳语义 id。
pub fn canonical_module(id: &str) -> &str {
    match id {
        "compass" => "discover",
        "folder" => "local",
        "download" | "downloads" => "offline",
        "list" => "queue",
        "chart" => "stats",
        "star" => "favorites",
        "bookmark" => "bookmarks",
        "note" => "notes",
        "modes" | "headphones" => "listening",
        // 内置插件页里的开关与「模块开关」共用同一项能力：关任一处，两处都显示为关。
        "plugin:downloads" => "offline",
        "plugin:subtitles" => "transcript",
        "plugin:study" => "study",
        other => other,
    }
}

/// 单选项的键：点一下就落到 `apply_pick` 里对应的状态字段。
/// 文案/选项/落盘值在 `settings/spec.rs` 的表里，这里只留「有哪几项」。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Pick {
    Speed,
    QueueOrder,
    VolCap,
    SkipLevel,
    Lang,
    Advance,
    Refresh,
    TrEngine,
    TrTarget,
    AutoCount,
    AutoCap,
    AiProvider,
}

impl Pick {
    /// 枚举的完整清单：`spec.rs` 的覆盖测试与表下标都从这里取（加变体忘了加表会在这里露馅）。
    pub const ALL: [Pick; 12] = [
        Pick::Speed,
        Pick::QueueOrder,
        Pick::VolCap,
        Pick::SkipLevel,
        Pick::Lang,
        Pick::Advance,
        Pick::Refresh,
        Pick::TrEngine,
        Pick::TrTarget,
        Pick::AutoCount,
        Pick::AutoCap,
        Pick::AiProvider,
    ];
}

/// 滑杆的键：官方阅读面板的五根 range。
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Slide {
    Scale,
    Lh,
    Width,
    Gap,
    Pending,
}

impl Slide {
    pub const ALL: [Slide; 5] = [
        Slide::Scale,
        Slide::Lh,
        Slide::Width,
        Slide::Gap,
        Slide::Pending,
    ];
}

pub(crate) fn slide_steps(s: Slide) -> &'static [f32] {
    match s {
        Slide::Scale => &[
            85., 90., 95., 100., 105., 110., 115., 120., 125., 130., 135., 140.,
        ],
        Slide::Lh => &[1.4, 1.5, 1.6, 1.7, 1.78, 1.9, 2.0, 2.1, 2.2],
        Slide::Width => &[560., 620., 680., 720., 780., 840., 900., 960., 1020., 1100.],
        Slide::Gap => &[0., 4., 8., 12., 16., 20., 24., 32.],
        Slide::Pending => &[15., 25., 35., 42., 48., 55., 65., 80.],
    }
}

/// 开关项的键。
#[derive(Clone, Debug)]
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
    AutoDownload,
    AutoDeletePlayed,
    AutoDeleteNotInQueue,
    AutoKeepFavorites,
    AutoNotify,
    /// 外观与主题 pane：减弱动效（AES-14，落盘 `prefs.reduced_motion`）。
    ReducedMotion,
    /// 播放设置 pane：全局热键与系统媒体控制（落盘 `prefs.global_hotkeys`）。
    GlobalHotkeys,
    /// 播放设置 pane：保音高变速（落盘 `prefs.preserve_pitch`）。
    PreservePitch,
    Module(&'static str),
}

impl Togg {
    /// 静态表里的固定开关（`Togg::Module(id)` 的文案来自模块表，不在此列）。
    pub const ALL_FIXED: [Togg; 18] = [
        Togg::AutoNext,
        Togg::Remember,
        Togg::SkipAds,
        Togg::SkipChapterAds,
        Togg::SkipSilence,
        Togg::Loudness,
        Togg::SingleStream,
        Togg::Bilingual,
        Togg::Subtitles,
        Togg::Translate,
        Togg::AutoDownload,
        Togg::AutoDeletePlayed,
        Togg::AutoDeleteNotInQueue,
        Togg::AutoKeepFavorites,
        Togg::AutoNotify,
        Togg::ReducedMotion,
        Togg::GlobalHotkeys,
        Togg::PreservePitch,
    ];
}

pub(crate) fn card(p: &Palette) -> Div {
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
        .py(px(14.))
        .border_b_1()
        .border_color(p.line)
        .child(
            div()
                .flex_1()
                .min_w(px(0.))
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(px(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .line_height(px(17.5))
                        .text_color(p.ink)
                        .child(title.to_string()),
                )
                .child(
                    div()
                        .mt(px(4.))
                        .text_size(px(11.5))
                        .text_color(p.muted)
                        .line_height(px(if p.kind == Kind::Console { 17.5 } else { 18.4 }))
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

pub(crate) fn note(p: &Palette, text: &str) -> Div {
    div()
        .mt(px(10.))
        .text_size(px(11.))
        .text_color(p.muted)
        .line_height(px(17.6))
        .child(text.to_string())
}

/// 本机没有对应引擎的行：控件画成灰掉的胶囊，右侧跟一句原因。
pub(crate) fn unsupported(p: &Palette, why: &str) -> Div {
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

pub(crate) fn pick_file(exts: &[&str], title: &str) -> Option<std::path::PathBuf> {
    let mut d = rfd::FileDialog::new().set_title(title);
    for e in exts {
        d = d.add_filter(e.to_uppercase(), &[*e]);
    }
    d.pick_file()
}

pub(crate) fn pick_dir(title: &str) -> Option<std::path::PathBuf> {
    rfd::FileDialog::new().set_title(title).pick_folder()
}

pub(crate) fn save_file(ext: &str, default_name: &str, title: &str) -> Option<std::path::PathBuf> {
    rfd::FileDialog::new()
        .set_title(title)
        .add_filter(ext.to_uppercase(), &[ext])
        .set_file_name(default_name)
        .save_file()
}

pub(crate) fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}

/// 从 OPML 里捞 (text, xmlUrl)，够用即可（嵌套 outline 也能捞到）。
pub(crate) fn opml_outlines(xml: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for tag in xml.split("<outline").skip(1) {
        let attr = |k: &str| {
            tag.split(&format!("{}=\"", k))
                .nth(1)
                .map(|rest| rest.split('"').next().unwrap_or("").to_string())
        };
        if let Some(url) = attr("xmlUrl")
            && !url.is_empty()
        {
            out.push((attr("text").unwrap_or_default(), url));
        }
    }
    out
}

pub(crate) fn plugins_dir() -> std::path::PathBuf {
    crate::store::dir().join("plugins")
}

pub(crate) fn scan_plugins() -> Vec<String> {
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

mod layout;
mod ops;
mod page;
mod pane_misc;
mod pane_model;
mod pane_play;
mod pane_reader;
mod pane_theme;
mod spec;

pub(crate) use spec::{index_of, pick_spec, slide_spec, togg_spec, write as pick_write};

/// 真壳的模型目录（与探针共用同一份）。
pub fn model_root() -> std::path::PathBuf {
    std::path::PathBuf::from(r"C:\ProgramData\MyTranscript\models")
}

pub(crate) fn dir_size(p: &std::path::Path) -> u64 {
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
    use super::{canonical_module, opml_outlines, xml_escape};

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

    #[test]
    fn plugin_aliases_share_canonical_module() {
        assert_eq!(canonical_module("plugin:downloads"), "offline");
        assert_eq!(canonical_module("plugin:subtitles"), "transcript");
        assert_eq!(canonical_module("plugin:study"), "study");
        // 独立插件保持原 key；模块开关 id 自身不受影响
        assert_eq!(canonical_module("plugin:adscan"), "plugin:adscan");
        assert_eq!(canonical_module("offline"), "offline");
    }
}
