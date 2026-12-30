//! 文本工具：占位提示、编辑区间套用、HTML 段落切分。

use super::*;

pub fn hint(p: &Palette, text: impl Into<String>) -> Div {
    div()
        .text_size(crate::ui::fs(11.))
        .text_align(TextAlign::Right)
        .text_color(p.dim)
        .child(text.into())
}

/// 把一次平台编辑落到字符串上：`range` 是 UTF-16 区间，`insert` 是替换文本。
/// 返回新字符串与新光标（UTF-16）。越界一律收敛，永远落在字符边界上。
pub fn apply_edit(cur: &str, range: Option<(usize, usize)>, insert: &str) -> (String, usize) {
    let total = utf16_len(cur);
    let (a, b) = match range {
        Some((a, b)) => (a.min(total), b.min(total).max(a.min(total))),
        None => (total, total),
    };
    let ba = byte_at(cur, a);
    let bb = byte_at(cur, b);
    let mut next = String::with_capacity(cur.len() + insert.len());
    next.push_str(&cur[..ba]);
    next.push_str(insert);
    next.push_str(&cur[bb..]);
    (next, a + utf16_len(insert))
}

impl AppState {
    /// 区域覆盖：`{"home.title": "自己的一句话"}` 这种扁平键值，空值/坏 JSON 直接回默认。
    pub fn region_text(&self, key: &str, default: &str) -> String {
        if self.prefs.region_json().trim().is_empty() {
            return default.to_string();
        }
        serde_json::from_str::<serde_json::Value>(self.prefs.region_json())
            .ok()
            .and_then(|v| v.get(key).and_then(|x| x.as_str()).map(|s| s.to_string()))
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| default.to_string())
    }

    /// 自定义 HTML 区块：去标签成段落，空内容返回 None（首页就不留空壳）。
    pub fn html_block(&self, p: &Palette) -> Option<Div> {
        let blocks = html_paragraphs(self.prefs.html_override());
        if blocks.is_empty() {
            return None;
        }
        let mut body = div().flex().flex_col().gap(px(8.)).mt(px(18.));
        for line in blocks {
            body = body.child(
                div()
                    .text_size(crate::ui::fs(13.))
                    .line_height(crate::ui::fs(21.))
                    .text_color(p.muted)
                    .child(line),
            );
        }
        Some(
            div()
                .mt(px(26.))
                .pt(px(16.))
                .border_t_1()
                .border_color(p.line)
                .flex()
                .flex_col()
                .child(
                    div()
                        .text_size(crate::ui::fs(11.))
                        .text_color(p.dim)
                        .child(crate::ui::tracked("CUSTOM BLOCK · 自定义区块")),
                )
                .child(body),
        )
    }
}

/// 极简 HTML → 文本：块级标签断段，其余标签剥掉，实体反转义最常见的几个。
fn html_paragraphs(html: &str) -> Vec<String> {
    let mut text = String::new();
    let mut in_tag = false;
    let mut chars = html.chars().peekable();
    while let Some(c) = chars.next() {
        match c {
            '<' => {
                let mut tag = String::new();
                while let Some(&n) = chars.peek() {
                    chars.next();
                    if n == '>' {
                        break;
                    }
                    tag.push(n);
                }
                let name = tag
                    .trim_start_matches('/')
                    .split_whitespace()
                    .next()
                    .unwrap_or("")
                    .to_lowercase();
                if matches!(
                    name.as_str(),
                    "p" | "div" | "br" | "h1" | "h2" | "h3" | "h4" | "li" | "ul" | "ol" | "section"
                ) {
                    text.push('\n');
                }
            }
            '>' => in_tag = false,
            _ => {
                if !in_tag {
                    text.push(c);
                }
            }
        }
    }
    text.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .lines()
        .map(|l| l.trim().to_string())
        .filter(|l| !l.is_empty())
        .take(12)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn secret_mask_is_equal_length_and_never_contains_plaintext() {
        let key = "sk-abc123-SECRET";
        let m = mask_secret(key);
        assert_eq!(m.chars().count(), key.chars().count());
        assert!(!m.contains("SECRET"));
        assert_eq!(mask_secret(""), "");
        assert!(Field::AiKey.secret());
        assert!(Field::TrKey.secret());
        assert!(!Field::AiBase.secret());
    }

    #[test]
    fn utf16_offsets_land_on_char_boundaries() {
        assert_eq!(utf16_len("abc"), 3);
        assert_eq!(utf16_len("中文"), 2);
        assert_eq!(utf16_len("𝄞"), 2);
        assert_eq!(byte_at("abc", 0), 0);
        assert_eq!(byte_at("abc", 3), 3);
        assert_eq!(byte_at("abc", 9), 3);
        assert_eq!(byte_at("中文", 1), 3);
        assert_eq!(byte_at("𝄞x", 1), 0, "落在代理对中间要退回字符起点");
        assert_eq!(byte_at("𝄞x", 2), 4);
    }

    #[test]
    fn edits_insert_replace_and_delete_at_caret() {
        // 光标在末尾追加
        assert_eq!(apply_edit("abc", None, "d"), ("abcd".into(), 4));
        // 中间插入
        assert_eq!(apply_edit("abc", Some((1, 1)), "XY"), ("aXYbc".into(), 3));
        // 选中替换
        assert_eq!(apply_edit("abc", Some((1, 2)), "Z"), ("aZc".into(), 2));
        // 退格：平台发来 (n-1..n) + 空串
        assert_eq!(apply_edit("abc", Some((2, 3)), ""), ("ab".into(), 2));
        // 中文按 UTF-16 删一个字
        assert_eq!(apply_edit("中文稿", Some((1, 2)), ""), ("中稿".into(), 1));
        // 代理对整字删除，不会切出半个字符
        assert_eq!(apply_edit("𝄞x", Some((0, 2)), ""), ("x".into(), 0));
        // 区间反了/越界也要收敛
        assert_eq!(apply_edit("abc", Some((9, 2)), "!"), ("abc!".into(), 4));
    }

    #[test]
    fn html_blocks_strip_tags_and_split_paragraphs() {
        let v = html_paragraphs("<h3>标题</h3><p>第一段 &amp; 第二句</p><div>尾段</div>");
        assert_eq!(v, vec!["标题", "第一段 & 第二句", "尾段"]);
        assert!(html_paragraphs("   ").is_empty());
    }
}
