//! 波形进度条（自绘 canvas）：把解码得到的 50ms 峰值画成一排竖条，
//! 叠章节刻度（细竖线）与广告区段（整段染警示色 + 底部色条）。
//!
//! 数据来自 `audio::Shared::wave_now()`：随解码进度增长——听过的段落有波形，
//! 没解到的段落留平条；换集时版本号前进、波形清空。

use std::sync::Arc;

use gpui::prelude::*;
use gpui::{Bounds, Div, Hsla, Pixels, div, fill, point, px, size};

/// 波形进度条的一帧输入。
pub struct WaveBar<'a> {
    /// 每 50ms 一格 RMS（0..1）
    pub wave: Arc<Vec<f32>>,
    /// 总时长（秒）
    pub duration: f32,
    /// 当前播放位置（秒）
    pub cur: f32,
    /// 章节起点（秒）
    pub chapters: &'a [f32],
    /// 广告区间 `(start, end)`（秒）
    pub ads: &'a [(f32, f32)],
    /// 已播部分颜色
    pub played: Hsla,
    /// 未播部分颜色
    pub idle: Hsla,
    /// 章节刻度颜色
    pub chapter: Hsla,
    /// 广告段警示颜色
    pub ad: Hsla,
    /// 控件高度（逻辑 px）
    pub height: f32,
}

const BUCKET: f32 = crate::audio::wave_bucket_secs();

/// 画一条波形进度条（外层 `relative` 容器，整块交给调用方放进可点击/拖动的轨道里）。
pub fn wave_bar(spec: WaveBar<'_>) -> Div {
    let WaveBar {
        wave,
        duration,
        cur,
        chapters,
        ads,
        played,
        idle,
        chapter,
        ad,
        height,
    } = spec;
    let dur = duration.max(0.1);
    let ticks: Vec<f32> = chapters
        .iter()
        .copied()
        .filter(|t| *t > 0.5 && *t < dur - 0.5)
        .collect();
    let ad_list: Vec<(f32, f32)> = ads.to_vec();
    div().relative().w_full().h(px(height)).child(gpui::canvas(
        |_, _, _| {},
        move |bounds: Bounds<Pixels>, _, window: &mut gpui::Window, _cx: &mut gpui::App| {
            let w = f32::from(bounds.size.width);
            let h = f32::from(bounds.size.height);
            if w <= 2. || h <= 2. {
                return;
            }
            let x0 = bounds.left();
            let top = bounds.top();
            let mid = h / 2.;
            let n = wave.len();
            let has_wave = n >= 2;
            // 竖条宽度：窄轨道用细条，正常 2px + 1.5px 间隙
            let bar_w = if w < 220. { 1.5 } else { 2.0 };
            let gap = 1.5;
            let pitch = bar_w + gap;
            let bars = (((w + gap) / pitch).floor() as usize).max(1);
            let cur_x = (cur.max(0.) / dur).clamp(0., 1.) * w;
            for i in 0..bars {
                let bx = i as f32 * pitch;
                let t0 = bx / w * dur;
                let t1 = (bx + pitch) / w * dur;
                let tm = (t0 + t1) * 0.5;
                // 本竖条覆盖的时间窗里的最大峰值（上限提升小信号可视度）
                let mut amp = 0f32;
                if has_wave {
                    let a = ((t0 / BUCKET).floor() as usize).min(n - 1);
                    let b = (((t1 / BUCKET).ceil() as usize).max(a + 1)).min(n);
                    for &v in &wave[a..b] {
                        amp = amp.max(v);
                    }
                }
                let bh = if has_wave {
                    let norm = (amp * 3.2).min(1.).sqrt();
                    (2f32.max(norm * h * 0.92)).min(h)
                } else {
                    (h * 0.22).clamp(2., 4.)
                };
                let in_ad = ad_list.iter().any(|(s, e)| tm >= *s && tm < *e);
                let color = if in_ad {
                    ad
                } else if bx + pitch * 0.5 <= cur_x {
                    played
                } else {
                    idle
                };
                let rect = Bounds {
                    origin: point(x0 + px(bx), top + px(mid - bh / 2.)),
                    size: size(px(bar_w.min(pitch)), px(bh)),
                };
                window.paint_quad(fill(rect, color));
            }
            // 章节刻度：1px 细竖线，贯穿 88%
            for &t in &ticks {
                let x = (t / dur).clamp(0., 1.) * w;
                let rect = Bounds {
                    origin: point(x0 + px(x), top + px(h * 0.06)),
                    size: size(px(1.), px(h * 0.88)),
                };
                window.paint_quad(fill(rect, chapter));
            }
            // 广告段：底部 2.5px 警示横条（整段染色的竖条之外再给一道底线，更醒目）
            for &(s, e) in &ad_list {
                let a = (s.max(0.) / dur).clamp(0., 1.) * w;
                let b = (e.max(0.) / dur).clamp(0., 1.) * w;
                if b - a < 1. {
                    continue;
                }
                let rect = Bounds {
                    origin: point(x0 + px(a), top + px(h - 2.5)),
                    size: size(px(b - a), px(2.5)),
                };
                window.paint_quad(fill(rect, ad));
            }
            // 当前播放位置：2px 亮线（拖动态也看得见指针在哪）
            if cur_x > 0.5 && cur_x < w - 0.5 {
                let rect = Bounds {
                    origin: point(x0 + px(cur_x - 1.), top + px(0.)),
                    size: size(px(2.), px(h)),
                };
                window.paint_quad(fill(rect, played));
            }
        },
    ))
}
