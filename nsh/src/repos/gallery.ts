// Multi-repository theme/style gallery: catalog fetch + mirrors, 6h cache, repo management,
// generation checks, size+sha256 verification, preview cache and remote player/lyric style presets.

import { Storage, signal } from "nsh";
import { base64Decode, base64Encode, dataUrl, sha256Hex, sniffImageMime, utf8Decode, utf8Encode } from "../theme/assets";
import { DEFAULT_THEME_REPO, normalizeRepoInput, normalizeRepoUrl, repoMirrors } from "./repoUrls";
import {
  DEFAULT_LYRIC_STYLE,
  DEFAULT_PLAYER_STYLE,
  validateLyricStyleObject,
  validatePlayerStyleObject,
} from "../theme/runtime";
import type { LyricStyle, PlayerStyle } from "../theme/types";

export type GalleryKind = "player" | "lyric" | "theme";

export interface GalleryItem {
  kind: GalleryKind;
  id: string;
  name: string;
  author: string;
  version: number;
  preview: string;
  download: string;
  size: number;
  sha256: string;
  repoUrl: string;
}

export interface RemotePlayerPreset {
  id: string;
  name: string;
  styleRaw: string;
  style: PlayerStyle;
  spec?: PlayerStyle;
}

export interface RemoteLyricPreset {
  id: string;
  name: string;
  styleRaw: string;
  followPlayer: boolean;
  style?: LyricStyle;
}

export interface GalleryState {
  catalog: GalleryItem[];
  repos: string[];
  failedRepos: string[];
  refreshing: boolean;
  lastUpdated: number;
  catalogError: string | null;
  downloadingKey: string | null;
  installedStyleKeys: string[];
  selectedPlayerId: string | null;
  selectedLyricId: string | null;
  playerPreset: RemotePlayerPreset | null;
  lyricPreset: RemoteLyricPreset | null;
  /** previewKey -> image data URL. */
  previews: Record<string, string>;
  actionError: string | null;
  actionErrorKind: GalleryKind | null;
}

export interface GalleryFetcher {
  fetch(path: string, maxBytes: number): Promise<Uint8Array>;
}

export const GALLERY_TTL_MS = 6 * 60 * 60 * 1000;
export const MAX_CATALOG_BYTES = 2 * 1024 * 1024;
export const MAX_PACKAGE_BYTES = 2 * 1024 * 1024;
export const MAX_THEME_BYTES = 16 * 1024 * 1024;
export const MAX_PREVIEW_BYTES = 2 * 1024 * 1024;
const CATALOG_PATH = "catalog.json";
const PREFS_KEY = "myt.nsh.gallery.v1";
const PREVIEWS_KEY = "myt.nsh.gallery.previews.v1";
const REPO_CACHE_PREFIX = "myt.nsh.gallery.repo.";
const MAX_PERSISTED_PREVIEWS = 32;

const INITIAL_STATE: GalleryState = {
  catalog: [],
  repos: [DEFAULT_THEME_REPO],
  failedRepos: [],
  refreshing: false,
  lastUpdated: 0,
  catalogError: null,
  downloadingKey: null,
  installedStyleKeys: [],
  selectedPlayerId: null,
  selectedLyricId: null,
  playerPreset: null,
  lyricPreset: null,
  previews: {},
  actionError: null,
  actionErrorKind: null,
};

export const galleryState = signal<GalleryState>({ ...INITIAL_STATE, repos: [DEFAULT_THEME_REPO], previews: {} });

export function galleryItems(kind: GalleryKind): GalleryItem[] {
  return galleryState().catalog.filter((i) => i.kind === kind);
}

export function galleryItemsByRepo(kind: GalleryKind): Array<{ repo: string; items: GalleryItem[] }> {
  const st = galleryState();
  const groups: Array<{ repo: string; items: GalleryItem[] }> = [];
  for (const repo of st.repos) {
    const items = st.catalog.filter((i) => i.kind === kind && i.repoUrl === repo);
    if (items.length > 0) groups.push({ repo, items });
  }
  const known = new Set(st.repos);
  const extra = st.catalog.filter((i) => i.kind === kind && !known.has(i.repoUrl));
  if (extra.length > 0) groups.push({ repo: "", items: extra });
  return groups;
}

export function itemKey(kind: GalleryKind, id: string): string {
  return `${kind}:${id}`;
}

export function previewKey(item: GalleryItem): string {
  return `${item.kind}:${item.id}:v${item.version}`;
}

/** "N 个仓库未连接，已用缓存" when a refresh failed for some repos. */
export function offlineSummary(st: GalleryState = galleryState()): string | null {
  if (st.failedRepos.length === 0) return null;
  return `${st.failedRepos.length} 个仓库未连接，已用缓存`;
}

// ---------- fetcher injection ----------

let injectedFetcher: GalleryFetcher | null = null;
let injectedFetcherForRepo: ((repo: string) => GalleryFetcher | null) | null = null;

export function setGalleryFetcher(fetcher: GalleryFetcher | null): void {
  injectedFetcher = fetcher;
}

export function setGalleryFetcherForRepo(fn: ((repo: string) => GalleryFetcher | null) | null): void {
  injectedFetcherForRepo = fn;
}

async function fetchWithTimeout(url: string, timeoutMs = 8000): Promise<Response> {
  let timer: any;
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error("timeout")), timeoutMs);
  });
  try {
    return await Promise.race([fetch(url), timeout]);
  } finally {
    if (timer !== undefined) clearTimeout(timer);
  }
}

function createHttpFetcher(repo: string): GalleryFetcher {
  const mirrors = repoMirrors(repo);
  return {
    async fetch(path: string, maxBytes: number): Promise<Uint8Array> {
      let lastError: unknown = null;
      for (const base of mirrors) {
        try {
          const res = await fetchWithTimeout(base + path);
          if (!res || !res.ok) throw new Error(`http ${res ? res.status : 0}`);
          const buf = await res.arrayBuffer();
          const bytes = new Uint8Array(buf);
          if (bytes.length > maxBytes) throw new Error("内容过大");
          if (bytes.length === 0) throw new Error("内容校验失败");
          return bytes;
        } catch (err) {
          lastError = err;
        }
      }
      const message = lastError instanceof Error ? lastError.message : "";
      if (message.includes("校验")) throw lastError as Error;
      throw new Error("无法连接主题仓库");
    },
  };
}

function activeFetcher(repo: string): GalleryFetcher | null {
  if (injectedFetcherForRepo) {
    const f = injectedFetcherForRepo(repo);
    if (f) return f;
  }
  if (injectedFetcher) return injectedFetcher;
  return createHttpFetcher(repo);
}

// ---------- parsing ----------

function safeGalleryId(id: string): boolean {
  return /^[a-z0-9_-]{1,64}$/.test(id);
}

function safeGalleryPath(path: string): boolean {
  return path.length > 0 && path.length <= 240 && !path.startsWith("/") && !path.includes("\\") &&
    !path.includes("..") && !path.includes("://");
}

function optString(v: unknown): string {
  return typeof v === "string" ? v : "";
}

/** Parses a repository catalog; invalid entries are skipped, a wrong schema throws. */
export function parseGalleryCatalog(text: string, repoUrl = ""): GalleryItem[] {
  let root: any;
  try {
    root = JSON.parse(text);
  } catch {
    throw new Error("目录版本不兼容");
  }
  if (!root || typeof root !== "object" || root.schema !== 1) throw new Error("目录版本不兼容");
  const arr = Array.isArray(root.items) ? root.items : [];
  const out: GalleryItem[] = [];
  const seen = new Set<string>();
  for (const o of arr) {
    if (!o || typeof o !== "object") continue;
    const kindRaw = optString(o.kind).trim().toLowerCase();
    const kind: GalleryKind | null = kindRaw === "player" ? "player" : kindRaw === "lyric" ? "lyric" : kindRaw === "theme" ? "theme" : null;
    if (!kind) continue;
    const id = optString(o.id).trim();
    const name = optString(o.name).trim() || id;
    const preview = optString(o.preview).trim();
    const download = optString(o.download).trim();
    if (!safeGalleryId(id) || !safeGalleryPath(preview) || !safeGalleryPath(download)) continue;
    const key = itemKey(kind, id);
    if (seen.has(key)) continue;
    seen.add(key);
    const versionNum = Number(o.version);
    const sizeNum = Number(o.size);
    out.push({
      kind,
      id,
      name,
      author: optString(o.author).trim(),
      version: Number.isFinite(versionNum) && versionNum >= 1 ? Math.floor(versionNum) : 1,
      preview,
      download,
      size: Number.isFinite(sizeNum) && sizeNum > 0 ? Math.floor(sizeNum) : 0,
      sha256: optString(o.sha256).trim(),
      repoUrl,
    });
  }
  return out;
}

/** Merges per-repo catalogs in configured order; the first repo wins duplicate kind:id entries. */
export function mergeGalleryCatalogs(perRepo: Array<[string, GalleryItem[]]>): GalleryItem[] {
  const seen = new Set<string>();
  const out: GalleryItem[] = [];
  for (const [repo, items] of perRepo) {
    for (const item of items) {
      if (seen.has(itemKey(item.kind, item.id))) continue;
      seen.add(itemKey(item.kind, item.id));
      out.push({ ...item, repoUrl: repo });
    }
  }
  return out;
}

function builtinPlayerStyle(styleRaw: string): PlayerStyle | null {
  switch (styleRaw.trim().toLowerCase()) {
    case "applemusic":
    case "apple":
      return { archetype: "cover", cover: "square", controls: ["prev", "play", "next", "queue"], progress: "line", palette: "theme", background: "theme" };
    case "expressive":
      return { archetype: "cover", cover: "square", controls: ["prev", "play", "next", "shuffle", "repeat", "like", "queue"], progress: "waveform", palette: "theme", background: "theme" };
    case "classic":
      return { archetype: "minimal", cover: "square", controls: ["prev", "play", "next", "like"], progress: "line", palette: "theme", background: "theme" };
    case "circle":
      return { archetype: "vinyl", cover: "disc", controls: ["prev", "play", "next", "like"], progress: "line", palette: "theme", background: "theme" };
    case "immersive":
      return { archetype: "poster", cover: "square", controls: ["prev", "play", "next", "shuffle", "like"], progress: "line", palette: "cover", background: "cover_blur" };
    default:
      return null;
  }
}

function builtinLyricStyle(styleRaw: string): LyricStyle {
  switch (styleRaw.trim().toLowerCase()) {
    case "apple":
      return { layout: "scroll", align: "center", highlight: "word", effect: "glow", effect_intensity: 0.4 };
    case "expressive":
      return { layout: "focus", align: "center", highlight: "gradient", effect: "glow", effect_intensity: 0.6 };
    case "classic":
      return { layout: "scroll", align: "center", highlight: "line", effect: "none" };
    case "circle":
      return { layout: "split", align: "center", highlight: "word", effect: "wave", effect_intensity: 0.5 };
    case "immersive":
      return { layout: "paper", align: "left", highlight: "word_sweep", effect: "glow", effect_intensity: 0.5 };
    default:
      return { ...DEFAULT_LYRIC_STYLE };
  }
}

export function parseRemotePlayerStyle(text: string, expectedId: string): RemotePlayerPreset {
  let o: any;
  try {
    o = JSON.parse(text);
  } catch {
    throw new Error("内容校验失败");
  }
  if (!o || typeof o !== "object" || o.schema !== 1) throw new Error("内容校验失败");
  if (optString(o.kind).trim().toLowerCase() !== "player") throw new Error("内容校验失败");
  const id = optString(o.id).trim();
  if (id !== expectedId) throw new Error("内容校验失败");
  const styleRaw = optString(o.style).trim();
  const mapped = builtinPlayerStyle(styleRaw);
  if (!mapped) throw new Error("内容校验失败");
  let spec: PlayerStyle | undefined;
  if (o.player_style && typeof o.player_style === "object") {
    const checked = validatePlayerStyleObject(o.player_style);
    if (checked.ok && checked.style) spec = checked.style;
  }
  return {
    id,
    name: optString(o.name).trim() || id,
    styleRaw,
    style: spec ? { ...mapped, ...spec } : mapped,
    spec,
  };
}

export function parseRemoteLyricStyle(text: string, expectedId: string): RemoteLyricPreset {
  let o: any;
  try {
    o = JSON.parse(text);
  } catch {
    throw new Error("内容校验失败");
  }
  if (!o || typeof o !== "object" || o.schema !== 1) throw new Error("内容校验失败");
  if (optString(o.kind).trim().toLowerCase() !== "lyric") throw new Error("内容校验失败");
  const id = optString(o.id).trim();
  if (id !== expectedId) throw new Error("内容校验失败");
  const styleRaw = optString(o.style).trim().toLowerCase() || "auto";
  const known = ["auto", "apple", "expressive", "classic", "circle", "immersive"];
  if (!known.includes(styleRaw)) throw new Error("内容校验失败");
  const follow = o.follow_player === true || styleRaw === "auto";
  if (follow) {
    return { id, name: optString(o.name).trim() || id, styleRaw: "auto", followPlayer: true };
  }
  let spec: LyricStyle | undefined;
  if (o.lyric_style && typeof o.lyric_style === "object") {
    const checked = validateLyricStyleObject(o.lyric_style);
    if (checked.ok && checked.style) spec = checked.style;
  }
  return {
    id,
    name: optString(o.name).trim() || id,
    styleRaw,
    followPlayer: false,
    style: spec ?? builtinLyricStyle(styleRaw),
  };
}

/** Extracts image bytes from a preview payload (`{schema:1,mime,data}` JSON or raw image bytes). */
export function extractPreviewImageBytes(payload: Uint8Array): Uint8Array {
  let first = "";
  for (let i = 0; i < payload.length; i++) {
    const c = String.fromCharCode(payload[i]);
    if (!/\s/.test(c)) {
      first = c;
      break;
    }
  }
  if (first !== "{") return payload;
  let o: any;
  try {
    o = JSON.parse(utf8Decode(payload));
  } catch {
    throw new Error("内容校验失败");
  }
  if (!o || o.schema !== 1 || typeof o.data !== "string" || o.data.length === 0) throw new Error("内容校验失败");
  const raw = base64Decode(o.data);
  if (raw.length === 0) throw new Error("内容校验失败");
  return raw;
}

// ---------- persistence ----------

function repoHash(repo: string): string {
  return sha256Hex(utf8Encode(repo)).slice(0, 16);
}

function repoCacheKey(repo: string): string {
  return REPO_CACHE_PREFIX + repoHash(repo);
}

interface PersistedPrefs {
  repos: string[];
  selectedPlayerId: string | null;
  selectedLyricId: string | null;
  installedStyles: Record<string, string>;
}

interface PersistedRepoCache {
  repo: string;
  text: string;
  fetchedAt: number;
}

interface PersistedPreview {
  key: string;
  mime: string;
  data: string;
  at: number;
}

let generation = 0;
let loaded = false;
let hydratedGen = -1;
let persistQueue: Promise<void> = Promise.resolve();
const knownRepoCacheKeys = new Set<string>();

export function galleryPersistence(): Promise<void> {
  return persistQueue;
}

function persistPrefs(): Promise<void> {
  const st = galleryState();
  const prefs: PersistedPrefs = {
    repos: st.repos,
    selectedPlayerId: st.selectedPlayerId,
    selectedLyricId: st.selectedLyricId,
    installedStyles: {},
  };
  for (const key of st.installedStyleKeys) {
    const text = installedStyleText[key];
    if (text) prefs.installedStyles[key] = text;
  }
  const text = JSON.stringify(prefs);
  persistQueue = persistQueue.then(() => Storage.setItem(PREFS_KEY, text)).catch(() => {});
  return persistQueue;
}

const installedStyleText: Record<string, string> = {};

function persistPreviews(): Promise<void> {
  const previews = galleryState().previews;
  const list: PersistedPreview[] = [];
  for (const key of Object.keys(previews)) {
    const url = previews[key];
    const m = /^data:([^;]+);base64,(.*)$/.exec(url);
    if (m) list.push({ key, mime: m[1], data: m[2], at: Date.now() });
  }
  while (list.length > MAX_PERSISTED_PREVIEWS) list.shift();
  const text = JSON.stringify(list);
  persistQueue = persistQueue.then(() => Storage.setItem(PREVIEWS_KEY, text)).catch(() => {});
  return persistQueue;
}

function writeRepoCache(repo: string, text: string, fetchedAt: number): Promise<void> {
  const key = repoCacheKey(repo);
  knownRepoCacheKeys.add(key);
  const payload: PersistedRepoCache = { repo, text, fetchedAt };
  persistQueue = persistQueue.then(() => Storage.setItem(key, JSON.stringify(payload))).catch(() => {});
  return persistQueue;
}

async function removeCachedRepos(): Promise<void> {
  const keys = Array.from(knownRepoCacheKeys);
  knownRepoCacheKeys.clear();
  for (const key of keys) {
    try {
      await Storage.removeItem(key);
    } catch {
      /* ignore */
    }
  }
}

async function readCachedRepo(repo: string): Promise<{ items: GalleryItem[]; text: string; fetchedAt: number } | null> {
  try {
    const raw = await Storage.getItem(repoCacheKey(repo));
    if (!raw) return null;
    const parsed = JSON.parse(raw) as PersistedRepoCache;
    if (!parsed || parsed.repo !== repo || typeof parsed.text !== "string") return null;
    const items = parseGalleryCatalog(parsed.text, repo);
    if (items.length === 0) return null;
    return { items, text: parsed.text, fetchedAt: Number(parsed.fetchedAt) || 0 };
  } catch {
    return null;
  }
}

async function loadAllCached(repos: string[]): Promise<{ items: GalleryItem[]; lastUpdated: number; texts: Record<string, string>; fetchedAts: Record<string, number> }> {
  const perRepo: Array<[string, GalleryItem[]]> = [];
  const texts: Record<string, string> = {};
  const fetchedAts: Record<string, number> = {};
  let newest = 0;
  for (const repo of repos) {
    const hit = await readCachedRepo(repo);
    if (!hit) continue;
    perRepo.push([repo, hit.items]);
    texts[repo] = hit.text;
    fetchedAts[repo] = hit.fetchedAt;
    if (hit.fetchedAt > newest) newest = hit.fetchedAt;
  }
  return { items: mergeGalleryCatalogs(perRepo), lastUpdated: newest, texts, fetchedAts };
}

/** Loads persisted repos/preferences/catalog/preview caches once per app session. */
export async function ensureGalleryLoaded(): Promise<void> {
  if (loaded) return;
  loaded = true;
  const gen = generation;
  let repos: string[] = [DEFAULT_THEME_REPO];
  let selectedPlayerId: string | null = null;
  let selectedLyricId: string | null = null;
  const installedKeys: string[] = [];
  let playerPreset: RemotePlayerPreset | null = null;
  let lyricPreset: RemoteLyricPreset | null = null;
  try {
    const raw = await Storage.getItem(PREFS_KEY);
    if (raw) {
      const prefs = JSON.parse(raw) as PersistedPrefs;
      if (prefs && Array.isArray(prefs.repos)) {
        const parsed = prefs.repos
          .map((r) => (typeof r === "string" ? normalizeRepoUrl(r) : null))
          .filter((r): r is string => Boolean(r));
        const unique: string[] = [];
        for (const r of parsed) if (!unique.includes(r)) unique.push(r);
        if (unique.length > 0) repos = unique;
      }
      if (prefs && prefs.installedStyles && typeof prefs.installedStyles === "object") {
        for (const [key, text] of Object.entries(prefs.installedStyles)) {
          if (typeof text !== "string") continue;
          const idx = key.indexOf(":");
          const kind = key.slice(0, idx);
          const id = key.slice(idx + 1);
          if (kind === "player") {
            try {
              const preset = parseRemotePlayerStyle(text, id);
              installedStyleText[key] = text;
              installedKeys.push(key);
              if (prefs.selectedPlayerId === id) playerPreset = preset;
            } catch {
              /* drop corrupt cached style */
            }
          } else if (kind === "lyric") {
            try {
              const preset = parseRemoteLyricStyle(text, id);
              installedStyleText[key] = text;
              installedKeys.push(key);
              if (prefs.selectedLyricId === id) lyricPreset = preset;
            } catch {
              /* drop corrupt cached style */
            }
          }
        }
      }
      if (typeof prefs.selectedPlayerId === "string" && playerPreset) selectedPlayerId = prefs.selectedPlayerId;
      if (typeof prefs.selectedLyricId === "string" && lyricPreset) selectedLyricId = prefs.selectedLyricId;
    }
  } catch {
    /* ignore corrupt prefs */
  }
  if (gen !== generation) return;

  const previews: Record<string, string> = {};
  try {
    const raw = await Storage.getItem(PREVIEWS_KEY);
    if (raw) {
      const list = JSON.parse(raw) as PersistedPreview[];
      if (Array.isArray(list)) {
        for (const p of list) {
          if (p && typeof p.key === "string" && typeof p.mime === "string" && typeof p.data === "string") {
            previews[p.key] = dataUrl(p.mime, p.data);
          }
        }
      }
    }
  } catch {
    /* ignore corrupt preview cache */
  }
  if (gen !== generation) return;

  const cached = await loadAllCached(repos);
  if (gen !== generation) return;

  galleryState.set({
    ...galleryState(),
    repos,
    catalog: cached.items,
    lastUpdated: cached.lastUpdated,
    installedStyleKeys: installedKeys,
    selectedPlayerId,
    selectedLyricId,
    playerPreset,
    lyricPreset,
    previews,
  });
}

/** Refreshes all repositories: shows per-repo cache first, fetches when stale or forced, keeps cache on failure. */
export async function refreshGallery(force = false): Promise<void> {
  await ensureGalleryLoaded();
  const gen = generation;
  const st = galleryState();
  const repos = st.repos.length > 0 ? st.repos : [DEFAULT_THEME_REPO];
  if (st.repos.length === 0) galleryState.set({ ...st, repos });

  if (galleryState().catalog.length === 0) {
    const cached = await loadAllCached(repos);
    if (gen !== generation) return;
    if (cached.items.length > 0 && galleryState().catalog.length === 0) {
      galleryState.set({ ...galleryState(), catalog: cached.items, lastUpdated: cached.lastUpdated, catalogError: null });
    }
  }
  if (gen !== generation) return;

  const cur = galleryState();
  const now = Date.now();
  const age = now - cur.lastUpdated;
  const freshEnough = cur.catalog.length > 0 && cur.failedRepos.length === 0 &&
    cur.repos.join("\n") === repos.join("\n") && age >= 0 && age < GALLERY_TTL_MS;
  if (!force && freshEnough) {
    let allCached = true;
    for (const repo of repos) {
      if (!(await readCachedRepo(repo))) {
        allCached = false;
        break;
      }
    }
    if (gen !== generation) return;
    if (allCached) return;
  }
  if (gen !== generation) return;
  const before = galleryState();
  if (before.refreshing || before.downloadingKey !== null) return;

  galleryState.set({ ...before, repos, refreshing: true, catalogError: null });

  const results = await Promise.all(
    repos.map(async (repo) => {
      const fetcher = activeFetcher(repo);
      if (!fetcher) return { repo, text: null as string | null, items: null as GalleryItem[] | null, error: new Error("无法连接主题仓库") };
      try {
        const bytes = await fetcher.fetch(CATALOG_PATH, MAX_CATALOG_BYTES);
        const text = utf8Decode(bytes);
        const items = parseGalleryCatalog(text, repo);
        return { repo, text, items, error: null as Error | null };
      } catch (err) {
        return { repo, text: null as string | null, items: null as GalleryItem[] | null, error: err instanceof Error ? err : new Error(String(err)) };
      }
    }),
  );

  // Repository switched while network requests were in flight: discard stale results.
  if (gen !== generation) return;
  if (galleryState().repos.join("\n") !== repos.join("\n")) {
    galleryState.set({ ...galleryState(), refreshing: false });
    return;
  }

  const fetchedAt = Date.now();
  const perRepo: Array<[string, GalleryItem[]]> = [];
  const failed: string[] = [];
  let anySuccess = false;
  const current = galleryState();
  for (const r of results) {
    if (r.items && r.items.length > 0 && r.text !== null) {
      anySuccess = true;
      perRepo.push([r.repo, r.items]);
    } else {
      failed.push(r.repo);
      const cached = await readCachedRepo(r.repo);
      const fallback = cached && cached.items.length > 0
        ? cached.items
        : current.catalog.filter((it) => it.repoUrl === r.repo || (it.repoUrl === "" && r.repo === repos[0]));
      if (fallback.length > 0) perRepo.push([r.repo, fallback]);
    }
  }
  if (gen !== generation) return;
  const merged = mergeGalleryCatalogs(perRepo);
  for (const r of results) {
    if (gen !== generation) break;
    if (r.text !== null && r.items && r.items.length > 0) {
      await writeRepoCache(r.repo, r.text, fetchedAt);
    }
  }
  if (gen !== generation) return;
  const latest = galleryState();
  galleryState.set({
    ...latest,
    repos,
    catalog: merged,
    refreshing: false,
    failedRepos: failed,
    lastUpdated: anySuccess ? fetchedAt : latest.lastUpdated,
    catalogError: merged.length === 0 ? "无法连接主题仓库" : null,
  });
}

// ---------- repository management ----------

function resetForRepoChange(nextRepos: string[]): Promise<void> {
  generation++;
  galleryState.set({
    ...galleryState(),
    repos: nextRepos,
    catalog: [],
    failedRepos: [],
    refreshing: false,
    lastUpdated: 0,
    catalogError: null,
    downloadingKey: null,
    previews: {},
    actionError: null,
    actionErrorKind: null,
  });
  return persistPrefs().then(removeCachedRepos).then(() => persistPreviews());
}

/** Replaces the list with one repo (empty input restores the default repo). */
export function saveGalleryRepo(raw: string): boolean {
  const normalized = normalizeRepoInput(raw, DEFAULT_THEME_REPO);
  if (!normalized) return false;
  const next = [normalized];
  if (next.join("\n") !== galleryState().repos.join("\n")) void resetForRepoChange(next);
  return true;
}

/** Appends a repo; duplicates are a no-op; empty/invalid input returns false. */
export function addGalleryRepo(raw: string): boolean {
  const text = raw.trim();
  if (text.length === 0) return false;
  const normalized = normalizeRepoUrl(text);
  if (!normalized) return false;
  const old = galleryState().repos;
  if (old.includes(normalized)) return true;
  void resetForRepoChange([...old, normalized]);
  return true;
}

/** Removes a repo; removing the last one restores the default repo. */
export function removeGalleryRepo(raw: string): boolean {
  const normalized = normalizeRepoUrl(raw);
  if (!normalized) return false;
  const old = galleryState().repos;
  if (!old.includes(normalized)) return false;
  const next = old.filter((r) => r !== normalized);
  void resetForRepoChange(next.length > 0 ? next : [DEFAULT_THEME_REPO]);
  return true;
}

/** Moves a repo up (delta -1) or down (+1) in priority order. */
export function moveGalleryRepo(raw: string, delta: number): boolean {
  const normalized = normalizeRepoUrl(raw);
  if (!normalized) return false;
  const old = galleryState().repos;
  const index = old.indexOf(normalized);
  if (index < 0) return false;
  const target = index + delta;
  if (delta === 0 || target < 0 || target >= old.length) return false;
  const next = [...old];
  const [item] = next.splice(index, 1);
  next.splice(target, 0, item);
  void resetForRepoChange(next);
  return true;
}

/** Restores the single default repository. */
export function restoreDefaultGalleryRepo(): boolean {
  if (galleryState().repos.length === 1 && galleryState().repos[0] === DEFAULT_THEME_REPO) return false;
  void resetForRepoChange([DEFAULT_THEME_REPO]);
  return true;
}

// ---------- item download + install ----------

function actionErrorText(err: unknown, networkFallback: string): string {
  const msg = err instanceof Error ? err.message : String(err ?? "");
  if (msg.includes("校验") || msg.includes("不兼容")) return msg;
  if (msg.includes("内容过大")) return "内容过大";
  return networkFallback;
}

function setActionError(kind: GalleryKind, message: string): void {
  galleryState.set({ ...galleryState(), downloadingKey: null, actionError: message, actionErrorKind: kind });
}

export function clearGalleryActionError(kind: GalleryKind): void {
  const st = galleryState();
  if (st.actionErrorKind === kind && st.actionError !== null) {
    galleryState.set({ ...st, actionError: null, actionErrorKind: null });
  }
}

export async function downloadVerified(item: GalleryItem, maxBytes: number): Promise<Uint8Array> {
  const repo = item.repoUrl || galleryState().repos[0] || DEFAULT_THEME_REPO;
  const fetcher = activeFetcher(repo);
  if (!fetcher) throw new Error("无法连接主题仓库");
  const limit = item.size > 0 && item.size <= maxBytes ? Math.min(item.size + 4096, maxBytes) : maxBytes;
  const bytes = await fetcher.fetch(item.download, limit);
  if (bytes.length === 0) throw new Error("内容校验失败");
  if (item.size > 0 && bytes.length !== item.size) throw new Error("内容校验失败");
  if (item.sha256 && sha256Hex(bytes).toLowerCase() !== item.sha256.toLowerCase()) throw new Error("内容校验失败");
  return bytes;
}

/** Downloads a gallery theme package with verification; reports action errors into gallery state. */
export async function downloadGalleryTheme(item: GalleryItem): Promise<{ ok: true; bytes: Uint8Array } | { ok: false; error: string }> {
  await ensureGalleryLoaded();
  const st = galleryState();
  if (item.kind !== "theme") return { ok: false, error: "内容校验失败" };
  if (st.downloadingKey !== null) return { ok: false, error: "正在下载" };
  const gen = generation;
  galleryState.set({ ...st, downloadingKey: itemKey(item.kind, item.id), actionError: null, actionErrorKind: null });
  try {
    const bytes = await downloadVerified(item, MAX_THEME_BYTES);
    if (gen !== generation) return { ok: false, error: "仓库已切换" };
    galleryState.set({ ...galleryState(), downloadingKey: null, actionError: null, actionErrorKind: null });
    return { ok: true, bytes };
  } catch (err) {
    if (gen !== generation) return { ok: false, error: "仓库已切换" };
    const msg = actionErrorText(err, "下载失败，请检查网络");
    setActionError("theme", msg);
    return { ok: false, error: msg };
  }
}

/** Marks a remote theme download as failed with a custom import error. */
export function failGalleryTheme(error: string): void {
  setActionError("theme", error);
}

function pruneInstalledTexts(): void {
  const keep = new Set(galleryState().installedStyleKeys);
  for (const key of Object.keys(installedStyleText)) {
    if (!keep.has(key)) delete installedStyleText[key];
  }
}

export async function useRemotePlayer(item: GalleryItem): Promise<void> {
  await ensureGalleryLoaded();
  if (item.kind !== "player" || galleryState().downloadingKey !== null) return;
  const gen = generation;
  const key = itemKey(item.kind, item.id);
  const existing = installedStyleText[key] ?? null;
  let preset: RemotePlayerPreset;
  try {
    if (existing !== null) {
      preset = parseRemotePlayerStyle(existing, item.id);
    } else {
      galleryState.set({ ...galleryState(), downloadingKey: key, actionError: null, actionErrorKind: null });
      let bytes: Uint8Array;
      try {
        bytes = await downloadVerified(item, MAX_PACKAGE_BYTES);
      } catch (err) {
        if (gen === generation) galleryState.set({ ...galleryState(), downloadingKey: null });
        throw err;
      }
      let parsed: RemotePlayerPreset;
      try {
        parsed = parseRemotePlayerStyle(utf8Decode(bytes), item.id);
      } catch (err) {
        if (gen === generation) galleryState.set({ ...galleryState(), downloadingKey: null });
        throw err;
      }
      if (gen !== generation) return;
      installedStyleText[key] = utf8Decode(bytes);
      preset = parsed;
      if (gen === generation) galleryState.set({ ...galleryState(), downloadingKey: null });
    }
  } catch (err) {
    if (existing !== null) delete installedStyleText[key];
    if (gen === generation) setActionError("player", actionErrorText(err, "下载失败，请检查网络"));
    return;
  }
  if (gen !== generation) return;
  const cur = galleryState();
  const keys = cur.installedStyleKeys.includes(key) ? cur.installedStyleKeys : [...cur.installedStyleKeys, key];
  galleryState.set({
    ...cur,
    selectedPlayerId: item.id,
    playerPreset: preset,
    installedStyleKeys: keys,
    downloadingKey: null,
    actionError: null,
    actionErrorKind: null,
  });
  pruneInstalledTexts();
  await persistPrefs();
}

export async function useRemoteLyric(item: GalleryItem): Promise<void> {
  await ensureGalleryLoaded();
  if (item.kind !== "lyric" || galleryState().downloadingKey !== null) return;
  const gen = generation;
  const key = itemKey(item.kind, item.id);
  const existing = installedStyleText[key] ?? null;
  let preset: RemoteLyricPreset;
  try {
    if (existing !== null) {
      preset = parseRemoteLyricStyle(existing, item.id);
    } else {
      galleryState.set({ ...galleryState(), downloadingKey: key, actionError: null, actionErrorKind: null });
      let bytes: Uint8Array;
      try {
        bytes = await downloadVerified(item, MAX_PACKAGE_BYTES);
      } catch (err) {
        if (gen === generation) galleryState.set({ ...galleryState(), downloadingKey: null });
        throw err;
      }
      let parsed: RemoteLyricPreset;
      try {
        parsed = parseRemoteLyricStyle(utf8Decode(bytes), item.id);
      } catch (err) {
        if (gen === generation) galleryState.set({ ...galleryState(), downloadingKey: null });
        throw err;
      }
      if (gen !== generation) return;
      installedStyleText[key] = utf8Decode(bytes);
      preset = parsed;
      if (gen === generation) galleryState.set({ ...galleryState(), downloadingKey: null });
    }
  } catch (err) {
    if (existing !== null) delete installedStyleText[key];
    if (gen === generation) setActionError("lyric", actionErrorText(err, "下载失败，请检查网络"));
    return;
  }
  if (gen !== generation) return;
  const cur = galleryState();
  const keys = cur.installedStyleKeys.includes(key) ? cur.installedStyleKeys : [...cur.installedStyleKeys, key];
  galleryState.set({
    ...cur,
    selectedLyricId: item.id,
    lyricPreset: preset,
    installedStyleKeys: keys,
    downloadingKey: null,
    actionError: null,
    actionErrorKind: null,
  });
  pruneInstalledTexts();
  await persistPrefs();
}

/** Clears the remote player style selection (returns to theme/follow slot). */
export function clearRemotePlayer(): void {
  const st = galleryState();
  if (st.selectedPlayerId === null && st.playerPreset === null) return;
  galleryState.set({ ...st, selectedPlayerId: null, playerPreset: null });
  void persistPrefs();
}

export function clearRemoteLyric(): void {
  const st = galleryState();
  if (st.selectedLyricId === null && st.lyricPreset === null) return;
  galleryState.set({ ...st, selectedLyricId: null, lyricPreset: null });
  void persistPrefs();
}

// ---------- previews ----------

const previewInFlight = new Map<string, Promise<string | null>>();
const previewRequested = new Set<string>();

/** Starts loading a preview once (safe to call from a reactive render). */
export function requestGalleryPreview(item: GalleryItem): void {
  const key = previewKey(item);
  if (previewRequested.has(key) || galleryState().previews[key]) return;
  previewRequested.add(key);
  void loadGalleryPreview(item).then((url) => {
    if (!url) previewRequested.delete(key);
  });
}

/** Loads a preview image (memory/storage cache first, then repository); failures return null. */
export function loadGalleryPreview(item: GalleryItem): Promise<string | null> {
  const key = previewKey(item);
  const cached = galleryState().previews[key];
  if (cached) return Promise.resolve(cached);
  const pending = previewInFlight.get(key);
  if (pending) return pending;
  const task = (async (): Promise<string | null> => {
    const gen = generation;
    const repo = item.repoUrl || galleryState().repos[0] || DEFAULT_THEME_REPO;
    const fetcher = activeFetcher(repo);
    if (!fetcher) return null;
    try {
      const payload = await fetcher.fetch(item.preview, MAX_PREVIEW_BYTES);
      const imageBytes = extractPreviewImageBytes(payload);
      const mime = sniffImageMime(imageBytes) ?? "image/webp";
      if (gen !== generation) return null;
      const url = dataUrl(mime, base64Encode(imageBytes));
      const cur = galleryState();
      if (cur.previews[key] === url) return url;
      const nextPreviews: Record<string, string> = { ...cur.previews, [key]: url };
      const keys = Object.keys(nextPreviews);
      while (keys.length > MAX_PERSISTED_PREVIEWS) {
        const old = keys.shift();
        if (old) delete nextPreviews[old];
      }
      galleryState.set({ ...galleryState(), previews: nextPreviews });
      void persistPreviews();
      return url;
    } catch {
      return null;
    } finally {
      previewInFlight.delete(key);
    }
  })();
  previewInFlight.set(key, task);
  return task;
}

/** Test helper: resets module state, caches and injected fetchers. */
export function resetGalleryForTest(): void {
  generation++;
  loaded = false;
  hydratedGen = -1;
  injectedFetcher = null;
  injectedFetcherForRepo = null;
  previewInFlight.clear();
  previewRequested.clear();
  knownRepoCacheKeys.clear();
  for (const key of Object.keys(installedStyleText)) delete installedStyleText[key];
  persistQueue = Promise.resolve();
  galleryState.set({ ...INITIAL_STATE, repos: [DEFAULT_THEME_REPO], previews: {} });
}
