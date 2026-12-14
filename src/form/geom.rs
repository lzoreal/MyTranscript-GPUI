//! 字段排版几何：视觉行、行顶偏移与命中换算（与 gpui 的 shape_text 同源）。

use super::*;



/// 一个字段的排版结果：每个视觉行（含自动换行）+ 它在原串里的起始字节与顶部偏移。
/// 点击定位、拖选高亮、光标都靠它，和 gpui 真正画文本用的是同一套
/// `shape_text` + `closest_index_for_position`，所以换行后的坐标也对得上。
pub(crate) struct Geom {
    pub(crate) lines: Vec<(usize, gpui::WrappedLine)>,
    pub(crate) tops: Vec<f32>,
    pub height: f32,
}

pub(crate) const FS: f32 = 12.;
pub(crate) const LH: f32 = 16.;

impl Geom {
    pub(crate) fn build(window: &Window, text: &str, family: &str, color: Hsla, wrap: f32) -> Geom {
        let font = Font {
            family: family.to_string().into(),
            ..Default::default()
        };
        let runs = [TextRun {
            len: text.len(),
            font,
            color,
            background_color: None,
            underline: None,
            strikethrough: None,
        }];
        let mut lines = Vec::new();
        let mut tops = Vec::new();
        let mut y = 0.;
        let mut from = 0usize;
        if !text.is_empty() {
            let shaped = window.text_system().shape_text(
                text.to_string().into(),
                px(FS),
                &runs,
                Some(px(wrap.max(24.))),
                None,
            );
            if let Ok(v) = shaped {
                for line in v {
                    let t = line.text.to_string();
                    let start = if t.is_empty() {
                        from
                    } else {
                        text[from.min(text.len())..]
                            .find(t.as_str())
                            .map(|p| from + p)
                            .unwrap_or(from)
                    };
                    let h = line.size(px(LH)).height.as_f32().max(LH);
                    lines.push((start, line));
                    tops.push(y);
                    y += h;
                    from = (start + t.len()).min(text.len());
                }
            }
        }
        Geom {
            lines,
            tops,
            height: y,
        }
    }

    /// 像素点（相对文本左上角）→ 原串字节下标。
    pub(crate) fn index_at(&self, at: Point<Pixels>) -> usize {
        if self.lines.is_empty() {
            return 0;
        }
        let y = at.y.as_f32();
        let mut ix = self.lines.len() - 1;
        for (k, top) in self.tops.iter().enumerate() {
            let h = self.lines[k].1.size(px(LH)).height.as_f32().max(LH);
            if y < top + h {
                ix = k;
                break;
            }
        }
        let (start, line) = &self.lines[ix];
        let local = Point {
            x: at.x,
            y: px((y - self.tops[ix]).max(0.)),
        };
        let inner = match line.closest_index_for_position(local, px(LH)) {
            Ok(v) => v,
            Err(v) => v,
        };
        (start + inner).min(start + line.len())
    }

    /// 原串字节下标 → 像素点（相对文本左上角）。
    pub(crate) fn pos_of(&self, byte: usize) -> Point<Pixels> {
        for (k, (start, line)) in self.lines.iter().enumerate() {
            let end = start + line.len();
            let last = k + 1 == self.lines.len();
            if (byte >= *start && byte < end) || (last && byte <= end) {
                let p = line.position_for_index((byte - start).min(line.len()), px(LH));
                let x = p.map(|p| p.x.as_f32()).unwrap_or(0.);
                return point(px(x), px(self.tops[k]));
            }
        }
        point(px(0.), px(0.))
    }

    /// 选区按视觉行切片，返回每行要画的矩形（相对文本左上角）。
    pub(crate) fn rects(&self, a: usize, b: usize) -> Vec<(f32, f32, f32, f32)> {
        let mut out = Vec::new();
        for (k, (start, line)) in self.lines.iter().enumerate() {
            let lstart = *start;
            let lend = start + line.len();
            let lo = a.max(lstart);
            let hi = b.min(lend);
            if lo >= hi {
                continue;
            }
            let x0 = line
                .position_for_index(lo - lstart, px(LH))
                .map(|p| p.x.as_f32())
                .unwrap_or(0.);
            let x1 = line
                .position_for_index(hi - lstart, px(LH))
                .map(|p| p.x.as_f32())
                .unwrap_or(0.);
            if x1 > x0 {
                out.push((x0, self.tops[k], x1 - x0, LH));
            }
        }
        out
    }
}



