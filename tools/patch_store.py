from pathlib import Path

p = Path(__file__).resolve().parents[1] / "src/store.rs"
s = p.read_text(encoding="utf-8")
s = s.replace(
    '            eprintln!("state.json 解析失败（{e}），原档保留在 {}", bad.display());',
    '            crate::log_warn!("store", "state.json 解析失败（{e}），原档保留在 {}", bad.display());',
)
old = '''pub fn save(v: &Saved) {
    if let Ok(raw) = serde_json::to_string_pretty(v) {
        let tmp = path().with_extension("json.tmp");
        if fs::write(&tmp, raw).is_ok() {
            // 覆盖前留一份上一版，坏档也能回退
            let p = path();
            if p.exists() {
                let _ = fs::copy(&p, p.with_extension("json.bak"));
            }
            let _ = fs::rename(&tmp, p);
        }
    }
}'''
new = '''pub fn save(v: &Saved) -> crate::error::AppResult<()> {
    let raw = serde_json::to_string_pretty(v)?;
    let p = path();
    let tmp = p.with_extension("json.tmp");
    fs::write(&tmp, raw)?;
    // 覆盖前留一份上一版，坏档也能回退
    if p.exists() {
        fs::copy(&p, p.with_extension("json.bak"))?;
    }
    fs::rename(&tmp, p)?;
    Ok(())
}'''
assert old in s, "save 段没匹配"
p.write_text(s.replace(old, new), encoding="utf-8")
print("store ok")
