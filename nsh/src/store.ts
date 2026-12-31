// Application state for MyTranscript on nsh: navigation, playback, themes, plugins, persisted settings.

import {
  AudioPlayer,
  Clipboard,
  MediaSession,
  Storage,
  appInfo,
  colorScheme,
  setColorScheme,
  setFontScale,
  setTheme,
  signal,
  computed,
} from "nsh";
import demoAudioUrl from "../assets/night-flight.mp3";
import { RADIO_STATIONS, type RadioStation } from "./data/radio";
import {
  filterRadioStations,
  findStationById,
  migrateStationIds,
  matchesStationQuery,
  normalizeStations,
  sortRadioStations,
  syncRadioCatalogRemote,
  type RadioFilterState,
  type RadioGroupBy,
  type RadioSort,
} from "./content/radio";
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
import type {
  A11ySettings,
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

export const resolvedTheme = computed<ResolvedTheme>(() => {
  const base = activeTheme();
  const pSlot = findTheme(playerStyleSlot());
  const lSlot = findTheme(lyricStyleSlot());
  return resolveTheme(base, {
    mode: effectiveMode(),
    a11y: a11y(),
    playerSlot: pSlot && themeHasPlayerStyle(pSlot) ? pSlot : null,
    lyricSlot: lSlot && themeHasLyricStyle(lSlot) ? lSlot : null,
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

export function importThemeJson(text: string): { ok: boolean; message: string } {
  let raw: unknown;
  try {
    raw = JSON.parse(text);
  } catch {
    return { ok: false, message: "主题 JSON 解析失败" };
  }
  const result = validateThemeSpec(raw);
  if (!result.ok || !result.spec) {
    return { ok: false, message: result.errors[0] ?? "主题校验失败" };
  }
  const spec = result.spec;
  const existing = findTheme(spec.id);
  if (existing) {
    if (existing.id === spec.id && (existing.readonly || BUILTIN_THEMES.some((b) => b.id === spec.id))) {
      return { ok: false, message: "只读主题不可覆盖" };
    }
    const next = themeSpecs().map((t) => (t.id === spec.id ? spec : t));
    themeSpecs.set(next);
    customThemes.set(next.filter((t) => !BUILTIN_THEMES.some((b) => b.id === t.id)));
  } else {
    themeSpecs.update((list) => [...list, spec]);
    customThemes.update((list) => [...list, spec]);
  }
  // A replaced theme may have dropped its v2 style objects: clear stale slots.
  if (playerStyleSlot() === spec.id && !themeHasPlayerStyle(spec)) playerStyleSlot.set(null);
  if (lyricStyleSlot() === spec.id && !themeHasLyricStyle(spec)) lyricStyleSlot.set(null);
  persistState();
  return { ok: true, message: `已导入「${spec.name}」` };
}

export async function exportThemeJson(id: string): Promise<boolean> {
  const spec = findTheme(id);
  if (!spec) return false;
  try {
    await Clipboard.writeText(JSON.stringify(spec, null, 2));
    showToast(`已复制「${spec.name}」JSON`);
    return true;
  } catch {
    showToast("复制失败");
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
  playerStyleSlot.set(id);
  persistState();
}

export function setLyricStyleSlot(id: string | null): void {
  if (id !== null) {
    const spec = findTheme(id);
    if (!spec || !themeHasLyricStyle(spec)) return;
  }
  lyricStyleSlot.set(id);
  persistState();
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

// ---------- Radio catalog and filters ----------

export type RadioScope = "all" | "favorites" | "history";

export interface RadioSyncState {
  status: "idle" | "syncing" | "up-to-date" | "updated" | "error";
  version: string;
  appliedDeltas: number;
  source: "none" | "delta" | "full";
  error: string | null;
}

export const stations = signal<RadioStation[]>([...RADIO_STATIONS]);
export const radioCategory = signal<string>("all");
export const radioQuery = signal<string>("");
export const radioCountry = signal<string>("all");
export const radioLanguage = signal<string>("all");
export const radioTag = signal<string>("all");
export const radioScope = signal<RadioScope>("all");
export const radioSort = signal<RadioSort>("default");
export const radioGroup = signal<RadioGroupBy>("none");
export const radioFiltersOpen = signal<boolean>(false);
export const radioSync = signal<RadioSyncState>({
  status: "idle",
  version: "",
  appliedDeltas: 0,
  source: "none",
  error: null,
});
export const homeQuery = signal<string>("");
export const libraryTab = signal<"followed" | "recent" | "podcasts" | "downloads">("followed");

let radioCatalogVersion = "";
let radioSyncGeneration = 0;

export function stationById(id: string): RadioStation | undefined {
  return findStationById(stations(), id);
}

export function matchesStation(station: RadioStation, query: string, category: string): boolean {
  if (category !== "all" && !station.categories.includes(category)) return false;
  return matchesStationQuery(station, query);
}

export function currentRadioFilter(): RadioFilterState {
  return {
    query: radioQuery(),
    category: radioCategory(),
    country: radioCountry(),
    language: radioLanguage(),
    tag: radioTag(),
  };
}

export function filteredStations(): RadioStation[] {
  const scope = radioScope();
  let pool: RadioStation[];
  if (scope === "favorites") {
    pool = favorites().map((id) => stationById(id)).filter((s): s is RadioStation => Boolean(s));
  } else if (scope === "history") {
    pool = history().map((id) => stationById(id)).filter((s): s is RadioStation => Boolean(s));
  } else {
    pool = stations();
  }
  const filtered = filterRadioStations(pool, currentRadioFilter());
  return sortRadioStations(filtered, radioSort());
}

export function radioFilterCount(): number {
  let count = 0;
  if (radioCategory() !== "all") count++;
  if (radioCountry() !== "all") count++;
  if (radioLanguage() !== "all") count++;
  if (radioTag() !== "all") count++;
  if (radioScope() !== "all") count++;
  if (radioQuery().trim()) count++;
  return count;
}

export function clearRadioFilters(): void {
  radioCategory.set("all");
  radioQuery.set("");
  radioCountry.set("all");
  radioLanguage.set("all");
  radioTag.set("all");
  radioScope.set("all");
}

export function jumpToCategory(category: string): void {
  radioCategory.set(category);
  radioQuery.set("");
  radioCountry.set("all");
  radioLanguage.set("all");
  radioTag.set("all");
  radioScope.set("all");
  navigateTab("radio");
}

function applyRadioCatalog(list: RadioStation[], version: string): void {
  stations.set(list);
  radioCatalogVersion = version;
  followed.set(migrateStationIds(followed(), list));
  favorites.set(migrateStationIds(favorites(), list));
  history.set(migrateStationIds(history(), list).slice(0, 24));
  const state = radioSync();
  if (state.version !== version) {
    radioSync.set({ ...state, version });
  }
}

export async function syncRadioCatalog(): Promise<boolean> {
  const generation = ++radioSyncGeneration;
  const previous = radioSync();
  radioSync.set({
    status: "syncing",
    version: radioCatalogVersion || previous.version,
    appliedDeltas: 0,
    source: previous.source,
    error: null,
  });
  try {
    const outcome = await syncRadioCatalogRemote({
      stations: stations(),
      localVersion: radioCatalogVersion,
    });
    if (generation !== radioSyncGeneration) return false;
    if (outcome.stations) applyRadioCatalog(outcome.stations, outcome.version);
    else if (outcome.version) radioCatalogVersion = outcome.version;
    radioSync.set({
      status: outcome.kind,
      version: outcome.version,
      appliedDeltas: outcome.appliedDeltas,
      source: outcome.source,
      error: null,
    });
    persistState();
    return true;
  } catch (err) {
    if (generation !== radioSyncGeneration) return false;
    radioSync.set({
      status: "error",
      version: radioCatalogVersion || previous.version,
      appliedDeltas: 0,
      source: previous.source,
      error: err instanceof Error ? err.message : "目录同步失败",
    });
    return false;
  }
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

export const STATE_KEY_V1 = "myt.nsh.state.v1";
export const STATE_KEY = "myt.nsh.state.v2";
export const STATE_VERSION = 2;
const RADIO_CACHE_MAX_CHARS = 1_200_000;

interface PersistedState {
  schemaVersion: number;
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
  radioSort: RadioSort;
  radioGroup: RadioGroupBy;
  radioCatalogVersion: string;
  radioCatalogCache?: RadioStation[];
}

function snapshot(): PersistedState {
  const catalog = stations();
  const hasCache = radioCatalogVersion !== "" || catalog.length !== RADIO_STATIONS.length;
  let cache: RadioStation[] | undefined;
  let cacheVersion = "";
  if (hasCache) {
    try {
      const text = JSON.stringify(catalog);
      if (text.length <= RADIO_CACHE_MAX_CHARS) {
        cache = catalog;
        cacheVersion = radioCatalogVersion;
      }
    } catch {
      /* keep metadata sync fresh on next launch */
    }
  }
  const state: PersistedState = {
    schemaVersion: STATE_VERSION,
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
    radioSort: radioSort(),
    radioGroup: radioGroup(),
    radioCatalogVersion: cacheVersion,
  };
  if (cache) state.radioCatalogCache = cache;
  return state;
}

let persistTimer: number | undefined;

function persistState(): void {
  if (!bootstrapped) return;
  if (persistTimer !== undefined) clearTimeout(persistTimer);
  persistTimer = setTimeout(() => {
    persistTimer = undefined;
    const text = JSON.stringify(snapshot());
    void Storage.setItem(STATE_KEY, text).catch(() => {
      /* storage unavailable: keep in-memory */
    });
  }, 40);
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
  if (Array.isArray(raw.radioCatalogCache)) {
    const restored = normalizeStations(raw.radioCatalogCache);
    if (restored.length > 0) {
      stations.set(restored);
      radioCatalogVersion = typeof raw.radioCatalogVersion === "string" ? raw.radioCatalogVersion : "";
      radioSync.set({ ...radioSync(), version: radioCatalogVersion });
    }
  }
  if (raw.radioSort === "default" || raw.radioSort === "name" || raw.radioSort === "bitrate" || raw.radioSort === "quality") {
    radioSort.set(raw.radioSort);
  }
  if (raw.radioGroup === "none" || raw.radioGroup === "country" || raw.radioGroup === "language" || raw.radioGroup === "category") {
    radioGroup.set(raw.radioGroup);
  }
  const idList = (value: unknown): string[] =>
    Array.isArray(value) ? value.filter((id: unknown): id is string => typeof id === "string") : [];
  if (Array.isArray(raw.followed)) {
    followed.set(migrateStationIds(idList(raw.followed), stations()));
  }
  if (Array.isArray(raw.favorites)) {
    favorites.set(migrateStationIds(idList(raw.favorites), stations()));
  }
  if (Array.isArray(raw.history)) {
    history.set(migrateStationIds(idList(raw.history), stations()).slice(0, 24));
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
    let raw = await Storage.getItem(STATE_KEY);
    let fromLegacy = false;
    if (!raw) {
      raw = await Storage.getItem(STATE_KEY_V1);
      fromLegacy = Boolean(raw);
    }
    if (raw) {
      applyPersisted(JSON.parse(raw));
      if (fromLegacy) persistState();
    }
  } catch {
    /* ignore corrupt state */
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
