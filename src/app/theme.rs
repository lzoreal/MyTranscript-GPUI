use crate::app::*;
use crate::theme::Palette;
use crate::ui::{self};
use gpui::{Div, div, px, rgba};
impl AppState {
    /// 主题轮换：先走完 6 套基础主题，再走 6 个主题包。
    pub(crate) fn cycle_theme(&mut self) {
        if self.prefs.pack != crate::theme::Pack::None {
            let i = crate::theme::Pack::PACKS
                .iter()
                .position(|p| *p == self.prefs.pack)
                .unwrap_or(0);
            if i + 1 >= crate::theme::Pack::PACKS.len() {
                self.prefs.pack = crate::theme::Pack::None;
                self.prefs.kind = crate::theme::Kind::Prototype;
            } else {
                self.prefs.pack = crate::theme::Pack::PACKS[i + 1];
            }
            return;
        }
        self.prefs.kind = self.prefs.kind.toggle();
        if self.prefs.kind == crate::theme::Kind::Prototype {
            // 基础走完一圈，接着进主题包
            self.prefs.pack = crate::theme::Pack::PACKS[0];
        }
    }

    /// 玻璃包的底：一层斜向冷光 + 两团很淡的辉光，让面板的半透明有东西可透。
    pub(crate) fn glass_backdrop(&self, p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
        let (a, b) = match p.pack {
            crate::theme::Pack::LiquidGlass => (0x8fe3ff24, 0xc9b4ff1f),
            _ => (0xff9ec72e, 0x9fd8ff33),
        };
        let glow = |color: u32, size: f32, x: f32, y: f32| {
            div()
                .absolute()
                .left(px(x))
                .top(px(y))
                .size(px(size))
                .rounded_full()
                .bg(linear_gradient(
                    150.,
                    linear_color_stop(rgba(color), 0.),
                    linear_color_stop(rgba(0x00000000), 0.92),
                ))
        };
        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .bg(linear_gradient(
                155.,
                linear_color_stop(rgba(a), 0.),
                linear_color_stop(rgba(0x00000000), 1.),
            ))
            .child(glow(a, 1400., -420., -700.))
            .child(glow(b, 1200., 1150., 380.))
    }

    /// 监控美学的显像管叠层：扫描线 + 荫罩绿调 + 刷新亮带 + 四角机位框 + OSD。
    /// 真站靠 ::before/::after + repeating-linear-gradient + filter；gpui 只能落成实图层，
    /// 扫描线是一列 1px 高的横条（每 4px 一条）。
    pub(crate) fn crt_layer(&self, p: &Palette) -> Div {
        use gpui::{linear_color_stop, linear_gradient};
        // 刷新带：一条 120px 高的亮带，位置随播放秒数推进
        let phase = (self.library.elapsed * 0.16) % 1.25;
        let band_top = (phase - 0.1) * 1000.;

        let mut scan = div()
            .absolute()
            .top_0()
            .left_0()
            .right_0()
            .flex()
            .flex_col();
        for _ in 0..300 {
            scan = scan.child(div().h(px(1.)).w_full().flex_none().bg(rgba(0x00000066)));
            scan = scan.child(div().h(px(3.)).w_full().flex_none());
        }

        let bracket = |top: bool, left: bool| {
            let b = div()
                .absolute()
                .w(px(26.))
                .h(px(26.))
                .border_color(rgba(0x9fb3a85c));
            let b = if top {
                b.top(px(10.)).border_t_1()
            } else {
                b.bottom(px(10.)).border_b_1()
            };
            if left {
                b.left(px(10.)).border_l_1()
            } else {
                b.right(px(10.)).border_r_1()
            }
        };

        div()
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .overflow_hidden()
            .child(scan)
            // 荫罩：老显像管的绿磷光底
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .size_full()
                    .bg(rgba(0x3f7f5f0a)),
            )
            // 刷新亮带
            .child(
                div()
                    .absolute()
                    .top(px(band_top))
                    .left_0()
                    .right_0()
                    .h(px(120.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0xd5ddd800), 0.),
                        linear_color_stop(rgba(0xd5ddd814), 1.),
                    )),
            )
            // 上下暗角
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .right_0()
                    .h(px(150.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x00000099), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .bottom_0()
                    .left_0()
                    .right_0()
                    .h(px(170.))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(rgba(0x000000b3), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            // 曲面：内圈一道亮边 + 一道暗边，模拟玻壳的厚度与反光
            .child(
                div()
                    .absolute()
                    .top(px(0.))
                    .left(px(0.))
                    .size_full()
                    .rounded(px(22.))
                    .border_1()
                    .border_color(rgba(0xc8d6cd0f)),
            )
            .child(
                div()
                    .absolute()
                    .top(px(3.))
                    .left(px(3.))
                    .size_full()
                    .rounded(px(20.))
                    .border_1()
                    .border_color(rgba(0x0000002e)),
            )
            // 边缘色散：左右各一条红/青边
            .child(
                div()
                    .absolute()
                    .top_0()
                    .left_0()
                    .bottom_0()
                    .w(px(60.))
                    .bg(linear_gradient(
                        0.,
                        linear_color_stop(rgba(0xff3b3014), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(
                div()
                    .absolute()
                    .top_0()
                    .right_0()
                    .bottom_0()
                    .w(px(60.))
                    .bg(linear_gradient(
                        180.,
                        linear_color_stop(rgba(0x6fe0ff12), 0.),
                        linear_color_stop(rgba(0x00000000), 1.),
                    )),
            )
            .child(bracket(true, true))
            .child(bracket(true, false))
            .child(bracket(false, true))
            .child(bracket(false, false))
            // OSD：机位与时钟
            .child(
                div()
                    .absolute()
                    .bottom(px(14.))
                    .left(px(236.))
                    .flex()
                    .items_center()
                    .gap(px(8.))
                    .text_size(px(10.))
                    .font_family("Consolas")
                    .text_color(p.muted)
                    .child(
                        div()
                            .size(px(6.))
                            .rounded_full()
                            .bg(if self.library.playing {
                                p.accent
                            } else {
                                p.dim
                            }),
                    )
                    .child(ui::tracked(if self.library.playing {
                        "REC"
                    } else {
                        "PAUSE"
                    }))
                    .child(ui::tracked("CAM 01 · 前台"))
                    .child(div().text_color(p.dim).child(format!(
                        "{} · {}",
                        clock_short(self.library.elapsed),
                        p.pack.label()
                    ))),
            )
    }
    pub fn palette(&self) -> Palette {
        let mut p = self.prefs.kind.palette().with_pack(self.prefs.pack);
        // 自定义主题 CSS 里的 `--变量: #hex` 覆盖到色板上（官方也靠 CSS 变量换肤）
        p.apply_css(&self.prefs.css_override);
        p
    }
}
