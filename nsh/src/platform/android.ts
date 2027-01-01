// Android native host adapter for MyTranscript on nsh.
//
// The Kotlin host library in `nsh/android-host/` is merged into the APK built by
// `nsh package --target android`. It registers handlers on NSH's NshView bridge, so the app
// reaches it through `host.call(name, data)` and hears it through `host.on(event, listener)`
// (granted by `capabilities.host` in nsh.json).
//
// Every function here degrades gracefully: on Windows, Web, iOS or a host-less build the calls
// are no-ops / fall back to nsh's own primitives (Picker, Clipboard, UrlScheme), never throwing.

import { Clipboard, Picker, UrlScheme, host, platform } from "nsh";

export type AndroidPermissionState = "granted" | "denied" | "prompt" | "unavailable";
export type AndroidPermissionName = "notifications" | "microphone";
export type AndroidLifecycleState = "foreground" | "background";
export interface AndroidLifecycleEvent {
  state: AndroidLifecycleState;
  at?: number;
}
export type AndroidPlaybackStatus = "idle" | "loading" | "playing" | "paused" | "ended" | "error";
export type AndroidNetworkKind = "wifi" | "cellular" | "other" | "unknown";
export interface AndroidNetworkStatus {
  kind: AndroidNetworkKind;
  /** True when the active network may bill by traffic (NET_CAPABILITY_NOT_METERED is absent). */
  metered: boolean;
  /** NET_CAPABILITY_VALIDATED: the network is known to reach the internet. */
  validated: boolean;
  vpn: boolean;
  /** Host-side diagnostic (permission_missing, no_active_network, ...); omitted when empty. */
  reason?: string;
}
export type AndroidTransportAction = "play" | "pause" | "toggle" | "next" | "prev" | "stop" | "seek";
export type AndroidTabId = "home" | "radio" | "library" | "me";
export type AndroidScreenId = "main" | "player" | "themes" | "plugins" | "appearance" | "about";

export interface AndroidSessionPayload {
  title: string;
  artist?: string;
  album?: string;
  status: AndroidPlaybackStatus;
  isLive: boolean;
  durationMs?: number;
  positionMs?: number;
  canNext?: boolean;
  canPrev?: boolean;
  artwork?: string;
  queueIndex?: number;
  queueCount?: number;
}

export interface AndroidLyricLine {
  timeMs: number;
  text: string;
}

export interface AndroidLyricsPayload {
  enabled: boolean;
  synced?: boolean;
  trackTitle?: string;
  artist?: string;
  stationName?: string;
  positionMs?: number;
  lines?: AndroidLyricLine[];
}

export interface AndroidTransportEvent {
  action: AndroidTransportAction;
  positionMs?: number;
}

export interface AndroidAudioFocusEvent {
  state: "gain" | "loss" | "lossTransient" | "duck" | "becomingNoisy";
  autoResume?: boolean;
}

export interface AndroidDeepLinkRoute {
  url: string;
  tab?: AndroidTabId;
  screen?: AndroidScreenId;
  stationId?: string;
  query?: string;
}

export interface AndroidPickedFile {
  name: string;
  size?: number;
  mime?: string;
  text?: string;
  base64?: string;
  tooLarge?: boolean;
  /** `cacheFile: true` 时宿主复制到应用私有缓存的绝对路径（可直接作为 MediaInput.file） */
  path?: string;
  /** 读取/复制失败时的宿主错误码（如 `io_error`） */
  error?: string;
}

export interface AndroidPickOptions {
  mimeTypes?: string[];
  multiple?: boolean;
  maxBytes?: number;
  /**
   * true 时宿主把所选文件复制到 cacheDir/host-import/ 并通过 `path` 返回（单文件默认上限 256 MiB、
   * 最高 512 MiB），不走 base64 桥；false/缺省保持原行为（≤8 MiB 且 base64 ≤512 KiB）。
   */
  cacheFile?: boolean;
}

export interface AndroidSaveFile {
  name: string;
  mime?: string;
  text?: string;
  base64?: string;
  /** 应用 cache/files 目录内的源文件路径（≤512 MiB），复制到用户选择的位置 */
  path?: string;
}

export interface AndroidSaveResult {
  saved: boolean;
  cancelled?: boolean;
  uri?: string;
  name?: string;
  mime?: string;
  size?: number;
  errorCode?: string;
  error?: string;
}

export interface AndroidHostStatus {
  hostVersion?: string;
  packageName?: string;
  sdkInt?: number;
  androidRelease?: string;
  manufacturer?: string;
  brand?: string;
  model?: string;
  hyperOs?: boolean;
  focusProtocol?: "none" | "legacy" | "focus_v3";
  lyricsAvailable?: boolean;
  notificationPermission?: AndroidPermissionState;
  notificationsEnabled?: boolean;
  mediaServiceRunning?: boolean;
  mediaSessionActive?: boolean;
  deepLinkScheme?: string;
  fileProviderAuthority?: string;
  hasTrack?: boolean;
  playbackStatus?: AndroidPlaybackStatus;
  lifecycle?: AndroidLifecycleState;
  limitations?: string[];
  navigationMode?: "gesture" | "gesture_two_button" | "buttons" | "unknown";
  screenWidthDp?: number;
  screenHeightDp?: number;
  densityDpi?: number;
  locale?: string;
  insets?: { leftDp: number; topDp: number; rightDp: number; bottomDp: number };
  safeAreaNote?: string;
}

const EVENT_TRANSPORT = "myt.android.transport";
const EVENT_AUDIO_FOCUS = "myt.android.audiofocus";
const EVENT_DEEPLINK = "myt.android.deeplink";
const EVENT_LIFECYCLE = "myt.android.lifecycle";
const DEEP_LINK_SCHEME = "myt";

/** True when running on Android (with or without the native host library). */
export function isAndroid(): boolean {
  try {
    return platform.os === "android";
  } catch {
    return false;
  }
}

/** True when the nsh host channel exists on this Android build. */
export function hostAvailable(): boolean {
  if (!isAndroid()) return false;
  try {
    return host.available();
  } catch {
    return false;
  }
}

/**
 * Whether this Android build uses the native Kotlin host as the single owner of the system
 * media surface (MediaSession, notification, foreground service). `store.ts` checks this before
 * touching nsh's built-in MediaSession so the two do not publish duplicate notifications.
 */
export function nativeMediaHostActive(): boolean {
  return hostAvailable();
}

/** Low-level call into the native host; resolves `null` when unavailable or failed. */
export async function callAndroidHost<T>(name: string, data?: unknown, timeoutMs = 4000): Promise<T | null> {
  if (!hostAvailable()) return null;
  try {
    const result = await host.call(name, data ?? {}, { timeout: timeoutMs });
    return (result ?? null) as T | null;
  } catch {
    return null;
  }
}

let probePromise: Promise<AndroidHostStatus | null> | null = null;

/** Reads the native host status once and caches it. */
export function probeHost(): Promise<AndroidHostStatus | null> {
  if (!probePromise) probePromise = callAndroidHost<AndroidHostStatus>("myt.android.status", {}, 3000);
  return probePromise;
}

/** System info: notification permission, HyperOS focus protocol, insets, navigation mode, limits. */
export async function getSystemInfo(): Promise<AndroidHostStatus | null> {
  return callAndroidHost<AndroidHostStatus>("myt.android.system.info", {}, 3000);
}

// ---------- network ----------

const UNKNOWN_NETWORK: AndroidNetworkStatus = { kind: "unknown", metered: false, validated: false, vpn: false };

/**
 * Normalizes the native `myt.android.network.status` payload to the four network kinds. Ethernet
 * is folded into `wifi` (both are typically unmetered local links); anything missing, malformed or
 * unrecognized becomes `unknown`.
 */
export function normalizeNetworkStatus(raw: unknown): AndroidNetworkStatus {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return { ...UNKNOWN_NETWORK };
  const obj = raw as Record<string, unknown>;
  const value = typeof obj.kind === "string" ? obj.kind.trim().toLowerCase() : "";
  let kind: AndroidNetworkKind;
  switch (value) {
    case "wifi":
    case "ethernet":
      kind = "wifi";
      break;
    case "cellular":
    case "mobile":
      kind = "cellular";
      break;
    case "other":
      kind = "other";
      break;
    default:
      kind = "unknown";
  }
  const out: AndroidNetworkStatus = {
    kind,
    metered: obj.metered === true,
    validated: obj.validated === true,
    vpn: obj.vpn === true,
  };
  if (typeof obj.reason === "string" && obj.reason.trim().length > 0) out.reason = obj.reason.trim().slice(0, 64);
  return out;
}

/**
 * Current default network from the native host. Off Android, without the host, when the host
 * rejects the call (e.g. ACCESS_NETWORK_STATE missing) or on timeout, resolves `unknown`
 * without throwing.
 */
export async function networkStatus(): Promise<AndroidNetworkStatus> {
  if (!hostAvailable()) return { ...UNKNOWN_NETWORK };
  try {
    const res = await callAndroidHost<Record<string, unknown>>("myt.android.network.status", {}, 2500);
    return normalizeNetworkStatus(res);
  } catch {
    return { ...UNKNOWN_NETWORK };
  }
}

// ---------- playback session ----------

let lastSessionKey = "";
let sessionInFlight = false;
let pendingSession: AndroidSessionPayload | null = null;

function sessionKey(p: AndroidSessionPayload): string {
  const position = p.positionMs ?? 0;
  const bucket = p.status === "playing" || p.status === "loading" ? Math.floor(position / 10000) : Math.floor(position / 1000);
  return JSON.stringify([
    p.title,
    p.artist ?? "",
    p.album ?? "",
    p.status,
    p.isLive,
    p.durationMs ?? 0,
    bucket,
    p.canNext ?? false,
    p.canPrev ?? false,
    p.artwork ?? "",
    p.queueIndex ?? -1,
    p.queueCount ?? 0,
  ]);
}

/**
 * Reports what the app is playing to the native host (service, MediaSession, notification,
 * widget). Coalesces bursts and keeps only the latest payload in flight.
 */
export function syncSession(payload: AndroidSessionPayload): void {
  if (!hostAvailable()) return;
  const key = sessionKey(payload);
  if (key === lastSessionKey) return;
  lastSessionKey = key;
  pendingSession = payload;
  void flushSession();
}

async function flushSession(): Promise<void> {
  if (sessionInFlight) return;
  sessionInFlight = true;
  try {
    while (pendingSession) {
      const next = pendingSession;
      pendingSession = null;
      const res = await callAndroidHost<{ ok?: boolean }>("myt.android.session.update", next, 3000);
      if (!res || res.ok !== true) {
        // Let the next sync retry this state.
        lastSessionKey = "";
      }
    }
  } finally {
    sessionInFlight = false;
    if (pendingSession) void flushSession();
  }
}

/** Clears the native playback session (also cancels notification and lyric bridge). */
export function clearSession(): void {
  syncSession({ title: "", status: "idle", isLive: false });
}

// ---------- lyrics (lock screen / AOD / dynamic island) ----------

let lastLyricsKey = "";
let lyricsInFlight = false;
let pendingLyrics: AndroidLyricsPayload | null = null;

/** Index of the last lyric line whose timestamp is <= positionMs; -1 before the first line. */
export function activeLyricIndex(lines: AndroidLyricLine[] | undefined, positionMs: number): number {
  if (!lines || lines.length === 0) return -1;
  let lo = 0;
  let hi = lines.length - 1;
  let ans = -1;
  while (lo <= hi) {
    const mid = (lo + hi) >> 1;
    if (lines[mid].timeMs <= positionMs) {
      ans = mid;
      lo = mid + 1;
    } else {
      hi = mid - 1;
    }
  }
  return ans;
}

function lyricsKey(p: AndroidLyricsPayload): string {
  const lines = p.lines ?? [];
  if (!p.enabled || lines.length === 0) return JSON.stringify(["off", p.trackTitle ?? ""]);
  const active = activeLyricIndex(lines, p.positionMs ?? 0);
  const current = active >= 0 ? lines[active].text : "";
  const next = active + 1 < lines.length ? lines[active + 1].text : "";
  return JSON.stringify([p.trackTitle ?? "", p.artist ?? "", p.stationName ?? "", p.synced !== false, lines.length, active, current, next]);
}

/** Reports the current lyric line to the native host; deduplicated to lyric-line changes. */
export function syncLyrics(payload: AndroidLyricsPayload): void {
  if (!hostAvailable()) return;
  const key = lyricsKey(payload);
  if (key === lastLyricsKey) return;
  lastLyricsKey = key;
  pendingLyrics = payload;
  void flushLyrics();
}

async function flushLyrics(): Promise<void> {
  if (lyricsInFlight) return;
  lyricsInFlight = true;
  try {
    while (pendingLyrics) {
      const next = pendingLyrics;
      pendingLyrics = null;
      const res = await callAndroidHost<{ published?: boolean }>("myt.android.lyrics.update", next, 3000);
      if (!res) lastLyricsKey = "";
    }
  } finally {
    lyricsInFlight = false;
    if (pendingLyrics) void flushLyrics();
  }
}

export interface AndroidLyricsState {
  protocol: "none" | "legacy" | "focus_v3";
  hyperOs: boolean;
  available: boolean;
}

/** Whether the lock screen lyric bridge exists on this device and which protocol it uses. */
export async function lyricsState(): Promise<AndroidLyricsState | null> {
  return callAndroidHost<AndroidLyricsState>("myt.android.lyrics.state", {}, 2500);
}

// ---------- events from the host ----------

/** Normalizes transport strings coming from the native side. */
export function normalizeTransportAction(raw: unknown): AndroidTransportAction | null {
  if (typeof raw !== "string") return null;
  const value = raw.trim().toLowerCase();
  switch (value) {
    case "play":
    case "pause":
    case "toggle":
    case "next":
    case "prev":
    case "stop":
    case "seek":
      return value;
    case "play_pause":
    case "playpause":
    case "play-pause":
      return "toggle";
    case "skip_next":
    case "skipnext":
      return "next";
    case "skip_previous":
    case "skipprevious":
      return "prev";
    default:
      return null;
  }
}

/** Listens for transport commands from notification, lock screen, headset keys or audio focus. */
export function onTransport(listener: (event: AndroidTransportEvent) => void): () => void {
  if (!hostAvailable()) return () => {};
  try {
    return host.on<Record<string, unknown>>(EVENT_TRANSPORT, (data) => {
      const action = normalizeTransportAction(data?.action);
      if (!action) return;
      const positionMs = typeof data?.positionMs === "number" && Number.isFinite(data.positionMs) ? data.positionMs : undefined;
      listener({ action, positionMs });
    });
  } catch {
    return () => {};
  }
}

/** Listens for audio focus changes reported by the native service. */
export function onAudioFocus(listener: (event: AndroidAudioFocusEvent) => void): () => void {
  if (!hostAvailable()) return () => {};
  try {
    return host.on<Record<string, unknown>>(EVENT_AUDIO_FOCUS, (data) => {
      const state = typeof data?.state === "string" ? data.state : "";
      if (state !== "gain" && state !== "loss" && state !== "lossTransient" && state !== "duck" && state !== "becomingNoisy") return;
      listener({ state, autoResume: data?.autoResume === true });
    });
  } catch {
    return () => {};
  }
}

/** Listens for app foreground/background transitions reported by the native host. */
export function onLifecycle(listener: (event: AndroidLifecycleEvent) => void): () => void {
  if (!hostAvailable()) return () => {};
  try {
    return host.on<Record<string, unknown>>(EVENT_LIFECYCLE, (data) => {
      const state = data?.state === "foreground" || data?.state === "background" ? data.state : null;
      if (!state) return;
      const at = typeof data?.at === "number" && Number.isFinite(data.at) ? data.at : undefined;
      listener({ state, at });
    });
  } catch {
    return () => {};
  }
}

/** Current foreground/background state from the native host; `null` off Android. */
export async function appLifecycleState(): Promise<AndroidLifecycleState | null> {
  if (!hostAvailable()) return null;
  const res = await callAndroidHost<{ state?: string }>("myt.android.lifecycle.state", {}, 2000);
  return res?.state === "foreground" || res?.state === "background" ? res.state : null;
}

// ---------- deep links ----------

function decodeComponent(value: string): string {
  try {
    return decodeURIComponent(value.replace(/\+/g, " "));
  } catch {
    return value;
  }
}

/**
 * Parses `myt://` links delivered by the native host (or nsh's UrlScheme when configured):
 * - myt://player
 * - myt://radio, myt://radio?station=<id>
 * - myt://home, myt://library, myt://me
 * - myt://themes, myt://plugins, myt://appearance, myt://about
 */
export function parseDeepLink(raw: string): AndroidDeepLinkRoute | null {
  const url = raw.trim();
  if (url.length === 0 || url.length > 2048) return null;
  const lower = url.toLowerCase();
  const prefix = `${DEEP_LINK_SCHEME}://`;
  if (!lower.startsWith(prefix) && !lower.startsWith(`${DEEP_LINK_SCHEME}:`)) return null;
  const rest = (lower.startsWith(prefix) ? url.slice(prefix.length) : url.slice(DEEP_LINK_SCHEME.length + 1)).replace(/^\/+/, "");
  const queryIndex = rest.indexOf("?");
  const pathPart = queryIndex >= 0 ? rest.slice(0, queryIndex) : rest;
  const queryPart = queryIndex >= 0 ? rest.slice(queryIndex + 1) : "";
  const target = (pathPart.split("/")[0] ?? "").toLowerCase();
  const params: Record<string, string> = {};
  for (const pair of queryPart.split("&")) {
    if (!pair) continue;
    const eq = pair.indexOf("=");
    const key = decodeComponent(eq >= 0 ? pair.slice(0, eq) : pair).toLowerCase();
    const value = eq >= 0 ? decodeComponent(pair.slice(eq + 1)) : "";
    if (key) params[key] = value;
  }
  const route: AndroidDeepLinkRoute = { url };
  if (params.station) route.stationId = params.station.slice(0, 64);
  if (params.q) route.query = params.q.slice(0, 80);
  switch (target) {
    case "player":
    case "now-playing":
      route.screen = "player";
      break;
    case "radio":
      route.tab = "radio";
      break;
    case "library":
      route.tab = "library";
      break;
    case "me":
    case "settings":
      route.tab = "me";
      break;
    case "themes":
      route.tab = "me";
      route.screen = "themes";
      break;
    case "plugins":
      route.tab = "me";
      route.screen = "plugins";
      break;
    case "appearance":
      route.tab = "me";
      route.screen = "appearance";
      break;
    case "about":
      route.tab = "me";
      route.screen = "about";
      break;
    case "home":
    case "":
      route.tab = "home";
      break;
    default:
      route.tab = "home";
      break;
  }
  return route;
}

/**
 * Listens for `myt://` links: the native host forwards them as `myt.android.deeplink`; nsh's
 * own `UrlScheme` is also observed so links keep working if nsh.json declares the scheme.
 */
export function onDeepLink(listener: (route: AndroidDeepLinkRoute) => void): () => void {
  const unsubs: Array<() => void> = [];
  if (hostAvailable()) {
    try {
      unsubs.push(
        host.on<{ url?: string }>(EVENT_DEEPLINK, (data) => {
          const link = typeof data?.url === "string" ? parseDeepLink(data.url) : null;
          if (link) listener(link);
        }),
      );
    } catch {
      /* ignored */
    }
  }
  try {
    unsubs.push(
      UrlScheme.on("open", (open) => {
        const link = typeof open?.url === "string" ? parseDeepLink(open.url) : null;
        if (link) listener(link);
      }),
    );
  } catch {
    /* UrlScheme may be unavailable on some platforms */
  }
  return () => {
    for (const off of unsubs) {
      try {
        off();
      } catch {
        /* ignored */
      }
    }
  };
}

/** The last `myt://` link the native host received, if any. */
export async function currentDeepLink(): Promise<string | null> {
  const res = await callAndroidHost<{ url?: string }>("myt.android.deeplink.current", {}, 2500);
  return res && typeof res.url === "string" && res.url.length > 0 ? res.url : null;
}

// ---------- permissions ----------

function normalizePermission(raw: unknown): AndroidPermissionState {
  if (raw === "granted" || raw === "denied" || raw === "prompt") return raw;
  return "unavailable";
}

/** Current state of a runtime permission (`notifications` or `microphone`); `unavailable` off Android. */
export async function permissionStatus(name: AndroidPermissionName): Promise<AndroidPermissionState> {
  if (!hostAvailable()) return "unavailable";
  const res = await callAndroidHost<{ status?: string }>("myt.android.permissions.status", { name }, 2500);
  return normalizePermission(res?.status);
}

/** Shows the system runtime-permission prompt and resolves with the user's answer. */
export async function requestPermission(name: AndroidPermissionName): Promise<AndroidPermissionState> {
  if (!hostAvailable()) return "unavailable";
  const res = await callAndroidHost<{ status?: string }>("myt.android.permissions.request", { name }, 0);
  if (!res) return "denied";
  return normalizePermission(res.status);
}

/** Current POST_NOTIFICATIONS state; `unavailable` on non-Android builds. */
export async function notificationPermission(): Promise<AndroidPermissionState> {
  return permissionStatus("notifications");
}

/** Shows the system notification permission prompt and resolves with the user's answer. */
export async function requestNotificationPermission(): Promise<AndroidPermissionState> {
  if (!hostAvailable()) return "unavailable";
  const res = await callAndroidHost<{ status?: string }>("myt.android.permissions.request", { name: "notifications" }, 0);
  if (!res) return "denied";
  return normalizePermission(res.status);
}

// ---------- system dictionary ----------

export type AndroidDictionarySource = "SYSTEM" | "WEB" | "NONE";
export interface AndroidDictionaryResult {
  source: AndroidDictionarySource;
  opened: boolean;
}

/**
 * Opens the system dictionary / text-action handler for a word (legacy SystemDictionary
 * contract). Native resolves DEFINE first, then a dictionary PROCESS_TEXT handler, then falls
 * back to the Bing web dictionary. Returns `null` when no native host is available.
 */
export async function lookupSystemDictionary(word: string): Promise<AndroidDictionaryResult | null> {
  const w = word.trim();
  if (!w || !hostAvailable()) return null;
  const res = await callAndroidHost<{ source?: string; opened?: boolean }>("myt.android.dictionary.lookup", { word: w }, 4000);
  if (!res) return null;
  const source: AndroidDictionarySource = res.source === "SYSTEM" || res.source === "WEB" ? res.source : "NONE";
  return { source, opened: res.opened === true };
}

// ---------- files & sharing ----------

const MIME_EXTENSIONS: Record<string, string[]> = {
  "application/json": ["json"],
  "text/plain": ["txt", "md", "lrc"],
  "application/xml": ["xml"],
  "text/xml": ["xml"],
  "text/csv": ["csv"],
  "application/x-mpegurl": ["m3u", "m3u8"],
  "audio/x-mpegurl": ["m3u", "m3u8"],
  "application/zip": ["zip"],
  "text/javascript": ["js"],
  "application/javascript": ["js"],
};

async function pickFilesFallback(options: AndroidPickOptions): Promise<AndroidPickedFile[]> {
  try {
    const filters: Array<{ name: string; extensions: string[] }> = [];
    for (const mime of options.mimeTypes ?? []) {
      const extensions = MIME_EXTENSIONS[mime.toLowerCase()];
      if (extensions) filters.push({ name: mime, extensions });
    }
    const picked = await Picker.pickFiles({
      multiple: options.multiple ?? false,
      limit: options.multiple ? 8 : undefined,
      filters: filters.length > 0 ? filters : undefined,
      maxSize: typeof options.maxBytes === "number" ? options.maxBytes : undefined,
    });
    const out: AndroidPickedFile[] = [];
    for (const item of picked) {
      const entry: AndroidPickedFile = { name: item.name, size: item.size, mime: item.type };
      if (item.status === "tooLarge" || !item.file) {
        entry.tooLarge = true;
      } else {
        try {
          entry.text = await item.file.text();
        } catch {
          /* binary or unreadable: name/size only */
        }
      }
      out.push(entry);
    }
    return out;
  } catch {
    return [];
  }
}

/**
 * Opens the document picker. Uses the native host picker on Android (returns text/base64
 * contents) and falls back to nsh's Picker elsewhere or if the native call fails.
 */
export async function pickFiles(options: AndroidPickOptions = {}): Promise<AndroidPickedFile[]> {
  if (hostAvailable()) {
    const res = await callAndroidHost<{ files?: AndroidPickedFile[] }>("myt.android.files.pick", options, 0);
    if (res && Array.isArray(res.files)) return res.files;
  }
  return pickFilesFallback(options);
}

/** Native share sheet for text; falls back to the clipboard. */
export async function shareText(text: string, title?: string): Promise<"chooser" | "clipboard" | "unavailable"> {
  if (text.length === 0) return "unavailable";
  if (hostAvailable()) {
    const res = await callAndroidHost<{ shared?: boolean }>("myt.android.share.text", { text, title }, 4000);
    if (res?.shared) return "chooser";
  }
  try {
    const result = await Clipboard.writeText(text);
    return result === "failed" ? "unavailable" : "clipboard";
  } catch {
    return "unavailable";
  }
}

const BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

/** UTF-8 → base64 without relying on btoa/Node Buffer. */
export function base64Encode(text: string): string {
  const bytes: number[] = [];
  const encoded = encodeURIComponent(text);
  for (let i = 0; i < encoded.length; i++) {
    const ch = encoded[i];
    if (ch === "%") {
      bytes.push(parseInt(encoded.slice(i + 1, i + 3), 16));
      i += 2;
    } else {
      bytes.push(encoded.charCodeAt(i));
    }
  }
  let out = "";
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const b1 = i + 1 < bytes.length ? bytes[i + 1] : -1;
    const b2 = i + 2 < bytes.length ? bytes[i + 2] : -1;
    out += BASE64_ALPHABET[b0 >> 2];
    out += BASE64_ALPHABET[((b0 & 3) << 4) | (b1 >= 0 ? b1 >> 4 : 0)];
    out += b1 >= 0 ? BASE64_ALPHABET[((b1 & 15) << 2) | (b2 >= 0 ? b2 >> 6 : 0)] : "=";
    out += b2 >= 0 ? BASE64_ALPHABET[b2 & 63] : "=";
  }
  return out;
}

/** Shares a text or binary file through the native chooser; returns false when unavailable. */
export async function shareFile(file: { name: string; text?: string; base64?: string }): Promise<boolean> {
  if (!hostAvailable() || !file.name) return false;
  const base64 = file.base64 ?? (typeof file.text === "string" ? base64Encode(file.text) : "");
  if (!base64) return false;
  const res = await callAndroidHost<{ shared?: boolean }>("myt.android.share.file", { name: file.name, base64 }, 5000);
  return res?.shared === true;
}

/**
 * Exports a text/binary file or an app-private source file through the system document creator
 * (ACTION_CREATE_DOCUMENT) so the user picks where to save it. Resolves a structured result on
 * Android; returns `{ saved:false, errorCode:"unavailable" }` when the host is absent.
 */
export async function saveFile(file: AndroidSaveFile): Promise<AndroidSaveResult> {
  if (!hostAvailable()) {
    return { saved: false, errorCode: "unavailable", error: "Android 宿主不可用" };
  }
  if (!file || typeof file.name !== "string" || file.name.trim().length === 0) {
    return { saved: false, errorCode: "invalid_input", error: "缺少文件名" };
  }
  const hasText = typeof file.text === "string" && file.text.length > 0;
  const hasBase64 = typeof file.base64 === "string" && file.base64.length > 0;
  const hasPath = typeof file.path === "string" && file.path.length > 0;
  if (!hasText && !hasBase64 && !hasPath) {
    return { saved: false, errorCode: "no_content", error: "没有可保存的内容" };
  }
  const res = await callAndroidHost<AndroidSaveResult>(
    "myt.android.files.save",
    {
      name: file.name.trim(),
      mime: file.mime ?? "",
      text: hasText ? file.text : "",
      base64: hasBase64 ? file.base64 : "",
      path: hasPath ? file.path : "",
    },
    0,
  );
  if (!res) return { saved: false, errorCode: "unavailable", error: "Android 宿主不可用" };
  return res;
}

// ---------- floating subtitle overlay ----------

export type AndroidOverlayPermissionState = "granted" | "denied" | "unavailable";

export interface AndroidOverlayStatus {
  permission: AndroidOverlayPermissionState;
  canDrawOverlays: boolean;
  /** Persisted switch on the host (`overlay_enabled_v1`). */
  enabled: boolean;
  /** True while the native FloatingSubtitleService (foreground + overlay window) is attached. */
  serviceRunning: boolean;
  /** Host turned the switch off because overlay permission was revoked. */
  sanitized?: boolean;
  errorCode?: string;
}

export interface AndroidFloatingSubtitlePayload {
  /** Track title the frame belongs to; the host only draws it for the matching session title. */
  title: string;
  header: string;
  primary: string;
  secondary: string;
  footer: string;
}

export const FLOATING_SUBTITLE_DEFAULT_PRIMARY = "悬浮字幕已开启";
const OVERLAY_TITLE_MAX = 160;
const OVERLAY_HEADER_MAX = 120;
const OVERLAY_PRIMARY_MAX = 240;
const OVERLAY_SECONDARY_MAX = 200;
const OVERLAY_FOOTER_MAX = 48;

function cleanOverlayText(raw: unknown, max: number): string {
  if (typeof raw !== "string") return "";
  const collapsed = raw.replace(/\s+/g, " ").trim();
  return collapsed.length > max ? collapsed.slice(0, max) : collapsed;
}

/** Trims/caps a floating subtitle frame; a blank primary falls back to the host idle placeholder. */
export function normalizeFloatingSubtitlePayload(
  raw: Partial<AndroidFloatingSubtitlePayload> | null | undefined,
): AndroidFloatingSubtitlePayload {
  const primary = cleanOverlayText(raw?.primary, OVERLAY_PRIMARY_MAX);
  return {
    title: cleanOverlayText(raw?.title, OVERLAY_TITLE_MAX),
    header: cleanOverlayText(raw?.header, OVERLAY_HEADER_MAX),
    primary: primary.length > 0 ? primary : FLOATING_SUBTITLE_DEFAULT_PRIMARY,
    secondary: cleanOverlayText(raw?.secondary, OVERLAY_SECONDARY_MAX),
    footer: cleanOverlayText(raw?.footer, OVERLAY_FOOTER_MAX),
  };
}

/**
 * Normalizes a `myt.android.overlay.status` / `setEnabled` reply. Returns `null` for malformed
 * payloads so the UI never invents a permission or switch state.
 */
export function normalizeOverlayStatus(raw: unknown): AndroidOverlayStatus | null {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
  const obj = raw as Record<string, unknown>;
  const hasOverlay = obj.overlay === "granted" || obj.overlay === "denied";
  const hasBool = typeof obj.canDrawOverlays === "boolean";
  if (!hasOverlay && !hasBool && obj.ok !== true) return null;
  const granted = obj.overlay === "granted" || obj.canDrawOverlays === true;
  const status: AndroidOverlayStatus = {
    permission: granted ? "granted" : "denied",
    canDrawOverlays: granted,
    enabled: obj.enabled === true,
    serviceRunning: obj.serviceRunning === true,
  };
  if (obj.sanitized === true) status.sanitized = true;
  if (typeof obj.errorCode === "string" && obj.errorCode.trim().length > 0) {
    status.errorCode = obj.errorCode.trim().slice(0, 64);
  }
  return status;
}

/** Native overlay switch + permission state; `null` off Android, without the host, or on failure. */
export async function overlayStatus(): Promise<AndroidOverlayStatus | null> {
  if (!hostAvailable()) return null;
  const res = await callAndroidHost<Record<string, unknown>>("myt.android.overlay.status", {}, 2500);
  return normalizeOverlayStatus(res);
}

/** Opens the system "display over other apps" screen; false when the host could not launch it. */
export async function openOverlaySettings(): Promise<boolean> {
  if (!hostAvailable()) return false;
  const res = await callAndroidHost<{ opened?: boolean }>("myt.android.overlay.settings", {}, 2500);
  return res?.opened === true;
}

/**
 * Flips the persisted overlay switch. Enabling without overlay permission is refused by the
 * host (`errorCode: "overlay_permission_missing"`, `enabled: false`); never throws.
 */
export async function setFloatingSubtitleEnabled(enabled: boolean): Promise<AndroidOverlayStatus | null> {
  if (!hostAvailable()) return null;
  const res = await callAndroidHost<Record<string, unknown>>(
    "myt.android.overlay.setEnabled",
    { enabled: enabled === true },
    3000,
  );
  return normalizeOverlayStatus(res);
}

let lastOverlayKey = "";
let overlayInFlight = false;
let pendingOverlay: AndroidFloatingSubtitlePayload | null = null;

function overlayKey(p: AndroidFloatingSubtitlePayload): string {
  return JSON.stringify([p.title, p.header, p.primary, p.secondary, p.footer]);
}

/** Pushes the current/next subtitle frame to the native overlay; deduplicated to frame changes. */
export function syncFloatingSubtitle(payload: AndroidFloatingSubtitlePayload): void {
  if (!hostAvailable()) return;
  const clean = normalizeFloatingSubtitlePayload(payload);
  const key = overlayKey(clean);
  if (key === lastOverlayKey) return;
  lastOverlayKey = key;
  pendingOverlay = clean;
  void flushFloatingSubtitle();
}

async function flushFloatingSubtitle(): Promise<void> {
  if (overlayInFlight) return;
  overlayInFlight = true;
  try {
    while (pendingOverlay) {
      const next = pendingOverlay;
      pendingOverlay = null;
      const res = await callAndroidHost<{ ok?: boolean }>("myt.android.overlay.update", next, 2500);
      if (!res || res.ok !== true) lastOverlayKey = "";
    }
  } finally {
    overlayInFlight = false;
    if (pendingOverlay) void flushFloatingSubtitle();
  }
}

// ---------- widget ----------

/** Asks the host to redraw the home screen widget from the stored session. */
export async function refreshWidget(): Promise<void> {
  await callAndroidHost<{ ok?: boolean }>("myt.android.widget.refresh", {}, 2000);
}

/** Resets adapter dedupe state (tests only). */
export function resetAdapterStateForTest(): void {
  lastSessionKey = "";
  lastLyricsKey = "";
  pendingSession = null;
  pendingLyrics = null;
  probePromise = null;
  lastOverlayKey = "";
  overlayInFlight = false;
  pendingOverlay = null;
}
