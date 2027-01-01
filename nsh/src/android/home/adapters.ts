// Read-only adapters for the Android home stream pages: derive real view models
// from the shared store/content modules without modifying shared state owners.

import { Storage, signal } from "nsh";
import { activeMediaProvider } from "../../contracts/media";
import { mediaHomeAvailable, mediaHomePlugins, plugins } from "../../plugins";
import type { PodcastSubscription, RssItem } from "../../content/podcast";
import { matchesStationQuery, radioQualityScore } from "../../content/radio";
import type { RadioStation } from "../../data/radio";
import {
  ensureLibraryBoot,
  episodeKey as libraryEpisodeKey,
  openEpisode as openLibraryEpisode,
  openShow as openLibraryShow,
  playEpisodeRef as playLibraryEpisodeRef,
  type EpisodeRef as LibraryEpisodeRef,
  type PlayEpisodeOptions,
} from "../library/state";
import type { ListeningEntry } from "../../study/yearreview";
import type { ListeningLog } from "../../study/listening";

export const DAY_MS = 86_400_000;

export interface EpisodeRef {
  sub: PodcastSubscription;
  item: RssItem;
}

export function podcastTone(id: string): string {
  let h = 0;
  for (let i = 0; i < id.length; i++) h = (h * 33 + id.charCodeAt(i)) % 360;
  return `hsl(${h}, 38%, 38%)`;
}

export function stationTone(id: string): string {
  let h = 0;
  for (let i = 0; i < id.length; i++) h = (h * 31 + id.charCodeAt(i)) % 360;
  return `hsl(${h}, 36%, 38%)`;
}

export function episodePlayable(item: RssItem): boolean {
  return Boolean(item.audioUrl || item.videoUrl);
}

export function episodeKey(sub: PodcastSubscription, item: RssItem): string {
  return `episode:${sub.id}:${item.guid}`;
}

export function episodeId(sub: PodcastSubscription, item: RssItem): string {
  return episodeKey(sub, item);
}

export function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return "";
  const total = Math.round(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  return `${m}:${String(s).padStart(2, "0")}`;
}

export function formatDate(ms: number | null | undefined): string {
  if (!ms || !Number.isFinite(ms)) return "";
  const d = new Date(ms);
  if (Number.isNaN(d.getTime())) return "";
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export function formatMinutes(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return "0 分钟";
  if (seconds < 60) return `${Math.round(seconds)} 秒`;
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} 分钟`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return m > 0 ? `${h} 小时 ${m} 分钟` : `${h} 小时`;
}

export function stationMeta(station: RadioStation): string {
  return [station.country || station.countryCode, station.codec, station.bitrate > 0 ? `${station.bitrate} kbps` : ""]
    .filter(Boolean)
    .join(" · ");
}

export function stationCategoriesText(station: RadioStation): string {
  return [station.country || station.countryCode, station.tags].filter(Boolean).join(" · ");
}

/** Every playable/unplayable episode across subscriptions, newest first. */
export function allPodcastEpisodes(subs: readonly PodcastSubscription[]): EpisodeRef[] {
  const out: EpisodeRef[] = [];
  for (const sub of subs) {
    for (const item of sub.items) out.push({ sub, item });
  }
  out.sort((a, b) => (b.item.pubDateMillis ?? 0) - (a.item.pubDateMillis ?? 0));
  return out;
}

export function latestPodcastEpisodes(subs: readonly PodcastSubscription[], limit: number): EpisodeRef[] {
  return allPodcastEpisodes(subs).slice(0, limit);
}

export function resolveEpisodeRef(subs: readonly PodcastSubscription[], episodeIdValue: string): EpisodeRef | null {
  for (const sub of subs) {
    const prefix = `episode:${sub.id}:`;
    if (!episodeIdValue.startsWith(prefix)) continue;
    const guid = episodeIdValue.slice(prefix.length);
    const item = sub.items.find((it) => it.guid === guid);
    if (item) return { sub, item };
  }
  return null;
}

/** Unfinished episodes with listening progress, most recent first. */
export function resumeEpisodes(subs: readonly PodcastSubscription[], log: ListeningLog, limit = 5): EpisodeRef[] {
  const finished = new Set(log.finished.map((entry) => entry.episodeId));
  const seen = new Set<string>();
  const out: EpisodeRef[] = [];
  for (let i = log.entries.length - 1; i >= 0 && out.length < limit; i--) {
    const entry = log.entries[i];
    if (seen.has(entry.episodeId) || finished.has(entry.episodeId)) continue;
    seen.add(entry.episodeId);
    const ref = resolveEpisodeRef(subs, entry.episodeId);
    if (!ref || !episodePlayable(ref.item)) continue;
    out.push(ref);
  }
  return out;
}

export function searchPodcastShows(subs: readonly PodcastSubscription[], query: string): PodcastSubscription[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];
  return subs.filter((sub) => {
    const hay = `${sub.title}\n${sub.description}`.toLowerCase();
    return hay.includes(q);
  });
}

export function searchPodcastEpisodes(subs: readonly PodcastSubscription[], query: string): EpisodeRef[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];
  const out: EpisodeRef[] = [];
  for (const sub of subs) {
    for (const item of sub.items) {
      const hay = `${item.title}\n${item.description}\n${sub.title}`.toLowerCase();
      if (hay.includes(q)) out.push({ sub, item });
    }
  }
  out.sort((a, b) => (b.item.pubDateMillis ?? 0) - (a.item.pubDateMillis ?? 0));
  return out;
}

export function searchCatalogStations(query: string, stations: readonly RadioStation[]): RadioStation[] {
  const q = query.trim();
  if (!q) return [];
  return stations.filter((station) => matchesStationQuery(station, q));
}

/** Local-library radio matches: followed, favorites and recent history stations. */
export function localRadioHits(
  query: string,
  followedIds: readonly string[],
  favoriteIds: readonly string[],
  historyIds: readonly string[],
  lookup: (id: string) => RadioStation | undefined,
): RadioStation[] {
  const q = query.trim();
  if (!q) return [];
  const seen = new Set<string>();
  const out: RadioStation[] = [];
  for (const id of [...followedIds, ...favoriteIds, ...historyIds]) {
    if (seen.has(id)) continue;
    seen.add(id);
    const station = lookup(id);
    if (station && matchesStationQuery(station, q)) out.push(station);
  }
  return out;
}

export function topStations(list: readonly RadioStation[], limit: number): RadioStation[] {
  return list
    .slice()
    .sort((a, b) => radioQualityScore(b) - radioQualityScore(a) || b.bitrate - a.bitrate)
    .slice(0, limit);
}

// ---------- Release calendar derivation ----------

export interface ReleasePrediction {
  sub: PodcastSubscription;
  lastMs: number;
  dueMs: number;
  basis: "weekday" | "interval";
  stepDays: number;
  overdueDays: number;
}

export function dayStart(ms: number): number {
  const d = new Date(ms);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

export function dayKey(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export function monthKey(ms: number): string {
  const d = new Date(ms);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}`;
}

/**
 * Predict the next release date: a steady weekday schedule wins over the average
 * interval between recent dated episodes. Returns null when there are fewer than
 * two dated episodes (not enough evidence).
 */
export function predictNextRelease(sub: PodcastSubscription, todayMs: number): ReleasePrediction | null {
  const stamps = sub.items
    .map((item) => item.pubDateMillis)
    .filter((ms): ms is number => typeof ms === "number" && Number.isFinite(ms) && ms > 0)
    .sort((a, b) => a - b);
  if (stamps.length < 2) return null;
  const recent = stamps.slice(-6);
  const last = recent[recent.length - 1];
  const gaps: number[] = [];
  for (let i = 1; i < recent.length; i++) {
    const gap = Math.round((dayStart(recent[i]) - dayStart(recent[i - 1])) / DAY_MS);
    if (gap > 0 && gap <= 120) gaps.push(gap);
  }
  if (gaps.length === 0) return null;
  const lastWeekday = new Date(last).getDay();
  const weekdaySteady =
    recent.length >= 3 &&
    recent.slice(-3).every((ms) => new Date(ms).getDay() === lastWeekday);
  let stepDays: number;
  let basis: ReleasePrediction["basis"];
  if (weekdaySteady) {
    const lastGap = gaps[gaps.length - 1];
    stepDays = lastGap >= 7 && lastGap % 7 === 0 ? lastGap : 7;
    basis = "weekday";
  } else {
    const avg = gaps.reduce((sum, value) => sum + value, 0) / gaps.length;
    stepDays = Math.max(1, Math.min(60, Math.round(avg)));
    basis = "interval";
  }
  const dueMs = dayStart(last) + stepDays * DAY_MS;
  const today = dayStart(todayMs);
  const overdueDays = dueMs < today ? Math.max(1, Math.round((today - dueMs) / DAY_MS)) : 0;
  return { sub, lastMs: last, dueMs, basis, stepDays, overdueDays };
}

export function releasePredictions(subs: readonly PodcastSubscription[], todayMs: number): ReleasePrediction[] {
  const out: ReleasePrediction[] = [];
  for (const sub of subs) {
    const pred = predictNextRelease(sub, todayMs);
    if (pred) out.push(pred);
  }
  out.sort((a, b) => a.dueMs - b.dueMs);
  return out;
}

export interface CalendarRelease {
  sub: PodcastSubscription;
  item: RssItem;
}

export interface CalendarMonth {
  year: number;
  monthIndex: number; // 0..11
  weekDays: string[];
  weeks: Array<Array<{ dayMs: number; inMonth: boolean; day: number }>>;
}

export function buildMonthGrid(year: number, monthIndex: number): CalendarMonth {
  const first = new Date(year, monthIndex, 1);
  const offset = (first.getDay() + 6) % 7; // Monday-first
  const daysInMonth = new Date(year, monthIndex + 1, 0).getDate();
  const totalCells = Math.ceil((offset + daysInMonth) / 7) * 7;
  const gridStart = dayStart(new Date(year, monthIndex, 1).getTime()) - offset * DAY_MS;
  const weeks: CalendarMonth["weeks"] = [];
  for (let row = 0; row < totalCells / 7; row++) {
    const cells: CalendarMonth["weeks"][number] = [];
    for (let col = 0; col < 7; col++) {
      const ms = gridStart + (row * 7 + col) * DAY_MS;
      const d = new Date(ms);
      cells.push({ dayMs: ms, inMonth: d.getMonth() === monthIndex, day: d.getDate() });
    }
    weeks.push(cells);
  }
  return { year, monthIndex, weekDays: ["一", "二", "三", "四", "五", "六", "日"], weeks };
}

export function releasesByDay(subs: readonly PodcastSubscription[]): Map<string, CalendarRelease[]> {
  const map = new Map<string, CalendarRelease[]>();
  for (const sub of subs) {
    for (const item of sub.items) {
      if (!item.pubDateMillis || !Number.isFinite(item.pubDateMillis)) continue;
      const key = dayKey(item.pubDateMillis);
      const list = map.get(key);
      if (list) list.push({ sub, item });
      else map.set(key, [{ sub, item }]);
    }
  }
  return map;
}

export function relativeDayLabel(targetMs: number, todayMs: number): string {
  const diff = Math.round((dayStart(targetMs) - dayStart(todayMs)) / DAY_MS);
  if (diff === 0) return "今天";
  if (diff === 1) return "明天";
  if (diff === 2) return "后天";
  const d = new Date(targetMs);
  return `${d.getMonth() + 1}月${d.getDate()}日`;
}

export function calendarDateTitle(targetMs: number, todayMs: number): string {
  const d = new Date(targetMs);
  const week = ["周日", "周一", "周二", "周三", "周四", "周五", "周六"][d.getDay()];
  const base = `${d.getMonth() + 1}月${d.getDate()}日 ${week}`;
  return dayStart(targetMs) === dayStart(todayMs) ? `今天 · ${base}` : base;
}

// ---------- Listening summary (real listening log only) ----------

export interface ListeningSummary {
  todaySec: number;
  monthSec: number;
  totalSec: number;
  finishedCount: number;
  distinctShows: number;
  topShow: { name: string; seconds: number } | null;
  streakDays: number;
}

export function summarizeListening(entries: readonly ListeningEntry[], finished: readonly ListeningEntry[], nowMs: number): ListeningSummary {
  const today = dayKey(nowMs);
  const month = monthKey(nowMs);
  let todaySec = 0;
  let monthSec = 0;
  let totalSec = 0;
  const shows = new Map<string, number>();
  const days = new Set<string>();
  for (const entry of entries) {
    if (!Number.isFinite(entry.seconds) || entry.seconds <= 0) continue;
    totalSec += entry.seconds;
    if (entry.date === today) todaySec += entry.seconds;
    if (entry.month === month) monthSec += entry.seconds;
    shows.set(entry.show, (shows.get(entry.show) ?? 0) + entry.seconds);
    if (entry.date) days.add(entry.date);
  }
  let topShow: ListeningSummary["topShow"] = null;
  for (const [name, seconds] of shows) {
    if (!topShow || seconds > topShow.seconds) topShow = { name, seconds };
  }
  // Streak: consecutive days ending today; if today has no entry yet, allow the streak to end yesterday.
  let streakDays = 0;
  let cursor = dayStart(nowMs);
  if (!days.has(dayKey(cursor))) cursor -= DAY_MS;
  while (days.has(dayKey(cursor))) {
    streakDays++;
    cursor -= DAY_MS;
  }
  const finishedCount = finished.filter((entry) => entry.month === month).length;
  return {
    todaySec,
    monthSec,
    totalSec,
    finishedCount,
    distinctShows: shows.size,
    topShow,
    streakDays,
  };
}

// ---------- Music provider availability ----------

export interface MusicAvailability {
  available: boolean;
  providerId: string | null;
  pluginNames: string[];
  reason: "ok" | "no-plugin" | "unavailable";
}

/**
 * A music page is only usable when a real media provider is installed (the bundled
 * mock provider is not a music plugin) and the host considers the media.home plugin active.
 */
export function musicAvailability(): MusicAvailability {
  const provider = activeMediaProvider();
  const pluginNames = mediaHomePlugins().map((plugin) => plugin.manifest.name);
  const realProvider = Boolean(provider && provider.id !== "mock" && provider.available());
  if (realProvider) {
    return { available: true, providerId: provider!.id, pluginNames, reason: "ok" };
  }
  const enabledMusicPlugin = plugins().some((plugin) => plugin.enabled && plugin.manifest.provides.includes("media.home"));
  if (!enabledMusicPlugin) {
    return { available: false, providerId: provider?.id ?? null, pluginNames, reason: "no-plugin" };
  }
  return {
    available: false,
    providerId: provider?.id ?? null,
    pluginNames,
    reason: mediaHomeAvailable() ? "unavailable" : "unavailable",
  };
}

// ---------- Detail route selection shared with sibling Android streams ----------

// Home screens open the library-owned Show/Episode detail pages, which read their own
// selection state; delegate instead of keeping a second, disconnected selection signal.
export function openPodcastShow(subscriptionId: string): void {
  void ensureLibraryBoot();
  openLibraryShow(subscriptionId);
}

export function openPodcastEpisode(subscriptionId: string, guid: string): void {
  void ensureLibraryBoot();
  openLibraryEpisode(subscriptionId, guid);
}

/**
 * Play a podcast episode from a home/search/calendar row through the library player
 * path so saved progress resumes and listening history/favorites stay in sync.
 */
export function playPodcastEpisode(
  sub: PodcastSubscription,
  item: RssItem,
  opts: PlayEpisodeOptions = {},
): boolean {
  void ensureLibraryBoot();
  const ref: LibraryEpisodeRef = { key: libraryEpisodeKey(sub.id, item.guid), sub, item };
  return playLibraryEpisodeRef(ref, opts);
}

// ---------- Search history (persisted under its own key) ----------

const RECENT_SEARCH_KEY = "myt.nsh.android.search.recent";
const RECENT_MAX = 8;
export const recentSearches = signal<string[]>([]);
let recentLoaded = false;
let recentLoading = false;

export function ensureRecentSearches(): void {
  if (recentLoaded || recentLoading) return;
  recentLoading = true;
  void Storage.getItem(RECENT_SEARCH_KEY)
    .then((raw) => {
      if (!raw) return;
      const parsed = JSON.parse(raw);
      if (!Array.isArray(parsed)) return;
      const clean = parsed.filter((v): v is string => typeof v === "string" && v.trim().length > 0).slice(0, RECENT_MAX);
      if (clean.length > 0) {
        // Merge with anything the user already typed this session.
        const merged: string[] = [];
        for (const term of [...recentSearches(), ...clean]) {
          if (!merged.includes(term)) merged.push(term);
        }
        recentSearches.set(merged.slice(0, RECENT_MAX));
      }
    })
    .catch(() => {
      /* storage unavailable: keep in-memory */
    })
    .finally(() => {
      recentLoaded = true;
      recentLoading = false;
    });
}

function persistRecent(terms: string[]): void {
  try {
    void Storage.setItem(RECENT_SEARCH_KEY, JSON.stringify(terms)).catch(() => {});
  } catch {
    /* ignore */
  }
}

export function addRecentSearch(raw: string): void {
  const term = raw.trim();
  if (!term) return;
  const next = [term, ...recentSearches().filter((v) => v !== term)].slice(0, RECENT_MAX);
  recentSearches.set(next);
  persistRecent(next);
}

export function removeRecentSearch(term: string): void {
  const next = recentSearches().filter((v) => v !== term);
  recentSearches.set(next);
  persistRecent(next);
}

export function suggestedSearchTerms(limit = 8): string[] {
  const seeds = ["新闻", "音乐", "谈话", "体育", "文化", "生活", "历史", "科技", "爵士", "播客", "古典", "少儿"];
  const recent = new Set(recentSearches());
  const out: string[] = [];
  for (const term of seeds) {
    if (recent.has(term)) continue;
    out.push(term);
    if (out.length >= limit) break;
  }
  return out;
}
