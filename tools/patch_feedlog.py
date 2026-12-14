from pathlib import Path

p = Path(__file__).resolve().parents[1] / "src/services/feed.rs"
s = p.read_text(encoding="utf-8")
s = s.replace(
    'let rows = feed::fetch_top("cn", genre);',
    'let rows = feed::fetch_top("cn", genre);\n'
    '            crate::log_debug!("feed", "榜单 cn/{genre} -> {} 条", rows.len());',
)
s = s.replace(
    "let rows = feed::fetch_radio();",
    "let rows = feed::fetch_radio();\n"
    '            crate::log_debug!("feed", "电台 -> {} 条", rows.len());',
)
s = s.replace(
    "if let Ok(mut g) = me.search.lock() {",
    'crate::log_debug!("feed", "搜索「{term}」-> {} 条", rows.len());\n'
    "            if let Ok(mut g) = me.search.lock() {",
)
p.write_text(s, encoding="utf-8")
print("feed log ok")
