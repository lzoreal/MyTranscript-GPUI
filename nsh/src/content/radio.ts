// Radio catalog domain: normalization, search/filter, sorting/grouping and
// remote full/delta synchronization aligned with desktop src/feed/radio.rs and
// Android data/RadioRepository.kt.

import type { RadioStation } from "../data/radio";
import { categoryLabel } from "../data/content";

export type RadioSort = "default" | "name" | "bitrate" | "quality";
export type RadioGroupBy = "none" | "country" | "language" | "category";

export interface RadioFilterState {
  query: string;
  category: string;
  country: string;
  language: string;
  tag: string;
  favoritesOnly?: boolean;
  historyOnly?: boolean;
}

export interface RadioGroup {
  key: string;
  label: string;
  stations: RadioStation[];
}

export const RADIO_SORT_LABELS: Array<{ id: RadioSort; label: string }> = [
  { id: "default", label: "默认" },
  { id: "name", label: "名称" },
  { id: "bitrate", label: "码率" },
  { id: "quality", label: "质量" },
];

export const RADIO_GROUP_LABELS: Array<{ id: RadioGroupBy; label: string }> = [
  { id: "none", label: "不分组" },
  { id: "country", label: "国家" },
  { id: "language", label: "语言" },
  { id: "category", label: "分类" },
];

const REMOTE_BASE = "https://lzoreal.github.io/MyTranscript-GPUI/data/";
export const RADIO_REMOTE = {
  base: REMOTE_BASE,
  fullVersion: REMOTE_BASE + "radio-catalog-full-version.json",
  full: REMOTE_BASE + "radio-catalog-full.json",
  updateVersion: REMOTE_BASE + "radio-catalog-version.json",
  update: REMOTE_BASE + "radio-catalog-update.json",
} as const;

export const RADIO_CATALOG_VERSION_URL = RADIO_REMOTE.fullVersion;
export const RADIO_CATALOG_FULL_URL = RADIO_REMOTE.full;
export const RADIO_CATALOG_UPDATE_URL = RADIO_REMOTE.update;

export interface RadioVersionDoc {
  schema: number;
  generatedAt: string;
  deltas: RadioDeltaRef[];
}

export interface RadioDeltaRef {
  from: string;
  to: string;
  file: string;
}

export interface RadioDeltaDoc {
  schema: number;
  from: string;
  to: string;
  stations: unknown[];
  removed: string[];
}

export interface RadioUpdateDoc {
  schema: number;
  stations: unknown[];
}

export interface RadioSyncOutcome {
  kind: "up-to-date" | "updated";
  version: string;
  stations: RadioStation[] | null;
  appliedDeltas: number;
  source: "delta" | "full" | "none";
}

function text(value: unknown): string {
  return typeof value === "string" ? value.trim() : value === null || value === undefined ? "" : String(value).trim();
}

function stringList(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  const out: string[] = [];
  const seen = new Set<string>();
  for (const item of value) {
    const s = text(item);
    if (!s || seen.has(s)) continue;
    seen.add(s);
    out.push(s);
  }
  return out;
}

export function decodeHtmlEntities(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#\d+|amp|lt|gt|quot|apos|nbsp);/gi, (match, body: string) => {
    const lower = body.toLowerCase();
    if (lower === "amp") return "&";
    if (lower === "lt") return "<";
    if (lower === "gt") return ">";
    if (lower === "quot") return '"';
    if (lower === "apos") return "'";
    if (lower === "nbsp") return " ";
    if (lower.startsWith("#x")) {
      const code = Number.parseInt(lower.slice(2), 16);
      return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : match;
    }
    if (lower.startsWith("#")) {
      const code = Number.parseInt(lower.slice(1), 10);
      return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : match;
    }
    return match;
  });
}

function cleanUrl(value: unknown): string {
  const raw = text(value);
  if (!raw) return "";
  const hash = raw.indexOf("#");
  return decodeHtmlEntities(hash >= 0 ? raw.slice(0, hash) : raw);
}

/** Normalizes one shared-seed / remote row into the host station model. */
export function normalizeStation(raw: unknown, requireCore = true): RadioStation | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const row = raw as Record<string, any>;
  const id = text(row.stationuuid ?? row.id);
  const name = decodeHtmlEntities(text(row.name));
  const url = cleanUrl(row.url_resolved ?? row.url);
  if (requireCore && (!id || !name || !url)) return null;

  const bitrateRaw = Number(row.bitrate);
  const bitrate = Number.isFinite(bitrateRaw) ? Math.max(0, Math.min(1024, Math.floor(bitrateRaw))) : 0;
  const categories = stringList(row.categories);
  const subcategories = stringList(row.subcategories);
  const legacyIds = stringList(row.legacy_ids ?? row.legacyIds);
  const altUrls = stringList(row.alt_urls ?? row.altUrls).map(cleanUrl).filter(Boolean);
  const countryCode = text(row.country_code ?? row.countryCode).toUpperCase();
  const language = text(row.language);
  const sourceTags = text(row.source_tags ?? row.sourceTags);
  const homepageRaw = text(row.homepage_raw ?? row.homepageRaw);
  const lyricsOffset = Number(row.lyrics_offset_ms ?? row.lyricsOffsetMs);

  const station: RadioStation = {
    id,
    name,
    url,
    tags: text(row.tags),
    country: decodeHtmlEntities(text(row.country)),
    city: decodeHtmlEntities(text(row.city)),
    favicon: cleanUrl(row.favicon),
    codec: text(row.codec).toUpperCase(),
    bitrate,
    countryCode,
    categories,
    subcategories,
    homepage: cleanUrl(row.homepage),
  };
  if (language) station.language = language;
  if (legacyIds.length > 0) station.legacyIds = legacyIds;
  if (altUrls.length > 0) station.altUrls = altUrls;
  if (sourceTags) station.sourceTags = sourceTags;
  if (homepageRaw) station.homepageRaw = homepageRaw;
  const epgConfig = text(row.epg_config ?? row.epgConfig);
  if (epgConfig) station.epgConfig = epgConfig;
  const nowPlayingConfig = text(row.now_playing_config ?? row.nowPlayingConfig);
  if (nowPlayingConfig) station.nowPlayingConfig = nowPlayingConfig;
  const metaType = text(row.meta_type ?? row.metaType);
  if (metaType) station.metaType = metaType;
  if (Number.isFinite(lyricsOffset) && lyricsOffset > 0) station.lyricsOffsetMs = Math.floor(lyricsOffset);
  if (row.hq === true) station.hq = true;
  return station;
}

export function normalizeStations(raw: unknown): RadioStation[] {
  if (!Array.isArray(raw)) return [];
  const out: RadioStation[] = [];
  const seen = new Set<string>();
  for (const row of raw) {
    const station = normalizeStation(row);
    if (!station || seen.has(station.id)) continue;
    seen.add(station.id);
    out.push(station);
  }
  return out;
}

export function buildLegacyIdMap(stations: readonly RadioStation[]): Map<string, string> {
  const map = new Map<string, string>();
  for (const station of stations) {
    for (const legacy of station.legacyIds ?? []) {
      if (legacy && legacy !== station.id) map.set(legacy, station.id);
    }
  }
  return map;
}

/** Resolves old station IDs (merged in P2) to their surviving station ID. */
export function migrateStationIds(ids: readonly string[], stations: readonly RadioStation[]): string[] {
  const legacy = buildLegacyIdMap(stations);
  const known = new Set(stations.map((s) => s.id));
  const out: string[] = [];
  const seen = new Set<string>();
  for (const raw of ids) {
    let id = raw;
    for (let guard = 0; guard < 8; guard++) {
      const next = legacy.get(id);
      if (!next || next === id) break;
      id = next;
    }
    if (!known.has(id) || seen.has(id)) continue;
    seen.add(id);
    out.push(id);
  }
  return out;
}

export function findStationById(stations: readonly RadioStation[], id: string): RadioStation | undefined {
  const direct = stations.find((s) => s.id === id);
  if (direct) return direct;
  const migrated = buildLegacyIdMap(stations).get(id);
  return migrated ? stations.find((s) => s.id === migrated) : undefined;
}

export function languageList(station: RadioStation): string[] {
  return (station.language ?? "")
    .split(/[,，]/)
    .map((v) => v.trim().toLowerCase())
    .filter(Boolean);
}

export function matchesStationQuery(station: RadioStation, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  const haystack = [
    station.name,
    station.tags,
    station.country,
    station.city,
    station.countryCode,
    station.codec,
    station.language ?? "",
    station.sourceTags ?? "",
  ]
    .join(" ")
    .toLowerCase();
  return haystack.includes(q);
}

export function matchesRadioFilter(station: RadioStation, filter: RadioFilterState): boolean {
  if (filter.category !== "all") {
    if (filter.category.startsWith("sub:")) {
      const sub = filter.category.slice(4);
      if (!station.subcategories.includes(sub)) return false;
    } else if (!station.categories.includes(filter.category)) {
      return false;
    }
  }
  if (filter.country && filter.country !== "all") {
    const code = filter.country.toUpperCase();
    if (station.countryCode.toUpperCase() !== code && station.country !== filter.country) return false;
  }
  if (filter.language && filter.language !== "all") {
    const wanted = filter.language.toLowerCase();
    if (!languageList(station).some((item) => item === wanted)) return false;
  }
  if (filter.tag && filter.tag !== "all") {
    const wanted = filter.tag.toLowerCase();
    const tags = station.tags.toLowerCase();
    const sourceTags = (station.sourceTags ?? "").toLowerCase();
    if (!tags.includes(wanted) && !sourceTags.includes(wanted)) return false;
  }
  if (!matchesStationQuery(station, filter.query)) return false;
  return true;
}

export function filterRadioStations(stations: readonly RadioStation[], filter: RadioFilterState): RadioStation[] {
  return stations.filter((station) => matchesRadioFilter(station, filter));
}

/** Deterministic quality score used by the explicit "quality" sort and desktop's all tab. */
export function radioQualityScore(station: RadioStation): number {
  let score = 0;
  if (station.hq) score += 30;
  if (station.url.toLowerCase().startsWith("https://")) score += 8;
  if (station.favicon) score += 5;
  if (station.homepage) score += 4;
  if (station.language) score += 4;
  if (station.countryCode) score += 2;
  if (station.country) score += 1;
  score += Math.min(10, station.bitrate / 32);
  if (station.codec === "MP3" || station.codec === "AAC" || station.codec === "HLS") score += 2;
  return score;
}

export function sortRadioStations(stations: readonly RadioStation[], sort: RadioSort): RadioStation[] {
  const indexed = stations.map((station, index) => ({ station, index }));
  if (sort === "default") return indexed.map((item) => item.station);
  const cmp = (a: { station: RadioStation; index: number }, b: { station: RadioStation; index: number }): number => {
    if (sort === "name") {
      const byName = a.station.name.localeCompare(b.station.name, "zh-Hans-CN");
      return byName !== 0 ? byName : a.index - b.index;
    }
    if (sort === "bitrate") {
      const diff = b.station.bitrate - a.station.bitrate;
      return diff !== 0 ? diff : a.index - b.index;
    }
    const diff = radioQualityScore(b.station) - radioQualityScore(a.station);
    return diff !== 0 ? diff : a.index - b.index;
  };
  indexed.sort(cmp);
  return indexed.map((item) => item.station);
}

export function radioGroupKey(station: RadioStation, group: RadioGroupBy): { key: string; label: string } {
  if (group === "country") {
    const label = station.country || station.countryCode || "未知国家";
    return { key: `country:${station.countryCode || label}`, label };
  }
  if (group === "language") {
    const first = languageList(station)[0];
    return first ? { key: `language:${first}`, label: first } : { key: "language:__unknown", label: "未标注语言" };
  }
  if (group === "category") {
    const first = station.categories[0];
    return first ? { key: `category:${first}`, label: categoryLabel(first) } : { key: "category:__none", label: "未分类" };
  }
  return { key: "all", label: "全部" };
}

export function groupRadioStations(stations: readonly RadioStation[], group: RadioGroupBy): RadioGroup[] {
  if (group === "none") return [];
  const map = new Map<string, RadioGroup>();
  for (const station of stations) {
    const { key, label } = radioGroupKey(station, group);
    const existing = map.get(key);
    if (existing) existing.stations.push(station);
    else map.set(key, { key, label, stations: [station] });
  }
  return Array.from(map.values());
}

export function parseRadioVersionDoc(raw: string | unknown): RadioVersionDoc | null {
  let value: unknown = raw;
  if (typeof raw === "string") {
    try {
      value = JSON.parse(raw);
    } catch {
      return null;
    }
  }
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const doc = value as Record<string, any>;
  if (doc.schema !== 1) return null;
  const generatedAt = text(doc.generatedAt);
  if (!generatedAt) return null;
  const deltas: RadioDeltaRef[] = [];
  if (Array.isArray(doc.deltas)) {
    for (const item of doc.deltas) {
      if (!item || typeof item !== "object") continue;
      const from = text((item as any).from);
      const to = text((item as any).to);
      const file = text((item as any).file);
      if (from && to && file) deltas.push({ from, to, file });
    }
  }
  return { schema: 1, generatedAt, deltas };
}

export function parseRadioDeltaDoc(raw: string | unknown): RadioDeltaDoc | null {
  let value: unknown = raw;
  if (typeof raw === "string") {
    try {
      value = JSON.parse(raw);
    } catch {
      return null;
    }
  }
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const doc = value as Record<string, any>;
  if (doc.schema !== 1) return null;
  const from = text(doc.from);
  const to = text(doc.to);
  if (!from || !to) return null;
  return {
    schema: 1,
    from,
    to,
    stations: Array.isArray(doc.stations) ? doc.stations : [],
    removed: Array.isArray(doc.removed) ? doc.removed.map(text).filter(Boolean) : [],
  };
}

export function parseRadioUpdateDoc(raw: string | unknown): RadioUpdateDoc | null {
  let value: unknown = raw;
  if (typeof raw === "string") {
    try {
      value = JSON.parse(raw);
    } catch {
      return null;
    }
  }
  if (!value || typeof value !== "object" || Array.isArray(value)) return null;
  const doc = value as Record<string, any>;
  if (doc.schema !== 1 || !Array.isArray(doc.stations)) return null;
  const stations = doc.stations.filter((row: any) => row && typeof row === "object" && text(row.stationuuid));
  if (stations.length === 0) return null;
  return { schema: 1, stations };
}

/** Applies a schema=1 delta on top of the full catalog; returns null on mismatch. */
export function applyRadioDelta(
  stations: readonly RadioStation[],
  deltaRaw: string | unknown,
  expectedFrom: string,
  expectedTo: string,
): RadioStation[] | null {
  const doc = parseRadioDeltaDoc(deltaRaw);
  if (!doc || doc.from !== expectedFrom.trim() || doc.to !== expectedTo.trim()) return null;
  const rows = stations.slice();
  const index = new Map<string, number>();
  rows.forEach((row, i) => index.set(row.id, i));
  for (const raw of doc.stations) {
    const normalized = normalizeStation(raw);
    if (!normalized) continue;
    const at = index.get(normalized.id);
    if (at !== undefined) rows[at] = normalized;
    else {
      index.set(normalized.id, rows.length);
      rows.push(normalized);
    }
  }
  if (doc.removed.length > 0) {
    const removed = new Set(doc.removed);
    return rows.filter((row) => !removed.has(row.id));
  }
  return rows;
}

/** Fills only empty fields from the online enrichment update file. */
export function applyRadioOverrides(stations: readonly RadioStation[], update: RadioUpdateDoc): RadioStation[] {
  const byId = new Map<string, Record<string, any>>();
  for (const raw of update.stations) {
    if (!raw || typeof raw !== "object") continue;
    const id = text((raw as any).stationuuid);
    if (id && !byId.has(id)) byId.set(id, raw as Record<string, any>);
  }
  return stations.map((station) => {
    const row = byId.get(station.id);
    if (!row) return station;
    const next: RadioStation = { ...station };
    const override = normalizeStation(row, false);
    if (!override) return station;
    if (!next.favicon && override.favicon) next.favicon = override.favicon;
    if (!next.homepage && !next.homepageRaw && override.homepage) next.homepage = override.homepage;
    if (!next.country && override.country) next.country = override.country;
    if (!next.countryCode && override.countryCode) next.countryCode = override.countryCode;
    if (!next.language && override.language) next.language = override.language;
    if (!next.city && override.city) next.city = override.city;
    if (!next.codec && override.codec) next.codec = override.codec;
    if (next.bitrate === 0 && override.bitrate > 0) next.bitrate = override.bitrate;
    if ((!next.altUrls || next.altUrls.length === 0) && override.altUrls?.length) next.altUrls = override.altUrls;
    if (!next.epgConfig && override.epgConfig) next.epgConfig = override.epgConfig;
    if (!next.nowPlayingConfig && override.nowPlayingConfig) next.nowPlayingConfig = override.nowPlayingConfig;
    if (!next.metaType && override.metaType) next.metaType = override.metaType;
    if (!next.lyricsOffsetMs && override.lyricsOffsetMs) next.lyricsOffsetMs = override.lyricsOffsetMs;
    if (!next.hq && override.hq) next.hq = true;
    return next;
  });
}

export function planRadioDeltaChain(
  doc: RadioVersionDoc,
  localVersion: string,
): RadioDeltaRef[] | null {
  const start = localVersion.trim();
  const target = doc.generatedAt.trim();
  if (!start || start === target) return [];
  const chain: RadioDeltaRef[] = [];
  let cursor = start;
  const seen = new Set<string>([cursor]);
  for (let guard = 0; guard < 128; guard++) {
    if (cursor === target) return chain;
    const boundary = doc.deltas.find((ref) => ref.from === cursor);
    if (!boundary) return null;
    const next = boundary.to;
    if (!next || seen.has(next)) return null;
    seen.add(next);
    chain.push(boundary);
    cursor = next;
  }
  return cursor === target ? chain : null;
}

export function resolveRadioRemoteUrl(file: string, baseUrl: string = RADIO_REMOTE.base): string {
  const trimmed = file.trim();
  if (/^https?:\/\//i.test(trimmed)) return trimmed;
  const base = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
  return base + trimmed.replace(/^\/+/, "");
}

export interface RadioRemoteSyncOptions {
  stations: readonly RadioStation[];
  localVersion: string;
  baseUrl?: string;
  versionUrl?: string;
  fullUrl?: string;
  fetchImpl?: typeof fetch;
  signal?: AbortSignal;
}

async function fetchJsonText(url: string, fetchImpl: typeof fetch, signal?: AbortSignal): Promise<string> {
  const response = await fetchImpl(url, { signal });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return await response.text();
}

/**
 * Remote catalog sync:
 * 1. read full-version doc; same generatedAt => up to date;
 * 2. follow schema=1 delta chain from localVersion when complete;
 * 3. otherwise download the full catalog.
 * Any invalid step falls back to the full download; failures throw and leave local data untouched.
 */
export async function syncRadioCatalogRemote(options: RadioRemoteSyncOptions): Promise<RadioSyncOutcome> {
  const fetchImpl = options.fetchImpl ?? fetch;
  const baseUrl = options.baseUrl ?? RADIO_REMOTE.base;
  const versionUrl = options.versionUrl ?? resolveRadioRemoteUrl("radio-catalog-full-version.json", baseUrl);
  const fullUrl = options.fullUrl ?? resolveRadioRemoteUrl("radio-catalog-full.json", baseUrl);
  const versionText = await fetchJsonText(versionUrl, fetchImpl, options.signal);
  const doc = parseRadioVersionDoc(versionText);
  if (!doc) throw new Error("目录版本文件无效");
  if (options.localVersion && options.localVersion === doc.generatedAt) {
    return { kind: "up-to-date", version: doc.generatedAt, stations: null, appliedDeltas: 0, source: "none" };
  }

  const chain = options.localVersion ? planRadioDeltaChain(doc, options.localVersion) : null;
  if (chain && chain.length > 0) {
    let current = options.stations.slice();
    let applied = 0;
    try {
      for (const ref of chain) {
        const url = resolveRadioRemoteUrl(ref.file, baseUrl);
        const deltaText = await fetchJsonText(url, fetchImpl, options.signal);
        const next = applyRadioDelta(current, deltaText, ref.from, ref.to);
        if (!next) throw new Error("增量校验失败");
        current = next;
        applied++;
      }
      return { kind: "updated", version: doc.generatedAt, stations: current, appliedDeltas: applied, source: "delta" };
    } catch {
      // Corrupt or missing delta: fall through to the full catalog.
    }
  }

  const fullText = await fetchJsonText(fullUrl, fetchImpl, options.signal);
  let rows: unknown;
  try {
    rows = JSON.parse(fullText);
  } catch {
    throw new Error("完整目录 JSON 解析失败");
  }
  const stations = normalizeStations(rows);
  if (stations.length === 0) throw new Error("完整目录为空");
  return { kind: "updated", version: doc.generatedAt, stations, appliedDeltas: 0, source: "full" };
}

export interface RadioFacetOption {
  value: string;
  label: string;
  count: number;
}

export function collectRadioFacets(stations: readonly RadioStation[]): {
  countries: RadioFacetOption[];
  languages: RadioFacetOption[];
  tags: RadioFacetOption[];
} {
  const countryMap = new Map<string, RadioFacetOption>();
  const languageMap = new Map<string, RadioFacetOption>();
  const tagMap = new Map<string, RadioFacetOption>();
  for (const station of stations) {
    if (station.countryCode || station.country) {
      const value = station.countryCode || station.country;
      const label = station.country || station.countryCode;
      const prev = countryMap.get(value);
      if (prev) prev.count++;
      else countryMap.set(value, { value, label, count: 1 });
    }
    for (const lang of languageList(station)) {
      const prev = languageMap.get(lang);
      if (prev) prev.count++;
      else languageMap.set(lang, { value: lang, label: lang, count: 1 });
    }
    const tagParts = station.tags
      .split(/[·,，/]/)
      .map((v) => v.trim())
      .filter(Boolean);
    const seenTags = new Set<string>();
    for (const tag of tagParts) {
      if (seenTags.has(tag)) continue;
      seenTags.add(tag);
      const key = tag.toLowerCase();
      const prev = tagMap.get(key);
      if (prev) prev.count++;
      else tagMap.set(key, { value: key, label: tag, count: 1 });
    }
  }
  const byCount = (a: RadioFacetOption, b: RadioFacetOption) => b.count - a.count || a.label.localeCompare(b.label, "zh-Hans-CN");
  return {
    countries: Array.from(countryMap.values()).sort(byCount),
    languages: Array.from(languageMap.values()).sort(byCount),
    tags: Array.from(tagMap.values()).sort(byCount),
  };
}
