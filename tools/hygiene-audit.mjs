#!/usr/bin/env node
// 仓库根卫生体检：根目录只允许「工程入口 + 源码/资源目录」，一次性脚本、截图、日志、临时文件一律留在 out/。
// 口径：白名单外的根级条目即失败；根级出现图片/日志/脚本/压缩包/临时后缀也失败。
//
// 用法：node tools/hygiene-audit.mjs [--json]

import { readdirSync } from "node:fs";

const ROOT = process.cwd();
const asJson = process.argv.includes("--json");

// 目录白名单（.git / target / out 等生成目录也在此列，保持显式）
const ALLOWED_DIRS = new Set([
  ".cargo",
  ".edgeprof",
  ".git",
  ".github",
  "android",
  "assets",
  "crates",
  "data",
  "docs",
  "media",
  "out",
  "scripts",
  "shots",
  "src",
  "target",
  "tools",
  "vendor", // 本地 vendored rquickjs-sys（离线构建依赖）
]);
// 文件白名单（工程入口/配置；AGENTS.md 是唯一根文档）
const ALLOWED_FILES = new Set([
  ".editorconfig",
  ".gitattributes",
  ".gitignore",
  "AGENTS.md",
  "GLOSSARY.md", // 项目术语表（长期文档）
  "year_end_apple_cache.json", // 年度榜单脚本的本地构建缓存（已在 .gitignore）
  "build.rs",
  "Cargo.lock",
  "Cargo.toml",
  "rust-toolchain.toml",
  "rustfmt.toml",
]);
const BANNED_EXT_RE = /\.(png|jpe?g|webp|gif|bmp|log|py|ps1|sh|bat|cmd|zip|tar|gz|7z|csv|txt|bak|tmp|orig|swp)$/i;

const violations = [];
for (const entry of readdirSync(ROOT, { withFileTypes: true })) {
  const name = entry.name;
  if (entry.isDirectory()) {
    if (!ALLOWED_DIRS.has(name)) {
      violations.push({ entry: `${name}/`, why: "根目录不该有该目录（一次性产物请放 out/）" });
    }
  } else {
    if (!ALLOWED_FILES.has(name)) {
      violations.push({
        entry: name,
        why: BANNED_EXT_RE.test(name)
          ? "根目录不放图片/日志/脚本/压缩包/临时文件"
          : "未登记的根文件（如确需保留请加进 tools/hygiene-audit.mjs 白名单）",
      });
    }
  }
}

if (asJson) {
  console.log(JSON.stringify({ violations }, null, 2));
} else if (violations.length === 0) {
  console.log("hygiene-audit: 通过（仓库根仅白名单条目）");
} else {
  console.error(`hygiene-audit: 发现 ${violations.length} 处根目录杂物：`);
  for (const v of violations) console.error(`  ${v.entry}  → ${v.why}`);
}
process.exit(violations.length === 0 ? 0 : 1);