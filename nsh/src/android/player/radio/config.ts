// Declarative `now_playing_config` protocol ported from Android
// data/RadioNowPlayingConfig.kt: request URL/body/header templates, prepare
// token/cookie flows and response list/pick/when/pick_window/artwork rules.

import type { RadioNowPlaying } from "./nowplaying";
import {
  type JsonObject,
  asList,
  collectByKey,
  conditionMatches,
  extractArtwork,
  hasOwn,
  numericAt,
  optBoolean,
  optNumber,
  optObject,
  optString,
  parseJsonLenient,
  parseXmlFlat,
  resolvePath,
  textAt,
  valueAt,
} from "./configValues";
import { compactDateInZone, configZoneId, dateStringInZone, parseTimeMs } from "./configTime";

export interface NowPlayingRequest {
  method: string;
  url: string;
  headers: Record<string, string>;
  body: string | null;
}

export interface NowPlayingPrepared {
  vars: Record<string, string>;
  expiresAtMs: number | null;
}

function cleanTitle(raw: string): string {
  const text = (raw ?? "")
    .replace(/\u0000/g, " ")
    .replace(/[\u0001-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (text.length >= 2) {
    const first = text[0];
    const last = text[text.length - 1];
    if (
      (first === '"' && last === '"') ||
      (first === "'" && last === "'") ||
      (first === "“" && last === "”") ||
      (first === "‘" && last === "’")
    ) {
      return text.slice(1, -1).trim();
    }
  }
  return text;
}

/** 解析目录里的 now_playing 声明式配置；空白/非法 JSON/缺少 url 且无 prepare 时返回 null。 */
export function parseConfig(raw: string): JsonObject | null {
  const trimmed = (raw ?? "").trim();
  if (!trimmed) return null;
  let parsed: unknown;
  try {
    parsed = JSON.parse(trimmed);
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return null;
  const obj = parsed as JsonObject;
  const url = optString(obj, "url").trim();
  if (url || hasOwn(obj, "prepare")) return obj;
  return null;
}

export function configPollIntervalMs(rawConfig: string): number | null {
  const cfg = parseConfig(rawConfig);
  if (!cfg) return null;
  const sec = optNumber(cfg, "interval", 0);
  if (sec <= 0) return null;
  return Math.min(60_000, Math.max(15_000, Math.trunc(sec * 1000)));
}

// ---------- Request building ----------

function encodeTokenValue(value: string): string {
  return encodeURIComponent(value).replace(/%20/g, "%20");
}

function replaceTokens(template: string, replacements: Array<[string, string]>, urlEncode: boolean): string {
  let out = template;
  for (const [key, value] of replacements) {
    const replacement = urlEncode ? encodeTokenValue(value) : value;
    out = out.split(key).join(replacement);
  }
  return out;
}

export function buildNowPlayingRequest(
  config: JsonObject,
  vars: Record<string, string>,
  nowMs: number,
  zoneOverride?: string,
): NowPlayingRequest {
  const zone = zoneOverride ?? configZoneId(config);
  const date = dateStringInZone(nowMs, zone);
  const dateKst = compactDateInZone(nowMs, "Asia/Seoul");
  const replacements: Array<[string, string]> = [];
  for (const key of Object.keys(vars)) {
    replacements.push([key.startsWith("{") ? key : `{${key}}`, vars[key] ?? ""]);
  }
  replacements.push(["{ts}", String(nowMs)]);
  replacements.push(["{date}", date]);
  replacements.push(["{date_kst}", dateKst]);
  const method = optString(config, "method", "GET").trim().toUpperCase() || "GET";
  const url = replaceTokens(optString(config, "url").trim(), replacements, true);
  const headers: Record<string, string> = {};
  const headerObj = optObject(config, "headers");
  if (headerObj) {
    for (const key of Object.keys(headerObj)) {
      const raw = headerObj[key];
      const value =
        raw === null || raw === undefined
          ? ""
          : typeof raw === "string"
            ? raw
            : typeof raw === "number" || typeof raw === "boolean"
              ? String(raw)
              : "";
      if (key.trim() && value.trim()) headers[key] = value;
    }
  }
  let body: string | null = null;
  if (method === "POST" || hasOwn(config, "body")) {
    const rawBody = optString(config, "body");
    if (rawBody.trim()) body = replaceTokens(rawBody, replacements, false);
  }
  return { method, url, headers, body };
}

// ---------- Prepare ----------

export function prepareTtlMs(prepare: JsonObject): number {
  const ttl = optNumber(prepare, "ttl", 300);
  return Math.max(30, ttl) * 1000;
}

export function parsePrepared(prepare: JsonObject, raw: string, _nowMs: number): NowPlayingPrepared {
  const root = parseJsonLenient(raw);
  if (root === null) return { vars: {}, expiresAtMs: null };
  const listPath = optString(prepare, "list").trim();
  const findKey = optString(prepare, "find_key").trim();
  const base = listPath === "" ? root : resolvePath(root, listPath);
  let items: unknown[] = asList(base);
  if (findKey !== "") {
    const found: JsonObject[] = [];
    collectByKey(root, findKey, found);
    items = found;
  }
  const pick = optObject(prepare, "pick");
  const chosen = pick ? items.find((item) => conditionMatches(pick, item)) : items[0];
  if (chosen === undefined || chosen === null) return { vars: {}, expiresAtMs: null };
  const vars: Record<string, string> = {};
  const extract = optObject(prepare, "extract");
  if (extract) {
    for (const name of Object.keys(extract)) {
      const path = optString(extract, name).trim();
      const value = textAt(chosen, path);
      if (value.trim() !== "") vars[name] = value;
    }
  }
  let expiresAtMs: number | null = null;
  const expireAt = optString(prepare, "expire_at").trim();
  if (expireAt !== "") {
    expiresAtMs = parseTimeMs(textAt(chosen, expireAt), configZoneId(prepare));
  }
  return { vars, expiresAtMs };
}

// ---------- Response parsing ----------

function startedAtMs(config: JsonObject, item: unknown, zone: string): number | null {
  const path = optString(config, "started_at").trim() || "timestamp";
  return parseTimeMs(valueAt(item, path), zone);
}

function endsAtMs(config: JsonObject, item: unknown, startedMs: number | null, zone: string): number | null {
  const endsPath = optString(config, "ends_at").trim();
  if (endsPath !== "") {
    const explicit = parseTimeMs(valueAt(item, endsPath), zone);
    if (explicit !== null) return explicit;
  }
  const durationPath = optString(config, "duration").trim();
  if (durationPath !== "") {
    const dur = numericAt(item, durationPath);
    if (dur !== null && dur > 0) {
      const durMs = dur >= 100_000 ? Math.trunc(dur) : Math.trunc(dur * 1000);
      if (startedMs !== null) return startedMs + durMs;
      return null;
    }
  }
  return null;
}

function maxByStart(entries: Array<{ item: unknown; started: number; ends: number }>): unknown {
  let best = entries[0];
  for (let i = 1; i < entries.length; i++) {
    if (entries[i]!.started > best!.started) best = entries[i];
  }
  return best ? best.item : null;
}

function pickWindowItem(config: JsonObject, items: unknown[], nowMs: number, zone: string): unknown {
  const withTime: Array<{ item: unknown; started: number; ends: number }> = [];
  for (const item of items) {
    const started = startedAtMs(config, item, zone);
    if (started === null) continue;
    const ends = endsAtMs(config, item, started, zone) ?? Number.MAX_SAFE_INTEGER;
    withTime.push({ item, started, ends });
  }
  if (withTime.length === 0) return items[0] ?? null;
  const expireMs = Math.max(0, optNumber(config, "expire_after_end", 0)) * 1000;
  const active = withTime.filter((e) => e.started <= nowMs && nowMs <= e.ends + expireMs);
  if (active.length > 0) return maxByStart(active);
  // 节目单式列表在曲目间隙可能没有严格 active 项：取最近一个已开始且未超过宽限期的条目。
  const grace = Math.max(expireMs, 60_000);
  const recent = withTime.filter((e) => e.started <= nowMs && nowMs <= e.ends + grace);
  if (recent.length > 0) return maxByStart(recent);
  const startedAlready = withTime.filter((e) => e.started <= nowMs);
  return startedAlready.length > 0 ? maxByStart(startedAlready) : null;
}

export function parseConfiguredResponse(
  config: JsonObject,
  raw: string,
  stationId: string,
  nowMs: number,
  source: string,
  vars: Record<string, string>,
  requestUrl: string,
): RadioNowPlaying | null {
  const zone = configZoneId(config);
  const format = optString(config, "format").trim().toLowerCase();
  const root: unknown = format === "xml" ? parseXmlFlat(raw) : parseJsonLenient(raw);
  if (root === null || root === undefined) return null;
  const listPath = optString(config, "list").trim();
  const findKey = optString(config, "find_key").trim();
  let items: unknown[] = listPath === "" ? asList(root) : asList(resolvePath(root, listPath));
  if (findKey !== "") {
    const found: JsonObject[] = [];
    collectByKey(root, findKey, found);
    items = found;
  }
  if (items.length === 0) return null;

  const whenCond = optObject(config, "when");
  if (whenCond) {
    const path = optString(whenCond, "path");
    const onRoot = path.trim() !== "" && resolvePath(root, path) !== null;
    if (onRoot) {
      if (!conditionMatches(whenCond, root)) return null;
    } else {
      items = items.filter((item) => conditionMatches(whenCond, item));
      if (items.length === 0) return null;
    }
  }
  const pick = optObject(config, "pick");
  if (pick) {
    const matched = items.find((item) => conditionMatches(pick, item));
    if (matched === undefined) return null;
    items = [matched];
  }

  const expireAfterEndMs = hasOwn(config, "expire_after_end") ? Math.max(0, optNumber(config, "expire_after_end", 0)) * 1000 : null;
  const pickWindow = optBoolean(config, "pick_window", false);
  const sortDescPath = optString(config, "sort_desc").trim();
  const startOffsetPath = optString(config, "start_offset").trim();
  const baseTimeVar = optString(config, "base_time_var").trim();
  const baseMs = baseTimeVar !== "" ? parseTimeMs(vars[baseTimeVar], zone) : null;

  let ordered = items;
  if (sortDescPath !== "") {
    ordered = items
      .map((item, idx) => ({ item, idx, value: numericAt(item, sortDescPath) }))
      .sort((a, b) => {
        const av = a.value ?? Number.NEGATIVE_INFINITY;
        const bv = b.value ?? Number.NEGATIVE_INFINITY;
        if (av === bv) return a.idx - b.idx;
        return bv - av;
      })
      .map((x) => x.item);
  }
  let chosen: unknown;
  if (startOffsetPath !== "" && baseMs !== null) {
    chosen = ordered.find((item) => {
      const off = numericAt(item, startOffsetPath);
      if (off === null) return false;
      const offMs = off >= 1_000_000_000 ? Math.trunc(off) : Math.trunc(off * 1000);
      return baseMs + offMs <= nowMs;
    });
  } else if (pickWindow) {
    chosen = pickWindowItem(config, ordered, nowMs, zone);
  } else {
    chosen = ordered[0];
  }
  if (chosen === undefined || chosen === null) return null;

  const titlePath = optString(config, "title", "title").trim();
  const artistPath = optString(config, "artist", "artist").trim();
  const title = cleanTitle(textAt(chosen, titlePath)).slice(0, 160);
  if (!title) return null;
  const artist = cleanTitle(textAt(chosen, artistPath)).slice(0, 120);

  // 绝对时间 + expire_after_end：超过曲目结束后的宽限期视为旧数据，交给 ICY/节目单兜底。
  if (expireAfterEndMs !== null) {
    const startedMs = startedAtMs(config, chosen, zone);
    const endsMs = endsAtMs(config, chosen, startedMs, zone);
    if (endsMs !== null && nowMs > endsMs + expireAfterEndMs) return null;
  }

  const cover = extractArtwork(config, chosen, requestUrl);
  return {
    stationId,
    title,
    artist,
    album: "",
    coverUrl: cover,
    source: source || "电台实时元数据",
    raw: [artist, title].filter(Boolean).join(" - "),
    fetchedAt: nowMs,
  };
}
