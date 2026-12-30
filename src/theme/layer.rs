//! 主题位图图层：背景图（fit / tile / blur）与卡片 9-Slice 材质。
//!
//! GPUI 的 `img` 只支持整体 fit，不提供平铺/裁剪；这里用 `canvas` 调 `window.paint_image`
//! 直接按目标矩形绘制源图切片，图像解码结果按（路径、大小、模糊）缓存。

use std::collections::HashMap;
use std::sync::{Arc, Mutex, OnceLock};

use gpui::{
    AnyElement, Bounds, Corners, Div, IntoElement as _, ObjectFit, ParentElement as _, Pixels,
    RenderImage, Styled as _, StyledImage as _, canvas, div, img, point, px, size,
};
use mt_core::theme::BackgroundFit;

fn cache() -> &'static Mutex<HashMap<String, Arc<RenderImage>>> {
    static CACHE: OnceLock<Mutex<HashMap<String, Arc<RenderImage>>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

/// 读取并缓存位图；`blur` 为高斯模糊半径（与 Android `blur(dp)` 同口径），0 表示原图。
pub(crate) fn load_image(path: &str, blur: f32) -> Option<Arc<RenderImage>> {
    let meta = std::fs::metadata(path).ok()?;
    let blur = blur.clamp(0.0, 40.0);
    let key = format!("{}|{}|{:.2}", path, meta.len(), blur);
    if let Some(hit) = cache().lock().ok()?.get(&key).cloned() {
        return Some(hit);
    }
    let mut rgba = image::open(path).ok()?.to_rgba8();
    if blur > 0.05 {
        rgba = image::imageops::blur(&rgba, blur);
    }
    let (w, h) = rgba.dimensions();
    if w == 0 || h == 0 {
        return None;
    }
    let mut raw = rgba.into_raw();
    // GPUI RenderImage 使用 BGRA 字节序。
    for px in raw.as_chunks_mut::<4>().0 {
        px.swap(0, 2);
    }
    let buffer = image::RgbaImage::from_raw(w, h, raw)?;
    let frame = image::Frame::new(buffer);
    let render = Arc::new(RenderImage::new(vec![frame]));
    if let Ok(mut map) = cache().lock() {
        map.insert(key, render.clone());
    }
    Some(render)
}

/// 将整张图按 1:1 像素在 `bounds` 内平铺。
fn paint_tiled(
    window: &mut gpui::Window,
    bounds: Bounds<Pixels>,
    image: &Arc<RenderImage>,
) -> gpui::Result<()> {
    let natural = image.size(0);
    let tw = px(natural.width.0 as f32);
    let th = px(natural.height.0 as f32);
    if tw <= px(0.) || th <= px(0.) {
        return Ok(());
    }
    let mut y = bounds.top();
    while y < bounds.bottom() {
        let mut x = bounds.left();
        while x < bounds.right() {
            let tile = Bounds {
                origin: point(x, y),
                size: size(tw, th),
            };
            window.paint_image(
                bounds,
                tile,
                Corners::default(),
                image.clone(),
                0,
                false,
            )?;
            x += tw;
        }
        y += th;
    }
    Ok(())
}

/// 背景图层：`fit=cover/contain/stretch` 走 `img`，`tile` 与模糊走自绘/预模糊位图。
pub(crate) fn backdrop_layer(
    path: &str,
    fit: BackgroundFit,
    blur: f32,
    opacity: f32,
    dim: f32,
) -> Div {
    let opacity = opacity.clamp(0.0, 1.0);
    let blur = blur.clamp(0.0, 40.0);
    let content: AnyElement = if fit == BackgroundFit::Tile || blur > 0.05 {
        let Some(render) = load_image(path, blur) else {
            return div();
        };
        if fit == BackgroundFit::Tile {
            canvas(
                move |_bounds, _window, _cx| {},
                move |bounds, _, window, _cx| {
                    let _ = paint_tiled(window, bounds, &render);
                },
            )
            .absolute()
            .top_0()
            .left_0()
            .size_full()
            .into_any_element()
        } else {
            let fit = match fit {
                BackgroundFit::Contain => ObjectFit::Contain,
                BackgroundFit::Stretch => ObjectFit::Fill,
                _ => ObjectFit::Cover,
            };
            img(render)
                .size_full()
                .object_fit(fit)
                .into_any_element()
        }
    } else {
        let fit = match fit {
            BackgroundFit::Contain => ObjectFit::Contain,
            BackgroundFit::Stretch => ObjectFit::Fill,
            _ => ObjectFit::Cover,
        };
        img(path).size_full().object_fit(fit).into_any_element()
    };

    // 统一用外层 div 承载透明度，避免 canvas 自绘不响应 opacity 样式。
    let layer = div()
        .absolute()
        .top_0()
        .left_0()
        .size_full()
        .opacity(opacity)
        .child(div().size_full().child(content));
    let mut root = div()
        .absolute()
        .top_0()
        .left_0()
        .size_full()
        .overflow_hidden()
        .child(layer);
    if dim > 0.0 {
        root = root.child(
            div()
                .absolute()
                .top_0()
                .left_0()
                .size_full()
                .bg(gpui::Rgba {
                    r: 0.0,
                    g: 0.0,
                    b: 0.0,
                    a: dim.clamp(0.0, 1.0),
                }),
        );
    }
    root
}

#[derive(Clone, Copy, Debug, PartialEq)]
struct SlicePlan {
    src_w: f32,
    src_h: f32,
    dst_w: f32,
    dst_h: f32,
    src_slice: f32,
    dst_slice: f32,
}

/// 与 Android `nineSlicePlan` 同口径：`slice` 为源图像素，目标角固定为 `slice` 逻辑像素，
/// 超出目标边一半时收缩；源图太小无法形成九宫格时返回 None（回退整图拉伸）。
fn slice_plan(src_w: f32, src_h: f32, dst_w: f32, dst_h: f32, slice: f32) -> Option<SlicePlan> {
    if src_w <= 0.0 || src_h <= 0.0 || dst_w <= 0.0 || dst_h <= 0.0 {
        return None;
    }
    let src_slice = slice.to_int_like().clamp(1.0, (src_w.min(src_h) / 2.0).floor());
    if src_slice <= 0.0 || src_w <= src_slice * 2.0 || src_h <= src_slice * 2.0 {
        return None;
    }
    let scaled = slice.max(1.0);
    let dst_slice = scaled.min((dst_w.min(dst_h) / 2.0).floor());
    if dst_slice <= 0.0 {
        return None;
    }
    Some(SlicePlan {
        src_w,
        src_h,
        dst_w,
        dst_h,
        src_slice,
        dst_slice,
    })
}

trait SliceInt {
    fn to_int_like(self) -> f32;
}

impl SliceInt for f32 {
    fn to_int_like(self) -> f32 {
        if self.is_finite() {
            self.trunc()
        } else {
            1.0
        }
    }
}

fn bounds_of(x0: f32, y0: f32, x1: f32, y1: f32) -> Bounds<Pixels> {
    Bounds {
        origin: point(px(x0), px(y0)),
        size: size(px((x1 - x0).max(0.0)), px((y1 - y0).max(0.0))),
    }
}

/// 按九宫格切片（可选 `tile` 平铺中段）把源图绘到 `dest`。
fn paint_nine_slice(
    window: &mut gpui::Window,
    dest: Bounds<Pixels>,
    image: &Arc<RenderImage>,
    slice: f32,
    tile: bool,
) -> gpui::Result<()> {
    let natural = image.size(0);
    let src_w = natural.width.0 as f32;
    let src_h = natural.height.0 as f32;
    let dw = dest.size.width.as_f32();
    let dh = dest.size.height.as_f32();
    let Some(plan) = slice_plan(src_w, src_h, dw, dh, slice) else {
        return window.paint_image(dest, dest, Corners::default(), image.clone(), 0, false);
    };
    let src_x = [0.0, plan.src_slice, src_w - plan.src_slice, src_w];
    let src_y = [0.0, plan.src_slice, src_h - plan.src_slice, src_h];
    let dst_x = [0.0, plan.dst_slice, dw - plan.dst_slice, dw];
    let dst_y = [0.0, plan.dst_slice, dh - plan.dst_slice, dh];
    let ox = dest.origin.x.as_f32();
    let oy = dest.origin.y.as_f32();

    for iy in 0..3 {
        for ix in 0..3 {
            let sx0 = src_x[ix];
            let sx1 = src_x[ix + 1];
            let sy0 = src_y[iy];
            let sy1 = src_y[iy + 1];
            let sw = sx1 - sx0;
            let sh = sy1 - sy0;
            if sw <= 0.0 || sh <= 0.0 {
                continue;
            }
            let dx0 = dst_x[ix];
            let dx1 = dst_x[ix + 1];
            let dy0 = dst_y[iy];
            let dy1 = dst_y[iy + 1];
            if tile && (ix == 1 || iy == 1) {
                let mut ty = dy0;
                while ty < dy1 - 0.001 {
                    let mut tx = dx0;
                    while tx < dx1 - 0.001 {
                        let tw = sw.min(dx1 - tx);
                        let th = sh.min(dy1 - ty);
                        let clip = bounds_of(ox + tx, oy + ty, ox + tx + tw, oy + ty + th);
                        let img_bounds = bounds_of(
                            ox + tx - sx0,
                            oy + ty - sy0,
                            ox + tx - sx0 + src_w,
                            oy + ty - sy0 + src_h,
                        );
                        window.paint_image(
                            clip,
                            img_bounds,
                            Corners::default(),
                            image.clone(),
                            0,
                            false,
                        )?;
                        tx += sw;
                    }
                    ty += sh;
                }
            } else {
                let scale_x = (dx1 - dx0) / sw;
                let scale_y = (dy1 - dy0) / sh;
                let clip = bounds_of(ox + dx0, oy + dy0, ox + dx1, oy + dy1);
                let img_bounds = bounds_of(
                    ox + dx0 - sx0 * scale_x,
                    oy + dy0 - sy0 * scale_y,
                    ox + dx0 - sx0 * scale_x + src_w * scale_x,
                    oy + dy0 - sy0 * scale_y + src_h * scale_y,
                );
                window.paint_image(
                    clip,
                    img_bounds,
                    Corners::default(),
                    image.clone(),
                    0,
                    false,
                )?;
            }
        }
    }
    Ok(())
}

/// 卡片材质层：`style.card_background` 九宫格切片/平铺铺满卡片并裁剪到圆角。
pub(crate) fn card_material_layer(
    path: &str,
    slice: f32,
    tile: bool,
    opacity: f32,
    radius: Pixels,
) -> Div {
    let Some(render) = load_image(path, 0.0) else {
        return div();
    };
    let opacity = opacity.clamp(0.0, 1.0);
    let material = canvas(
        move |_bounds, _window, _cx| {},
        move |bounds, _, window, _cx| {
            let _ = paint_nine_slice(window, bounds, &render, slice, tile);
        },
    )
    .absolute()
    .top_0()
    .left_0()
    .size_full();
    div()
        .absolute()
        .top_0()
        .left_0()
        .size_full()
        .rounded(radius)
        .overflow_hidden()
        .opacity(opacity)
        .child(material)
}

#[cfg(test)]
mod tests {
    use super::slice_plan;

    #[test]
    fn slice_plan_matches_android_rules() {
        let p = slice_plan(120.0, 90.0, 300.0, 200.0, 24.0).unwrap();
        assert_eq!(p.src_slice, 24.0);
        assert_eq!(p.dst_slice, 24.0);
        // 目标过小时角宽收缩到边一半，避免中段为负。
        let small = slice_plan(120.0, 90.0, 30.0, 20.0, 24.0).unwrap();
        assert_eq!(small.dst_slice, 10.0);
        // 源图太小，无法九宫格。
        assert!(slice_plan(40.0, 40.0, 200.0, 200.0, 24.0).is_none());
        assert!(slice_plan(0.0, 40.0, 200.0, 200.0, 24.0).is_none());
    }
}
