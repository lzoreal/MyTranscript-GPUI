#!/usr/bin/env node
// 动效静态契约体检（确定性规则，零设备依赖，进 tools/verify.ps1）：
//
// GPUI（src/**/*.rs，豁免 src/motion.rs）：
// - Animation::new(...) 的时长必须经 motion::anim_dur(...)，保证 reduced-motion 能压到 1ms；
// - with_spring(...) 的弹簧必须来自 motion::spring(...)，禁止裸 SpringAnimation::new / SpringConfig::new。
//   （hover 禁原生 .hover() 已在 arch-audit.mjs，不重复。）
//
// Android（android/app/src/main/java/com/myt/cover/**/*.kt）：
// - tween(...) 的 durationMillis 必须取 Motion.* token（禁止裸数字/任意表达式）；
// - spring(...) 只能出现在 token 定义文件（ui/Motion.kt、ui/motion/MatterMotion.kt）；
// - 缓动曲线 CubicBezierEasing(...) / LinearEasing / FastOutSlowInEasing 等只能收口在 ui/Motion.kt；
// - rememberInfiniteTransition / infiniteRepeatable 必须位于动效开关（Motion.enabled、
//   LocalExpressiveMotion、LocalExpressiveMatter、exMicroMotionOn、motionOn/matterOn 等）的 if 分支内。
//
// 口径：跳过注释与字符串；Kotlin import 行不参与匹配；不扫测试源码（android/app/src/test）。
//
// 用法：node tools/motion-audit.mjs [--json]

import { readdirSync, readFileSync, statSync } from "node:fs";
import { join, relative, sep } from "node:path";
import { readRs, walkRs } from "./rs-scan.mjs";

const ROOT = process.cwd();
const asJson = process.argv.includes("--json");

const violations = [];
const stats = { gpui: 0, android: 0 };

function addViolation(rule, file, line, text, hint) {
  violations.push({ rule, file, line, text, hint });
}

// 从 `open`（指向 '('）开始取配对括号内的文本，返回 { body, end }；end 指向 ')' 之后。
function readParenBody(code, open) {
  let depth = 0;
  let j = open;
  for (; j < code.length; j++) {
    const ch = code[j];
    if (ch === "(") depth++;
    else if (ch === ")") {
      depth--;
      if (depth === 0) {
        return { body: code.slice(open + 1, j), end: j + 1 };
      }
    }
  }
  return { body: code.slice(open + 1), end: code.length };
}

// 列出 code 里所有 `<name>(...)` 调用：{ start, open, body, end }。
function findCalls(code, re) {
  const calls = [];
  let m;
  const r = new RegExp(re.source, re.flags.includes("g") ? re.flags : `${re.flags}g`);
  while ((m = r.exec(code))) {
    const open = m.index + m[0].lastIndexOf("(");
    const { body, end } = readParenBody(code, open);
    calls.push({ start: m.index, open, body, end });
    r.lastIndex = m.index + m[0].length;
  }
  return calls;
}

// 顶层逗号切分（忽略嵌套括号/方括号/花括号内的逗号）。
function splitTopLevelArgs(body) {
  const parts = [];
  let depth = 0;
  let cur = "";
  for (const ch of body) {
    if (ch === "(" || ch === "[" || ch === "{") depth++;
    else if (ch === ")" || ch === "]" || ch === "}") depth--;
    if (ch === "," && depth === 0) {
      parts.push(cur);
      cur = "";
      continue;
    }
    cur += ch;
  }
  if (cur.trim() !== "" || parts.length > 0) parts.push(cur);
  return parts;
}

// ============================== GPUI ==============================

const SRC = join(ROOT, "src");
const gpuiFiles = walkRs(SRC);
for (const file of gpuiFiles) {
  const rel = relative(ROOT, file).split(sep).join("/");
  if (rel === "src/motion.rs") continue;
  stats.gpui++;
  const { code, text, inTest, lineOf, lines } = readRs(file);
  const snippetAt = (pos) => lines[lineOf(pos) - 1].trim();
  const inTestPos = (pos) => inTest(pos);

  // GPUI-1：Animation::new(...) 的时长必须经 motion::anim_dur(...)
  for (const call of findCalls(code, /\bAnimation::new\s*\(/)) {
    if (inTestPos(call.start)) continue;
    if (/motion::anim_dur\s*\(/.test(call.body)) continue;
    const line = lineOf(call.start);
    addViolation(
      "gpui-anim-dur",
      rel,
      line,
      snippetAt(call.start),
      "Animation::new 的时长必须写成 crate::motion::anim_dur(...)：reduced-motion 时才会压到 1ms",
    );
  }

  // GPUI-2：with_spring(...) 的弹簧必须来自 motion::spring(...)
  for (const call of findCalls(code, /\.with_spring\s*\(/)) {
    if (inTestPos(call.start)) continue;
    if (/motion::spring\s*\(/.test(call.body)) continue;
    addViolation(
      "gpui-spring",
      rel,
      lineOf(call.start),
      snippetAt(call.start),
      "with_spring 的弹簧必须取自 crate::motion::spring(...)（统一 520/46 临界阻尼 + reduced-motion 落终态）",
    );
  }

  // GPUI-3：禁止在 src/motion.rs 之外直接构造裸弹簧
  for (const call of findCalls(code, /\b(?:SpringAnimation|SpringConfig)::new\s*\(/)) {
    if (inTestPos(call.start)) continue;
    addViolation(
      "gpui-spring-raw",
      rel,
      lineOf(call.start),
      snippetAt(call.start),
      "裸 SpringAnimation/SpringConfig 必须收口在 src/motion.rs，页面改用 motion::spring(...)",
    );
  }
}

// ============================== Android ==============================

const KOTLIN_ROOT = join(ROOT, "android/app/src/main/java/com/myt/cover");
const ANDROID_TOKEN_FILES = new Set([
  "android/app/src/main/java/com/myt/cover/ui/Motion.kt",
  "android/app/src/main/java/com/myt/cover/ui/motion/MatterMotion.kt",
]);
const ANDROID_EASING_TOKEN_FILE = "android/app/src/main/java/com/myt/cover/ui/Motion.kt";

function walkKt(dir, out = []) {
  let entries;
  try {
    entries = readdirSync(dir);
  } catch {
    return out;
  }
  for (const name of entries) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) walkKt(p, out);
    else if (name.endsWith(".kt")) out.push(p);
  }
  return out;
}

// 抹掉 Kotlin 注释与字符串/字符字面量（保留换行与字符位置）。
function blankKotlin(text) {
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
    if (c === '"' && text.startsWith('"""', i)) {
      const start = i;
      i += 3;
      while (i < n && !text.startsWith('"""', i)) i++;
      if (i < n) i += 3;
      for (let q = start; q < i; q++) blank(q);
      continue;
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
      const start = i;
      i++;
      while (i < n) {
        if (text[i] === "\\") {
          i += 2;
          continue;
        }
        if (text[i] === "'") {
          i++;
          break;
        }
        if (text[i] === "\n") break;
        i++;
      }
      for (let q = start; q < i; q++) blank(q);
      continue;
    }
    i++;
  }
  return out.join("");
}

// import 行没有调用，但会带出 LinearEasing 这类类型名；整行抹掉避免误报。
function blankImports(code) {
  return code.replace(/^[ \t]*import\b[^\n]*/gm, (m) => m.replace(/[^\r\n]/g, " "));
}

const LOOP_GATE_RE =
  /\b(?:Motion\.enabled|LocalMotionEnabled|LocalExpressiveMotion|LocalExpressiveMatter|exMicroMotionOn|\w*[Mm]otion\w*|\bmatter\w*\b|\banimate\b)/;

// 找 pos 所在的最近 `fun` 起点（Kotlin 文件里足够用：Compose 函数/顶层函数）。
function enclosingFunStart(code, pos) {
  const before = code.slice(0, pos);
  const re = /\bfun\s+/g;
  let m;
  let last = -1;
  while ((m = re.exec(before))) last = m.index;
  return last;
}

// 判断 pos 处的调用是否直接位于某个动效开关 if 分支/表达式内。
function isDirectlyGuarded(code, pos) {
  const funStart = enclosingFunStart(code, pos);
  if (funStart < 0) return false;
  const scope = code.slice(funStart, pos);
  const re = /\bif\s*\(/g;
  let m;
  while ((m = re.exec(scope))) {
    const abs = funStart + m.index;
    const open = abs + m[0].lastIndexOf("(");
    const { body: cond, end } = readParenBody(code, open);
    if (end > pos) continue;
    if (!LOOP_GATE_RE.test(cond)) continue;
    let j = end;
    while (j < pos && /\s/.test(code[j])) j++;
    if (code[j] === "{") {
      // 找配对的 '}'，看是否覆盖 pos
      let depth = 0;
      for (let k = j; k < code.length; k++) {
        if (code[k] === "{") depth++;
        else if (code[k] === "}") {
          depth--;
          if (depth === 0) {
            if (pos < k) return true;
            break;
          }
        }
      }
    } else if (j === pos) {
      // 表达式式 if：if (cond) rememberInfiniteTransition(...)
      return true;
    } else if (/^\s*$/.test(code.slice(end, pos))) {
      return true;
    }
  }
  return false;
}

// 无限循环守卫：
// - rememberInfiniteTransition 自身必须在开关 if 内；
// - infiniteRepeatable 可以直接在开关 if 内，也可以消费同一函数里受开关保护的 transition
//   （如 `val transition = if (animate) rememberInfiniteTransition(...) else null` 之后的 animateFloat）。
function isLoopGuarded(code, pos, isInfiniteRepeatable) {
  if (isDirectlyGuarded(code, pos)) return true;
  if (!isInfiniteRepeatable) return false;
  const funStart = enclosingFunStart(code, pos);
  if (funStart < 0) return false;
  const head = code.slice(funStart, pos);
  const re = /\brememberInfiniteTransition\s*\(/g;
  let m;
  while ((m = re.exec(head))) {
    const callStart = funStart + m.index;
    if (isDirectlyGuarded(code, callStart)) return true;
  }
  return false;
}

const ANDROID_EASING_RE =
  /\b(?:FastOutSlowInEasing|LinearOutSlowInEasing|EaseInOut|EaseIn|EaseOut|LinearEasing)\b/g;

for (const file of walkKt(KOTLIN_ROOT)) {
  const rel = relative(ROOT, file).split(sep).join("/");
  stats.android++;
  const text = readFileSync(file, "utf8");
  const code = blankImports(blankKotlin(text));
  const lineOf = (pos) => {
    let line = 1;
    for (let i = 0; i < pos && i < code.length; i++) if (code[i] === "\n") line++;
    return line;
  };
  const snippetOf = (line) => (text.split(/\r?\n/)[line - 1] ?? "").trim();
  const report = (rule, pos, hint) => {
    const line = lineOf(pos);
    addViolation(rule, rel, line, snippetOf(line), hint);
  };

  // ANDROID-1：tween(...) 的时长必须取 Motion.* token
  for (const call of findCalls(code, /\btween\s*(?:<[^<>]*>)?\s*\(/)) {
    const parts = splitTopLevelArgs(call.body);
    if (parts.length === 0) continue;
    const named = parts.find((p) => /^\s*durationMillis\s*=/.test(p));
    const durExpr = (named !== undefined ? named.replace(/^\s*durationMillis\s*=\s*/, "") : parts[0]).trim();
    if (/^Motion\./.test(durExpr)) continue;
    report(
      "android-tween-token",
      call.start,
      "tween 时长必须取 Motion.* token（ui/Motion.kt），禁止裸数字或未登记表达式",
    );
  }

  // ANDROID-2：spring(...) 只能出现在 token 定义文件
  if (!ANDROID_TOKEN_FILES.has(rel)) {
    for (const call of findCalls(code, /\bspring\s*(?:<[^<>]*>)?\s*\(/)) {
      report(
        "android-spring-token",
        call.start,
        "裸 spring(...) 必须收口到 Motion.Spring / Matter（ui/Motion.kt、ui/motion/MatterMotion.kt）",
      );
    }
  }

  // ANDROID-3：缓动曲线只能收口在 ui/Motion.kt
  if (rel !== ANDROID_EASING_TOKEN_FILE) {
    for (const call of findCalls(code, /\bCubicBezierEasing\s*\(/)) {
      report(
        "android-easing-token",
        call.start,
        "自绘缓动必须收口在 ui/Motion.kt，页面改用 Motion.Std / Decel / Accel / Breathe / Emphasized / Linear",
      );
    }
    const re = new RegExp(ANDROID_EASING_RE.source, "g");
    let m;
    while ((m = re.exec(code))) {
      report(
        "android-easing-token",
        m.index,
        "缓动曲线必须取 Motion.* 语义 token，不直接用 Compose 内置 Easing",
      );
    }
  }

  // ANDROID-4：无限循环动画必须被动效开关的 if 分支（或受保护的 transition）包住
  for (const call of findCalls(code, /\b(?:rememberInfiniteTransition|infiniteRepeatable)\s*\(/)) {
    const isRepeat = /infiniteRepeatable$/.test(code.slice(call.start, call.open).trim());
    if (isLoopGuarded(code, call.start, isRepeat)) continue;
    report(
      "android-loop-gate",
      call.start,
      "无限循环动画必须放在动效开关（Motion.enabled / LocalExpressiveMotion / LocalExpressiveMatter / exMicroMotionOn 等）的 if 分支内，关闭动效时不得起循环",
    );
  }
}

// ============================== 输出 ==============================

if (asJson) {
  console.log(JSON.stringify({ scanned: stats, violations }, null, 2));
} else if (violations.length === 0) {
  console.log(
    `motion-audit: 通过（GPUI ${stats.gpui} 个文件 / Android ${stats.android} 个文件：时长/弹簧/缓动 token 与无限循环开关 0 处违规）`,
  );
} else {
  const byRule = new Map();
  for (const v of violations) {
    if (!byRule.has(v.rule)) byRule.set(v.rule, []);
    byRule.get(v.rule).push(v);
  }
  for (const [rule, list] of byRule) {
    for (const v of list) {
      console.error(`  [${rule}] ${v.file}:${v.line}: ${v.text}`);
      if (v.hint) console.error(`      → ${v.hint}`);
    }
  }
  console.error(
    `motion-audit: 失败（GPUI ${stats.gpui} / Android ${stats.android} 个文件，共 ${violations.length} 处动效契约违规）`,
  );
}
process.exit(violations.length === 0 ? 0 : 1);
