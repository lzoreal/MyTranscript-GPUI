//! 灰度线框预览：按主题 `layout` 声明生成五页灰度 SVG，用来在只看骨架时
//! 核对不同主题的首页/资料库/播放器/文字稿/设置是否真的换了结构。

use std::fmt::Write as _;

use mt_core::theme::{
    HomeArchetype, HomeModule, LibraryArchetype, LibraryModule, PlayerArchetype, ResolvedStyle,
    SettingsArchetype, Shell, ThemeLayout, TranscriptArchetype,
};

pub const CANVAS_W: f32 = 960.0;
pub const CANVAS_H: f32 = 600.0;

pub struct WireSpec<'a> {
    pub id: &'a str,
    pub name: &'a str,
    pub dark: bool,
    pub layout: &'a ThemeLayout,
    pub style: &'a ResolvedStyle,
}

struct Tone {
    bg: &'static str,
    panel: &'static str,
    panel2: &'static str,
    ink: &'static str,
    soft: &'static str,
    muted: &'static str,
    line: &'static str,
    accent: &'static str,
    on_accent: &'static str,
    accent_ink: &'static str,
}

fn tone(dark: bool) -> Tone {
    if dark {
        Tone {
            bg: "#151515",
            panel: "#202020",
            panel2: "#292929",
            ink: "#d9d9d9",
            soft: "#a9a9a9",
            muted: "#7d7d7d",
            line: "#3c3c3c",
            accent: "#cecece",
            on_accent: "#161616",
            accent_ink: "#eaeaea",
        }
    } else {
        Tone {
            bg: "#f1f1f1",
            panel: "#ffffff",
            panel2: "#f8f8f8",
            ink: "#2b2b2b",
            soft: "#565656",
            muted: "#7c7c7c",
            line: "#d4d4d4",
            accent: "#5a5a5a",
            on_accent: "#ffffff",
            accent_ink: "#363636",
        }
    }
}

fn esc(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for ch in s.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            _ => out.push(ch),
        }
    }
    out
}

#[allow(clippy::too_many_arguments)]
fn rect(x: f32, y: f32, w: f32, h: f32, fill: &str, stroke: &str, sw: f32, rx: f32) -> String {
    let stroke_attr = if stroke == "none" || sw <= 0.0 {
        String::new()
    } else {
        format!(" stroke=\"{stroke}\" stroke-width=\"{sw:.1}\"")
    };
    let rx_attr = if rx > 0.0 {
        format!(" rx=\"{rx:.1}\"")
    } else {
        String::new()
    };
    format!(
        "<rect x=\"{x:.1}\" y=\"{y:.1}\" width=\"{w:.1}\" height=\"{h:.1}\"{rx_attr} fill=\"{fill}\"{stroke_attr}/>"
    )
}

fn bar(x: f32, y: f32, w: f32, h: f32, fill: &str) -> String {
    rect(x, y, w, h, fill, "none", 0.0, (h * 0.45).min(6.0))
}

fn circle(cx: f32, cy: f32, r: f32, fill: &str, stroke: &str, sw: f32) -> String {
    let stroke_attr = if stroke == "none" || sw <= 0.0 {
        String::new()
    } else {
        format!(" stroke=\"{stroke}\" stroke-width=\"{sw:.1}\"")
    };
    format!("<circle cx=\"{cx:.1}\" cy=\"{cy:.1}\" r=\"{r:.1}\" fill=\"{fill}\"{stroke_attr}/>")
}

fn label(s: &mut String, x: f32, y: f32, size: f32, fill: &str, text: &str, serif: bool) {
    let family = if serif {
        "Georgia, serif"
    } else {
        "Segoe UI, sans-serif"
    };
    let _ = write!(
        s,
        "<text x=\"{x:.1}\" y=\"{y:.1}\" font-family=\"{family}\" font-size=\"{size:.1}\" fill=\"{fill}\">{}</text>",
        esc(text)
    );
}

fn wrap_svg(body: &str) -> String {
    wrap_sized(body, CANVAS_W, CANVAS_H)
}

fn wrap_sized(body: &str, width: f32, height: f32) -> String {
    format!(
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{width:.0}\" height=\"{height:.0}\" viewBox=\"0 0 {width:.0} {height:.0}\">{body}</svg>"
    )
}

struct Geom {
    sw: f32,
    rx: f32,
    card_rx: f32,
    serif: bool,
    x: f32,
    y: f32,
    w: f32,
    h: f32,
}

fn geom(spec: &WireSpec<'_>) -> Geom {
    let sw = spec.style.border_width.clamp(0.5, 4.0);
    let sharp = spec.style.sharp || spec.style.radius == Some(0.0);
    let rx = if sharp {
        0.0
    } else {
        spec.style.radius.unwrap_or(6.0).clamp(0.0, 24.0)
    };
    let card_rx = if sharp {
        0.0
    } else {
        spec.style
            .card_radius
            .unwrap_or(spec.style.radius.unwrap_or(10.0))
            .clamp(0.0, 28.0)
    };
    let (x, y, w, h) = match spec.layout.shell {
        Shell::Side => (172.0, 28.0, 760.0, 544.0),
        Shell::Top => (28.0, 76.0, 904.0, 496.0),
    };
    Geom {
        sw,
        rx,
        card_rx,
        serif: spec.style.serif,
        x,
        y,
        w,
        h,
    }
}

fn shell(t: &Tone, g: &Geom, shell: Shell, out: &mut String) {
    match shell {
        Shell::Side => {
            out.push_str(&rect(0.0, 0.0, 148.0, CANVAS_H, t.panel, t.line, g.sw, 0.0));
            out.push_str(&rect(18.0, 20.0, 26.0, 26.0, t.accent, "none", 0.0, g.rx));
            out.push_str(&bar(52.0, 29.0, 70.0, 8.0, t.ink));
            for i in 0..9 {
                let y = 78.0 + i as f32 * 42.0;
                let active = i == 0;
                if active {
                    out.push_str(&rect(
                        12.0,
                        y - 8.0,
                        124.0,
                        32.0,
                        t.panel2,
                        t.line,
                        g.sw,
                        g.rx,
                    ));
                }
                out.push_str(&circle(
                    30.0,
                    y + 8.0,
                    6.0,
                    if active { t.accent } else { t.muted },
                    "none",
                    0.0,
                ));
                out.push_str(&bar(
                    46.0,
                    y + 4.0,
                    if active {
                        58.0
                    } else {
                        44.0 + (i % 3) as f32 * 8.0
                    },
                    8.0,
                    if active { t.ink } else { t.soft },
                ));
            }
        }
        Shell::Top => {
            out.push_str(&rect(0.0, 0.0, CANVAS_W, 50.0, t.panel, t.line, g.sw, 0.0));
            out.push_str(&rect(18.0, 13.0, 24.0, 24.0, t.accent, "none", 0.0, g.rx));
            out.push_str(&bar(50.0, 21.0, 78.0, 8.0, t.ink));
            for i in 0..7 {
                let x = 172.0 + i as f32 * 76.0;
                if i == 0 {
                    out.push_str(&rect(x, 10.0, 68.0, 30.0, t.panel2, t.accent, g.sw, g.rx));
                }
                out.push_str(&bar(
                    x + 10.0,
                    21.0,
                    40.0 + (i % 2) as f32 * 8.0,
                    8.0,
                    if i == 0 { t.ink } else { t.muted },
                ));
            }
        }
    }
}

fn page_head(t: &Tone, g: &Geom, kicker: &str, title: &str, out: &mut String) -> f32 {
    let x = g.x;
    let y = g.y;
    let mut s = String::new();
    label(&mut s, x, y + 12.0, 12.0, t.muted, kicker, false);
    label(&mut s, x, y + 46.0, 30.0, t.ink, title, g.serif);
    s.push_str(&rect(
        x,
        y + 62.0,
        g.w,
        g.sw.max(1.0),
        t.line,
        "none",
        0.0,
        0.0,
    ));
    out.push_str(&s);
    y + 78.0
}

fn section_title(s: &mut String, t: &Tone, x: f32, y: f32, text: &str) {
    label(s, x, y + 10.0, 12.0, t.muted, text, false);
}

#[allow(clippy::too_many_arguments)]
fn row_lines(
    s: &mut String,
    t: &Tone,
    g: &Geom,
    x: f32,
    y: f32,
    w: f32,
    rows: usize,
    row_h: f32,
    with_cover: bool,
) -> f32 {
    let mut cy = y;
    for i in 0..rows {
        let mut lx = x;
        if with_cover {
            s.push_str(&rect(
                lx,
                cy + 4.0,
                row_h - 8.0,
                row_h - 8.0,
                t.panel2,
                t.line,
                g.sw,
                4.0,
            ));
            lx += row_h + 8.0;
        }
        s.push_str(&bar(
            lx,
            cy + row_h * 0.32,
            (w - (lx - x)) * 0.45,
            7.0,
            t.ink,
        ));
        s.push_str(&bar(
            lx,
            cy + row_h * 0.58,
            (w - (lx - x)) * 0.28,
            6.0,
            t.muted,
        ));
        if i + 1 < rows {
            s.push_str(&rect(x, cy + row_h, w, 1.0, t.line, "none", 0.0, 0.0));
        }
        cy += row_h;
    }
    cy
}

// ---------------- 首页 ----------------

fn page_home_body(t: &Tone, g: &Geom, layout: &ThemeLayout, out: &mut String) {
    match layout.home {
        HomeArchetype::Ledger => home_ledger(t, g, &layout.home_modules, out),
        HomeArchetype::Editorial => home_editorial(t, g, out),
        HomeArchetype::Shelf => home_shelf(t, g, out),
        HomeArchetype::Console => home_console(t, g, out),
        HomeArchetype::Spotlight => home_spotlight(t, g, out),
        HomeArchetype::Terminal => home_terminal(t, g, out),
        HomeArchetype::Glass => home_glass(t, g, out),
    }
}

fn home_ledger(t: &Tone, g: &Geom, modules: &[HomeModule], out: &mut String) {
    let mut y = page_head(t, g, "YOUR LEDGER", "首页 · Ledger", out);
    let x = g.x;
    let w = g.w;
    let bottom = g.y + g.h;
    let mut s = String::new();
    for m in modules {
        if y > bottom - 30.0 {
            break;
        }
        match m {
            HomeModule::Hero => {
                s.push_str(&bar(x, y, 260.0, 18.0, t.ink));
                s.push_str(&bar(x, y + 26.0, 170.0, 8.0, t.muted));
                s.push_str(&rect(
                    x + w - 150.0,
                    y,
                    70.0,
                    38.0,
                    t.panel2,
                    t.line,
                    g.sw,
                    g.rx,
                ));
                s.push_str(&rect(
                    x + w - 70.0,
                    y,
                    70.0,
                    38.0,
                    t.panel2,
                    t.line,
                    g.sw,
                    g.rx,
                ));
                y += 64.0;
            }
            HomeModule::Search => {
                s.push_str(&rect(x, y, w, 38.0, t.panel, t.line, g.sw, g.rx));
                s.push_str(&circle(x + 20.0, y + 19.0, 6.0, "none", t.muted, 1.5));
                s.push_str(&bar(x + 34.0, y + 15.0, 190.0, 7.0, t.muted));
                s.push_str(&rect(
                    x + w - 58.0,
                    y + 8.0,
                    44.0,
                    22.0,
                    t.panel2,
                    t.line,
                    g.sw,
                    4.0,
                ));
                y += 54.0;
            }
            HomeModule::Continue => {
                section_title(&mut s, t, x, y, "Continue");
                y += 18.0;
                let cw = (w - 24.0) / 3.0;
                for i in 0..3 {
                    let cx = x + i as f32 * (cw + 12.0);
                    s.push_str(&rect(cx, y, cw, 68.0, t.panel, t.line, g.sw, g.card_rx));
                    s.push_str(&rect(
                        cx + 10.0,
                        y + 12.0,
                        44.0,
                        44.0,
                        t.panel2,
                        t.line,
                        g.sw,
                        4.0,
                    ));
                    s.push_str(&bar(cx + 62.0, y + 18.0, cw - 76.0, 7.0, t.ink));
                    s.push_str(&bar(cx + 62.0, y + 33.0, (cw - 76.0) * 0.6, 6.0, t.muted));
                    s.push_str(&rect(
                        cx + 62.0,
                        y + 50.0,
                        cw - 76.0,
                        3.0,
                        t.line,
                        "none",
                        0.0,
                        1.0,
                    ));
                    s.push_str(&rect(
                        cx + 62.0,
                        y + 50.0,
                        (cw - 76.0) * 0.35,
                        3.0,
                        t.accent,
                        "none",
                        0.0,
                        1.0,
                    ));
                }
                y += 86.0;
            }
            HomeModule::Latest => {
                section_title(&mut s, t, x, y, "Latest");
                y += 16.0;
                let rows = 3usize;
                let rh = 42.0;
                s.push_str(&rect(
                    x,
                    y,
                    w,
                    rows as f32 * rh,
                    t.panel,
                    t.line,
                    g.sw,
                    g.card_rx,
                ));
                row_lines(&mut s, t, g, x + 12.0, y, w - 24.0, rows, rh, true);
                y += rows as f32 * rh + 18.0;
            }
            HomeModule::Shows => {
                section_title(&mut s, t, x, y, "Shows");
                y += 14.0;
                let n = 6usize;
                let cw = (w - 10.0 * (n as f32 - 1.0)) / n as f32;
                for i in 0..n {
                    let cx = x + i as f32 * (cw + 10.0);
                    s.push_str(&rect(
                        cx,
                        y,
                        cw,
                        cw,
                        t.panel2,
                        t.line,
                        g.sw,
                        g.card_rx.min(10.0),
                    ));
                    s.push_str(&bar(cx, y + cw + 8.0, cw * 0.72, 7.0, t.ink));
                    s.push_str(&bar(cx, y + cw + 20.0, cw * 0.4, 5.0, t.muted));
                }
                y += cw + 36.0;
            }
            HomeModule::Picks => {
                section_title(&mut s, t, x, y, "Picks");
                y += 16.0;
                let n = 4usize;
                let cw = (w - 10.0 * (n as f32 - 1.0)) / n as f32;
                for i in 0..n {
                    let cx = x + i as f32 * (cw + 10.0);
                    s.push_str(&rect(cx, y, cw, 42.0, t.panel, t.line, g.sw, g.rx));
                    s.push_str(&rect(
                        cx + 8.0,
                        y + 9.0,
                        24.0,
                        24.0,
                        t.panel2,
                        t.line,
                        g.sw,
                        4.0,
                    ));
                    s.push_str(&bar(cx + 40.0, y + 17.0, cw - 52.0, 7.0, t.soft));
                }
                y += 58.0;
            }
        }
    }
    out.push_str(&s);
}

fn home_editorial(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = g.y;
    let w = g.w;
    let mut s = String::new();
    s.push_str(&rect(x, y, w, 2.0, t.ink, "none", 0.0, 0.0));
    label(
        &mut s,
        x,
        y + 22.0,
        13.0,
        t.ink,
        "THE DAILY TRANSCRIPT",
        g.serif,
    );
    s.push_str(&bar(x + w - 120.0, y + 12.0, 120.0, 8.0, t.muted));
    s.push_str(&rect(
        x,
        y + 32.0,
        w,
        g.sw.max(1.0),
        t.line,
        "none",
        0.0,
        0.0,
    ));
    let top = y + 46.0;
    let main_w = w * 0.6;
    s.push_str(&bar(x, top, main_w * 0.9, 22.0, t.ink));
    s.push_str(&bar(x, top + 32.0, main_w * 0.66, 22.0, t.ink));
    s.push_str(&bar(x, top + 66.0, main_w * 0.4, 8.0, t.muted));
    s.push_str(&rect(
        x,
        top + 86.0,
        main_w,
        162.0,
        t.panel2,
        t.line,
        g.sw,
        0.0,
    ));
    s.push_str(&bar(x + 16.0, top + 104.0, main_w * 0.5, 9.0, t.soft));
    s.push_str(&bar(x + 16.0, top + 122.0, main_w * 0.36, 7.0, t.muted));
    // 右窄栏：竖线 + 4 条短讯
    let rx = x + main_w + 18.0;
    let rw = w - main_w - 18.0;
    s.push_str(&rect(rx - 9.0, top, 1.0, 266.0, t.line, "none", 0.0, 0.0));
    let mut ry = top;
    for _ in 0..4 {
        s.push_str(&bar(rx, ry, rw * 0.8, 9.0, t.ink));
        s.push_str(&bar(rx, ry + 15.0, rw, 6.0, t.muted));
        s.push_str(&bar(rx, ry + 27.0, rw * 0.72, 6.0, t.muted));
        s.push_str(&rect(rx, ry + 44.0, rw, 1.0, t.line, "none", 0.0, 0.0));
        ry += 60.0;
    }
    // 下半三栏
    let low = top + 276.0;
    s.push_str(&rect(x, low, w, 1.0, t.line, "none", 0.0, 0.0));
    let col_w = (w - 32.0) / 3.0;
    for i in 0..3 {
        let cx = x + i as f32 * (col_w + 16.0);
        s.push_str(&bar(cx, low + 16.0, col_w * 0.72, 11.0, t.ink));
        for j in 0..4 {
            s.push_str(&bar(
                cx,
                low + 38.0 + j as f32 * 15.0,
                if j == 3 { col_w * 0.55 } else { col_w },
                6.0,
                t.muted,
            ));
        }
    }
    out.push_str(&s);
}

fn home_shelf(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = page_head(t, g, "SHELF", "首页 · Shelf", out);
    let mut s = String::new();
    let cols = 5usize;
    let gap = 14.0;
    let cw = (g.w - gap * (cols as f32 - 1.0)) / cols as f32;
    for row in 0..2 {
        for col in 0..cols {
            let cx = x + col as f32 * (cw + gap);
            let cy = y + row as f32 * (cw + 44.0 + gap);
            s.push_str(&rect(
                cx,
                cy,
                cw,
                cw,
                t.panel2,
                t.line,
                g.sw,
                g.card_rx.min(8.0),
            ));
            s.push_str(&circle(
                cx + cw * 0.5,
                cy + cw * 0.5,
                cw * 0.2,
                t.panel,
                t.line,
                g.sw,
            ));
            s.push_str(&bar(cx, cy + cw + 10.0, cw * 0.78, 8.0, t.ink));
            s.push_str(&bar(cx, cy + cw + 24.0, cw * 0.46, 6.0, t.muted));
        }
    }
    out.push_str(&s);
}

fn home_console(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = g.y;
    let w = g.w;
    let h = g.h;
    let mut s = String::new();
    let left_w = 130.0;
    let right_w = 210.0;
    let mid_w = w - left_w - right_w - 24.0;
    // 顶栏
    s.push_str(&rect(x, y, w, 34.0, t.ink, "none", 0.0, 0.0));
    s.push_str(&bar(x + 12.0, y + 13.0, 90.0, 7.0, t.on_accent));
    for i in 0..5 {
        s.push_str(&bar(
            x + 130.0 + i as f32 * 62.0,
            y + 13.0,
            40.0,
            7.0,
            if i == 0 { t.accent } else { t.soft },
        ));
    }
    let top = y + 46.0;
    // 左：频道列
    s.push_str(&rect(x, top, left_w, h - 46.0, t.panel, t.line, g.sw, 0.0));
    for i in 0..8 {
        let ry = top + 14.0 + i as f32 * 34.0;
        s.push_str(&bar(
            x + 10.0,
            ry,
            18.0,
            7.0,
            if i == 0 { t.accent } else { t.muted },
        ));
        s.push_str(&bar(
            x + 34.0,
            ry,
            74.0,
            7.0,
            if i == 0 { t.ink } else { t.soft },
        ));
    }
    // 中：播放队列
    let mx = x + left_w + 12.0;
    row_lines(&mut s, t, g, mx, top + 6.0, mid_w, 10, 38.0, false);
    // 右：播放面板
    let rx = x + w - right_w;
    s.push_str(&rect(
        rx,
        top,
        right_w,
        h - 46.0,
        t.panel2,
        t.line,
        g.sw,
        0.0,
    ));
    s.push_str(&rect(
        rx + 20.0,
        top + 16.0,
        right_w - 40.0,
        right_w - 40.0,
        t.panel,
        t.line,
        g.sw,
        0.0,
    ));
    s.push_str(&bar(
        rx + 20.0,
        top + right_w + 4.0,
        right_w - 70.0,
        10.0,
        t.ink,
    ));
    s.push_str(&bar(
        rx + 20.0,
        top + right_w + 22.0,
        right_w - 110.0,
        7.0,
        t.muted,
    ));
    s.push_str(&rect(
        rx + 20.0,
        top + right_w + 44.0,
        right_w - 40.0,
        4.0,
        t.line,
        "none",
        0.0,
        2.0,
    ));
    s.push_str(&rect(
        rx + 20.0,
        top + right_w + 44.0,
        (right_w - 40.0) * 0.42,
        4.0,
        t.accent,
        "none",
        0.0,
        2.0,
    ));
    for i in 0..3 {
        s.push_str(&circle(
            rx + 62.0 + i as f32 * 44.0,
            top + right_w + 82.0,
            12.0,
            if i == 1 { t.accent } else { t.panel },
            t.line,
            g.sw,
        ));
    }
    out.push_str(&s);
}

fn home_spotlight(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = page_head(t, g, "SPOTLIGHT", "首页 · Spotlight", out);
    let mut s = String::new();
    let hero_w = g.w * 0.62;
    let hero_h = 280.0;
    s.push_str(&rect(
        x, y, hero_w, hero_h, t.panel, t.line, g.sw, g.card_rx,
    ));
    s.push_str(&bar(
        x + 24.0,
        y + hero_h - 92.0,
        hero_w * 0.62,
        20.0,
        t.ink,
    ));
    s.push_str(&bar(
        x + 24.0,
        y + hero_h - 60.0,
        hero_w * 0.4,
        9.0,
        t.muted,
    ));
    s.push_str(&circle(
        x + 56.0,
        y + hero_h - 28.0,
        16.0,
        t.accent,
        "none",
        0.0,
    ));
    s.push_str(&bar(x + 84.0, y + hero_h - 33.0, 86.0, 9.0, t.soft));
    let rx = x + hero_w + 16.0;
    let rw = g.w - hero_w - 16.0;
    for i in 0..3 {
        let ry = y + i as f32 * 96.0;
        s.push_str(&rect(rx, ry, rw, 84.0, t.panel, t.line, g.sw, g.card_rx));
        s.push_str(&rect(
            rx + 12.0,
            ry + 14.0,
            56.0,
            56.0,
            t.panel2,
            t.line,
            g.sw,
            4.0,
        ));
        s.push_str(&bar(rx + 78.0, ry + 22.0, rw - 94.0, 8.0, t.ink));
        s.push_str(&bar(rx + 78.0, ry + 40.0, (rw - 94.0) * 0.62, 6.0, t.muted));
    }
    let row_y = y + hero_h + 22.0;
    let n = 4usize;
    let cw = (g.w - 12.0 * (n as f32 - 1.0)) / n as f32;
    for i in 0..n {
        let cx = x + i as f32 * (cw + 12.0);
        s.push_str(&rect(
            cx,
            row_y,
            cw,
            86.0,
            t.panel2,
            t.line,
            g.sw,
            g.card_rx.min(12.0),
        ));
        s.push_str(&bar(cx + 12.0, row_y + 58.0, cw - 24.0, 7.0, t.soft));
    }
    out.push_str(&s);
}

fn home_terminal(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = g.y;
    let w = g.w;
    let h = g.h;
    let mut s = String::new();
    s.push_str(&rect(x, y, w, h, t.panel, t.line, g.sw, 0.0));
    s.push_str(&rect(x, y, w, 26.0, t.ink, "none", 0.0, 0.0));
    label(
        &mut s,
        x + 10.0,
        y + 18.0,
        11.0,
        t.on_accent,
        "MYTRANSCRIPT :: HOME",
        false,
    );
    let mut cy = y + 40.0;
    label(
        &mut s,
        x + 12.0,
        cy,
        11.0,
        t.accent_ink,
        "$ ls --home",
        false,
    );
    cy += 14.0;
    s.push_str(&rect(x + 12.0, cy, w - 24.0, 1.0, t.line, "none", 0.0, 0.0));
    cy += 10.0;
    for i in 0..11 {
        if cy > y + h - 22.0 {
            break;
        }
        s.push_str(&rect(x + 12.0, cy, 1.0, 14.0, t.line, "none", 0.0, 0.0));
        label(
            &mut s,
            x + 22.0,
            cy + 10.0,
            10.0,
            t.muted,
            &format!("{:02}", i + 1),
            false,
        );
        let hot = i % 4 == 0;
        s.push_str(&bar(
            x + 50.0,
            cy + 3.0,
            if hot {
                300.0
            } else {
                210.0 + (i % 5) as f32 * 22.0
            },
            7.0,
            if hot { t.accent_ink } else { t.soft },
        ));
        s.push_str(&bar(x + w - 140.0, cy + 3.0, 46.0, 7.0, t.muted));
        s.push_str(&bar(x + w - 78.0, cy + 3.0, 58.0, 7.0, t.muted));
        label(
            &mut s,
            x + w - 12.0,
            cy + 10.0,
            10.0,
            if hot { t.accent_ink } else { t.muted },
            if hot { "[PLAY]" } else { "      " },
            false,
        );
        cy += 30.0;
    }
    // 四角机位框
    for (cx, cy2, dx, dy) in [
        (x + 4.0, y + 32.0, 1.0, 1.0),
        (x + w - 4.0, y + 32.0, -1.0, 1.0),
        (x + 4.0, y + h - 4.0, 1.0, -1.0),
        (x + w - 4.0, y + h - 4.0, -1.0, -1.0),
    ] {
        s.push_str(&rect(
            if dx > 0.0 { cx } else { cx - 14.0 },
            cy2,
            14.0,
            2.0,
            t.accent,
            "none",
            0.0,
            0.0,
        ));
        s.push_str(&rect(
            cx,
            if dy > 0.0 { cy2 } else { cy2 - 14.0 },
            2.0,
            14.0,
            t.accent,
            "none",
            0.0,
            0.0,
        ));
    }
    out.push_str(&s);
}

fn home_glass(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = page_head(t, g, "GLASS", "首页 · Glass", out);
    let mut s = String::new();
    let rx = g.card_rx.max(16.0);
    let hero_h = 190.0;
    s.push_str(&rect(x, y, g.w, hero_h, t.panel, t.line, g.sw, rx));
    s.push_str(&circle(
        x + g.w - 90.0,
        y + 60.0,
        70.0,
        t.panel2,
        t.line,
        g.sw,
    ));
    s.push_str(&circle(
        x + g.w - 170.0,
        y + 120.0,
        54.0,
        t.panel2,
        t.line,
        g.sw,
    ));
    s.push_str(&bar(x + 26.0, y + 104.0, g.w * 0.42, 20.0, t.ink));
    s.push_str(&bar(x + 26.0, y + 136.0, g.w * 0.26, 9.0, t.muted));
    s.push_str(&rect(
        x + 26.0,
        y + 154.0,
        96.0,
        26.0,
        t.accent,
        "none",
        0.0,
        13.0,
    ));
    let row = y + hero_h + 16.0;
    let n = 3usize;
    let cw = (g.w - 16.0 * (n as f32 - 1.0)) / n as f32;
    for i in 0..n {
        let cx = x + i as f32 * (cw + 16.0);
        s.push_str(&rect(cx, row, cw, 176.0, t.panel, t.line, g.sw, rx));
        s.push_str(&rect(
            cx + 16.0,
            row + 16.0,
            cw - 32.0,
            86.0,
            t.panel2,
            t.line,
            g.sw,
            rx * 0.6,
        ));
        s.push_str(&bar(cx + 16.0, row + 118.0, cw * 0.62, 9.0, t.ink));
        s.push_str(&bar(cx + 16.0, row + 138.0, cw * 0.42, 7.0, t.muted));
    }
    out.push_str(&s);
}

// ---------------- 资料库 ----------------

fn page_library_body(t: &Tone, g: &Geom, layout: &ThemeLayout, out: &mut String) {
    match layout.library {
        LibraryArchetype::Grid => library_grid(t, g, &layout.library_modules, out),
        LibraryArchetype::List => library_list(t, g, out),
        LibraryArchetype::Console => library_console(t, g, out),
        LibraryArchetype::Spotlight => library_spotlight(t, g, out),
        LibraryArchetype::Terminal => library_terminal(t, g, out),
        LibraryArchetype::Glass => library_glass(t, g, out),
    }
}

fn library_grid(t: &Tone, g: &Geom, modules: &[LibraryModule], out: &mut String) {
    let mut y = page_head(t, g, "COLLECTION", "资料库 · Grid", out);
    let x = g.x;
    let w = g.w;
    let bottom = g.y + g.h;
    let mut s = String::new();
    for m in modules {
        if y > bottom - 26.0 {
            break;
        }
        match m {
            LibraryModule::Search => {
                s.push_str(&rect(x, y, w, 34.0, t.panel, t.line, g.sw, g.rx));
                s.push_str(&bar(x + 14.0, y + 13.0, 160.0, 7.0, t.muted));
                y += 46.0;
            }
            LibraryModule::Tabs => {
                for i in 0..4 {
                    let cx = x + i as f32 * 86.0;
                    s.push_str(&rect(
                        cx,
                        y,
                        76.0,
                        26.0,
                        if i == 0 { t.ink } else { t.panel },
                        if i == 0 { t.ink } else { t.line },
                        g.sw,
                        13.0,
                    ));
                    s.push_str(&bar(
                        cx + 16.0,
                        y + 10.0,
                        44.0,
                        6.0,
                        if i == 0 { t.on_accent } else { t.muted },
                    ));
                }
                y += 38.0;
            }
            LibraryModule::Groups => {
                for i in 0..5 {
                    let cx = x + i as f32 * 92.0;
                    s.push_str(&rect(cx, y, 82.0, 22.0, t.panel2, t.line, g.sw, 11.0));
                    s.push_str(&bar(cx + 12.0, y + 8.0, 54.0, 6.0, t.muted));
                }
                y += 34.0;
            }
            LibraryModule::Shows => {
                let n = 3usize;
                let cw = (w - 12.0 * (n as f32 - 1.0)) / n as f32;
                let rows = 2usize;
                for _r in 0..rows {
                    if y > bottom - 50.0 {
                        break;
                    }
                    for i in 0..n {
                        let cx = x + i as f32 * (cw + 12.0);
                        s.push_str(&rect(cx, y, cw, 78.0, t.panel, t.line, g.sw, g.card_rx));
                        s.push_str(&rect(
                            cx + 10.0,
                            y + 12.0,
                            54.0,
                            54.0,
                            t.panel2,
                            t.line,
                            g.sw,
                            4.0,
                        ));
                        s.push_str(&bar(cx + 74.0, y + 22.0, cw - 88.0, 8.0, t.ink));
                        s.push_str(&bar(cx + 74.0, y + 40.0, (cw - 88.0) * 0.6, 6.0, t.muted));
                    }
                    y += 90.0;
                }
                y += 4.0;
            }
            LibraryModule::Episodes => {
                let rows = 3usize;
                s.push_str(&rect(
                    x,
                    y,
                    w,
                    rows as f32 * 40.0 + 10.0,
                    t.panel,
                    t.line,
                    g.sw,
                    g.card_rx,
                ));
                row_lines(&mut s, t, g, x + 12.0, y + 8.0, w - 24.0, rows, 40.0, true);
                y += rows as f32 * 40.0 + 18.0;
            }
        }
    }
    out.push_str(&s);
}

fn library_list(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = g.y;
    let w = g.w;
    let h = g.h;
    let mut s = String::new();
    let rail_w = 170.0;
    s.push_str(&rect(x, y, rail_w, h, t.panel2, t.line, g.sw, g.card_rx));
    label(&mut s, x + 14.0, y + 22.0, 11.0, t.muted, "INDEX", false);
    for i in 0..10 {
        let ry = y + 38.0 + i as f32 * 30.0;
        if i == 0 {
            s.push_str(&rect(
                x + 8.0,
                ry - 4.0,
                rail_w - 16.0,
                24.0,
                t.panel,
                t.line,
                g.sw,
                4.0,
            ));
        }
        s.push_str(&bar(
            x + 16.0,
            ry + 4.0,
            if i % 3 == 0 {
                104.0
            } else {
                78.0 + (i % 4) as f32 * 10.0
            },
            7.0,
            if i == 0 { t.ink } else { t.soft },
        ));
    }
    let rx = x + rail_w + 14.0;
    let rw = w - rail_w - 14.0;
    s.push_str(&rect(rx, y, rw, h, t.panel, t.line, g.sw, g.card_rx));
    row_lines(&mut s, t, g, rx + 12.0, y + 6.0, rw - 24.0, 12, 44.0, true);
    out.push_str(&s);
}

fn library_console(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = g.y;
    let w = g.w;
    let h = g.h;
    let mut s = String::new();
    let left_w = 130.0;
    let right_w = 200.0;
    let mid_w = w - left_w - right_w - 24.0;
    s.push_str(&rect(x, y, w, 32.0, t.ink, "none", 0.0, 0.0));
    s.push_str(&bar(x + 12.0, y + 12.0, 100.0, 7.0, t.on_accent));
    let top = y + 44.0;
    s.push_str(&rect(x, top, left_w, h - 44.0, t.panel, t.line, g.sw, 0.0));
    for i in 0..8 {
        let ry = top + 14.0 + i as f32 * 32.0;
        s.push_str(&bar(
            x + 10.0,
            ry,
            20.0,
            7.0,
            if i == 1 { t.accent } else { t.muted },
        ));
        s.push_str(&bar(
            x + 36.0,
            ry,
            70.0,
            7.0,
            if i == 1 { t.ink } else { t.soft },
        ));
    }
    let mx = x + left_w + 12.0;
    row_lines(&mut s, t, g, mx, top + 6.0, mid_w, 9, 42.0, false);
    let rx = x + w - right_w;
    s.push_str(&rect(
        rx,
        top,
        right_w,
        h - 44.0,
        t.panel2,
        t.line,
        g.sw,
        0.0,
    ));
    s.push_str(&rect(
        rx + 16.0,
        top + 14.0,
        right_w - 32.0,
        100.0,
        t.panel,
        t.line,
        g.sw,
        0.0,
    ));
    s.push_str(&bar(rx + 16.0, top + 128.0, right_w - 60.0, 9.0, t.ink));
    for i in 0..4 {
        s.push_str(&bar(
            rx + 16.0,
            top + 152.0 + i as f32 * 16.0,
            right_w - 48.0 - (i % 2) as f32 * 24.0,
            6.0,
            t.muted,
        ));
    }
    out.push_str(&s);
}

fn library_spotlight(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = page_head(t, g, "FEATURED", "资料库 · Spotlight", out);
    let mut s = String::new();
    let hero_w = g.w * 0.56;
    let hero_h = 230.0;
    s.push_str(&rect(
        x, y, hero_w, hero_h, t.panel, t.line, g.sw, g.card_rx,
    ));
    s.push_str(&rect(
        x + 20.0,
        y + 20.0,
        120.0,
        120.0,
        t.panel2,
        t.line,
        g.sw,
        6.0,
    ));
    s.push_str(&bar(x + 20.0, y + 156.0, hero_w - 80.0, 14.0, t.ink));
    s.push_str(&bar(x + 20.0, y + 180.0, hero_w * 0.5, 8.0, t.muted));
    s.push_str(&rect(
        x + 20.0,
        y + 198.0,
        86.0,
        22.0,
        t.accent,
        "none",
        0.0,
        11.0,
    ));
    let rx = x + hero_w + 16.0;
    let rw = g.w - hero_w - 16.0;
    for i in 0..4 {
        let ry = y + i as f32 * 60.0;
        s.push_str(&rect(rx, ry, rw, 50.0, t.panel2, t.line, g.sw, g.rx));
        s.push_str(&bar(rx + 14.0, ry + 14.0, rw - 40.0, 7.0, t.ink));
        s.push_str(&bar(rx + 14.0, ry + 29.0, rw - 90.0, 6.0, t.muted));
    }
    let low = y + hero_h + 18.0;
    let n = 4usize;
    let cw = (g.w - 12.0 * (n as f32 - 1.0)) / n as f32;
    for i in 0..n {
        let cx = x + i as f32 * (cw + 12.0);
        s.push_str(&rect(cx, low, cw, 100.0, t.panel, t.line, g.sw, g.card_rx));
        s.push_str(&rect(
            cx + 12.0,
            low + 12.0,
            48.0,
            48.0,
            t.panel2,
            t.line,
            g.sw,
            4.0,
        ));
        s.push_str(&bar(cx + 12.0, low + 72.0, cw - 24.0, 7.0, t.soft));
    }
    out.push_str(&s);
}

fn library_terminal(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = g.y;
    let w = g.w;
    let h = g.h;
    let mut s = String::new();
    s.push_str(&rect(x, y, w, h, t.panel, t.line, g.sw, 0.0));
    s.push_str(&rect(x, y, w, 26.0, t.ink, "none", 0.0, 0.0));
    label(
        &mut s,
        x + 10.0,
        y + 18.0,
        11.0,
        t.on_accent,
        "LIBRARY :: TREE",
        false,
    );
    let mut cy = y + 42.0;
    for i in 0..13 {
        if cy > y + h - 20.0 {
            break;
        }
        let depth = if i < 4 {
            0
        } else if i < 9 {
            1
        } else {
            2
        };
        let ix = x + 18.0 + depth as f32 * 26.0;
        if depth > 0 {
            s.push_str(&rect(
                ix - 16.0,
                cy - 8.0,
                1.0,
                26.0,
                t.line,
                "none",
                0.0,
                0.0,
            ));
            s.push_str(&rect(
                ix - 16.0,
                cy + 3.0,
                10.0,
                1.0,
                t.line,
                "none",
                0.0,
                0.0,
            ));
        }
        label(
            &mut s,
            ix,
            cy + 9.0,
            10.0,
            if depth == 0 { t.accent_ink } else { t.muted },
            if depth == 0 { "▾" } else { "·" },
            false,
        );
        s.push_str(&bar(
            ix + 14.0,
            cy + 1.0,
            180.0 + (i % 4) as f32 * 34.0,
            8.0,
            if depth == 0 { t.ink } else { t.soft },
        ));
        s.push_str(&bar(x + w - 120.0, cy + 1.0, 40.0, 7.0, t.muted));
        s.push_str(&bar(x + w - 68.0, cy + 1.0, 48.0, 7.0, t.muted));
        cy += 30.0;
    }
    out.push_str(&s);
}

fn library_glass(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = page_head(t, g, "GLASS", "资料库 · Glass", out);
    let mut s = String::new();
    let rx = g.card_rx.max(16.0);
    let n = 3usize;
    let cw = (g.w - 16.0 * (n as f32 - 1.0)) / n as f32;
    for i in 0..n {
        let cx = x + i as f32 * (cw + 16.0);
        s.push_str(&rect(cx, y, cw, 180.0, t.panel, t.line, g.sw, rx));
        s.push_str(&circle(
            cx + cw - 44.0,
            y + 40.0,
            30.0,
            t.panel2,
            t.line,
            g.sw,
        ));
        s.push_str(&bar(cx + 16.0, y + 120.0, cw * 0.64, 9.0, t.ink));
        s.push_str(&bar(cx + 16.0, y + 140.0, cw * 0.4, 7.0, t.muted));
    }
    let row = y + 196.0;
    for i in 0..n {
        let cx = x + i as f32 * (cw + 16.0);
        s.push_str(&rect(cx, row, cw, 190.0, t.panel, t.line, g.sw, rx));
        s.push_str(&rect(
            cx + 16.0,
            row + 16.0,
            cw - 32.0,
            96.0,
            t.panel2,
            t.line,
            g.sw,
            rx * 0.7,
        ));
        s.push_str(&bar(cx + 16.0, row + 130.0, cw * 0.56, 8.0, t.ink));
        s.push_str(&bar(cx + 16.0, row + 150.0, cw * 0.34, 6.0, t.muted));
    }
    out.push_str(&s);
}

// ---------------- 播放器 ----------------

fn page_player_body(t: &Tone, g: &Geom, layout: &ThemeLayout, out: &mut String) {
    match layout.player {
        PlayerArchetype::Dock => player_dock(t, g, out),
        PlayerArchetype::Stage => player_stage(t, g, out),
        PlayerArchetype::Split => player_split(t, g, out),
        PlayerArchetype::Minimal => player_minimal(t, g, out),
    }
}

fn player_dock(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    // 上方：隐约的阅读页底
    s.push_str(&rect(g.x, g.y, g.w, 66.0, t.panel, t.line, g.sw, g.rx));
    s.push_str(&bar(g.x + 20.0, g.y + 22.0, 140.0, 8.0, t.muted));
    for i in 0..6 {
        s.push_str(&bar(
            g.x + 24.0,
            g.y + 92.0 + i as f32 * 24.0,
            g.w * (0.6 + (i % 3) as f32 * 0.08),
            8.0,
            t.line,
        ));
    }
    // 底部贴底 dock
    let dy = CANVAS_H - 104.0;
    s.push_str(&rect(0.0, dy, CANVAS_W, 104.0, t.panel, t.line, g.sw, 0.0));
    s.push_str(&rect(0.0, dy, CANVAS_W, 4.0, t.line, "none", 0.0, 0.0));
    s.push_str(&rect(
        0.0,
        dy,
        CANVAS_W * 0.36,
        4.0,
        t.accent,
        "none",
        0.0,
        0.0,
    ));
    s.push_str(&rect(
        24.0,
        dy + 22.0,
        58.0,
        58.0,
        t.panel2,
        t.line,
        g.sw,
        g.card_rx.min(8.0),
    ));
    s.push_str(&bar(98.0, dy + 32.0, 260.0, 11.0, t.ink));
    s.push_str(&bar(98.0, dy + 52.0, 160.0, 8.0, t.muted));
    for i in 0..5 {
        let cx = 640.0 + i as f32 * 58.0;
        let r = if i == 2 { 20.0 } else { 14.0 };
        s.push_str(&circle(
            cx,
            dy + 52.0,
            r,
            if i == 2 { t.accent } else { t.panel },
            t.line,
            g.sw,
        ));
    }
    s.push_str(&bar(CANVAS_W - 80.0, dy + 44.0, 56.0, 8.0, t.muted));
    out.push_str(&s);
}

fn player_stage(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    // 顶角
    s.push_str(&rect(24.0, 20.0, 76.0, 30.0, "none", t.line, g.sw, 15.0));
    s.push_str(&bar(38.0, 32.0, 48.0, 6.0, t.muted));
    label(
        &mut s,
        CANVAS_W / 2.0 - 40.0,
        40.0,
        11.0,
        t.muted,
        "NOW PLAYING",
        false,
    );
    // 居中大封面
    let size = 236.0;
    let cx = (CANVAS_W - size) / 2.0;
    s.push_str(&rect(
        cx + 8.0,
        64.0 + 10.0,
        size,
        size,
        t.line,
        "none",
        0.0,
        g.card_rx,
    ));
    s.push_str(&rect(
        cx, 64.0, size, size, t.panel2, t.line, g.sw, g.card_rx,
    ));
    s.push_str(&circle(
        cx + size / 2.0,
        64.0 + size / 2.0,
        56.0,
        t.panel,
        t.line,
        g.sw,
    ));
    // 标题
    s.push_str(&bar(CANVAS_W / 2.0 - 150.0, 336.0, 300.0, 22.0, t.ink));
    s.push_str(&bar(CANVAS_W / 2.0 - 90.0, 372.0, 180.0, 9.0, t.muted));
    // 进度
    s.push_str(&rect(
        CANVAS_W / 2.0 - 220.0,
        412.0,
        440.0,
        5.0,
        t.line,
        "none",
        0.0,
        2.5,
    ));
    s.push_str(&rect(
        CANVAS_W / 2.0 - 220.0,
        412.0,
        160.0,
        5.0,
        t.accent,
        "none",
        0.0,
        2.5,
    ));
    // 大控制
    s.push_str(&circle(
        CANVAS_W / 2.0 - 110.0,
        478.0,
        20.0,
        t.panel,
        t.line,
        g.sw,
    ));
    s.push_str(&circle(CANVAS_W / 2.0, 478.0, 34.0, t.accent, "none", 0.0));
    s.push_str(&circle(
        CANVAS_W / 2.0 + 110.0,
        478.0,
        20.0,
        t.panel,
        t.line,
        g.sw,
    ));
    out.push_str(&s);
}

fn player_split(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    let lw = 370.0;
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    s.push_str(&rect(0.0, 0.0, lw, CANVAS_H, t.panel, t.line, g.sw, 0.0));
    s.push_str(&rect(
        32.0,
        40.0,
        150.0,
        150.0,
        t.panel2,
        t.line,
        g.sw,
        g.card_rx.min(12.0),
    ));
    s.push_str(&bar(32.0, 214.0, 70.0, 7.0, t.accent_ink));
    s.push_str(&bar(32.0, 238.0, 280.0, 16.0, t.ink));
    s.push_str(&bar(32.0, 262.0, 190.0, 16.0, t.ink));
    s.push_str(&bar(32.0, 296.0, 130.0, 7.0, t.muted));
    s.push_str(&rect(32.0, 340.0, lw - 64.0, 4.0, t.line, "none", 0.0, 2.0));
    s.push_str(&rect(
        32.0,
        340.0,
        (lw - 64.0) * 0.4,
        4.0,
        t.accent,
        "none",
        0.0,
        2.0,
    ));
    s.push_str(&circle(94.0, 410.0, 16.0, t.panel, t.line, g.sw));
    s.push_str(&circle(144.0, 410.0, 26.0, t.accent, "none", 0.0));
    s.push_str(&circle(194.0, 410.0, 16.0, t.panel, t.line, g.sw));
    // 右：文字稿预览
    s.push_str(&rect(lw, 0.0, 1.0, CANVAS_H, t.line, "none", 0.0, 0.0));
    s.push_str(&bar(lw + 24.0, 26.0, 90.0, 8.0, t.muted));
    for i in 0..12 {
        let y = 64.0 + i as f32 * 40.0;
        if y > CANVAS_H - 30.0 {
            break;
        }
        s.push_str(&bar(lw + 24.0, y, 44.0, 6.0, t.muted));
        s.push_str(&bar(
            lw + 84.0,
            y - 4.0,
            400.0 - if i % 3 == 0 { 120.0 } else { 0.0 },
            10.0,
            if i == 1 { t.ink } else { t.soft },
        ));
        s.push_str(&bar(
            lw + 84.0,
            y + 12.0,
            300.0 - if i % 2 == 0 { 90.0 } else { 0.0 },
            7.0,
            t.muted,
        ));
    }
    out.push_str(&s);
}

fn player_minimal(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    let w = 440.0;
    let h = 190.0;
    let x = (CANVAS_W - w) / 2.0;
    let y = (CANVAS_H - h) / 2.0;
    s.push_str(&rect(
        x,
        y,
        w,
        h,
        t.panel,
        t.line,
        g.sw,
        g.card_rx.max(10.0),
    ));
    s.push_str(&rect(
        x + 20.0,
        y + 24.0,
        56.0,
        56.0,
        t.panel2,
        t.line,
        g.sw,
        6.0,
    ));
    s.push_str(&bar(x + 88.0, y + 34.0, 210.0, 10.0, t.ink));
    s.push_str(&bar(x + 88.0, y + 54.0, 130.0, 7.0, t.muted));
    s.push_str(&circle(x + w - 42.0, y + 52.0, 18.0, t.accent, "none", 0.0));
    s.push_str(&rect(
        x + 20.0,
        y + 100.0,
        w - 40.0,
        4.0,
        t.line,
        "none",
        0.0,
        2.0,
    ));
    s.push_str(&rect(
        x + 20.0,
        y + 100.0,
        (w - 40.0) * 0.3,
        4.0,
        t.accent,
        "none",
        0.0,
        2.0,
    ));
    s.push_str(&bar(x + 20.0, y + 114.0, 36.0, 6.0, t.muted));
    s.push_str(&bar(x + w - 56.0, y + 114.0, 36.0, 6.0, t.muted));
    for i in 0..3 {
        let cx = x + w / 2.0 + (i as f32 - 1.0) * 44.0;
        s.push_str(&circle(
            cx,
            y + 150.0,
            if i == 1 { 14.0 } else { 11.0 },
            if i == 1 { t.accent } else { t.panel },
            t.line,
            g.sw,
        ));
    }
    out.push_str(&s);
}

// ---------------- 文字稿 ----------------

fn page_transcript_body(t: &Tone, g: &Geom, layout: &ThemeLayout, out: &mut String) {
    match layout.transcript {
        TranscriptArchetype::Flow => transcript_flow(t, g, out),
        TranscriptArchetype::Split => transcript_split(t, g, out),
        TranscriptArchetype::Focus => transcript_focus(t, g, out),
        TranscriptArchetype::Paper => transcript_paper(t, g, out),
    }
}

fn transcript_flow(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, CANVAS_W, 54.0, t.panel, t.line, g.sw, 0.0));
    s.push_str(&bar(24.0, 20.0, 78.0, 8.0, t.muted));
    s.push_str(&rect(116.0, 14.0, 66.0, 26.0, t.panel2, t.line, g.sw, 13.0));
    s.push_str(&rect(190.0, 14.0, 66.0, 26.0, t.panel2, t.line, g.sw, 13.0));
    let col_w = 560.0;
    let cx = (CANVAS_W - col_w) / 2.0;
    let mut y = 86.0;
    for i in 0..12 {
        if y > CANVAS_H - 30.0 {
            break;
        }
        s.push_str(&bar(cx, y + 3.0, 36.0, 6.0, t.muted));
        s.push_str(&bar(
            cx + 52.0,
            y,
            col_w - 52.0 - if i % 4 == 0 { 130.0 } else { 0.0 },
            11.0,
            if i == 2 { t.ink } else { t.soft },
        ));
        s.push_str(&bar(
            cx + 52.0,
            y + 19.0,
            col_w - 52.0 - if i % 3 == 0 { 220.0 } else { 40.0 },
            7.0,
            t.muted,
        ));
        y += 42.0;
    }
    out.push_str(&s);
}

fn transcript_split(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    let lw = 320.0;
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    s.push_str(&rect(
        24.0,
        24.0,
        lw - 24.0,
        CANVAS_H - 48.0,
        t.panel,
        t.line,
        g.sw,
        g.card_rx,
    ));
    s.push_str(&rect(48.0, 48.0, 130.0, 130.0, t.panel2, t.line, g.sw, 8.0));
    s.push_str(&bar(48.0, 198.0, 60.0, 7.0, t.accent_ink));
    s.push_str(&bar(48.0, 220.0, 210.0, 15.0, t.ink));
    s.push_str(&bar(48.0, 244.0, 150.0, 15.0, t.ink));
    s.push_str(&bar(48.0, 276.0, 120.0, 7.0, t.muted));
    s.push_str(&rect(48.0, 314.0, lw - 96.0, 4.0, t.line, "none", 0.0, 2.0));
    s.push_str(&rect(
        48.0,
        314.0,
        (lw - 96.0) * 0.35,
        4.0,
        t.accent,
        "none",
        0.0,
        2.0,
    ));
    s.push_str(&circle(104.0, 372.0, 14.0, t.panel, t.line, g.sw));
    s.push_str(&circle(150.0, 372.0, 22.0, t.accent, "none", 0.0));
    s.push_str(&circle(196.0, 372.0, 14.0, t.panel, t.line, g.sw));
    // 右侧：标题条 + 列表
    let rx = lw + 24.0;
    let rw = CANVAS_W - rx - 28.0;
    s.push_str(&rect(rx, 24.0, rw, 34.0, t.panel, t.line, g.sw, g.rx));
    let mut y = 78.0;
    for i in 0..9 {
        if y > CANVAS_H - 44.0 {
            break;
        }
        if i == 1 {
            s.push_str(&rect(
                rx - 2.0,
                y - 6.0,
                rw + 4.0,
                42.0,
                t.panel2,
                t.accent,
                g.sw,
                6.0,
            ));
            s.push_str(&rect(rx, y, 3.0, 30.0, t.accent, "none", 0.0, 0.0));
        }
        s.push_str(&bar(rx + 12.0, y + 6.0, 36.0, 6.0, t.muted));
        s.push_str(&bar(
            rx + 58.0,
            y + 2.0,
            rw - 80.0 - if i % 2 == 0 { 90.0 } else { 0.0 },
            9.0,
            if i == 1 { t.ink } else { t.soft },
        ));
        s.push_str(&bar(
            rx + 58.0,
            y + 18.0,
            rw - 140.0 - if i % 3 == 0 { 80.0 } else { 0.0 },
            6.0,
            t.muted,
        ));
        y += 54.0;
    }
    out.push_str(&s);
}

fn transcript_focus(t: &Tone, _g: &Geom, out: &mut String) {
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    s.push_str(&rect(0.0, 0.0, CANVAS_W, 3.0, t.line, "none", 0.0, 0.0));
    s.push_str(&rect(
        0.0,
        0.0,
        CANVAS_W * 0.32,
        3.0,
        t.accent,
        "none",
        0.0,
        0.0,
    ));
    s.push_str(&bar(24.0, 22.0, 70.0, 8.0, t.muted));
    s.push_str(&bar(CANVAS_W - 96.0, 22.0, 72.0, 8.0, t.muted));
    let col_w = 470.0;
    let cx = (CANVAS_W - col_w) / 2.0;
    s.push_str(&bar(cx, 92.0, 70.0, 8.0, t.accent_ink));
    s.push_str(&bar(cx, 116.0, col_w * 0.7, 22.0, t.ink));
    s.push_str(&bar(cx, 150.0, col_w * 0.42, 8.0, t.muted));
    let mut y = 198.0;
    for i in 0..6 {
        if y > CANVAS_H - 46.0 {
            break;
        }
        if i == 1 {
            s.push_str(&rect(cx, y, 30.0, 3.0, t.accent, "none", 0.0, 0.0));
            y += 14.0;
        }
        s.push_str(&bar(cx, y, 32.0, 6.0, t.muted));
        s.push_str(&bar(
            cx,
            y + 14.0,
            col_w - if i % 3 == 0 { 120.0 } else { 0.0 },
            14.0,
            if i == 1 { t.ink } else { t.soft },
        ));
        s.push_str(&bar(
            cx,
            y + 38.0,
            col_w - if i % 2 == 0 { 200.0 } else { 40.0 },
            14.0,
            if i == 1 { t.ink } else { t.soft },
        ));
        y += 76.0;
    }
    out.push_str(&s);
}

fn transcript_paper(t: &Tone, g: &Geom, out: &mut String) {
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    s.push_str(&rect(0.0, 0.0, CANVAS_W, 44.0, t.bg, t.line, g.sw, 0.0));
    s.push_str(&bar(24.0, 16.0, 66.0, 7.0, t.muted));
    let pw = 610.0;
    let ph = 494.0;
    let px = (CANVAS_W - pw) / 2.0;
    let py = 72.0;
    s.push_str(&rect(px + 7.0, py + 9.0, pw, ph, t.line, "none", 0.0, 3.0));
    s.push_str(&rect(px, py, pw, ph, t.panel, t.line, g.sw, 3.0));
    let mx = px + 48.0;
    let tw = pw - 96.0;
    label(
        &mut s,
        px + pw / 2.0 - 32.0,
        py + 40.0,
        11.0,
        t.muted,
        "TRANSCRIPT",
        false,
    );
    s.push_str(&bar(px + pw / 2.0 - 150.0, py + 54.0, 300.0, 18.0, t.ink));
    s.push_str(&bar(px + pw / 2.0 - 96.0, py + 82.0, 192.0, 7.0, t.muted));
    s.push_str(&rect(mx, py + 104.0, tw, 1.0, t.line, "none", 0.0, 0.0));
    let mut y = py + 122.0;
    for i in 0..9 {
        if y > py + ph - 70.0 {
            break;
        }
        s.push_str(&bar(mx, y + 3.0, 28.0, 5.0, t.muted));
        s.push_str(&bar(
            mx + 40.0,
            y,
            tw - 40.0 - if i % 3 == 0 { 90.0 } else { 0.0 },
            8.0,
            if i == 0 { t.ink } else { t.soft },
        ));
        s.push_str(&bar(
            mx + 40.0,
            y + 14.0,
            tw - 40.0 - if i % 2 == 0 { 160.0 } else { 30.0 },
            8.0,
            if i == 0 { t.ink } else { t.soft },
        ));
        y += 34.0;
    }
    s.push_str(&rect(mx, py + ph - 46.0, tw, 1.0, t.line, "none", 0.0, 0.0));
    s.push_str(&rect(mx, py + ph - 30.0, tw, 4.0, t.line, "none", 0.0, 2.0));
    s.push_str(&rect(
        mx,
        py + ph - 30.0,
        tw * 0.28,
        4.0,
        t.accent,
        "none",
        0.0,
        2.0,
    ));
    s.push_str(&circle(
        px + pw / 2.0 - 28.0,
        py + ph - 14.0,
        8.0,
        t.panel,
        t.line,
        g.sw,
    ));
    s.push_str(&circle(
        px + pw / 2.0,
        py + ph - 14.0,
        10.0,
        t.accent,
        "none",
        0.0,
    ));
    s.push_str(&circle(
        px + pw / 2.0 + 28.0,
        py + ph - 14.0,
        8.0,
        t.panel,
        t.line,
        g.sw,
    ));
    out.push_str(&s);
}

// ---------------- 设置 ----------------

fn page_settings_body(t: &Tone, g: &Geom, layout: &ThemeLayout, out: &mut String) {
    match layout.settings {
        SettingsArchetype::Sidebar => settings_sidebar(t, g, out),
        SettingsArchetype::Tabs => settings_tabs(t, g, out),
        SettingsArchetype::Cards => settings_cards(t, g, out),
    }
}

fn pane_lines(t: &Tone, g: &Geom, x: f32, y: f32, w: f32, h: f32, out: &mut String) {
    let mut s = String::new();
    s.push_str(&bar(x, y, 110.0, 12.0, t.ink));
    let mut cy = y + 28.0;
    let mut i = 0usize;
    while cy + 26.0 < y + h {
        s.push_str(&rect(x, cy, w, 26.0, t.panel2, t.line, g.sw, 0.0));
        s.push_str(&bar(
            x + 10.0,
            cy + 9.0,
            130.0 + (i % 3) as f32 * 26.0,
            7.0,
            t.soft,
        ));
        s.push_str(&rect(
            x + w - 62.0,
            cy + 5.0,
            38.0,
            16.0,
            t.panel,
            t.line,
            g.sw,
            8.0,
        ));
        s.push_str(&circle(x + w - 46.0, cy + 13.0, 5.0, t.accent, "none", 0.0));
        cy += 28.0;
        i += 1;
    }
    out.push_str(&s);
}

fn settings_sidebar(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let y = page_head(t, g, "SETTINGS", "设置 · Sidebar", out);
    let mut s = String::new();
    let rail_w = 190.0;
    let rail_h = (g.y + g.h - y).min(400.0);
    s.push_str(&rect(
        x, y, rail_w, rail_h, t.panel, t.line, g.sw, g.card_rx,
    ));
    for i in 0..11 {
        let ry = y + 10.0 + i as f32 * 32.0;
        if i == 7 {
            s.push_str(&rect(
                x + 6.0,
                ry - 3.0,
                rail_w - 12.0,
                26.0,
                t.panel2,
                "none",
                0.0,
                4.0,
            ));
            s.push_str(&rect(
                x + 2.0,
                ry - 3.0,
                2.0,
                26.0,
                t.accent,
                "none",
                0.0,
                0.0,
            ));
        }
        s.push_str(&bar(
            x + 16.0,
            ry + 5.0,
            if i == 7 {
                92.0
            } else {
                68.0 + (i % 3) as f32 * 14.0
            },
            8.0,
            if i == 7 { t.ink } else { t.muted },
        ));
    }
    let mx = x + rail_w + 14.0;
    let mw = g.w - rail_w - 14.0;
    let mh = g.y + g.h - y;
    s.push_str(&rect(mx, y, mw, mh, t.panel, t.line, g.sw, g.card_rx));
    pane_lines(t, g, mx + 18.0, y + 18.0, mw - 36.0, mh - 36.0, &mut s);
    out.push_str(&s);
}

fn settings_tabs(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let mut y = page_head(t, g, "SETTINGS", "设置 · Tabs", out);
    let mut s = String::new();
    s.push_str(&rect(x, y, g.w, 1.0, t.line, "none", 0.0, 0.0));
    for i in 0..8 {
        let tx = x + i as f32 * 88.0;
        if i == 4 {
            s.push_str(&rect(tx, y - 1.0, 80.0, 32.0, t.panel2, "none", 0.0, 4.0));
            s.push_str(&rect(
                tx + 4.0,
                y + 29.0,
                72.0,
                2.0,
                t.accent,
                "none",
                0.0,
                0.0,
            ));
        }
        s.push_str(&bar(
            tx + 10.0,
            y + 12.0,
            54.0,
            7.0,
            if i == 4 { t.ink } else { t.muted },
        ));
    }
    y += 42.0;
    let mh = g.y + g.h - y;
    s.push_str(&rect(x, y, g.w, mh, t.panel, t.line, g.sw, g.card_rx));
    pane_lines(t, g, x + 20.0, y + 18.0, g.w - 40.0, mh - 36.0, &mut s);
    out.push_str(&s);
}

fn settings_cards(t: &Tone, g: &Geom, out: &mut String) {
    let x = g.x;
    let mut y = page_head(t, g, "SETTINGS", "设置 · Cards", out);
    let mut s = String::new();
    let n = 4usize;
    let gap = 12.0;
    let cw = (g.w - gap * (n as f32 - 1.0)) / n as f32;
    let ch = 62.0;
    for i in 0..13 {
        let col = i % n;
        let row = i / n;
        let cx = x + col as f32 * (cw + gap);
        let cy = y + row as f32 * (ch + gap);
        let on = i == 8;
        s.push_str(&rect(
            cx,
            cy,
            cw,
            ch,
            if on { t.panel2 } else { t.panel },
            if on { t.accent } else { t.line },
            g.sw,
            g.card_rx.min(12.0),
        ));
        label(
            &mut s,
            cx + 10.0,
            cy + 18.0,
            9.0,
            if on { t.accent_ink } else { t.muted },
            &format!("{:02}", i + 1),
            false,
        );
        s.push_str(&bar(
            cx + 10.0,
            cy + 34.0,
            cw * 0.56,
            8.0,
            if on { t.ink } else { t.soft },
        ));
    }
    y += 3.0 * (ch + gap) + 4.0;
    let mh = (g.y + g.h - y).max(120.0);
    s.push_str(&rect(x, y, g.w, mh, t.panel, t.line, g.sw, g.card_rx));
    pane_lines(t, g, x + 20.0, y + 18.0, g.w - 40.0, mh - 36.0, &mut s);
    out.push_str(&s);
}

fn page_body(spec: &WireSpec<'_>, page: &str) -> String {
    let t = tone(spec.dark);
    let g = geom(spec);
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, CANVAS_W, CANVAS_H, t.bg, "none", 0.0, 0.0));
    shell(&t, &g, spec.layout.shell, &mut s);
    // 页面角标：骨架名（功能性标签）
    let tag = format!("{} · {}", spec.name, spec.id);
    label(&mut s, 12.0, CANVAS_H - 8.0, 8.0, t.muted, &tag, false);
    match page {
        "home" => page_home_body(&t, &g, spec.layout, &mut s),
        "library" => page_library_body(&t, &g, spec.layout, &mut s),
        "player" => page_player_body(&t, &g, spec.layout, &mut s),
        "transcript" => page_transcript_body(&t, &g, spec.layout, &mut s),
        "settings" => page_settings_body(&t, &g, spec.layout, &mut s),
        _ => {}
    }
    s
}

pub const PAGES: [&str; 5] = ["home", "library", "player", "transcript", "settings"];

pub fn page_svg(spec: &WireSpec<'_>, page: &str) -> String {
    wrap_svg(&page_body(spec, page))
}

pub fn page_title(page: &str) -> String {
    let upper = page.to_uppercase();
    match page {
        "home" => format!("{upper} / 首页"),
        "library" => format!("{upper} / 资料库"),
        "player" => format!("{upper} / 播放器"),
        "transcript" => format!("{upper} / 文字稿"),
        "settings" => format!("{upper} / 设置"),
        _ => upper,
    }
}

pub fn page_archetype(spec: &WireSpec<'_>, page: &str) -> String {
    let l = spec.layout;
    match page {
        "home" => format!("{:?}", l.home).to_lowercase(),
        "library" => format!("{:?}", l.library).to_lowercase(),
        "player" => format!("{:?}", l.player).to_lowercase(),
        "transcript" => format!("{:?}", l.transcript).to_lowercase(),
        "settings" => format!("{:?}", l.settings).to_lowercase(),
        _ => String::new(),
    }
}

/// 3 列矩阵：每格 0.5 倍缩放的五页灰度线框，顶部一行写主题名与骨架摘要。
pub fn matrix_svg(spec: &WireSpec<'_>) -> String {
    let t = tone(spec.dark);
    let cell_w = CANVAS_W * 0.5;
    let cell_h = CANVAS_H * 0.5;
    let head_h = 34.0;
    let cols = 3usize;
    let rows = PAGES.len().div_ceil(cols);
    let gap = 14.0;
    let total_w = cols as f32 * cell_w + (cols as f32 + 1.0) * gap;
    let total_h = head_h + rows as f32 * (cell_h + 24.0 + gap) + gap;
    let mut s = String::new();
    s.push_str(&rect(0.0, 0.0, total_w, total_h, t.bg, "none", 0.0, 0.0));
    label(
        &mut s,
        16.0,
        24.0,
        13.0,
        t.ink,
        &format!(
            "{} / {} · shell={} home={} library={} player={} transcript={} settings={}",
            spec.name,
            spec.id,
            format!("{:?}", spec.layout.shell).to_lowercase(),
            page_archetype(spec, "home"),
            page_archetype(spec, "library"),
            page_archetype(spec, "player"),
            page_archetype(spec, "transcript"),
            page_archetype(spec, "settings"),
        ),
        spec.style.serif,
    );
    for (i, page) in PAGES.iter().enumerate() {
        let col = i % cols;
        let row = i / cols;
        let x = gap + col as f32 * (cell_w + gap);
        let y = head_h + row as f32 * (cell_h + 24.0 + gap);
        s.push_str(&rect(x, y, cell_w, cell_h, t.panel, t.line, 1.0, 0.0));
        label(
            &mut s,
            x + 6.0,
            y + 16.0,
            11.0,
            t.ink,
            &page_title(page),
            false,
        );
        let body = page_body(spec, page);
        let _ = write!(
            s,
            "<svg x=\"{x:.1}\" y=\"{:.1}\" width=\"{cell_w:.1}\" height=\"{cell_h:.1}\" viewBox=\"0 0 {CANVAS_W:.0} {CANVAS_H:.0}\">{body}</svg>",
            y + 20.0
        );
    }
    // 最后一格：骨架/样式摘要
    let idx = PAGES.len();
    let col = idx % cols;
    let row = idx / cols;
    let x = gap + col as f32 * (cell_w + gap);
    let y = head_h + row as f32 * (cell_h + 24.0 + gap);
    let mut cx = x + 14.0;
    let _ = write!(
        s,
        "<text x=\"{cx:.1}\" y=\"{:.1}\" font-family=\"Consolas, monospace\" font-size=\"11\" fill=\"{}\">layout / style</text>",
        y + 22.0,
        t.ink
    );
    cx = x + 14.0;
    let info = [
        format!(
            "home_modules: {:?}",
            spec.layout
                .home_modules
                .iter()
                .map(|m| format!("{m:?}").to_lowercase())
                .collect::<Vec<_>>()
                .join(",")
        ),
        format!(
            "library_modules: {:?}",
            spec.layout
                .library_modules
                .iter()
                .map(|m| format!("{m:?}").to_lowercase())
                .collect::<Vec<_>>()
                .join(",")
        ),
        format!("radius: {:?}", spec.style.radius),
        format!("card_radius: {:?}", spec.style.card_radius),
        format!("border_width: {}", spec.style.border_width),
        format!("shadow: {}", spec.style.shadow),
        format!("serif: {}", spec.style.serif),
        format!("sharp: {}", spec.style.sharp),
        format!("font_ui: {}", spec.style.font_ui),
        format!("font_body: {}", spec.style.font_body),
        format!("font_title: {}", spec.style.font_title),
    ];
    for (i, line) in info.iter().enumerate() {
        label(
            &mut s,
            cx,
            y + 42.0 + i as f32 * 15.0,
            10.0,
            t.soft,
            line,
            false,
        );
    }
    wrap_sized(&s, total_w, total_h)
}

#[cfg(test)]
mod tests {
    use super::*;
    use mt_core::theme::{ResolvedTheme, ThemeMode, ThemeSpec};

    fn sample(
        home: HomeArchetype,
        player: PlayerArchetype,
        transcript: TranscriptArchetype,
    ) -> ThemeSpec {
        let mut s = ThemeSpec::new("wire-test", "线框测试");
        s.light = Some(mt_core::theme::ThemeTokens {
            bg: Some("#f4f4f4".into()),
            panel: Some("#ffffff".into()),
            ink: Some("#222222".into()),
            accent: Some("#555555".into()),
            ..Default::default()
        });
        s.layout.home = home;
        s.layout.player = player;
        s.layout.transcript = transcript;
        s
    }

    fn resolved(spec: &ThemeSpec) -> ResolvedTheme {
        spec.resolve(ThemeMode::Light).unwrap()
    }

    fn body(spec: &ThemeSpec, page: &str) -> String {
        let r = resolved(spec);
        let spec = WireSpec {
            id: &r.id,
            name: &r.name,
            dark: r.dark,
            layout: &r.layout,
            style: &r.style,
        };
        page_svg(&spec, page)
    }

    #[test]
    fn different_archetypes_produce_different_wireframes() {
        let a = sample(
            HomeArchetype::Ledger,
            PlayerArchetype::Dock,
            TranscriptArchetype::Flow,
        );
        let b = sample(
            HomeArchetype::Console,
            PlayerArchetype::Stage,
            TranscriptArchetype::Paper,
        );
        for page in ["home", "player", "transcript"] {
            assert_ne!(body(&a, page), body(&b, page), "{page} 线框应随骨架变化");
        }
        // 每个骨架枚举值都生成出非空且两两不同的线框
        let mut homes = std::collections::HashSet::new();
        for home in HomeArchetype::ALL {
            let s = sample(home, PlayerArchetype::Dock, TranscriptArchetype::Flow);
            let svg = body(&s, "home");
            assert!(svg.starts_with("<svg") && svg.len() > 2000);
            assert!(homes.insert(svg), "首页骨架 {home:?} 线框重复");
        }
        let mut players = std::collections::HashSet::new();
        for player in PlayerArchetype::ALL {
            let s = sample(HomeArchetype::Ledger, player, TranscriptArchetype::Flow);
            assert!(
                players.insert(body(&s, "player")),
                "播放器骨架 {player:?} 线框重复"
            );
        }
        let mut transcripts = std::collections::HashSet::new();
        for tr in TranscriptArchetype::ALL {
            let s = sample(HomeArchetype::Ledger, PlayerArchetype::Dock, tr);
            assert!(
                transcripts.insert(body(&s, "transcript")),
                "文字稿骨架 {tr:?} 线框重复"
            );
        }
    }

    #[test]
    fn home_module_order_changes_wireframe() {
        let mut a = sample(
            HomeArchetype::Ledger,
            PlayerArchetype::Dock,
            TranscriptArchetype::Flow,
        );
        a.layout.home_modules = vec![HomeModule::Hero, HomeModule::Shows, HomeModule::Latest];
        let mut b = a.clone();
        b.layout.home_modules = vec![HomeModule::Hero, HomeModule::Latest, HomeModule::Shows];
        assert_ne!(body(&a, "home"), body(&b, "home"));
    }

    #[test]
    fn matrix_contains_all_pages_and_summary() {
        let spec = sample(
            HomeArchetype::Ledger,
            PlayerArchetype::Dock,
            TranscriptArchetype::Flow,
        );
        let r = resolved(&spec);
        let w = WireSpec {
            id: &r.id,
            name: &r.name,
            dark: r.dark,
            layout: &r.layout,
            style: &r.style,
        };
        let svg = matrix_svg(&w);
        assert!(svg.starts_with("<svg"));
        for page in PAGES {
            assert!(svg.contains(&page_title(page)), "矩阵缺少 {page}");
        }
        assert!(svg.contains("home_modules:"));
        assert!(svg.contains("settings=sidebar"));
    }
}
