#!/usr/bin/env node
// 导入体检：找出「已经通过 `use super::*` 拿到、却又显式写了一遍」的名字。
//
// 为什么需要它：拆文件后子模块普遍写 `use super::*;`，父模块又把符号 re-export 出去，
// 于是同一行里既有显式导入又不缺。自动删脚本（按编译器 unused 警告删）会把「提供者」
// 和「使用者」一起删掉，42 个文件连锁断链过一次。这个工具不做删除，只按符号来源分类：
//   glob    —— 自己 `use super::*` 且父模块已提供，可安全删
//   needed  —— 只能由显式这行提供，删了必断
//   shared  —— 本文件是「提供者」：自己的子模块靠 `use super::*` 从它取符号，
//              删了会连锁断链（删之前先把子模块的依赖搬走）
//
// 用法：node tools/import-audit.mjs [--strict] [--json]
//   --strict：glob 非零即退出码 1（CI 用）
//   --json  ：只吐机器可读清单（清理脚本消费）

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, dirname, relative, sep } from "node:path";

const ROOT = process.cwd();
const SRC = join(ROOT, "src");
const strict = process.argv.includes("--strict");
const asJson = process.argv.includes("--json");

const files = [];
(function walk(dir) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) walk(p);
    else if (name.endsWith(".rs")) files.push(p);
  }
})(SRC);

// 收集一个文件里所有 `use` 语句绑定的名字、它定义/声明的项名、是否 `use super::*`。
function analyze(path) {
  const text = readFileSync(path, "utf8");
  const lines = text.split("\n");
  const uses = []; // { line, names: [..], raw }
  const items = new Set();
  let superGlob = false;

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    const trimmed = line.trim();

    if (/^(pub(\([^)]*\))?\s+)?use\s/.test(trimmed)) {
      let raw = trimmed;
      let j = i;
      // 拼接跨行 use，直到花括号平衡
      while (
        j + 1 < lines.length &&
        (raw.match(/\{/g) || []).length > (raw.match(/\}/g) || []).length
      ) {
        j++;
        raw += " " + lines[j].trim();
      }
      // 只认「super::*」形式的 glob：`use gpui::prelude::*` 不是父模块提供面。
      // 还要求这一行**顶格**：`#[cfg(test)] mod tests { use super::*; }` 里的 glob 属于
      // 测试子模块，把它算进来会把整份文件的显式导入都误判成「可删」（曾经这样误报 4 条）。
      if (/^use\s+(super::)+\*\s*;?$/.test(raw) && !/^\s/.test(line)) superGlob = true;

      const m = raw.match(/\{([\s\S]*)\}/);
      const names = [];
      if (m) {
        for (const part of m[1].split(",")) {
          const p = part.trim();
          if (!p || p === "self") continue;
          const [orig, alias] = p.split(" as ").map((s) => s.trim());
          // `use std::io::Read as _;` 是「只引入 trait 实现」的写法，不占名字
          if (alias === "_") continue;
          names.push(alias || orig);
        }
      } else {
        const tail = raw.replace(/;\s*$/, "").split("::").pop().trim();
        const [orig, alias] = tail.split(" as ").map((s) => s.trim());
        if (alias === "*" || alias === "_") continue;
        const name = (alias || orig).trim();
        if (name && name !== "*") names.push(name);
      }
      uses.push({ line: i + 1, names, raw });
      i = j;
      continue;
    }

    const item = trimmed.match(
      /^(?:pub(?:\([^)]*\))?\s+)?(?:fn|struct|enum|const|static|type|trait|mod|union)\s+([A-Za-z_][A-Za-z0-9_]*)/
    );
    if (item) items.add(item[1]);
  }
  return { uses, items, superGlob };
}

const cache = new Map();
function info(path) {
  if (!cache.has(path)) cache.set(path, analyze(path));
  return cache.get(path);
}

// 模块文件 → 父模块文件。Rust 2018 两种形态：`a/b.rs` + `a/b/`，或 `a/b/mod.rs`。
function parentModule(path) {
  const rel = relative(SRC, path).split(sep);
  const file = rel.pop();
  const stem = file.replace(/\.rs$/, "");
  const dir = rel.join(sep);

  if (stem === "mod") {
    // a/b/mod.rs 的父是 a/mod.rs（根则是 src/mod.rs）
    const up = dir.split(sep).slice(0, -1).join(sep);
    return up ? join(SRC, up, "mod.rs") : join(SRC, "mod.rs");
  }
  // a/b/c.rs 的父：a/b.rs 优先，其次 a/b/mod.rs
  const sibling = dir ? join(SRC, dir + ".rs") : null;
  if (sibling) {
    try {
      statSync(sibling);
      return sibling;
    } catch {}
  }
  const modFile = dir ? join(SRC, dir, "mod.rs") : join(SRC, "mod.rs");
  try {
    statSync(modFile);
    return modFile;
  } catch {
    return join(SRC, "mod.rs");
  }
}

// 一个模块「对外提供」的名字：自己声明的项 + 自己 use 进来的名字 + 自己 super glob 展开。
function provided(path, seen = new Set()) {
  if (seen.has(path)) return new Set();
  seen.add(path);
  const { uses, items, superGlob } = info(path);
  const set = new Set(items);
  for (const u of uses) for (const n of u.names) set.add(n);
  if (superGlob) {
    const p = parentModule(path);
    if (p !== path) for (const n of provided(p, seen)) set.add(n);
  }
  return set;
}

// 有没有子模块靠 `use super::*` 从 path 取符号：有的话 path 是「提供者」，它的 use 不能动。
const dependents = new Map(); // providerPath -> 子模块数
for (const f of files) {
  if (!info(f).superGlob) continue;
  const p = parentModule(f);
  dependents.set(p, (dependents.get(p) || 0) + 1);
}

const rows = [];
for (const f of files) {
  const { uses, superGlob } = info(f);
  if (!superGlob) continue; // 自己不靠父模块 glob，显式导入都是必要的
  const parent = parentModule(f);
  let fromParent;
  try {
    fromParent = provided(parent);
  } catch {
    continue;
  }
  const provider = (dependents.get(f) || 0) > 0;
  for (const u of uses) {
    if (/^use\s+(super::)+\*/.test(u.raw)) continue;
    for (const n of u.names) {
      const kind = provider ? "shared" : fromParent.has(n) ? "glob" : "needed";
      rows.push({ file: relative(ROOT, f), line: u.line, name: n, kind });
    }
  }
}

const glob = rows.filter((r) => r.kind === "glob");
const needed = rows.filter((r) => r.kind === "needed");
const shared = rows.filter((r) => r.kind === "shared");

if (asJson) {
  console.log(
    JSON.stringify({
      scanned: files.length,
      glob,
      needed: needed.length,
      shared: shared.length,
      providerFiles: [...new Set(shared.map((r) => r.file))].map((f) => f.replace(/\\/g, "/")),
    })
  );
  if (strict) process.exit(glob.length ? 1 : 0);
  process.exit(0);
}

console.log(
  `扫描 ${files.length} 个文件：glob 可删 ${glob.length} 条，必须保留 ${needed.length} 条，` +
    `提供者保护 ${shared.length} 条\n`
);
const byFile = new Map();
for (const r of glob) {
  if (!byFile.has(r.file)) byFile.set(r.file, []);
  byFile.get(r.file).push(r);
}
for (const [file, rs] of [...byFile.entries()].sort((a, b) => b[1].length - a[1].length)) {
  console.log(`${file}  ${rs.length}`);
  for (const r of rs.slice(0, 8)) console.log(`  ${r.line}: ${r.name}`);
  if (rs.length > 8) console.log(`  … 另 ${rs.length - 8} 条`);
}

if (needed.length) {
  console.log("\n这些名字只能由显式那行提供（删了就断）：");
  for (const r of needed.slice(0, 10)) console.log(`  ${r.file}:${r.line} ${r.name}`);
  if (needed.length > 10) console.log(`  … 另 ${needed.length - 10} 条`);
}

if (shared.length) {
  console.log("\n这些文件是提供者（子模块靠 super::* 取符号），暂不删：");
  const byProv = new Map();
  for (const r of shared) byProv.set(r.file, (byProv.get(r.file) || 0) + 1);
  for (const [file, n] of [...byProv.entries()].sort((a, b) => b[1] - a[1]).slice(0, 10)) {
    console.log(`  ${file}  ${n}`);
  }
}

if (strict) process.exit(glob.length ? 1 : 0);