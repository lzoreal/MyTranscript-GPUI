//! `theme` —— 主题文件工具（agent 闭环）：schema / validate / resolve / explain /
//! diff / audit / export / apply / rollback / preview。
//!
//! 输出 JSON 到 stdout（`export` / `preview` 例外：`export` 无 `--out` 时输出主题 JSON），
//! 退出码 0=通过 / 1=校验或操作失败 / 2=用法错误。

use mytranscript::theme::raster;
#[path = "theme/wireframe.rs"]
mod wireframe;

use std::collections::HashMap;
use std::io::Write;
use std::path::{Path, PathBuf};

use mt_core::theme::{
    AccessibilityOptions, COLOR_FIELDS, HomeArchetype, LibraryArchetype, PlayerArchetype,
    ResolvedTheme, SettingsArchetype, Shell, ThemeArchive, ThemeArchiveEntry, ThemeLayout,
    ThemeMode, ThemeSpec, ThemeTokens, TranscriptArchetype, json_schema, read_archive_text,
    tokens_for_mode, write_archive_text,
};
use serde_json::{Map, Value, json};

const USAGE: &str = "用法：
  theme schema
  theme validate <theme.json>
  theme resolve <theme.json> [--mode light|dark]
  theme explain <theme.json> [--mode light|dark]
  theme diff <a.json> <b.json> [--mode light|dark]
  theme audit <theme.json>
  theme fix <theme.json> [--out <path>]
  theme export <theme.json> [--out <file>]
  theme presets
  theme preset <preset-id> [--out <file>]
  theme assets <theme.json|bundle-dir> [--dir <asset-root>]
  theme bundle <theme.json>... [--out <dir>] [--assets <dir>]
      [--archive <file>] [--password <pwd>] [--readonly] [--active <id>]
  theme unbundle <bundle-dir|archive> [--out <dir>] [--password <pwd>]
  theme resources <themes-dir> [--cleanup]
  theme apply <theme.json|bundle-dir> [--dir <dir>] [--mode light|dark]
  theme rollback [--dir <dir>]
  theme preview <theme.json|bundle-dir> [--out <dir>] [--mode light|dark] [--eink] [--high-contrast]";

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    std::process::exit(run(&args));
}

fn run(args: &[String]) -> i32 {
    let Some(cmd) = args.first().map(String::as_str) else {
        return usage();
    };
    let rest = &args[1..];
    match cmd {
        "schema" => emit(&json_schema()),
        "validate" => match rest.first() {
            Some(path) => validate(path),
            None => usage(),
        },
        "resolve" => match rest.first() {
            Some(path) => match parse_mode_args(&rest[1..]) {
                Ok((mode, a11y)) => resolve(path, mode, a11y),
                Err(message) => fail_usage(&message),
            },
            None => usage(),
        },
        "explain" => cmd_explain(rest),
        "diff" => cmd_diff(rest),
        "audit" => cmd_audit(rest),
        "fix" => cmd_fix(rest),
        "export" => cmd_export(rest),
        "presets" => cmd_presets(),
        "baseline" => cmd_baseline(rest),
        "preset" => cmd_preset(rest),
        "assets" => cmd_assets(rest),
        "resources" => cmd_resources(rest),
        "bundle" => cmd_bundle(rest),
        "unbundle" => cmd_unbundle(rest),
        "apply" => cmd_apply(rest),
        "rollback" => cmd_rollback(rest),
        "preview" => cmd_preview(rest),
        "help" | "-h" | "--help" => {
            say(USAGE);
            0
        }
        other => fail_usage(&format!("未知子命令：{other}")),
    }
}

#[derive(Default)]
struct Opts {
    pos: Vec<String>,
    flags: HashMap<String, String>,
}

impl Opts {
    fn flag(&self, name: &str) -> Option<&str> {
        self.flags.get(name).map(String::as_str)
    }

    fn mode(&self, default: ThemeMode) -> Result<ThemeMode, String> {
        match self.flag("mode") {
            None => Ok(default),
            Some("light") => Ok(ThemeMode::Light),
            Some("dark") => Ok(ThemeMode::Dark),
            Some(other) => Err(format!("--mode 只能是 light 或 dark，收到 {other:?}")),
        }
    }
}

fn parse_opts(args: &[String], allowed: &[&str]) -> Result<Opts, String> {
    parse_opts_bools(args, allowed, &[])
}

fn parse_opts_bools(args: &[String], allowed: &[&str], bools: &[&str]) -> Result<Opts, String> {
    let mut opts = Opts::default();
    let mut i = 0;
    while i < args.len() {
        let arg = &args[i];
        if let Some(rest) = arg.strip_prefix("--") {
            let (name, value) = match rest.split_once('=') {
                Some((n, v)) => (n.to_string(), v.to_string()),
                None => {
                    if !allowed.contains(&rest) && !bools.contains(&rest) {
                        return Err(format!("未知参数：--{rest}"));
                    }
                    if bools.contains(&rest) {
                        (rest.to_string(), "1".to_string())
                    } else {
                        i += 1;
                        let v = args
                            .get(i)
                            .cloned()
                            .ok_or_else(|| format!("--{rest} 缺少值"))?;
                        (rest.to_string(), v)
                    }
                }
            };
            if !allowed.contains(&name.as_str()) && !bools.contains(&name.as_str()) {
                return Err(format!("未知参数：--{name}"));
            }
            opts.flags.insert(name, value);
        } else {
            opts.pos.push(arg.clone());
        }
        i += 1;
    }
    Ok(opts)
}

fn parse_mode_args(rest: &[String]) -> Result<(ThemeMode, AccessibilityOptions), String> {
    let mut mode = ThemeMode::Light;
    let mut a11y = AccessibilityOptions::default();
    let mut i = 0;
    while i < rest.len() {
        let arg = &rest[i];
        if arg == "--eink" {
            a11y.eink = true;
            i += 1;
            continue;
        }
        if arg == "--high-contrast" {
            a11y.high_contrast = true;
            i += 1;
            continue;
        }
        let raw = if arg == "--mode" {
            i += 1;
            rest.get(i).map(String::as_str).unwrap_or("")
        } else if let Some(v) = arg.strip_prefix("--mode=") {
            v
        } else {
            return Err(format!("未知参数：{arg}"));
        };
        mode = match raw {
            "light" => ThemeMode::Light,
            "dark" => ThemeMode::Dark,
            _ => return Err(format!("--mode 只能是 light 或 dark，收到 {raw:?}")),
        };
        i += 1;
    }
    Ok((mode, a11y))
}

fn validate(path: &str) -> i32 {
    let spec = match load(path) {
        Ok(spec) => spec,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    let ok = !issues.iter().any(|i| i.is_error());
    let _ = emit(&json!({ "ok": ok, "id": spec.id, "name": spec.name, "issues": issues }));
    if ok { 0 } else { 1 }
}

fn resolve(path: &str, mode: ThemeMode, a11y: AccessibilityOptions) -> i32 {
    let spec = match load(path) {
        Ok(spec) => spec,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    match spec.resolve_with_accessibility(mode, a11y) {
        Ok(resolved) => {
            let _ = emit(&serde_json::to_value(resolved).unwrap_or_default());
            0
        }
        Err(err) => {
            let _ = emit(&json!({ "ok": false, "issues": err.issues }));
            1
        }
    }
}

/// 主题路径既可以是 `theme.json`，也可以是包含 `theme.json` 的目录（主题包）。
fn theme_file(path: &str) -> PathBuf {
    let p = PathBuf::from(path);
    if p.is_dir() { p.join("theme.json") } else { p }
}

fn load(path: &str) -> Result<ThemeSpec, Vec<mt_core::theme::Issue>> {
    let file = theme_file(path);
    let text = std::fs::read_to_string(&file).map_err(|e| {
        vec![mt_core::theme::Issue::error(
            "",
            format!("读取 {} 失败：{e}", file.display()),
        )]
    })?;
    ThemeSpec::parse(&text).map_err(|e| e.issues)
}

/// 找到主题资源的源文件：优先 `--assets` 指定的根目录，其次主题包目录下的 `assets/`，
/// 最后是主题文件同目录（兼容平铺资源）。
fn locate_asset(theme_path: &str, explicit_root: Option<&str>, rel: &str) -> Option<PathBuf> {
    let file = theme_file(theme_path);
    let parent = file.parent().unwrap_or_else(|| Path::new("."));
    let mut candidates: Vec<PathBuf> = Vec::new();
    if let Some(root) = explicit_root
        && !root.trim().is_empty()
    {
        candidates.push(Path::new(root).join(rel));
    }
    candidates.push(parent.join("assets").join(rel));
    candidates.push(parent.join(rel));
    candidates.into_iter().find(|p| p.is_file())
}

fn missing_assets(spec: &ThemeSpec, theme_path: &str, explicit_root: Option<&str>) -> Vec<String> {
    spec.assets
        .iter()
        .filter(|a| locate_asset(theme_path, explicit_root, &a.path).is_none())
        .map(|a| format!("{} ({})", a.id, a.path))
        .collect()
}

fn copy_asset(src: &Path, dst: &Path) -> Result<u64, String> {
    if let Some(parent) = dst.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|e| format!("创建 {} 失败：{e}", parent.display()))?;
    }
    if src == dst {
        return std::fs::metadata(dst)
            .map(|m| m.len())
            .map_err(|e| format!("读取 {} 失败：{e}", dst.display()));
    }
    std::fs::copy(src, dst)
        .map_err(|e| format!("复制 {} → {} 失败：{e}", src.display(), dst.display()))
}

/// 校验单个声明资源：`bytes` 与文件大小一致、`sha256` 与文件摘要一致（未声明则跳过）。
fn verify_declared_asset(asset: &mt_core::theme::ThemeAsset, src: &Path) -> Result<(), String> {
    if let Some(expected) = asset.bytes {
        let actual = std::fs::metadata(src)
            .map_err(|e| format!("读取资源 {} 失败：{e}", asset.id))?
            .len();
        if actual != expected {
            return Err(format!(
                "资源 {} 大小不符：期望 {expected} 字节，实际 {actual} 字节",
                asset.id
            ));
        }
    }
    if let Some(expected) = &asset.sha256 {
        let actual = sha256_file(src).ok_or_else(|| format!("读取资源 {} 摘要失败", asset.id))?;
        if !actual.eq_ignore_ascii_case(expected.trim()) {
            return Err(format!(
                "资源 {} sha256 不匹配：期望 {expected}，实际 {actual}",
                asset.id
            ));
        }
    }
    Ok(())
}

fn copy_declared_assets(
    spec: &ThemeSpec,
    theme_path: &str,
    explicit_root: Option<&str>,
    dest_root: &Path,
) -> Result<Vec<String>, String> {
    let mut missing = missing_assets(spec, theme_path, explicit_root);
    if !missing.is_empty() {
        missing.sort();
        return Err(format!("缺少资源文件：{}", missing.join(", ")));
    }
    let mut copied = Vec::new();
    for asset in &spec.assets {
        let Some(src) = locate_asset(theme_path, explicit_root, &asset.path) else {
            return Err(format!("缺少资源 {}（{}）", asset.id, asset.path));
        };
        verify_declared_asset(asset, &src)?;
        let dst = dest_root.join(&asset.path);
        copy_asset(&src, &dst)?;
        copied.push(asset.id.clone());
    }
    Ok(copied)
}

// ---------------- explain / render plan ----------------

fn token_field<'a>(tokens: &'a ThemeTokens, field: &str) -> Option<&'a str> {
    let raw = match field {
        "bg" => &tokens.bg,
        "panel" => &tokens.panel,
        "panel2" => &tokens.panel2,
        "ink" => &tokens.ink,
        "soft" => &tokens.soft,
        "muted" => &tokens.muted,
        "dim" => &tokens.dim,
        "bright" => &tokens.bright,
        "line" => &tokens.line,
        "line2" => &tokens.line2,
        "accent" => &tokens.accent,
        "accent2" => &tokens.accent2,
        "accent_ink" => &tokens.accent_ink,
        "on_accent" => &tokens.on_accent,
        "track" => &tokens.track,
        "coverbg" => &tokens.coverbg,
        "nav" => &tokens.nav,
        "nav2" => &tokens.nav2,
        "nav_in" => &tokens.nav_in,
        "nav_muted" => &tokens.nav_muted,
        "nav_line" => &tokens.nav_line,
        _ => return None,
    };
    raw.as_deref()
}

fn home_renderer(a: HomeArchetype) -> &'static str {
    match a {
        HomeArchetype::Ledger => "pages/home::archetype (ledger_modular)",
        HomeArchetype::Editorial => "pages/home::news",
        HomeArchetype::Shelf => "pages/home::plate",
        HomeArchetype::Console => "pages/home::console",
        HomeArchetype::Spotlight => "pages/home::maxi",
        HomeArchetype::Terminal => "pages/home::mono",
        HomeArchetype::Glass => "pages/home::liquid",
    }
}

fn library_renderer(a: LibraryArchetype) -> &'static str {
    match a {
        LibraryArchetype::Grid => "pages/library::archetype (grid_modular)",
        LibraryArchetype::List => "pages/library::archetype (list)",
        LibraryArchetype::Console => "pages/library::console",
        LibraryArchetype::Spotlight => "pages/library::maxi",
        LibraryArchetype::Terminal => "pages/library::mono",
        LibraryArchetype::Glass => "pages/library::liquid",
    }
}

fn player_renderer(a: PlayerArchetype) -> &'static str {
    match a {
        PlayerArchetype::Dock => "player/overlay (dock)",
        PlayerArchetype::Stage => "player/archetype::stage",
        PlayerArchetype::Split => "player/archetype::split",
        PlayerArchetype::Minimal => "player/archetype::minimal",
    }
}

fn transcript_renderer(a: TranscriptArchetype) -> &'static str {
    match a {
        TranscriptArchetype::Flow => "player/reader_full (flow)",
        TranscriptArchetype::Split => "player/transcript_archetype::split",
        TranscriptArchetype::Focus => "player/transcript_archetype::focus",
        TranscriptArchetype::Paper => "player/transcript_archetype::paper",
    }
}

fn settings_renderer(a: SettingsArchetype) -> &'static str {
    match a {
        SettingsArchetype::Sidebar => "settings/page (sidebar)",
        SettingsArchetype::Tabs => "settings/archetype::tabs",
        SettingsArchetype::Cards => "settings/archetype::cards",
    }
}

fn module_key(v: impl serde::Serialize) -> String {
    serde_json::to_value(v)
        .ok()
        .and_then(|x| x.as_str().map(str::to_string))
        .unwrap_or_default()
}

fn render_plan(layout: &ThemeLayout) -> Value {
    json!({
        "shell": match layout.shell {
            Shell::Side => "sidebar",
            Shell::Top => "app/chrome_bar::top_nav",
        },
        "home": home_renderer(layout.home),
        "home_modules": layout.home_modules.iter().map(|m| module_key(*m)).collect::<Vec<_>>(),
        "library": library_renderer(layout.library),
        "library_modules": layout.library_modules.iter().map(|m| module_key(*m)).collect::<Vec<_>>(),
        "player": player_renderer(layout.player),
        "transcript": transcript_renderer(layout.transcript),
        "settings": settings_renderer(layout.settings),
    })
}

fn modes_json(spec: &ThemeSpec) -> Value {
    let mut out = Map::new();
    for mode in [ThemeMode::Light, ThemeMode::Dark] {
        let present = match mode {
            ThemeMode::Light => spec.light.is_some(),
            ThemeMode::Dark => spec.dark.is_some(),
        };
        let resolved = spec.resolve(mode).ok();
        let source = tokens_for_mode(&spec.light, &spec.dark, mode);
        let mut explicit = Vec::new();
        let mut derived = Vec::new();
        for field in COLOR_FIELDS {
            if source.and_then(|t| token_field(t, field)).is_some() {
                explicit.push(field);
            } else {
                derived.push(field);
            }
        }
        out.insert(
            mode.key().to_string(),
            json!({
                "present": present,
                "fallback": !present,
                "explicit": explicit,
                "derived": derived,
                "tokens": resolved.as_ref().map(|r| serde_json::to_value(&r.tokens).unwrap_or_default()),
                "style": resolved.as_ref().map(|r| serde_json::to_value(&r.style).unwrap_or_default()),
            }),
        );
    }
    Value::Object(out)
}

fn cmd_explain(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["mode"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let mode = match opts.mode(ThemeMode::Light) {
        Ok(m) => m,
        Err(m) => return fail_usage(&m),
    };
    let spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    let ok = !issues.iter().any(|i| i.is_error());
    let selected = spec.resolve(mode).ok();
    let value = json!({
        "ok": ok,
        "schema": spec.schema,
        "id": spec.id,
        "name": spec.name,
        "author": spec.author,
        "mode": mode.key(),
        "modes": modes_json(&spec),
        "layout": spec.layout,
        "render_plan": render_plan(&spec.layout),
        "resolved": selected.as_ref().map(|r| json!({
            "mode": r.mode.key(),
            "dark": r.dark,
            "tokens": r.tokens,
            "style": r.style,
            "layout": r.layout,
            "assets": r.assets,
            "background": r.background,
            "card_background": r.card_background,
            "effects": r.effects,
            "recipes": r.recipes,
        })),
        "issues": issues,
    });
    let _ = emit(&value);
    if ok { 0 } else { 1 }
}

// ---------------- diff / audit ----------------

fn diff_object(a: &Value, b: &Value) -> Vec<Value> {
    let mut out = Vec::new();
    if let (Some(ma), Some(mb)) = (a.as_object(), b.as_object()) {
        let mut keys: Vec<&String> = ma.keys().chain(mb.keys()).collect();
        keys.sort();
        keys.dedup();
        for k in keys {
            let va = ma.get(k);
            let vb = mb.get(k);
            if va != vb {
                out.push(json!({ "field": k, "a": va, "b": vb }));
            }
        }
    }
    out
}

fn diff_resolved(a: &ResolvedTheme, b: &ResolvedTheme) -> Value {
    let ta = serde_json::to_value(&a.tokens).unwrap_or_default();
    let tb = serde_json::to_value(&b.tokens).unwrap_or_default();
    let sa = serde_json::to_value(&a.style).unwrap_or_default();
    let sb = serde_json::to_value(&b.style).unwrap_or_default();
    let la = serde_json::to_value(&a.layout).unwrap_or_default();
    let lb = serde_json::to_value(&b.layout).unwrap_or_default();
    let tokens = diff_object(&ta, &tb);
    let style = diff_object(&sa, &sb);
    let layout = diff_object(&la, &lb);
    let extras_a = json!({
        "assets": a.assets,
        "background": a.background,
        "card_background": a.card_background,
        "effects": a.effects,
        "recipes": a.recipes,
    });
    let extras_b = json!({
        "assets": b.assets,
        "background": b.background,
        "card_background": b.card_background,
        "effects": b.effects,
        "recipes": b.recipes,
    });
    let extras = diff_object(&extras_a, &extras_b);
    json!({
        "same": tokens.is_empty() && style.is_empty() && layout.is_empty() && extras.is_empty(),
        "mode": { "a": a.mode.key(), "b": b.mode.key() },
        "tokens": tokens,
        "style": style,
        "layout": layout,
        "extras": extras,
    })
}

fn cmd_diff(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["mode"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    if opts.pos.len() < 2 {
        return usage();
    }
    let mode = match opts.mode(ThemeMode::Light) {
        Ok(m) => m,
        Err(m) => return fail_usage(&m),
    };
    let (a, b) = match (load(&opts.pos[0]), load(&opts.pos[1])) {
        (Ok(a), Ok(b)) => (a, b),
        (Err(issues), _) | (_, Err(issues)) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let (ra, rb) = match (a.resolve(mode), b.resolve(mode)) {
        (Ok(ra), Ok(rb)) => (ra, rb),
        (Err(e), _) | (_, Err(e)) => {
            let _ = emit(&json!({ "ok": false, "issues": e.issues }));
            return 1;
        }
    };
    let mut value = diff_resolved(&ra, &rb);
    if let Some(obj) = value.as_object_mut() {
        obj.insert("ok".into(), json!(true));
        obj.insert("a".into(), json!({ "id": a.id, "name": a.name }));
        obj.insert("b".into(), json!({ "id": b.id, "name": b.name }));
    }
    let _ = emit(&value);
    0
}

fn cmd_audit(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &[]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    let errors = issues.iter().filter(|i| i.is_error()).count();
    let warnings = issues.len() - errors;
    let ok = errors == 0;
    let _ = emit(&json!({
        "ok": ok,
        "id": spec.id,
        "name": spec.name,
        "schema": spec.schema,
        "errors": errors,
        "warnings": warnings,
        "modes": {
            "light": spec.light.is_some(),
            "dark": spec.dark.is_some(),
        },
        "layout": spec.layout,
        "render_plan": render_plan(&spec.layout),
        "style": spec.style,
        "assets": spec.assets,
        "background": spec.background,
        "card_background": spec.style.card_background,
        "effects": spec.effects,
        "recipes": spec.recipes,
        "issues": issues,
    }));
    if ok { 0 } else { 1 }
}

fn cmd_fix(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["out"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let mut spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let before = spec.validate();
    if before.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": before }));
        return 1;
    }
    let fixes = spec.fix_contrast();
    let after = spec.validate();
    let mut out_path: Option<String> = None;
    if let Some(out) = opts.flag("out") {
        if let Err(e) = std::fs::write(out, spec.to_json()) {
            let _ = emit(&json!({ "ok": false, "error": format!("写入 {out} 失败：{e}") }));
            return 1;
        }
        out_path = Some(out.to_string());
    }
    let _ = emit(&json!({
        "ok": true,
        "id": spec.id,
        "fixed": fixes,
        "warnings_before": before.len(),
        "warnings_after": after.len(),
        "issues": after,
        "out": out_path,
        "spec": if out_path.is_none() { Some(serde_json::to_value(&spec).unwrap_or_default()) } else { None },
    }));
    0
}

// ---------------- export ----------------

fn cmd_export(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["out"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let canonical = spec.to_json();
    if let Some(out) = opts.flag("out") {
        if let Some(parent) = Path::new(out).parent()
            && !parent.as_os_str().is_empty()
            && let Err(e) = std::fs::create_dir_all(parent)
        {
            let _ = emit(&json!({ "ok": false, "error": format!("创建目录失败：{e}") }));
            return 1;
        }
        if let Err(e) = std::fs::write(out, &canonical) {
            let _ = emit(&json!({ "ok": false, "error": format!("写入 {out} 失败：{e}") }));
            return 1;
        }
        let _ = emit(&json!({
            "ok": true,
            "id": spec.id,
            "name": spec.name,
            "path": out,
            "bytes": canonical.len(),
            "warnings": issues.len(),
        }));
        0
    } else {
        say(&canonical);
        0
    }
}

// ---------------- presets ----------------

fn cmd_presets() -> i32 {
    let list: Vec<Value> = mytranscript::theme::builtin_presets()
        .into_iter()
        .map(|p| {
            let spec = p.spec();
            json!({
                "id": p.id,
                "name": p.name,
                "group": p.group,
                "kind": p.kind.id(),
                "pack": p.pack.id(),
                "mode": p.mode().key(),
                "readonly": true,
                "home": serde_json::to_value(spec.layout.home).unwrap_or_default(),
                "player": serde_json::to_value(spec.layout.player).unwrap_or_default(),
                "transcript": serde_json::to_value(spec.layout.transcript).unwrap_or_default(),
            })
        })
        .collect();
    let _ = emit(&json!({ "ok": true, "presets": list }));
    0
}

fn cmd_baseline(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["out"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let out = opts
        .flag("out")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("out").join("theme-baselines"));
    if let Err(e) = std::fs::create_dir_all(&out) {
        let _ = emit(&json!({ "ok": false, "error": format!("创建基线目录失败：{e}") }));
        return 1;
    }
    let mut rows = Vec::new();
    for preset in mytranscript::theme::builtin_presets() {
        let spec = preset.spec();
        let png = out.join(format!("{}.png", preset.id));
        if let Err(e) = raster::write_package_preview(&spec, &png, &|_| None) {
            let _ = emit(&json!({ "ok": false, "error": e }));
            return 1;
        }
        let hash = sha256_file(&png).unwrap_or_default();
        let bytes = std::fs::metadata(&png).map(|m| m.len()).unwrap_or(0);
        rows.push(json!({
            "id": preset.id,
            "name": preset.name,
            "group": preset.group,
            "file": format!("{}.png", preset.id),
            "sha256": hash,
            "bytes": bytes,
        }));
    }
    let manifest = json!({
        "ok": true,
        "count": rows.len(),
        "dir": out.display().to_string(),
        "baselines": rows,
    });
    let _ = std::fs::write(
        out.join("manifest.json"),
        serde_json::to_string_pretty(&manifest).unwrap_or_default(),
    );
    let _ = emit(&manifest);
    0
}

fn cmd_preset(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["out"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(id) = opts.pos.first() else {
        return usage();
    };
    let Some(preset) = mytranscript::theme::builtin_presets()
        .into_iter()
        .find(|p| p.id == id)
    else {
        let _ = emit(&json!({ "ok": false, "error": format!("未知内置预设：{id}") }));
        return 1;
    };
    let spec = preset.spec();
    let canonical = spec.to_json();
    if let Some(out) = opts.flag("out") {
        if let Some(parent) = Path::new(out).parent()
            && !parent.as_os_str().is_empty()
            && let Err(e) = std::fs::create_dir_all(parent)
        {
            let _ = emit(&json!({ "ok": false, "error": format!("创建目录失败：{e}") }));
            return 1;
        }
        if let Err(e) = std::fs::write(out, &canonical) {
            let _ = emit(&json!({ "ok": false, "error": format!("写入 {out} 失败：{e}") }));
            return 1;
        }
        let _ = emit(&json!({
            "ok": true,
            "id": preset.id,
            "name": preset.name,
            "group": preset.group,
            "mode": preset.mode().key(),
            "readonly": true,
            "path": out,
            "bytes": canonical.len(),
        }));
        0
    } else {
        say(&canonical);
        0
    }
}

// ---------------- assets / bundle ----------------

fn sha256_file(path: &Path) -> Option<String> {
    use sha2::{Digest, Sha256};
    use std::io::Read as _;
    let mut f = std::fs::File::open(path).ok()?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = f.read(&mut buf).ok()?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    let out = hasher.finalize();
    let mut hex = String::with_capacity(out.len() * 2);
    for b in out {
        use std::fmt::Write as _;
        let _ = write!(&mut hex, "{b:02x}");
    }
    Some(hex)
}

fn cmd_assets(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["dir"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    let ok = !issues.iter().any(|i| i.is_error());
    let explicit = opts.flag("dir");
    let mut rows = Vec::new();
    let mut missing = 0usize;
    let mut hash_mismatch = 0usize;
    for asset in &spec.assets {
        let found = locate_asset(path, explicit, &asset.path);
        let actual_bytes = found
            .as_ref()
            .and_then(|p| std::fs::metadata(p).ok().map(|m| m.len()));
        let hash_ok = match (&asset.sha256, &found) {
            (Some(expected), Some(file)) => {
                let actual = sha256_file(file);
                let good = actual
                    .as_deref()
                    .is_some_and(|h| h.eq_ignore_ascii_case(expected));
                if !good {
                    hash_mismatch += 1;
                }
                Some(good)
            }
            _ => None,
        };
        if found.is_none() {
            missing += 1;
        }
        rows.push(json!({
            "id": asset.id,
            "kind": asset.kind,
            "path": asset.path,
            "present": found.is_some(),
            "source": found.as_ref().map(|p| p.display().to_string()),
            "declared_bytes": asset.bytes,
            "actual_bytes": actual_bytes,
            "sha256_ok": hash_ok,
        }));
    }
    let _ = emit(&json!({
        "ok": ok,
        "id": spec.id,
        "name": spec.name,
        "count": spec.assets.len(),
        "missing": missing,
        "hash_mismatch": hash_mismatch,
        "assets": rows,
        "issues": issues,
    }));
    if ok && missing == 0 && hash_mismatch == 0 {
        0
    } else {
        1
    }
}

fn flag_bool(opts: &Opts, name: &str) -> bool {
    opts.flag(name).is_some_and(|v| {
        let v = v.trim();
        v.is_empty() || v == "1" || v.eq_ignore_ascii_case("true") || v.eq_ignore_ascii_case("yes")
    })
}

fn cmd_bundle(args: &[String]) -> i32 {
    let opts = match parse_opts_bools(
        args,
        &["out", "assets", "archive", "password", "active"],
        &["readonly"],
    ) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    if opts.pos.is_empty() {
        return usage();
    }
    let explicit = opts.flag("assets").map(|s| s.to_string());
    let readonly = flag_bool(&opts, "readonly");

    // 单文件归档：一个或多个主题 + 各自资源/预览，可选密码加密信封。
    if let Some(archive_raw) = opts.flag("archive") {
        let archive_path = PathBuf::from(archive_raw);
        let mut entries = Vec::new();
        let mut rows = Vec::new();
        for path in &opts.pos {
            let mut spec = match load(path) {
                Ok(s) => s,
                Err(issues) => {
                    let _ = emit(&json!({ "ok": false, "path": path, "issues": issues }));
                    return 1;
                }
            };
            if readonly {
                spec.readonly = true;
            }
            let issues = spec.validate();
            if issues.iter().any(|i| i.is_error()) {
                let _ = emit(&json!({ "ok": false, "path": path, "issues": issues }));
                return 1;
            }
            let mut files = std::collections::BTreeMap::new();
            for asset in &spec.assets {
                let Some(src) = locate_asset(path, explicit.as_deref(), &asset.path) else {
                    let _ = emit(&json!({
                        "ok": false,
                        "id": spec.id,
                        "error": format!("缺少资源 {}（{}）", asset.id, asset.path),
                    }));
                    return 1;
                };
                if let Err(e) = verify_declared_asset(asset, &src) {
                    let _ = emit(&json!({ "ok": false, "id": spec.id, "error": e }));
                    return 1;
                }
                match std::fs::read(&src) {
                    Ok(bytes) => {
                        files.insert(asset.path.clone(), bytes);
                    }
                    Err(e) => {
                        let _ = emit(&json!({
                            "ok": false,
                            "id": spec.id,
                            "error": format!("读取资源 {} 失败：{e}", asset.id),
                        }));
                        return 1;
                    }
                }
            }
            let preview = match raster::package_preview_png(&spec, &|rel| {
                locate_asset(path, explicit.as_deref(), rel)
            }) {
                Ok(p) => p,
                Err(e) => {
                    let _ = emit(&json!({ "ok": false, "id": spec.id, "error": e }));
                    return 1;
                }
            };
            rows.push(json!({
                "id": spec.id,
                "name": spec.name,
                "author": spec.author,
                "readonly": spec.readonly,
                "assets": spec.assets.len(),
                "preview": preview.is_some(),
            }));
            entries.push(ThemeArchiveEntry::new(spec, files, preview));
        }
        let active = opts.flag("active").map(str::to_string);
        let archive = ThemeArchive::new(entries, active);
        let password = opts.flag("password");
        let text = match write_archive_text(&archive, password) {
            Ok(t) => t,
            Err(e) => {
                let _ = emit(&json!({ "ok": false, "error": e.to_string() }));
                return 1;
            }
        };
        if let Some(parent) = archive_path.parent()
            && !parent.as_os_str().is_empty()
            && let Err(e) = std::fs::create_dir_all(parent)
        {
            let _ = emit(&json!({ "ok": false, "error": format!("创建归档目录失败：{e}") }));
            return 1;
        }
        if let Err(e) = std::fs::write(&archive_path, &text) {
            let _ = emit(&json!({
                "ok": false,
                "error": format!("写入主题归档失败：{e}"),
            }));
            return 1;
        }
        let _ = emit(&json!({
            "ok": true,
            "action": "bundle-archive",
            "archive": archive_path.display().to_string(),
            "count": rows.len(),
            "encrypted": password.is_some_and(|p| !p.is_empty()),
            "readonly": readonly,
            "bytes": text.len(),
            "themes": rows,
        }));
        return 0;
    }

    if opts.pos.len() > 1 {
        let out = opts
            .flag("out")
            .map(PathBuf::from)
            .unwrap_or_else(|| PathBuf::from("out").join("theme-bundles"));
        if let Err(e) = std::fs::create_dir_all(&out) {
            let _ = emit(&json!({ "ok": false, "error": format!("创建主题包目录失败：{e}") }));
            return 1;
        }
        let mut rows = Vec::new();
        for path in &opts.pos {
            let mut spec = match load(path) {
                Ok(s) => s,
                Err(issues) => {
                    let _ = emit(&json!({ "ok": false, "path": path, "issues": issues }));
                    return 1;
                }
            };
            if readonly {
                spec.readonly = true;
            }
            let issues = spec.validate();
            if issues.iter().any(|i| i.is_error()) {
                let _ = emit(&json!({ "ok": false, "path": path, "issues": issues }));
                return 1;
            }
            let dir = out.join(&spec.id);
            if let Err(e) = std::fs::create_dir_all(&dir) {
                let _ = emit(&json!({ "ok": false, "error": format!("创建主题目录失败：{e}") }));
                return 1;
            }
            let copied =
                match copy_declared_assets(&spec, path, explicit.as_deref(), &dir.join("assets")) {
                    Ok(list) => list,
                    Err(e) => {
                        let _ = emit(&json!({ "ok": false, "id": spec.id, "error": e }));
                        return 1;
                    }
                };
            if let Err(e) = std::fs::write(dir.join("theme.json"), spec.to_json()) {
                let _ =
                    emit(&json!({ "ok": false, "error": format!("写入 theme.json 失败：{e}") }));
                return 1;
            }
            let png = dir.join("preview.png");
            if let Err(e) = raster::write_package_preview(&spec, &png, &|rel| {
                locate_asset(path, explicit.as_deref(), rel)
            }) {
                let _ = emit(&json!({ "ok": false, "id": spec.id, "error": e }));
                return 1;
            }
            let theme_manifest = json!({
                "schema": spec.schema,
                "id": spec.id,
                "name": spec.name,
                "author": spec.author,
                "readonly": spec.readonly,
                "theme": "theme.json",
                "preview": "preview.png",
                "assets": spec.assets,
            });
            let _ = std::fs::write(
                dir.join("manifest.json"),
                serde_json::to_string_pretty(&theme_manifest).unwrap_or_default(),
            );
            rows.push(json!({
                "id": spec.id,
                "name": spec.name,
                "dir": dir.display().to_string(),
                "preview": png.display().to_string(),
                "assets": copied,
                "warnings": issues.len(),
            }));
        }
        let manifest = json!({
            "schema": 1,
            "kind": "multi-theme",
            "themes": rows.iter().map(|r| json!({
                "id": r["id"],
                "name": r["name"],
                "dir": r["id"],
            })).collect::<Vec<_>>(),
        });
        let _ = std::fs::write(
            out.join("manifest.json"),
            serde_json::to_string_pretty(&manifest).unwrap_or_default(),
        );
        let _ = emit(&json!({
            "ok": true,
            "action": "bundle-many",
            "dir": out.display().to_string(),
            "count": rows.len(),
            "themes": rows,
        }));
        return 0;
    }
    let path = &opts.pos[0];
    let mut spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    if readonly {
        spec.readonly = true;
    }
    let issues = spec.validate();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let out = opts
        .flag("out")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("out").join("theme-bundles").join(&spec.id));
    if let Err(e) = std::fs::create_dir_all(&out) {
        let _ = emit(&json!({ "ok": false, "error": format!("创建主题包目录失败：{e}") }));
        return 1;
    }
    let copied = match copy_declared_assets(&spec, path, explicit.as_deref(), &out.join("assets")) {
        Ok(list) => list,
        Err(e) => {
            let _ = emit(&json!({ "ok": false, "error": e }));
            return 1;
        }
    };
    if let Err(e) = std::fs::write(out.join("theme.json"), spec.to_json()) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 theme.json 失败：{e}") }));
        return 1;
    }
    let bundle_path = path.clone();
    let explicit_assets = explicit.clone();
    let preview_path = out.join("preview.png");
    let mut preview_ok = true;
    if let Err(e) = raster::write_package_preview(&spec, &preview_path, &|rel| {
        locate_asset(&bundle_path, explicit_assets.as_deref(), rel)
    }) {
        preview_ok = false;
        let _ = emit(&json!({ "ok": false, "error": e }));
    }
    let manifest = json!({
        "schema": spec.schema,
        "id": spec.id,
        "name": spec.name,
        "author": spec.author,
        "readonly": spec.readonly,
        "theme": "theme.json",
        "preview": if preview_ok { Some("preview.png") } else { None },
        "assets": spec.assets,
    });
    let _ = std::fs::write(
        out.join("manifest.json"),
        serde_json::to_string_pretty(&manifest).unwrap_or_default(),
    );
    if !preview_ok {
        return 1;
    }
    let _ = emit(&json!({
        "ok": true,
        "action": "bundle",
        "id": spec.id,
        "name": spec.name,
        "dir": out.display().to_string(),
        "theme": out.join("theme.json").display().to_string(),
        "preview": preview_path.display().to_string(),
        "assets": copied,
        "warnings": issues.len(),
    }));
    0
}

fn unbundle_archive(text: &str, password: Option<&str>, out: Option<&str>) -> i32 {
    let archive = match read_archive_text(text, password) {
        Ok(a) => a,
        Err(e) => {
            let _ = emit(&json!({ "ok": false, "error": e.to_string() }));
            return 1;
        }
    };
    let issues = archive.validate_all();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let multi = archive.themes.len() > 1;
    let out_root = out
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("out").join("theme-import"));
    let mut rows = Vec::new();
    for entry in &archive.themes {
        let dest = if multi || out.is_none() {
            out_root.join(&entry.spec.id)
        } else {
            out_root.clone()
        };
        if let Err(e) = std::fs::create_dir_all(dest.join("assets")) {
            let _ = emit(&json!({ "ok": false, "error": format!("创建导入目录失败：{e}") }));
            return 1;
        }
        if let Err(e) = std::fs::write(dest.join("theme.json"), entry.spec.to_json()) {
            let _ = emit(&json!({ "ok": false, "error": format!("写入 theme.json 失败：{e}") }));
            return 1;
        }
        let mut copied = Vec::new();
        for asset in &entry.spec.assets {
            let bytes = match entry.asset_bytes(&asset.path) {
                Ok(Some(b)) => b,
                Ok(None) => {
                    let _ = emit(&json!({
                        "ok": false,
                        "id": entry.spec.id,
                        "error": format!("归档缺少资源 {}（{}）", asset.id, asset.path),
                    }));
                    return 1;
                }
                Err(e) => {
                    let _ = emit(&json!({ "ok": false, "error": e.to_string() }));
                    return 1;
                }
            };
            let dst = dest.join("assets").join(&asset.path);
            if let Some(parent) = dst.parent()
                && let Err(e) = std::fs::create_dir_all(parent)
            {
                let _ = emit(&json!({ "ok": false, "error": format!("创建资源目录失败：{e}") }));
                return 1;
            }
            if let Err(e) = std::fs::write(&dst, &bytes) {
                let _ = emit(&json!({ "ok": false, "error": format!("写入资源失败：{e}") }));
                return 1;
            }
            copied.push(asset.id.clone());
        }
        let mut preview = false;
        if let Ok(Some(bytes)) = entry.preview_bytes() {
            preview = std::fs::write(dest.join("preview.png"), bytes).is_ok();
        }
        rows.push(json!({
            "id": entry.spec.id,
            "name": entry.spec.name,
            "readonly": entry.spec.readonly,
            "dir": dest.display().to_string(),
            "theme": dest.join("theme.json").display().to_string(),
            "assets": copied,
            "preview": preview,
        }));
    }
    let _ = emit(&json!({
        "ok": true,
        "action": "unbundle-archive",
        "dir": out_root.display().to_string(),
        "count": rows.len(),
        "active": archive.active,
        "themes": rows,
    }));
    0
}

fn cmd_unbundle(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["out", "password"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(bundle) = opts.pos.first() else {
        return usage();
    };
    let bundle_path = Path::new(bundle);
    if bundle_path.is_file() {
        let text = match std::fs::read_to_string(bundle_path) {
            Ok(t) => t,
            Err(e) => {
                let _ = emit(&json!({ "ok": false, "error": format!("读取主题归档失败：{e}") }));
                return 1;
            }
        };
        let looks_archive = text.contains("myt-theme-archive")
            || text.contains("myt-theme-envelope")
            || mt_core::theme::text_looks_encrypted(&text);
        if looks_archive {
            return unbundle_archive(&text, opts.flag("password"), opts.flag("out"));
        }
    }
    // 目录多主题包：manifest.json 的 kind=multi-theme，逐主题展开。
    if bundle_path.is_dir()
        && let Ok(manifest_text) = std::fs::read_to_string(bundle_path.join("manifest.json"))
        && let Ok(manifest) = mt_core::theme::BundleManifest::parse(&manifest_text)
        && manifest.is_multi()
    {
        let out_root = opts
            .flag("out")
            .map(PathBuf::from)
            .unwrap_or_else(|| PathBuf::from("out").join("theme-import"));
        let mut rows = Vec::new();
        for entry in &manifest.themes {
            let src_dir = bundle_path.join(&entry.dir);
            let file = src_dir.join("theme.json");
            let text = match std::fs::read_to_string(&file) {
                Ok(t) => t,
                Err(e) => {
                    let _ = emit(&json!({
                        "ok": false,
                        "id": entry.id,
                        "error": format!("读取 {} 失败：{e}", file.display()),
                    }));
                    return 1;
                }
            };
            let spec = match ThemeSpec::parse(&text) {
                Ok(s) => s,
                Err(e) => {
                    let _ = emit(&json!({ "ok": false, "id": entry.id, "issues": e.issues }));
                    return 1;
                }
            };
            let issues = spec.validate();
            if issues.iter().any(|i| i.is_error()) {
                let _ = emit(&json!({ "ok": false, "id": entry.id, "issues": issues }));
                return 1;
            }
            let dest = out_root.join(&spec.id);
            if let Err(e) = std::fs::create_dir_all(dest.join("assets")) {
                let _ = emit(&json!({ "ok": false, "error": format!("创建导入目录失败：{e}") }));
                return 1;
            }
            let src_text = src_dir.display().to_string();
            let copied = match copy_declared_assets(&spec, &src_text, None, &dest.join("assets")) {
                Ok(list) => list,
                Err(e) => {
                    let _ = emit(&json!({ "ok": false, "id": spec.id, "error": e }));
                    return 1;
                }
            };
            if let Err(e) = std::fs::write(dest.join("theme.json"), spec.to_json()) {
                let _ =
                    emit(&json!({ "ok": false, "error": format!("写入 theme.json 失败：{e}") }));
                return 1;
            }
            let preview = src_dir.join("preview.png");
            let has_preview =
                preview.is_file() && std::fs::copy(&preview, dest.join("preview.png")).is_ok();
            rows.push(json!({
                "id": spec.id,
                "name": spec.name,
                "readonly": spec.readonly,
                "dir": dest.display().to_string(),
                "theme": dest.join("theme.json").display().to_string(),
                "assets": copied,
                "preview": has_preview,
            }));
        }
        let _ = emit(&json!({
            "ok": true,
            "action": "unbundle-many",
            "dir": out_root.display().to_string(),
            "count": rows.len(),
            "themes": rows,
        }));
        return 0;
    }
    let file = theme_file(bundle);
    if !file.is_file() {
        let _ = emit(&json!({ "ok": false, "error": format!("找不到 {}", file.display()) }));
        return 1;
    }
    let spec = match load(bundle) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let out = opts
        .flag("out")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("out").join("theme-import").join(&spec.id));
    if let Err(e) = std::fs::create_dir_all(&out) {
        let _ = emit(&json!({ "ok": false, "error": format!("创建导入目录失败：{e}") }));
        return 1;
    }
    let copied = match copy_declared_assets(&spec, bundle, None, &out.join("assets")) {
        Ok(list) => list,
        Err(e) => {
            let _ = emit(&json!({ "ok": false, "error": e }));
            return 1;
        }
    };
    if let Err(e) = std::fs::write(out.join("theme.json"), spec.to_json()) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 theme.json 失败：{e}") }));
        return 1;
    }
    let _ = emit(&json!({
        "ok": true,
        "action": "unbundle",
        "id": spec.id,
        "name": spec.name,
        "dir": out.display().to_string(),
        "theme": out.join("theme.json").display().to_string(),
        "assets": copied,
        "warnings": issues.len(),
    }));
    0
}

fn cmd_resources(args: &[String]) -> i32 {
    let opts = match parse_opts_bools(args, &[], &["cleanup"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(dir_arg) = opts.pos.first() else {
        return usage();
    };
    let dir = PathBuf::from(dir_arg);
    let cleanup = flag_bool(&opts, "cleanup");
    let assets_root = dir.join("assets");
    let mut total_files = 0usize;
    let mut total_bytes = 0u64;
    let mut unused_files = 0usize;
    let mut unused_bytes = 0u64;
    let mut removed = 0usize;
    let mut themes = Vec::new();
    let Ok(rd) = std::fs::read_dir(&assets_root) else {
        let _ = emit(&json!({
            "ok": true,
            "dir": dir.display().to_string(),
            "theme_count": 0,
            "asset_count": 0,
            "asset_bytes": 0,
            "unused_count": 0,
            "unused_bytes": 0,
            "removed": 0,
            "themes": [],
        }));
        return 0;
    };
    let mut theme_dirs: Vec<PathBuf> = rd
        .filter_map(|e| e.ok().map(|e| e.path()))
        .filter(|p| p.is_dir())
        .collect();
    theme_dirs.sort();
    for tdir in theme_dirs {
        let id = tdir
            .file_name()
            .map(|n| n.to_string_lossy().to_string())
            .unwrap_or_default();
        // 查找主题声明：优先 `<dir>/<id>/theme.json`，其次 `<dir>/theme.json` 或 `<dir>/active.json`。
        let mut spec: Option<ThemeSpec> = None;
        for cand in [
            dir.join(&id).join("theme.json"),
            dir.join(&id).join("theme.json"),
            dir.join("theme.json"),
            dir.join("active.json"),
        ] {
            let Ok(text) = std::fs::read_to_string(&cand) else {
                continue;
            };
            let Ok(parsed) = ThemeSpec::parse(&text) else {
                continue;
            };
            if parsed.id == id || cand.ends_with("active.json") || cand == dir.join("theme.json") {
                spec = Some(parsed);
                break;
            }
        }
        let declared: std::collections::HashSet<String> = spec
            .as_ref()
            .map(|s| s.assets.iter().map(|a| a.path.clone()).collect())
            .unwrap_or_default();
        let mut files = Vec::new();
        let mut stack = vec![tdir.clone()];
        while let Some(cur) = stack.pop() {
            let Ok(rd) = std::fs::read_dir(&cur) else {
                continue;
            };
            for entry in rd.flatten() {
                let path = entry.path();
                if path.is_dir() {
                    stack.push(path);
                } else if let Ok(meta) = entry.metadata()
                    && meta.is_file()
                {
                    let rel = path
                        .strip_prefix(&tdir)
                        .map(|p| p.to_string_lossy().replace('\\', "/"))
                        .unwrap_or_default();
                    let is_declared = spec.is_none() || declared.contains(&rel);
                    let bytes = meta.len();
                    total_files += 1;
                    total_bytes += bytes;
                    if !is_declared {
                        unused_files += 1;
                        unused_bytes += bytes;
                        if cleanup && std::fs::remove_file(&path).is_ok() {
                            removed += 1;
                        }
                    }
                    files.push(json!({
                        "path": rel,
                        "bytes": bytes,
                        "declared": is_declared,
                    }));
                }
            }
        }
        files.sort_by(|a, b| {
            a["path"]
                .as_str()
                .unwrap_or("")
                .cmp(b["path"].as_str().unwrap_or(""))
        });
        themes.push(json!({
            "id": id,
            "name": spec.as_ref().map(|s| s.name.clone()).unwrap_or_default(),
            "readonly": spec.as_ref().is_some_and(|s| s.readonly),
            "declared": !declared.is_empty() || spec.is_some(),
            "known": spec.is_some(),
            "files": files,
        }));
    }
    let _ = emit(&json!({
        "ok": true,
        "action": "resources",
        "dir": dir.display().to_string(),
        "theme_count": themes.len(),
        "asset_count": total_files,
        "asset_bytes": total_bytes,
        "unused_count": unused_files,
        "unused_bytes": unused_bytes,
        "removed": removed,
        "themes": themes,
    }));
    0
}

// ---------------- apply / rollback ----------------

struct ThemePaths {
    dir: PathBuf,
    active: PathBuf,
    meta: PathBuf,
    history: PathBuf,
}

fn resolve_themes_dir(explicit: Option<&str>) -> PathBuf {
    if let Some(dir) = explicit
        && !dir.trim().is_empty()
    {
        return PathBuf::from(dir);
    }
    if let Some(dir) = std::env::var_os("MYT_THEMES_DIR")
        && !dir.is_empty()
    {
        return PathBuf::from(dir);
    }
    let base = std::env::var_os("MYT_STATE_DIR")
        .filter(|v| !v.is_empty())
        .or_else(|| std::env::var_os("LOCALAPPDATA").filter(|v| !v.is_empty()))
        .map(PathBuf::from)
        .unwrap_or_else(std::env::temp_dir)
        .join("myt-gpui");
    base.join("themes")
}

impl ThemePaths {
    fn new(explicit: Option<&str>) -> Self {
        let dir = resolve_themes_dir(explicit);
        Self {
            active: dir.join("active.json"),
            meta: dir.join("active.meta.json"),
            history: dir.join("history"),
            dir,
        }
    }
}

fn now_ms() -> u128 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0)
}

fn write_atomic(path: &Path, text: &str) -> std::io::Result<()> {
    if let Some(parent) = path.parent()
        && !parent.as_os_str().is_empty()
    {
        std::fs::create_dir_all(parent)?;
    }
    let tmp = path.with_extension(format!("tmp-{}", std::process::id()));
    std::fs::write(&tmp, text)?;
    if path.exists() {
        let _ = std::fs::remove_file(path);
    }
    std::fs::rename(&tmp, path).or_else(|_| {
        std::fs::write(path, text)?;
        let _ = std::fs::remove_file(&tmp);
        Ok(())
    })
}

fn history_entries(history: &Path) -> Vec<PathBuf> {
    let Ok(rd) = std::fs::read_dir(history) else {
        return Vec::new();
    };
    let mut files: Vec<PathBuf> = rd
        .filter_map(|e| e.ok().map(|e| e.path()))
        .filter(|p| p.extension().is_some_and(|e| e == "json"))
        .collect();
    files.sort();
    files
}

fn prune_history(history: &Path, keep: usize) {
    let files = history_entries(history);
    if files.len() > keep {
        for f in &files[..files.len() - keep] {
            let _ = std::fs::remove_file(f);
        }
    }
}

fn read_meta_mode(meta: &Path) -> String {
    std::fs::read_to_string(meta)
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .and_then(|v| v.get("mode").and_then(|m| m.as_str()).map(str::to_string))
        .unwrap_or_else(|| "light".into())
}

fn push_history(paths: &ThemePaths, spec: &Value, mode: &str) -> bool {
    if std::fs::create_dir_all(&paths.history).is_err() {
        return false;
    }
    let mut ts = now_ms();
    let mut path = paths.history.join(format!("{ts:013}.json"));
    while path.exists() {
        ts += 1;
        path = paths.history.join(format!("{ts:013}.json"));
    }
    let entry = json!({ "spec": spec, "mode": mode });
    if write_atomic(
        &path,
        &serde_json::to_string_pretty(&entry).unwrap_or_default(),
    )
    .is_err()
    {
        return false;
    }
    prune_history(&paths.history, 32);
    true
}

fn cmd_apply(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["dir", "mode", "assets"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let mode = match opts.mode(if spec.light.is_some() || spec.dark.is_none() {
        ThemeMode::Light
    } else {
        ThemeMode::Dark
    }) {
        Ok(m) => m,
        Err(m) => return fail_usage(&m),
    };
    let paths = ThemePaths::new(opts.flag("dir"));
    if let Err(e) = std::fs::create_dir_all(&paths.dir) {
        let _ = emit(&json!({ "ok": false, "error": format!("创建主题目录失败：{e}") }));
        return 1;
    }
    // 主题包带资源时先校验并复制到 `<themes>/assets/<id>/`，缺文件明确报错不覆盖。
    let mut copied_assets = Vec::new();
    if !spec.assets.is_empty() {
        let dest_root = paths.dir.join("assets").join(&spec.id);
        copied_assets = match copy_declared_assets(&spec, path, opts.flag("assets"), &dest_root) {
            Ok(list) => list,
            Err(e) => {
                let _ = emit(&json!({ "ok": false, "error": e }));
                return 1;
            }
        };
    }
    // 当前激活主题先压进历史，供 rollback 恢复。
    if paths.active.exists() {
        match std::fs::read_to_string(&paths.active)
            .ok()
            .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        {
            Some(prev) => {
                let prev_mode = read_meta_mode(&paths.meta);
                push_history(&paths, &prev, &prev_mode);
            }
            None => {
                let _ = emit(
                    &json!({ "ok": false, "error": "当前 active.json 不是合法 JSON，未覆盖" }),
                );
                return 1;
            }
        }
    }
    let canonical = spec.to_json();
    if let Err(e) = write_atomic(&paths.active, &canonical) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 active.json 失败：{e}") }));
        return 1;
    }
    let meta = json!({
        "id": spec.id,
        "name": spec.name,
        "mode": mode.key(),
        "applied_at_ms": now_ms(),
    });
    if let Err(e) = write_atomic(
        &paths.meta,
        &serde_json::to_string_pretty(&meta).unwrap_or_default(),
    ) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 active.meta.json 失败：{e}") }));
        return 1;
    }
    let _ = emit(&json!({
        "ok": true,
        "action": "apply",
        "id": spec.id,
        "name": spec.name,
        "mode": mode.key(),
        "dir": paths.dir.display().to_string(),
        "active": paths.active.display().to_string(),
        "history": history_entries(&paths.history).len(),
        "assets": copied_assets,
        "warnings": issues.len(),
    }));
    0
}

fn cmd_rollback(args: &[String]) -> i32 {
    let opts = match parse_opts(args, &["dir"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let paths = ThemePaths::new(opts.flag("dir"));
    let files = history_entries(&paths.history);
    let Some(last) = files.last() else {
        let _ = emit(&json!({ "ok": false, "error": "没有可回滚的历史版本" }));
        return 1;
    };
    let entry = match std::fs::read_to_string(last)
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
    {
        Some(v) => v,
        None => {
            let _ = emit(&json!({ "ok": false, "error": "最末历史文件损坏，未回滚" }));
            return 1;
        }
    };
    let spec_value = entry.get("spec").cloned().unwrap_or(Value::Null);
    let spec: ThemeSpec = match serde_json::from_value(spec_value) {
        Ok(s) => s,
        Err(e) => {
            let _ = emit(&json!({ "ok": false, "error": format!("历史主题反序列化失败：{e}") }));
            return 1;
        }
    };
    let issues = spec.validate();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let mode = entry
        .get("mode")
        .and_then(|v| v.as_str())
        .unwrap_or("light")
        .to_string();
    if let Err(e) = std::fs::create_dir_all(&paths.dir) {
        let _ = emit(&json!({ "ok": false, "error": format!("创建主题目录失败：{e}") }));
        return 1;
    }
    if let Err(e) = write_atomic(&paths.active, &spec.to_json()) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 active.json 失败：{e}") }));
        return 1;
    }
    let meta = json!({ "id": spec.id, "name": spec.name, "mode": mode, "applied_at_ms": now_ms() });
    if let Err(e) = write_atomic(
        &paths.meta,
        &serde_json::to_string_pretty(&meta).unwrap_or_default(),
    ) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 active.meta.json 失败：{e}") }));
        return 1;
    }
    let _ = std::fs::remove_file(last);
    let _ = emit(&json!({
        "ok": true,
        "action": "rollback",
        "id": spec.id,
        "name": spec.name,
        "mode": mode,
        "dir": paths.dir.display().to_string(),
        "history": history_entries(&paths.history).len(),
    }));
    0
}

// ---------------- preview ----------------

fn html_escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}

fn cmd_preview(args: &[String]) -> i32 {
    let opts = match parse_opts_bools(args, &["out", "mode"], &["eink", "high-contrast"]) {
        Ok(o) => o,
        Err(m) => return fail_usage(&m),
    };
    let Some(path) = opts.pos.first() else {
        return usage();
    };
    let spec = match load(path) {
        Ok(s) => s,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    let issues = spec.validate();
    if issues.iter().any(|i| i.is_error()) {
        let _ = emit(&json!({ "ok": false, "issues": issues }));
        return 1;
    }
    let requested = match opts.mode(ThemeMode::Light) {
        Ok(m) => m,
        Err(m) => return fail_usage(&m),
    };
    let a11y = AccessibilityOptions {
        high_contrast: flag_bool(&opts, "high-contrast"),
        eink: flag_bool(&opts, "eink"),
        font_scale: 1.0,
    };
    let resolved = match spec.resolve_with_accessibility(requested, a11y) {
        Ok(r) => r,
        Err(e) => {
            let _ = emit(&json!({ "ok": false, "issues": e.issues }));
            return 1;
        }
    };
    let out_dir = opts
        .flag("out")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("out").join("theme-preview").join(&spec.id));
    if let Err(e) = std::fs::create_dir_all(&out_dir) {
        let _ = emit(&json!({ "ok": false, "error": format!("创建预览目录失败：{e}") }));
        return 1;
    }
    let w = wireframe::WireSpec {
        id: &resolved.id,
        name: &resolved.name,
        dark: resolved.dark,
        layout: &resolved.layout,
        style: &resolved.style,
    };
    let mut files = Vec::new();
    let mut pages = Map::new();
    for page in wireframe::PAGES {
        let name = format!("{page}.svg");
        let svg = wireframe::page_svg(&w, page);
        if let Err(e) = std::fs::write(out_dir.join(&name), &svg) {
            let _ = emit(&json!({ "ok": false, "error": format!("写入 {name} 失败：{e}") }));
            return 1;
        }
        files.push(name.clone());
        pages.insert(
            page.to_string(),
            json!({
                "file": name,
                "title": wireframe::page_title(page),
                "archetype": wireframe::page_archetype(&w, page),
            }),
        );
    }
    let matrix = wireframe::matrix_svg(&w);
    if let Err(e) = std::fs::write(out_dir.join("matrix.svg"), &matrix) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 matrix.svg 失败：{e}") }));
        return 1;
    }
    files.push("matrix.svg".into());
    let mut html = String::new();
    html.push_str("<!doctype html><meta charset=\"utf-8\">");
    html.push_str(&format!(
        "<title>{} · {}</title><style>body{{font-family:system-ui,sans-serif;margin:24px;background:#f1f1f1;color:#222}}img{{max-width:100%;border:1px solid #ccc;background:#fff}}.grid{{display:grid;grid-template-columns:repeat(auto-fit,minmax(420px,1fr));gap:16px}}</style>",
        html_escape(&resolved.name),
        html_escape(&resolved.id)
    ));
    html.push_str(&format!(
        "<h1>{} <small>{}</small></h1><p>mode={} shell={} home={} library={} player={} transcript={} settings={}</p><h2>{{}}</h2><img src=\"matrix.svg\" alt=\"matrix\">",
        html_escape(&resolved.name),
        html_escape(&resolved.id),
        resolved.mode.key(),
        format!("{:?}", resolved.layout.shell).to_lowercase(),
        wireframe::page_archetype(&w, "home"),
        wireframe::page_archetype(&w, "library"),
        wireframe::page_archetype(&w, "player"),
        wireframe::page_archetype(&w, "transcript"),
        wireframe::page_archetype(&w, "settings"),
    ));
    html = html.replace("<h2>{}</h2>", "<h2>灰度线框矩阵</h2><div class=\"grid\">");
    for page in wireframe::PAGES {
        html.push_str(&format!(
            "<figure><figcaption>{} · {}</figcaption><img src=\"{page}.svg\" alt=\"{page}\"></figure>",
            html_escape(&wireframe::page_title(page)),
            html_escape(&wireframe::page_archetype(&w, page)),
        ));
    }
    html.push_str("</div>");
    if let Err(e) = std::fs::write(out_dir.join("index.html"), html) {
        let _ = emit(&json!({ "ok": false, "error": format!("写入 index.html 失败：{e}") }));
        return 1;
    }
    files.push("index.html".into());
    let asset_path = path.clone();
    match raster::write_preview_set(&spec, &out_dir, &|rel| locate_asset(&asset_path, None, rel)) {
        Ok(pngs) => files.extend(pngs),
        Err(e) => {
            let _ = emit(&json!({ "ok": false, "error": e }));
            return 1;
        }
    }
    let summary = json!({
        "ok": true,
        "id": resolved.id,
        "name": resolved.name,
        "mode": resolved.mode.key(),
        "dark": resolved.dark,
        "dir": out_dir.display().to_string(),
        "files": files,
        "pages": pages,
        "layout": resolved.layout,
        "assets": resolved.assets,
        "background": resolved.background,
        "card_background": resolved.card_background,
        "effects": resolved.effects,
        "recipes": resolved.recipes,
        "warnings": issues.len(),
    });
    let _ = std::fs::write(
        out_dir.join("preview.json"),
        serde_json::to_string_pretty(&summary).unwrap_or_default(),
    );
    let _ = emit(&summary);
    0
}

fn emit(value: &Value) -> i32 {
    let text = serde_json::to_string_pretty(value).unwrap_or_default();
    let ok = writeln!(std::io::stdout().lock(), "{text}").is_ok();
    if ok { 0 } else { 1 }
}

fn say(text: &str) {
    let _ = writeln!(std::io::stdout().lock(), "{text}");
}

fn fail_usage(message: &str) -> i32 {
    let _ = writeln!(std::io::stderr(), "theme: {message}");
    2
}

fn usage() -> i32 {
    let _ = writeln!(std::io::stderr(), "{USAGE}");
    2
}

#[cfg(test)]
mod tests {
    use super::*;
    use mt_core::theme::{HomeModule, LibraryModule, ResolvedStyle, ThemeTokens};

    fn tokens(bg: &str, accent: &str) -> ThemeTokens {
        ThemeTokens {
            bg: Some(bg.into()),
            panel: Some("#ffffff".into()),
            ink: Some("#111111".into()),
            accent: Some(accent.into()),
            ..Default::default()
        }
    }

    fn spec(id: &str, accent: &str, layout: ThemeLayout) -> ThemeSpec {
        let mut s = ThemeSpec::new(id, id);
        s.light = Some(tokens("#f6f6f6", accent));
        s.layout = layout;
        s
    }

    #[test]
    fn diff_reports_token_and_layout_changes() {
        let mut la = ThemeLayout {
            home: HomeArchetype::Ledger,
            ..ThemeLayout::default()
        };
        let lb = ThemeLayout {
            home: HomeArchetype::Editorial,
            home_modules: vec![HomeModule::Hero, HomeModule::Latest],
            ..ThemeLayout::default()
        };
        let a = spec("a", "#3355ff", la.clone())
            .resolve(ThemeMode::Light)
            .unwrap();
        let b = spec("b", "#cc4400", lb).resolve(ThemeMode::Light).unwrap();
        let d = diff_resolved(&a, &b);
        assert_eq!(d["same"], json!(false));
        let t = d["tokens"].as_array().unwrap();
        assert!(t.iter().any(|x| x["field"] == "accent"));
        let lay = d["layout"].as_array().unwrap();
        assert!(lay.iter().any(|x| x["field"] == "home"));
        assert!(lay.iter().any(|x| x["field"] == "home_modules"));
        // 同布局不同色：只报 token
        la.home = HomeArchetype::Editorial;
        let a2 = spec("a2", "#3355ff", la.clone())
            .resolve(ThemeMode::Light)
            .unwrap();
        let b2 = spec("b2", "#3355ff", la).resolve(ThemeMode::Light).unwrap();
        let same = diff_resolved(&a2, &b2);
        assert_eq!(same["same"], json!(true));
    }

    #[test]
    fn explain_render_plan_maps_every_archetype() {
        let l = ThemeLayout {
            shell: Shell::Top,
            home: HomeArchetype::Spotlight,
            library: LibraryArchetype::List,
            player: PlayerArchetype::Split,
            transcript: TranscriptArchetype::Paper,
            settings: SettingsArchetype::Cards,
            home_modules: vec![HomeModule::Hero, HomeModule::Picks],
            library_modules: mt_core::theme::LibraryModule::ALL.to_vec(),
        };
        let plan = render_plan(&l);
        assert_eq!(plan["shell"], json!("app/chrome_bar::top_nav"));
        assert_eq!(plan["home"], json!("pages/home::maxi"));
        assert_eq!(plan["library"], json!("pages/library::archetype (list)"));
        assert_eq!(plan["player"], json!("player/archetype::split"));
        assert_eq!(
            plan["transcript"],
            json!("player/transcript_archetype::paper")
        );
        assert_eq!(plan["settings"], json!("settings/archetype::cards"));
        assert_eq!(plan["home_modules"], json!(["hero", "picks"]));
        // 每个枚举值都有渲染器映射
        for a in HomeArchetype::ALL {
            assert!(!home_renderer(a).is_empty());
        }
        for a in LibraryArchetype::ALL {
            assert!(!library_renderer(a).is_empty());
        }
        for a in PlayerArchetype::ALL {
            assert!(!player_renderer(a).is_empty());
        }
        for a in TranscriptArchetype::ALL {
            assert!(!transcript_renderer(a).is_empty());
        }
        for a in SettingsArchetype::ALL {
            assert!(!settings_renderer(a).is_empty());
        }
        for m in [
            HomeModule::Hero,
            HomeModule::Search,
            HomeModule::Continue,
            HomeModule::Latest,
            HomeModule::Shows,
            HomeModule::Picks,
        ] {
            assert!(!module_key(m).is_empty());
        }
        for m in [
            LibraryModule::Search,
            LibraryModule::Tabs,
            LibraryModule::Groups,
            LibraryModule::Shows,
            LibraryModule::Episodes,
        ] {
            assert!(!module_key(m).is_empty());
        }
        let _ = ResolvedStyle {
            radius: None,
            card_radius: None,
            border_width: 1.0,
            shadow: 1.0,
            blur: 0.0,
            serif: false,
            sharp: false,
            font_ui: String::new(),
            font_body: String::new(),
            font_mono: String::new(),
            font_title: String::new(),
        };
    }

    #[test]
    fn apply_and_rollback_swap_active_theme() {
        let dir = std::env::temp_dir().join(format!("myt-theme-cli-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let dir_s = dir.display().to_string();
        let a_path = dir.join("a.json");
        let b_path = dir.join("b.json");
        let mut a = spec("theme-a", "#3355ff", ThemeLayout::default());
        a.name = "主题 A".into();
        let mut b = spec("theme-b", "#cc4400", ThemeLayout::default());
        b.name = "主题 B".into();
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(&a_path, a.to_json()).unwrap();
        std::fs::write(&b_path, b.to_json()).unwrap();
        let apply = |p: &Path| {
            run(&[
                "apply".into(),
                p.display().to_string(),
                "--dir".into(),
                dir_s.clone(),
            ])
        };
        assert_eq!(apply(&a_path), 0);
        let active: ThemeSpec =
            ThemeSpec::parse(&std::fs::read_to_string(dir.join("active.json")).unwrap()).unwrap();
        assert_eq!(active.id, "theme-a");
        assert_eq!(apply(&b_path), 0);
        let active: ThemeSpec =
            ThemeSpec::parse(&std::fs::read_to_string(dir.join("active.json")).unwrap()).unwrap();
        assert_eq!(active.id, "theme-b");
        assert_eq!(run(&["rollback".into(), "--dir".into(), dir_s.clone()]), 0);
        let active: ThemeSpec =
            ThemeSpec::parse(&std::fs::read_to_string(dir.join("active.json")).unwrap()).unwrap();
        assert_eq!(active.id, "theme-a");
        // 没有更多历史：再回滚应失败（退出码 1）
        assert_eq!(run(&["rollback".into(), "--dir".into(), dir_s.clone()]), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn fix_command_writes_contrast_corrected_theme() {
        let dir = std::env::temp_dir().join(format!("myt-theme-fix-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let src = dir.join("theme.json");
        let mut s = spec("low-contrast", "#f0f0f0", ThemeLayout::default());
        if let Some(light) = s.light.as_mut() {
            light.ink = Some("#d0d0d0".into());
            light.muted = Some("#e0e0e0".into());
        }
        std::fs::write(&src, s.to_json()).unwrap();
        let out = dir.join("fixed.json");
        let src_s = src.display().to_string();
        assert_eq!(
            run(&[
                "fix".into(),
                src_s.clone(),
                "--out".into(),
                out.display().to_string()
            ]),
            0
        );
        let fixed = ThemeSpec::parse(&std::fs::read_to_string(&out).unwrap()).unwrap();
        assert!(
            !fixed
                .validate()
                .iter()
                .any(|i| i.message.contains("对比度"))
        );
        // 输入文件不被原地覆盖
        let original = ThemeSpec::parse(&std::fs::read_to_string(&src).unwrap()).unwrap();
        assert!(
            original
                .validate()
                .iter()
                .any(|i| i.message.contains("对比度"))
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn bundle_unbundle_and_apply_copy_assets() {
        use mt_core::theme::{AssetKind, BackgroundLayer, ThemeAsset, ThemeBackground};
        let dir =
            std::env::temp_dir().join(format!("myt-theme-bundle-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let src = dir.join("src");
        std::fs::create_dir_all(src.join("assets/bg")).unwrap();
        std::fs::write(src.join("assets/bg/hero.png"), b"not-a-real-png").unwrap();
        let mut s = spec("bundle-theme", "#3355ff", ThemeLayout::default());
        s.name = "主题包".into();
        s.assets.push(ThemeAsset {
            id: "hero-bg".into(),
            kind: AssetKind::Image,
            path: "bg/hero.png".into(),
            sha256: Some(sha256_file(&src.join("assets/bg/hero.png")).unwrap()),
            bytes: Some(14),
        });
        s.background = ThemeBackground {
            light: Some(BackgroundLayer {
                asset: "hero-bg".into(),
                fit: mt_core::theme::BackgroundFit::Cover,
                opacity: 1.0,
                blur: 0.0,
                dim: 0.0,
            }),
            dark: None,
        };
        std::fs::write(src.join("theme.json"), s.to_json()).unwrap();
        let src_s = src.display().to_string();
        assert_eq!(run(&["assets".into(), src_s.clone()]), 0);
        let bundle = dir.join("bundle");
        assert_eq!(
            run(&[
                "bundle".into(),
                src_s.clone(),
                "--out".into(),
                bundle.display().to_string(),
            ]),
            0
        );
        assert!(bundle.join("theme.json").is_file());
        assert!(bundle.join("manifest.json").is_file());
        assert!(bundle.join("preview.png").is_file());
        assert!(bundle.join("assets/bg/hero.png").is_file());
        let imported = dir.join("imported");
        assert_eq!(
            run(&[
                "unbundle".into(),
                bundle.display().to_string(),
                "--out".into(),
                imported.display().to_string(),
            ]),
            0
        );
        assert!(imported.join("theme.json").is_file());
        assert!(imported.join("assets/bg/hero.png").is_file());
        let themes = dir.join("themes");
        assert_eq!(
            run(&[
                "apply".into(),
                bundle.display().to_string(),
                "--dir".into(),
                themes.display().to_string(),
            ]),
            0
        );
        assert!(themes.join("active.json").is_file());
        assert!(themes.join("assets/bundle-theme/bg/hero.png").is_file());
        // 缺资源时 apply 明确失败且不写 active.json
        let broken = dir.join("broken");
        std::fs::create_dir_all(broken.join("assets")).unwrap();
        std::fs::write(broken.join("theme.json"), s.to_json()).unwrap();
        let themes2 = dir.join("themes2");
        assert_eq!(
            run(&[
                "apply".into(),
                broken.display().to_string(),
                "--dir".into(),
                themes2.display().to_string(),
            ]),
            1
        );
        assert!(!themes2.join("active.json").exists());
        // 声明摘要/大小不符：apply 明确失败且不写 active.json
        let tampered = dir.join("tampered");
        std::fs::create_dir_all(tampered.join("assets/bg")).unwrap();
        std::fs::write(tampered.join("assets/bg/hero.png"), b"not-a-real-png").unwrap();
        let mut bad = s.clone();
        bad.assets[0].sha256 = Some("0".repeat(64));
        std::fs::write(tampered.join("theme.json"), bad.to_json()).unwrap();
        let themes3 = dir.join("themes3");
        assert_eq!(
            run(&[
                "apply".into(),
                tampered.display().to_string(),
                "--dir".into(),
                themes3.display().to_string(),
            ]),
            1
        );
        assert!(!themes3.join("active.json").exists());
        assert!(!themes3.join("assets/bundle-theme/bg/hero.png").exists());
        let tampered_bytes = dir.join("tampered-bytes");
        std::fs::create_dir_all(tampered_bytes.join("assets/bg")).unwrap();
        std::fs::write(tampered_bytes.join("assets/bg/hero.png"), b"not-a-real-png").unwrap();
        let mut bad_bytes = s.clone();
        bad_bytes.assets[0].bytes = Some(999);
        std::fs::write(tampered_bytes.join("theme.json"), bad_bytes.to_json()).unwrap();
        assert_eq!(
            run(&[
                "apply".into(),
                tampered_bytes.display().to_string(),
                "--dir".into(),
                themes3.display().to_string(),
            ]),
            1
        );
        assert!(!themes3.join("active.json").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn twelve_builtin_previews_match_screenshot_baselines() {
        let expected = [
            (
                "builtin-prototype",
                "f6eb95d2593f186becf8daaaaf7ecfcc916186c65c511c5ee6487c0542f7bfc2",
            ),
            (
                "builtin-apple",
                "09f6cfb0b67603bce5de116316ce6d8e672b13af05f6b10607309d520a8353d7",
            ),
            (
                "builtin-spotify",
                "4cdda26cd38d83e6a2e228ef42335ff3751b51807e7b6e570a689122e3aff0f1",
            ),
            (
                "builtin-news",
                "5ca36a9469a1ea5298f47429f115094ba0c96a5116cf53c0d23a9044045c17c2",
            ),
            (
                "builtin-plate",
                "e9a779fd8321b1ca979d37d62cc6efc36611c303d7358317cf93f0c709f14f45",
            ),
            (
                "builtin-console",
                "3c841872e7b3ef4f36efdbf75729dd536f7408de63817f85c08a667306198ef9",
            ),
            (
                "builtin-pack-liquid-glass",
                "3f64d508462b9c1602c38aa0c0e0cdcd7a63549ebdb40876f24d8d63ef08d2c7",
            ),
            (
                "builtin-pack-glass2",
                "a161b592f2cb931e5b9a2c6098ea16cc578fe984394aef1d171144b715869d5f",
            ),
            (
                "builtin-pack-minimal-maxi",
                "ae6766d9a99e0359df794f94e33fddabe86176a65f4a66cba45679b33b6888f2",
            ),
            (
                "builtin-pack-mono-tech",
                "73bb0862479326dee82cc3374d9d25efc762f6a50a1dabb1e7f03fb01d48caaa",
            ),
            (
                "builtin-pack-surveillance",
                "8050673e0b67b7169ccf70959762e4c40f613235a258c6221ad308a64662b1bb",
            ),
            (
                "builtin-pack-folia-poster",
                "ff36b0017b4e621723e5a8b3086dd4919857fc23ce0a556ac9146afa805ea9b3",
            ),
        ];
        let dir =
            std::env::temp_dir().join(format!("myt-theme-baseline-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        for preset in mytranscript::theme::builtin_presets() {
            let spec = preset.spec();
            let png = dir.join(format!("{}.png", preset.id));
            raster::write_package_preview(&spec, &png, &|_| None).unwrap();
            let actual = sha256_file(&png).unwrap();
            let want = expected
                .iter()
                .find(|(id, _)| *id == preset.id)
                .map(|(_, h)| *h)
                .expect("baseline for preset");
            assert_eq!(actual, want, "{} 预览基线漂移", preset.id);
        }
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn bundle_many_writes_multi_theme_package() {
        let dir = std::env::temp_dir().join(format!("myt-theme-many-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let a = dir.join("a.json");
        let b = dir.join("b.json");
        std::fs::write(
            &a,
            spec("theme-a", "#112233", ThemeLayout::default()).to_json(),
        )
        .unwrap();
        std::fs::write(
            &b,
            spec("theme-b", "#445566", ThemeLayout::default()).to_json(),
        )
        .unwrap();
        let out = dir.join("bundle");
        assert_eq!(
            run(&[
                "bundle".into(),
                a.display().to_string(),
                b.display().to_string(),
                "--out".into(),
                out.display().to_string(),
            ]),
            0
        );
        assert!(out.join("manifest.json").is_file());
        assert!(out.join("theme-a/theme.json").is_file());
        assert!(out.join("theme-a/preview.png").is_file());
        assert!(out.join("theme-b/theme.json").is_file());
        assert!(out.join("theme-b/preview.png").is_file());
        let manifest: Value =
            serde_json::from_str(&std::fs::read_to_string(out.join("manifest.json")).unwrap())
                .unwrap();
        assert_eq!(manifest["kind"], "multi-theme");
        assert_eq!(manifest["themes"].as_array().unwrap().len(), 2);
        let _ = std::fs::remove_dir_all(&dir);
    }
}
