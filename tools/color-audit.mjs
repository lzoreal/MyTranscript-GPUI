#!/usr/bin/env node
// 颜色体检：生产代码里禁止出现裸十六进制颜色字面量，固定色只能收口在 `src/theme/`。
//
// 口径：
// - 扫描 `src/**/*.rs`，豁免 `src/theme.rs` 与 `src/theme/**`（色板/令牌定义区）；
// - 跳过注释、字符串/字符字面量里的示例；
// - 跳过 `#[cfg(test)]` 标注的测试模块/函数（测试 fixture 允许自带颜色）；
// - 命中 `rgb/rgba/hsl/hsla/color(0x…)` 与 `Color::hex(0x…)` 一类写法即失败 exit 1。
//
// 用法：node tools/color-audit.mjs [--json]

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative, sep } from "node:path";

const ROOT = process.cwd();
const SRC = join(ROOT, "src");
const asJson = process.argv.includes("--json");

const files = [];
(function walk(dir) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) walk(p);
    else if (name.endsWith(".rs")) files.push(p);
  }
})(SRC);

// 把注释 / 字符串 / 字符字面量抹成空格（保留换行和字符位置），避免示例与花括号干扰。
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

const COLOR_RE =
  /\b(?:rgb|rgba|hsl|hsla|color)\s*\(\s*0x[0-9a-fA-F_]+|\b(?:Color|Rgba|Hsla)::(?:hex|from_hex|from_rgba|from_rgb)\s*\(\s*0x[0-9a-fA-F_]+/g;

let scanned = 0;
const violations = [];
for (const file of files) {
  const rel = relative(SRC, file).split(sep).join("/");
  if (rel === "theme.rs" || rel.startsWith("theme/")) continue;
  scanned++;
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
  const re = new RegExp(COLOR_RE.source, "g");
  while ((m = re.exec(code))) {
    if (inTest(m.index)) continue;
    const line = lineOf(m.index);
    const snippet = text.split(/\r?\n/)[line - 1].trim();
    violations.push({ file: rel, line, text: snippet });
  }
}

if (asJson) {
  console.log(JSON.stringify({ scanned, violations }, null, 2));
} else if (violations.length === 0) {
  console.log(`color-audit: 通过（扫描 ${scanned} 个文件，生产代码裸色值 0 处）`);
} else {
  console.error(
    `color-audit: 发现 ${violations.length} 处生产代码裸色值（应改为 theme::tokens 或 Palette 语义键）：`,
  );
  for (const v of violations) {
    console.error(`  src/${v.file}:${v.line}: ${v.text}`);
  }
}
process.exit(violations.length === 0 ? 0 : 1);