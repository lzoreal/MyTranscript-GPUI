// 审计脚本共用的小工具：收集 .rs、抹掉注释/字符串、识别 #[cfg(test)] 区间、按位置换算行号。
// 只服务于 tools/*-audit.mjs，不参与运行时。
import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";

export function walkRs(dir, out = []) {
  let entries;
  try {
    entries = readdirSync(dir);
  } catch {
    return out;
  }
  for (const name of entries) {
    const p = join(dir, name);
    if (name === "target" || name === "node_modules") continue;
    if (statSync(p).isDirectory()) walkRs(p, out);
    else if (name.endsWith(".rs")) out.push(p);
  }
  return out;
}

// 把注释 / 字符串 / 字符字面量抹成空格（保留换行和字符位置），避免示例与花括号干扰。
export function blankCode(text) {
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

// 返回所有 #[cfg(test)] 标注的模块/函数在 code（已 blankCode）里的 [start, end) 区间。
export function testRanges(code) {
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

export function lineIndex(text) {
  const lineStarts = [0];
  for (let i = 0; i < text.length; i++) {
    if (text[i] === "\n") lineStarts.push(i + 1);
  }
  const lines = text.split(/\r?\n/);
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
  return { lineOf, lines };
}

export function readRs(file) {
  const text = readFileSync(file, "utf8");
  const code = blankCode(text);
  const ranges = testRanges(code);
  const inTest = (pos) => ranges.some(([a, b]) => pos >= a && pos < b);
  return { text, code, ranges, inTest, ...lineIndex(text) };
}

// `// state-ok: 理由` 写在声明行或前两行即视为登记豁免（只给 state-audit 用）。
export function hasStateOk(lines, line) {
  for (let k = Math.max(0, line - 3); k <= line - 1; k++) {
    if ((lines[k] ?? "").includes("state-ok:")) return true;
  }
  return false;
}