#!/usr/bin/env node
// 分层体检（桌面端）：pages / settings / player 属于界面与交互层，
// 禁止直接文件 IO、起线程、发网络、直接写存档；这些动作必须收口到 app / services / store。
// 另含 hover 体检：src 里（除 motion.rs 工厂自身）禁止 GPUI 原生 .hover(|…) —— hover 必须走
// motion.hover_wash / hover_fade / hover_color / hover_lerp，才有统一 180ms 曲线与探针。
//
// 口径：
// - 分层规则扫描 src/pages/**、src/settings/**、src/player/** 下的 .rs；
// - hover 规则扫描 src/** 下的 .rs（豁免 src/motion.rs）；
// - 跳过注释、字符串/字符字面量与 #[cfg(test)] 块（测试允许自建 fs/线程）；
// - 命中 std::fs::、std::process::Command、thread::spawn、task::spawn、ureq::、std::net::、reqwest::、
//   store::save( / store::study_save( 即失败；
// - 命中 .hover(|…) / .hover(move |…) 即失败。
//
// 用法：node tools/arch-audit.mjs [--json]

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative, sep } from "node:path";

const ROOT = process.cwd();
const DIRS = ["src/pages", "src/settings", "src/player"];
const SRC = join(ROOT, "src");
const asJson = process.argv.includes("--json");

const files = [];
for (const dir of DIRS) {
  const abs = join(ROOT, dir);
  (function walk(d) {
    for (const name of readdirSync(d)) {
      const p = join(d, name);
      if (statSync(p).isDirectory()) walk(p);
      else if (name.endsWith(".rs")) files.push(p);
    }
  })(abs);
}

// 把注释 / 字符串 / 字符字面量抹成空格（保留换行和位置），避免示例与花括号干扰。
function blankCode(text) {
  const out = text.split("");
  const n = text.length;
  const blank = (i) => {
    if (out[i] !== "\n" && out[i] !== "\r") out[i] = " ";
  };
  let i = 0;
  let block = 0;
  while (i < n) {
    const c = text[i];
    const next = text[i + 1];
    if (block > 0) {
      if (c === "/" && next === "*") {
        block++;
        blank(i);
        blank(i + 1);
        i += 2;
      } else if (c === "*" && next === "/") {
        block--;
        blank(i);
        blank(i + 1);
        i += 2;
      } else {
        blank(i);
        i++;
      }
      continue;
    }
    if (c === "/" && next === "/") {
      while (i < n && text[i] !== "\n") {
        blank(i);
        i++;
      }
      continue;
    }
    if (c === "/" && next === "*") {
      block = 1;
      blank(i);
      blank(i + 1);
      i += 2;
      continue;
    }
    // raw 字符串：r"..." / r#"..."# / br#"..."#
    let rawStart = -1;
    if (c === "r") rawStart = i;
    else if (c === "b" && next === "r") rawStart = i + 1;
    if (rawStart >= 0) {
      const prev = i > 0 ? text[i - 1] : "";
      if (!/[A-Za-z0-9_]/.test(prev)) {
        let k = rawStart + 1;
        let hashes = 0;
        while (text[k] === "#") {
          hashes++;
          k++;
        }
        if (text[k] === '"') {
          const close = '"' + "#".repeat(hashes);
          const start = i;
          i = k + 1;
          while (i < n && !text.startsWith(close, i)) i++;
          if (i < n) i += close.length;
          for (let q = start; q < i; q++) blank(q);
          continue;
        }
      }
    }
    if (c === '"') {
      const start = i;
      i++;
      while (i < n) {
        if (text[i] === "\\") {
          i += 2;
          continue;
        }
        if (text[i] === '"') {
          i++;
          break;
        }
        i++;
      }
      for (let q = start; q < i; q++) blank(q);
      continue;
    }
    if (c === "'") {
      if (text[i + 1] === "\\") {
        let k = i + 2;
        while (k < n && k < i + 12 && text[k] !== "'") k++;
        if (text[k] === "'") {
          for (let q = i; q <= k; q++) blank(q);
          i = k + 1;
          continue;
        }
      } else if (text[i + 2] === "'") {
        blank(i);
        blank(i + 1);
        blank(i + 2);
        i += 3;
        continue;
      }
    }
    i++;
  }
  return out.join("");
}

function testRanges(code) {
  const ranges = [];
  const re = /#\s*\[\s*cfg\s*\(\s*test\s*\)\s*\]/g;
  let m;
  while ((m = re.exec(code))) {
    let j = m.index + m[0].length;
    const skipWs = () => {
      while (j < code.length && /\s/.test(code[j])) j++;
    };
    skipWs();
    while (code[j] === "#" && code[j + 1] === "[") {
      let d = 0;
      while (j < code.length) {
        if (code[j] === "[") d++;
        else if (code[j] === "]") {
          d--;
          if (d === 0) {
            j++;
            break;
          }
        }
        j++;
      }
      skipWs();
    }
    while (j < code.length && code[j] !== "{" && code[j] !== ";") j++;
    if (code[j] === ";") {
      ranges.push([m.index, j + 1]);
      continue;
    }
    let d = 0;
    let k = j;
    for (; k < code.length; k++) {
      if (code[k] === "{") d++;
      else if (code[k] === "}") {
        d--;
        if (d === 0) {
          k++;
          break;
        }
      }
    }
    ranges.push([m.index, k]);
  }
  return ranges;
}

const BANNED_RE =
  /\bstd::fs::|\bstd::process::Command\b|\bthread::spawn\b|\btask::spawn\b|\bureq::|\bstd::net::|\breqwest::|\bstore::(?:study_)?save\s*\(/g;
// GPUI 原生 hover：`.hover(|s| …)` 或 `.hover(move |s| …)`；`motion.hover(…)` 是 Motion API，不在此列。
const HOVER_RE = /\.hover\s*\(\s*(?:move\s+)?\|/g;

let scanned = 0;
const violations = [];
for (const file of files) {
  scanned++;
  const rel = relative(ROOT, file).split(sep).join("/");
  const text = readFileSync(file, "utf8");
  const code = blankCode(text);
  const ranges = testRanges(code);
  const inTest = (pos) => ranges.some(([a, b]) => pos >= a && pos < b);
  const lineStarts = [0];
  for (let i = 0; i < text.length; i++) {
    if (text[i] === "\n") lineStarts.push(i + 1);
  }
  const lineOf = (pos) => {
    let lo = 0;
    let hi = lineStarts.length - 1;
    while (lo < hi) {
      const mid = Math.ceil((lo + hi) / 2);
      if (lineStarts[mid] <= pos) lo = mid;
      else hi = mid - 1;
    }
    return lo + 1;
  };
  let m;
  BANNED_RE.lastIndex = 0;
  while ((m = BANNED_RE.exec(code))) {
    if (inTest(m.index)) continue;
    const line = lineOf(m.index);
    const snippet = text.split(/\r?\n/)[line - 1].trim();
    violations.push({ file: rel, line, text: snippet });
  }
}

// hover 体检：扫 src 全域（除 motion.rs），与分层规则共用 blankCode/testRanges 口径。
const srcFiles = [];
(function walkSrc(dir) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) walkSrc(p);
    else if (name.endsWith(".rs")) srcFiles.push(p);
  }
})(SRC);

let hoverScanned = 0;
const hoverViolations = [];
for (const file of srcFiles) {
  const rel = relative(SRC, file).split(sep).join("/");
  if (rel === "motion.rs") continue;
  hoverScanned++;
  const text = readFileSync(file, "utf8");
  const code = blankCode(text);
  const ranges = testRanges(code);
  const inTest = (pos) => ranges.some(([a, b]) => pos >= a && pos < b);
  const lineStarts = [0];
  for (let i = 0; i < text.length; i++) {
    if (text[i] === "\n") lineStarts.push(i + 1);
  }
  const lineOf = (pos) => {
    let lo = 0;
    let hi = lineStarts.length - 1;
    while (lo < hi) {
      const mid = Math.ceil((lo + hi) / 2);
      if (lineStarts[mid] <= pos) lo = mid;
      else hi = mid - 1;
    }
    return lo + 1;
  };
  let m;
  const re = new RegExp(HOVER_RE.source, "g");
  while ((m = re.exec(code))) {
    if (inTest(m.index)) continue;
    const line = lineOf(m.index);
    const snippet = text.split(/\r?\n/)[line - 1].trim();
    hoverViolations.push({ file: `src/${rel}`, line, text: snippet });
  }
}

const allViolations = [
  ...violations.map((v) => ({ kind: "layer", ...v })),
  ...hoverViolations.map((v) => ({ kind: "hover", ...v })),
];

if (asJson) {
  console.log(JSON.stringify({ scanned, hoverScanned, violations, hoverViolations }, null, 2));
} else if (allViolations.length === 0) {
  console.log(
    `arch-audit: 通过（界面层 ${scanned} 个文件：越界 0 处；hover 体检 ${hoverScanned} 个文件：原生 .hover() 0 处）`,
  );
} else {
  for (const v of violations) {
    console.error(`  [分层] ${v.file}:${v.line}: ${v.text}`);
  }
  for (const v of hoverViolations) {
    console.error(`  [hover] ${v.file}:${v.line}: ${v.text}`);
  }
  console.error(
    `arch-audit: 失败（分层越界 ${violations.length} 处，应收口到 app/services/store；原生 .hover() ${hoverViolations.length} 处，应改用 motion.hover_wash / hover_fade / hover_lerp）`,
  );
}
process.exit(allViolations.length === 0 ? 0 : 1);