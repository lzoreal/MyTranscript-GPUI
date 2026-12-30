//! 芯片：选项 chips、迷你胶囊、跳过按钮。

use super::*;

/// 按钮/芯片文字：console 主题是等宽 + 加字距的小标签（`.btn` 的 mono/uppercase 覆盖）。
pub(crate) fn label_node(p: &Palette, label: &str) -> Div {
    if p.pack == crate::theme::Pack::Surveillance {
        let has_cjk = !label.is_ascii();
        return div()
            .font_family("Consolas")
            .text_size(crate::ui::fs(11.))
            .font_weight(gpui::FontWeight::NORMAL)
            .child(if has_cjk {
                label.to_string()
            } else {
                tracked(label)
            });
    }
    if p.kind == crate::theme::Kind::Console {
        // CSS `letter-spacing:.08em` 只对拉丁字母有明显字距；中文按钮不再逐字插 thin space，
        // 否则「＋ 通过 RSS 添加」会比真壳宽出一截。
        let has_cjk = !label.is_ascii();
        div()
            .font_family("Consolas")
            .text_size(crate::ui::fs(11.))
            .font_weight(gpui::FontWeight::NORMAL)
            .child(if has_cjk {
                label.to_string()
            } else {
                tracked(label)
            })
    } else {
        div().child(label.to_string())
    }
}

/// 只展示信息、不可点的徽标：与未选中的 chip 同外观，但不带手型光标与 hover 渐变，
/// 避免用户误以为能点。节目详情里「双语词级文字稿 / 文字稿 N/M 集」这类统计标签用它。
pub fn badge(p: &Palette, label: &str) -> Div {
    let custom = p.skeleton.is_some();
    div()
        .flex()
        .items_center()
        .gap(px(5.))
        .h(px(28.))
        .px(if custom {
            p.recipe_padding("badge", 11.)
        } else {
            px(11.)
        })
        .rounded(if custom {
            p.recipe_radius("badge", 999.)
        } else if p.sharp {
            px(0.)
        } else {
            px(999.)
        })
        .border(if custom {
            p.recipe_border_width("badge", 1.)
        } else {
            px(1.)
        })
        .border_color(if custom {
            p.recipe_border("badge").unwrap_or(p.line)
        } else {
            p.line
        })
        .bg(if custom {
            p.recipe_surface("badge").unwrap_or(p.panel)
        } else {
            p.panel
        })
        .text_size(crate::ui::fs(11.5))
        .text_color(if custom {
            p.recipe_text("badge").unwrap_or(p.muted)
        } else {
            p.muted
        })
        .child(label_node(p, label))
}

pub fn chip(motion: &crate::motion::Motion, p: &Palette, label: &str, active: bool) -> Div {
    let custom = p.skeleton.is_some();
    let base = div()
        .flex()
        .items_center()
        .gap(px(5.))
        .h(px(28.))
        .px(if custom {
            p.recipe_padding("chip", 11.)
        } else {
            px(11.)
        })
        .rounded(if custom {
            p.recipe_radius("chip", 999.)
        } else if p.sharp {
            px(0.)
        } else {
            px(999.)
        })
        .border(if custom {
            p.recipe_border_width("chip", 1.)
        } else {
            px(1.)
        })
        .text_size(crate::ui::fs(11.5))
        .cursor_pointer()
        .child(label_node(p, label));
    if custom {
        let line = p.recipe_border("chip").unwrap_or(p.line);
        let surface = p.recipe_surface("chip").unwrap_or(p.panel);
        let ink = p
            .recipe_text("chip")
            .unwrap_or(if active { p.accent_ink } else { p.muted });
        if active {
            return base
                .border_color(if p.recipe_border("chip").is_some() {
                    line
                } else {
                    p.accent.opacity(0.5)
                })
                .bg(if p.recipe_surface("chip").is_some() {
                    surface
                } else {
                    p.accent.opacity(0.12)
                })
                .text_color(ink);
        }
        return motion.hover_fade(format!("chip-{label}"), line, p.accent, ink, p.ink)(
            base.border_color(line).bg(surface).text_color(ink),
        );
    }
    if active {
        // `.chip.active`：默认 accent 实心；news 是 ink 实心；console 是透明底 + accent 描边
        match p.kind {
            crate::theme::Kind::News => base.border_color(p.ink).bg(p.ink).text_color(p.panel),
            crate::theme::Kind::Console => base
                .border_color(p.accent_ink)
                .bg(p.accent.opacity(0.1))
                .text_color(p.bright),
            // 真壳 `.chip.active`：accent-ink 字色 + accent 50% 描边 + accent 12% 底。
            _ => base
                .border_color(p.accent.opacity(0.5))
                .bg(p.accent.opacity(0.12))
                .text_color(p.accent_ink),
        }
    } else {
        motion.hover_fade(format!("chip-{label}"), p.line, p.accent, p.muted, p.ink)(
            base.border_color(p.line).bg(p.panel).text_color(p.muted),
        )
    }
}

/// 原型 `#pv-cover` 的芯片：`.pv-sec .chip{height:40px;padding:0 14px;border-radius:14px;
/// background:color-mix(in oklab, var(--t1) 6%, transparent);font-size:13px;font-weight:500;gap:7px}`。
/// 播放器覆盖层的八枚芯片按它做，别跟页面上的小 chip 混用。
/// `#pv-cover` 底部那条里的小芯片（真壳底部播放器：−15″ / +30″ / 摘录 这类 26 高的描边钮）。
/// 播放器覆盖层右下那排速控芯片（真壳 `.dockquickbtn`）。
/// 原型/苹果/Spotify 是 999 胶囊（32 高、透明边框、hover 才描边），
/// 报纸/影集/播控台是直角（28/28/26 高、常驻 line2 边框、mono 大写 + 字距）。
/// `on` 对应真壳 `.dockquickbtn.on`：accent 字色 + 52% accent 描边 + 7% accent 底。
pub fn mini_chip_on(
    motion: &crate::motion::Motion,
    p: &Palette,
    id: &'static str,
    label: &str,
    on: bool,
) -> gpui::Stateful<Div> {
    let pill = !p.sharp
        && matches!(
            p.kind,
            crate::theme::Kind::Prototype | crate::theme::Kind::Apple | crate::theme::Kind::Spotify
        );
    let h = match p.kind {
        crate::theme::Kind::Console | crate::theme::Kind::News | crate::theme::Kind::Plate => 26.,
        _ => 32.,
    };
    let r = if pill { px(999.) } else { px(0.) };
    let mut c = div()
        .relative()
        .flex()
        .items_center()
        .justify_center()
        .h(px(h))
        .px(px(8.))
        .rounded(r)
        .border_1()
        .border_color(if on {
            p.accent.opacity(0.52)
        } else if pill {
            crate::theme::tokens::clear()
        } else {
            p.line2
        })
        .text_size(crate::ui::fs(11.))
        .font_family(crate::pages::MONO)
        .text_color(if on { p.accent } else { p.muted })
        .cursor_pointer()
        .child(motion.hover_wash(id, gpui::Hsla::from(p.wash()), r))
        .child(label.to_string());
    if on {
        c = c.bg(p.accent.opacity(0.07));
    }
    motion.hover_fade(
        id,
        if on {
            p.accent.opacity(0.52)
        } else if pill {
            crate::theme::tokens::clear()
        } else {
            p.line2
        },
        p.line,
        if on { p.accent } else { p.muted },
        p.ink,
    )(c)
    .id(id)
}

/// 真壳 `.skipbtn`（−15″ / +30″）：36×36、直角、边框透明（console 主题连底都没有），
/// mono 11、dim 字色，hover 才上 accent。
pub fn skip_btn(
    motion: &crate::motion::Motion,
    p: &Palette,
    id: &'static str,
    label: &str,
) -> gpui::Stateful<Div> {
    let base = div()
        .size(px(36.))
        .flex()
        .items_center()
        .justify_center()
        .rounded(
            if p.kind == crate::theme::Kind::Console
                || p.kind == crate::theme::Kind::News
                || p.kind == crate::theme::Kind::Plate
            {
                px(0.)
            } else {
                px(999.)
            },
        )
        .border_1()
        .border_color(crate::theme::tokens::clear())
        .text_size(crate::ui::fs(11.))
        .font_family(crate::pages::MONO)
        .text_color(p.muted)
        .cursor_pointer()
        .child(label.to_string());
    motion.hover_fade(
        id,
        crate::theme::tokens::clear(),
        p.accent.opacity(0.5),
        p.muted,
        p.accent,
    )(base)
    .id(id)
}

pub fn mini_chip(
    motion: &crate::motion::Motion,
    p: &Palette,
    id: &'static str,
    label: &str,
) -> gpui::Stateful<Div> {
    mini_chip_on(motion, p, id, label, false)
}

pub fn mini_chip_icon(
    motion: &crate::motion::Motion,
    p: &Palette,
    id: &'static str,
    icon: &str,
    label: &str,
) -> gpui::Stateful<Div> {
    let base = div()
        .flex()
        .items_center()
        .justify_center()
        .gap(px(6.))
        .h(px(34.))
        .px(px(14.))
        .rounded(if p.sharp { px(0.) } else { px(4.) })
        .border_1()
        .border_color(p.line)
        .text_size(crate::ui::fs(11.))
        .text_color(p.muted)
        .cursor_pointer()
        .child(icons::icon(
            icon,
            13.,
            motion.hover_color(id, p.muted, p.ink).into(),
        ))
        .child(label.to_string());
    motion.hover_fade(id, p.line, p.ink, p.muted, p.ink)(base).id(id)
}

/// 真壳 `.btn.ghost`：36 高 / 8 圆角 / 14 左右内边距 / panel 底 + line 描边，
/// 12.5 bold + muted 字色；hover 字色 ink、描边 accent 45%。
/// `key` 必须唯一（列表里每行传独立 key，避免一行 hover 全行一起亮）。
pub fn btn_ghost(
    motion: &crate::motion::Motion,
    p: &Palette,
    key: impl Into<String>,
    label: &str,
) -> Div {
    let key = key.into();
    let mx = p.pack == crate::theme::Pack::MinimalMaxi;
    let hover_line = if mx {
        gpui::Hsla::from(p.accent)
    } else {
        gpui::Hsla::from(p.accent).opacity(0.45)
    };
    let base = div()
        .flex()
        .flex_none()
        .items_center()
        .justify_center()
        .gap(px(8.))
        .h(px(36.))
        .px(px(14.))
        .rounded(if p.pack == crate::theme::Pack::MinimalMaxi {
            px(999.)
        } else {
            p.r(8.)
        })
        .border_1()
        .border_color(if mx { p.ink } else { p.line })
        .bg(if mx {
            crate::theme::tokens::clear()
        } else {
            p.panel
        })
        .text_size(crate::ui::fs(if mx { 11.5 } else { 12.5 }))
        .font_weight(FontWeight::BOLD)
        .text_color(if mx { p.ink } else { p.muted })
        .cursor_pointer()
        .child(label_node(p, label));
    if mx {
        motion.hover_fade(key, p.ink, hover_line, p.ink, p.accent)(base)
    } else {
        motion.hover_fade(key, p.line, hover_line, p.muted, p.ink)(base)
    }
}
