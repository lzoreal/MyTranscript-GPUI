#!/usr/bin/env node
// 动效场景证据采集：adb 真机/模拟器录屏 + framestats + 逐帧接触表 + 逐帧差值曲线 + AI 可读报告。
//
// 用法：
//   node tools/motion-evidence.mjs [选项]
//   node tools/motion-evidence.mjs --device=emulator-5554 --out=out/motion-audit --only=tab-radio
//   node tools/motion-evidence.mjs --both          # 每个场景同时跑 normal + reduced（系统动画倍率 0）
//   node tools/motion-evidence.mjs --reduced       # 只跑 reduced
//
// 选项：
//   --device=<serial>       adb 设备号（默认 ANDROID_SERIAL 或 adb devices 第一台在线设备）
//   --out=<dir>             输出目录（默认 out/motion-audit；一次性产物只进 out/）
//   --scenarios=<file>      场景定义 JSON（默认 tools/motion-scenarios.json）
//   --only=<a,b>            只跑名字匹配的场景（逗号分隔）
//   --reduced               所有场景只跑 reduced 变体（系统动画倍率置 0）
//   --both                  每个场景依次跑 normal + reduced
//   --fps=<n>               抽帧帧率（默认 30）
//   --package=<pkg>         App 包名（默认 com.myt.cover）
//   --component=<cmp>       启动组件（默认 com.myt.cover/.MainActivity）
//   --adb=<path>            adb 可执行文件（默认 PATH 里的 adb）
//   --help
//
// 每个场景变体输出到 <out>/<场景>/<normal|reduced>/：
//   clip.mp4, contact.jpg, frames/f-*.jpg, frames.tsv, activity.tsv,
//   metrics.json, report.md, framestats.txt, gfxinfo.txt, gfxinfo-summary.txt,
//   logcat-errors.txt, timeline.json
// 顶层输出 index.md / index.json。
//
// 依赖：adb、ffmpeg、ffprobe。Rubric 见 docs/motion-rubric.md。

import { spawn, spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";

const ROOT = process.cwd();
const args = process.argv.slice(2);
const flag = (name) => args.includes(`--${name}`);
const opt = (name, fallback = "") => {
  const hit = args.find((a) => a === `--${name}` || a.startsWith(`--${name}=`));
  if (!hit) return fallback;
  if (hit === `--${name}`) return "1";
  return hit.slice(name.length + 3);
};

if (flag("help") || flag("h")) {
  console.log(
    [
      "usage: node tools/motion-evidence.mjs [--device=...] [--out=out/motion-audit] [--scenarios=tools/motion-scenarios.json]",
      "       [--only=a,b] [--both|--reduced] [--fps=30] [--package=com.myt.cover] [--component=com.myt.cover/.MainActivity]",
    ].join("\n"),
  );
  process.exit(0);
}

const ADB = opt("adb") || process.env.ADB || "adb";
const FFMPEG = process.env.FFMPEG || "ffmpeg";
const FFPROBE = process.env.FFPROBE || "ffprobe";
const PKG = opt("package", "com.myt.cover");
const COMPONENT = opt("component", `${PKG}/.MainActivity`);
const OUT_ROOT = path.resolve(ROOT, opt("out", "out/motion-audit"));
const SCENARIO_FILE = path.resolve(ROOT, opt("scenarios", "tools/motion-scenarios.json"));
const FRAME_FPS = Math.max(5, Math.min(60, Number(opt("fps", "30")) || 30));
const RECORD_FPS_NOTE = `抽帧 ${FRAME_FPS}fps（时间按 ms 对齐）`;
const SCALE_KEYS = ["animator_duration_scale", "window_animation_scale", "transition_animation_scale"];
const DEVICE_WAIT = 350;

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function run(cmd, cmdArgs, timeout = 60000) {
  const r = spawnSync(cmd, cmdArgs, { encoding: "utf8", timeout });
  if (r.error) {
    if (r.error.code === "ENOENT") throw new Error(`找不到可执行文件：${cmd}`);
    throw new Error(`${cmd} 执行失败：${r.error.message}`);
  }
  return { status: r.status ?? 1, stdout: r.stdout ?? "", stderr: r.stderr ?? "" };
}

function mustRun(cmd, cmdArgs, timeout = 60000) {
  const r = run(cmd, cmdArgs, timeout);
  if (r.status !== 0) {
    throw new Error(`${cmd} ${cmdArgs.slice(0, 3).join(" ")} 失败（exit ${r.status}）：${(r.stderr || r.stdout).trim().slice(0, 500)}`);
  }
  return r.stdout;
}

function adb(device, ...cmdArgs) {
  return mustRun(ADB, ["-s", device, ...cmdArgs]);
}

async function resolveDevice() {
  const explicit = opt("device") || process.env.ANDROID_SERIAL || "";
  if (explicit) {
    let state = run(ADB, ["-s", explicit, "get-state"]).stdout.trim();
    if (state !== "device" && explicit.includes(":")) {
      run(ADB, ["connect", explicit], 15000);
      state = run(ADB, ["-s", explicit, "get-state"]).stdout.trim();
    }
    if (state !== "device") throw new Error(`设备未就绪：${explicit}（state=${state || "?"}）`);
    return explicit;
  }
  const out = mustRun(ADB, ["devices"]);
  for (const line of out.split(/\r?\n/).slice(1)) {
    const [serial, state] = line.trim().split(/\s+/);
    if (serial && state === "device") return serial;
  }
  throw new Error("没有在线 adb 设备；用 --device=<serial> 指定，或先启动模拟器/连接真机");
}

function parseJsonFile(file) {
  let raw;
  try {
    raw = fs.readFileSync(file, "utf8");
  } catch {
    throw new Error(`读不到文件：${path.relative(ROOT, file)}`);
  }
  try {
    return JSON.parse(raw);
  } catch (e) {
    throw new Error(`JSON 解析失败：${path.relative(ROOT, file)}：${e.message}`);
  }
}

function safeName(name) {
  return String(name).replace(/[^A-Za-z0-9._-]+/g, "_");
}

function parseScreenSize(device) {
  const out = adb(device, "shell", "wm", "size");
  const m = out.match(/(\d+)\s*x\s*(\d+)/);
  if (!m) throw new Error(`无法解析屏幕尺寸：${out.trim()}`);
  return { width: Number(m[1]), height: Number(m[2]) };
}

function getScale(device, key) {
  const out = adb(device, "shell", "settings", "get", "global", key).trim();
  return out || "1";
}

function setScale(device, key, value) {
  adb(device, "shell", "settings", "put", "global", key, String(value));
}

function restoreScale(device, key, original) {
  if (original === "null" || original === "") {
    run(ADB, ["-s", device, "shell", "settings", "delete", "global", key], 15000);
  } else {
    run(ADB, ["-s", device, "shell", "settings", "put", "global", key, String(original)], 15000);
  }
}

function resolvePoint(screen, x, y) {
  const rx = Number(x);
  const ry = Number(y);
  if (!Number.isFinite(rx) || !Number.isFinite(ry) || rx < 0 || rx > 1 || ry < 0 || ry > 1) {
    throw new Error(`坐标必须是 0..1 相对值：x=${x}, y=${y}`);
  }
  return [Math.round(rx * screen.width), Math.round(ry * screen.height)];
}

function hasLocator(a) {
  return a.text != null || a.textContains != null || a.desc != null || a.descContains != null;
}

function locatorDesc(loc) {
  let base;
  if (loc.text != null) base = `text="${loc.text}"`;
  else if (loc.textContains != null) base = `text~"${loc.textContains}"`;
  else if (loc.desc != null) base = `desc="${loc.desc}"`;
  else base = `desc~"${loc.descContains}"`;
  if (loc.dx || loc.dy) base += `+offset(${loc.dx},${loc.dy})`;
  if (loc.yMin != null) base += `+yMin(${loc.yMin})`;
  if (loc.yMax != null) base += `+yMax(${loc.yMax})`;
  return base;
}

function normalizeActions(actions, screen) {
  if (!Array.isArray(actions)) throw new Error("scenario.actions 必须是数组");
  return actions.map((a, i) => {
    const type = a.type;
    if (type === "tap" || type === "longpress") {
      const loc = hasLocator(a)
        ? {
            text: a.text,
            textContains: a.textContains,
            desc: a.desc,
            descContains: a.descContains,
            dx: Number(a.dx ?? 0),
            dy: Number(a.dy ?? 0),
            yMin: a.yMin != null ? Number(a.yMin) : null,
            yMax: a.yMax != null ? Number(a.yMax) : null,
          }
        : null;
      const hasPoint = a.x != null && a.y != null;
      if (!loc && !hasPoint) {
        throw new Error(`第 ${i + 1} 个 ${type} 需要 x/y 相对坐标，或 text/textContains/desc/descContains 语义定位`);
      }
      const [px, py] = hasPoint ? resolvePoint(screen, a.x, a.y) : [null, null];
      const base = { type, locator: loc, fallback: hasPoint ? { x: px, y: py } : null, x: px, y: py };
      return type === "tap" ? base : { ...base, ms: Number(a.ms ?? 600) };
    }
    if (type === "swipe") {
      const [x1, y1] = resolvePoint(screen, a.x1, a.y1);
      const [x2, y2] = resolvePoint(screen, a.x2, a.y2);
      return { type, x1, y1, x2, y2, ms: Number(a.ms ?? 300) };
    }
    if (type === "key") {
      const keyMap = { back: "4", home: "3", enter: "66" };
      return { type, key: String(keyMap[a.key] ?? a.key) };
    }
    if (type === "inputText") {
      const value = a.value;
      if (typeof value !== "string" || value.length === 0) {
        throw new Error(`第 ${i + 1} 个 inputText 需要非空 value（ASCII 文本）`);
      }
      return { type, value };
    }
    if (type === "sleep") return { type, ms: Number(a.ms ?? 500) };
    throw new Error(`不支持的 action 类型（第 ${i + 1} 个）：${type}`);
  });
}

function estimateActionMs(actions) {
  return actions.reduce((sum, a) => {
    if (a.type === "sleep") return sum + a.ms;
    if (a.type === "longpress") return sum + (a.locator ? 1500 : 0) + a.ms + 250;
    if (a.type === "swipe") return sum + a.ms + 250;
    if (a.type === "inputText") return sum + 300 + a.value.length * 40;
    if (a.locator) return sum + 1500;
    return sum + 350;
  }, 0);
}

function decodeXml(s) {
  return s
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&amp;/g, "&");
}

function parseBounds(raw) {
  const m = /\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]/.exec(raw || "");
  if (!m) return null;
  const [x1, y1, x2, y2] = m.slice(1).map(Number);
  if (x2 <= x1 || y2 <= y1) return null;
  return { x1, y1, x2, y2, area: (x2 - x1) * (y2 - y1) };
}

function findUiPoint(xml, loc, screen) {
  const re = /<node\b[^>]*>/g;
  let m;
  const hits = [];
  while ((m = re.exec(xml))) {
    const attr = (name) => {
      const r = new RegExp(`\\b${name}="([^"]*)"`).exec(m[0]);
      return r ? decodeXml(r[1]) : "";
    };
    const text = attr("text");
    const desc = attr("content-desc");
    const ok =
      (loc.text != null && text === String(loc.text)) ||
      (loc.textContains != null && text.includes(String(loc.textContains))) ||
      (loc.desc != null && desc === String(loc.desc)) ||
      (loc.descContains != null && desc.includes(String(loc.descContains)));
    if (!ok) continue;
    const bounds = parseBounds(attr("bounds"));
    if (!bounds) continue;
    const cy = (bounds.y1 + bounds.y2) / 2 / screen.height;
    if (loc.yMin != null && cy < loc.yMin) continue;
    if (loc.yMax != null && cy > loc.yMax) continue;
    hits.push({ bounds });
  }
  if (hits.length === 0) return null;
  // 同文案可能同时出现在页面内容与被遮挡的底部导航：先用 yMin/yMax 限定区域，再按 UI 树顺序取第一个。
  const b = hits[0].bounds;
  return [Math.round((b.x1 + b.x2) / 2), Math.round((b.y1 + b.y2) / 2)];
}

function resolveLocatorAction(device, screen, a) {
  if (!a.locator) return a;
  const remote = "/sdcard/mt_motion_ui.xml";
  run(ADB, ["-s", device, "shell", "rm", "-f", remote], 15000);
  const dump = run(ADB, ["-s", device, "shell", "uiautomator", "dump", remote], 20000);
  const xml = run(ADB, ["-s", device, "shell", "cat", remote], 15000).stdout || "";
  run(ADB, ["-s", device, "shell", "rm", "-f", remote], 15000);
  const point = xml.includes("<node") ? findUiPoint(xml, a.locator, screen) : null;
  if (point) {
    const px = point[0] + (a.locator.dx || 0) * screen.width;
    const py = point[1] + (a.locator.dy || 0) * screen.height;
    a.x = Math.max(0, Math.min(screen.width - 1, Math.round(px)));
    a.y = Math.max(0, Math.min(screen.height - 1, Math.round(py)));
    a.resolvedBy = "locator";
    return a;
  }
  if (a.fallback) {
    a.x = a.fallback.x;
    a.y = a.fallback.y;
    a.resolvedBy = "fallback";
    return a;
  }
  const detail = (dump.stderr || dump.stdout || "").trim().slice(0, 200);
  throw new Error(`找不到语义节点 ${locatorDesc(a.locator)}${detail ? `（${detail}）` : ""}`);
}

async function execAction(device, a) {
  if (a.type === "tap") {
    adb(device, "shell", "input", "tap", String(a.x), String(a.y));
  } else if (a.type === "longpress") {
    adb(device, "shell", "input", "swipe", String(a.x), String(a.y), String(a.x), String(a.y), String(a.ms));
  } else if (a.type === "swipe") {
    adb(device, "shell", "input", "swipe", String(a.x1), String(a.y1), String(a.x2), String(a.y2), String(a.ms));
  } else if (a.type === "key") {
    adb(device, "shell", "input", "keyevent", String(a.key));
  } else if (a.type === "inputText") {
    adb(device, "shell", "input", "text", String(a.value).replace(/ /g, "%s"));
  } else if (a.type === "sleep") {
    await sleep(a.ms);
  }
}

function describeAction(a) {
  const where = `${a.x}, ${a.y}`;
  if (a.type === "tap") {
    if (a.locator) return `tap ${locatorDesc(a.locator)} → (${where})${a.resolvedBy === "fallback" ? " [fallback]" : ""}`;
    return `tap (${where})`;
  }
  if (a.type === "longpress") {
    if (a.locator) return `longpress ${locatorDesc(a.locator)} → (${where}) ${a.ms}ms${a.resolvedBy === "fallback" ? " [fallback]" : ""}`;
    return `longpress (${where}) ${a.ms}ms`;
  }
  if (a.type === "swipe") return `swipe (${a.x1}, ${a.y1}) → (${a.x2}, ${a.y2}) ${a.ms}ms`;
  if (a.type === "key") return `keyevent ${a.key}`;
  if (a.type === "inputText") return `inputText "${a.value}"`;
  if (a.type === "sleep") return `sleep ${a.ms}ms`;
  return a.type;
}

function parseIntOrZero(v) {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
}

function parseFramestats(text) {
  const clean = text.replace(/\r/g, "");
  const rows = [];
  let started = false;
  let header = null;
  for (const line of clean.split("\n")) {
    const s = line.trim();
    if (!s) continue;
    if (s === "---PROFILEDATA---") {
      if (started) break;
      started = true;
      continue;
    }
    if (!started) continue;
    const parts = s.split(",");
    const vals = parts[parts.length - 1] === "" ? parts.slice(0, -1) : parts;
    if (!header) {
      header = vals.map((x) => x.trim());
      continue;
    }
    if (vals.length < header.length) continue;
    const row = {};
    let ok = true;
    for (let i = 0; i < header.length; i++) {
      const n = parseIntOrZero(vals[i]);
      if (!Number.isFinite(Number(vals[i]))) {
        ok = false;
        break;
      }
      row[header[i]] = n;
    }
    if (ok) rows.push(row);
  }
  rows.sort((a, b) => (a.IntendedVsync ?? 0) - (b.IntendedVsync ?? 0));
  return rows;
}

function percentile(sorted, p) {
  if (sorted.length === 0) return null;
  const idx = Math.min(sorted.length - 1, Math.max(0, Math.ceil((p / 100) * sorted.length) - 1));
  return Number(sorted[idx].toFixed(2));
}

function median(values) {
  if (values.length === 0) return null;
  const s = [...values].sort((a, b) => a - b);
  return s[Math.floor(s.length / 2)];
}

function summarizeGfx(framestatsText, summaryText) {
  const rows = parseFramestats(framestatsText);
  // 过滤不完整/异常行（如 end-of-trace 的占位行：FrameCompleted 远大于 IntendedVsync）
  const valid = rows.filter(
    (r) =>
      r.IntendedVsync > 0 &&
      r.FrameCompleted > r.IntendedVsync &&
      r.FrameCompleted - r.IntendedVsync < 2e9,
  );
  const frameMs = [];
  const gaps = [];
  const intervals = [];
  let prevVsync = null;
  for (const r of valid) {
    frameMs.push((r.FrameCompleted - r.IntendedVsync) / 1e6);
    if (r.FrameInterval > 0) intervals.push(r.FrameInterval / 1e6);
    if (prevVsync !== null && r.IntendedVsync > prevVsync) {
      const gap = (r.IntendedVsync - prevVsync) / 1e6;
      // 活跃窗口内的帧间隔；静置时系统不产生帧，间隔 >100ms 视为 idle，不计入空洞
      if (gap > 0 && gap <= 100) gaps.push(gap);
    }
    prevVsync = r.IntendedVsync;
  }
  const frameIntervalMs = median(intervals) ?? 16.67;
  // 与系统 gfxinfo 的 Janky frames 口径对齐：超过 FrameDeadline 记为掉帧；
  // 缺 FrameDeadline 时退化为 2 倍帧间隔。
  const janky = valid.filter((r) =>
    r.FrameDeadline > 0
      ? r.FrameCompleted > r.FrameDeadline
      : (r.FrameCompleted - r.IntendedVsync) / 1e6 > frameIntervalMs * 2,
  ).length;
  frameMs.sort((a, b) => a - b);
  gaps.sort((a, b) => a - b);
  const summaryLines = summaryText
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) =>
      /^(Total frames|Janky frames|Janky frames \(legacy\)|50th percentile|90th percentile|95th percentile|99th percentile|Number Missed|Number High input latency|Number Slow|Number Frame deadline missed|50th gpu percentile|90th gpu percentile|95th gpu percentile|99th gpu percentile)/.test(
        l,
      ),
    );
  return {
    frames: valid.length,
    skippedRows: rows.length - valid.length,
    frameIntervalMs: Number(frameIntervalMs.toFixed(2)),
    janky,
    frameMs: {
      p50: percentile(frameMs, 50),
      p90: percentile(frameMs, 90),
      p95: percentile(frameMs, 95),
      p99: percentile(frameMs, 99),
      max: frameMs.length ? Number(frameMs[frameMs.length - 1].toFixed(2)) : null,
    },
    vsyncGapMs: {
      p50: percentile(gaps, 50),
      p90: percentile(gaps, 90),
      max: gaps.length ? Number(gaps[gaps.length - 1].toFixed(2)) : null,
    },
    summaryLines,
  };
}

function extractFrames(clip, framesDir) {
  fs.rmSync(framesDir, { recursive: true, force: true });
  fs.mkdirSync(framesDir, { recursive: true });
  const pattern = path.join(framesDir, "f-%04d.jpg").replace(/\\/g, "/");
  const r = run(FFMPEG, [
    "-y", "-v", "error", "-i", clip,
    "-vf", `fps=${FRAME_FPS},scale=360:-2`,
    "-q:v", "4",
    pattern,
  ]);
  if (r.status !== 0) throw new Error(`抽帧失败：${r.stderr.trim().slice(0, 400)}`);
  const files = fs.readdirSync(framesDir).filter((f) => /^f-\d+\.jpg$/.test(f)).sort();
  return files;
}

function findFont() {
  const candidates =
    process.platform === "win32"
      ? ["C:/Windows/Fonts/consola.ttf", "C:/Windows/Fonts/arial.ttf"]
      : [
          "/usr/share/fonts/truetype/dejavu/DejaVuSansMono.ttf",
          "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
          "/System/Library/Fonts/Menlo.ttc",
        ];
  for (const p of candidates) {
    try {
      if (fs.statSync(p).isFile()) return p;
    } catch {
      // ignore
    }
  }
  return "";
}

function buildContactSheet(framesDir, frameCount, contactPath) {
  if (frameCount === 0) return null;
  const maxCols = 5;
  const maxRows = 4;
  const cols = Math.min(maxCols, frameCount);
  const rows = Math.max(1, Math.min(maxRows, Math.floor(frameCount / cols)));
  const tiles = cols * rows;
  const indices = [];
  for (let j = 0; j < tiles; j++) {
    indices.push(tiles === 1 ? 0 : Math.round((j * (frameCount - 1)) / (tiles - 1)));
  }
  const selectExpr = indices.map((n) => `eq(n\\,${n})`).join("+");
  const font = findFont();
  const fontEsc = font ? font.replace(/\\/g, "/").replace(/:/g, "\\:") : "";
  const draw = font
    ? `drawtext=fontfile='${fontEsc}':text='%{pts\\:hms}':x=5:y=5:fontsize=14:fontcolor=white:box=1:boxcolor=black@0.65:boxborderw=3,`
    : "";
  const filter = `select='${selectExpr}',${draw}scale=240:-2,tile=${cols}x${rows}:padding=4:margin=4:color=0x222222`;
  const r = run(
    FFMPEG,
    [
      "-y", "-v", "error",
      "-framerate", String(FRAME_FPS),
      "-i", path.join(framesDir, "f-%04d.jpg"),
      "-vf", filter,
      "-frames:v", "1",
      "-q:v", "3",
      contactPath,
    ],
    60000,
  );
  if (r.status !== 0) return { error: r.stderr.trim().slice(0, 400), cols, rows, tiles, indices };
  return { file: "contact.jpg", cols, rows, tiles, indices };
}

function buildActivityCurve(clip) {
  const r = run(FFMPEG, [
    "-v", "error", "-i", clip,
    "-vf", `fps=${FRAME_FPS},scale=270:-2,tblend=all_mode=difference,signalstats,metadata=print:file=-`,
    "-an", "-f", "null", "-",
  ], 120000);
  if (r.status !== 0) throw new Error(`逐帧差值失败：${r.stderr.trim().slice(0, 400)}`);
  const rows = [];
  let curMs = null;
  for (const line of r.stdout.split(/\r?\n/)) {
    const tm = /pts_time:([0-9.]+)/.exec(line);
    if (tm) {
      curMs = Math.round(Number(tm[1]) * 1000);
      continue;
    }
    const ym = /lavfi\.signalstats\.YAVG=([0-9.eE+-]+)/.exec(line);
    if (ym && curMs !== null) {
      const v = Number(ym[1]);
      rows.push({ tMs: curMs, diff: Number.isFinite(v) ? v : 0 });
      curMs = null;
    }
  }
  rows.sort((a, b) => a.tMs - b.tMs);
  const threshold = 0.5;
  const active = rows.filter((x) => x.diff > threshold);
  let peak = null;
  for (const x of rows) if (!peak || x.diff > peak.diff) peak = x;
  return {
    rows,
    summary: {
      samples: rows.length,
      thresholdYavg: threshold,
      activeFrames: active.length,
      activeEndMs: active.length ? active[active.length - 1].tMs : 0,
      peakDiff: peak ? Number(peak.diff.toFixed(2)) : 0,
      peakAtMs: peak ? peak.tMs : 0,
    },
  };
} 

function probeClip(clip) {
  const out = mustRun(FFPROBE, [
    "-v", "error",
    "-select_streams", "v:0",
    "-show_entries", "stream=width,height,r_frame_rate,avg_frame_rate,duration",
    "-show_entries", "format=duration",
    "-of", "json",
    clip,
  ]);
  const j = JSON.parse(out);
  const s = (j.streams || [])[0] || {};
  const rawDuration = Number(j.format?.duration ?? s.duration ?? 0);
  const durationMs = Number.isFinite(rawDuration) && rawDuration > 0 ? Math.round(rawDuration * 1000) : 0;
  return {
    durationMs,
    fps: s.r_frame_rate && s.r_frame_rate !== "0/0" ? s.r_frame_rate : s.avg_frame_rate || "?",
    width: s.width || 0,
    height: s.height || 0,
  };
}

function writeReport(dir, data) {
  const { scenario, variant, metrics } = data;
  const m = metrics;
  const lines = [];
  lines.push(`# 动效证据包：${scenario.name} / ${variant}`);
  lines.push("");
  if (scenario.description) lines.push(`- 场景：${scenario.description}`);
  lines.push(`- 类别：${scenario.category || "—"}${scenario.expect ? ` · 期望：${scenario.expect}` : ""}`);
  lines.push(`- 变体：${variant === "reduced" ? "reduced（系统动画倍率 0）" : "normal（系统动画倍率 1）"}`);
  lines.push(`- 设备：${m.device} · ${m.screen.width}×${m.screen.height}`);
  lines.push(`- 视频：clip.mp4 · ${m.clip.durationMs}ms · ${m.clip.width}×${m.clip.height} · ${RECORD_FPS_NOTE}`);
  lines.push(`- 接触表：contact.jpg（${m.frames.contact ? `${m.frames.contact.cols}×${m.frames.contact.rows} = ${m.frames.contact.tiles} 格` : "生成失败"}）`);
  lines.push("- 逐帧数据：activity.tsv（相邻帧亮度绝对差 YAVG）");
  lines.push("- 渲染统计：framestats.txt / gfxinfo-summary.txt / metrics.json");
  lines.push("- 审计标准：docs/motion-rubric.md");
  lines.push("");
  lines.push("## 操作时间线（相对录制起点，约 ±200ms）");
  lines.push("");
  lines.push("| 时刻 ms | 事件 |");
  lines.push("|---:|---|");
  for (const e of m.timeline) lines.push(`| ${e.atMs} | ${e.event} |`);
  lines.push("");
  lines.push("## 自动指标");
  lines.push("");
  const g = m.gfx;
  lines.push(
    `- 渲染帧：${g.frames} 帧（帧间隔 ${g.frameIntervalMs}ms） · 掉帧（超 deadline）：${g.janky} 帧 · 帧耗时 p50/p90/p95/p99/max = ${g.frameMs.p50 ?? "—"}/${g.frameMs.p90 ?? "—"}/${g.frameMs.p95 ?? "—"}/${g.frameMs.p99 ?? "—"}/${g.frameMs.max ?? "—"} ms`,
  );
  lines.push(
    `- 活跃帧间隔 p50/p90/max = ${g.vsyncGapMs.p50 ?? "—"}/${g.vsyncGapMs.p90 ?? "—"}/${g.vsyncGapMs.max ?? "—"} ms（>100ms 的静置间隔不计入）`,
  );
  const a = m.frames.active || {};
  lines.push(
    `- 画面变化：峰值 YAVG=${a.peakDiff ?? "—"} @${a.peakAtMs ?? "—"}ms · 活跃帧 ${a.activeFrames ?? "—"} 个 · 活跃终点 ${a.activeEndMs ?? "—"}ms（阈值 ${a.thresholdYavg ?? "—"}）`,
  );
  lines.push(`- 抽帧：${m.frames.extracted} 帧（${m.frames.fps}fps，见 frames.tsv）`);
  lines.push("");
  lines.push("## 审计问题（对照 rubric 回答，结论必须带帧号/时间/源码位置）");
  lines.push("");
  lines.push("1. 首动帧、落位帧、总时长各是多少？是否符合该交互类别的 token 与中间帧要求？");
  lines.push("2. 是否有单帧瞬移、末帧硬跳、过冲回弹、方向/层级错误、残影或叠层？");
  if (variant === "reduced") {
    lines.push("3. reduced：是否所有状态在 1 帧/极短时间内直接落位？内容与功能是否完整？是否残留任何循环动画？");
  } else {
    lines.push("3. 中途反向/打断/连点时，终态是否等于最后一次意图？");
    lines.push("4. 是否有开关未覆盖的无限循环或未落终态的过渡？");
  }
  lines.push("5. 卡顿/掉帧发生在哪一帧（结合 framestats.txt 与 metrics.json）？");
  lines.push("6. 与同角色其他页面/组件是否同速同曲线？是否符合 docs/motion-rubric.md？");
  lines.push("");
  fs.writeFileSync(path.join(dir, "report.md"), lines.join("\n"), "utf8");
}

function writeIndex(outRoot, results) {
  const lines = [];
  lines.push("# 动效证据索引");
  lines.push("");
  lines.push(`生成时间：${new Date().toISOString()} · 审计标准：docs/motion-rubric.md`);
  lines.push("");
  lines.push("| 场景 | 变体 | 时长 ms | 抽帧 | 掉帧（deadline） | p95/max ms | 活跃终点 ms | 状态 | 证据 |");
  lines.push("|---|---|---:|---:|---:|---|---:|---|---|");
  for (const r of results) {
    if (r.error) {
      lines.push(`| ${r.scenario} | ${r.variant} | — | — | — | — | — | FAIL: ${String(r.error).replace(/\|/g, "/").slice(0, 120)} | — |`);
      continue;
    }
    const m = r.metrics;
    const a = m.frames.active || {};
    const g = m.gfx;
    lines.push(
      `| ${r.scenario} | ${r.variant} | ${m.clip.durationMs} | ${m.frames.extracted} | ${g.janky}/${g.frames} | ${g.frameMs.p95 ?? "—"}/${g.frameMs.max ?? "—"} | ${a.activeEndMs ?? "—"} | ok | [report](${r.scenario}/${r.variant}/report.md) · [contact](${r.scenario}/${r.variant}/contact.jpg) |`,
    );
  }
  lines.push("");
  lines.push("把本目录（至少各场景的 report.md / contact.jpg / metrics.json / activity.tsv）与相关源码一起交给 AI，按 docs/motion-rubric.md 输出 findings。");
  lines.push("");
  fs.writeFileSync(path.join(outRoot, "index.md"), lines.join("\n"), "utf8");
  fs.writeFileSync(
    path.join(outRoot, "index.json"),
    JSON.stringify(
      {
        at: new Date().toISOString(),
        rubric: "docs/motion-rubric.md",
        results: results.map((r) => (r.error ? { scenario: r.scenario, variant: r.variant, error: String(r.error) } : { scenario: r.scenario, variant: r.variant, metrics: r.metrics })),
      },
      null,
      2,
    ),
    "utf8",
  );
}

function pickScenarios(file, onlyRaw) {
  const data = parseJsonFile(file);
  const list = Array.isArray(data) ? data : data.scenarios;
  if (!Array.isArray(list) || list.length === 0) throw new Error("场景文件必须是非空数组或 { scenarios: [...] }");
  const only = onlyRaw
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
  const selected = only.length ? list.filter((s) => only.includes(s.name)) : list;
  if (selected.length === 0) throw new Error(`--only 没有匹配到场景：${onlyRaw}`);
  const seen = new Set();
  for (const s of selected) {
    if (!s.name || typeof s.name !== "string") throw new Error("每个场景必须有 name");
    if (seen.has(s.name)) throw new Error(`场景重名：${s.name}`);
    seen.add(s.name);
    if (!Array.isArray(s.actions) || s.actions.length === 0) throw new Error(`场景 ${s.name} 缺 actions`);
  }
  return selected;
}

async function launchFresh(device, settleMs) {
  run(ADB, ["-s", device, "shell", "am", "force-stop", PKG], 15000);
  await sleep(250);
  const startOut = adb(device, "shell", "am", "start", "-W", "-n", COMPONENT);
  if (/Error:|Exception|does not exist/i.test(startOut)) {
    throw new Error(`启动失败：${startOut.trim().slice(0, 300)}`);
  }
  await sleep(settleMs);
}

async function captureVariant(device, screen, scenario, reduced) {
  const variant = reduced ? "reduced" : "normal";
  const name = safeName(scenario.name);
  const dir = path.join(OUT_ROOT, name, variant);
  const framesDir = path.join(dir, "frames");
  fs.mkdirSync(framesDir, { recursive: true });
  const clipPath = path.join(dir, "clip.mp4");
  const remote = `/sdcard/mt_motion_${name}_${variant}.mp4`;
  const actions = normalizeActions(scenario.actions, screen);
  const settleMs = Number(scenario.settleMs ?? 2500);
  const preMs = Number(scenario.preMs ?? 250);
  const postMs = Number(scenario.postMs ?? 700);
  const timeline = [];
  const pushTime = (t0, event) => timeline.push({ atMs: Math.max(0, Date.now() - t0), event });

  // 1) 系统动画倍率：normal 强制 1，reduced 强制 0；结束后恢复原始值。
  for (const k of SCALE_KEYS) setScale(device, k, reduced ? "0" : "1");

  // 2) 冷启到稳定态
  if (scenario.launch !== false) await launchFresh(device, settleMs);

  // 2b) 语义定位预演：录制前先按同一动作序列跑一遍并缓存节点坐标，避免录制中 uiautomator dump 的秒级空档拉长视频、稀释接触表抽帧。
  if (scenario.launch !== false && actions.some((a) => a.locator)) {
    for (const a of actions) {
      if (a.type === "sleep") {
        await sleep(a.ms);
        continue;
      }
      if (a.locator) resolveLocatorAction(device, screen, a);
      await execAction(device, a);
    }
    await launchFresh(device, settleMs);
  }

  // 3) 清空 gfxinfo / logcat，开始录屏
  run(ADB, ["-s", device, "shell", "dumpsys", "gfxinfo", PKG, "reset"], 15000);
  run(ADB, ["-s", device, "shell", "logcat", "-c"], 15000);
  run(ADB, ["-s", device, "shell", "rm", "-f", remote], 15000);
  const estMs = preMs + estimateActionMs(actions) + postMs + 1500;
  const limitSec = Math.min(180, Math.max(3, Math.ceil((estMs + 2000) / 1000)));
  const recorder = spawn(
    ADB,
    ["-s", device, "shell", "screenrecord", "--verbose", "--time-limit", String(limitSec), "--bit-rate", "8000000", remote],
    { stdio: ["ignore", "pipe", "pipe"] },
  );
  let recOut = "";
  let recStarted = false;
  let resolveRecStart;
  const recStart = new Promise((resolve) => {
    resolveRecStart = resolve;
  });
  recorder.stdout.on("data", (chunk) => {
    if (recStarted) return;
    recOut += chunk.toString();
    // 以设备端真正配置好录制器为视频 0ms；从 host spawn 起算会把 adb/编码器启动延迟算进“操作反应时间”。
    if (/Configuring recorder/.test(recOut)) {
      recStarted = true;
      resolveRecStart(Date.now());
    }
  });
  recorder.stderr.on("data", () => {});
  const recExit = new Promise((resolve) =>
    recorder.on("exit", (code) => {
      if (!recStarted) {
        recStarted = true;
        resolveRecStart(Date.now());
      }
      resolve(code);
    }),
  );
  const t0 = await Promise.race([recStart, sleep(4000).then(() => Date.now())]);
  pushTime(t0, "record-start");
  await sleep(DEVICE_WAIT);
  await sleep(preMs);

  // 4) 执行操作序列
  let actionError = null;
  for (const a of actions) {
    try {
      if (a.locator && a.resolvedBy == null) resolveLocatorAction(device, screen, a);
      pushTime(t0, describeAction(a));
      await execAction(device, a);
    } catch (e) {
      actionError = e;
      pushTime(t0, `ERROR ${e.message}`);
      break;
    }
  }
  pushTime(t0, "actions-done");
  await sleep(postMs);

  // 5) 停止录屏并等待文件落盘
  run(ADB, ["-s", device, "shell", "pkill", "-INT", "screenrecord"], 15000);
  let recClosed = false;
  await Promise.race([
    recExit.then(() => {
      recClosed = true;
    }),
    sleep(4000),
  ]);
  if (!recClosed) {
    run(ADB, ["-s", device, "shell", "pkill", "-9", "screenrecord"], 15000);
    recorder.kill();
    await sleep(300);
  }
  await sleep(150);

  // 6) 取回视频与系统统计（即便操作报错也先把已有证据取回来）
  const pull = run(ADB, ["-s", device, "pull", remote, clipPath], 30000);
  run(ADB, ["-s", device, "shell", "rm", "-f", remote], 15000);
  const summaryText = run(ADB, ["-s", device, "shell", "dumpsys", "gfxinfo", PKG], 30000).stdout;
  const framestatsText = run(ADB, ["-s", device, "shell", "dumpsys", "gfxinfo", PKG, "framestats"], 30000).stdout;
  const logcat = run(ADB, ["-s", device, "shell", "logcat", "-d", "-t", "800"], 30000).stdout;
  fs.writeFileSync(path.join(dir, "gfxinfo.txt"), summaryText, "utf8");
  fs.writeFileSync(path.join(dir, "gfxinfo-summary.txt"), summarizeGfx(framestatsText, summaryText).summaryLines.join("\n") + "\n", "utf8");
  fs.writeFileSync(path.join(dir, "framestats.txt"), framestatsText, "utf8");
  const errLines = logcat
    .split(/\r?\n/)
    .filter((l) => /FATAL EXCEPTION|AndroidRuntime|ANR in|Process: com\.myt\.cover/.test(l));
  fs.writeFileSync(path.join(dir, "logcat-errors.txt"), errLines.length ? errLines.join("\n") + "\n" : "(no fatal errors in recording window)\n", "utf8");
  fs.writeFileSync(path.join(dir, "timeline.json"), JSON.stringify(timeline, null, 2), "utf8");

  if (actionError) throw actionError;
  if (pull.status !== 0 || !fs.existsSync(clipPath) || fs.statSync(clipPath).size < 1024) {
    throw new Error(`录屏文件未生成：${(pull.stderr || pull.stdout || "").trim().slice(0, 300)}`);
  }

  // 7) 抽帧 / 接触表 / 差值曲线 / 指标
  const clip = probeClip(clipPath);
  const lastActionAt = [...timeline]
    .reverse()
    .find((e) => !/^sleep |^actions-done$|^record-start$/.test(e.event))?.atMs ?? 0;
  // 真机 screenrecord 偶发在静止画面上提前收尾（丢掉后续按键/返回）：留出时间戳抖动余量后仍覆盖不到最后动作就判失败。
  if (clip.durationMs && lastActionAt && clip.durationMs + 400 < lastActionAt) {
    throw new Error(`录屏提前截断：clip ${clip.durationMs}ms，最后动作 ${lastActionAt}ms`);
  }
  const files = extractFrames(clipPath, framesDir);
  const framesTsv = ["frame\tt_ms\tfile"];
  files.forEach((f, i) => framesTsv.push(`${i + 1}\t${Math.round((i * 1000) / FRAME_FPS)}\t${f}`));
  fs.writeFileSync(path.join(dir, "frames.tsv"), framesTsv.join("\n") + "\n", "utf8");
  const contact = buildContactSheet(framesDir, files.length, path.join(dir, "contact.jpg"));
  const activity = buildActivityCurve(clipPath);
  fs.writeFileSync(
    path.join(dir, "activity.tsv"),
    ["t_ms\tdiff_yavg", ...activity.rows.map((r) => `${r.tMs}\t${r.diff}`)].join("\n") + "\n",
    "utf8",
  );
  const gfx = summarizeGfx(framestatsText, summaryText);
  const metrics = {
    scenario: scenario.name,
    description: scenario.description || "",
    category: scenario.category || "",
    expect: scenario.expect || "",
    variant,
    device,
    screen,
    recordedAt: new Date().toISOString(),
    timeline,
    clip: { file: "clip.mp4", ...clip },
    frames: {
      extracted: files.length,
      fps: FRAME_FPS,
      contact,
      active: activity.summary,
    },
    gfx,
  };
  fs.writeFileSync(path.join(dir, "metrics.json"), JSON.stringify(metrics, null, 2), "utf8");
  writeReport(dir, { scenario, variant, metrics });
  return { scenario: scenario.name, variant, metrics };
}

async function main() {
  if (!fs.existsSync(SCENARIO_FILE)) throw new Error(`场景文件不存在：${SCENARIO_FILE}`);
  const device = await resolveDevice();
  const screen = parseScreenSize(device);
  const scenarios = pickScenarios(SCENARIO_FILE, opt("only"));
  const variants = flag("both") ? [false, true] : flag("reduced") ? [true] : [false];
  fs.mkdirSync(OUT_ROOT, { recursive: true });

  console.log(`motion-evidence: device=${device} screen=${screen.width}x${screen.height} out=${path.relative(ROOT, OUT_ROOT)} scenarios=${scenarios.map((s) => s.name).join(",")} variants=${variants.map((v) => (v ? "reduced" : "normal")).join("+")}`);
  const originalScales = Object.fromEntries(SCALE_KEYS.map((k) => [k, getScale(device, k)]));
  const results = [];
  try {
    for (const scenario of scenarios) {
      for (const reduced of variants) {
        const label = `${scenario.name}/${reduced ? "reduced" : "normal"}`;
        process.stdout.write(`- ${label} ... `);
        try {
          let r = null;
          for (let attempt = 1; attempt <= 2; attempt++) {
            try {
              r = await captureVariant(device, screen, scenario, reduced);
              break;
            } catch (e) {
              if (attempt < 2 && /录屏提前截断/.test(e.message)) {
                await sleep(500);
                continue;
              }
              throw e;
            }
          }
          results.push(r);
          const g = r.metrics.gfx;
          console.log(`ok（${r.metrics.clip.durationMs}ms, ${r.metrics.frames.extracted} 帧, 掉帧 ${g.janky}/${g.frames}, 活跃终点 ${r.metrics.frames.active.activeEndMs}ms）`);
        } catch (e) {
          results.push({ scenario: scenario.name, variant: reduced ? "reduced" : "normal", error: e.message });
          console.log(`FAIL：${e.message}`);
        }
      }
    }
  } finally {
    for (const k of SCALE_KEYS) restoreScale(device, k, originalScales[k]);
  }
  writeIndex(OUT_ROOT, results);
  const failed = results.filter((r) => r.error).length;
  console.log(`motion-evidence: ${results.length - failed}/${results.length} 成功 · 索引 ${path.relative(ROOT, path.join(OUT_ROOT, "index.md"))}`);
  process.exit(failed ? 1 : 0);
}

main().catch((e) => {
  console.error(`motion-evidence: ${e.message}`);
  process.exit(1);
});
