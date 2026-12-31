// providers 注册表与 media.home 契约适配器。
// 对齐 docs/plugin-platform-design.md 与 src/services/plugin_media.rs：
// 只有已启用、已授权 audio.music（及 network.http）的 media.home 插件可被调用。

import { pluginHasGranted } from "./permissions";
import { findPlugin, plugins } from "./registry";
import { runtimeFor } from "./runtime";
import { resolveStreamForPlugin, type ResolvedStream } from "./sources";
import { PluginError, pluginError, type InstalledPlugin } from "./types";

export type ProviderMethod = (payload?: any) => unknown | Promise<unknown>;
export type ProviderImplementation = Record<string, ProviderMethod | undefined>;

const providerImplementations = new Map<string, Map<string, ProviderImplementation>>();

export function registerProviderImplementation(
  pluginId: string,
  role: string,
  implementation: ProviderImplementation,
): void {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  if (!plugin.manifest.provides.includes(role)) {
    throw pluginError("UNSUPPORTED", `插件未声明提供者角色 ${role}`);
  }
  if (!implementation || typeof implementation !== "object" || Array.isArray(implementation)) {
    throw pluginError("UNSUPPORTED", "提供者实现必须是对象");
  }
  let byRole = providerImplementations.get(pluginId);
  if (!byRole) {
    byRole = new Map();
    providerImplementations.set(pluginId, byRole);
  }
  byRole.set(role, implementation);
}

export function hasProviderImplementation(pluginId: string, role: string): boolean {
  return providerImplementations.get(pluginId)?.has(role) === true;
}

export function hasAnyProviderImplementation(pluginId: string): boolean {
  return (providerImplementations.get(pluginId)?.size ?? 0) > 0;
}

export function unregisterProviderImplementations(pluginId: string): void {
  providerImplementations.delete(pluginId);
}

export function clearProviderImplementations(): void {
  providerImplementations.clear();
}

export function cleanPluginError(raw: unknown): string {
  let text = raw instanceof Error ? raw.message : typeof raw === "string" ? raw : "";
  text = text.trim();
  const marker = "plugin call `";
  if (text.startsWith("[plugin_error]") && text.includes(marker)) {
    const afterTick = text.slice(text.indexOf("`") + 1);
    const close = afterTick.indexOf("`");
    if (close >= 0) {
      const rest = afterTick.slice(close + 1);
      const idx = rest.indexOf("failed: ");
      if (idx >= 0) text = rest.slice(idx + 8).trim();
    }
  }
  const line = text.split(/\r?\n/)[0]?.trim() ?? "";
  return (line || "插件执行失败").slice(0, 240);
}

function providerPermissionsReady(plugin: InstalledPlugin, role: string): { ok: boolean; message?: string } {
  if (role === "media.home") {
    if (!pluginHasGranted(plugin, "audio.music")) {
      return { ok: false, message: "插件未授予权限：audio.music" };
    }
  }
  if (plugin.manifest.permissions.includes("network.http") && !pluginHasGranted(plugin, "network.http")) {
    return { ok: false, message: "插件未授予权限：network.http" };
  }
  return { ok: true };
}

function runtimeReady(plugin: InstalledPlugin, role: string): boolean {
  return hasProviderImplementation(plugin.manifest.id, role) || runtimeFor(plugin.manifest.runtime).available;
}

function activeMediaProviders(): InstalledPlugin[] {
  const out: InstalledPlugin[] = [];
  for (const plugin of plugins()) {
    if (!plugin.enabled) continue;
    if (!plugin.manifest.provides.includes("media.home")) continue;
    if (!providerPermissionsReady(plugin, "media.home").ok) continue;
    if (!runtimeReady(plugin, "media.home")) continue;
    out.push(plugin);
  }
  return out;
}

/** 已启用且可调用的 media.home 插件。 */
export function mediaHomePlugins(): InstalledPlugin[] {
  return activeMediaProviders();
}

export function mediaHomeAvailable(): boolean {
  return activeMediaProviders().length > 0;
}

function requireMediaPlugin(): InstalledPlugin {
  const ready = activeMediaProviders()[0];
  if (ready) return ready;
  const enabled = plugins().find((p) => p.enabled && p.manifest.provides.includes("media.home"));
  if (!enabled) throw pluginError("NOT_AVAILABLE", "音乐首页插件未启用");
  const perm = providerPermissionsReady(enabled, "media.home");
  if (!perm.ok) throw pluginError("PERMISSION_DENIED", perm.message ?? "插件未授予权限");
  throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
}

/** 调用指定插件提供者角色的方法（`<role>.<method>`）。 */
export async function invokeProvider(
  pluginId: string,
  role: string,
  method: string,
  payload: unknown,
): Promise<unknown> {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  if (!plugin.enabled) throw pluginError("NOT_ENABLED", `插件未启用：${plugin.manifest.name}`);
  if (!plugin.manifest.provides.includes(role)) {
    throw pluginError("UNSUPPORTED", `插件未声明提供者角色 ${role}`);
  }
  const permission = providerPermissionsReady(plugin, role);
  if (!permission.ok) throw pluginError("PERMISSION_DENIED", permission.message ?? "插件未授予权限");
  const impl = providerImplementations.get(pluginId)?.get(role);
  if (impl) {
    const fn = impl[method];
    if (typeof fn !== "function") throw pluginError("UNSUPPORTED", `插件未实现 ${role}.${method}`);
    try {
      return await fn(payload);
    } catch (err) {
      if (err instanceof PluginError) throw err;
      throw pluginError("RUNTIME_ERROR", cleanPluginError(err));
    }
  }
  const runtime = runtimeFor("quickjs");
  if (!runtime.available) throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
  try {
    return await runtime.invoke(pluginId, `${role}.${method}`, payload);
  } catch (err) {
    if (err instanceof PluginError) throw err;
    throw pluginError("RUNTIME_ERROR", cleanPluginError(err));
  }
}

// ---------- media.home 契约类型与解析 ----------

export interface MediaAccount {
  label: string;
  provider: string;
  loggedIn: boolean;
  uid: string;
  nickname: string;
  avatarUrl: string;
}

export interface MediaQr {
  provider: string;
  kind: string;
  imageUrl: string;
  imageData: string;
  url: string;
  key: string;
  tip: string;
}

export interface MediaPoll {
  state: string;
  message: string;
  account?: MediaAccount;
}

export interface MediaPlaylist {
  id: string;
  provider: string;
  name: string;
  coverUrl: string;
  trackCount: number;
  creator: string;
}

export interface MediaTrack {
  id: string;
  info: Record<string, unknown>;
  title: string;
  artist: string;
  album: string;
  coverUrl: string;
  duration: number;
  provider: string;
  source: string;
}

export interface MediaArtist {
  provider: string;
  id: string;
  name: string;
  avatarUrl: string;
  coverUrl: string;
  trackCount: number;
}

export interface MediaAlbum {
  provider: string;
  id: string;
  name: string;
  coverUrl: string;
  artist: string;
  trackCount: number;
}

export interface MediaSearchResult {
  provider: string;
  items: MediaTrack[];
  artists: MediaArtist[];
  albums: MediaAlbum[];
}

function fieldStr(v: any, keys: readonly string[]): string {
  if (!v || typeof v !== "object") return "";
  for (const key of keys) {
    const value = v[key];
    if (typeof value === "string") {
      const s = value.trim();
      if (s && s !== "null") return s;
    } else if (typeof value === "number" && Number.isFinite(value)) {
      return String(value);
    }
  }
  return "";
}

function fieldU32(v: any, keys: readonly string[]): number {
  if (!v || typeof v !== "object") return 0;
  for (const key of keys) {
    const value = v[key];
    const n = typeof value === "number" ? value : typeof value === "string" ? Number(value) : 0;
    if (Number.isFinite(n) && n > 0) return Math.min(Math.floor(n), 0xffffffff);
  }
  return 0;
}

function arrayField(v: any, key: string): any[] {
  if (Array.isArray(v)) return v;
  if (v && typeof v === "object" && Array.isArray(v[key])) return v[key];
  if (v && typeof v === "object" && key === "accounts" && Array.isArray(v.items)) return v.items;
  if (v && typeof v === "object" && key === "items" && Array.isArray(v.tracks)) return v.tracks;
  if (v && typeof v === "object" && key === "items" && Array.isArray(v.playlists)) return v.playlists;
  return [];
}

function parseAccountItem(item: any, defaultProvider: string): MediaAccount | null {
  if (!item || typeof item !== "object") return null;
  const provider = fieldStr(item, ["provider"]) || defaultProvider;
  if (!provider) return null;
  const label = fieldStr(item, ["label"]) || (provider === "netease" ? "网易云音乐" : provider === "qq" ? "QQ 音乐" : provider);
  return {
    label,
    provider,
    loggedIn: item.loggedIn === true || item.logged_in === true,
    uid: fieldStr(item, ["uid"]),
    nickname: fieldStr(item, ["nickname"]),
    avatarUrl: fieldStr(item, ["avatarUrl", "avatar"]),
  };
}

export function parseAccounts(raw: any): MediaAccount[] {
  const out: MediaAccount[] = [];
  for (const item of arrayField(raw, "accounts")) {
    const account = parseAccountItem(item, "");
    if (account) out.push(account);
  }
  return out;
}

export function parseQr(raw: any, defaultProvider = ""): MediaQr {
  return {
    provider: fieldStr(raw, ["provider"]) || defaultProvider,
    kind: fieldStr(raw, ["kind"]),
    imageUrl: fieldStr(raw, ["imageUrl"]),
    imageData: fieldStr(raw, ["imageData"]),
    url: fieldStr(raw, ["url"]),
    key: fieldStr(raw, ["key"]),
    tip: fieldStr(raw, ["tip"]),
  };
}

export function parsePoll(raw: any, defaultProvider = ""): MediaPoll {
  const out: MediaPoll = {
    state: fieldStr(raw, ["state"]),
    message: fieldStr(raw, ["message"]),
  };
  if (raw && typeof raw === "object" && raw.account) {
    const account = parseAccountItem(raw.account, defaultProvider);
    if (account) out.account = account;
  }
  return out;
}

export function parsePlaylists(raw: any): MediaPlaylist[] {
  const out: MediaPlaylist[] = [];
  for (const item of arrayField(raw, "items")) {
    if (!item || typeof item !== "object") continue;
    const id = fieldStr(item, ["id"]);
    if (!id) continue;
    out.push({
      id,
      provider: fieldStr(item, ["provider"]),
      name: fieldStr(item, ["name", "title"]),
      coverUrl: fieldStr(item, ["coverUrl", "cover"]),
      trackCount: fieldU32(item, ["trackCount", "track_count", "count"]),
      creator: fieldStr(item, ["creator", "author"]),
    });
  }
  return out;
}

export function parseMediaTracks(raw: any): MediaTrack[] {
  const out: MediaTrack[] = [];
  for (const item of arrayField(raw, "items")) {
    if (!item || typeof item !== "object") continue;
    const id = fieldStr(item, ["id"]);
    const source = fieldStr(item, ["source"]).toLowerCase();
    if (!id || !source) continue;
    const info = item.info && typeof item.info === "object" && !Array.isArray(item.info) ? item.info : {};
    out.push({
      id,
      info,
      title: fieldStr(item, ["title", "name"]),
      artist: fieldStr(item, ["artist", "singer"]),
      album: fieldStr(item, ["album"]),
      coverUrl: fieldStr(item, ["coverUrl", "cover"]),
      duration: fieldU32(item, ["duration", "durationSeconds"]),
      provider: fieldStr(item, ["provider"]),
      source,
    });
  }
  return out;
}

function parseArtists(raw: any): MediaArtist[] {
  const out: MediaArtist[] = [];
  for (const item of arrayField(raw, "artists")) {
    if (!item || typeof item !== "object") continue;
    const id = fieldStr(item, ["id"]);
    if (!id) continue;
    out.push({
      provider: fieldStr(item, ["provider"]),
      id,
      name: fieldStr(item, ["name", "title"]),
      avatarUrl: fieldStr(item, ["avatarUrl", "avatar"]),
      coverUrl: fieldStr(item, ["coverUrl", "cover"]),
      trackCount: fieldU32(item, ["trackCount", "track_count"]),
    });
  }
  return out;
}

function parseAlbums(raw: any): MediaAlbum[] {
  const out: MediaAlbum[] = [];
  for (const item of arrayField(raw, "albums")) {
    if (!item || typeof item !== "object") continue;
    const id = fieldStr(item, ["id"]);
    if (!id) continue;
    out.push({
      provider: fieldStr(item, ["provider"]),
      id,
      name: fieldStr(item, ["name", "title"]),
      coverUrl: fieldStr(item, ["coverUrl", "cover"]),
      artist: fieldStr(item, ["artist"]),
      trackCount: fieldU32(item, ["trackCount", "track_count"]),
    });
  }
  return out;
}

export function parseLyrics(raw: any): string {
  return fieldStr(raw, ["lyrics", "lrc"]);
}

export function trackPayload(track: MediaTrack): Record<string, unknown> {
  return {
    id: track.id,
    source: track.source,
    info: track.info,
    title: track.title,
    artist: track.artist,
    album: track.album,
    coverUrl: track.coverUrl,
    duration: track.duration,
    provider: track.provider,
  };
}

async function invokeMedia(method: string, payload: any): Promise<unknown> {
  const plugin = requireMediaPlugin();
  return invokeProvider(plugin.manifest.id, "media.home", method, payload);
}

export async function getMediaAccounts(): Promise<MediaAccount[]> {
  return parseAccounts(await invokeMedia("accounts", {}));
}

export async function getMediaLoginQr(provider: string): Promise<MediaQr> {
  return parseQr(await invokeMedia("loginQr", { provider }), provider);
}

export async function pollMediaLogin(provider: string, key?: string, extra?: Record<string, unknown>): Promise<MediaPoll> {
  const payload: Record<string, unknown> = { provider, ...(extra ?? {}) };
  if (key) payload.key = key;
  return parsePoll(await invokeMedia("loginPoll", payload), provider);
}

export async function logoutMedia(provider: string): Promise<void> {
  await invokeMedia("logout", { provider });
}

export async function getMediaPlaylists(provider: string): Promise<MediaPlaylist[]> {
  return parsePlaylists(await invokeMedia("playlists", { provider }));
}

export async function getMediaRecommended(provider: string): Promise<MediaPlaylist[]> {
  return parsePlaylists(await invokeMedia("recommended", { provider }));
}

export async function getMediaPlaylistTracks(provider: string, id: string): Promise<MediaTrack[]> {
  return parseMediaTracks(await invokeMedia("playlistTracks", { provider, id }));
}

export async function searchMedia(provider: string, query: string): Promise<MediaSearchResult> {
  const raw = await invokeMedia("search", { provider, query });
  return {
    provider: fieldStr(raw, ["provider"]) || provider,
    items: parseMediaTracks(raw),
    artists: parseArtists(raw),
    albums: parseAlbums(raw),
  };
}

export async function getMediaArtistTracks(provider: string, id: string): Promise<MediaTrack[]> {
  return parseMediaTracks(await invokeMedia("artistTracks", { provider, id }));
}

export async function getMediaAlbumTracks(provider: string, id: string): Promise<MediaTrack[]> {
  return parseMediaTracks(await invokeMedia("albumTracks", { provider, id }));
}

export async function getMediaLyrics(track: MediaTrack): Promise<string> {
  return parseLyrics(await invokeMedia("lyrics", { provider: track.provider, track: trackPayload(track) }));
}

/** 经当前 media.home 插件解析曲目播放地址（`sources.getStream`）。 */
export async function resolveMediaStream(track: MediaTrack, quality: string = "standard"): Promise<ResolvedStream> {
  const plugin = requireMediaPlugin();
  return resolveStreamForPlugin(plugin, track, quality);
}

/** 页面与播放流程使用的统一音乐首页 provider 门面。 */
export const mediaHome = {
  available: mediaHomeAvailable,
  accounts: getMediaAccounts,
  loginQr: getMediaLoginQr,
  loginPoll: pollMediaLogin,
  logout: logoutMedia,
  playlists: getMediaPlaylists,
  recommended: getMediaRecommended,
  playlistTracks: getMediaPlaylistTracks,
  search: searchMedia,
  artistTracks: getMediaArtistTracks,
  albumTracks: getMediaAlbumTracks,
  lyrics: getMediaLyrics,
  resolveStream: resolveMediaStream,
};
