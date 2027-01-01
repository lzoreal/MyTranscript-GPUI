// Android global search music scope: real media provider selection, debounced
// cross-source search with stale-request cancellation, result/error
// normalization, artist/album detail loading and scope shaping.
// Provider availability comes from the shared musicAvailability() gate and the
// active MediaProvider slot; nothing is hardcoded or faked here.

import { signal } from "nsh";
import {
  activeMediaProvider,
  unavailableMediaProvider,
  type MediaAlbum,
  type MediaArtist,
  type MediaProvider,
  type MediaSearchAll,
  type MediaTrack,
} from "../../contracts/media";
import { musicAvailability } from "./adapters";

export const MUSIC_SEARCH_DEBOUNCE_MS = 420;
export const MUSIC_ALL_TRACK_LIMIT = 5;
export const MUSIC_ALL_ARTIST_LIMIT = 3;
export const MUSIC_ALL_ALBUM_LIMIT = 5;

export type SearchScope = "all" | "music" | "artists" | "albums" | "show" | "episode" | "radio" | "online";
export type MusicSearchScope = "music" | "artists" | "albums";

export interface SearchScopeOption {
  id: SearchScope;
  label: string;
}

const BASE_SCOPES: SearchScopeOption[] = [
  { id: "all", label: "全部" },
  { id: "show", label: "节目" },
  { id: "episode", label: "单集" },
  { id: "radio", label: "电台" },
  { id: "online", label: "在线" },
];

const MUSIC_SCOPES: SearchScopeOption[] = [
  { id: "music", label: "音乐" },
  { id: "artists", label: "歌手" },
  { id: "albums", label: "专辑" },
];

export function isMusicScope(scope: SearchScope): scope is MusicSearchScope {
  return scope === "music" || scope === "artists" || scope === "albums";
}

/** Old ExpressiveSearch order: 全部 / 音乐 / 歌手 / 专辑 / 节目 / 单集 / 电台 / 在线. */
export function visibleSearchScopes(musicAvailable: boolean): SearchScopeOption[] {
  if (!musicAvailable) return BASE_SCOPES;
  return [BASE_SCOPES[0], ...MUSIC_SCOPES, ...BASE_SCOPES.slice(1)];
}

/** Music scopes disappear without a music plugin; any stale music scope falls back to 全部. */
export function effectiveSearchScope(scope: SearchScope, musicAvailable: boolean): SearchScope {
  return !musicAvailable && isMusicScope(scope) ? "all" : scope;
}

export function searchPlaceholder(musicAvailable: boolean): string {
  return musicAvailable ? "搜索音乐、歌手、专辑、节目" : "搜索节目、单集、电台";
}

// ---------- Provider selection ----------

export interface SearchMusicProviderSelection {
  available: boolean;
  provider: MediaProvider | null;
}

/**
 * Same gate as AndroidMusicHomePage: musicAvailability() must report a real
 * (non-mock) provider and the active provider must still report available().
 * MediaProvider.searchAll(query) takes no account key, so global search uses
 * the active provider slot; switching accounts on the music page updates that
 * same slot.
 */
export function selectSearchMusicProvider(): SearchMusicProviderSelection {
  const availability = musicAvailability();
  const provider = activeMediaProvider() ?? unavailableMediaProvider;
  if (!availability.available || provider.id === "mock" || !provider.available()) {
    return { available: false, provider: null };
  }
  return { available: true, provider };
}

// ---------- Search state & normalization ----------

export type MusicSearchStatus = "idle" | "loading" | "success" | "error";

export interface MusicSearchState {
  query: string;
  status: MusicSearchStatus;
  tracks: MediaTrack[];
  artists: MediaArtist[];
  albums: MediaAlbum[];
  error: string | null;
}

export function idleMusicSearchState(): MusicSearchState {
  return { query: "", status: "idle", tracks: [], artists: [], albums: [], error: null };
}

export const musicSearchState = signal<MusicSearchState>(idleMusicSearchState());

function hasId(value: unknown): boolean {
  return Boolean(
    value &&
      typeof value === "object" &&
      typeof (value as { id?: unknown }).id === "string" &&
      ((value as { id: string }).id.length > 0),
  );
}

function cleanTracks(raw: unknown): MediaTrack[] {
  return Array.isArray(raw) ? (raw.filter(hasId) as MediaTrack[]) : [];
}

function cleanArtists(raw: unknown): MediaArtist[] {
  return Array.isArray(raw) ? (raw.filter(hasId) as MediaArtist[]) : [];
}

function cleanAlbums(raw: unknown): MediaAlbum[] {
  return Array.isArray(raw) ? (raw.filter(hasId) as MediaAlbum[]) : [];
}

export function normalizeSearchMusicResult(query: string, raw: MediaSearchAll | null | undefined): MusicSearchState {
  const q = query.trim();
  const source = raw && typeof raw === "object" ? raw : undefined;
  return {
    query: q,
    status: "success",
    tracks: cleanTracks(source?.tracks),
    artists: cleanArtists(source?.artists),
    albums: cleanAlbums(source?.albums),
    error: null,
  };
}

/** Surface the provider's real error message (first line, trimmed); fall back only when blank. */
export function normalizeSearchMusicError(err: unknown, fallback = "音乐检索失败，请稍后重试"): string {
  const raw = err instanceof Error ? err.message : typeof err === "string" ? err : "";
  const line = raw.trim().split(/\r?\n/)[0]?.trim() ?? "";
  return (line || fallback).slice(0, 240);
}

// ---------- Debounce & request sequence cancellation ----------

let requestSeq = 0;
let debounceTimer: ReturnType<typeof setTimeout> | undefined;

export function cancelMusicSearchTimer(): void {
  if (debounceTimer !== undefined) {
    clearTimeout(debounceTimer);
    debounceTimer = undefined;
  }
}

/** Drop the debounce timer, invalidate any in-flight request and clear search + detail state. */
export function resetMusicSearch(): void {
  requestSeq++;
  cancelMusicSearchTimer();
  musicSearchState.set(idleMusicSearchState());
  closeMusicCollectionDetail();
}

function loadingState(query: string): MusicSearchState {
  return { query, status: "loading", tracks: [], artists: [], albums: [], error: null };
}

export function hasPendingMusicSearchTimer(): boolean {
  return debounceTimer !== undefined;
}

/** Run one search now; results from a superseded sequence number are discarded. */
export async function runMusicSearch(
  query: string,
  selection: SearchMusicProviderSelection = selectSearchMusicProvider(),
): Promise<MusicSearchState | null> {
  const q = query.trim();
  const seq = ++requestSeq;
  cancelMusicSearchTimer();
  if (!q || !selection.available || !selection.provider || !selection.provider.available()) {
    musicSearchState.set(idleMusicSearchState());
    return null;
  }
  const provider = selection.provider;
  musicSearchState.set(loadingState(q));
  try {
    const raw = await provider.searchAll(q);
    if (seq !== requestSeq) return null;
    const next = normalizeSearchMusicResult(q, raw);
    musicSearchState.set(next);
    return next;
  } catch (err) {
    if (seq !== requestSeq) return null;
    const next: MusicSearchState = {
      query: q,
      status: "error",
      tracks: [],
      artists: [],
      albums: [],
      error: normalizeSearchMusicError(err),
    };
    musicSearchState.set(next);
    return next;
  }
}

/**
 * Schedule a music search for the trimmed query. Typing restarts the 420ms
 * debounce; submit/recent terms pass immediate=true. Changing the query
 * invalidates the previous sequence immediately, so stale successes/errors can
 * never overwrite the newer query's state.
 */
export function scheduleMusicSearch(rawQuery: string, opts: { immediate?: boolean } = {}): void {
  const q = rawQuery.trim();
  const selection = selectSearchMusicProvider();
  if (!q || !selection.available || !selection.provider) {
    resetMusicSearch();
    return;
  }
  const current = musicSearchState();
  if (current.query === q) {
    if (current.status === "loading") {
      if (opts.immediate && debounceTimer !== undefined) {
        cancelMusicSearchTimer();
        void runMusicSearch(q, selection);
      }
      return;
    }
    if (current.status === "success") return;
  }
  cancelMusicSearchTimer();
  requestSeq++;
  musicSearchState.set(loadingState(q));
  if (opts.immediate) {
    void runMusicSearch(q, selection);
    return;
  }
  debounceTimer = setTimeout(() => {
    debounceTimer = undefined;
    void runMusicSearch(q, selection);
  }, MUSIC_SEARCH_DEBOUNCE_MS);
}

export interface SearchMusicFeedback {
  waiting: boolean;
  error: string | null;
}

/** Loading/error feedback for the current query; a result for another query is never treated as current. */
export function searchMusicFeedback(state: MusicSearchState, rawQuery: string, available: boolean): SearchMusicFeedback {
  const q = rawQuery.trim();
  if (!available || !q) return { waiting: false, error: null };
  if (state.query !== q || state.status === "loading") return { waiting: true, error: null };
  if (state.status === "error") return { waiting: false, error: state.error ?? "音乐检索失败，请稍后重试" };
  return { waiting: false, error: null };
}

// ---------- Scope shaping ----------

export interface MusicSearchSections {
  tracks: MediaTrack[];
  artists: MediaArtist[];
  albums: MediaAlbum[];
  totalTracks: number;
  totalArtists: number;
  totalAlbums: number;
}

/** 全部 shows capped previews (tracks 5 / artists 3 / albums 5); dedicated scopes show every hit. */
export function musicSectionsForScope(state: MusicSearchState, scope: SearchScope): MusicSearchSections {
  const totalTracks = state.tracks.length;
  const totalArtists = state.artists.length;
  const totalAlbums = state.albums.length;
  if (scope !== "all" && !isMusicScope(scope)) {
    return { tracks: [], artists: [], albums: [], totalTracks, totalArtists, totalAlbums };
  }
  const tracks =
    scope === "all" ? state.tracks.slice(0, MUSIC_ALL_TRACK_LIMIT) : scope === "music" ? state.tracks.slice() : [];
  const artists =
    scope === "all" ? state.artists.slice(0, MUSIC_ALL_ARTIST_LIMIT) : scope === "artists" ? state.artists.slice() : [];
  const albums =
    scope === "all" ? state.albums.slice(0, MUSIC_ALL_ALBUM_LIMIT) : scope === "albums" ? state.albums.slice() : [];
  return { tracks, artists, albums, totalTracks, totalArtists, totalAlbums };
}

// ---------- Row metadata & playback ----------

export function musicProviderLabel(provider: string): string {
  if (provider === "netease") return "网易云";
  if (provider === "qq") return "QQ 音乐";
  if (provider === "archive") return "免费音频";
  return "音乐";
}

export function musicArtistSubtitle(artist: MediaArtist): string {
  const alias = artist.alias?.trim() ?? "";
  return [
    "歌手",
    alias,
    artist.trackCount && artist.trackCount > 0 ? `${artist.trackCount} 首` : "",
    artist.albumCount && artist.albumCount > 0 ? `${artist.albumCount} 张专辑` : "",
  ]
    .filter(Boolean)
    .join(" · ");
}

export function musicAlbumSubtitle(album: MediaAlbum): string {
  return [
    album.artist?.trim() ?? "",
    album.publishYear && album.publishYear > 0 ? String(album.publishYear) : "",
    album.trackCount && album.trackCount > 0 ? `${album.trackCount} 首` : "",
    "专辑",
  ]
    .filter(Boolean)
    .join(" · ");
}

export function musicTrackPlaybackId(providerId: string, track: Pick<MediaTrack, "provider" | "id">): string {
  return `music:${providerId}:${track.provider}:${track.id}`;
}

export interface MusicPlaybackActions {
  play: (
    provider: MediaProvider,
    list: readonly MediaTrack[],
    startIndex: number,
    opts?: { openPlayer?: boolean },
  ) => unknown;
  toggle: () => unknown;
  currentTrackId?: string | null;
}

/** Mirror the music page: re-pressing the active track toggles; otherwise play its list and open the player. */
export function activateMusicTrack(
  provider: MediaProvider,
  list: readonly MediaTrack[],
  index: number,
  actions: MusicPlaybackActions,
): "played" | "toggled" | "none" {
  if (index < 0 || index >= list.length) return "none";
  const chosen = list[index];
  if (!chosen) return "none";
  if (actions.currentTrackId && actions.currentTrackId === musicTrackPlaybackId(provider.id, chosen)) {
    actions.toggle();
    return "toggled";
  }
  actions.play(provider, list, index, { openPlayer: true });
  return "played";
}

// ---------- Artist / album collection detail ----------

export type MusicCollectionKind = "artist" | "album";

export interface MusicCollectionDetailState {
  kind: MusicCollectionKind;
  /** Active provider id used for playback identity (`music:<providerId>:<trackProvider>:<trackId>`). */
  providerId: string;
  itemProvider: string;
  id: string;
  name: string;
  coverUrl: string;
  subtitle: string;
  loading: boolean;
  error: string | null;
  tracks: MediaTrack[];
}

export const musicCollectionDetail = signal<MusicCollectionDetailState | null>(null);
let detailSeq = 0;

export function closeMusicCollectionDetail(): void {
  detailSeq++;
  if (musicCollectionDetail() !== null) musicCollectionDetail.set(null);
}

export function loadMusicCollectionTracks(
  provider: MediaProvider,
  kind: MusicCollectionKind,
  ref: { provider: string; id: string },
): Promise<MediaTrack[]> {
  return kind === "artist" ? provider.artistTracks(ref.provider, ref.id) : provider.albumTracks(ref.provider, ref.id);
}

/** Open the artist's hot tracks or the album's tracks through the active provider. */
export function openMusicCollectionDetail(
  kind: MusicCollectionKind,
  item: MediaArtist | MediaAlbum,
  selection: SearchMusicProviderSelection = selectSearchMusicProvider(),
): Promise<MusicCollectionDetailState | null> {
  const seq = ++detailSeq;
  if (!selection.available || !selection.provider) {
    musicCollectionDetail.set(null);
    return Promise.resolve(null);
  }
  const provider = selection.provider;
  const base: MusicCollectionDetailState = {
    kind,
    providerId: provider.id,
    itemProvider: item.provider,
    id: item.id,
    name: item.name,
    coverUrl: item.coverUrl ?? "",
    subtitle: kind === "artist" ? musicArtistSubtitle(item as MediaArtist) : musicAlbumSubtitle(item as MediaAlbum),
    loading: true,
    error: null,
    tracks: [],
  };
  musicCollectionDetail.set(base);
  return loadMusicCollectionTracks(provider, kind, item)
    .then((raw) => {
      if (seq !== detailSeq) return null;
      const next: MusicCollectionDetailState = { ...base, loading: false, tracks: cleanTracks(raw) };
      musicCollectionDetail.set(next);
      return next;
    })
    .catch((err) => {
      if (seq !== detailSeq) return null;
      const next: MusicCollectionDetailState = {
        ...base,
        loading: false,
        error: normalizeSearchMusicError(err, "加载失败，请稍后重试"),
      };
      musicCollectionDetail.set(next);
      return next;
    });
}
