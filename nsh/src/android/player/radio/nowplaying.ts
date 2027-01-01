// Radio now-playing rules: provider detection, ICY StreamTitle parsing,
// same-track/anchor merging and built-in official API parsers, ported from
// Android data/RadioNowPlaying.kt. The declarative `now_playing_config`
// protocol lives in ./config.

import type { RadioStation } from "../../../data/radio";
import { configPollIntervalMs } from "./config";

export type NowPlayingProvider = "SOMAFM" | "RADIO_PARADISE" | "SR" | "NONE";

export const NOW_PLAYING_PROVIDER_LABELS: Record<NowPlayingProvider, string> = {
  SOMAFM: "SomaFM",
  RADIO_PARADISE: "Radio Paradise",
  SR: "Sveriges Radio",
  NONE: "",
};

export const DEFAULT_NOWPLAYING_POLL_MS = 30_000;

export interface RadioNowPlaying {
  stationId: string;
  title: string;
  artist: string;
  album: string;
  coverUrl: string;
  source: string;
  raw: string;
  fetchedAt: number;
}

/** 副标题行：艺人 · 专辑（去重后拼接）。 */
export function nowPlayingSecondary(np: Pick<RadioNowPlaying, "artist" | "album">): string {
  const seen = new Set<string>();
  const out: string[] = [];
  for (const part of [np.artist, np.album]) {
    const text = (part ?? "").trim();
    if (!text) continue;
    const key = text.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    out.push(text);
  }
  return out.join(" · ");
}

// ---------- Provider detection ----------

const SOMAFM_LEGACY_BUILTIN_IDS = new Set([
  "builtin:groovesalad",
  "builtin:lush",
  "builtin:deepspaceone",
  "builtin:dronezone",
]);

export function providerFor(station: RadioStation): NowPlayingProvider {
  const hay = `${station.id} ${station.name} ${station.homepage} ${station.url}`.toLowerCase();
  if (hay.includes("somafm")) return "SOMAFM";
  if (hay.includes("radioparadise") || hay.includes("radio paradise")) return "RADIO_PARADISE";
  if (srChannelId(station) !== null) return "SR";
  return "NONE";
}

/** 是否有台方实时曲目来源：内置 3 个官方 API，或目录元数据带 now_playing 配置。 */
export function supportsNowPlaying(station: RadioStation): boolean {
  return providerFor(station) !== "NONE" || (station.nowPlayingConfig ?? "").trim() !== "";
}

/** 配置里的 interval（秒）钳制到 15–60 秒；未配置或非法返回 null。 */
export function pollIntervalMs(station: RadioStation): number | null {
  return configPollIntervalMs(station.nowPlayingConfig ?? "");
}

export function pollIntervalFor(station: RadioStation): number {
  return pollIntervalMs(station) ?? DEFAULT_NOWPLAYING_POLL_MS;
}

/**
 * SomaFM 频道 id：优先取内置 id / URL/主页里的挂载名，其次按常见台名归一化。
 * 频道 id 本身可能以数字结尾（sf1033 / groovesalad2），只有在 `.pls` 紧邻数字后缀
 * （如 groovesalad2256.pls）时才剥离码率。
 */
export function somafmChannelId(station: RadioStation): string | null {
  if (providerFor(station) !== "SOMAFM") return null;
  let explicit = "";
  if (station.id.startsWith("builtin:somafm:")) explicit = station.id.slice("builtin:somafm:".length);
  else if (SOMAFM_LEGACY_BUILTIN_IDS.has(station.id)) explicit = station.id.slice("builtin:".length);
  if (explicit && /^[a-z0-9_]+$/.test(explicit)) return explicit;

  const hay = [station.url, station.homepage].join(" ").toLowerCase();
  const match = /somafm\.com\/([a-z0-9_]+)/.exec(hay);
  if (match) {
    let id = match[1] ?? "";
    const after = hay.slice(match.index + match[0].length);
    if (after.startsWith(".pls")) {
      for (const bitrate of ["320", "256", "128", "64", "32"]) {
        if (id.endsWith(bitrate) && id.length > bitrate.length) {
          id = id.slice(0, id.length - bitrate.length);
          break;
        }
      }
    }
    if (id) return id;
  }
  const compact = station.name
    .toLowerCase()
    .replace("somafm", " ")
    .replace(/\([^)]*\)/g, " ")
    .replace(/[^a-z0-9]+/g, " ")
    .trim()
    .replace(/ /g, "");
  return compact || null;
}

/** Radio Paradise 频道号：主混音 0，其余按名称/流地址映射。 */
export function radioParadiseChannel(station: RadioStation): number | null {
  if (providerFor(station) !== "RADIO_PARADISE") return null;
  const hay = `${station.name} ${station.url} ${station.homepage}`.toLowerCase();
  if (hay.includes("mellow")) return 1;
  if (hay.includes("rock")) return 2;
  if (hay.includes("global")) return 3;
  return 0;
}

/** Sveriges Radio 频道 id（官方 API 的 channelid）。 */
export function srChannelId(station: RadioStation): number | null {
  const hay = `${station.id} ${station.name} ${station.url} ${station.homepage}`.toLowerCase();
  const api = /srapi\/(\d+)/.exec(hay);
  if (api) {
    const value = Number(api[1]);
    if (Number.isFinite(value)) return value;
  }
  if (
    hay.includes("builtin:sr_p1") ||
    hay.includes("sverigesradio.se/kanaler/p1") ||
    hay.includes("sveriges radio p1") ||
    /\bsr p1\b/.test(hay)
  ) {
    return 132;
  }
  if (
    hay.includes("builtin:sr_p2") ||
    hay.includes("sverigesradio.se/kanaler/p2") ||
    hay.includes("sveriges radio p2") ||
    /\bsr p2\b/.test(hay)
  ) {
    return 163;
  }
  if (
    hay.includes("builtin:sr_p3") ||
    hay.includes("sverigesradio.se/kanaler/p3") ||
    hay.includes("sveriges radio p3") ||
    /\bsr p3\b/.test(hay)
  ) {
    return 164;
  }
  if (
    hay.includes("builtin:sr_p4") ||
    hay.includes("p4-stockholm") ||
    hay.includes("sveriges radio p4 stockholm") ||
    /\bsr p4\b/.test(hay)
  ) {
    return 701;
  }
  return null;
}

// ---------- ICY StreamTitle ----------

/** 清理 StreamTitle 里的控制字符、首尾成对引号与多余空白。 */
export function cleanText(raw: string): string {
  const text = (raw ?? "")
    .replace(/\u0000/g, " ")
    .replace(/[\u0001-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  return unwrapQuotes(text);
}

function unwrapQuotes(text: string): string {
  if (text.length < 2) return text;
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
  return text;
}

/** 去掉 NPO 等台在 StreamTitle 前拼的「台名 - 」前缀；返回清理后的文本与是否命中过前缀。 */
export function stripStationPrefix(raw: string, stationName: string): [string, boolean] {
  const text = cleanText(raw);
  const base = cleanText(stationName);
  const names: string[] = [];
  for (const candidate of [base, base.replace(/\([^)]*\)/g, " ").replace(/\s+/g, " ").trim()]) {
    if (candidate.length >= 2 && !names.includes(candidate)) names.push(candidate);
  }
  const lowerText = text.toLowerCase();
  for (const name of names) {
    if (!lowerText.startsWith(name.toLowerCase())) continue;
    let rest = text.slice(name.length).trimStart();
    if (rest.startsWith("-") || rest.startsWith("–") || rest.startsWith("—") || rest.startsWith(":") || rest.startsWith("|")) {
      rest = rest.slice(1).trimStart();
      return [rest, true];
    }
  }
  return [text, false];
}

export interface TrackParts {
  title: string;
  artist: string;
}

/** 从「Artist - Title」「Title von Artist」等常见 StreamTitle 格式拆出标题与艺人；不确定时保留整段。 */
export function parseTrackParts(raw: string, hadStationPrefix = false): TrackParts {
  const text = cleanText(raw);
  if (!text) return { title: "", artist: "" };
  const von = /^(.{2,100}?)\s+von\s+(.{2,100})$/i.exec(text);
  if (von) {
    return { title: cleanText(von[1] ?? ""), artist: cleanText(von[2] ?? "") };
  }
  const re = /\s+[-–—]\s+/g;
  const matches: RegExpExecArray[] = [];
  let m: RegExpExecArray | null;
  while ((m = re.exec(text)) !== null) matches.push(m);
  if (matches.length === 1 && !hadStationPrefix) {
    const only = matches[0]!;
    const left = cleanText(text.slice(0, only.index));
    const right = cleanText(text.slice(only.index + only[0].length));
    if (left.length >= 2 && left.length <= 90 && right.length >= 2 && right.length <= 120) {
      return { title: right, artist: left };
    }
  }
  return { title: cleanText(text), artist: "" };
}

/** 把 ICY StreamTitle 转成可展示的正在播放；为空/仅台名/无法识别时返回 null。 */
export function fromIcy(station: RadioStation, mediaTitle: string | null | undefined, nowMs = 0): RadioNowPlaying | null {
  const raw = cleanText(mediaTitle ?? "");
  if (!raw) return null;
  const [clean, hadPrefix] = stripStationPrefix(raw, station.name);
  const stationClean = cleanText(station.name);
  if (!clean || clean.toLowerCase() === stationClean.toLowerCase()) return null;
  if (hadPrefix && !clean) return null;
  const parts = parseTrackParts(clean, hadPrefix);
  if (!parts.title || parts.title.toLowerCase() === stationClean.toLowerCase()) return null;
  return {
    stationId: station.id,
    title: parts.title.slice(0, 160),
    artist: parts.artist.slice(0, 120),
    album: "",
    coverUrl: "",
    source: "ICY 流内元数据",
    raw,
    fetchedAt: nowMs,
  };
}

const TRACK_PUNCT = /[^\p{L}\p{N}]+/gu;

function trackText(raw: string): string {
  return cleanText(raw).toLowerCase().replace(TRACK_PUNCT, "");
}

/** 两条在播元数据是否描述同一首歌：标题归一后相同，艺人相同或一方暂缺/包含另一方。 */
export function sameTrack(a: RadioNowPlaying, b: RadioNowPlaying): boolean {
  const ta = trackText(a.title);
  const tb = trackText(b.title);
  if (!ta || ta !== tb) return false;
  const aa = trackText(a.artist);
  const ba = trackText(b.artist);
  return aa === ba || !aa || !ba || aa.includes(ba) || ba.includes(aa);
}

function earliestAnchor(a: number, b: number): number {
  const valid = [a, b].filter((v) => v > 0);
  return valid.length > 0 ? Math.min(...valid) : 0;
}

/**
 * 同一首歌被重复观测（轮询刷新 / ICY 再次回调 / API 与 ICY 合并）时保留最早的首次观测时刻，
 * 让歌词时间基准稳定前进；只有换歌或换台才采用新的观测时间。
 */
export function withAnchor(previous: RadioNowPlaying | null | undefined, incoming: RadioNowPlaying | null | undefined): RadioNowPlaying | null {
  if (!incoming) return null;
  if (!previous || previous.stationId !== incoming.stationId || !sameTrack(previous, incoming)) {
    return incoming;
  }
  return { ...incoming, fetchedAt: earliestAnchor(previous.fetchedAt, incoming.fetchedAt) };
}

/** 台方 API 与 ICY 合并：API 有结构化标题/专辑/封面时优先，ICY 只补缺失的艺人。 */
export function mergeNowPlaying(api: RadioNowPlaying | null | undefined, icy: RadioNowPlaying | null | undefined): RadioNowPlaying | null {
  if (!api) return icy ?? null;
  if (!icy) return api;
  const same = sameTrack(api, icy);
  const anchor = same ? earliestAnchor(api.fetchedAt, icy.fetchedAt) : api.fetchedAt > 0 ? api.fetchedAt : icy.fetchedAt;
  return {
    ...api,
    artist: api.artist || icy.artist,
    raw: api.raw || icy.raw,
    fetchedAt: anchor,
  };
}

export function isHttpsUrl(raw: string): boolean {
  const t = (raw ?? "").trim();
  if (!t.startsWith("https://") || t.length <= 8) return false;
  return !/[\s\u0000-\u001F]/.test(t);
}

// ---------- Built-in API parsers ----------

type JsonObject = Record<string, any>;

function parseJsonObject(raw: string): JsonObject | null {
  try {
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" && !Array.isArray(parsed) ? (parsed as JsonObject) : null;
  } catch {
    return null;
  }
}

function optText(obj: JsonObject, key: string): string {
  const value = obj[key];
  if (value === null || value === undefined) return "";
  if (typeof value === "string") return value;
  if (typeof value === "number" || typeof value === "boolean") return String(value);
  return "";
}

/** SomaFM 官方 channels.json：`channels[].lastPlaying`（Artist - Title）+ 台标图。 */
export function parseSomaFm(raw: string, channelId: string, stationId: string, nowMs = 0): RadioNowPlaying | null {
  const root = parseJsonObject(raw);
  if (!root) return null;
  const channels = root.channels;
  if (!Array.isArray(channels)) return null;
  const target = channelId.trim().toLowerCase();
  for (const item of channels) {
    if (!item || typeof item !== "object" || Array.isArray(item)) continue;
    const o = item as JsonObject;
    if (optText(o, "id").trim().toLowerCase() !== target) continue;
    const last = cleanText(optText(o, "lastPlaying"));
    if (!last) return null;
    const parts = parseTrackParts(last, false);
    if (!parts.title) return null;
    let cover = "";
    for (const key of ["largeimage", "image"]) {
      const candidate = optText(o, key).trim();
      if (isHttpsUrl(candidate)) {
        cover = candidate;
        break;
      }
    }
    return {
      stationId,
      title: parts.title.slice(0, 160),
      artist: parts.artist.slice(0, 120),
      album: "",
      coverUrl: cover,
      source: NOW_PLAYING_PROVIDER_LABELS.SOMAFM,
      raw: last,
      fetchedAt: nowMs,
    };
  }
  return null;
}

/** Radio Paradise 官方 now_playing：artist/title/album/cover。 */
export function parseRadioParadise(raw: string, stationId: string, nowMs = 0): RadioNowPlaying | null {
  const root = parseJsonObject(raw);
  if (!root) return null;
  const title = cleanText(optText(root, "title"));
  if (!title) return null;
  const artist = cleanText(optText(root, "artist"));
  const album = cleanText(optText(root, "album"));
  let cover = "";
  for (const key of ["cover", "cover_med", "cover_small"]) {
    const candidate = optText(root, key).trim();
    if (isHttpsUrl(candidate)) {
      cover = candidate;
      break;
    }
  }
  return {
    stationId,
    title: title.slice(0, 160),
    artist: artist.slice(0, 120),
    album: album.slice(0, 120),
    coverUrl: cover,
    source: NOW_PLAYING_PROVIDER_LABELS.RADIO_PARADISE,
    raw: [artist, title].filter(Boolean).join(" - "),
    fetchedAt: nowMs,
  };
}

/** Sveriges Radio 官方 playlists/rightnow：只取当前 `song`，不把 `previoussong` 当作正在播放。 */
export function parseSrRightNow(raw: string, stationId: string, nowMs = 0): RadioNowPlaying | null {
  const root = parseJsonObject(raw);
  if (!root) return null;
  const playlist = root.playlist;
  if (!playlist || typeof playlist !== "object" || Array.isArray(playlist)) return null;
  const song = (playlist as JsonObject).song;
  if (!song || typeof song !== "object" || Array.isArray(song)) return null;
  const obj = song as JsonObject;
  const title = cleanText(optText(obj, "title"));
  if (!title) return null;
  const artistRaw = optText(obj, "artist");
  const artist = cleanText(artistRaw.trim() ? artistRaw : optText(obj, "composer"));
  const album = cleanText(optText(obj, "albumname"));
  return {
    stationId,
    title: title.slice(0, 160),
    artist: artist.slice(0, 120),
    album: album.slice(0, 120),
    coverUrl: "",
    source: NOW_PLAYING_PROVIDER_LABELS.SR,
    raw: cleanText(optText(obj, "description")),
    fetchedAt: nowMs,
  };
}

/** 来源名称：按目录 meta_type 映射，空则为「电台实时元数据」。 */
export function nowPlayingSourceLabel(station: RadioStation): string {
  const type = (station.metaType ?? "").trim().toLowerCase();
  switch (type) {
    case "ajmide":
      return "阿基米德";
    case "triton":
      return "Triton";
    case "bbc":
      return "BBC";
    case "kbs":
      return "KBS";
    case "iheart":
      return "iHeart";
    case "rte":
      return "RTÉ";
    case "azuracast":
      return "AzuraCast";
    case "apple":
      return "Apple Music";
    case "global":
      return "Global Player";
    case "":
      return "电台实时元数据";
    default:
      return (station.metaType ?? "").trim();
  }
}
