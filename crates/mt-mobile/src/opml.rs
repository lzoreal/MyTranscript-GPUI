//! OPML 订阅清单的纯读写（与 Android `OpmlCodec` 同口径）。
//!
//! Android 侧原先用 JDK/Android 自带 DOM 解析器；共享内核不引第三方 XML 库，这里用一个
//! 只认标签与属性的轻量扫描器读取 `<outline …>`（注释 / 处理指令 / DOCTYPE 一律跳过），
//! 够 OPML 这种扁平属性清单使用，同时保持与 DOM 版一致的属性解码、去重与回退规则。

use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct OpmlFeed {
    pub title: String,
    pub xml_url: String,
    #[serde(default)]
    pub html_url: String,
}

/// 解析 OPML：取出所有带 `xmlUrl` 的 `<outline>`，按出现顺序去重；
/// 标题优先 `title`、其次 `text`、再退到 `xmlUrl`；`htmlUrl` 兼容小写 `htmlurl`。
pub fn parse(xml: &str) -> Result<Vec<OpmlFeed>, String> {
    if xml.trim().is_empty() {
        return Err("OPML 文件为空".to_string());
    }
    let bytes = xml.as_bytes();
    let len = bytes.len();
    let mut feeds = Vec::new();
    let mut seen = std::collections::HashSet::new();
    let mut i = 0usize;
    while i < len {
        let Some(rel) = xml[i..].find('<') else {
            break;
        };
        let start = i + rel;
        let rest = &xml[start..];
        if rest.starts_with("<!--") {
            let end = xml[start + 4..]
                .find("-->")
                .ok_or_else(|| "XML 解析失败：注释未闭合".to_string())?;
            i = start + 4 + end + 3;
            continue;
        }
        if rest.starts_with("<![CDATA[") {
            let end = xml[start + 9..]
                .find("]]>")
                .ok_or_else(|| "XML 解析失败：CDATA 未闭合".to_string())?;
            i = start + 9 + end + 3;
            continue;
        }
        if rest.starts_with("<?") {
            let end = xml[start + 2..]
                .find("?>")
                .ok_or_else(|| "XML 解析失败：处理指令未闭合".to_string())?;
            i = start + 2 + end + 2;
            continue;
        }
        if rest.starts_with("<!") {
            let end = xml[start + 2..]
                .find('>')
                .ok_or_else(|| "XML 解析失败：声明未闭合".to_string())?;
            i = start + 2 + end + 1;
            continue;
        }
        if rest.starts_with("</") {
            let end = xml[start + 2..]
                .find('>')
                .ok_or_else(|| "XML 解析失败：结束标签未闭合".to_string())?;
            i = start + 2 + end + 1;
            continue;
        }
        // 起始标签：读标签名直到空白 / '/' / '>'
        let mut j = start + 1;
        while j < len && !bytes[j].is_ascii_whitespace() && bytes[j] != b'/' && bytes[j] != b'>' {
            j += 1;
        }
        let name = &xml[start + 1..j];
        let is_outline = name == "outline";
        let mut attrs: Vec<(String, String)> = Vec::new();
        let mut self_closing = false;
        loop {
            while j < len && bytes[j].is_ascii_whitespace() {
                j += 1;
            }
            if j >= len {
                return Err("XML 解析失败：标签未闭合".to_string());
            }
            if bytes[j] == b'>' {
                j += 1;
                break;
            }
            if bytes[j] == b'/' {
                if j + 1 < len && bytes[j + 1] == b'>' {
                    self_closing = true;
                    j += 2;
                    break;
                }
                return Err("XML 解析失败：标签未闭合".to_string());
            }
            // 属性名
            let name_start = j;
            while j < len
                && !bytes[j].is_ascii_whitespace()
                && bytes[j] != b'='
                && bytes[j] != b'>'
                && bytes[j] != b'/'
            {
                j += 1;
            }
            let attr_name = xml[name_start..j].to_string();
            while j < len && bytes[j].is_ascii_whitespace() {
                j += 1;
            }
            if j >= len || bytes[j] != b'=' || attr_name.is_empty() {
                return Err("XML 解析失败：属性缺少取值".to_string());
            }
            j += 1;
            while j < len && bytes[j].is_ascii_whitespace() {
                j += 1;
            }
            if j >= len || (bytes[j] != b'"' && bytes[j] != b'\'') {
                return Err("XML 解析失败：属性引号缺失".to_string());
            }
            let quote = bytes[j];
            j += 1;
            let val_start = j;
            while j < len && bytes[j] != quote {
                j += 1;
            }
            if j >= len {
                return Err("XML 解析失败：属性引号未闭合".to_string());
            }
            let value = decode_entities(&xml[val_start..j]);
            j += 1;
            if is_outline {
                attrs.push((attr_name, value));
            }
        }
        let _ = self_closing;
        if is_outline && let Some(feed) = outline_to_feed(&attrs, &mut seen) {
            feeds.push(feed);
        }
        i = j;
    }
    Ok(feeds)
}

fn attr<'a>(attrs: &'a [(String, String)], name: &str) -> &'a str {
    attrs
        .iter()
        .find(|(k, _)| k == name)
        .map(|(_, v)| v.as_str())
        .unwrap_or("")
}

fn pick<'a>(attrs: &'a [(String, String)], primary: &str, fallback: &str) -> &'a str {
    let first = attr(attrs, primary).trim();
    if !first.is_empty() {
        first
    } else {
        attr(attrs, fallback).trim()
    }
}

fn outline_to_feed(
    attrs: &[(String, String)],
    seen: &mut std::collections::HashSet<String>,
) -> Option<OpmlFeed> {
    let xml_url = pick(attrs, "xmlUrl", "xmlurl");
    if xml_url.is_empty() {
        return None;
    }
    if !seen.insert(xml_url.to_string()) {
        return None;
    }
    let mut title = pick(attrs, "title", "text");
    if title.is_empty() {
        title = xml_url;
    }
    let html_url = pick(attrs, "htmlUrl", "htmlurl");
    Some(OpmlFeed {
        title: title.to_string(),
        xml_url: xml_url.to_string(),
        html_url: html_url.to_string(),
    })
}

/// 生成 OPML 2.0 清单（与 Android `OpmlCodec.build` 逐字符一致，方便单测断言）。
pub fn build(title: &str, feeds: &[OpmlFeed]) -> String {
    let mut out = String::new();
    out.push_str("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
    out.push_str("<opml version=\"2.0\">\n");
    out.push_str("  <head>\n    <title>");
    out.push_str(&escape(title));
    out.push_str("</title>\n  </head>\n");
    out.push_str("  <body>\n");
    for f in feeds {
        out.push_str("    <outline type=\"rss\" text=\"");
        out.push_str(&escape(&f.title));
        out.push('"');
        out.push_str(" title=\"");
        out.push_str(&escape(&f.title));
        out.push('"');
        out.push_str(" xmlUrl=\"");
        out.push_str(&escape(&f.xml_url));
        out.push('"');
        if !f.html_url.trim().is_empty() {
            out.push_str(" htmlUrl=\"");
            out.push_str(&escape(&f.html_url));
            out.push('"');
        }
        out.push_str(" />\n");
    }
    out.push_str("  </body>\n</opml>\n");
    out
}

fn escape(value: &str) -> String {
    let mut out = String::with_capacity(value.len());
    for ch in value.chars() {
        match ch {
            '&' => out.push_str("&amp;"),
            '<' => out.push_str("&lt;"),
            '>' => out.push_str("&gt;"),
            '"' => out.push_str("&quot;"),
            '\'' => out.push_str("&apos;"),
            c => out.push(c),
        }
    }
    out
}

fn decode_entities(value: &str) -> String {
    if !value.contains('&') {
        return value.to_string();
    }
    let mut out = String::with_capacity(value.len());
    let mut rest = value;
    while let Some(pos) = rest.find('&') {
        out.push_str(&rest[..pos]);
        let tail = &rest[pos..];
        let Some(semi) = tail.find(';') else {
            out.push_str(tail);
            return out;
        };
        let entity = &tail[1..semi];
        let decoded = match entity {
            "amp" => Some('&'),
            "lt" => Some('<'),
            "gt" => Some('>'),
            "quot" => Some('"'),
            "apos" => Some('\''),
            _ => {
                if let Some(hex) = entity
                    .strip_prefix("#x")
                    .or_else(|| entity.strip_prefix("#X"))
                {
                    u32::from_str_radix(hex, 16)
                        .ok()
                        .and_then(char::from_u32)
                        .filter(|_| !hex.is_empty() && hex.len() <= 6)
                } else if let Some(dec) = entity.strip_prefix('#') {
                    dec.parse::<u32>()
                        .ok()
                        .and_then(char::from_u32)
                        .filter(|_| !dec.is_empty() && dec.len() <= 7)
                } else {
                    None
                }
            }
        };
        if let Some(ch) = decoded {
            out.push(ch);
            rest = &tail[semi + 1..];
        } else {
            out.push('&');
            rest = &tail[1..];
        }
    }
    out.push_str(rest);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_nested_outlines_and_skips_folders() {
        let xml = r#"<?xml version="1.0" encoding="UTF-8"?>
<opml version="2.0">
  <head><title>My Subscriptions</title></head>
  <body>
    <outline text="Daily">
      <outline text="The Daily" title="The Daily" type="rss"
               xmlUrl="https://feeds.simplecast.com/Sl5CSM3S" htmlUrl="https://www.nytimes.com/column/the-daily" />
      <outline text="No Feed Url" />
    </outline>
    <outline text="SmartLess" type="rss" xmlUrl="https://feeds.simplecast.com/wM3W8H6d" />
    <outline text="Duplicate" type="rss" xmlUrl="https://feeds.simplecast.com/wM3W8H6d" />
  </body>
</opml>"#;
        let feeds = parse(xml).unwrap();
        assert_eq!(feeds.len(), 2);
        assert_eq!(feeds[0].title, "The Daily");
        assert_eq!(feeds[0].xml_url, "https://feeds.simplecast.com/Sl5CSM3S");
        assert_eq!(
            feeds[0].html_url,
            "https://www.nytimes.com/column/the-daily"
        );
        assert_eq!(feeds[1].title, "SmartLess");
    }

    #[test]
    fn build_round_trips_with_escaping() {
        let feeds = vec![
            OpmlFeed {
                title: "A & B <Show>".into(),
                xml_url: "https://example.com/feed?a=1&b=2".into(),
                html_url: "https://example.com/\"home\"".into(),
            },
            OpmlFeed {
                title: "第二档节目".into(),
                xml_url: "https://example.com/feed2.xml".into(),
                html_url: String::new(),
            },
        ];
        let xml = build("我的订阅 & 备份", &feeds);
        assert!(xml.contains("xmlUrl=\"https://example.com/feed?a=1&amp;b=2\""));
        assert_eq!(parse(&xml).unwrap(), feeds);
    }

    #[test]
    fn rejects_blank_and_skips_comments() {
        assert!(parse("   ").is_err());
        let xml = "<!-- <outline xmlUrl=\"https://bad\" /> --><opml><body><outline text=\"X &amp; Y\" xmlUrl=\"https://ok'/*\" /></body></opml>";
        let feeds = parse(xml).unwrap();
        assert_eq!(feeds.len(), 1);
        assert_eq!(feeds[0].title, "X & Y");
    }
}
