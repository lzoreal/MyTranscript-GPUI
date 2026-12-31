//! 字段键盘编辑：退格/删除、方向键与 Home/End、Ctrl+A/C/X/V。
//!
//! gpui 只把可打印字符与 IME 文本送进 `EntityInputHandler`；退格、方向键、组合键
//! 不会自动到达输入框。这里按当前字段的选区直接改文本，改完照常走 `after_field_edit`。

use super::*;
use gpui::KeyDownEvent;

/// 每个字符的起始 UTF-16 下标，末尾追加总长。
fn starts(s: &str) -> Vec<usize> {
    let mut v = Vec::with_capacity(s.len() + 1);
    let mut acc = 0;
    for c in s.chars() {
        v.push(acc);
        acc += c.len_utf16();
    }
    v.push(acc);
    v
}

fn slice16(s: &str, a: usize, b: usize) -> String {
    let (a, b) = (byte_at(s, a), byte_at(s, b));
    s[a..b.max(a)].to_string()
}

fn prev_b(s: &str, pos: usize) -> usize {
    starts(s).into_iter().rev().find(|&p| p < pos).unwrap_or(0)
}

fn next_b(s: &str, pos: usize) -> usize {
    let total = utf16_len(s);
    starts(s).into_iter().find(|&p| p > pos).unwrap_or(total)
}

/// Ctrl+←：先跳过空白，再跳到上一个词头。
fn word_left(s: &str, pos: usize) -> usize {
    let st = starts(s);
    let chars: Vec<char> = s.chars().collect();
    let mut i = st.iter().rposition(|&p| p <= pos).unwrap_or(0);
    while i > 0 && chars[i - 1].is_whitespace() {
        i -= 1;
    }
    while i > 0 && !chars[i - 1].is_whitespace() {
        i -= 1;
    }
    st[i]
}

/// Ctrl+→：跳到当前词尾，再跳过空白到下一个词头。
fn word_right(s: &str, pos: usize) -> usize {
    let st = starts(s);
    let chars: Vec<char> = s.chars().collect();
    let mut i = st.iter().position(|&p| p >= pos).unwrap_or(chars.len());
    while i < chars.len() && !chars[i].is_whitespace() {
        i += 1;
    }
    while i < chars.len() && chars[i].is_whitespace() {
        i += 1;
    }
    st[i]
}

impl AppState {
    /// 把字段的 `[a, b)` 换成 `insert`，光标落到插入内容之后。
    #[allow(clippy::too_many_arguments)]
    fn field_replace(
        &mut self,
        f: Field,
        cur: &str,
        a: usize,
        b: usize,
        insert: &str,
        window: &Window,
        cx: &mut Context<Self>,
    ) {
        let (next, caret) = apply_edit(cur, Some((a.min(b), a.max(b))), insert);
        *self.field_mut(f) = next;
        *self.ui.field_sel_mut() = (caret, caret);
        *self.ui.field_anchor_mut() = caret;
        *self.ui.field_marked_mut() = None;
        self.after_field_edit(f);
        if f == Field::AskQ {
            self.ask_schedule(cx);
        }
        self.sync_field_scroll(window);
    }

    /// 聚焦字段的编辑键。返回 true 表示这次按键已经被输入框吃掉。
    pub fn field_key_edit(
        &mut self,
        ev: &KeyDownEvent,
        window: &Window,
        cx: &mut Context<Self>,
    ) -> bool {
        let Some(f) = self.ui.field_focus() else {
            return false;
        };
        // 输入法组合期间的方向键/退格/回车归输入法
        if self.ui.field_marked().is_some() {
            return false;
        }
        let mods = &ev.keystroke.modifiers;
        let ctrl = mods.control || mods.platform;
        let shift = mods.shift;
        let key = ev.keystroke.key.to_lowercase();
        let cur = self.field_value(f).clone();
        let total = utf16_len(&cur);
        let (s0, s1) = self.ui.field_sel();
        let (lo, hi) = (s0.min(s1).min(total), s0.max(s1).min(total));
        let has_sel = lo != hi;
        let mut sel: Option<(usize, usize)> = None;
        match key.as_str() {
            "backspace" if !ctrl => {
                if has_sel {
                    self.field_replace(f, &cur, lo, hi, "", window, cx);
                } else if lo > 0 {
                    let p = prev_b(&cur, lo);
                    self.field_replace(f, &cur, p, lo, "", window, cx);
                }
                return true;
            }
            "delete" if !ctrl => {
                if has_sel {
                    self.field_replace(f, &cur, lo, hi, "", window, cx);
                } else if hi < total {
                    let n = next_b(&cur, hi);
                    self.field_replace(f, &cur, hi, n, "", window, cx);
                }
                return true;
            }
            "left" | "right" if shift => {
                // Shift 扩选/缩选：活动端在 hi
                let next = if key == "left" {
                    if ctrl {
                        word_left(&cur, lo)
                    } else {
                        prev_b(&cur, lo)
                    }
                } else if ctrl {
                    word_right(&cur, hi)
                } else {
                    next_b(&cur, hi)
                };
                let (a, b) = if key == "left" {
                    (next.min(hi), next.max(hi))
                } else {
                    (lo.min(next), lo.max(next))
                };
                sel = Some((a, b));
                true
            }
            "left" => {
                let to = if has_sel {
                    lo
                } else if ctrl {
                    word_left(&cur, lo)
                } else {
                    prev_b(&cur, lo)
                };
                sel = Some((to, to));
                true
            }
            "right" => {
                let to = if has_sel {
                    hi
                } else if ctrl {
                    word_right(&cur, hi)
                } else {
                    next_b(&cur, hi)
                };
                sel = Some((to, to));
                true
            }
            "home" => {
                // 单行回到行首；多行回当前行行首（此处按整段开头处理）
                sel = Some((0, 0));
                true
            }
            "end" => {
                sel = Some((total, total));
                true
            }
            "a" if ctrl => {
                sel = Some((0, total));
                true
            }
            "c" if ctrl => {
                if has_sel && !f.secret() {
                    crate::clipboard::set_text(&slice16(&cur, lo, hi));
                }
                return true;
            }
            "x" if ctrl => {
                if has_sel && !f.secret() {
                    crate::clipboard::set_text(&slice16(&cur, lo, hi));
                    self.field_replace(f, &cur, lo, hi, "", window, cx);
                }
                return true;
            }
            "v" if ctrl => {
                if let Some(mut text) = crate::clipboard::get_text() {
                    if !f.tall() {
                        // 单行框不吞换行：换行/制表折成空格
                        text = text
                            .chars()
                            .map(|c| {
                                if c == '\n' || c == '\r' || c == '\t' {
                                    ' '
                                } else {
                                    c
                                }
                            })
                            .collect();
                    }
                    if !text.is_empty() {
                        self.field_replace(f, &cur, lo, hi, &text, window, cx);
                    }
                }
                return true;
            }
            _ => false,
        };
        if let Some((a, b)) = sel {
            let a = a.min(total);
            let b = b.min(total);
            *self.ui.field_sel_mut() = (a.min(b), a.max(b));
            *self.ui.field_anchor_mut() = a.min(b);
            self.sync_field_scroll(window);
            cx.notify();
            return true;
        }
        false
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn boundaries_round_trip() {
        assert_eq!(prev_b("abc", 2), 1);
        assert_eq!(next_b("abc", 2), 3);
        assert_eq!(prev_b("中文稿", 2), 1);
        assert_eq!(next_b("𝄞x", 0), 2);
        assert_eq!(slice16("𝄞x", 0, 2), "𝄞");
    }

    #[test]
    fn word_jumps() {
        assert_eq!(word_left("hello world", 11), 6);
        assert_eq!(word_left("hello world", 5), 0);
        assert_eq!(word_right("hello world", 0), 6);
        assert_eq!(word_right("hello world", 6), 11);
    }
}
