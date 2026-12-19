//! 单集思维导图：把一集切成「根 → 章节/段落 → 关键句」两级树，并可导出 SVG。
//!
//! 纯逻辑：输入标题、章节表（可空）与逐句文字稿，输出 [`MindMap`]；渲染由页面层负责，
//! SVG 导出在这里以免依赖窗口。

use crate::ask::clock_label;

/// 导图节点（章节 / 段落），children 是关键句。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct MindNode {
    /// 节点起始秒
    pub t: f64,
    /// 节点结束秒（用于时间范围展示）
    pub end: f64,
    pub label: String,
    pub children: Vec<MindNode>,
}

/// 一整集导图：根标题 + 若干分支。
#[derive(Clone, Debug, Default, PartialEq)]
pub struct MindMap {
    pub title: String,
    pub branches: Vec<MindNode>,
}

/// 按字符数截断（超长加省略号）。
pub fn clip_chars(s: &str, max: usize) -> String {
    let s = s.split_whitespace().collect::<Vec<_>>().join(" ");
    if s.chars().count() <= max {
        s
    } else {
        let mut out: String = s.chars().take(max.saturating_sub(1)).collect();
        out.push('…');
        out
    }
}

/// 句子信息量分：非空白字符数（中文/英文一视同仁）。
fn weight(s: &str) -> usize {
    s.chars().filter(|c| !c.is_whitespace()).count()
}

fn key_cues(cues: &[(f64, String)], lo: f64, hi: f64, skip_t: Option<f64>) -> Vec<MindNode> {
    let mut inside: Vec<&(f64, String)> = cues
        .iter()
        .filter(|(t, s)| *t >= lo && *t < hi && !s.trim().is_empty())
        .filter(|(t, _)| skip_t.is_none_or(|s| (*t - s).abs() > 0.01))
        .collect();
    // 选信息量最大的两句，再按时间排序
    inside.sort_by(|a, b| weight(&b.1).cmp(&weight(&a.1)).then(a.0.total_cmp(&b.0)));
    inside.truncate(2);
    inside.sort_by(|a, b| a.0.total_cmp(&b.0));
    inside
        .into_iter()
        .map(|(t, s)| MindNode {
            t: *t,
            end: *t,
            label: clip_chars(s, 44),
            children: Vec::new(),
        })
        .collect()
}

/// 建树：有章节用章节，没有章节则把文字稿等分成最多 5 段。
pub fn build(title: &str, chapters: &[(f32, String)], cues: &[(f64, String)]) -> MindMap {
    let mut branches: Vec<MindNode> = Vec::new();
    let chs: Vec<(f64, String)> = chapters
        .iter()
        .filter(|(_, name)| !name.trim().is_empty())
        .map(|(t, name)| (*t as f64, name.trim().to_string()))
        .collect();
    if !chs.is_empty() {
        let total_end = cues
            .iter()
            .map(|(t, _)| *t)
            .fold(0f64, f64::max)
            .max(chs.last().map(|c| c.0).unwrap_or(0.));
        for (i, (t, name)) in chs.iter().enumerate() {
            let end = chs.get(i + 1).map(|c| c.0).unwrap_or(total_end + 1.);
            branches.push(MindNode {
                t: *t,
                end,
                label: clip_chars(name, 30),
                children: key_cues(cues, *t, end, None),
            });
        }
    } else if !cues.is_empty() {
        let n = cues.len();
        let parts = n.min(5);
        let mut i = 0usize;
        let mut left = parts;
        while i < n && left > 0 {
            let remaining = n - i;
            let take = remaining.div_ceil(left).max(1);
            let lo = cues[i].0;
            let j = (i + take).min(n);
            let hi = cues.get(j).map(|c| c.0).unwrap_or(lo + 1.);
            let head = clip_chars(&cues[i].1, 24);
            branches.push(MindNode {
                t: lo,
                end: hi,
                label: if head.is_empty() {
                    format!("第 {} 段", branches.len() + 1)
                } else {
                    head.clone()
                },
                children: key_cues(cues, lo, hi, Some(lo)),
            });
            i = j;
            left = left.saturating_sub(1);
        }
    }
    MindMap {
        title: title.trim().to_string(),
        branches,
    }
}

fn xml_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        match c {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            _ => out.push(c),
        }
    }
    out
}

/// 导出 SVG（深色底、三栏树：根 → 章节/段落 → 关键句；标注时间点）。
pub fn to_svg(map: &MindMap) -> String {
    let rows = map.branches.len().max(1);
    let row_h = 118.0;
    let height = 80.0 + rows as f64 * row_h + 20.0;
    let mut svg = String::new();
    svg.push_str(&format!(
        r##"<svg xmlns="http://www.w3.org/2000/svg" width="1120" height="{height:.0}" viewBox="0 0 1120 {height:.0}" font-family="'Microsoft YaHei',sans-serif">
<rect width="1120" height="{height:.0}" fill="#121318"/>
"##
    ));
    let root_x = 30.0;
    let root_y = height / 2.0 - 28.0;
    let branch_x = 380.0;
    let child_x = 740.0;
    for (i, b) in map.branches.iter().enumerate() {
        let cy = 70.0 + i as f64 * row_h;
        // 连线：根 → 分支
        svg.push_str(&format!(
            r##"<path d="M {:.0} {:.0} C {:.0} {:.0}, {:.0} {:.0}, {:.0} {:.0}" fill="none" stroke="#4a4d57" stroke-width="2"/>
"##,
            root_x + 280.0,
            root_y + 28.0,
            root_x + 330.0,
            root_y + 28.0,
            branch_x - 40.0,
            cy + 24.0,
            branch_x,
            cy + 24.0
        ));
        svg.push_str(&format!(
            r##"<rect x="{branch_x:.0}" y="{cy:.0}" width="330" height="50" rx="10" fill="#1d2028" stroke="#fd6a55" stroke-width="1.5"/>
<text x="{:.0}" y="{:.0}" fill="#fd6a55" font-size="12">{}</text>
<text x="{:.0}" y="{:.0}" fill="#f2f3f5" font-size="15">{}</text>
"##,
            branch_x + 14.0,
            cy + 19.0,
            xml_escape(&clock_label(b.t)),
            branch_x + 14.0,
            cy + 40.0,
            xml_escape(&clip_chars(&b.label, 24))
        ));
        for (k, ch) in b.children.iter().enumerate() {
            let y = cy + k as f64 * 54.0;
            svg.push_str(&format!(
                r##"<path d="M {:.0} {:.0} C {:.0} {:.0}, {:.0} {:.0}, {child_x:.0} {:.0}" fill="none" stroke="#3c404b" stroke-width="1.5"/>
"##,
                branch_x + 330.0,
                cy + 25.0,
                branch_x + 370.0,
                cy + 25.0,
                child_x - 34.0,
                y + 22.0,
                y + 22.0
            ));
            svg.push_str(&format!(
                r##"<rect x="{child_x:.0}" y="{y:.0}" width="340" height="44" rx="8" fill="#181a20" stroke="#2c2f38" stroke-width="1"/>
"##
            ));
            svg.push_str(&format!(
                r##"<text x="{:.0}" y="{:.0}" fill="#9aa0ad" font-size="11">{}</text>
"##,
                child_x + 12.0,
                y + 18.0,
                xml_escape(&clock_label(ch.t))
            ));
            svg.push_str(&format!(
                r##"<text x="{:.0}" y="{:.0}" fill="#d5d8df" font-size="13">{}</text>
"##,
                child_x + 12.0,
                y + 36.0,
                xml_escape(&clip_chars(&ch.label, 28))
            ));
        }
    }
    // 根节点最后画，盖在连线之上
    svg.push_str(&format!(
        r##"<rect x="{root_x:.0}" y="{root_y:.0}" width="280" height="56" rx="12" fill="#232733" stroke="#fd6a55" stroke-width="1.5"/>
<text x="{:.0}" y="{:.0}" fill="#f2f3f5" font-size="16" font-weight="600">{}</text>
"##,
        root_x + 16.0,
        root_y + 34.0,
        xml_escape(&clip_chars(&map.title, 18))
    ));
    if map.branches.is_empty() {
        svg.push_str(&format!(
            r##"<text x="{branch_x:.0}" y="82" fill="#9aa0ad" font-size="14">这一集还没有章节或文字稿</text>
"##
        ));
    }
    svg.push_str("</svg>\n");
    svg
}

/// 导出 Markdown 大纲：`# 标题` + 两级缩进列表（带时间点），方便粘进笔记/大纲工具。
pub fn to_markdown(map: &MindMap) -> String {
    let mut s = String::new();
    let title = clip_chars(&map.title, 80);
    if !title.is_empty() {
        s.push_str(&format!("# {title}\n"));
    }
    for b in &map.branches {
        s.push_str(&format!(
            "- [{}] {}\n",
            clock_label(b.t),
            clip_chars(&b.label, 80)
        ));
        for c in &b.children {
            s.push_str(&format!(
                "  - [{}] {}\n",
                clock_label(c.t),
                clip_chars(&c.label, 80)
            ));
        }
    }
    s.trim_end().to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn markdown_outline_has_levels_and_clocks() {
        let m = build(
            "A & B 标题",
            &[(65., "第一章".to_string())],
            &[(70., "内容要点".to_string())],
        );
        let md = to_markdown(&m);
        assert!(md.starts_with("# A & B 标题\n- [1:05] 第一章\n"));
        assert!(md.contains("  - [1:10] "));
        assert!(!md.ends_with('\n'));
        assert_eq!(to_markdown(&build("", &[], &[])), "");
    }

    #[test]
    fn builds_from_chapters_with_key_cues() {
        let chs = vec![(0., "开场".to_string()), (60., "Rust 与 GPUI".to_string())];
        let cues = vec![
            (5., "短句".to_string()),
            (
                10.,
                "这一句信息量最大，聊了 GPUI 的布局与绘制细节".to_string(),
            ),
            (70., "第二章开头一般".to_string()),
            (
                95.,
                "这里讲了非常多关于 MCP 协议与工具调度的实践细节".to_string(),
            ),
        ];
        let m = build("一集测试", &chs, &cues);
        assert_eq!(m.branches.len(), 2);
        assert_eq!(m.branches[0].label, "开场");
        assert_eq!(m.branches[0].children.len(), 2);
        assert!(m.branches[0].children[1].label.contains("GPUI"));
        assert_eq!(m.branches[1].t, 60.);
        assert_eq!(m.branches[1].children.len(), 2);
        // 子句按时间排序
        assert!(m.branches[1].children[0].t < m.branches[1].children[1].t);
        assert!(m.branches[1].children[1].label.contains("MCP"));
    }

    #[test]
    fn splits_into_segments_without_chapters() {
        let cues: Vec<(f64, String)> = (0..12)
            .map(|i| (i as f64 * 10., format!("第 {i} 句内容，长度差不多")))
            .collect();
        let m = build("无章节", &[], &cues);
        assert_eq!(m.branches.len(), 5);
        assert_eq!(m.branches[0].t, 0.);
        assert!(m.branches.iter().all(|b| b.end > b.t));
        // 空输入也给个空树，不 panic
        assert!(build("空", &[], &[]).branches.is_empty());
    }

    #[test]
    fn svg_is_escaped_and_has_clock_labels() {
        let mut m = build(
            "A & B <标题>",
            &[(65., "第一章 & <引号>".to_string())],
            &[(70., "内容 \"x\"".to_string())],
        );
        m.branches[0].children.push(MindNode {
            t: 70.,
            end: 70.,
            label: "内容 <x>".into(),
            children: vec![],
        });
        let svg = to_svg(&m);
        assert!(svg.starts_with("<svg"));
        assert!(svg.trim_end().ends_with("</svg>"));
        assert!(svg.contains("A &amp; B &lt;标题&gt;"));
        assert!(svg.contains("1:05"));
        assert!(svg.contains("1:10"));
        assert!(!svg.contains("<标题>"));
        let empty = to_svg(&build("空", &[], &[]));
        assert!(empty.contains("还没有章节或文字稿"));
    }
}
