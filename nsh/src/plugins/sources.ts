// 音源接口：声明式音源的宿主侧抓取/解析，以及 QuickJS 音源实现注册与 `sources.getStream` 解析。

import {
  MAX_AUDIO_RESPONSE_BYTES,
  detailUrl,
  parseJsonResponse,
  parseTracks,
  parseWorks,
  searchUrl,
} from "./declarative";
import { pluginHasGranted } from "./permissions";
import { findPlugin, plugins } from "./registry";
import { runtimeFor } from "./runtime";
import {
  PluginError,
  pluginError,
  type AudioSourceSpec,
  type AudioTrack,
  type AudioWork,
  type InstalledPlugin,
} from "./types";

export interface SourceSearchOptions {
  limit?: number;
  sort?: string;
}

/** QuickJS 插件通过 `sources.register(impl)` 注册的实现（随原生运行时接入）。 */
export interface SourceImplementation {
  search?: (query: string, options?: SourceSearchOptions) => unknown | Promise<unknown>;
  getDetail?: (id: string) => unknown | Promise<unknown>;
  getTracks?: (workId: string) => unknown | Promise<unknown>;
  getStream?: (track: any, quality: string, payload?: unknown) => unknown | Promise<unknown>;
  getLyrics?: (track: any) => unknown | Promise<unknown>;
  getCover?: (track: any) => unknown | Promise<unknown>;
  getPlaylists?: (query: string) => unknown | Promise<unknown>;
}

export interface ResolvedStream {
  pluginId: string;
  url: string;
  mime?: string;
  quality?: string;
}

export type JsonFetcher = (url: string) => Promise<unknown>;

const sourceImplementations = new Map<string, SourceImplementation>();

export function registerSourceImplementation(pluginId: string, implementation: SourceImplementation): void {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  if (plugin.manifest.runtime !== "quickjs") {
    throw pluginError("UNSUPPORTED", "仅 QuickJS 插件可注册脚本音源");
  }
  if (!implementation || typeof implementation !== "object") {
    throw pluginError("UNSUPPORTED", "音源实现必须是对象");
  }
  const okay = (["search", "getDetail", "getTracks", "getStream", "getLyrics", "getCover", "getPlaylists"] as const).every(
    (key) => implementation[key] === undefined || typeof implementation[key] === "function",
  );
  if (!okay) throw pluginError("UNSUPPORTED", "音源实现的方法必须是函数");
  sourceImplementations.set(pluginId, implementation);
}

export function unregisterSourceImplementation(pluginId: string): void {
  sourceImplementations.delete(pluginId);
}

export function clearSourceImplementations(): void {
  sourceImplementations.clear();
}

export function hasSourceImplementation(pluginId: string): boolean {
  return sourceImplementations.has(pluginId);
}

function sourceAudioPermission(plugin: InstalledPlugin): string | null {
  const manifest = plugin.manifest;
  const spec = manifest.audioSource;
  if (spec) {
    return spec.media === "audiobook" ? "audio.audiobook" : "audio.music";
  }
  if (manifest.permissions.includes("audio.music")) return "audio.music";
  if (manifest.permissions.includes("audio.audiobook")) return "audio.audiobook";
  return null;
}

function assertPluginEnabled(plugin: InstalledPlugin): void {
  if (!plugin.enabled) throw pluginError("NOT_ENABLED", `插件未启用：${plugin.manifest.name}`);
}

function assertQuickJsSourceReady(plugin: InstalledPlugin): void {
  assertPluginEnabled(plugin);
  if (plugin.manifest.runtime !== "quickjs") throw pluginError("UNSUPPORTED", "插件不是脚本音源");
  const perm = sourceAudioPermission(plugin);
  if (!perm || !pluginHasGranted(plugin, perm)) {
    throw pluginError("PERMISSION_DENIED", `插件未授予权限：${perm ?? "audio.music"}`);
  }
  if (plugin.manifest.permissions.includes("network.http") && !pluginHasGranted(plugin, "network.http")) {
    throw pluginError("PERMISSION_DENIED", "插件未授予权限：network.http");
  }
}

function assertDeclarativeSourceReady(plugin: InstalledPlugin): AudioSourceSpec {
  const spec = plugin.manifest.audioSource;
  if (plugin.manifest.runtime !== "declarative" || !spec) {
    throw pluginError("UNSUPPORTED", "插件没有声明式音源");
  }
  assertPluginEnabled(plugin);
  const need = spec.media === "audiobook" ? "audio.audiobook" : "audio.music";
  if (!pluginHasGranted(plugin, need)) throw pluginError("PERMISSION_DENIED", `插件未授予权限：${need}`);
  if (!pluginHasGranted(plugin, "network.http")) throw pluginError("PERMISSION_DENIED", "插件未授予权限：network.http");
  return spec;
}

export function validateStreamUrl(raw: unknown): string {
  const url = typeof raw === "string" ? raw.trim() : "";
  if (!url) throw pluginError("SOURCE", "音源没有返回可播放地址");
  if (!url.startsWith("https://") || /[\s\u0000-\u001f\u007f]/.test(url)) {
    throw pluginError("SOURCE", "音源返回的播放地址必须使用 HTTPS");
  }
  return url;
}

function httpsOrEmpty(value: unknown): string {
  const s = typeof value === "string" ? value.trim() : "";
  if (s.startsWith("https://") && !/[\s\u0000-\u001f\u007f]/.test(s)) return s;
  return "";
}

function finiteDuration(...candidates: unknown[]): number | undefined {
  for (const value of candidates) {
    const n = typeof value === "number" ? value : typeof value === "string" && value.trim() ? Number(value) : NaN;
    if (Number.isFinite(n) && n >= 0) return Math.round(n);
  }
  return undefined;
}

function normalizeWork(pluginId: string, raw: any): AudioWork | null {
  if (!raw || typeof raw !== "object") return null;
  const id = String(raw.id ?? raw.workId ?? raw.work_id ?? raw.identifier ?? "").trim();
  const title = String(raw.title ?? raw.name ?? "").trim();
  if (!id || !title) return null;
  const duration = finiteDuration(raw.durationSeconds, raw.duration_seconds, raw.duration);
  const work: AudioWork = {
    pluginId,
    id,
    title,
    artist: String(raw.artist ?? raw.creator ?? "").trim(),
    album: String(raw.album ?? "").trim(),
    cover: httpsOrEmpty(raw.cover ?? raw.coverUrl),
    stream: httpsOrEmpty(raw.stream ?? raw.streamUrl ?? raw.url),
  };
  if (duration !== undefined) work.durationSeconds = duration;
  return work;
}

function normalizeTrack(pluginId: string, workId: string, raw: any): AudioTrack | null {
  if (!raw || typeof raw !== "object") return null;
  const id = String(raw.id ?? raw.trackId ?? "").trim();
  const stream = httpsOrEmpty(raw.stream ?? raw.streamUrl ?? raw.url);
  if (!id || !stream) return null;
  const title = String(raw.title ?? raw.name ?? id).trim() || id;
  const duration = finiteDuration(raw.durationSeconds, raw.duration_seconds, raw.duration);
  const track: AudioTrack = {
    pluginId,
    workId: String(raw.workId ?? raw.work_id ?? workId),
    id,
    title,
    artist: String(raw.artist ?? "").trim(),
    album: String(raw.album ?? "").trim(),
    cover: httpsOrEmpty(raw.cover ?? raw.coverUrl),
    stream,
  };
  if (duration !== undefined) track.durationSeconds = duration;
  return track;
}

function rawItems(raw: any): any[] {
  if (Array.isArray(raw)) return raw;
  if (raw && typeof raw === "object" && Array.isArray(raw.items)) return raw.items;
  if (raw && typeof raw === "object" && Array.isArray(raw.tracks)) return raw.tracks;
  return [];
}

function cleanSourceError(err: unknown): string {
  const message = err instanceof Error ? err.message : typeof err === "string" ? err : "";
  return (message.trim() || "音源请求失败").slice(0, 240);
}

async function callSourceMethod<T>(fn: () => T | Promise<T>): Promise<T> {
  try {
    return await fn();
  } catch (err) {
    if (err instanceof PluginError) throw err;
    throw pluginError("SOURCE", cleanSourceError(err));
  }
}

/** 校验 HTTPS、超时、响应大小上限并解析 JSON（供声明式音源使用）。 */
export async function fetchJsonFromUrl(url: string, fetchImpl?: any): Promise<unknown> {
  if (!url.startsWith("https://") || /[\s\u0000-\u001f\u007f]/.test(url)) {
    throw pluginError("NETWORK", "网络请求必须使用 HTTPS");
  }
  const doFetch = fetchImpl ?? (globalThis as any).fetch;
  if (typeof doFetch !== "function") throw pluginError("NETWORK", "当前环境不支持网络请求");
  let timer: ReturnType<typeof setTimeout> | undefined;
  let response: any;
  try {
    const timeout = new Promise<never>((_, reject) => {
      timer = setTimeout(() => reject(pluginError("NETWORK", "网络请求超时")), 12000);
    });
    response = await Promise.race([
      Promise.resolve(
        doFetch(url, { headers: { Accept: "application/json", "User-Agent": "MyTranscript/0.1.1" } }),
      ),
      timeout,
    ]);
  } catch (err) {
    if (timer !== undefined) clearTimeout(timer);
    if (err instanceof PluginError) throw err;
    throw pluginError("NETWORK", `网络请求失败：${cleanSourceError(err)}`);
  }
  if (timer !== undefined) clearTimeout(timer);
  if (!response || typeof response !== "object") throw pluginError("NETWORK", "网络请求失败：响应无效");
  const status = typeof response.status === "number" ? response.status : 0;
  if (response.ok === false || (status > 0 && (status < 200 || status >= 300))) {
    throw pluginError("NETWORK", `网络请求失败（HTTP ${status || "?"}）`);
  }
  if (typeof response.url === "string" && response.url && !response.url.startsWith("https://")) {
    throw pluginError("NETWORK", "重定向后的地址必须使用 HTTPS");
  }
  let text: string;
  try {
    text = await response.text();
  } catch (err) {
    throw pluginError("NETWORK", `读取响应失败：${cleanSourceError(err)}`);
  }
  if (new TextEncoder().encode(text).length > MAX_AUDIO_RESPONSE_BYTES) {
    throw pluginError("NETWORK", "音源响应超过 2 MB 上限");
  }
  try {
    return parseJsonResponse(text);
  } catch (err) {
    throw pluginError("NETWORK", cleanSourceError(err));
  }
}

const defaultJsonFetcher: JsonFetcher = (url) => fetchJsonFromUrl(url);

export async function searchDeclarativeSource(
  pluginId: string,
  query: string,
  fetcher: JsonFetcher = defaultJsonFetcher,
): Promise<AudioWork[]> {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  const spec = assertDeclarativeSourceReady(plugin);
  const q = query.trim();
  if (!q) return [];
  const url = searchUrl(spec, q);
  const root = await fetcher(url);
  return callSourceMethod(() => parseWorks(pluginId, spec, root));
}

export async function tracksDeclarativeSource(
  pluginId: string,
  work: AudioWork,
  fetcher: JsonFetcher = defaultJsonFetcher,
): Promise<AudioTrack[]> {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  const spec = assertDeclarativeSourceReady(plugin);
  const url = detailUrl(spec, work);
  if (!url) throw pluginError("SOURCE", "该音源没有声明详情接口");
  const root = await fetcher(url);
  return callSourceMethod(() => parseTracks(pluginId, spec, work, root));
}

/** 搜索音源：声明式直接抓取解析，QuickJS 走已注册实现或运行时调用。 */
export async function searchSource(
  pluginId: string,
  query: string,
  options: SourceSearchOptions = {},
  fetcher: JsonFetcher = defaultJsonFetcher,
): Promise<AudioWork[]> {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  if (plugin.manifest.runtime === "declarative") {
    return searchDeclarativeSource(pluginId, query, fetcher);
  }
  assertQuickJsSourceReady(plugin);
  const impl = sourceImplementations.get(pluginId);
  const raw = await callSourceMethod(() =>
    impl?.search
      ? impl.search(query, options)
      : (() => {
          const rt = runtimeFor("quickjs");
          if (!rt.available) throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
          return rt.invoke(pluginId, "sources.search", { query, options });
        })(),
  );
  const out: AudioWork[] = [];
  const seen = new Set<string>();
  for (const item of rawItems(raw)) {
    if (out.length >= 60) break;
    const work = normalizeWork(pluginId, item);
    if (!work || seen.has(work.id)) continue;
    seen.add(work.id);
    out.push(work);
  }
  return out;
}

/** 读取作品音轨：声明式抓详情，QuickJS 调用 getTracks。 */
export async function getSourceTracks(
  pluginId: string,
  work: AudioWork,
  fetcher: JsonFetcher = defaultJsonFetcher,
): Promise<AudioTrack[]> {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  if (plugin.manifest.runtime === "declarative") {
    return tracksDeclarativeSource(pluginId, work, fetcher);
  }
  assertQuickJsSourceReady(plugin);
  const impl = sourceImplementations.get(pluginId);
  const raw = await callSourceMethod(() =>
    impl?.getTracks
      ? impl.getTracks(work.id)
      : (() => {
          const rt = runtimeFor("quickjs");
          if (!rt.available) throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
          return rt.invoke(pluginId, "sources.getTracks", { workId: work.id });
        })(),
  );
  const out: AudioTrack[] = [];
  const seen = new Set<string>();
  for (const item of rawItems(raw)) {
    if (out.length >= 300) break;
    const track = normalizeTrack(pluginId, work.id, item);
    if (!track || seen.has(track.id)) continue;
    seen.add(track.id);
    out.push(track);
  }
  return out;
}

export function normalizeStreamResult(pluginId: string, raw: unknown, requestedQuality: string): ResolvedStream {
  let urlValue: unknown;
  let mime: string | undefined;
  let quality: string | undefined;
  if (typeof raw === "string") {
    urlValue = raw;
  } else if (raw && typeof raw === "object") {
    const obj = raw as any;
    urlValue = obj.url ?? obj.streamUrl ?? obj.stream;
    if (typeof obj.mime === "string" && obj.mime.trim()) mime = obj.mime.trim();
    if (typeof obj.quality === "string" && obj.quality.trim()) quality = obj.quality.trim();
  }
  const url = validateStreamUrl(urlValue);
  const out: ResolvedStream = { pluginId, url, quality: quality ?? requestedQuality };
  if (mime) out.mime = mime;
  return out;
}

function streamTrackPayload(track: any): any {
  if (!track || typeof track !== "object") return {};
  const info = track.info && typeof track.info === "object" ? track.info : {};
  return {
    id: String(track.id ?? ""),
    source: String(track.source ?? track.provider ?? ""),
    provider: String(track.provider ?? track.source ?? ""),
    info,
    title: String(track.title ?? ""),
    artist: String(track.artist ?? ""),
    album: String(track.album ?? ""),
    coverUrl: String(track.coverUrl ?? track.cover ?? ""),
    duration: typeof track.duration === "number" ? track.duration : 0,
    stream: String(track.stream ?? ""),
  };
}

/** 使用指定插件解析播放地址（`sources.getStream`）。 */
export async function resolveStreamForPlugin(
  plugin: InstalledPlugin,
  track: any,
  quality: string = "standard",
): Promise<ResolvedStream> {
  const pluginId = plugin.manifest.id;
  if (plugin.manifest.runtime === "declarative") {
    assertDeclarativeSourceReady(plugin);
    const url = validateStreamUrl(track && (track.stream ?? track.url));
    return { pluginId, url, quality };
  }
  assertQuickJsSourceReady(plugin);
  const impl = sourceImplementations.get(pluginId);
  const raw = await callSourceMethod(() =>
    impl?.getStream
      ? impl.getStream(streamTrackPayload(track), quality, undefined)
      : (() => {
          const rt = runtimeFor("quickjs");
          if (!rt.available) throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
          return rt.invoke(pluginId, "sources.getStream", { track: streamTrackPayload(track), quality });
        })(),
  );
  return normalizeStreamResult(pluginId, raw, quality);
}

function sourceCandidates(): InstalledPlugin[] {
  return plugins().filter((plugin) => {
    const m = plugin.manifest;
    if (!plugin.enabled) return false;
    if (m.runtime === "declarative") return Boolean(m.audioSource);
    return sourceImplementations.has(m.id) || m.provides.includes("media.home");
  });
}

/** 通用流解析接口：按显式 pluginId，或已启用的音源插件（优先已注册实现）解析。 */
export async function resolveSourceStream(
  track: any,
  quality: string = "standard",
  explicitPluginId?: string,
): Promise<ResolvedStream> {
  const pluginId = explicitPluginId ?? (typeof track?.pluginId === "string" ? track.pluginId : "");
  if (pluginId) {
    const plugin = findPlugin(pluginId);
    if (!plugin) throw pluginError("NOT_FOUND", "音源插件不存在");
    return resolveStreamForPlugin(plugin, track, quality);
  }
  const candidates = sourceCandidates();
  if (candidates.length === 0) {
    const anyConfigured = plugins().some((p) => p.manifest.runtime === "quickjs" && sourceImplementations.has(p.manifest.id));
    if (anyConfigured) throw pluginError("NOT_ENABLED", "音源插件未启用");
    throw pluginError("NOT_AVAILABLE", "没有可用的音源插件");
  }
  // 优先使用已注册脚本实现的插件（音乐首页等），其次声明式音源插件。
  const quickjs = candidates.find((p) => p.manifest.runtime === "quickjs" && sourceImplementations.has(p.manifest.id));
  const chosen = quickjs ?? candidates[0];
  return resolveStreamForPlugin(chosen, track, quality);
}

export function sourceSearchUrl(pluginId: string, query: string): string | null {
  const plugin = findPlugin(pluginId);
  if (!plugin?.manifest.audioSource) return null;
  return searchUrl(plugin.manifest.audioSource, query.trim());
}
