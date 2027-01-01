//! 真实彩色主题预览图（PNG）：用主题解析后的令牌、骨架与背景/卡片资源画卡片式预览，
//! 输出浅/深单张与浅深拼图，供主题包预览图与设计分享使用。

use std::path::PathBuf;

use image::{Rgba, RgbaImage};
use mt_core::theme::{
    BackgroundFit, Color, HomeArchetype, PlayerArchetype, ResolvedTheme, Shell, ThemeMode,
};

pub const CARD_W: u32 = 960;
pub const CARD_H: u32 = 600;

fn rgba(c: Color) -> Rgba<u8> {
    Rgba([c.r, c.g, c.b, c.a])
}

pub struct Canvas {
    img: RgbaImage,
}

impl Canvas {
    fn new(w: u32, h: u32, bg: Color) -> Self {
        Self {
            img: RgbaImage::from_pixel(w, h, rgba(bg)),
        }
    }
    fn w(&self) -> i32 {
        self.img.width() as i32
    }
    fn h(&self) -> i32 {
        self.img.height() as i32
    }
    fn blend(&mut self, x: i32, y: i32, c: Color, alpha: f32) {
        if x < 0 || y < 0 || x >= self.w() || y >= self.h() {
            return;
        }
        let a = (c.a as f32 / 255.0) * alpha.clamp(0.0, 1.0);
        if a <= 0.0 {
            return;
        }
        let p = self.img.get_pixel_mut(x as u32, y as u32).0;
        let mix = |s: u8, d: u8| ((s as f32 * a) + (d as f32 * (1.0 - a))).round() as u8;
        self.img.put_pixel(
            x as u32,
            y as u32,
            Rgba([mix(c.r, p[0]), mix(c.g, p[1]), mix(c.b, p[2]), 255]),
        );
    }
    fn rect(&mut self, x: i32, y: i32, w: i32, h: i32, c: Color, alpha: f32) {
        for yy in y.max(0)..(y + h).min(self.h()) {
            for xx in x.max(0)..(x + w).min(self.w()) {
                self.blend(xx, yy, c, alpha);
            }
        }
    }
    #[allow(clippy::too_many_arguments)]
    fn round_rect(&mut self, x: i32, y: i32, w: i32, h: i32, r: i32, c: Color, alpha: f32) {
        let r = r.min(w / 2).min(h / 2).max(0);
        for yy in y.max(0)..(y + h).min(self.h()) {
            for xx in x.max(0)..(x + w).min(self.w()) {
                let dx = if xx < x + r {
                    x + r - xx
                } else if xx >= x + w - r {
                    xx - (x + w - r - 1)
                } else {
                    0
                };
                let dy = if yy < y + r {
                    y + r - yy
                } else if yy >= y + h - r {
                    yy - (y + h - r - 1)
                } else {
                    0
                };
                if dx * dx + dy * dy <= r * r {
                    self.blend(xx, yy, c, alpha);
                }
            }
        }
    }
    #[allow(clippy::too_many_arguments)]
    fn stroke_round_rect(&mut self, x: i32, y: i32, w: i32, h: i32, r: i32, c: Color, alpha: f32) {
        let t = 1;
        self.round_rect(x, y, w, t, 0, c, alpha);
        self.round_rect(x, y + h - t, w, t, 0, c, alpha);
        self.round_rect(x, y, t, h, 0, c, alpha);
        self.round_rect(x + w - t, y, t, h, 0, c, alpha);
        let _ = r;
    }
    fn circle(&mut self, cx: i32, cy: i32, radius: i32, c: Color, alpha: f32) {
        for yy in (cy - radius).max(0)..=(cy + radius).min(self.h() - 1) {
            for xx in (cx - radius).max(0)..=(cx + radius).min(self.w() - 1) {
                let dx = xx - cx;
                let dy = yy - cy;
                if dx * dx + dy * dy <= radius * radius {
                    self.blend(xx, yy, c, alpha);
                }
            }
        }
    }
    fn vgradient(&mut self, x: i32, y: i32, w: i32, h: i32, top: Color, bottom: Color) {
        if h <= 0 {
            return;
        }
        for i in 0..h {
            let t = i as f32 / (h - 1).max(1) as f32;
            let c = Color {
                r: lerp_u8(top.r, bottom.r, t),
                g: lerp_u8(top.g, bottom.g, t),
                b: lerp_u8(top.b, bottom.b, t),
                a: 255,
            };
            self.rect(x, y + i, w, 1, c, 1.0);
        }
    }
    /// 把位图按 cover/contain/stretch/tile 铺进指定矩形（透明混合）。
    #[allow(clippy::too_many_arguments)]
    fn draw_fit(
        &mut self,
        src: &RgbaImage,
        x: i32,
        y: i32,
        w: i32,
        h: i32,
        fit: BackgroundFit,
        opacity: f32,
    ) {
        if w <= 0 || h <= 0 || src.width() == 0 || src.height() == 0 {
            return;
        }
        let sw = src.width() as i32;
        let sh = src.height() as i32;
        let mut put = |sx: i32, sy: i32, dx: i32, dy: i32| {
            if sx < 0
                || sy < 0
                || sx >= sw
                || sy >= sh
                || dx < x
                || dy < y
                || dx >= x + w
                || dy >= y + h
            {
                return;
            }
            let p = src.get_pixel(sx as u32, sy as u32).0;
            let a = (p[3] as f32 / 255.0) * opacity.clamp(0.0, 1.0);
            self.blend(
                dx,
                dy,
                Color {
                    r: p[0],
                    g: p[1],
                    b: p[2],
                    a: 255,
                },
                a,
            );
        };
        match fit {
            BackgroundFit::Tile => {
                for dy in y..y + h {
                    for dx in x..x + w {
                        put((dx - x).rem_euclid(sw), (dy - y).rem_euclid(sh), dx, dy);
                    }
                }
            }
            BackgroundFit::Stretch => {
                for dy in 0..h {
                    for dx in 0..w {
                        let sx = (dx * sw / w).clamp(0, sw - 1);
                        let sy = (dy * sh / h).clamp(0, sh - 1);
                        put(sx, sy, x + dx, y + dy);
                    }
                }
            }
            BackgroundFit::Cover => {
                let scale = (w as f32 / sw as f32).max(h as f32 / sh as f32);
                let dw = (sw as f32 * scale).round() as i32;
                let dh = (sh as f32 * scale).round() as i32;
                let ox = x + (w - dw) / 2;
                let oy = y + (h - dh) / 2;
                for dy in 0..dh {
                    for dx in 0..dw {
                        let tx = ox + dx;
                        let ty = oy + dy;
                        if tx < x || ty < y || tx >= x + w || ty >= y + h {
                            continue;
                        }
                        let sx = (dx * sw / dw).clamp(0, sw - 1);
                        let sy = (dy * sh / dh).clamp(0, sh - 1);
                        put(sx, sy, tx, ty);
                    }
                }
            }
            BackgroundFit::Contain => {
                let scale = (w as f32 / sw as f32).min(h as f32 / sh as f32);
                let dw = (sw as f32 * scale).round().max(1.0) as i32;
                let dh = (sh as f32 * scale).round().max(1.0) as i32;
                let ox = x + (w - dw) / 2;
                let oy = y + (h - dh) / 2;
                for dy in 0..dh {
                    for dx in 0..dw {
                        let sx = (dx * sw / dw).clamp(0, sw - 1);
                        let sy = (dy * sh / dh).clamp(0, sh - 1);
                        put(sx, sy, ox + dx, oy + dy);
                    }
                }
            }
        }
    }
    /// 3×5 像素字体（只覆盖 ASCII 大写字母、数字与少量符号；其余字符跳过）。
    fn text(&mut self, x: i32, y: i32, scale: i32, s: &str, c: Color, alpha: f32) {
        let mut cx = x;
        for ch in s.chars() {
            let up = ch.to_ascii_uppercase();
            let glyph = glyph(up);
            if up == ' ' || ch == ' ' {
                cx += 4 * scale;
                continue;
            }
            if let Some(rows) = glyph {
                for (ry, row) in rows.iter().enumerate() {
                    for rx in 0..3 {
                        if row & (1 << (2 - rx)) != 0 {
                            self.rect(
                                cx + rx * scale,
                                y + ry as i32 * scale,
                                scale,
                                scale,
                                c,
                                alpha,
                            );
                        }
                    }
                }
            }
            cx += 4 * scale;
        }
    }
    fn save(&self, path: &std::path::Path) -> Result<(), String> {
        self.img
            .save(path)
            .map_err(|e| format!("写入 {} 失败：{e}", path.display()))
    }
}

fn lerp_u8(a: u8, b: u8, t: f32) -> u8 {
    (a as f32 + (b as f32 - a as f32) * t)
        .round()
        .clamp(0.0, 255.0) as u8
}

fn glyph(c: char) -> Option<[u8; 5]> {
    Some(match c {
        'A' => [2, 5, 7, 5, 5],
        'B' => [6, 5, 6, 5, 6],
        'C' => [3, 4, 4, 4, 3],
        'D' => [6, 5, 5, 5, 6],
        'E' => [7, 4, 6, 4, 7],
        'F' => [7, 4, 6, 4, 4],
        'G' => [3, 4, 5, 5, 3],
        'H' => [5, 5, 7, 5, 5],
        'I' => [7, 2, 2, 2, 7],
        'J' => [1, 1, 1, 5, 2],
        'K' => [5, 5, 6, 5, 5],
        'L' => [4, 4, 4, 4, 7],
        'M' => [5, 7, 7, 5, 5],
        'N' => [5, 7, 7, 7, 5],
        'O' => [2, 5, 5, 5, 2],
        'P' => [6, 5, 6, 4, 4],
        'Q' => [2, 5, 5, 6, 3],
        'R' => [6, 5, 6, 5, 5],
        'S' => [3, 4, 2, 1, 6],
        'T' => [7, 2, 2, 2, 2],
        'U' => [5, 5, 5, 5, 7],
        'V' => [5, 5, 5, 5, 2],
        'W' => [5, 5, 7, 7, 5],
        'X' => [5, 5, 2, 5, 5],
        'Y' => [5, 5, 2, 2, 2],
        'Z' => [7, 1, 2, 4, 7],
        '0' => [2, 5, 5, 5, 2],
        '1' => [2, 6, 2, 2, 7],
        '2' => [6, 1, 2, 4, 7],
        '3' => [6, 1, 2, 1, 6],
        '4' => [5, 5, 7, 1, 1],
        '5' => [7, 4, 6, 1, 6],
        '6' => [3, 4, 6, 5, 2],
        '7' => [7, 1, 2, 2, 2],
        '8' => [2, 5, 2, 5, 2],
        '9' => [2, 5, 3, 1, 6],
        '-' => [0, 0, 7, 0, 0],
        '.' => [0, 0, 0, 0, 2],
        '/' => [1, 1, 2, 4, 4],
        '_' => [0, 0, 0, 0, 7],
        _ => return None,
    })
}

fn load_asset(
    resolved: &ResolvedTheme,
    asset_id: &str,
    resolver: &dyn Fn(&str) -> Option<PathBuf>,
) -> Option<RgbaImage> {
    let asset = resolved.assets.iter().find(|a| a.id == asset_id)?;
    let path = resolver(&asset.path)?;
    image::open(&path).ok().map(|img| img.to_rgba8())
}

/// 画单张 960×600 主题预览。
pub fn render_preview(
    resolved: &ResolvedTheme,
    resolver: &dyn Fn(&str) -> Option<PathBuf>,
) -> Canvas {
    let t = &resolved.tokens;
    let dark = resolved.dark;
    let mut c = Canvas::new(CARD_W, CARD_H, t.bg);
    // 页面背景层（真实资源，按 fit/opacity/blur 近似）。
    if let Some(layer) = resolved.background.for_mode(dark) {
        if let Some(img) = load_asset(resolved, &layer.asset, resolver) {
            let img = if layer.blur >= 0.5 {
                blur_image(&img, layer.blur.round().clamp(1.0, 24.0) as u32)
            } else {
                img
            };
            c.draw_fit(
                &img,
                0,
                0,
                CARD_W as i32,
                CARD_H as i32,
                layer.fit,
                layer.opacity,
            );
        }
        if layer.dim > 0.0 {
            c.rect(0, 0, CARD_W as i32, CARD_H as i32, Color::BLACK, layer.dim);
        }
    }
    // 特效近似。
    use mt_core::theme::EffectKind;
    match resolved.effects.background {
        EffectKind::Glow => {
            c.circle(820, 90, 180, t.accent, 0.18 * resolved.effects.intensity);
        }
        EffectKind::Scanlines => {
            for y in (0..CARD_H as i32).step_by(4) {
                c.rect(
                    0,
                    y,
                    CARD_W as i32,
                    1,
                    t.ink,
                    0.05 * resolved.effects.intensity,
                );
            }
        }
        EffectKind::Grain => {
            let mut seed = 0x1234_5678u32;
            for y in (0..CARD_H as i32).step_by(3) {
                for x in (0..CARD_W as i32).step_by(3) {
                    seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
                    if seed & 0x8000_0000 != 0 {
                        c.blend(x, y, t.ink, 0.08 * resolved.effects.intensity);
                    }
                }
            }
        }
        EffectKind::Ripple => {
            for r in (40..260).step_by(36) {
                c.circle(760, 110, r, t.accent, 0.05 * resolved.effects.intensity);
            }
        }
        EffectKind::None => {}
    }

    // 外壳骨架。
    let side = matches!(resolved.layout.shell, Shell::Side);
    let nav_w = if side { 184 } else { 0 };
    let nav_h = if side { CARD_H as i32 } else { 56 };
    if side {
        c.rect(0, 0, nav_w, CARD_H as i32, t.nav, 0.96);
        c.rect(nav_w - 1, 0, 1, CARD_H as i32, t.line, 0.8);
    } else {
        c.rect(0, 0, CARD_W as i32, nav_h, t.nav, 0.96);
        c.rect(0, nav_h - 1, CARD_W as i32, 1, t.line, 0.8);
    }
    let origin_x = nav_w;
    let origin_y = if side { 0 } else { nav_h };
    let content_w = CARD_W as i32 - origin_x;
    // 品牌 + 导航项。
    if side {
        c.circle(28, 32, 9, t.accent, 1.0);
        c.rect(44, 27, 78, 8, t.ink, 0.85);
        for i in 0..5 {
            let y = 78 + i * 42;
            if i == 0 {
                c.round_rect(14, y, nav_w - 28, 30, 8, t.accent, 0.18);
                c.rect(24, y + 12, 3, 10, t.accent, 1.0);
            }
            c.rect(
                34,
                y + 11,
                88 - i * 8,
                7,
                if i == 0 { t.ink } else { t.nav_muted },
                if i == 0 { 0.9 } else { 0.7 },
            );
        }
        c.rect(14, CARD_H as i32 - 66, nav_w - 28, 46, t.nav2, 0.9);
    } else {
        c.circle(30, 28, 9, t.accent, 1.0);
        for i in 0..4 {
            c.rect(
                140 + i * 82,
                24,
                54,
                8,
                if i == 0 { t.ink } else { t.nav_muted },
                0.8,
            );
        }
    }

    // 主区头部。
    let header_text = if resolved.name.is_ascii() {
        resolved.name.clone()
    } else {
        resolved.id.clone()
    };
    c.text(origin_x + 28, origin_y + 22, 2, &header_text, t.ink, 0.92);
    c.rect(origin_x + 28, origin_y + 46, 150, 6, t.muted, 0.65);
    c.round_rect(
        origin_x + content_w - 150,
        origin_y + 18,
        122,
        30,
        15,
        t.panel,
        0.9,
    );
    c.stroke_round_rect(
        origin_x + content_w - 150,
        origin_y + 18,
        122,
        30,
        15,
        t.line,
        0.8,
    );
    c.rect(
        origin_x + content_w - 136,
        origin_y + 29,
        72,
        6,
        t.muted,
        0.7,
    );

    let top = origin_y + 72;
    let left = origin_x + 28;
    let avail_w = content_w - 56;
    let card = |c: &mut Canvas, x: i32, y: i32, w: i32, h: i32, accent_bar: bool| {
        c.round_rect(
            x + 2,
            y + 4,
            w,
            h,
            14,
            Color::BLACK,
            if dark { 0.25 } else { 0.10 },
        );
        c.round_rect(x, y, w, h, 14, t.panel, 0.94);
        c.stroke_round_rect(x, y, w, h, 14, t.line, 0.9);
        if let Some(card_bg) = &resolved.card_background
            && let Some(img) = load_asset(resolved, &card_bg.asset, resolver)
        {
            c.draw_fit(
                &img,
                x + 2,
                y + 2,
                w - 4,
                h - 4,
                BackgroundFit::Stretch,
                card_bg.opacity * 0.8,
            );
        }
        let bar_w = (w as f32 * 0.56) as i32;
        c.rect(x + 16, y + h - 28, bar_w, 8, t.ink, 0.72);
        c.rect(x + 16, y + h - 14, bar_w / 2, 5, t.muted, 0.65);
        if accent_bar {
            c.round_rect(x + 16, y + 16, 44, 20, 10, t.accent, 0.9);
            c.rect(x + 34, y + 23, 10, 6, t.on_accent, 0.95);
        }
    };

    match resolved.layout.home {
        HomeArchetype::Editorial => {
            let col = (avail_w - 24) / 3;
            for i in 0..3 {
                let x = left + i * (col + 12);
                card(&mut c, x, top, col, 210, i == 0);
                c.rect(x + 14, top + 224, col - 40, 7, t.ink, 0.8);
                c.rect(x + 14, top + 240, col - 70, 5, t.muted, 0.6);
                card(&mut c, x, top + 264, col, 150, false);
            }
        }
        HomeArchetype::Shelf => {
            let size = (avail_w - 48) / 4;
            for i in 0..4 {
                let x = left + i * (size + 16);
                c.round_rect(x, top, size, size.min(240), 16, t.panel2, 0.95);
                c.stroke_round_rect(x, top, size, size.min(240), 16, t.line, 0.9);
                c.vgradient(
                    x + 2,
                    top + 2,
                    size - 4,
                    size.min(240) - 4,
                    t.accent,
                    t.accent2,
                );
                c.rect(
                    x,
                    top + size.min(240) + 12,
                    (size as f32 * 0.7) as i32,
                    7,
                    t.ink,
                    0.78,
                );
            }
        }
        HomeArchetype::Console => {
            let list_w = (avail_w as f32 * 0.36) as i32;
            c.round_rect(left, top, list_w, 430, 14, t.panel, 0.94);
            c.stroke_round_rect(left, top, list_w, 430, 14, t.line, 0.9);
            for i in 0..7 {
                let y = top + 18 + i * 56;
                if i == 1 {
                    c.round_rect(left + 10, y, list_w - 20, 44, 10, t.accent, 0.18);
                }
                c.round_rect(left + 22, y + 8, 28, 28, 8, t.accent2, 0.75);
                c.rect(left + 60, y + 12, list_w - 90, 7, t.ink, 0.8);
                c.rect(left + 60, y + 25, (list_w - 90) / 2, 5, t.muted, 0.6);
            }
            let rx = left + list_w + 16;
            let rw = avail_w - list_w - 16;
            c.round_rect(rx, top, rw, 430, 14, t.panel, 0.94);
            c.stroke_round_rect(rx, top, rw, 430, 14, t.line, 0.9);
            c.vgradient(rx + 22, top + 22, 150, 150, t.accent, t.accent2);
            c.rect(rx + 190, top + 30, rw - 220, 10, t.ink, 0.85);
            c.rect(rx + 190, top + 52, rw - 280, 6, t.muted, 0.65);
            for i in 0..4 {
                c.rect(
                    rx + 190,
                    top + 86 + i * 16,
                    rw - 240 - i * 20,
                    6,
                    t.muted,
                    0.5,
                );
            }
        }
        HomeArchetype::Spotlight => {
            c.round_rect(left, top, avail_w, 238, 18, t.accent, 0.28);
            c.stroke_round_rect(left, top, avail_w, 238, 18, t.accent, 0.75);
            c.vgradient(left + 24, top + 24, 190, 190, t.accent, t.accent2);
            c.rect(
                left + 244,
                top + 44,
                (avail_w as f32 * 0.42) as i32,
                14,
                t.ink,
                0.9,
            );
            c.rect(
                left + 244,
                top + 72,
                (avail_w as f32 * 0.3) as i32,
                8,
                t.ink,
                0.65,
            );
            c.round_rect(left + 244, top + 106, 96, 32, 16, t.accent, 0.95);
            let cw = (avail_w - 24) / 3;
            for i in 0..3 {
                card(&mut c, left + i * (cw + 12), top + 258, cw, 166, false);
            }
        }
        HomeArchetype::Terminal => {
            c.round_rect(left, top, avail_w, 430, 6, t.bg, 0.85);
            c.stroke_round_rect(left, top, avail_w, 430, 6, t.accent, 0.7);
            for i in 0..12 {
                let y = top + 20 + i * 32;
                let len = 120 + ((i * 53) % 260);
                c.rect(
                    left + 20,
                    y,
                    len,
                    6,
                    if i % 4 == 0 { t.accent } else { t.ink },
                    if i % 4 == 0 { 0.85 } else { 0.55 },
                );
                c.rect(left + 560, y, 90, 6, t.muted, 0.55);
            }
        }
        HomeArchetype::Glass => {
            let cw = (avail_w - 16) / 2;
            for i in 0..4 {
                let x = left + (i % 2) * (cw + 16);
                let y = top + (i / 2) * 218;
                c.round_rect(x, y, cw, 202, 22, t.panel, 0.55);
                c.stroke_round_rect(x, y, cw, 202, 22, t.ink, 0.16);
                c.round_rect(x + 18, y + 18, 74, 74, 18, t.accent, 0.85);
                c.rect(x + 110, y + 32, cw - 150, 9, t.ink, 0.82);
                c.rect(x + 110, y + 52, cw - 200, 6, t.muted, 0.65);
                c.rect(x + 20, y + 120, cw - 60, 6, t.ink, 0.55);
                c.rect(x + 20, y + 138, cw - 110, 6, t.muted, 0.5);
            }
        }
        HomeArchetype::Ledger => {
            let cw = (avail_w - 24) / 3;
            for i in 0..3 {
                let x = left + i * (cw + 12);
                card(&mut c, x, top, cw, 186, i == 0);
            }
            for i in 0..3 {
                let x = left + i * (cw + 12);
                card(&mut c, x, top + 206, cw, 224, false);
            }
        }
    }

    // 播放器条：按播放器骨架变化基础位置。
    let dock_h = match resolved.layout.player {
        PlayerArchetype::Minimal => 58,
        PlayerArchetype::Stage => 76,
        _ => 70,
    };
    let dock_y = CARD_H as i32 - dock_h - 12;
    let dock_x = origin_x + 16;
    let dock_w = CARD_W as i32 - origin_x - 32;
    c.round_rect(dock_x, dock_y, dock_w, dock_h, 16, t.panel, 0.96);
    c.stroke_round_rect(dock_x, dock_y, dock_w, dock_h, 16, t.line, 0.9);
    let cover_size = dock_h - 16;
    c.round_rect(
        dock_x + 8,
        dock_y + 8,
        cover_size,
        cover_size,
        10,
        t.accent,
        0.9,
    );
    let tx = dock_x + 8 + cover_size + 14;
    c.rect(tx, dock_y + 20, 150, 7, t.ink, 0.85);
    c.rect(tx, dock_y + 36, 96, 5, t.muted, 0.65);
    let track_x = tx
        + if matches!(resolved.layout.player, PlayerArchetype::Stage) {
            220
        } else {
            190
        };
    let track_w = (dock_x + dock_w - 110 - track_x).max(60);
    c.round_rect(
        track_x,
        dock_y + dock_h / 2 - 2,
        track_w,
        4,
        2,
        t.track,
        0.9,
    );
    c.round_rect(
        track_x,
        dock_y + dock_h / 2 - 2,
        track_w / 3,
        4,
        2,
        t.accent,
        1.0,
    );
    c.circle(track_x + track_w / 3, dock_y + dock_h / 2, 6, t.accent, 1.0);
    c.circle(dock_x + dock_w - 48, dock_y + dock_h / 2, 14, t.accent, 1.0);
    // 当前播放器骨架的辅助标记：stage/split 加侧栏预览，minimal 缩减。
    match resolved.layout.player {
        PlayerArchetype::Stage => {
            c.rect(dock_x + 80, dock_y + 8, 2, dock_h - 16, t.accent, 0.7);
        }
        PlayerArchetype::Split => {
            c.rect(dock_x + dock_w / 2, dock_y + 8, 1, dock_h - 16, t.line, 0.9);
        }
        _ => {}
    }
    c
}

fn blur_image(src: &RgbaImage, radius: u32) -> RgbaImage {
    if radius == 0 {
        return src.clone();
    }
    let (w, h) = (src.width() as i32, src.height() as i32);
    let mut out = RgbaImage::new(src.width(), src.height());
    let r = radius as i32;
    for y in 0..h {
        for x in 0..w {
            let mut sum = [0u32; 3];
            let mut count = 0u32;
            for dy in -r..=r {
                for dx in -r..=r {
                    let sx = (x + dx).clamp(0, w - 1) as u32;
                    let sy = (y + dy).clamp(0, h - 1) as u32;
                    let p = src.get_pixel(sx, sy).0;
                    sum[0] += p[0] as u32;
                    sum[1] += p[1] as u32;
                    sum[2] += p[2] as u32;
                    count += 1;
                }
            }
            out.put_pixel(
                x as u32,
                y as u32,
                Rgba([
                    (sum[0] / count) as u8,
                    (sum[1] / count) as u8,
                    (sum[2] / count) as u8,
                    255,
                ]),
            );
        }
    }
    out
}

fn render_modes(
    spec: &mt_core::theme::ThemeSpec,
    resolver: &dyn Fn(&str) -> Option<PathBuf>,
) -> Vec<(ThemeMode, Canvas)> {
    let mut rendered = Vec::new();
    for mode in [ThemeMode::Light, ThemeMode::Dark] {
        if let Ok(resolved) = spec.resolve(mode) {
            rendered.push((mode, render_preview(&resolved, resolver)));
        }
    }
    rendered
}

fn collage(rendered: &[(ThemeMode, Canvas)]) -> Canvas {
    let mut out = Canvas::new(CARD_W * 2, CARD_H, Color::BLACK);
    for (i, (_, canvas)) in rendered.iter().enumerate() {
        let ox = i as i32 * CARD_W as i32;
        for y in 0..CARD_H {
            for x in 0..CARD_W {
                out.img
                    .put_pixel(x + ox as u32, y, *canvas.img.get_pixel(x, y));
            }
        }
    }
    out
}

/// 与 [`write_package_preview`] 相同的 PNG 字节（单文件主题归档用）。
pub fn package_preview_png(
    spec: &mt_core::theme::ThemeSpec,
    resolver: &dyn Fn(&str) -> Option<PathBuf>,
) -> Result<Option<Vec<u8>>, String> {
    let rendered = render_modes(spec, resolver);
    if rendered.is_empty() {
        return Ok(None);
    }
    let img = if rendered.len() == 2 {
        collage(&rendered).img
    } else {
        rendered[0].1.img.clone()
    };
    let mut out = std::io::Cursor::new(Vec::new());
    image::DynamicImage::ImageRgba8(img)
        .write_to(&mut out, image::ImageFormat::Png)
        .map_err(|e| e.to_string())?;
    Ok(Some(out.into_inner()))
}

/// 主题包内只写一张 `preview.png`：浅深都有时用浅深拼图，否则单张。
pub fn write_package_preview(
    spec: &mt_core::theme::ThemeSpec,
    out_path: &std::path::Path,
    resolver: &dyn Fn(&str) -> Option<PathBuf>,
) -> Result<(), String> {
    let rendered = render_modes(spec, resolver);
    if rendered.is_empty() {
        return Ok(());
    }
    if rendered.len() == 2 {
        collage(&rendered).save(out_path)
    } else {
        rendered[0].1.save(out_path)
    }
}

/// 输出浅/深单张与浅深拼图，返回生成的文件名（相对 out_dir）。
pub fn write_preview_set(
    spec: &mt_core::theme::ThemeSpec,
    out_dir: &std::path::Path,
    resolver: &dyn Fn(&str) -> Option<PathBuf>,
) -> Result<Vec<String>, String> {
    let mut files = Vec::new();
    let rendered = render_modes(spec, resolver);
    for (mode, canvas) in &rendered {
        let name = format!("preview-{}.png", mode.key());
        canvas.save(&out_dir.join(&name))?;
        files.push(name);
    }
    if rendered.len() == 2 {
        let name = "collage.png".to_string();
        collage(&rendered).save(&out_dir.join(&name))?;
        files.push(name);
    }
    // 主题包主预览图：有浅深拼图用拼图，否则用单张。
    let main_name = if files.iter().any(|f| f == "collage.png") {
        "collage.png"
    } else if rendered.len() == 1 {
        if rendered[0].0 == ThemeMode::Light {
            "preview-light.png"
        } else {
            "preview-dark.png"
        }
    } else {
        ""
    };
    if !main_name.is_empty() {
        std::fs::copy(out_dir.join(main_name), out_dir.join("preview.png"))
            .map_err(|e| format!("写入 preview.png 失败：{e}"))?;
        files.push("preview.png".into());
    }
    Ok(files)
}
