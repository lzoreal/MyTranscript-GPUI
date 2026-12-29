//! `theme` —— 主题文件工具：输出 JSON Schema、校验、解析。
//!
//! 用法：
//!   theme schema
//!   theme validate <theme.json>
//!   theme resolve <theme.json> [--mode light|dark]
//!
//! 输出 JSON 到 stdout，退出码 0=通过 / 1=校验失败 / 2=用法错误。

use mt_core::theme::{ThemeMode, ThemeSpec, json_schema};
use serde_json::{Value, json};
use std::io::Write;

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    std::process::exit(run(&args));
}

fn run(args: &[String]) -> i32 {
    match args.first().map(String::as_str) {
        Some("schema") => emit(&json_schema()),
        Some("validate") => match args.get(1) {
            Some(path) => validate(path),
            None => usage(),
        },
        Some("resolve") => match args.get(1) {
            Some(path) => match parse_mode(&args[2..]) {
                Ok(mode) => resolve(path, mode),
                Err(message) => fail_usage(&message),
            },
            None => usage(),
        },
        Some("help" | "-h" | "--help") => {
            say(
                "用法：\n  theme schema\n  theme validate <theme.json>\n  theme resolve <theme.json> [--mode light|dark]",
            );
            0
        }
        Some(other) => fail_usage(&format!("未知子命令：{other}")),
        None => usage(),
    }
}

fn parse_mode(rest: &[String]) -> Result<ThemeMode, String> {
    let mut mode = ThemeMode::Light;
    let mut i = 0;
    while i < rest.len() {
        let arg = &rest[i];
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
    Ok(mode)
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

fn resolve(path: &str, mode: ThemeMode) -> i32 {
    let spec = match load(path) {
        Ok(spec) => spec,
        Err(issues) => {
            let _ = emit(&json!({ "ok": false, "issues": issues }));
            return 1;
        }
    };
    match spec.resolve(mode) {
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

fn load(path: &str) -> Result<ThemeSpec, Vec<mt_core::theme::Issue>> {
    let text = std::fs::read_to_string(path).map_err(|e| {
        vec![mt_core::theme::Issue::error(
            "",
            format!("读取 {path} 失败：{e}"),
        )]
    })?;
    ThemeSpec::parse(&text).map_err(|e| e.issues)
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
    let _ = writeln!(
        std::io::stderr(),
        "用法：\n  theme schema\n  theme validate <theme.json>\n  theme resolve <theme.json> [--mode light|dark]"
    );
    2
}
