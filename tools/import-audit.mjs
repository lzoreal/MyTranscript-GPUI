#!/usr/bin/env node
// 导入体检：找出「已经通过 `use super::*` 拿到、却又显式写了一遍」的名字。
//
// 为什么需要它：拆文件后子模块普遍写 `use super::*;`，父模块又把符号 re-export 出去，
// 于是同一行里既有显式导入又不缺。自动删脚本（按编译器 unused 警告删）会把「提供者」
// 和「使用者」一起删掉，42 个文件连锁断链过一次。这个工具不做删除，只按符号来源分类：
//   glob    —— 父模块已经提供（可安全删除显式那行）
//   needed  —— 只能由显式这行提供（删了必断）
//
// 用法：node tools/import-audit.mjs [--strict]
//   --strict：把 glob 类也按错误处理（CI 里用，平时只看报告）

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, dirname, relative, sep } from "node:path";

const ROOT = process.cwd();
const SRC = join(ROOT, "src");
const strict = process.argv.includes("--strict");

const files = [];
(function walk(dir) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) walk(p);
    else if (name.endsWith(".rs")) files.push(p);
  }
})(SRC);

// 收集一个文件里所有 `use` 语句绑定的名字，以及它定义/声明的项名。
function analyze(path) {
  const text = readFileSync(path, "utf8");
  const lines = text.split("\n");
  const uses = []; // { line, names: [..], raw }
  const items = new Set();
  const globs = [];

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const trimmed = line.trim();

    if (/^use\s/.test(trimmed) || /^pub(\([^)]*\))?\s+use\s/.test(trimmed)) {
      let raw = trimmed;
      let j = i;
      const open = (raw.match(/\{/g) || []).length;
      const close = (raw.match(/\}/g) || []).length;
      if (open > close) {
        while (j + 1 < lines.length && (raw.match(/\{/g) || []).length > (raw.match(/\}/g) || []).length) {
          j++;
          raw += " " + lines[j].trim();
        }
      }
      if (/::\*\s*;?$/.test(raw) || /::\*\};?$/.test(raw)) {
        globs.push(raw);
      }
      const m = raw.match(/\{([\s\S]*)\}/);
      const names = [];
      if (m) {
        for (const part of m[1].split(",")) {
          const p = part.trim();
          if (!p || p === "self") continue;
          names.push(p.split(" as ").pop().trim());
        }
      } else {
        const tail = raw.replace(/;$/, "").split("::").pop().trim();
        if (tail && tail !== "*") names.push(tail);
      }
      uses.push({ line: i + 1, names, raw });
      i = j;
      continue;
    }

    const item = trimmed.match(/^(?:pub(?:\([^)]*\))?\s+)?(?:fn|struct|enum|const|static|type|trait|mod)\s+([A-Za-z_][A-Za-z0-9_]*)/);
    if (item) items.add(item[1]);
  }
  return { uses, items, globs };
}

const cache = new Map();
function info(path) {
  if (!cache.has(path)) cache.set(path, analyze(path));
  return cache.get(path);
}

// 模块文件 → 父模块文件（mod.rs / lib.rs 语义）。
function parentModule(path) {
  const rel = relative(SRC, path);
  const parts = rel.split(sep);
  const file = parts.pop();
  const dir = parts.join(sep);
  const stem = file.replace(/\.rs$/, "");
  const modFile = (d) => (d ? join(SRC, d, "mod.rs") : join(SRC, "mod.rs"));

  if (stem === "mod") return modFile(dirname(join(SRC, dir, "mod.rs")).replace(SRC + sep, "").replace(SRC, ""));
  // a/b/c.rs 的父是 a/b/mod.rs（或 a/b.rs 里声明的内联模块，这里只处理目录形式）
  const candidate = modFile(dir);
  try {
    statSync(candidate);
    return candidate;
  } catch {
    // a.rs 的父是 src/mod.rs 或 src/lib.rs
    return join(SRC, "mod.rs");
  }
}

// 一个模块「对外提供」的名字：自己 use 进来的 + 自己声明的项 + 自己的 glob 展开（一层足够）。
function provided(path, depth = 0) {
  const { uses, items, globs } = info(path);
  const set = new Set(items);
  for (const u of uses) for (const n of u.names) set.add(n);
  if (depth < 2) {
    for (const g of globs) {
      const p = parentModule(path);
      if (p !== path) for (const n of provided(p, depth + 1)) set.add(n);
    }
  }
  return set;
}

const rows = [];
for (const f of files) {
  const { uses, globs } = info(f);
  if (!globs.length) continue;
  const parent = parentModule(f);
  let fromParent;
  try {
    fromParent = provided(parent);
  } catch {
    continue;
  }
  for (const u of uses) {
    if (/::\*/.test(u.raw)) continue;
    for (const n of u.names) {
      rows.push({ file: relative(ROOT, f), line: u.line, name: n, kind: fromParent.has(n) ? "glob" : "needed" });
    }
  }
}

const glob = rows.filter((r) => r.kind === "glob");
const needed = rows.filter((r) => r.kind === "needed");

console.log(`扫描 ${files.length} 个文件：glob 可删 ${glob.length} 条，必须保留 ${needed.length} 条\n`);
const byFile = new Map();
for (const r of glob) {
  if (!byFile.has(r.file)) byFile.set(r.file, []);
  byFile.get(r.file).push(r);
}
for (const [file, rs] of [...byFile.entries()].sort((a, b) => b[1].length - a[1].length)) {
  console.log(`${file}  ${rs.length}`);
  for (const r of rs.slice(0, 6)) console.log(`  ${r.line}: ${r.name}`);
  if (rs.length > 6) console.log(`  … 另 ${rs.length - 6} 条`);
}

if (needed.length) {
  console.log("\n这些名字只能由显式那行提供（删了就断）：");
  for (const r of needed.slice(0, 12)) console.log(`  ${r.file}:${r.line} ${r.name}`);
  if (needed.length > 12) console.log(`  … 另 ${needed.length - 12} 条`);
}

if (strict) process.exit(glob.length ? 1 : 0);