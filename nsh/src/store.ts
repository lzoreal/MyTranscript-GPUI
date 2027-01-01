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
  fetchPodcastFeed,
  fetchPodcastSource,
  findEpisode,
  normalizeFeedUrl,
  opmlFromSubscriptions,
  parseOpml,
  subscriptionFromFeed,
  updateSubscriptionFromFeed,
  type PodcastSubscription,
  type RssItem,
} from "./content/podcast";
import {
  hasInstalledMediaProvider,
  installMediaProvider,
  mediaTrackKey,
  type MediaProvider,
  type MediaTrack,
} from "./contracts/media";
import { parseLrc } from "./content/lrc";
import { mockMediaProvider } from "./content/mockMediaProvider";
import { flushListening, listenFinished, listenProgress, resetListeningBaseline, bootstrapListening } from "./study/listening_store";
import { adPlayerSettings } from "./ai/adplayer_state";
import { adRangesForTrack, nextAdSkipTarget } from "./ai/adplayer";
import {
  DEMO_LYRICS,
  DEMO_TRANSCRIPT,
  type InstalledPlugin,
  type LyricLine,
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
import {
  activateEnabledPlugins,
  hydratePluginRegistry,
  installManifestJson,
  plugins as platformPlugins,
  registerNativeQuickJsRuntime,
  removePlugin as platformRemovePlugin,
  setPluginEnabled as platformSetPluginEnabled,
  validatePluginManifest,
} from "./plugins";
import { nativeMediaHostActive } from "./platform/android";

// ---------- Navigation ----------

export type TabId = "home" | "radio" | "discover" | "music" | "library" | "me";
export type ScreenId =
  | "main"
  | "player"
  | "themes"
  | "plugins"
  | "appearance"
  | "about"
  | "music"
  | "ai"
  | "transcript"
  | "study"
  | "year-end"
  | "share"
  | "ai-settings"
  | "rules"
  | "android-discover"
  | "android-search"
  | "android-all-shows"
  | "android-calendar"
  | "android-queue"
  | "android-video"
  | "android-live"
  | "android-reader"
  | "android-downloads"
  | "android-history"
  | "android-inbox"
  | "android-localfiles"
  | "android-notes"
  | "android-cards"
  | "android-features"
  | "android-show"
  | "android-episode"
  | "android-settings"
  | "android-plugin-management"
  | "android-audio-sources"
  | "android-theme-editor"
  | "android-stats"
  | "android-favorites";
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

/**
 * Pushes the resolved theme into nsh's native token system and font scale.
 *
 * Call this from state mutators (event handlers) or after bootstrap restores state —
 * never from inside an `effect`: the setters write nsh's own theme signals, and writing
 * a signal inside an effect re-enters the reactive graph (nsh debug warning).
 */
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

/** Applies the current theme / accessibility settings / appearance choice to nsh's runtime tokens. */
function applyRuntimeTheme(): void {
  syncRuntimeTheme(resolvedTheme(), a11y(), appearance());
}

export function setActiveTheme(id: string): void {
  if (!themeSpecs().some((t) => t.id === id)) return;
  activeThemeId.set(id);
  applyRuntimeTheme();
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
  applyRuntimeTheme();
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
  applyRuntimeTheme();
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
  applyRuntimeTheme();
  persistState();
}

export function updateA11y(patch: Partial<A11ySettings>): void {
  a11y.update((cur) => {
    const next = { ...cur, ...patch };
    next.fontScale = Math.max(0.8, Math.min(1.6, Math.round(next.fontScale * 100) / 100));
    return next;
  });
  applyRuntimeTheme();
  persistState();
}

export function resetAppearance(): void {
  appearance.set("system");
  a11y.set({ ...DEFAULT_A11Y });
  playerStyleSlot.set(null);
  lyricStyleSlot.set(null);
  clearRemotePlayer();
  clearRemoteLyric();
  applyRuntimeTheme();
  persistState();
  showToast("已重置外观");
}

// ---------- Plugins ----------
// 插件平台状态由 src/plugins/registry 统一维护，这里保留旧调用入口以兼容页面。

export const plugins = platformPlugins;

export function setPluginEnabled(id: string, enabled: boolean): boolean {
  const res = platformSetPluginEnabled(id, enabled);
  if (!res.ok && res.code === "RUNTIME_UNAVAILABLE") showToast(res.message);
  if (res.ok) persistState();
  return res.ok;
}

export function installPluginJson(text: string): { ok: boolean; message: string } {
  const res = installManifestJson(text);
  if (res.ok) persistState();
  return { ok: res.ok, message: res.message };
}

export function removePlugin(id: string): { ok: boolean; message: string } {
  const res = platformRemovePlugin(id);
  if (res.ok) persistState();
  return { ok: res.ok, message: res.message };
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

// ---------- Podcasts ----------

export const podcastSubscriptions = signal<PodcastSubscription[]>([]);
export const podcastLoading = signal<boolean>(false);
export const podcastError = signal<string | null>(null);
export const podcastNotice = signal<string | null>(null);
export const podcastRefreshingId = signal<string | null>(null);

export function reportPodcastError(message: string): void {
  podcastError.set(message);
  podcastNotice.set(null);
}

function errorText(err: unknown, fallback: string): string {
  if (err instanceof Error && err.message) return err.message;
  if (err && typeof err === "object" && "message" in err) {
    const message = String((err as any).message);
    if (message) return message;
  }
  return fallback;
}

function upsertSubscription(
  list: PodcastSubscription[],
  feed: Awaited<ReturnType<typeof fetchPodcastFeed>>["feed"],
  feedUrl: string,
  now = Date.now(),
): { list: PodcastSubscription[]; subscription: PodcastSubscription; added: boolean } {
  const index = list.findIndex((s) => s.feedUrl === feedUrl);
  if (index >= 0) {
    const subscription = updateSubscriptionFromFeed(list[index], feed, now);
    const next = list.slice();
    next[index] = subscription;
    return { list: next, subscription, added: false };
  }
  const subscription = subscriptionFromFeed(feed, feedUrl, now);
  return { list: [subscription, ...list], subscription, added: true };
}

export async function addPodcastFeedByUrl(rawUrl: string): Promise<PodcastSubscription | null> {
  const normalized = normalizeFeedUrl(rawUrl);
  if (!normalized) {
    podcastError.set("请输入有效的 RSS 地址");
    return null;
  }
  podcastLoading.set(true);
  podcastError.set(null);
  podcastNotice.set(null);
  try {
    const source = await fetchPodcastSource(normalized);
    if (source.kind === "opml") {
      const result = await importPodcastOpmlText(source.xml);
      return result.subscriptionIds.length > 0
        ? podcastSubscriptions().find((s) => s.id === result.subscriptionIds[0]) ?? null
        : null;
    }
    const result = upsertSubscription(podcastSubscriptions(), source.feed, source.feedUrl);
    podcastSubscriptions.set(result.list);
    podcastNotice.set(result.added ? "已添加订阅" : "已更新订阅");
    persistState();
    return result.subscription;
  } catch (err) {
    podcastError.set(errorText(err, "订阅失败"));
    return null;
  } finally {
    podcastLoading.set(false);
  }
}

export interface OpmlImportResult {
  total: number;
  added: number;
  updated: number;
  failed: number;
  subscriptionIds: string[];
}

export async function importPodcastOpmlText(xml: string): Promise<OpmlImportResult> {
  podcastError.set(null);
  podcastNotice.set(null);
  let feeds;
  try {
    feeds = parseOpml(xml);
  } catch (err) {
    podcastError.set(errorText(err, "OPML 解析失败"));
    return { total: 0, added: 0, updated: 0, failed: 0, subscriptionIds: [] };
  }
  if (feeds.length === 0) {
    podcastError.set("OPML 中没有订阅源");
    return { total: 0, added: 0, updated: 0, failed: 0, subscriptionIds: [] };
  }
  podcastLoading.set(true);
  let list = podcastSubscriptions().slice();
  let added = 0;
  let updated = 0;
  let failed = 0;
  let lastError = "";
  const importedIds: string[] = [];
  try {
    for (const entry of feeds) {
      try {
        const normalized = normalizeFeedUrl(entry.xmlUrl);
        if (!normalized) throw new Error("订阅地址无效");
        const { feed, feedUrl } = await fetchPodcastFeed(normalized);
        const result = upsertSubscription(list, feed, feedUrl);
        list = result.list;
        if (!importedIds.includes(result.subscription.id)) importedIds.push(result.subscription.id);
        if (result.added) added++;
        else updated++;
      } catch (err) {
        failed++;
        lastError = errorText(err, "订阅失败");
      }
    }
    if (added > 0 || updated > 0) {
      podcastSubscriptions.set(list);
      persistState();
    }
    if (added === 0 && updated === 0 && failed > 0) podcastError.set(lastError || "OPML 导入失败");
    else podcastNotice.set(failed > 0 ? `已导入 ${added + updated} · 失败 ${failed}` : `已导入 ${added + updated}`);
    return { total: feeds.length, added, updated, failed, subscriptionIds: importedIds };
  } finally {
    podcastLoading.set(false);
  }
}

export async function refreshPodcastSubscription(id: string): Promise<boolean> {
  const current = podcastSubscriptions().find((s) => s.id === id);
  if (!current) return false;
  podcastRefreshingId.set(id);
  podcastError.set(null);
  podcastNotice.set(null);
  try {
    const { feed } = await fetchPodcastFeed(current.feedUrl);
    const list = podcastSubscriptions().slice();
    const index = list.findIndex((s) => s.id === id);
    if (index >= 0) {
      list[index] = updateSubscriptionFromFeed(list[index], feed);
      podcastSubscriptions.set(list);
      persistState();
    }
    podcastNotice.set("订阅已刷新");
    return true;
  } catch (err) {
    podcastError.set(errorText(err, "刷新失败"));
    return false;
  } finally {
    podcastRefreshingId.set(null);
  }
}

export function removePodcastSubscription(id: string): void {
  podcastSubscriptions.update((list) => list.filter((s) => s.id !== id));
  podcastNotice.set(null);
  podcastError.set(null);
  persistState();
}

export function exportPodcastOpmlText(): string {
  return opmlFromSubscriptions(podcastSubscriptions());
}

export async function copyPodcastOpml(): Promise<boolean> {
  try {
    const result = await Clipboard.writeText(exportPodcastOpmlText());
    if (result === "failed") {
      podcastError.set("复制失败");
      return false;
    }
    podcastError.set(null);
    podcastNotice.set("已复制 OPML");
    return true;
  } catch (err) {
    podcastError.set(errorText(err, "复制失败"));
    return false;
  }
}

function podcastItemTrack(sub: PodcastSubscription, item: RssItem): Track | null {
  const source = item.audioUrl || item.videoUrl;
  if (!source) return null;
  return {
    id: `episode:${sub.id}:${item.guid}`,
    kind: "podcast",
    podcastId: sub.id,
    episodeGuid: item.guid,
    title: item.title,
    subtitle: sub.title,
    source,
    artwork: item.imageUrl || sub.imageUrl || undefined,
    isLive: false,
    durationSec: item.durationSec || undefined,
    tone: stationTone(`podcast:${sub.id}:${item.guid}`),
  };
}

export function episodeToTrack(sub: PodcastSubscription, item: RssItem): Track | null {
  return podcastItemTrack(sub, item);
}

export function playEpisode(subscriptionId: string, episodeGuid: string, opts: StartOptions = {}): boolean {  const found = findEpisode(podcastSubscriptions(), subscriptionId, episodeGuid);
  if (!found) return false;
  const { subscription, item } = found;
  const chosen = podcastItemTrack(subscription, item);
  if (!chosen) {
    podcastError.set("该单集没有可播放的音频");
    return false;
  }
  podcastError.set(null);
  const tracks = subscription.items
    .map((it) => podcastItemTrack(subscription, it))
    .filter((t): t is Track => Boolean(t));
  const index = Math.max(0, tracks.findIndex((t) => t.id === chosen.id));
  startTrack(chosen, { queue: tracks, index, openPlayer: opts.openPlayer ?? true });
  return true;
}

// ---------- Music provider bridge ----------

export function mediaTrackToTrack(provider: MediaProvider, media: MediaTrack): Track {
  const key = mediaTrackKey(media);
  return {
    id: `music:${provider.id}:${key}`,
    kind: "music",
    providerId: provider.id,
    mediaTrackId: key,
    title: media.title || "未命名曲目",
    subtitle: [media.artist, media.album].filter(Boolean).join(" · ") || "音乐",
    source: "",
    artwork: media.coverUrl || undefined,
    isLive: false,
    durationSec: media.duration > 0 ? media.duration : undefined,
    tone: stationTone(`music:${key}`),
    resolveSource: async () => {
      const stream = await provider.resolveStream(media);
      if (!stream) throw new Error("音源未返回播放地址");
      return stream;
    },
  };
}

export function playMediaTracks(
  provider: MediaProvider,
  list: readonly MediaTrack[],
  startIndex: number,
  opts: StartOptions = {},
): boolean {
  if (list.length === 0) return false;
  const index = Math.max(0, Math.min(list.length - 1, startIndex));
  const tracks = list.map((media) => mediaTrackToTrack(provider, media));
  const chosen = tracks[index];
  startTrack(chosen, { queue: tracks, index, openPlayer: opts.openPlayer ?? true });
  const media = list[index];
  void provider
    .lyrics(media)
    .then((raw) => {
      const lines = parseLrc(raw);
      if (lines.length === 0) return;
      if (track()?.id === chosen.id) track.update((t) => (t ? { ...t, lyrics: lines } : t));
      queue.update((q) => q.map((t) => (t.id === chosen.id ? { ...t, lyrics: lines } : t)));
    })
    .catch(() => {
      /* lyrics are optional */
    });
  return true;
}

// ---------- Playback ----------

export interface Track {
  id: string;
  kind?: "radio" | "demo" | "podcast" | "music";
  stationId?: string;
  podcastId?: string;
  episodeGuid?: string;
  providerId?: string;
  mediaTrackId?: string;
  title: string;
  subtitle: string;
  source: string;
  artwork?: string;
  isLive: boolean;
  codec?: string;
  bitrate?: number;
  durationSec?: number;
  lyrics?: LyricLine[];
  transcript?: TranscriptLine[];
  tone?: string;
  /** Lazy plugin stream resolution used by music/queue tracks without a source yet. */
  resolveSource?: () => Promise<string>;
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

// Narrow selectors for chrome that only cares about playback state, not the progress tick.
// Reading these keeps components from re-rendering on every `current` update.
export const playbackStatus = computed<PlaybackStatus>(() => playback().status);
export const playbackActive = computed<boolean>(() => {
  const s = playbackStatus();
  return s === "playing" || s === "loading";
});
export const playbackBuffering = computed<boolean>(() => playback().buffering);
export const playbackError = computed<string | null>(() => playback().error);
export const queue = signal<Track[]>([]);
export const queueIndex = signal<number>(-1);
export const shuffle = signal<boolean>(false);
export const repeat = signal<"off" | "all" | "one">("off");
export const queueOpen = signal<boolean>(false);
export const playerTab = signal<"lyrics" | "transcript">("lyrics");
export const playbackRate = signal<number>(1);
export type SleepTimerKind = "off" | "duration" | "end-of-track";
export interface SleepTimerState {
  kind: SleepTimerKind;
  endsAt: number | null;
  remainingSec: number;
  minutes: number;
}
export const sleepTimer = signal<SleepTimerState>({
  kind: "off",
  endsAt: null,
  remainingSec: 0,
  minutes: 0,
});
let sleepInterval: ReturnType<typeof setInterval> | undefined;

let activePlayer: AudioPlayer | null = null;
let playerUnsubs: Array<() => void> = [];
let mediaBound = false;
let playbackGeneration = 0;

function stationTone(seed: string): string {
  // Stable hue from station id for cover placeholders.
  let h = 0;
  for (let i = 0; i < seed.length; i++) h = (h * 31 + seed.charCodeAt(i)) % 360;
  return `hsl(${h}, 42%, 42%)`;
}

export function stationToTrack(station: RadioStation): Track {
  return {
    id: `station:${station.id}`,
    kind: "radio",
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
    kind: "demo",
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
  if (nativeMediaHostActive()) return;
  try {
    const state = status === "playing" || status === "loading" ? "playing" : status === "paused" ? "paused" : "none";
    MediaSession.playbackState = state;
  } catch {
    /* capability or platform without media session */
  }
}

function bindMediaSession(): void {
  if (mediaBound || nativeMediaHostActive()) return;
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
  const generation = ++playbackGeneration;
  const previous = track();
  if (previous && !previous.isLive) {
    listenProgress(previous, playback().current, playback().duration, false);
    void flushListening();
  }
  resetListeningBaseline();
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
    duration: nextTrack.isLive ? Infinity : nextTrack.durationSec ?? 0,
    buffering: false,
    error: null,
  });
  if (!nativeMediaHostActive()) {
    try {
      MediaSession.metadata = {
        title: nextTrack.title,
        artist: nextTrack.subtitle,
        album: nextTrack.isLive ? "直播电台" : "MyTranscript",
      };
    } catch {
      /* ignore */
    }
  }

  const begin = (source: string) => {
    if (generation !== playbackGeneration) return;
    if (!source) {
      failPlayback("无法播放该音频源");
      return;
    }
    let player: AudioPlayer;
    try {
      player = new AudioPlayer(source, { volume: 0.9, loop: false, rate: playbackRate() });
    } catch (err) {
      failPlayback(err instanceof Error ? err.message : "播放器不可用");
      return;
    }
    activePlayer = player;

    const isCurrent = () => activePlayer === player && generation === playbackGeneration;
    playerUnsubs = [
      player.on("load", (ev) => {
        if (!isCurrent()) return;
        playback.update((p) => ({ ...p, duration: ev.duration }));
      }),
      player.on("progress", (ev) => {
        if (!isCurrent()) return;
        const prevCurrent = playback().current;
        playback.update((p) => ({
          ...p,
          current: ev.currentTime,
          duration: Number.isFinite(ev.duration) || ev.duration === Infinity ? ev.duration : p.duration,
        }));
        const st = playback();
        listenProgress(nextTrack, ev.currentTime, st.duration, st.status === "playing" || st.status === "loading");
        // Ad skip: only when explicitly enabled and continuous forward playback crosses a confident range.
        const adSet = adPlayerSettings();
        if (adSet.autoSkip) {
          const ranges = adRangesForTrack(nextTrack);
          const target = nextAdSkipTarget(ranges, adSet, prevCurrent, ev.currentTime, st.duration);
          if (target) seekTo(target.end);
        }
      }),
      player.on("buffer", (ev) => {
        if (!isCurrent()) return;
        playback.update((p) => ({ ...p, buffering: ev.buffering }));
      }),
      player.on("end", () => {
        if (!isCurrent()) return;
        listenFinished(nextTrack, playback().duration || playback().current);
        void flushListening();
        if (sleepTimer().kind === "end-of-track") {
          clearSleepTimer();
          setPlaybackState({ ...playback(), status: "ended", current: playback().duration || 0 });
          return;
        }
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
  };

  if (nextTrack.source) {
    begin(nextTrack.source);
  } else if (nextTrack.resolveSource) {
    void nextTrack.resolveSource()
      .then((source) => begin(source))
      .catch((err) => {
        if (generation !== playbackGeneration) return;
        failPlayback(errorText(err, "无法播放该音频源"));
      });
  } else {
    failPlayback("无法播放该音频源");
  }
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
  const cur = track();
  if (cur && !cur.isLive) {
    listenProgress(cur, playback().current, playback().duration, false);
    void flushListening();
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
  const cur = track();
  if (cur && !cur.isLive) {
    listenProgress(cur, playback().current, playback().duration, false);
    void flushListening();
  }
  resetListeningBaseline();
  playbackGeneration++;
  clearSleepTimer();
  disposePlayer();
  track.set(null);
  setPlaybackState({ status: "idle", current: 0, duration: 0, buffering: false, error: null }, false);
  if (!nativeMediaHostActive()) {
    try {
      MediaSession.playbackState = "none";
      MediaSession.metadata = null;
    } catch {
      /* ignore */
    }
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
  // A user seek is not playback time: move the baseline so the next tick only counts real forward play.
  resetListeningBaseline();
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

export function enqueueTrack(next: Track, position: "end" | "next" = "end"): void {
  const list = queue();
  if (list.length === 0) {
    queue.set([next]);
    queueIndex.set(0);
    return;
  }
  if (position === "next") {
    const at = Math.min(list.length, queueIndex() + 1);
    const out = [...list.slice(0, at), next, ...list.slice(at)];
    queue.set(out);
    if (queueIndex() >= at) queueIndex.update((i) => i + 1);
    return;
  }
  queue.set([...list, next]);
}

export function removeQueueItem(index: number): void {
  const list = queue();
  if (index < 0 || index >= list.length) return;
  const currentIdx = queueIndex();
  const remaining = list.filter((_, i) => i !== index);
  if (remaining.length === 0) {
    queue.set([]);
    queueIndex.set(0);
    stopPlayback();
    return;
  }
  if (index < currentIdx) {
    queue.set(remaining);
    queueIndex.set(currentIdx - 1);
    return;
  }
  if (index > currentIdx) {
    queue.set(remaining);
    queueIndex.set(currentIdx);
    return;
  }
  const nextIdx = Math.min(index, remaining.length - 1);
  queue.set(remaining);
  queueIndex.set(nextIdx);
  startTrack(remaining[nextIdx], { keepQueue: true });
}

export function clearQueue(): void {
  const current = track();
  if (current) {
    queue.set([current]);
    queueIndex.set(0);
  } else {
    queue.set([]);
    queueIndex.set(0);
  }
}

const RATE_STEPS = [1, 1.25, 1.5, 1.75, 2, 0.75, 0.5];

export function setPlaybackRate(rate: number): void {
  const clamped = Math.max(0.5, Math.min(2, Math.round(rate * 100) / 100));
  playbackRate.set(clamped);
  if (activePlayer) {
    try {
      activePlayer.rate = clamped;
    } catch {
      /* ignore */
    }
  }
  persistState();
}

export function cyclePlaybackRate(): void {
  const idx = RATE_STEPS.indexOf(playbackRate());
  setPlaybackRate(RATE_STEPS[(idx + 1) % RATE_STEPS.length] ?? 1);
}

function clearSleepInterval(): void {
  if (sleepInterval !== undefined) {
    clearInterval(sleepInterval);
    sleepInterval = undefined;
  }
}

export function clearSleepTimer(): void {
  clearSleepInterval();
  if (sleepTimer().kind !== "off") {
    sleepTimer.set({ kind: "off", endsAt: null, remainingSec: 0, minutes: 0 });
  }
}

export function setSleepTimer(option: number | "end-of-track" | null): void {
  clearSleepInterval();
  if (option === null) {
    sleepTimer.set({ kind: "off", endsAt: null, remainingSec: 0, minutes: 0 });
    return;
  }
  if (option === "end-of-track") {
    sleepTimer.set({ kind: "end-of-track", endsAt: null, remainingSec: 0, minutes: 0 });
    return;
  }
  const minutes = Math.max(1, Math.round(option));
  const endsAt = Date.now() + minutes * 60_000;
  sleepTimer.set({ kind: "duration", endsAt, remainingSec: minutes * 60, minutes });
  sleepInterval = setInterval(() => {
    const s = sleepTimer();
    if (s.kind !== "duration" || s.endsAt == null) return;
    const remaining = Math.ceil((s.endsAt - Date.now()) / 1000);
    if (remaining <= 0) {
      clearSleepTimer();
      pausePlayback();
      return;
    }
    sleepTimer.set({ ...s, remainingSec: remaining });
  }, 1000);
}

// ---------- Persistence ----------

export const STATE_KEY_V1 = "myt.nsh.state.v1";
export const STATE_KEY = "myt.nsh.state.v2";
export const STATE_VERSION = 2;
const RADIO_CACHE_MAX_CHARS = 1_200_000;
const THEME_ASSETS_KEY = "myt.nsh.theme-assets.v1";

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
  podcastSubscriptions: PodcastSubscription[];
  playbackRate: number;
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
    podcastSubscriptions: podcastSubscriptions().map((sub) => ({
      ...sub,
      items: sub.items.slice(0, 100),
    })),
    playbackRate: playbackRate(),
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
  const restoredRate = Number(raw.playbackRate);
  if (Number.isFinite(restoredRate) && restoredRate >= 0.5 && restoredRate <= 2) {
    playbackRate.set(Math.round(restoredRate * 100) / 100);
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
  if (Array.isArray(raw.podcastSubscriptions)) {
    const restored: PodcastSubscription[] = [];
    for (const sub of raw.podcastSubscriptions) {
      if (!sub || typeof sub !== "object") continue;
      const feedUrl = typeof (sub as any).feedUrl === "string" ? (sub as any).feedUrl : "";
      const id = typeof (sub as any).id === "string" ? (sub as any).id : "";
      if (!id || !feedUrl) continue;
      const items: RssItem[] = [];
      if (Array.isArray((sub as any).items)) {
        for (const it of (sub as any).items) {
          if (!it || typeof it !== "object") continue;
          const guid = typeof it.guid === "string" ? it.guid : "";
          const title = typeof it.title === "string" ? it.title : "";
          if (!guid || !title) continue;
          items.push({
            guid,
            title,
            pubDateMillis: typeof it.pubDateMillis === "number" ? it.pubDateMillis : null,
            durationSec: typeof it.durationSec === "number" ? it.durationSec : 0,
            audioUrl: typeof it.audioUrl === "string" ? it.audioUrl : null,
            videoUrl: typeof it.videoUrl === "string" ? it.videoUrl : null,
            videoMime: typeof it.videoMime === "string" ? it.videoMime : null,
            description: typeof it.description === "string" ? it.description : "",
            link: typeof it.link === "string" ? it.link : "",
            transcriptUrl: typeof it.transcriptUrl === "string" ? it.transcriptUrl : null,
            chapters: Array.isArray(it.chapters) ? it.chapters : [],
            chaptersUrl: typeof it.chaptersUrl === "string" ? it.chaptersUrl : null,
            imageUrl: typeof it.imageUrl === "string" ? it.imageUrl : "",
            persons: Array.isArray(it.persons) ? it.persons : [],
            alternates: Array.isArray(it.alternates) ? it.alternates : [],
          });
        }
      }
      restored.push({
        id,
        title: typeof (sub as any).title === "string" ? (sub as any).title : "未命名播客",
        feedUrl,
        htmlUrl: typeof (sub as any).htmlUrl === "string" ? (sub as any).htmlUrl : "",
        imageUrl: typeof (sub as any).imageUrl === "string" ? (sub as any).imageUrl : "",
        description: typeof (sub as any).description === "string" ? (sub as any).description : "",
        link: typeof (sub as any).link === "string" ? (sub as any).link : "",
        lastFetchedAt: typeof (sub as any).lastFetchedAt === "number" ? (sub as any).lastFetchedAt : 0,
        items,
      });
    }
    podcastSubscriptions.set(restored);
  }
}

export async function bootstrap(): Promise<void> {
  if (bootstrapped) return;
  bootstrapped = true;
  bindMediaSession();
  // 接入原生 QuickJS 运行时（桌面端执行脚本插件；Web/Android 明确回退为需运行时状态）。
  registerNativeQuickJsRuntime();
  await bootstrapListening();
  if (!hasInstalledMediaProvider()) installMediaProvider(mockMediaProvider);
  // Apply the default look before the first paint; storage restores may change it below.
  applyRuntimeTheme();
  let legacyPlugins: unknown;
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
    let raw = await Storage.getItem(STATE_KEY);
    let fromLegacy = false;
    if (!raw) {
      raw = await Storage.getItem(STATE_KEY_V1);
      fromLegacy = Boolean(raw);
    }
    if (raw) {
      const parsed = JSON.parse(raw);
      legacyPlugins = parsed?.plugins;
      applyPersisted(parsed);
      if (fromLegacy) persistState();
    }
  } catch {
    /* ignore corrupt state */
  }
  await hydratePluginRegistry(legacyPlugins);
  // 已持久化的 QuickJS 插件在运行时接入后重新激活。
  activateEnabledPlugins();
  // Register fonts for restored custom themes (await so first render uses the family).
  const assets = themeAssets();
  for (const spec of customThemes()) {
    const map = assets[spec.id];
    if (map) await registerThemeFonts(spec, map);
  }
  // State restore may have changed theme / appearance / a11y: apply once, outside any effect.
  applyRuntimeTheme();
}

export function appVersionLabel(): string {
  const info = appInfo();
  const v = info.version ?? "0.1.1";
  const b = info.build ?? 2;
  return `${v} (${b})`;
}

export function trackIsPlaying(): boolean {
  return playbackActive();
}
