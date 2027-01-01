// LRC parsing, active-line lookup, and LRCLIB lyric lookup (aligned with
// crates/mt-core/src/lyrics.rs and Android data/RadioLyrics.kt).

import type { LyricLine } from "../data/content";

const TIME_TAG_RE = /\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]/g;
const OFFSET_TAG_RE = /\[offset:([+-]?\d+)\]/i;

function parseStampTag(tag: string): number | null {
  const match = tag.match(/^(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?$/);
  if (!match) return null;
  const minutes = Number(match[1]);
  const seconds = Number(match[2]);
  const fracRaw = match[3] ?? "";
  let millis = 0;
  if (fracRaw.length === 1) millis = Number(fracRaw) * 100;
  else if (fracRaw.length === 2) millis = Number(fracRaw) * 10;
  else if (fracRaw.length >= 3) millis = Number(fracRaw.slice(0, 3));
  if (![minutes, seconds, millis].every(Number.isFinite)) return null;
  if (seconds > 59 && fracRaw.length === 0) {
    // Permissive: some LRC files use seconds > 59; treat as minutes:seconds.
  }
  return minutes * 60000 + seconds * 1000 + millis;
}

export function parseLrc(raw: string): LyricLine[] {
  if (!raw) return [];
  const offsetMatch = raw.match(OFFSET_TAG_RE);
  const offsetMs = offsetMatch ? Number(offsetMatch[1]) || 0 : 0;
  const out: LyricLine[] = [];
  for (const rawLine of raw.split(/\r?\n/)) {
    let rest = rawLine.trim();
    if (!rest) continue;
    const stamps: number[] = [];
    while (rest.startsWith("[")) {
      const end = rest.indexOf("]");
      if (end < 0) break;
      const tag = rest.slice(1, end).trim();
      const ms = parseStampTag(tag);
      if (ms === null) {
        // Metadata tag ([ti:], [ar:], [offset:] etc.) drops the whole line.
        stamps.length = 0;
        rest = "";
        break;
      }
      stamps.push(ms);
      rest = rest.slice(end + 1).trimStart();
    }
    if (!rest || stamps.length === 0) continue;
    for (const stamp of stamps) {
      const adjusted = Math.max(0, stamp - offsetMs);
      out.push({ time: adjusted / 1000, text: rest });
    }
  }
  out.sort((a, b) => a.time - b.time);
  return out;
}

export function activeLyricIndex(lines: readonly LyricLine[], positionSec: number): number {
  if (lines.length === 0 || !Number.isFinite(positionSec)) return -1;
  let lo = 0;
  let hi = lines.length - 1;
  let ans = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (lines[mid].time <= positionSec + 0.0001) {
      ans = mid;
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return ans;
}

export function activeLyricLine(lines: readonly LyricLine[], positionSec: number): LyricLine | null {
  const index = activeLyricIndex(lines, positionSec);
  return index >= 0 ? lines[index] : null;
}

// ---------- LRCLIB ----------

export interface LyricsVersion {
  id: string;
  trackName: string;
  artistName: string;
  albumName: string;
  durationSec: number;
  synced: boolean;
  lines: LyricLine[];
}

export function cleanArtistName(raw: string): string {
  return raw.split(" · ")[0].split(" - ")[0].trim();
}

function encodeQuery(value: string): string {
  return encodeURIComponent(value).replace(/%20/g, "%20");
}

export function lrclibSearchUrl(artist: string, title: string): string | null {
  const t = title.trim();
  if (!t) return null;
  const a = artist.trim();
  const cleanedArtist = a ? cleanArtistName(a) : "";
  const q = [cleanedArtist, t].filter(Boolean).join(" ");
  let url = "https://lrclib.net/api/search?track_name=" + encodeQuery(t);
  if (cleanedArtist) url += "&artist_name=" + encodeQuery(cleanedArtist);
  if (q) url += "&q=" + encodeQuery(q);
  return url;
}

export function lrclibQueryUrl(query: string): string | null {
  const q = query.trim();
  if (!q) return null;
  return "https://lrclib.net/api/search?q=" + encodeQuery(q);
}

export function lrclibGetUrl(params: { trackName: string; artistName: string; albumName?: string; durationSec?: number }): string | null {
  const track = params.trackName.trim();
  const artist = params.artistName.trim();
  if (!track || !artist) return null;
  let url = "https://lrclib.net/api/get?track_name=" + encodeQuery(track) + "&artist_name=" + encodeQuery(cleanArtistName(artist));
  const album = (params.albumName ?? "").trim();
  if (album) url += "&album_name=" + encodeQuery(album);
  const duration = params.durationSec ?? 0;
  if (Number.isFinite(duration) && duration > 0) url += "&duration=" + Math.round(duration);
  return url;
}

function optText(obj: Record<string, any>, key: string): string {
  if (obj[key] === null || obj[key] === undefined) return "";
  const value = obj[key];
  return typeof value === "string" ? value.trim() : String(value).trim();
}

export function parseLrclibVersions(raw: string | unknown): LyricsVersion[] {
  let root: unknown = raw;
  if (typeof raw === "string") {
    try {
      root = JSON.parse(raw);
    } catch {
      return [];
    }
  }
  if (!Array.isArray(root)) return [];
  const out: LyricsVersion[] = [];
  const seen = new Set<string>();
  for (let i = 0; i < root.length; i++) {
    const item = root[i];
    if (!item || typeof item !== "object" || Array.isArray(item)) continue;
    const obj = item as Record<string, any>;
    const trackName = optText(obj, "trackName");
    const artistName = optText(obj, "artistName");
    const albumName = optText(obj, "albumName");
    const durationSec = Math.max(0, Math.round(Number(obj.duration ?? 0) || 0));
    const syncedRaw = optText(obj, "syncedLyrics");
    const plainRaw = optText(obj, "plainLyrics");
    let lines: LyricLine[] = [];
    let synced = false;
    const syncedLines = syncedRaw ? parseLrc(syncedRaw) : [];
    if (syncedLines.length > 0) {
      lines = syncedLines;
      synced = true;
    } else if (plainRaw) {
      lines = plainRaw
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter(Boolean)
        .map((text) => ({ time: 0, text }));
    }
    if (lines.length === 0) continue;
    const rawId = obj.id === null || obj.id === undefined ? "" : String(obj.id).trim();
    const id = rawId || `${trackName}|${artistName}|${albumName}|${durationSec}|${i}`;
    if (seen.has(id)) continue;
    seen.add(id);
    out.push({ id, trackName, artistName, albumName, durationSec, synced, lines });
  }
  return out;
}

export function parseLrclibSearch(raw: string | unknown): LyricLine[] {
  const versions = parseLrclibVersions(raw);
  const preferred = versions.find((v) => v.synced) ?? versions[0];
  return preferred ? preferred.lines : [];
}

export function preferredLyricsVersionIndex(versions: readonly LyricsVersion[]): number {
  if (versions.length === 0) return -1;
  const synced = versions.findIndex((v) => v.synced);
  return synced >= 0 ? synced : 0;
}

export function nextLyricsVersionIndex(current: number, size: number): number {
  if (size <= 0) return -1;
  return (Math.max(0, current) + 1) % size;
}

async function fetchText(url: string, fetchImpl: typeof fetch, signal?: AbortSignal): Promise<string> {
  const response = await fetchImpl(url, { signal, headers: { Accept: "application/json" } });
  if (!response.ok) throw new Error(`HTTP ${response.status}`);
  return await response.text();
}

export async function fetchLrclibSearch(
  artist: string,
  title: string,
  fetchImpl: typeof fetch = fetch,
  signal?: AbortSignal,
): Promise<LyricsVersion[]> {
  const url = lrclibSearchUrl(artist, title);
  if (!url) return [];
  return parseLrclibVersions(await fetchText(url, fetchImpl, signal));
}

export async function fetchLrclibQuery(
  query: string,
  fetchImpl: typeof fetch = fetch,
  signal?: AbortSignal,
): Promise<LyricsVersion[]> {
  const url = lrclibQueryUrl(query);
  if (!url) return [];
  return parseLrclibVersions(await fetchText(url, fetchImpl, signal));
}

export async function fetchLrclibGet(
  params: { trackName: string; artistName: string; albumName?: string; durationSec?: number },
  fetchImpl: typeof fetch = fetch,
  signal?: AbortSignal,
): Promise<LyricsVersion | null> {
  const url = lrclibGetUrl(params);
  if (!url) return null;
  try {
    const text = await fetchText(url, fetchImpl, signal);
    const versions = parseLrclibVersions("[" + text + "]");
    return versions[0] ?? null;
  } catch {
    return null;
  }
}
