//! IME 桥：把系统输入法、剪贴板、光标移动接到当前字段。

use super::*;

impl EntityInputHandler for AppState {
    fn text_for_range(
        &mut self,
        range_utf16: std::ops::Range<usize>,
        _adjusted_range: &mut Option<std::ops::Range<usize>>,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<String> {
        let f = self.ui.field_focus()?;
        let s = if f.secret() {
            mask_secret(self.field_value(f))
        } else {
            self.field_value(f).clone()
        };
        let a = byte_at(&s, range_utf16.start);
        let b = byte_at(&s, range_utf16.end.max(range_utf16.start));
        Some(s[a..b].to_string())
    }

    fn selected_text_range(
        &mut self,
        _ignore_disabled_input: bool,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<UTF16Selection> {
        self.ui.field_focus()?;
        Some(UTF16Selection {
            range: self.ui.field_sel().0..self.ui.field_sel().1,
            reversed: false,
        })
    }

    fn marked_text_range(
        &self,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<std::ops::Range<usize>> {
        self.ui.field_focus()?;
        self.ui.field_marked().map(|(a, b)| a..b)
    }

    fn unmark_text(&mut self, _window: &mut Window, cx: &mut Context<Self>) {
        if self.ui.field_marked_mut().take().is_some() {
            cx.notify();
        }
    }

    fn replace_text_in_range(
        &mut self,
        range_utf16: Option<std::ops::Range<usize>>,
        text: &str,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(f) = self.ui.field_focus() else {
            return;
        };
        let logged_text = if f.secret() {
            "<redacted>".to_string()
        } else {
            format!("{text:?}")
        };
        crate::log_debug!(
            "form",
            "ime replace focus={:?} range={:?} text={}",
            f.key(),
            range_utf16,
            logged_text
        );
        let cur = self.field_value(f).clone();
        // 平台 `range = None` 的语义是「替换当前选区/插入到光标处」——
        // 组合输入期间优先替换 marked 区间，其次用选区（光标折叠时就是光标位置）。
        let sel = self.ui.field_sel();
        let range = match range_utf16 {
            Some(r) => Some((r.start, r.end)),
            None => Some(
                self.ui
                    .field_marked()
                    .unwrap_or((sel.0.min(sel.1), sel.0.max(sel.1))),
            ),
        };
        let (next, caret) = apply_edit(&cur, range, text);
        *self.field_mut(f) = next;
        *self.ui.field_sel_mut() = (caret, caret);
        *self.ui.field_marked_mut() = None;
        self.after_field_edit(f);
        if f == Field::AskQ {
            self.ask_schedule(cx);
        }
        self.sync_field_scroll(window);
        cx.notify();
    }

    fn replace_and_mark_text_in_range(
        &mut self,
        range_utf16: Option<std::ops::Range<usize>>,
        new_text: &str,
        new_selected_range: Option<std::ops::Range<usize>>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        let Some(f) = self.ui.field_focus() else {
            return;
        };
        let cur = self.field_value(f).clone();
        // 合成中被替换的那段：优先用 range，其次用当前 marked，最后用选区
        let start = range_utf16
            .as_ref()
            .map(|r| r.start)
            .or(self.ui.field_marked().map(|m| m.0))
            .unwrap_or(self.ui.field_sel().0.min(self.ui.field_sel().1));
        let end = range_utf16
            .as_ref()
            .map(|r| r.end)
            .or(self.ui.field_marked().map(|m| m.1))
            .unwrap_or(self.ui.field_sel().0.max(self.ui.field_sel().1));
        let (next, caret) = apply_edit(&cur, Some((start, end)), new_text);
        *self.field_mut(f) = next;
        let len = utf16_len(new_text);
        if new_text.is_empty() {
            *self.ui.field_marked_mut() = None;
            *self.ui.field_sel_mut() = (caret, caret);
        } else {
            *self.ui.field_marked_mut() = Some((start, start + len));
            let sel = match new_selected_range {
                Some(r) => (start + r.start.min(len), start + r.end.min(len)),
                None => (start + len, start + len),
            };
            let _ = caret;
            *self.ui.field_sel_mut() = sel;
        }
        self.after_field_edit(f);
        if f == Field::AskQ {
            self.ask_schedule(cx);
        }
        self.sync_field_scroll(window);
        cx.notify();
    }

    fn bounds_for_range(
        &mut self,
        range_utf16: std::ops::Range<usize>,
        _element_bounds: Bounds<Pixels>,
        window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<Bounds<Pixels>> {
        let f = self.ui.field_focus()?;
        let (x, y, w, _h) = self.ui.field_rect()?;
        let value = if f.secret() {
            mask_secret(self.field_value(f))
        } else {
            self.field_value(f).clone()
        };
        let wrap = if f.tall() {
            (w - 18.).max(24.)
        } else {
            100_000.
        };
        let g = Geom::build(window, &value, self.ui.field_family(), gpui::black(), wrap);
        let pad_y = if f.tall() { 8. } else { 7. };
        let scroll = if f.tall() { self.ui.field_scroll() } else { 0. };
        let byte = byte_at(&value, range_utf16.start);
        let p = g.pos_of(byte);
        Some(Bounds {
            origin: point(
                px(x + 9. + p.x.as_f32()),
                px(y + pad_y - scroll + p.y.as_f32()),
            ),
            size: size(px(2.), px(LH)),
        })
    }

    fn character_index_for_point(
        &mut self,
        _point: gpui::Point<Pixels>,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<usize> {
        None
    }

    fn text_length_utf16(
        &mut self,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> Option<usize> {
        self.ui
            .field_focus()
            .map(|f| utf16_len(self.field_value(f)))
    }

    fn set_selected_text_range(
        &mut self,
        range_utf16: std::ops::Range<usize>,
        window: &mut Window,
        cx: &mut Context<Self>,
    ) {
        *self.ui.field_sel_mut() = (range_utf16.start, range_utf16.end.max(range_utf16.start));
        self.sync_field_scroll(window);
        cx.notify();
    }

    fn text_input_configuration(
        &mut self,
        _window: &mut Window,
        _cx: &mut Context<Self>,
    ) -> TextInputConfiguration {
        TextInputConfiguration::default()
    }
}
