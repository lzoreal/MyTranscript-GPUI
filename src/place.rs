//! 浮动菜单的定位：先按「能不能放下」翻转到另一侧，再夹进窗口。
//!
//! 移植自 `gpui-component` 所依赖的 `gpui-base 0.13.0` 的 `src/positioner.rs`
//! （longbridge/gpui-component，Apache-2.0）。只取纯计算部分：它原来的实现是
//! 一个 gpui 元素，会顺带接管测量、动画和主题；这里不引它的主题体系，
//! 外观仍由 MyTranscript 自绘，因此只抄「放哪、朝向、夹边」这三件事。
//!
//! 规则（与上游一致）：
//! 1. 首选侧放得下就用首选侧；
//! 2. 放不下就看对侧放不放得下；
//! 3. 两侧都放不下，取空间更大的那一侧；
//! 4. 最后无条件夹进视口，四边各留 `margin`。

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Side {
    Top,
    Bottom,
    Left,
    Right,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum AlignX {
    /// 与锚点左缘对齐（下拉菜单的默认）
    Start,
    Center,
    #[default]
    End,
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Rect {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
}

impl Rect {
    pub fn new(x: f32, y: f32, w: f32, h: f32) -> Self {
        Self { x, y, w, h }
    }

    pub fn right(&self) -> f32 {
        self.x + self.w
    }

    pub fn bottom(&self) -> f32 {
        self.y + self.h
    }
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Placement {
    pub x: f32,
    pub y: f32,
    pub w: f32,
    pub h: f32,
    pub side: Side,
}

/// 决定弹层落在锚点的哪一侧。
pub fn resolve_side(
    anchor: Rect,
    size: (f32, f32),
    viewport: (f32, f32),
    preferred: Option<Side>,
    margin: f32,
) -> Side {
    let right_limit = (viewport.0 - margin).max(margin);
    let bottom_limit = (viewport.1 - margin).max(margin);

    let available_left = (anchor.x - margin).max(0.);
    let available_right = (right_limit - anchor.right()).max(0.);
    let available_above = (anchor.y - margin).max(0.);
    let available_below = (bottom_limit - anchor.bottom()).max(0.);

    match preferred {
        Some(Side::Right) if size.0 <= available_right => Side::Right,
        Some(Side::Right) if size.0 <= available_left => Side::Left,
        Some(Side::Right) if available_right >= available_left => Side::Right,
        Some(Side::Right) => Side::Left,

        Some(Side::Left) if size.0 <= available_left => Side::Left,
        Some(Side::Left) if size.0 <= available_right => Side::Right,
        Some(Side::Left) if available_left >= available_right => Side::Left,
        Some(Side::Left) => Side::Right,

        Some(Side::Bottom) if size.1 <= available_below => Side::Bottom,
        Some(Side::Bottom) if size.1 <= available_above => Side::Top,
        Some(Side::Bottom) if available_below >= available_above => Side::Bottom,
        Some(Side::Bottom) => Side::Top,

        Some(Side::Top) | None if size.1 <= available_above => Side::Top,
        Some(Side::Top) | None if size.1 <= available_below => Side::Bottom,
        Some(Side::Top) | None if available_below >= available_above => Side::Bottom,
        Some(Side::Top) | None => Side::Top,
    }
}

fn clamp(x: f32, y: f32, size: (f32, f32), viewport: (f32, f32), margin: f32) -> (f32, f32) {
    let right_limit = (viewport.0 - margin).max(margin);
    let bottom_limit = (viewport.1 - margin).max(margin);

    let mut x = x;
    let mut y = y;
    if x + size.0 > right_limit {
        x -= (x + size.0) - right_limit;
    }
    if x < margin {
        x = margin;
    }
    if y + size.1 > bottom_limit {
        y -= (y + size.1) - bottom_limit;
    }
    if y < margin {
        y = margin;
    }
    (x, y)
}

/// 把弹层放到锚点旁边：优先 `prefer` 一侧，放不下就翻到对侧，最后夹进视口。
pub fn place(
    anchor: Rect,
    size: (f32, f32),
    viewport: (f32, f32),
    prefer: Side,
    align: AlignX,
    margin: f32,
    offset: f32,
) -> Placement {
    let side = resolve_side(anchor, size, viewport, Some(prefer), margin);
    let aligned_x = match align {
        AlignX::Start => anchor.x,
        AlignX::Center => anchor.x + anchor.w / 2. - size.0 / 2.,
        AlignX::End => anchor.right() - size.0,
    };
    let aligned_y = match align {
        AlignX::Start => anchor.y,
        AlignX::Center => anchor.y + anchor.h / 2. - size.1 / 2.,
        AlignX::End => anchor.bottom() - size.1,
    };

    let (x, y) = match side {
        Side::Top => (aligned_x, anchor.y - size.1 - offset),
        Side::Bottom => (aligned_x, anchor.bottom() + offset),
        Side::Left => (anchor.x - size.0 - offset, aligned_y),
        Side::Right => (anchor.right() + offset, aligned_y),
    };
    let (x, y) = clamp(x, y, size, viewport, margin);
    Placement {
        x,
        y,
        w: size.0,
        h: size.1,
        side,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn viewport() -> (f32, f32) {
        (1120., 700.)
    }

    fn anchor_bottom_center() -> Rect {
        Rect::new(500., 600., 120., 32.)
    }

    #[test]
    fn flips_above_when_the_menu_does_not_fit_below() {
        let anchor = anchor_bottom_center();
        let size = (140., 200.);
        let p = place(
            anchor,
            size,
            viewport(),
            Side::Bottom,
            AlignX::Start,
            8.,
            4.,
        );
        assert_eq!(p.side, Side::Top);
        assert!(p.y + p.h <= anchor.y, "菜单应整体落在锚点上方");
        assert!(p.y >= 8.);
    }

    #[test]
    fn stays_below_when_there_is_room() {
        let anchor = Rect::new(500., 100., 120., 32.);
        let p = place(
            anchor,
            (140., 200.),
            viewport(),
            Side::Bottom,
            AlignX::Start,
            8.,
            4.,
        );
        assert_eq!(p.side, Side::Bottom);
        assert_eq!(p.y, 136.);
    }

    #[test]
    fn clamps_into_the_right_edge_keeping_the_margin() {
        let anchor = Rect::new(1060., 40., 120., 32.);
        let p = place(
            anchor,
            (200., 120.),
            viewport(),
            Side::Bottom,
            AlignX::Start,
            8.,
            4.,
        );
        assert!(p.x + p.w <= 1120. - 8. + 0.01, "x+w 不能越过右边距");
        assert!(p.x >= 8.);
    }

    #[test]
    fn clamps_bottom_edge_when_both_sides_are_tight() {
        let anchor = Rect::new(500., 300., 60., 32.);
        // 弹层比上下任何一侧都高：仍要被夹进视口，不许伸出去
        let p = place(
            anchor,
            (140., 600.),
            viewport(),
            Side::Bottom,
            AlignX::Start,
            8.,
            4.,
        );
        assert!(p.y >= 8.);
        assert!(p.y + p.h <= 700. - 8. + 0.01);
    }

    #[test]
    fn a_menu_wider_than_the_viewport_keeps_the_left_margin() {
        let anchor = Rect::new(600., 40., 10., 32.);
        let p = place(
            anchor,
            (1400., 120.),
            viewport(),
            Side::Bottom,
            AlignX::Start,
            8.,
            4.,
        );
        assert_eq!(p.x, 8.);
    }
}
