//! 金句轮播图导出：把本集摘录 + 文字稿里挑出的 3–5 句金句画成 1080×1350 PNG，
//! 落到统一导出目录 `%LOCALAPPDATA%\myt-gpui\export\carousel-<集id>\01.png ..`
//! （与字幕/金句卡导出同目录，复用 `sharecard` 的金句卡光栅化）。

use crate::app::*;
use mt_core::carousel::{self, CarouselCard};

/// 一张轮播卡的纯数据描述：在 UI 线程从文字稿/摘录挑好后交给后台线程逐张光栅化。
struct CarouselSpec {
    show: String,
    title: String,
    en: String,
    zh: String,
    time: String,
    stem: String,
}

impl CarouselSpec {
    fn render(&self, dir: &std::path::Path) -> crate::error::AppResult<std::path::PathBuf> {
        let card = crate::sharecard::Card {
            kind: crate::sharecard::Kind::Quote,
            show: &self.show,
            title: &self.title,
            en: &self.en,
            zh: &self.zh,
            time: &self.time,
            stem: self.stem.clone(),
        };
        crate::sharecard::render_to(&card, dir)
    }
}

fn carousel_spec(
    ep: &crate::data::Episode,
    c: &CarouselCard,
    safe: &str,
    seq: usize,
) -> CarouselSpec {
    let en = if c.en.trim().is_empty() {
        c.zh.as_str()
    } else {
        c.en.as_str()
    };
    let zh = if c.en.trim().is_empty() {
        ""
    } else {
        c.zh.as_str()
    };
    CarouselSpec {
        show: ep.show.clone(),
        title: ep.title.clone(),
        en: en.to_string(),
        zh: zh.to_string(),
        time: mt_core::clock(c.t as f32),
        stem: format!("{safe}-{seq:02}"),
    }
}

impl AppState {
    /// 循环切换轮播图导出张数：3 → 4 → 5 → 3。
    pub fn carousel_cycle_n(&mut self, cx: &mut Context<Self>) {
        let cur = self.ui.carousel_n().clamp(3, 5);
        let next = if cur >= 5 { 3 } else { cur + 1 };
        *self.ui.carousel_n_mut() = next;
        self.toast(format!("轮播图导出张数：{next} 张"), cx);
        cx.notify();
    }

    /// 导出本集金句轮播图（先摘录，再按信息量从文字稿选句，光栅化放后台线程）。
    pub fn carousel_export(&mut self, cx: &mut Context<Self>) {
        let Some(ep) = self.current_episode().cloned() else {
            self.toast("还没有在看的单集", cx);
            return;
        };
        let cues: Vec<(f64, String, Option<String>)> = self
            .rt
            .doc()
            .as_ref()
            .map(|d| {
                d.cues
                    .iter()
                    .map(|c| (c.t, c.en.clone(), c.zh.clone()))
                    .collect()
            })
            .unwrap_or_default();
        let ex_ts: Vec<f64> = self
            .library
            .excerpts()
            .iter()
            .filter(|e| e.ep == ep.id)
            .map(|e| e.t as f64)
            .collect();
        let want = self.ui.carousel_n().clamp(3, 5);
        let cards = carousel::pick_cards(&cues, &ex_ts, want);
        if cards.is_empty() {
            self.toast("这一集还没有可做卡片的句子：先加载文字稿或摘录几句。", cx);
            return;
        }
        let safe: String = ep
            .id
            .chars()
            .map(|c| {
                if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                    c
                } else {
                    '_'
                }
            })
            .collect();
        let specs: Vec<CarouselSpec> = cards
            .iter()
            .enumerate()
            .map(|(i, c)| carousel_spec(&ep, c, &safe, i + 1))
            .collect();
        let dir = crate::app::dirs_export().join(format!("carousel-{safe}"));
        let tx = self.rt.bus().sender();
        let ok = crate::task::spawn("carousel-export", move || {
            let _ = std::fs::remove_dir_all(&dir);
            let _ = std::fs::create_dir_all(&dir);
            let mut ok = 0usize;
            let mut first = String::new();
            let mut fail: Option<String> = None;
            for spec in &specs {
                let path = match spec.render(&dir) {
                    Ok(p) => p,
                    Err(e) => {
                        fail = Some(e.to_string());
                        break;
                    }
                };
                if first.is_empty() {
                    first = path.display().to_string();
                }
                ok += 1;
            }
            let res = if ok == 0 {
                let why = fail.unwrap_or_else(|| "没有写出图片".to_string());
                Err(format!("轮播图导出失败：{why}"))
            } else {
                Ok(match fail {
                    Some(e) => format!(
                        "已导出 {ok} 张轮播图（第 {} 张起失败：{e}）→ {first}",
                        ok + 1
                    ),
                    None => format!("已导出 {ok} 张金句轮播图 → {first}"),
                })
            };
            let _ = tx.send(crate::events::AppEvent::Carousel(res));
        });
        if !ok {
            self.toast("轮播图导出失败：起后台线程失败，请重试。", cx);
        }
    }
}
