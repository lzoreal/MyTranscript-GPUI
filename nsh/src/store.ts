// Application state for MyTranscript on nsh: navigation, playback, themes, plugins, persisted settings.

import {
  AudioPlayer,
  Clipboard,
  MediaSession,
  Storage,
  appInfo,
  colorScheme,
  registerFont,
  setColorScheme,
  setFontScale,
  setTheme,
  signal,
  computed,
} from "nsh";
import { FileDialog } from "nsh/desktop";
import { writeFile } from "fs/promises";
import demoAudioUrl from "../assets/night-flight.mp3";
import { RADIO_STATIONS, type RadioStation } from "./data/radio";
import {
  BUILTIN_PLUGINS,
  DEMO_LYRICS,
  DEMO_TRANSCRIPT,
  type InstalledPlugin,
  type LyricLine,
  type PluginManifest,
  type TranscriptLine,
} from "./data/content";
import { BUILTIN_THEMES, DEFAULT_THEME_ID } from "./theme/builtin";
import {
  DEFAULT_A11Y,
  resolveTheme,
  themeHasLyricStyle,
  themeHasPlayerStyle,
  toNshTheme,
  validateThemeSpec,
} from "./theme/runtime";
import {
  base64Decode,
  restoreStoredAsset,
  storedAssetUrl,
  type ThemeAssetMap,
} from "./theme/assets";
import { buildThemePackage, parseThemeFile, parseThemeText, serializeThemeJson } from "./theme/package";
import {
  clearGalleryActionError,
  clearRemoteLyric,
  clearRemotePlayer,
  downloadGalleryTheme,
  failGalleryTheme,
  galleryState,
  useRemoteLyric,
  useRemotePlayer,
  type GalleryItem,
} from "./repos/gallery";
import type {
  A11ySettings,
  PlayerStyle,
  ResolvedTheme,
  ThemeMode,
  ThemeSpec,
} from "./theme/types";
import { validatePluginManifest } from "./plugins";

// ---------- Navigation ----------

export type TabId = "home" | "radio" | "library" | "me";
export type ScreenId = "main" | "player" | "themes" | "plugins" | "appearance" | "about";
export type Appearance = "system" | "light" | "dark";

export const tab = signal<TabId>("home");
export const screen = signal<ScreenId>("main");

export function navigateTab(next: TabId): void {
  tab.set(next);
  screen.set("main");
}

export function openScreen(next: ScreenId): void {
  screen.set(next);
}

export function goBack(): void {
  if (screen() !== "main") {
    queueOpen.set(false);
    screen.set("main");
    return;
  }
  if (tab() !== "home") tab.set("home");
}

// ---------- Toast ----------

export const toast = signal<string | null>(null);
let toastTimer: number | undefined;

export function showToast(message: string): void {
  toast.set(message);
  if (toastTimer !== undefined) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    toast.set(null);
    toastTimer = undefined;
  }, 2600);
}

// ---------- Theme / appearance state ----------

export const customThemes = signal<ThemeSpec[]>([]);
export const themeSpecs = signal<ThemeSpec[]>([...BUILTIN_THEMES]);
export const activeThemeId = signal<string>(DEFAULT_THEME_ID);
export const playerStyleSlot = signal<string | null>(null);
export const lyricStyleSlot = signal<string | null>(null);
export const appearance = signal<Appearance>("system");
export const a11y = signal<A11ySettings>({ ...DEFAULT_A11Y });
/** Persisted per-theme asset bytes (base64), keyed themeId -> assetId -> stored asset. */
export const themeAssets = signal<Record<string, ThemeAssetMap>>({});
/** Registered font asset families, keyed `${themeId}:${assetId}`. */
export const registeredFonts = signal<Record<string, string>>({});

export function allThemes(): ThemeSpec[] {
  return themeSpecs();
}

export function findTheme(id: string | null): ThemeSpec | null {
  if (!id) return null;
  return themeSpecs().find((t) => t.id === id) ?? null;
}

export const activeTheme = computed<ThemeSpec>(() => {
  const id = activeThemeId();
  return themeSpecs().find((t) => t.id === id) ?? themeSpecs()[0] ?? BUILTIN_THEMES[0];
});

export const effectiveMode = computed<ThemeMode>(() => {
  const choice = appearance();
  if (choice === "light" || choice === "dark") return choice;
  return colorScheme() === "dark" ? "dark" : "light";
});

function remotePlayerSlotSpec(): ThemeSpec | null {
  const preset = galleryState().playerPreset;
  if (!preset) return null;
  return {
    schema: 2,
    id: "remote-player",
    name: preset.name,
    player_style: preset.style as PlayerStyle,
  };
}

export const resolvedTheme = computed<ResolvedTheme>(() => {
  const base = activeTheme();
  const remotePlayer = galleryState().playerPreset;
  const remoteLyric = galleryState().lyricPreset;
  const pSlot = playerStyleSlot() ? findTheme(playerStyleSlot()) : null;
  const lSlot = lyricStyleSlot() ? findTheme(lyricStyleSlot()) : null;
  const remoteP = !pSlot && remotePlayer ? remotePlayerSlotSpec() : null;
  const remoteL = !lSlot && remoteLyric && remoteLyric.style
    ? ({ schema: 2, id: "remote-lyric", name: remoteLyric.name, lyric_style: remoteLyric.style } as ThemeSpec)
    : null;
  const assets = themeAssets();
  const fonts = registeredFonts();
  return resolveTheme(base, {
    mode: effectiveMode(),
    a11y: a11y(),
    playerSlot: pSlot && themeHasPlayerStyle(pSlot) ? pSlot : remoteP,
    lyricSlot: lSlot && themeHasLyricStyle(lSlot) ? lSlot : remoteL,
    assetUrl: (themeId, assetId) => storedAssetUrl(assets[themeId]?.[assetId]),
    fontFamily: (themeId, assetId) => fonts[`${themeId}:${assetId}`] ?? null,
  });
});

/** Pushes the resolved theme into nsh's native token system and font scale. */
export function syncRuntimeTheme(theme: ResolvedTheme, settings: A11ySettings, choice: Appearance): void {
  try {
    setTheme(toNshTheme(theme.spec, settings));
  } catch (err) {
    console.warn("setTheme failed", err);
  }
  try {
    setColorScheme(choice);
  } catch (err) {
    console.warn("setColorScheme failed", err);
  }
  try {
    setFontScale(Math.max(0.8, Math.min(1.6, settings.fontScale)));
  } catch (err) {
    console.warn("setFontScale failed", err);
  }
}

export function setActiveTheme(id: string): void {
  if (!themeSpecs().some((t) => t.id === id)) return;
  activeThemeId.set(id);
  persistState();
}

async function registerThemeFonts(spec: ThemeSpec, assets: ThemeAssetMap): Promise<void> {
  const fontDecls = (spec.assets ?? []).filter((a) => a.kind === "font");
  if (fontDecls.length === 0) return;
  const nextFonts: Record<string, string> = { ...registeredFonts() };
  let changed = false;
  for (const decl of fontDecls) {
    const stored = assets[decl.id];
    if (!stored) continue;
    try {
      const bytes = base64Decode(stored.data);
      const res = await registerFont(bytes);
      if (res && res.family) {
        nextFonts[`${spec.id}:${decl.id}`] = res.family;
        changed = true;
      }
    } catch {
      /* unreadable font: runtime falls back to typography stack */
    }
  }
  if (changed) registeredFonts.set(nextFonts);
}

function dropThemeFonts(id: string): void {
  const cur = registeredFonts();
  const next: Record<string, string> = {};
  let changed = false;
  for (const [key, family] of Object.entries(cur)) {
    if (key.startsWith(`${id}:`)) {
      changed = true;
      continue;
    }
    next[key] = family;
  }
  if (changed) registeredFonts.set(next);
}

export interface ThemeImportOutcome {
  ok: boolean;
  message: string;
  warnings?: string[];
}

/** Installs a validated theme spec + its verified assets into the local library. */
async function installThemeSpec(
  spec: ThemeSpec,
  assets: ThemeAssetMap,
  opts: { activate?: boolean } = {},
): Promise<ThemeImportOutcome> {
  const existing = findTheme(spec.id);
  const isBuiltin = BUILTIN_THEMES.some((b) => b.id === spec.id);
  if (existing) {
    if (isBuiltin || existing.readonly) {
      return { ok: false, message: "只读主题不可覆盖" };
    }
    const next = themeSpecs().map((t) => (t.id === spec.id ? spec : t));
    themeSpecs.set(next);
    customThemes.set(next.filter((t) => !BUILTIN_THEMES.some((b) => b.id === t.id)));
  } else {
    themeSpecs.update((list) => [...list, spec]);
    customThemes.update((list) => [...list, spec]);
  }
  const nextAssets = { ...themeAssets() };
  if (Object.keys(assets).length > 0) nextAssets[spec.id] = assets;
  else delete nextAssets[spec.id];
  themeAssets.set(nextAssets);
  await registerThemeFonts(spec, assets);
  // A replaced theme may have dropped its v2 style objects: clear stale slots.
  if (playerStyleSlot() === spec.id && !themeHasPlayerStyle(spec)) playerStyleSlot.set(null);
  if (lyricStyleSlot() === spec.id && !themeHasLyricStyle(spec)) lyricStyleSlot.set(null);
  if (opts.activate) activeThemeId.set(spec.id);
  persistState();
  return { ok: true, message: `已导入「${spec.name}」` };
}

/** Imports a theme from raw file bytes (theme.json or theme package ZIP). */
export async function importThemeBytes(
  bytes: Uint8Array,
  opts: { activate?: boolean } = {},
): Promise<ThemeImportOutcome> {
  const parsed = parseThemeFile(bytes);
  if (!parsed.ok) return { ok: false, message: parsed.error, warnings: parsed.warnings };
  const out = await installThemeSpec(parsed.spec, parsed.assets, opts);
  return out.ok ? { ...out, warnings: parsed.warnings } : out;
}

/** Imports a theme pasted/typed as JSON text. */
export async function importThemeText(text: string): Promise<ThemeImportOutcome> {
  const parsed = parseThemeText(text);
  if (!parsed.ok) return { ok: false, message: parsed.error, warnings: parsed.warnings };
  const out = await installThemeSpec(parsed.spec, parsed.assets);
  return out.ok ? { ...out, warnings: parsed.warnings } : out;
}

/** Back-compat alias for callers that hand in JSON text. */
export function importThemeJson(text: string): Promise<ThemeImportOutcome> {
  return importThemeText(text);
}

export async function exportThemeJson(id: string): Promise<boolean> {
  const spec = findTheme(id);
  if (!spec) return false;
  try {
    await Clipboard.writeText(serializeThemeJson(spec));
    showToast(`已复制「${spec.name}」JSON`);
    return true;
  } catch {
    showToast("复制失败");
    return false;
  }
}

/** Exports a theme package ZIP (theme.json + assets) through the desktop save dialog. */
export async function exportThemePackage(id: string): Promise<boolean> {
  const spec = findTheme(id);
  if (!spec) {
    showToast("主题不存在");
    return false;
  }
  const built = buildThemePackage(spec, themeAssets()[id] ?? {});
  if (!built.ok) {
    showToast(built.error);
    return false;
  }
  try {
    const path = await FileDialog.saveFile({
      fileName: `${spec.id}.myt-theme.zip`,
      filters: [{ name: "主题包", extensions: ["zip"] }],
      title: "导出主题包",
      buttonLabel: "导出",
    });
    if (!path) return false;
    await writeFile(path, built.bytes);
    showToast(`已导出「${spec.name}」主题包`);
    return true;
  } catch {
    showToast("无法保存主题包");
    return false;
  }
}

export function removeCustomTheme(id: string): { ok: boolean; message: string } {
  const spec = findTheme(id);
  if (!spec) return { ok: false, message: "主题不存在" };
  if (BUILTIN_THEMES.some((b) => b.id === id)) return { ok: false, message: "内置主题不可移除" };
  if (spec.readonly) return { ok: false, message: "只读主题不可移除" };
  themeSpecs.update((list) => list.filter((t) => t.id !== id));
  customThemes.update((list) => list.filter((t) => t.id !== id));
  if (themeAssets()[id]) {
    const next = { ...themeAssets() };
    delete next[id];
    themeAssets.set(next);
  }
  dropThemeFonts(id);
  if (activeThemeId() === id) activeThemeId.set(DEFAULT_THEME_ID);
  if (playerStyleSlot() === id) playerStyleSlot.set(null);
  if (lyricStyleSlot() === id) lyricStyleSlot.set(null);
  persistState();
  return { ok: true, message: `已移除「${spec.name}」` };
}

export function setPlayerStyleSlot(id: string | null): void {
  if (id !== null) {
    const spec = findTheme(id);
    if (!spec || !themeHasPlayerStyle(spec)) return;
  }
  clearRemotePlayer();
  playerStyleSlot.set(id);
  persistState();
}

export function setLyricStyleSlot(id: string | null): void {
  if (id !== null) {
    const spec = findTheme(id);
    if (!spec || !themeHasLyricStyle(spec)) return;
  }
  clearRemoteLyric();
  lyricStyleSlot.set(id);
  persistState();
}

/** Selects a remote player style card (downloads + verifies + installs), clearing the theme slot. */
export async function selectRemotePlayer(item: GalleryItem): Promise<void> {
  if (playerStyleSlot() !== null) {
    playerStyleSlot.set(null);
    persistState();
  }
  await useRemotePlayer(item);
  if (galleryState().playerPreset) {
    playerStyleSlot.set(null);
    persistState();
  }
}

export async function selectRemoteLyric(item: GalleryItem): Promise<void> {
  if (lyricStyleSlot() !== null) {
    lyricStyleSlot.set(null);
    persistState();
  }
  await useRemoteLyric(item);
  if (galleryState().lyricPreset) {
    lyricStyleSlot.set(null);
    persistState();
  }
}

/** Downloads and imports/activates a theme card from the gallery. */
export async function activateGalleryTheme(item: GalleryItem): Promise<ThemeImportOutcome> {
  const existing = findTheme(item.id);
  if (existing) {
    if (existing.readonly || BUILTIN_THEMES.some((b) => b.id === item.id)) {
      return { ok: false, message: "只读主题不可覆盖" };
    }
    setActiveTheme(item.id);
    clearGalleryActionError("theme");
    showToast(`已启用「${existing.name}」`);
    return { ok: true, message: `已启用「${existing.name}」` };
  }
  const dl = await downloadGalleryTheme(item);
  if (!dl.ok) return { ok: false, message: dl.error };
  const res = await importThemeBytes(dl.bytes, { activate: true });
  if (!res.ok) {
    failGalleryTheme(res.message);
    return res;
  }
  clearGalleryActionError("theme");
  showToast(res.message);
  return res;
}

export function setAppearance(choice: Appearance): void {
  appearance.set(choice);
  persistState();
}

export function updateA11y(patch: Partial<A11ySettings>): void {
  a11y.update((cur) => {
    const next = { ...cur, ...patch };
    next.fontScale = Math.max(0.8, Math.min(1.6, Math.round(next.fontScale * 100) / 100));
    return next;
  });
  persistState();
}

export function resetAppearance(): void {
  appearance.set("system");
  a11y.set({ ...DEFAULT_A11Y });
  playerStyleSlot.set(null);
  lyricStyleSlot.set(null);
  clearRemotePlayer();
  clearRemoteLyric();
  persistState();
  showToast("已重置外观");
}

// ---------- Plugins ----------

export const plugins = signal<InstalledPlugin[]>(
  BUILTIN_PLUGINS.map((p) => ({ ...p, manifest: { ...p.manifest } })),
);

export function setPluginEnabled(id: string, enabled: boolean): boolean {
  const plugin = plugins().find((p) => p.manifest.id === id);
  if (!plugin) return false;
  if (plugin.manifest.runtime === "quickjs") {
    showToast("需 QuickJS 运行时");
    return false;
  }
  plugins.update((list) => list.map((p) => (p.manifest.id === id ? { ...p, enabled } : p)));
  persistState();
  return true;
}

export function installPluginJson(text: string): { ok: boolean; message: string } {
  let raw: unknown;
  try {
    raw = JSON.parse(text);
  } catch {
    return { ok: false, message: "插件清单 JSON 解析失败" };
  }
  const result = validatePluginManifest(raw);
  if (!result.ok || !result.manifest) {
    return { ok: false, message: result.errors[0] ?? "插件清单校验失败" };
  }
  const manifest = result.manifest;
  if (plugins().some((p) => p.builtin && p.manifest.id === manifest.id)) {
    return { ok: false, message: "不能覆盖内置插件" };
  }
  const existing = plugins().find((p) => p.manifest.id === manifest.id);
  if (existing) {
    plugins.update((list) => list.map((p) => (p.manifest.id === manifest.id ? { ...p, manifest, enabled: true } : p)));
  } else {
    plugins.set([...plugins(), { manifest, enabled: true, builtin: false }]);
  }
  persistState();
  return { ok: true, message: `已安装「${manifest.name}」` };
}

export function removePlugin(id: string): { ok: boolean; message: string } {
  const plugin = plugins().find((p) => p.manifest.id === id);
  if (!plugin) return { ok: false, message: "插件不存在" };
  if (plugin.builtin) return { ok: false, message: "内置插件不可移除" };
  plugins.update((list) => list.filter((p) => p.manifest.id !== id));
  persistState();
  return { ok: true, message: `已移除「${plugin.manifest.name}」` };
}

// ---------- Radio filter state ----------

export const radioCategory = signal<string>("all");
export const radioQuery = signal<string>("");
export const homeQuery = signal<string>("");
export const libraryTab = signal<"followed" | "recent">("followed");

export function stationById(id: string): RadioStation | undefined {
  return RADIO_STATIONS.find((s) => s.id === id);
}

export function matchesStation(station: RadioStation, query: string, category: string): boolean {
  if (category !== "all" && !station.categories.includes(category)) return false;
  const q = query.trim().toLowerCase();
  if (!q) return true;
  return (
    station.name.toLowerCase().includes(q) ||
    station.tags.toLowerCase().includes(q) ||
    station.country.toLowerCase().includes(q) ||
    station.city.toLowerCase().includes(q) ||
    station.countryCode.toLowerCase().includes(q) ||
    station.codec.toLowerCase().includes(q)
  );
}

export function filteredStations(): RadioStation[] {
  const q = radioQuery();
  const cat = radioCategory();
  return RADIO_STATIONS.filter((s) => matchesStation(s, q, cat));
}

export function jumpToCategory(category: string): void {
  radioCategory.set(category);
  radioQuery.set("");
  navigateTab("radio");
}

// ---------- Library state ----------

export const followed = signal<string[]>(
  [RADIO_STATIONS[0], RADIO_STATIONS[28], RADIO_STATIONS[56]]
    .filter(Boolean)
    .map((s) => s.id),
);
export const favorites = signal<string[]>([]);
export const history = signal<string[]>([]);

export function toggleFollow(id: string): void {
  followed.update((list) => (list.includes(id) ? list.filter((x) => x !== id) : [id, ...list]));
  persistState();
}

export function toggleFavorite(id: string): void {
  favorites.update((list) => (list.includes(id) ? list.filter((x) => x !== id) : [id, ...list]));
  persistState();
}

// ---------- Playback ----------

export interface Track {
  id: string;
  stationId?: string;
  title: string;
  subtitle: string;
  source: string;
  artwork?: string;
  isLive: boolean;
  codec?: string;
  bitrate?: number;
  lyrics?: LyricLine[];
  transcript?: TranscriptLine[];
  tone?: string;
}

export type PlaybackStatus = "idle" | "loading" | "playing" | "paused" | "ended" | "error";

export interface PlaybackState {
  status: PlaybackStatus;
  current: number;
  duration: number;
  buffering: boolean;
  error: string | null;
}

export const track = signal<Track | null>(null);
export const playback = signal<PlaybackState>({ status: "idle", current: 0, duration: 0, buffering: false, error: null });
export const queue = signal<Track[]>([]);
export const queueIndex = signal<number>(-1);
export const shuffle = signal<boolean>(false);
export const repeat = signal<"off" | "all" | "one">("off");
export const queueOpen = signal<boolean>(false);
export const playerTab = signal<"lyrics" | "transcript">("lyrics");

let activePlayer: AudioPlayer | null = null;
let playerUnsubs: Array<() => void> = [];
let mediaBound = false;

function stationTone(seed: string): string {
  // Stable hue from station id for cover placeholders.
  let h = 0;
  for (let i = 0; i < seed.length; i++) h = (h * 31 + seed.charCodeAt(i)) % 360;
  return `hsl(${h}, 42%, 42%)`;
}

export function stationToTrack(station: RadioStation): Track {
  return {
    id: `station:${station.id}`,
    stationId: station.id,
    title: station.name,
    subtitle: [station.country || station.countryCode, station.tags].filter(Boolean).join(" · "),
    source: station.url,
    artwork: station.favicon || undefined,
    isLive: true,
    codec: station.codec,
    bitrate: station.bitrate,
    tone: stationTone(station.id),
  };
}

export function demoTrack(): Track {
  return {
    id: "demo:night-flight",
    title: "夜航",
    subtitle: "MyTranscript Studio · 内置试听",
    source: demoAudioUrl,
    isLive: false,
    lyrics: DEMO_LYRICS,
    transcript: DEMO_TRANSCRIPT,
    tone: "hsl(212, 44%, 36%)",
  };
}

function disposePlayer(): void {
  for (const unsub of playerUnsubs) {
    try {
      unsub();
    } catch {
      /* ignore */
    }
  }
  playerUnsubs = [];
  if (activePlayer) {
    try {
      activePlayer.dispose();
    } catch {
      /* ignore */
    }
    activePlayer = null;
  }
}

function syncMediaState(status: PlaybackStatus): void {
  try {
    const state = status === "playing" || status === "loading" ? "playing" : status === "paused" ? "paused" : "none";
    MediaSession.playbackState = state;
  } catch {
    /* capability or platform without media session */
  }
}

function bindMediaSession(): void {
  if (mediaBound) return;
  mediaBound = true;
  try {
    MediaSession.setActionHandler("play", () => {
      resumePlayback();
    });
    MediaSession.setActionHandler("pause", () => {
      pausePlayback();
    });
    MediaSession.setActionHandler("stop", () => {
      stopPlayback();
    });
  } catch {
    /* ignore */
  }
}

function setPlaybackState(next: PlaybackState, media = true): void {
  playback.set(next);
  if (media) syncMediaState(next.status);
}

function failPlayback(message: string): void {
  setPlaybackState({ ...playback(), status: "error", buffering: false, error: message });
}

function startQueueAt(index: number): void {
  const list = queue();
  if (index < 0 || index >= list.length) return;
  queueIndex.set(index);
  startTrack(list[index], { keepQueue: true });
}

export interface StartOptions {
  queue?: Track[];
  index?: number;
  openPlayer?: boolean;
  /** Keep the existing queue (retry / resume in place). */
  keepQueue?: boolean;
}

export function startTrack(nextTrack: Track, opts: StartOptions = {}): void {
  bindMediaSession();
  if (opts.queue) {
    queue.set(opts.queue);
    queueIndex.set(opts.index ?? opts.queue.findIndex((t) => t.id === nextTrack.id));
  } else if (!opts.keepQueue) {
    const list = queue();
    const idx = list.findIndex((t) => t.id === nextTrack.id);
    if (idx < 0) {
      queue.set([nextTrack]);
      queueIndex.set(0);
    } else {
      queueIndex.set(idx);
    }
  }
  track.set(nextTrack);
  queueOpen.set(false);
  if (!nextTrack.lyrics && playerTab() === "transcript") playerTab.set("lyrics");
  if (nextTrack.stationId) {
    history.update((h) => [nextTrack.stationId as string, ...h.filter((x) => x !== nextTrack.stationId)].slice(0, 24));
    persistState();
  }
  if (opts.openPlayer) screen.set("player");

  disposePlayer();
  setPlaybackState({
    status: "loading",
    current: 0,
    duration: nextTrack.isLive ? Infinity : 0,
    buffering: false,
    error: null,
  });
  try {
    MediaSession.metadata = {
      title: nextTrack.title,
      artist: nextTrack.subtitle,
      album: nextTrack.isLive ? "直播电台" : "MyTranscript",
    };
  } catch {
    /* ignore */
  }

  let player: AudioPlayer;
  try {
    player = new AudioPlayer(nextTrack.source, { volume: 0.9, loop: false });
  } catch (err) {
    failPlayback(err instanceof Error ? err.message : "播放器不可用");
    return;
  }
  activePlayer = player;

  const isCurrent = () => activePlayer === player;
  playerUnsubs = [
    player.on("load", (ev) => {
      if (!isCurrent()) return;
      playback.update((p) => ({ ...p, duration: ev.duration }));
    }),
    player.on("progress", (ev) => {
      if (!isCurrent()) return;
      playback.update((p) => ({
        ...p,
        current: ev.currentTime,
        duration: Number.isFinite(ev.duration) || ev.duration === Infinity ? ev.duration : p.duration,
      }));
    }),
    player.on("buffer", (ev) => {
      if (!isCurrent()) return;
      playback.update((p) => ({ ...p, buffering: ev.buffering }));
    }),
    player.on("end", () => {
      if (!isCurrent()) return;
      if (repeat() === "one") {
        try {
          player.seek(0);
          void player.play();
        } catch {
          /* ignore */
        }
        return;
      }
      if (repeat() === "all" || queueIndex() + 1 < queue().length) {
        advance(1, true);
      } else {
        setPlaybackState({ ...playback(), status: "ended", current: playback().duration || 0 });
      }
    }),
    player.on("error", (err) => {
      if (!isCurrent()) return;
      failPlayback(err?.message || "无法播放该音频源");
    }),
  ];

  void player
    .play()
    .then(() => {
      if (!isCurrent()) return;
      setPlaybackState({ ...playback(), status: "playing", error: null });
    })
    .catch((err: unknown) => {
      if (!isCurrent()) return;
      const message = err && typeof err === "object" && "message" in err ? String((err as any).message) : "无法播放该音频源";
      failPlayback(message);
    });
}

export function playStation(station: RadioStation, list?: RadioStation[], opts: StartOptions = {}): void {
  const pool = list && list.length > 0 ? list : [station];
  const tracks = pool.map(stationToTrack);
  const idx = Math.max(0, tracks.findIndex((t) => t.id === `station:${station.id}`));
  if (idx < 0) tracks.unshift(stationToTrack(station));
  startTrack(tracks[idx] ?? stationToTrack(station), { queue: tracks, index: idx, openPlayer: opts.openPlayer ?? true });
}

export function playDemo(opts: StartOptions = {}): void {
  const t = demoTrack();
  startTrack(t, { queue: [t], index: 0, openPlayer: opts.openPlayer ?? true });
}

export function pausePlayback(): void {
  if (!activePlayer) return;
  try {
    activePlayer.pause();
  } catch {
    /* ignore */
  }
  if (playback().status === "playing" || playback().status === "loading") {
    setPlaybackState({ ...playback(), status: "paused", buffering: false });
  }
}

export function resumePlayback(): void {
  const t = track();
  if (!t) return;
  if (playback().status === "error" || !activePlayer) {
    startTrack(t, { keepQueue: true });
    return;
  }
  const player = activePlayer;
  setPlaybackState({ ...playback(), status: "loading", error: null });
  void player
    .play()
    .then(() => {
      if (activePlayer !== player) return;
      setPlaybackState({ ...playback(), status: "playing" });
    })
    .catch((err: unknown) => {
      if (activePlayer !== player) return;
      failPlayback(err instanceof Error ? err.message : "无法播放该音频源");
    });
}

export function togglePlayback(): void {
  const s = playback().status;
  if (s === "playing" || s === "loading") {
    pausePlayback();
  } else if (s === "error") {
    const t = track();
    if (t) startTrack(t, { keepQueue: true });
  } else {
    resumePlayback();
  }
}

export function stopPlayback(): void {
  disposePlayer();
  track.set(null);
  setPlaybackState({ status: "idle", current: 0, duration: 0, buffering: false, error: null }, false);
  try {
    MediaSession.playbackState = "none";
    MediaSession.metadata = null;
  } catch {
    /* ignore */
  }
}

export function seekTo(seconds: number): void {
  const t = track();
  if (!t || t.isLive || !activePlayer) return;
  const dur = playback().duration;
  const max = Number.isFinite(dur) && dur > 0 ? dur : 28;
  const sec = Math.max(0, Math.min(max, seconds));
  try {
    activePlayer.seek(sec);
  } catch {
    /* ignore */
  }
  playback.update((p) => ({ ...p, current: sec }));
}

function advance(delta: 1 | -1, auto = false): void {
  const list = queue();
  if (list.length === 0) return;
  let idx = queueIndex();
  if (list.length === 1) {
    startQueueAt(0);
    return;
  }
  if (shuffle() && list.length > 1) {
    let next = idx;
    for (let guard = 0; guard < 8 && next === idx; guard++) {
      next = Math.floor(Math.random() * list.length);
    }
    startQueueAt(next);
    return;
  }
  let next = idx + delta;
  if (next >= list.length) {
    if (auto && repeat() !== "all") {
      setPlaybackState({ ...playback(), status: "ended", current: playback().duration || 0 });
      return;
    }
    next = 0;
  }
  if (next < 0) next = auto ? list.length - 1 : 0;
  startQueueAt(next);
}

export function nextTrack(): void {
  advance(1, false);
}

export function prevTrack(): void {
  if (!track()) return;
  if (!track()?.isLive && playback().current > 3) {
    seekTo(0);
    return;
  }
  advance(-1, false);
}

export function toggleShuffle(): void {
  shuffle.update((v) => !v);
}

export function cycleRepeat(): void {
  repeat.update((r) => (r === "off" ? "all" : r === "all" ? "one" : "off"));
}

export function toggleQueue(): void {
  queueOpen.update((v) => !v);
}

export function playFromQueue(index: number): void {
  startQueueAt(index);
}

// ---------- Persistence ----------

const STATE_KEY = "myt.nsh.state.v1";
const THEME_ASSETS_KEY = "myt.nsh.theme-assets.v1";

interface PersistedState {
  appearance: Appearance;
  a11y: A11ySettings;
  activeThemeId: string;
  playerStyleSlot: string | null;
  lyricStyleSlot: string | null;
  customThemes: ThemeSpec[];
  followed: string[];
  favorites: string[];
  history: string[];
  plugins: InstalledPlugin[];
}

function snapshot(): PersistedState {
  return {
    appearance: appearance(),
    a11y: { ...a11y() },
    activeThemeId: activeThemeId(),
    playerStyleSlot: playerStyleSlot(),
    lyricStyleSlot: lyricStyleSlot(),
    customThemes: customThemes(),
    followed: followed(),
    favorites: favorites(),
    history: history(),
    plugins: plugins(),
  };
}

let persistTimer: number | undefined;

function persistState(): void {
  if (!bootstrapped) return;
  if (persistTimer !== undefined) clearTimeout(persistTimer);
  persistTimer = setTimeout(() => {
    persistTimer = undefined;
    const text = JSON.stringify(snapshot());
    const assetsText = JSON.stringify(themeAssets());
    void Storage.setItem(STATE_KEY, text).catch(() => {
      /* storage unavailable: keep in-memory */
    });
    void Storage.setItem(THEME_ASSETS_KEY, assetsText).catch(() => {
      /* storage unavailable: keep in-memory */
    });
  }, 40);
}

/** Flushes pending state persistence immediately (used by tests and exports). */
export async function flushPersistence(): Promise<void> {
  if (persistTimer !== undefined) {
    clearTimeout(persistTimer);
    persistTimer = undefined;
  }
  if (!bootstrapped) return;
  try {
    await Storage.setItem(STATE_KEY, JSON.stringify(snapshot()));
    await Storage.setItem(THEME_ASSETS_KEY, JSON.stringify(themeAssets()));
  } catch {
    /* ignore */
  }
}

let bootstrapped = false;

function applyPersisted(raw: any): void {
  if (!raw || typeof raw !== "object") return;
  if (raw.appearance === "system" || raw.appearance === "light" || raw.appearance === "dark") {
    appearance.set(raw.appearance);
  }
  if (raw.a11y && typeof raw.a11y === "object") {
    const cur = { ...DEFAULT_A11Y };
    cur.highContrast = raw.a11y.highContrast === true;
    cur.eink = raw.a11y.eink === true;
    cur.reduceMotion = raw.a11y.reduceMotion === true;
    const fs = Number(raw.a11y.fontScale);
    cur.fontScale = Number.isFinite(fs) ? Math.max(0.8, Math.min(1.6, fs)) : 1;
    a11y.set(cur);
  }
  const restoredCustom: ThemeSpec[] = [];
  if (Array.isArray(raw.customThemes)) {
    for (const item of raw.customThemes) {
      const res = validateThemeSpec(item);
      if (res.ok && res.spec && !BUILTIN_THEMES.some((b) => b.id === res.spec!.id)) {
        restoredCustom.push(res.spec);
      }
    }
  }
  customThemes.set(restoredCustom);
  themeSpecs.set([...BUILTIN_THEMES, ...restoredCustom]);

  if (typeof raw.activeThemeId === "string" && themeSpecs().some((t) => t.id === raw.activeThemeId)) {
    activeThemeId.set(raw.activeThemeId);
  }
  if (typeof raw.playerStyleSlot === "string") {
    const s = themeSpecs().find((t) => t.id === raw.playerStyleSlot);
    playerStyleSlot.set(s && themeHasPlayerStyle(s) ? s.id : null);
  }
  if (typeof raw.lyricStyleSlot === "string") {
    const s = themeSpecs().find((t) => t.id === raw.lyricStyleSlot);
    lyricStyleSlot.set(s && themeHasLyricStyle(s) ? s.id : null);
  }
  if (Array.isArray(raw.followed)) {
    followed.set(raw.followed.filter((id: unknown): id is string => typeof id === "string" && Boolean(stationById(id))));
  }
  if (Array.isArray(raw.favorites)) {
    favorites.set(raw.favorites.filter((id: unknown): id is string => typeof id === "string" && Boolean(stationById(id))));
  }
  if (Array.isArray(raw.history)) {
    history.set(raw.history.filter((id: unknown): id is string => typeof id === "string" && Boolean(stationById(id))).slice(0, 24));
  }
  if (Array.isArray(raw.plugins)) {
    const restored: InstalledPlugin[] = [];
    for (const item of raw.plugins) {
      if (!item || typeof item !== "object") continue;
      const res = validatePluginManifest((item as any).manifest);
      if (!res.ok || !res.manifest) continue;
      const isBuiltin = BUILTIN_PLUGINS.some((b) => b.manifest.id === res.manifest!.id);
      const base = BUILTIN_PLUGINS.find((b) => b.manifest.id === res.manifest!.id);
      restored.push({
        manifest: isBuiltin && base ? base.manifest : res.manifest,
        enabled: (item as any).enabled === true && res.manifest.runtime !== "quickjs",
        builtin: isBuiltin,
      });
    }
    if (restored.length > 0) plugins.set(restored);
  }
}

export async function bootstrap(): Promise<void> {
  if (bootstrapped) return;
  bootstrapped = true;
  bindMediaSession();
  try {
    const rawAssets = await Storage.getItem(THEME_ASSETS_KEY);
    if (rawAssets) {
      const parsed = JSON.parse(rawAssets);
      const restored: Record<string, ThemeAssetMap> = {};
      if (parsed && typeof parsed === "object") {
        for (const [themeId, map] of Object.entries(parsed)) {
          if (!map || typeof map !== "object") continue;
          const clean: ThemeAssetMap = {};
          for (const [assetId, raw] of Object.entries(map as Record<string, unknown>)) {
            const asset = restoreStoredAsset(raw);
            if (asset && asset.id === assetId) clean[assetId] = asset;
          }
          if (Object.keys(clean).length > 0) restored[themeId] = clean;
        }
      }
      themeAssets.set(restored);
    }
  } catch {
    /* ignore corrupt asset store */
  }
  try {
    const raw = await Storage.getItem(STATE_KEY);
    if (raw) applyPersisted(JSON.parse(raw));
  } catch {
    /* ignore corrupt state */
  }
  // Register fonts for restored custom themes (await so first render uses the family).
  const assets = themeAssets();
  for (const spec of customThemes()) {
    const map = assets[spec.id];
    if (map) await registerThemeFonts(spec, map);
  }
}

export function appVersionLabel(): string {
  const info = appInfo();
  const v = info.version ?? "0.1.1";
  const b = info.build ?? 2;
  return `${v} (${b})`;
}

export function trackIsPlaying(): boolean {
  return playback().status === "playing" || playback().status === "loading";
}
