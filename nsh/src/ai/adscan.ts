// Ad / promo / filler range detection (ported from mt-core adscan.rs + ai_extra ads parsing).

import { extractJson } from "./llm";

export type AdTag = "ad" | "promo" | "filler";
export const TAG_AD: AdTag = "ad";
export const TAG_PROMO: AdTag = "promo";
export const TAG_FILLER: AdTag = "filler";

export interface AdRange {
  start: number;
  end: number;
  why: string;
  strong: boolean;
  ai: boolean;
  tag: string;
}

export type SkipLevel = "off" | "ads" | "ads_promo" | "all";

export function tagName(r: AdRange): string {
  return r.tag || TAG_AD;
}

export function skipAllowed(level: SkipLevel, tag: string): boolean {
  if (level === "ads") return tag === TAG_AD;
  if (level === "ads_promo") return tag === TAG_AD || tag === TAG_PROMO;
  if (level === "all") return tag === TAG_AD || tag === TAG_PROMO || tag === TAG_FILLER;
  return false;
}

export function promoHit(text: string): boolean {
  const low = text.toLowerCase();
  for (const k of [
    "subscribe", "patreon", "merch", "tour dates", "on tour", "live show", "get tickets", "newsletter",
    "leave a review", "leave us a review", "rate us", "follow us", "support the show", "become a member", "bonus episode",
  ]) if (low.includes(k)) return true;
  for (const k of ["订阅", "关注我们", "周边", "巡演", "打赏", "加入会员", "转发", "点赞", "好评", "听友群"]) if (text.includes(k)) return true;
  return false;
}

export function fillerHit(text: string): boolean {
  const low = text.toLowerCase();
  for (const k of [
    "how are you doing", "how's everyone", "before we get started", "before we dive in", "before we jump in",
    "quick aside", "off topic", "going off on a tangent", "where was i", "as i was saying",
    "welcome back to the show", "thanks for listening",
  ]) if (low.includes(k)) return true;
  for (const k of ["欢迎回来", "题外话", "扯远了", "说回正题", "寒暄"]) if (text.includes(k)) return true;
  return false;
}

export function adHit(text: string): boolean {
  const low = text.toLowerCase();
  if (
    low.includes("sponsored by") || low.includes("brought to you by") || low.includes("this episode is sponsored") ||
    low.includes("advertisement") || low.includes("we'll be right back") || low.includes("we’ll be right back")
  ) return true;
  if (low.includes("support for this") && (low.includes("podcast") || low.includes("episode")) && (low.includes("comes") || low.includes("is provided"))) return true;
  for (const key of ["our sponsor", "our partner"]) {
    const i = low.indexOf(key);
    if (i >= 0) {
      const rest = low.slice(i + key.length);
      if (rest.startsWith(" is") || rest.startsWith(" are") || rest.startsWith("s is") || rest.startsWith("s are")) return true;
    }
  }
  const ci = low.indexOf("code");
  if (ci >= 0 && low.slice(0, ci).includes("use ")) return true;
  if (low.includes("promo code")) return true;
  const zh = text.indexOf("本节目由");
  if (zh >= 0) {
    const tail = Array.from(text.slice(zh + 4)).slice(0, 20).join("");
    if (tail.includes("赞助") || tail.includes("支持")) return true;
  }
  for (const key of ["感谢", "由"]) {
    let from = 0;
    for (;;) {
      const i = text.indexOf(key, from);
      if (i < 0) break;
      const at = i + key.length;
      const tail = Array.from(text.slice(at)).slice(0, 16).join("");
      if (tail.includes("赞助") || tail.includes("冠名")) return true;
      from = at;
    }
  }
  return ["优惠码", "折扣码", "专属链接", "广告时间", "广告之后"].some((k) => text.includes(k));
}

export function adStrong(text: string): boolean {
  const low = text.toLowerCase();
  if (low.includes("sponsored by") || low.includes("brought to you by") || low.includes("this episode is sponsored")) return true;
  const zh = text.indexOf("本节目由");
  if (zh >= 0) {
    const tail = Array.from(text.slice(zh + 4)).slice(0, 20).join("");
    return tail.includes("赞助") || tail.includes("支持");
  }
  return false;
}

function whyOf(text: string): string {
  const chars = Array.from(text);
  return chars.length > 42 ? chars.slice(0, 42).join("") + "…" : chars.join("");
}

export function analyzeAds(cues: Array<[start: number, end: number, text: string]>): AdRange[] {
  const hits: AdRange[] = [];
  for (const [start, end, text] of cues) {
    let tag: AdTag;
    if (adHit(text)) tag = TAG_AD;
    else if (promoHit(text)) tag = TAG_PROMO;
    else if (fillerHit(text)) tag = TAG_FILLER;
    else continue;
    hits.push({ start, end, why: whyOf(text), strong: adStrong(text), ai: false, tag });
  }
  const merged: AdRange[] = [];
  for (const h of hits) {
    const last = merged[merged.length - 1];
    if (last && last.tag === h.tag && h.start - last.end <= 8) {
      last.end = Math.max(last.end, h.end);
      last.strong = last.strong || h.strong;
    } else merged.push({ ...h });
  }
  const out: AdRange[] = [];
  for (const tag of [TAG_AD, TAG_PROMO, TAG_FILLER]) {
    const cap = tag === TAG_AD ? 5 : 4;
    const kept = merged
      .filter((r) => r.tag === tag)
      .filter((r) => r.end - r.start >= 6 || (tag === TAG_AD && r.strong))
      .slice(0, cap);
    out.push(...kept);
  }
  out.sort((a, b) => a.start - b.start || a.end - b.end);
  return out.map((r) => ({ ...r, start: Math.max(0, r.start - 1), end: r.end + 1 }));
}

export function mergeAdRanges(base: AdRange[], ai: AdRange[]): AdRange[] {
  const all = [...base, ...ai];
  all.sort((a, b) => a.start - b.start || a.end - b.end || tagName(a).localeCompare(tagName(b)));
  const out: AdRange[] = [];
  for (const r of all) {
    const last = out[out.length - 1];
    if (last && r.start <= last.end + 1 && tagName(last) === tagName(r)) {
      const keepWhy = last.ai && !r.ai ? r.why : last.why;
      last.start = Math.min(last.start, r.start);
      last.end = Math.max(last.end, r.end);
      last.strong = last.strong || r.strong;
      last.ai = last.ai || r.ai;
      last.why = keepWhy;
    } else out.push({ ...r });
  }
  return out;
}

export function applyAdEdits(auto: AdRange[], hidden: Array<[number, number]>, added: AdRange[]): AdRange[] {
  const base = auto.filter((r) => !hidden.some(([s, e]) => Math.abs(r.start - s) <= 1 && Math.abs(r.end - e) <= 1.5));
  return mergeAdRanges([...base, ...added], []);
}

// ---------- AI semantic ad scanning (ai_extra.rs) ----------

export function adsSystem(lang: string): string {
  return `You scan a podcast transcript for advertisement/sponsor breaks. The transcript lines are prefixed "[mm:ss] ". Find sponsor reads, host-read ads, brand promotions, promo/discount codes, app/product pitches, and clearly promotional partner segments, including soft host-read ads that never say the word "sponsored". Do NOT mark: the show introducing itself, subscription/patron asks unless they are a paid sponsor segment, topic mentions of companies without a pitch, or news/interview content. Be conservative: if unsure, skip. Return ONLY a JSON object, no markdown fences: {"ads":[{"start":"mm:ss","end":"mm:ss","why": string in ${lang} <= 24 characters}]}. Use the transcript timestamps, chronological, non-overlapping, each segment at least 4 seconds. If there are none, return {"ads":[]}.`;
}

export function adsUser(duration: number, lines: Array<[number, string]>): string {
  let out = `Episode duration: ${clock(duration)}\nTranscript:\n`;
  for (const [t, text] of lines) {
    const line = text.trim();
    if (!line) continue;
    out += `[${clock(t)}] ${line}\n`;
  }
  return out;
}

function clock(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const m = Math.floor(s / 60);
  const r = s % 60;
  return `${m}:${String(r).padStart(2, "0")}`;
}

function parseTime(v: any): number | null {
  if (typeof v === "number") return v >= 0 && Number.isFinite(v) ? v : null;
  if (typeof v !== "string") return null;
  const s = v.trim();
  if (!s) return null;
  const t = s.replace(/s$/, "").trim();
  if (/^\d+(\.\d+)?$/.test(t)) return Number(t);
  const parts = s.split(":").map((p) => Number(p.trim()));
  if (parts.length === 0 || parts.length > 3 || parts.some((n) => !Number.isFinite(n) || n < 0)) return null;
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  return parts[0];
}

/** Parse model-returned ad ranges; empty list is valid, malformed JSON throws. */
export function parseAiAds(text: string, duration: number): AdRange[] {
  const raw = extractJson(text);
  if (!raw) throw new Error("模型没有返回广告区间 JSON。");
  let v: any;
  try {
    v = JSON.parse(raw);
  } catch (e: any) {
    throw new Error(`广告区间 JSON 解析失败：${e?.message ?? e}`);
  }
  const arr = v?.ads ?? v?.ranges;
  if (!Array.isArray(arr)) throw new Error("模型返回缺少 ads 数组。");
  const cap = Number.isFinite(duration) && duration > 0 ? duration : Number.MAX_SAFE_INTEGER;
  const out: AdRange[] = [];
  for (const item of arr) {
    const s = parseTime(item?.start);
    const e = parseTime(item?.end);
    if (s === null || e === null) continue;
    const start = Math.min(cap, Math.max(0, s));
    const end = Math.min(cap, Math.max(0, e));
    if (end - start < 4 || end <= start) continue;
    const rawWhy = item?.why ?? item?.reason ?? item?.label ?? "AI 识别为广告口播";
    let why = typeof rawWhy === "string" ? rawWhy.trim() : "";
    why = why ? Array.from(why).slice(0, 42).join("") : "AI 识别为广告口播";
    out.push({ start, end, why, strong: false, ai: true, tag: "ad" });
  }
  out.sort((a, b) => a.start - b.start || a.end - b.end);
  const merged: AdRange[] = [];
  for (const r of out) {
    const last = merged[merged.length - 1];
    if (last && r.start <= last.end) last.end = Math.max(last.end, r.end);
    else merged.push({ ...r });
  }
  return merged;
}
