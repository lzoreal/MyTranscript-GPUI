// 声明式音源协议（audioSource）与首页插槽选台：模板渲染、JSON 响应映射、纯逻辑无 IO。
// 与 crates/mt-core/src/audio_plugins.rs 行为对齐。

import type { RadioStation } from "../data/radio";
import type {
  AudioFieldMap,
  AudioFilterSpec,
  AudioQuerySpec,
  AudioSourceSpec,
  AudioTrack,
  AudioWork,
  DeclarativeSlotConfig,
} from "./types";

export const MAX_AUDIO_WORKS = 60;
export const MAX_AUDIO_TRACKS = 300;
export const MAX_AUDIO_TEXT = 4000;
export const MAX_AUDIO_RESPONSE_BYTES = 2 * 1024 * 1024;

function isObject(value: unknown): value is Record<string, any> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function validPathText(path: string): boolean {
  if (!path) return false;
  return path.split(".").every((seg) => seg.length > 0 && /^[A-Za-z0-9_*-]+$/.test(seg));
}

function validateHttpsTemplate(url: unknown, label: string, errors: string[]): string {
  if (typeof url !== "string") {
    errors.push(`${label} 必须使用 https://`);
    return "";
  }
  if (url.length > 600) errors.push(`${label} 过长`);
  if (!url.startsWith("https://")) errors.push(`${label} 必须使用 https://`);
  if (/[\s\u0000-\u001f\u007f]/.test(url)) errors.push(`${label} 不能包含空白或控制字符`);
  const rest = url.startsWith("https://") ? url.slice(8) : url;
  const host = rest.split(/[/?#]/)[0] ?? "";
  if (!host) errors.push(`${label} 缺少主机名`);
  return url;
}

function validateFilter(raw: unknown, errors: string[]): AudioFilterSpec | undefined {
  if (raw === undefined || raw === null) return undefined;
  if (!isObject(raw)) {
    errors.push("audioSource.filter 必须是对象");
    return undefined;
  }
  const path = typeof raw.path === "string" ? raw.path : "";
  if (!validPathText(path)) errors.push("audioSource 条目路径需为点分隔的字段名或数组下标");
  if (path.length > 120) errors.push("audioSource.filter.path 路径过长");
  const out: AudioFilterSpec = { path };
  let any = false;
  for (const key of ["equals", "endsWith", "contains"] as const) {
    const value = raw[key];
    if (value === undefined || value === null) continue;
    if (typeof value !== "string") {
      errors.push("audioSource.filter 条件必须是字符串");
      continue;
    }
    if (value.length > 120) errors.push("audioSource.filter 条件过长");
    out[key] = value;
    any = true;
  }
  if (!any) errors.push("audioSource.filter 至少需要 equals / endsWith / contains 之一");
  return out;
}

function validateMap(raw: unknown, errors: string[]): AudioFieldMap {
  const map = isObject(raw) ? raw : {};
  if (!isObject(raw)) errors.push("audioSource.map 必须是对象");
  const id = typeof map.id === "string" ? map.id : "";
  const title = typeof map.title === "string" ? map.title : "";
  if (!validPathText(id)) errors.push("audioSource 条目路径需为点分隔的字段名或数组下标");
  if (!validPathText(title)) errors.push("audioSource 条目路径需为点分隔的字段名或数组下标");
  const out: AudioFieldMap = { id, title };
  for (const key of ["artist", "album", "cover", "stream", "durationSeconds"] as const) {
    const value = map[key];
    if (value === undefined || value === null) continue;
    if (typeof value !== "string") {
      errors.push(`audioSource.map.${key} 必须是字段路径字符串`);
      continue;
    }
    if (value.length > 200) errors.push(`audioSource.map.${key} 过长`);
    if (key === "stream" && value === "") {
      errors.push("audioSource.map.stream 不能为空");
      continue;
    }
    const isTemplate = key === "stream" && value.includes("{");
    if (!isTemplate && !validPathText(value)) {
      errors.push(`audioSource.map.${key} 不是合法的字段路径`);
      continue;
    }
    out[key] = value;
  }
  if (map.stream === "") {
    // 已在循环中报错，避免重复。
  }
  return out;
}

function validateQuery(raw: unknown, detail: boolean, errors: string[]): AudioQuerySpec | undefined {
  if (!isObject(raw)) {
    errors.push(detail ? "audioSource.detail 必须是对象" : "audioSource.search 必须是对象");
    return undefined;
  }
  const label = detail ? "audioSource.detail.url" : "audioSource.search.url";
  const url = validateHttpsTemplate(raw.url, label, errors);
  const items = typeof raw.items === "string" ? raw.items : "";
  if (!validPathText(items)) errors.push("audioSource 条目路径需为点分隔的字段名或数组下标");
  if (items.length > 120) errors.push("audioSource.items 路径过长");
  const filter = validateFilter(raw.filter, errors);
  const map = validateMap(raw.map, errors);
  const out: AudioQuerySpec = { url, items, map };
  if (filter) out.filter = filter;
  return out;
}

/** 校验并规范化 audioSource；权限对齐由调用方检查。 */
export function normalizeAudioSourceSpec(raw: unknown, errors: string[]): AudioSourceSpec | undefined {
  if (!isObject(raw)) {
    errors.push("audioSource 必须是对象");
    return undefined;
  }
  if (raw.media !== "music" && raw.media !== "audiobook") {
    errors.push("audioSource.media 只能是 music 或 audiobook");
  }
  const search = validateQuery(raw.search, false, errors);
  const detail = raw.detail === undefined || raw.detail === null ? undefined : validateQuery(raw.detail, true, errors);
  if (!search) return undefined;
  const out: AudioSourceSpec = { media: raw.media === "audiobook" ? "audiobook" : "music", search };
  if (detail) out.detail = detail;
  return out;
}

/** 按点路径取值：对象取键、数组取数字下标。 */
export function resolvePath(root: unknown, path: string): unknown {
  let cur: unknown = root;
  for (const seg of path.split(".")) {
    if (!seg) return undefined;
    if (Array.isArray(cur)) {
      const idx = Number(seg);
      if (!Number.isInteger(idx) || idx < 0 || idx >= cur.length) return undefined;
      cur = cur[idx];
    } else if (isObject(cur)) {
      if (!(seg in cur)) return undefined;
      cur = cur[seg];
    } else {
      return undefined;
    }
  }
  return cur;
}

function scalarString(value: unknown): string {
  if (typeof value === "string") return value.trim();
  if (typeof value === "number" || typeof value === "boolean") return String(value);
  return "";
}

export function fieldString(item: unknown, path?: string): string {
  if (!path) return "";
  return scalarString(resolvePath(item, path)).slice(0, MAX_AUDIO_TEXT);
}

export function encodeComponent(input: string): string {
  const bytes = new TextEncoder().encode(input);
  let out = "";
  for (const byte of bytes) {
    const keep =
      (byte >= 0x30 && byte <= 0x39) ||
      (byte >= 0x41 && byte <= 0x5a) ||
      (byte >= 0x61 && byte <= 0x7a) ||
      byte === 0x2d ||
      byte === 0x5f ||
      byte === 0x2e ||
      byte === 0x7e;
    out += keep ? String.fromCharCode(byte) : `%${byte.toString(16).toUpperCase().padStart(2, "0")}`;
  }
  return out;
}

/** `{name}` 模板替换；找不到变量时保留原样。 */
export function renderTemplate(tpl: string, vars: ReadonlyArray<readonly [string, string]>, encode = false): string {
  let out = "";
  let i = 0;
  while (i < tpl.length) {
    if (tpl[i] === "{") {
      const end = tpl.indexOf("}", i + 1);
      if (end > i) {
        const key = tpl.slice(i + 1, end);
        const found = vars.find(([k]) => k === key);
        if (found) {
          out += encode ? encodeComponent(found[1]) : found[1];
          i = end + 1;
          continue;
        }
      }
    }
    out += tpl[i];
    i++;
  }
  return out;
}

function itemVars(item: unknown): Array<[string, string]> {
  const out: Array<[string, string]> = [];
  if (isObject(item)) {
    for (const [key, value] of Object.entries(item)) {
      if (typeof value === "string" || typeof value === "number" || typeof value === "boolean") {
        out.push([key, scalarString(value)]);
      }
    }
  }
  return out;
}

function workVars(work: AudioWork): Array<[string, string]> {
  return [
    ["workId", work.id],
    ["id", work.id],
    ["workTitle", work.title],
    ["workArtist", work.artist],
    ["workCover", work.cover],
  ];
}

function mapField(item: unknown, spec: string, vars: ReadonlyArray<readonly [string, string]>, template: boolean): string {
  if (template && spec.includes("{")) {
    return renderTemplate(spec, [...vars, ...itemVars(item)], true);
  }
  const raw = fieldString(item, spec);
  if (template && raw.includes("{")) {
    return renderTemplate(raw, [...vars, ...itemVars(item)], true);
  }
  return raw;
}

function httpsOrEmpty(value: string): string {
  const s = value.trim();
  if (s.startsWith("https://") && !/[\s\u0000-\u001f\u007f]/.test(s)) return s;
  return "";
}

export function parseDuration(raw: string): number | undefined {
  const s = raw.trim();
  if (!s) return undefined;
  const max = 86_400 * 30;
  if (s.includes(":")) {
    let total = 0;
    let parts = 0;
    for (const seg of s.split(":")) {
      const n = Number(seg.trim());
      if (!Number.isFinite(n) || n < 0) return undefined;
      total = total * 60 + n;
      parts++;
    }
    if (parts >= 2 && total < max) return Math.round(total);
    return undefined;
  }
  const n = Number(s);
  if (Number.isFinite(n) && n >= 0 && n < max) return Math.round(n);
  return undefined;
}

function filterPass(filter: AudioFilterSpec | undefined, item: unknown): boolean {
  if (!filter) return true;
  const val = fieldString(item, filter.path);
  if (filter.equals !== undefined && val !== filter.equals) return false;
  if (filter.endsWith !== undefined && !val.endsWith(filter.endsWith)) return false;
  if (filter.contains !== undefined && !val.includes(filter.contains)) return false;
  return true;
}

function arrayAt(root: unknown, path: string): unknown[] {
  const found = resolvePath(root, path);
  if (Array.isArray(found)) return found;
  if (found === undefined || found === null) throw new Error("响应里没有找到条目路径");
  throw new Error("响应里的条目路径不是数组");
}

export function parseWorks(pluginId: string, spec: AudioSourceSpec, root: unknown): AudioWork[] {
  const arr = arrayAt(root, spec.search.items);
  const out: AudioWork[] = [];
  const seen = new Set<string>();
  for (const item of arr) {
    if (out.length >= MAX_AUDIO_WORKS) break;
    if (!isObject(item) || !filterPass(spec.search.filter, item)) continue;
    const map = spec.search.map;
    const id = fieldString(item, map.id);
    const title = fieldString(item, map.title);
    if (!id || !title || seen.has(id)) continue;
    seen.add(id);
    const stream = httpsOrEmpty(mapField(item, map.stream ?? "", [], true));
    const cover = httpsOrEmpty(fieldString(item, map.cover));
    const durationRaw = map.durationSeconds ? fieldString(item, map.durationSeconds) : "";
    const durationSeconds = durationRaw ? parseDuration(durationRaw) : undefined;
    const work: AudioWork = {
      pluginId,
      id,
      title,
      artist: fieldString(item, map.artist),
      album: fieldString(item, map.album),
      cover,
      stream,
    };
    if (durationSeconds !== undefined) work.durationSeconds = durationSeconds;
    out.push(work);
  }
  return out;
}

export function parseTracks(pluginId: string, spec: AudioSourceSpec, work: AudioWork, root: unknown): AudioTrack[] {
  const detail = spec.detail;
  if (!detail) throw new Error("该音源没有声明详情接口");
  const arr = arrayAt(root, detail.items);
  const vars = workVars(work);
  const out: AudioTrack[] = [];
  const seen = new Set<string>();
  for (const item of arr) {
    if (out.length >= MAX_AUDIO_TRACKS) break;
    if (!isObject(item) || !filterPass(detail.filter, item)) continue;
    const map = detail.map;
    const id = fieldString(item, map.id);
    if (!id || seen.has(id)) continue;
    let title = fieldString(item, map.title);
    if (!title) title = id;
    const stream = httpsOrEmpty(mapField(item, map.stream ?? "", vars, true));
    if (!stream) continue;
    seen.add(id);
    const cover = httpsOrEmpty(fieldString(item, map.cover));
    const artistRaw = fieldString(item, map.artist);
    const albumRaw = fieldString(item, map.album);
    const durationRaw = map.durationSeconds ? fieldString(item, map.durationSeconds) : "";
    const durationSeconds = durationRaw ? parseDuration(durationRaw) : undefined;
    const track: AudioTrack = {
      pluginId,
      workId: work.id,
      id,
      title,
      artist: artistRaw || work.artist,
      album: albumRaw || work.title,
      cover: cover || work.cover,
      stream,
    };
    if (durationSeconds !== undefined) track.durationSeconds = durationSeconds;
    out.push(track);
  }
  return out;
}

export function searchUrl(spec: AudioSourceSpec, query: string): string {
  const q = encodeComponent(query.trim());
  return spec.search.url.split("{query}").join(q);
}

export function detailUrl(spec: AudioSourceSpec, work: AudioWork): string | null {
  if (!spec.detail) return null;
  return renderTemplate(spec.detail.url, workVars(work), true);
}

export function parseJsonResponse(raw: string): unknown {
  try {
    return JSON.parse(raw);
  } catch (err) {
    throw new Error(`响应不是有效的 JSON：${err instanceof Error ? err.message : String(err)}`);
  }
}

/** 首页插槽声明式插件选台：按分类与子分类过滤，不足时回退到仅分类匹配，按名称去重。 */
export function pickStationsForSlot(config: DeclarativeSlotConfig, stations: readonly RadioStation[]): RadioStation[] {
  const limit = config.limit ?? 4;
  const cats = config.categories ?? [];
  const subs = config.subcategories ?? [];
  const matched = stations.filter((s) => {
    const catOk = cats.length === 0 || cats.some((c) => s.categories.includes(c));
    const subOk = subs.length === 0 || subs.some((c) => s.subcategories.includes(c));
    return catOk && subOk;
  });
  const pool =
    matched.length >= limit
      ? matched
      : stations.filter((s) => cats.length === 0 || cats.some((c) => s.categories.includes(c)));
  const seen = new Set<string>();
  const out: RadioStation[] = [];
  for (const s of pool) {
    if (seen.has(s.name)) continue;
    seen.add(s.name);
    out.push(s);
    if (out.length >= limit) break;
  }
  return out;
}
