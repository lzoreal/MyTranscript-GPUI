// Single-episode overview card: prompt, sampling, tolerant parse, local mention heuristics
// (ported from crates/mt-core/src/overview.rs).

import { clockLabel } from "../transcript/document";
import { scrubMedia } from "./text";

export interface OvPoint { at: number; text: string }
export interface Mention { kind: string; name: string }
export interface Overview { one_line: string; points: OvPoint[]; mentions: Mention[] }

export function overviewSystem(lang: string): string {
  return `你是资深播客编辑。请用${lang}根据节目名、单集标题、简介和逐句文字稿，给出一张单集概览卡。\n只输出一个 JSON 对象，不要任何解释或 Markdown 围栏，格式如下：\n{"one_line":"一句话概括整集（60 字以内）","points":[{"at":"mm:ss","text":"要点（40 字以内）"}],"mentions":[{"kind":"书|工具|人物|作品|其他","name":"名称"}]}\n要求：\n1. one_line 必须具体，点出这一集的独特观点或故事，不要写“本期节目讨论了……”。\n2. points 给 3 到 5 条，按时间升序，at 必须是文字稿中真实出现的时间戳（mm:ss 或 h:mm:ss）。\n3. mentions 只列节目中明确提到的书名、工具/产品、人物、作品；没有就给空数组。`;
}

export function sampleLines(lines: Array<[number, string]>, limit: number): Array<[number, string]> {
  const clean = lines.filter(([, s]) => s.trim() !== "").map(([t, s]) => [t, s.trim()] as [number, string]);
  if (clean.length <= limit || limit === 0) return clean;
  const n = clean.length;
  const out: Array<[number, string]> = [];
  for (let i = 0; i < limit; i++) {
    const idx = Math.floor((i * (n - 1)) / Math.max(1, limit - 1));
    out.push(clean[idx]);
  }
  return out;
}

export function overviewUser(show: string, title: string, desc: string, lines: Array<[number, string]>, duration: number): string {
  let s = `节目：${show.trim()}\n单集：${title.trim()}\n`;
  if (duration > 0) s += `时长：${clockLabel(duration)}\n`;
  const d = desc.trim();
  if (d) s += `简介：${Array.from(d).slice(0, 300).join("")}\n`;
  s += "逐句文字稿（[时间] 文本）：\n";
  for (const [t, text] of sampleLines(lines, 240)) {
    s += `[${clockLabel(Math.max(0, t))}] ${text}\n`;
  }
  return s;
}

export function parseClockLoose(raw: string): number | null {
  const s = raw.trim().replace(/^[\[(]|[\]()]$/g, "");
  if (!s) return null;
  let secs = 0;
  for (const p of s.split(":")) {
    const v = Number(p.trim());
    if (!Number.isFinite(v) || v < 0) return null;
    secs = secs * 60 + v;
  }
  return secs;
}

export function normalizeKind(kind: string): string {
  const k = kind.trim().toLowerCase();
  if (k === "" || k === "other" || k === "其他" || k === "其他实体") return "其他";
  if (["book", "books", "书", "书籍", "图书", "paper", "论文"].includes(k)) return "书";
  if (["tool", "tools", "工具", "产品", "product", "software", "软件"].includes(k)) return "工具";
  if (["person", "people", "人物", "人名"].includes(k)) return "人物";
  if (["work", "作品", "movie", "film", "podcast", "节目", "音乐"].includes(k)) return "作品";
  if (["link", "url", "链接"].includes(k)) return "链接";
  return Array.from(kind.trim()).slice(0, 4).join("") || "其他";
}

function mentionKey(kind: string, name: string): string {
  return `${kind.trim()}|${name.trim().toLowerCase()}`;
}

export function parseOverview(raw: string): Overview {
  const start = raw.indexOf("{");
  if (start < 0) throw new Error("模型没有返回 JSON");
  const end = raw.lastIndexOf("}");
  if (end <= start) throw new Error("模型返回的 JSON 不完整");
  let v: any;
  try {
    v = JSON.parse(raw.slice(start, end + 1));
  } catch (e: any) {
    throw new Error(`概览 JSON 解析失败：${e?.message ?? e}`);
  }
  let one_line = "";
  for (const k of ["one_line", "summary", "tldr", "一句话"]) {
    if (typeof v?.[k] === "string") {
      one_line = scrubMedia(v[k]);
      break;
    }
  }
  const points: OvPoint[] = [];
  const rawPoints = Array.isArray(v?.points) ? v.points : Array.isArray(v?.highlights) ? v.highlights : [];
  for (const p of rawPoints) {
    if (typeof p === "string") {
      const text = scrubMedia(p);
      if (text) points.push({ at: 0, text });
      continue;
    }
    let text = "";
    for (const k of ["text", "point", "content", "t"]) {
      if (typeof p?.[k] === "string") {
        text = scrubMedia(p[k]);
        break;
      }
    }
    if (!text) continue;
    let at = 0;
    const rawAt = p.at ?? p.time ?? p.t;
    if (typeof rawAt === "number") at = rawAt;
    else if (typeof rawAt === "string") at = parseClockLoose(rawAt) ?? 0;
    points.push({ at: Math.max(0, at), text });
  }
  points.sort((a, b) => a.at - b.at);
  const trimmedPoints = points.slice(0, 8);
  const mentions: Mention[] = [];
  const seen = new Set<string>();
  for (const m of Array.isArray(v?.mentions) ? v.mentions : []) {
    let kind = "";
    let name = "";
    if (typeof m === "string") name = scrubMedia(m);
    else {
      for (const k of ["name", "title", "text"]) {
        if (typeof m?.[k] === "string") {
          name = scrubMedia(m[k]);
          break;
        }
      }
      for (const k of ["kind", "type", "category"]) {
        if (typeof m?.[k] === "string") {
          kind = normalizeKind(m[k]);
          break;
        }
      }
    }
    if (!name || Array.from(name).length > 48) continue;
    if (!kind) kind = "其他";
    const key = mentionKey(kind, name);
    if (seen.has(key)) continue;
    seen.add(key);
    mentions.push({ kind, name });
  }
  if (!one_line && trimmedPoints.length === 0) throw new Error("模型没有给出有效的概览内容");
  return { one_line, points: trimmedPoints, mentions: mentions.slice(0, 12) };
}

function takeHost(url: string): string {
  const rest = url.includes("://") ? url.slice(url.indexOf("://") + 3) : url;
  return rest.split(/[/?#]/)[0].replace(/^www\./, "");
}

/** Local mention heuristics: 《book》, `code`, and http(s) URLs (host). Max 12, ordered, deduped. */
export function extractMentions(text: string): Mention[] {
  const out: Mention[] = [];
  const seen = new Set<string>();
  const push = (kind: string, name: string) => {
    const n = name.trim();
    if (!n || Array.from(n).length > 48 || out.length >= 12) return;
    const key = mentionKey(kind, n);
    if (seen.has(key)) return;
    seen.add(key);
    out.push({ kind, name: n });
  };
  {
    let rest = text;
    for (;;) {
      const i = rest.indexOf("《");
      if (i < 0) break;
      const after = rest.slice(i + 1);
      const j = after.indexOf("》");
      if (j < 0) break;
      const inner = after.slice(0, j);
      if (inner && !/[\n\r《]/.test(inner)) push("书", inner);
      rest = after.slice(j + 1);
    }
  }
  {
    let rest = text;
    for (;;) {
      const i = rest.indexOf("`");
      if (i < 0) break;
      const after = rest.slice(i + 1);
      const j = after.indexOf("`");
      if (j < 0) break;
      const inner = after.slice(0, j).trim();
      const len = Array.from(inner).length;
      if (len >= 2 && len <= 40 && !/[\n\r`]/.test(inner)) {
        if (inner.includes("://")) push("链接", takeHost(inner));
        else push("工具", inner);
      }
      rest = after.slice(j + 1);
    }
  }
  const urlRe = /https?:\/\/[^\s<>"'`)）\]}，。；、]+/g;
  let m: RegExpExecArray | null;
  while ((m = urlRe.exec(text))) {
    const host = takeHost(m[0]);
    if (host) push("链接", host);
  }
  return out;
}
