// Radio lyrics via LRCLIB. Reuses content/lrc.ts for URL building, parsing and
// version selection; only adds timeout/abort-aware fetching and radio track key
// rules (never search by station name, never invent lyrics).

import {
  type LyricsVersion,
  activeLyricIndex,
  lrclibQueryUrl,
  lrclibSearchUrl,
  nextLyricsVersionIndex,
  parseLrclibVersions,
  preferredLyricsVersionIndex,
} from "../../../content/lrc";
import { fetchText } from "./http";

export type { LyricsVersion };

export type RadioLyricsFetchResult =
  | { status: "ok"; versions: LyricsVersion[] }
  | { status: "error"; message: string }
  | { status: "aborted" };

export interface FetchRadioLyricsOptions {
  fetchImpl?: typeof fetch;
  signal?: AbortSignal;
  timeoutMs?: number;
}

const DEFAULT_LYRICS_TIMEOUT_MS = 10_000;

/** 在播曲目的歌词匹配键：标题为空白时不生成 key（不拿电台名瞎搜）。 */
export function radioLyricKey(artist: string, title: string): string {
  const t = (title ?? "").trim();
  if (!t) return "";
  return `${(artist ?? "").trim().toLowerCase()}|${t.toLowerCase()}`;
}

export function radioLyricsSearchUrl(artist: string, title: string): string | null {
  return lrclibSearchUrl(artist, title);
}

export function radioLyricsQueryUrl(query: string): string | null {
  return lrclibQueryUrl(query);
}

export function parseRadioLyricVersions(raw: string | unknown): LyricsVersion[] {
  return parseLrclibVersions(raw);
}

export function preferredRadioLyricIndex(versions: readonly LyricsVersion[]): number {
  return preferredLyricsVersionIndex(versions);
}

export function nextRadioLyricIndex(current: number, size: number): number {
  return nextLyricsVersionIndex(current, size);
}

export function radioLyricVersionTitle(version: LyricsVersion): string {
  const parts = [version.trackName, version.artistName, version.albumName].map((v) => (v ?? "").trim()).filter(Boolean);
  return parts.length > 0 ? parts.join(" · ") : "歌词版本";
}

/** 同步歌词在当前轮的进度（秒）：以首次观测时刻为锚点，叠加电台歌词偏移。 */
export function radioLyricPositionSec(fetchedAtMs: number, nowMs: number, offsetMs = 0): number {
  const elapsed = fetchedAtMs > 0 ? Math.max(0, nowMs - fetchedAtMs) : 0;
  return (elapsed + offsetMs) / 1000;
}

export function activeRadioLyricIndex(version: LyricsVersion | null | undefined, positionSec: number): number {
  if (!version || !version.synced || version.lines.length === 0) return -1;
  return activeLyricIndex(version.lines, positionSec);
}

/** 通过 LRCLIB 搜索在播曲目的歌词版本；空数组表示未匹配，不伪造歌词。 */
export async function fetchRadioLyricsVersions(
  artist: string,
  title: string,
  options: FetchRadioLyricsOptions = {},
): Promise<RadioLyricsFetchResult> {
  const url = lrclibSearchUrl(artist, title);
  if (!url) return { status: "ok", versions: [] };
  const res = await fetchText(url, {
    method: "GET",
    headers: {
      Accept: "application/json",
      "User-Agent": "MyTranscript-Android/1.0 (radio lyrics; LRCLIB)",
    },
    signal: options.signal,
    timeoutMs: options.timeoutMs ?? DEFAULT_LYRICS_TIMEOUT_MS,
    fetchImpl: options.fetchImpl,
  });
  if (res.ok) {
    let parsed: unknown;
    try {
      parsed = JSON.parse(res.text);
    } catch {
      return { status: "error", message: "响应格式无效" };
    }
    if (!Array.isArray(parsed)) return { status: "error", message: "响应格式无效" };
    return { status: "ok", versions: parseLrclibVersions(parsed) };
  }
  if (res.aborted) return { status: "aborted" };
  return { status: "error", message: res.message };
}
