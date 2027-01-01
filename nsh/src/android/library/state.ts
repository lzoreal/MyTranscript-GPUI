// Android library domain adapter: episode selection/actions, local progress/history,
// favorites, inbox state, bookmarks/notes, downloads and local files.
// Shared state stays in src/store; only data the shared store has no model for lives here.

import { Clipboard, Storage, signal } from "nsh";
import { mkdir, readFile, unlink, writeFile } from "fs/promises";
import { stripHtml, type PodcastSubscription, type RssItem } from "../../content/podcast";
import { showToast, type PlaybackState, type Track } from "../../store";
import {
  enqueueTrack,
  episodeToTrack,
  flushPersistence,
  openScreen,
  playEpisode,
  playback,
  podcastSubscriptions,
  seekTo,
  startTrack,
  track,
} from "../../store";
import { history as radioHistory } from "../../store";
import { shareText as nativeShareText } from "../../platform/android";
import {
  hostAvailable,
  networkStatus,
  normalizeNetworkStatus,
  type AndroidNetworkKind,
  type AndroidNetworkStatus,
} from "../../platform/android";
import { listeningLog } from "../../study/listening_store";
import { currentEpisodeId } from "../../ai/state";
import {
  addUnifiedNote,
  allBookmarks as allUnifiedBookmarks,
  allNotes as allUnifiedNotes,
  ensureNotesBoot,
  episodeNoteView,
  libraryBookmarkView,
  registerNotesChangeListener,
  removeUnifiedBookmark,
  removeUnifiedNote,
  updateUnifiedNoteBody,
  upsertUnifiedBookmark,
} from "../transcript/transcriptState";

export const LIBRARY_STATE_KEY = "mt.nsh.android.library.v1";
export const DOWNLOAD_DIR = "library-downloads";
export const LOCAL_FILE_DIR = "library-files";

export interface EpisodeRef {
  key: string;
  sub: PodcastSubscription;
  item: RssItem;
}

export function episodeKey(subId: string, guid: string): string {
  return `${subId}|${guid}`;
}

export function parseEpisodeKey(key: string): { subId: string; guid: string } | null {
  const i = key.indexOf("|");
  if (i <= 0 || i >= key.length - 1) return null;
  return { subId: key.slice(0, i), guid: key.slice(i + 1) };
}

export function allEpisodeRefs(subs: PodcastSubscription[] = podcastSubscriptions()): EpisodeRef[] {
  const out: EpisodeRef[] = [];
  for (const sub of subs) {
    for (const item of sub.items) out.push({ key: episodeKey(sub.id, item.guid), sub, item });
  }
  return out;
}

export function findEpisodeRef(
  subId: string,
  guid: string,
  subs: PodcastSubscription[] = podcastSubscriptions(),
): EpisodeRef | null {
  const sub = subs.find((s) => s.id === subId);
  if (!sub) return null;
  const item = sub.items.find((it) => it.guid === guid);
  if (!item) return null;
  return { key: episodeKey(subId, guid), sub, item };
}

export function findEpisodeByKey(key: string, subs: PodcastSubscription[] = podcastSubscriptions()): EpisodeRef | null {
  const parsed = parseEpisodeKey(key);
  if (!parsed) return null;
  return findEpisodeRef(parsed.subId, parsed.guid, subs);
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

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return "0 B";
  if (bytes < 1024) return `${Math.round(bytes)} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
  return `${(bytes / 1024 / 1024 / 1024).toFixed(2)} GB`;
}

export function formatDate(ms: number | null | undefined): string {
  if (!ms || !Number.isFinite(ms)) return "";
  const d = new Date(ms);
  if (Number.isNaN(d.getTime())) return "";
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

export function formatDateTime(ms: number | null | undefined): string {
  if (!ms || !Number.isFinite(ms)) return "";
  const d = new Date(ms);
  if (Number.isNaN(d.getTime())) return "";
  return `${d.getMonth() + 1}月${d.getDate()}日 ${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;
}

export function plainDescription(html: string): string {
  if (!html) return "";
  return stripHtml(html).replace(/\s+/g, " ").trim();
}

export function showTone(id: string): string {
  let h = 0;
  for (let i = 0; i < id.length; i++) h = (h * 33 + id.charCodeAt(i)) % 360;
  return `hsl(${h}, 38%, 38%)`;
}

// ---------- Navigation selection (screens take no params) ----------

export const selectedShowId = signal<string | null>(null);
export const selectedEpisode = signal<{ subId: string; guid: string } | null>(null);

export function openShow(subId: string): void {
  selectedShowId.set(subId);
  openScreen("android-show");
}

export function openEpisode(subId: string, guid: string): void {
  selectedEpisode.set({ subId, guid });
  openScreen("android-episode");
}

// ---------- Saved episodes ----------

export interface SavedEpisode {
  subId: string;
  guid: string;
  title: string;
  show: string;
  artwork: string;
  durationSec: number;
  savedAt: number;
}

export const episodeFavorites = signal<SavedEpisode[]>([]);

export function isEpisodeFavorite(subId: string, guid: string): boolean {
  const key = episodeKey(subId, guid);
  return episodeFavorites().some((f) => episodeKey(f.subId, f.guid) === key);
}

export function toggleEpisodeFavorite(ref: EpisodeRef): void {
  const key = ref.key;
  const list = episodeFavorites();
  if (list.some((f) => episodeKey(f.subId, f.guid) === key)) {
    episodeFavorites.set(list.filter((f) => episodeKey(f.subId, f.guid) !== key));
    showToast("已取消收藏");
  } else {
    const next: SavedEpisode = {
      subId: ref.sub.id,
      guid: ref.item.guid,
      title: ref.item.title,
      show: ref.sub.title,
      artwork: ref.item.imageUrl || ref.sub.imageUrl || "",
      durationSec: ref.item.durationSec || 0,
      savedAt: Date.now(),
    };
    episodeFavorites.set([next, ...list]);
    showToast("已收藏");
  }
  persistSoon();
}

export function removeEpisodeFavorite(subId: string, guid: string): void {
  const key = episodeKey(subId, guid);
  episodeFavorites.set(episodeFavorites().filter((f) => episodeKey(f.subId, f.guid) !== key));
  persistSoon();
}

// ---------- Playback progress & history ----------

export interface PlaybackRecord {
  key: string;
  subId: string;
  guid: string;
  show: string;
  title: string;
  artwork: string;
  positionSec: number;
  durationSec: number;
  finished: boolean;
  updatedAt: number;
}

const records: Record<string, PlaybackRecord> = {};
export const historyVersion = signal(0);
export const dismissedHistory = signal<Record<string, number>>({});
let historyNotifyAt = 0;

export function progressFor(subId: string, guid: string): PlaybackRecord | null {
  historyVersion();
  return records[episodeKey(subId, guid)] ?? null;
}

export function progressForKey(key: string): PlaybackRecord | null {
  historyVersion();
  return records[key] ?? null;
}

export function localHistoryEntries(): PlaybackRecord[] {
  historyVersion();
  return Object.values(records).sort((a, b) => b.updatedAt - a.updatedAt);
}

/** Public copy of local playback progress records, for backup/sync snapshots. */
export function exportPlaybackRecords(): PlaybackRecord[] {
  historyVersion();
  return Object.values(records)
    .sort((a, b) => a.key.localeCompare(b.key))
    .map((r) => ({ ...r }));
}

function sanitizePlaybackRecord(raw: PlaybackRecord): PlaybackRecord | null {
  if (!raw || typeof raw !== "object") return null;
  if (typeof raw.subId !== "string" || raw.subId.trim().length === 0) return null;
  if (typeof raw.guid !== "string" || raw.guid.trim().length === 0) return null;
  const subId = raw.subId;
  const guid = raw.guid;
  const key = episodeKey(subId, guid);
  const num = (value: unknown, fallback = 0): number => {
    const n = Number(value);
    return Number.isFinite(n) && n >= 0 ? n : fallback;
  };
  return {
    key,
    subId,
    guid,
    show: typeof raw.show === "string" ? raw.show : "",
    title: typeof raw.title === "string" && raw.title ? raw.title : "未命名单集",
    artwork: typeof raw.artwork === "string" ? raw.artwork : "",
    positionSec: num(raw.positionSec),
    durationSec: num(raw.durationSec),
    finished: Boolean(raw.finished),
    updatedAt: num(raw.updatedAt),
  };
}

function playbackProgressRank(record: PlaybackRecord): number {
  return record.finished ? Number.MAX_SAFE_INTEGER : Math.max(0, record.positionSec);
}

/**
 * Merges restored playback records into local progress without clearing local-only records.
 * Matching keys keep the larger progress (finished wins); ties go to the newer updatedAt.
 * Returns how many local records were added or updated.
 */
export function restorePlaybackRecords(incoming: readonly PlaybackRecord[]): number {
  if (!Array.isArray(incoming) || incoming.length === 0) return 0;
  historyVersion();
  let applied = 0;
  const nextDismissed = { ...dismissedHistory() };
  let dismissedChanged = false;
  // Merge into a working copy first so invalid input never leaves partial writes on failure.
  const next: Record<string, PlaybackRecord> = { ...records };
  for (const raw of incoming) {
    const rec = sanitizePlaybackRecord(raw);
    if (!rec) continue;
    const prev = next[rec.key];
    const take =
      !prev ||
      playbackProgressRank(rec) > playbackProgressRank(prev) ||
      (playbackProgressRank(rec) === playbackProgressRank(prev) && rec.updatedAt >= prev.updatedAt);
    if (!take) continue;
    next[rec.key] = rec;
    applied++;
    if (nextDismissed[rec.key]) {
      delete nextDismissed[rec.key];
      dismissedChanged = true;
    }
  }
  if (applied === 0) return 0;
  for (const key of Object.keys(records)) delete records[key];
  for (const [key, rec] of Object.entries(next)) records[key] = rec;
  if (dismissedChanged) dismissedHistory.set(nextDismissed);
  historyVersion.update((v) => v + 1);
  persistSoon(50);
  return applied;
}

export interface HistoryEntry {
  key: string;
  subId: string;
  guid: string;
  title: string;
  show: string;
  artwork: string;
  positionSec: number;
  durationSec: number;
  finished: boolean;
  updatedAt: number;
  listenedSeconds: number;
  dateLabel: string;
  source: "local" | "log";
}

function parseTrackEpisodeId(id: string): { subId: string; guid: string } | null {
  if (!id.startsWith("episode:")) return null;
  const rest = id.slice("episode:".length);
  const i = rest.indexOf(":");
  if (i <= 0 || i >= rest.length - 1) return null;
  return { subId: rest.slice(0, i), guid: rest.slice(i + 1) };
}

/** Local records mixed with the aggregated listening log (older playback from outside library). */
export function historyTimeline(): HistoryEntry[] {
  historyVersion();
  const dismissed = dismissedHistory();
  const log = listeningLog();
  const out: HistoryEntry[] = Object.values(records)
    .filter((r) => !dismissed[r.key])
    .map((r) => ({
      key: r.key,
      subId: r.subId,
      guid: r.guid,
      title: r.title,
      show: r.show,
      artwork: r.artwork,
      positionSec: r.positionSec,
      durationSec: r.durationSec,
      finished: r.finished,
      updatedAt: r.updatedAt,
      listenedSeconds: r.positionSec,
      dateLabel: formatDate(r.updatedAt),
      source: "local" as const,
    }));
  const seen = new Set(out.map((e) => e.key));
  const finishedIds = new Set(log.finished.map((e) => e.episodeId));
  for (const entry of [...log.entries, ...log.finished]) {
    const parsed = parseTrackEpisodeId(entry.episodeId);
    if (!parsed) continue;
    const key = episodeKey(parsed.subId, parsed.guid);
    if (seen.has(key) || dismissed[key]) continue;
    seen.add(key);
    const ts = Date.parse(`${entry.date || `${entry.month}-01`}T12:00:00`);
    out.push({
      key,
      subId: parsed.subId,
      guid: parsed.guid,
      title: entry.title,
      show: entry.show,
      artwork: "",
      positionSec: 0,
      durationSec: 0,
      finished: finishedIds.has(entry.episodeId),
      updatedAt: Number.isFinite(ts) ? ts : Date.now(),
      listenedSeconds: entry.seconds,
      dateLabel: entry.date || entry.month,
      source: "log",
    });
  }
  return out.sort((a, b) => b.updatedAt - a.updatedAt);
}

export function removeHistoryEntry(entry: HistoryEntry): void {
  delete records[entry.key];
  dismissedHistory.set({ ...dismissedHistory(), [entry.key]: Date.now() });
  historyVersion.update((v) => v + 1);
  persistSoon();
}

export function clearHistory(): void {
  const ids: Record<string, number> = { ...dismissedHistory() };
  for (const r of Object.values(records)) ids[r.key] = Date.now();
  for (const e of historyTimeline()) ids[e.key] = Date.now();
  for (const key of Object.keys(records)) delete records[key];
  dismissedHistory.set(ids);
  historyVersion.update((v) => v + 1);
  persistSoon();
}

export function clearRadioHistory(): void {
  radioHistory.set([]);
  void flushPersistence();
}

export function removeRadioHistory(stationId: string): void {
  radioHistory.set(radioHistory().filter((id) => id !== stationId));
  void flushPersistence();
}

function snapshotPlayback(): void {
  const t = track();
  const pb = playback();
  if (!t || t.kind !== "podcast" || !t.podcastId || !t.episodeGuid) return;
  if (pb.status !== "playing" && pb.status !== "paused" && pb.status !== "ended") return;
  const key = episodeKey(t.podcastId, t.episodeGuid);
  const prev = records[key];
  const duration = Number.isFinite(pb.duration) && pb.duration > 0 ? pb.duration : t.durationSec || prev?.durationSec || 0;
  const pos = pb.status === "ended" ? duration : Math.max(0, pb.current);
  const finished = pb.status === "ended" || (duration > 0 && (pos >= duration - 5 || pos / duration >= 0.97));
  if (prev && prev.finished && !finished && pos > 1 && pos < Math.max(0, prev.positionSec - 2)) {
    // Replaying from the start after finishing: allow a fresh unfinished record.
  }
  const sub = podcastSubscriptions().find((s) => s.id === t.podcastId);
  const changed =
    !prev ||
    Math.abs(prev.positionSec - pos) >= 0.5 ||
    prev.finished !== finished ||
    prev.durationSec !== Math.round(duration) ||
    prev.title !== t.title;
  if (!changed) return;
  records[key] = {
    key,
    subId: t.podcastId,
    guid: t.episodeGuid,
    show: sub?.title ?? prev?.show ?? t.subtitle ?? "",
    title: t.title || prev?.title || "未命名单集",
    artwork: t.artwork ?? prev?.artwork ?? "",
    positionSec: finished ? duration || pos : pos,
    durationSec: Math.round(duration),
    finished,
    updatedAt: Date.now(),
  };
  if (dismissedHistory()[key]) {
    const next = { ...dismissedHistory() };
    delete next[key];
    dismissedHistory.set(next);
  }
  const now = Date.now();
  if (now - historyNotifyAt >= 900) {
    historyNotifyAt = now;
    historyVersion.update((v) => v + 1);
  }
  persistSoon(1800);
}

let observerStarted = false;

function startPlaybackObserver(): void {
  if (observerStarted) return;
  observerStarted = true;
  setInterval(snapshotPlayback, 1000);
}

export function markEpisodeStarted(ref: EpisodeRef): void {
  const prev = records[ref.key];
  const now = Date.now();
  records[ref.key] = {
    key: ref.key,
    subId: ref.sub.id,
    guid: ref.item.guid,
    show: ref.sub.title,
    title: ref.item.title,
    artwork: ref.item.imageUrl || ref.sub.imageUrl || "",
    positionSec: prev?.finished ? 0 : prev?.positionSec ?? 0,
    durationSec: Math.round(ref.item.durationSec || prev?.durationSec || 0),
    finished: false,
    updatedAt: now,
  };
  historyVersion.update((v) => v + 1);
  persistSoon(400);
}

export interface PlayEpisodeOptions {
  openPlayer?: boolean;
  startAt?: number;
  /** Skip resume-from-saved-progress (used by "重新播放"). */
  fromStart?: boolean;
}

export function playEpisodeRef(ref: EpisodeRef, opts: PlayEpisodeOptions = {}): boolean {
  if (!ref.item.audioUrl && !ref.item.videoUrl) {
    showToast("该单集没有可播放的音频");
    return false;
  }
  const saved = progressForKey(ref.key);
  const started = playEpisode(ref.sub.id, ref.item.guid, { openPlayer: opts.openPlayer ?? true });
  if (!started) {
    showToast("播放失败");
    return false;
  }
  markEpisodeStarted(ref);
  const target =
    opts.startAt !== undefined
      ? opts.startAt
      : opts.fromStart
        ? 0
        : saved && !saved.finished && saved.positionSec > 2
          ? saved.positionSec
          : 0;
  if (target > 0) {
    // activePlayer exists synchronously after playEpisode; seekTo clamps to the known duration.
    const targetTrackId = `episode:${ref.sub.id}:${ref.item.guid}`;
    seekTo(target);
    if (!ref.item.durationSec) {
      // Duration was unknown at start; retry once metadata/initial events report a duration.
      setTimeout(() => {
        if (track()?.id === targetTrackId) seekTo(target);
      }, 800);
    }
  }
  return true;
}

export function enqueueEpisode(ref: EpisodeRef): void {
  const t = episodeToTrack(ref.sub, ref.item);
  if (!t) {
    showToast("该单集没有可播放的音频");
    return;
  }
  enqueueTrack(t);
  showToast("已加入队列");
}

export async function shareEpisode(ref: EpisodeRef): Promise<void> {
  const url = ref.item.link || ref.sub.htmlUrl || ref.sub.feedUrl;
  const text = `${ref.item.title} — ${ref.sub.title}${url ? `\n${url}` : ""}`;
  const res = await nativeShareText(text, ref.item.title);
  if (res === "chooser") showToast("已打开分享");
  else if (res === "clipboard") showToast("已复制分享文本");
  else showToast("无法分享");
}

export async function shareShow(sub: PodcastSubscription): Promise<void> {
  const url = sub.htmlUrl || sub.link || sub.feedUrl;
  const text = `${sub.title}${url ? `\n${url}` : ""}`;
  const res = await nativeShareText(text, sub.title);
  if (res === "chooser") showToast("已打开分享");
  else if (res === "clipboard") showToast("已复制分享文本");
  else showToast("无法分享");
}

export async function copyToClipboard(label: string, text: string): Promise<void> {
  try {
    const result = await Clipboard.writeText(text);
    if (result === "failed") showToast(`${label}复制失败`);
    else showToast(`已复制${label}`);
  } catch {
    showToast(`${label}复制失败`);
  }
}

// ---------- Inbox ----------

export interface InboxState {
  auto: boolean;
  read: Record<string, number>;
  removed: Record<string, number>;
}

export const inboxState = signal<InboxState>({ auto: true, read: {}, removed: {} });

export function setInboxAuto(on: boolean): void {
  inboxState.set({ ...inboxState(), auto: on });
  persistSoon();
}

export interface InboxItem {
  ref: EpisodeRef;
  unread: boolean;
}

/** Latest episode of each subscription (newest first), skipping removed entries. */
export function inboxItems(): InboxItem[] {
  const st = inboxState();
  if (!st.auto) return [];
  const out: InboxItem[] = [];
  for (const sub of podcastSubscriptions()) {
    const latest = sub.items.find((it) => Boolean(it.audioUrl || it.videoUrl)) ?? sub.items[0];
    if (!latest) continue;
    const key = episodeKey(sub.id, latest.guid);
    if (st.removed[key]) continue;
    const item: EpisodeRef = { key, sub, item: latest };
    out.push({ ref: item, unread: !st.read[key] });
  }
  return out;
}

export function markInboxRead(key: string, read: boolean): void {
  const st = inboxState();
  const nextRead = { ...st.read };
  if (read) nextRead[key] = Date.now();
  else delete nextRead[key];
  inboxState.set({ ...st, read: nextRead });
  persistSoon();
}

export function markInboxMany(keys: string[], read: boolean): void {
  const st = inboxState();
  const nextRead = { ...st.read };
  for (const key of keys) {
    if (read) nextRead[key] = Date.now();
    else delete nextRead[key];
  }
  inboxState.set({ ...st, read: nextRead });
  persistSoon();
}

export function removeInboxItem(key: string): void {
  const st = inboxState();
  inboxState.set({ ...st, removed: { ...st.removed, [key]: Date.now() } });
  persistSoon();
}

export function restoreInboxRemoved(): void {
  const st = inboxState();
  inboxState.set({ ...st, removed: {} });
  persistSoon();
}

// ---------- Bookmarks & notes ----------

export interface BookmarkRecord {
  id: string;
  episodeId: string;
  episodeTitle: string;
  show: string;
  subId: string;
  guid: string;
  startSec: number;
  endSec: number;
  text: string;
  zh: string;
  createdAt: number;
}

export const bookmarks = libraryBookmarkView;

export function isBookmarked(episodeId: string, startSec: number, text: string): boolean {
  return allUnifiedBookmarks().some(
    (b) => b.episodeId === episodeId && Math.abs(b.startSec - startSec) < 0.05 && b.quote === text,
  );
}

export function toggleBookmark(input: Omit<BookmarkRecord, "id" | "createdAt">): boolean {
  const existing = allUnifiedBookmarks().find(
    (b) => b.episodeId === input.episodeId && Math.abs(b.startSec - input.startSec) < 0.05 && b.quote === input.text,
  );
  if (existing) {
    removeUnifiedBookmark(existing.id);
    persistSoon();
    return false;
  }
  const now = Date.now();
  const id = `bm-${now.toString(36)}-${Math.floor(Math.random() * 1e6).toString(36)}`;
  upsertUnifiedBookmark({
    id,
    episodeId: input.episodeId,
    subId: input.subId,
    guid: input.guid,
    episodeTitle: input.episodeTitle,
    show: input.show,
    startSec: input.startSec,
    endSec: input.endSec,
    quote: input.text,
    zh: input.zh,
    source: "",
    title: "",
    createdAt: now,
    origin: "library",
  });
  persistSoon();
  return true;
}

export function removeBookmark(id: string): void {
  removeUnifiedBookmark(id);
  persistSoon();
}

export interface EpisodeNote {
  id: string;
  episodeId: string;
  subId: string;
  guid: string;
  episodeTitle: string;
  show: string;
  body: string;
  createdAt: number;
}

export const episodeNotes: import("../transcript/transcriptState").CompatSignal<EpisodeNote[]> = episodeNoteView;

export function addEpisodeNote(input: Omit<EpisodeNote, "id" | "createdAt">): EpisodeNote | null {
  const body = input.body.trim();
  if (!body) return null;
  const now = Date.now();
  const id = `note-${now.toString(36)}-${Math.floor(Math.random() * 1e6).toString(36)}`;
  const note: EpisodeNote = {
    id,
    episodeId: input.episodeId,
    subId: input.subId,
    guid: input.guid,
    episodeTitle: input.episodeTitle,
    show: input.show,
    body,
    createdAt: now,
  };
  addUnifiedNote({
    id,
    episodeId: note.episodeId,
    subId: note.subId,
    guid: note.guid,
    episodeTitle: note.episodeTitle,
    show: note.show,
    kind: "episode",
    title: "",
    body,
    quote: "",
    source: "",
    startSec: 0,
    createdAt: now,
    updatedAt: now,
    origin: "library",
  });
  persistSoon();
  return note;
}

export function updateEpisodeNote(id: string, body: string): void {
  updateUnifiedNoteBody(id, body);
  persistSoon();
}

export function removeEpisodeNote(id: string): void {
  removeUnifiedNote(id);
  persistSoon();
}

export function notesForEpisode(episodeId: string): EpisodeNote[] {
  return allUnifiedNotes()
    .filter((n) => n.episodeId === episodeId)
    .map((n) => ({
      id: n.id,
      episodeId: n.episodeId,
      subId: n.subId,
      guid: n.guid,
      episodeTitle: n.episodeTitle,
      show: n.show,
      body: n.body,
      createdAt: n.createdAt,
    }));
}

// ---------- Downloads ----------

export type DownloadStatus = "downloading" | "paused" | "done" | "error";

export interface DownloadRecord {
  key: string;
  subId: string;
  guid: string;
  title: string;
  show: string;
  artwork: string;
  audioUrl: string;
  durationSec: number;
  status: DownloadStatus;
  received: number;
  total: number;
  bytes: number;
  path: string;
  error: string;
  includeTranscript: boolean;
  transcriptSaved: boolean;
  createdAt: number;
  updatedAt: number;
}

export interface DownloadPrefs {
  includeTranscript: boolean;
  wifiOnly: boolean;
}

export const downloads = signal<DownloadRecord[]>([]);
export const downloadPrefs = signal<DownloadPrefs>({ includeTranscript: false, wifiOnly: false });

const activeDownloads = new Map<string, { ctrl: AbortController; paused: boolean }>();
const partialChunks = new Map<string, Uint8Array[]>();

export function updateDownloadPrefs(patch: Partial<DownloadPrefs>): void {
  downloadPrefs.set({ ...downloadPrefs(), ...patch });
  persistSoon();
}

export function downloadFor(subId: string, guid: string): DownloadRecord | null {
  const key = episodeKey(subId, guid);
  return downloads().find((d) => d.key === key) ?? null;
}

export function completedDownloads(): DownloadRecord[] {
  return downloads().filter((d) => d.status === "done");
}

export function downloadedBytes(): number {
  return completedDownloads().reduce((sum, d) => sum + (d.bytes || 0), 0);
}

function patchDownload(key: string, patch: Partial<DownloadRecord>): void {
  downloads.set(downloads().map((d) => (d.key === key ? { ...d, ...patch, updatedAt: Date.now() } : d)));
}

const UNKNOWN_NETWORK_STATUS: AndroidNetworkStatus = { kind: "unknown", metered: false, validated: false, vpn: false };

/** Latest network snapshot seen by the downloads guard (and shown on the downloads page). */
export const currentNetwork = signal<AndroidNetworkStatus>({ ...UNKNOWN_NETWORK_STATUS });

export type DownloadNetworkDecision =
  | { allow: true; kind: AndroidNetworkKind }
  | {
      allow: false;
      kind: AndroidNetworkKind;
      reason: "cellular" | "metered" | "other" | "unknown";
      /** User-facing toast. */
      message: string;
      /** Short text stored on the failed download record. */
      recordError: string;
    };

function navigatorNetworkStatus(): AndroidNetworkStatus {
  let type: unknown;
  try {
    type = (globalThis as any).navigator?.connection?.type;
  } catch {
    type = undefined;
  }
  if (type === "wifi" || type === "ethernet") return { kind: "wifi", metered: false, validated: true, vpn: false };
  if (type === "cellular") return { kind: "cellular", metered: true, validated: true, vpn: false };
  return { ...UNKNOWN_NETWORK_STATUS };
}

/**
 * Wi-Fi-only policy: Wi-Fi (and ethernet, which the host folds into wifi) is allowed unless the
 * link is metered; cellular, other transports (Bluetooth/VPN-only) and metered Wi-Fi are rejected;
 * a truly unknown network keeps the conservative cancel.
 */
export function evaluateDownloadNetwork(wifiOnly: boolean, status: AndroidNetworkStatus): DownloadNetworkDecision {
  const kind = status.kind;
  if (!wifiOnly) return { allow: true, kind };
  if (kind === "wifi" && !status.metered) return { allow: true, kind };
  if (kind === "wifi") {
    return {
      allow: false,
      kind,
      reason: "metered",
      message: "当前 Wi-Fi 按流量计费，仅 Wi-Fi 下载已取消",
      recordError: "当前网络按流量计费",
    };
  }
  if (kind === "cellular") {
    return {
      allow: false,
      kind,
      reason: "cellular",
      message: "仅 Wi-Fi 下载已开启，当前为移动网络",
      recordError: "当前为移动网络",
    };
  }
  if (kind === "other") {
    return {
      allow: false,
      kind,
      reason: "other",
      message: "仅 Wi-Fi 下载已开启，当前不是 Wi-Fi 网络",
      recordError: "当前不是 Wi-Fi 网络",
    };
  }
  return {
    allow: false,
    kind: "unknown",
    reason: "unknown",
    message: "无法确认当前网络，已取消下载",
    recordError: "无法确认当前网络",
  };
}

export function networkKindLabel(kind: AndroidNetworkKind): string {
  switch (kind) {
    case "wifi":
      return "Wi-Fi";
    case "cellular":
      return "移动网络";
    case "other":
      return "其他网络";
    default:
      return "未知";
  }
}

export function downloadNetworkLabel(status: AndroidNetworkStatus): string {
  const label = networkKindLabel(status.kind);
  return status.kind === "wifi" && status.metered ? `${label}（按流量计费）` : label;
}

/** Hint shown under the Wi-Fi-only switch; empty when the restriction is off. */
export function downloadNetworkHint(prefs: DownloadPrefs, status: AndroidNetworkStatus): string {
  if (!prefs.wifiOnly) return "";
  const decision = evaluateDownloadNetwork(true, status);
  return decision.allow ? "仅 Wi-Fi 下载已开启，当前网络可下载" : decision.message;
}

type DownloadNetworkProbe = () => AndroidNetworkStatus | Promise<AndroidNetworkStatus>;
let networkProbeForTest: DownloadNetworkProbe | null = null;
const pendingNetworkChecks = new Set<string>();

/** Tests only: replaces the network source; pass null to restore the real host/navigator path. */
export function setDownloadNetworkProbeForTest(probe: DownloadNetworkProbe | null): void {
  networkProbeForTest = probe;
}

/** Tests only: clears the probe, cached snapshot and in-flight checks. */
export function resetDownloadNetworkForTest(): void {
  networkProbeForTest = null;
  pendingNetworkChecks.clear();
  currentNetwork.set({ ...UNKNOWN_NETWORK_STATUS });
}

/**
 * Resolves the current network once and records it in [currentNetwork]. On Android with the
 * native host this asks the host (ignoring the WebView's `navigator.connection`, which is usually
 * missing); sync sources (navigator/tests) call back immediately, the host calls back async.
 */
function resolveNetwork(callback: (status: AndroidNetworkStatus) => void): void {
  const accept = (raw: unknown) => {
    const status = normalizeNetworkStatus(raw);
    currentNetwork.set(status);
    callback(status);
  };
  if (networkProbeForTest) {
    try {
      const out = networkProbeForTest();
      if (out && typeof (out as Promise<AndroidNetworkStatus>).then === "function") {
        Promise.resolve(out).then(accept, () => accept(null));
      } else {
        accept(out);
      }
    } catch {
      accept(null);
    }
    return;
  }
  if (hostAvailable()) {
    void networkStatus().then(accept, () => accept(null));
    return;
  }
  accept(navigatorNetworkStatus());
}

/** Re-reads the current network (page entry, toggle, manual refresh); never throws. */
export async function refreshDownloadNetwork(): Promise<AndroidNetworkStatus> {
  return new Promise<AndroidNetworkStatus>((resolve) => {
    resolveNetwork((status) => resolve(status));
  });
}

function concatChunks(chunks: Uint8Array[]): Uint8Array {
  let total = 0;
  for (const c of chunks) total += c.length;
  const out = new Uint8Array(total);
  let at = 0;
  for (const c of chunks) {
    out.set(c, at);
    at += c.length;
  }
  return out;
}

async function saveTranscriptFor(record: DownloadRecord, item: RssItem | null): Promise<boolean> {
  try {
    await mkdir(DOWNLOAD_DIR, { recursive: true });
    const base = `${DOWNLOAD_DIR}/${encodeURIComponent(record.key)}.transcript.txt`;
    if (item?.transcriptUrl) {
      const res = await fetch(item.transcriptUrl);
      if (res.ok) {
        await writeFile(base, await res.text());
        return true;
      }
    }
    const doc = (await import("../../ai/state")).transcriptDoc();
    const meta = (await import("../../ai/state")).transcriptMeta();
    if (item && meta.title === item.title) {
      const { docText } = await import("../../transcript/export");
      await writeFile(base, docText(doc, { timestamps: true }));
      return true;
    }
  } catch {
    /* transcript extraction is best-effort; audio download succeeds regardless */
  }
  return false;
}

function updateProgressThrottled(key: string, received: number, total: number, lastAt: { t: number }): void {
  const now = Date.now();
  if (now - lastAt.t < 140 && total > 0 && received < total) return;
  lastAt.t = now;
  patchDownload(key, { received, total });
}

async function runDownload(record: DownloadRecord, resume: boolean): Promise<void> {
  const key = record.key;
  const ctrl = new AbortController();
  activeDownloads.set(key, { ctrl, paused: false });
  const existing = resume ? partialChunks.get(key) ?? [] : [];
  let received = existing.reduce((s, c) => s + c.length, 0);
  let chunks = existing;
  let total = record.total || 0;
  const lastAt = { t: 0 };
  try {
    const headers: Record<string, string> = {};
    if (received > 0) headers.Range = `bytes=${received}-`;
    const res = await fetch(record.audioUrl, { signal: ctrl.signal, headers });
    if (!res.ok && res.status !== 206) throw new Error(`HTTP ${res.status}`);
    if (res.status !== 206 && received > 0) {
      chunks = [];
      received = 0;
    }
    const len = Number(res.headers.get("content-length") || "0");
    if (len > 0) total = received + len;
    if (res.body && typeof (res.body as any).getReader === "function") {
      const reader = (res.body as any).getReader();
      for (;;) {
        const part = await reader.read();
        if (part.done) break;
        if (part.value) {
          const chunk = part.value instanceof Uint8Array ? part.value : new Uint8Array(part.value);
          chunks.push(chunk);
          received += chunk.length;
          partialChunks.set(key, chunks);
          updateProgressThrottled(key, received, total, lastAt);
        }
      }
    } else {
      const buf = new Uint8Array(await res.arrayBuffer());
      chunks.push(buf);
      received += buf.length;
      partialChunks.set(key, chunks);
      updateProgressThrottled(key, received, total, lastAt);
    }
    const active = activeDownloads.get(key);
    if (active?.paused) return;
    const bytes = chunks.length === 1 ? chunks[0] : concatChunks(chunks);
    await mkdir(DOWNLOAD_DIR, { recursive: true });
    const path = `${DOWNLOAD_DIR}/${encodeURIComponent(key)}.audio`;
    await writeFile(path, bytes);
    const ref = findEpisodeByKey(key);
    const includeTranscript = record.includeTranscript;
    let transcriptSaved = false;
    if (includeTranscript) transcriptSaved = await saveTranscriptFor(record, ref?.item ?? null);
    partialChunks.delete(key);
    activeDownloads.delete(key);
    patchDownload(key, {
      status: "done",
      received: bytes.length,
      total: bytes.length,
      bytes: bytes.length,
      path,
      error: "",
      transcriptSaved,
    });
    persistSoon(50);
  } catch (err: any) {
    const active = activeDownloads.get(key);
    if (active?.paused || err?.name === "AbortError") return;
    activeDownloads.delete(key);
    partialChunks.delete(key);
    patchDownload(key, {
      status: "error",
      received: 0,
      bytes: 0,
      error: err instanceof Error ? err.message : "下载失败",
    });
    persistSoon(50);
  }
}

function rejectForNetwork(ref: EpisodeRef, url: string, decision: Extract<DownloadNetworkDecision, { allow: false }>): void {
  showToast(decision.message);
  if (decision.reason !== "unknown") return;
  const prefs = downloadPrefs();
  const key = ref.key;
  const now = Date.now();
  const next: DownloadRecord = {
    key,
    subId: ref.sub.id,
    guid: ref.item.guid,
    title: ref.item.title,
    show: ref.sub.title,
    artwork: ref.item.imageUrl || ref.sub.imageUrl || "",
    audioUrl: url,
    durationSec: ref.item.durationSec || 0,
    status: "error",
    received: 0,
    total: 0,
    bytes: 0,
    path: "",
    error: decision.recordError,
    includeTranscript: prefs.includeTranscript,
    transcriptSaved: false,
    createdAt: now,
    updatedAt: now,
  };
  downloads.set([next, ...downloads().filter((d) => d.key !== key)]);
  persistSoon(50);
}

function beginDownload(ref: EpisodeRef, url: string, prefs: DownloadPrefs): void {
  const existing = downloadFor(ref.sub.id, ref.item.guid);
  if (existing?.status === "downloading") {
    showToast("正在下载这一集");
    return;
  }
  const now = Date.now();
  const record: DownloadRecord = {
    key: ref.key,
    subId: ref.sub.id,
    guid: ref.item.guid,
    title: ref.item.title,
    show: ref.sub.title,
    artwork: ref.item.imageUrl || ref.sub.imageUrl || "",
    audioUrl: url,
    durationSec: ref.item.durationSec || 0,
    status: "downloading",
    received: 0,
    total: 0,
    bytes: 0,
    path: "",
    error: "",
    includeTranscript: prefs.includeTranscript,
    transcriptSaved: false,
    createdAt: existing?.createdAt ?? now,
    updatedAt: now,
  };
  partialChunks.delete(ref.key);
  downloads.set([record, ...downloads().filter((d) => d.key !== ref.key)]);
  persistSoon(50);
  showToast("开始下载");
  void runDownload(record, false);
}

export function startDownload(ref: EpisodeRef): void {
  const url = ref.item.audioUrl || ref.item.videoUrl || "";
  if (!url) {
    showToast("该集没有可下载的音频或视频地址");
    return;
  }
  const prefs = downloadPrefs();
  if (!prefs.wifiOnly) {
    beginDownload(ref, url, prefs);
    return;
  }
  if (pendingNetworkChecks.has(ref.key)) return;
  pendingNetworkChecks.add(ref.key);
  resolveNetwork((status) => {
    pendingNetworkChecks.delete(ref.key);
    const decision = evaluateDownloadNetwork(true, status);
    if (!decision.allow) {
      rejectForNetwork(ref, url, decision);
      return;
    }
    beginDownload(ref, url, downloadPrefs());
  });
}

export function pauseDownload(key: string): void {
  const active = activeDownloads.get(key);
  if (!active) return;
  active.paused = true;
  active.ctrl.abort();
  patchDownload(key, { status: "paused", error: "" });
  persistSoon(50);
}

export function resumeDownload(key: string): void {
  const rec = downloads().find((d) => d.key === key);
  if (!rec || rec.status !== "paused") return;
  const hasPartial = partialChunks.has(key);
  if (hasPartial) patchDownload(key, { status: "downloading", error: "" });
  else patchDownload(key, { status: "downloading", received: 0, total: 0, error: "" });
  persistSoon(50);
  // A paused download resumes its in-memory byte range; after an app restart bytes restart at 0.
  void runDownload({ ...rec, status: "downloading", received: hasPartial ? rec.received : 0, total: hasPartial ? rec.total : 0 }, hasPartial);
}

function beginRetry(key: string): void {
  const rec = downloads().find((d) => d.key === key);
  if (!rec) return;
  partialChunks.delete(key);
  patchDownload(key, { status: "downloading", received: 0, total: 0, error: "" });
  persistSoon(50);
  void runDownload({ ...rec, received: 0, total: 0 }, false);
}

export function retryDownload(key: string): void {
  const rec = downloads().find((d) => d.key === key);
  if (!rec) return;
  if (!downloadPrefs().wifiOnly) {
    beginRetry(key);
    return;
  }
  if (pendingNetworkChecks.has(key)) return;
  pendingNetworkChecks.add(key);
  resolveNetwork((status) => {
    pendingNetworkChecks.delete(key);
    const current = downloads().find((d) => d.key === key);
    if (!current) return;
    if (downloadPrefs().wifiOnly) {
      const decision = evaluateDownloadNetwork(true, status);
      if (!decision.allow) {
        showToast(decision.message);
        patchDownload(key, { status: "error", error: decision.recordError });
        persistSoon(50);
        return;
      }
    }
    beginRetry(key);
  });
}

export function deleteDownload(key: string): void {
  const active = activeDownloads.get(key);
  if (active) {
    active.paused = true;
    active.ctrl.abort();
    activeDownloads.delete(key);
  }
  partialChunks.delete(key);
  const rec = downloads().find((d) => d.key === key);
  downloads.set(downloads().filter((d) => d.key !== key));
  persistSoon(50);
  if (rec?.path) {
    void unlink(rec.path).catch(() => {});
  }
}

export function clearDownloads(): void {
  for (const [key, active] of activeDownloads) {
    active.paused = true;
    active.ctrl.abort();
    activeDownloads.delete(key);
  }
  partialChunks.clear();
  const done = downloads();
  downloads.set([]);
  persistSoon(50);
  for (const rec of done) {
    if (rec.path) void unlink(rec.path).catch(() => {});
  }
}

// ---------- Local files ----------

export type LocalKind = "audio" | "video" | "text" | "other";

export interface LocalFileRecord {
  id: string;
  name: string;
  size: number;
  mime: string;
  kind: LocalKind;
  path: string;
  addedAt: number;
  transcribed: boolean;
}

export const localFiles = signal<LocalFileRecord[]>([]);

const AUDIO_EXT = ["mp3", "m4a", "wav", "aac", "flac", "ogg", "opus", "aiff", "amr"];
const VIDEO_EXT = ["mp4", "mov", "m4v", "webm", "mkv", "avi"];
const TEXT_EXT = ["srt", "vtt", "txt", "json", "md"];

function extOf(name: string): string {
  const i = name.lastIndexOf(".");
  return i >= 0 ? name.slice(i + 1).toLowerCase() : "";
}

export function localKind(name: string, mime = ""): LocalKind {
  const ext = extOf(name);
  if (AUDIO_EXT.includes(ext) || mime.startsWith("audio/")) return "audio";
  if (VIDEO_EXT.includes(ext) || mime.startsWith("video/")) return "video";
  if (TEXT_EXT.includes(ext) || mime.startsWith("text/") || mime.includes("json")) return "text";
  return "other";
}

function safeFileName(name: string): string {
  return name.replace(/[\\/:*?"<>|]/g, "_").slice(0, 120) || "file";
}

let localSeq = 0;

async function writeLocalRecord(name: string, mime: string, bytes: Uint8Array): Promise<LocalFileRecord> {
  if (bytes.length > 64 * 1024 * 1024) throw new Error("文件超过 64 MB 上限");
  await mkdir(LOCAL_FILE_DIR, { recursive: true });
  const id = `lf-${Date.now().toString(36)}-${localSeq++}`;
  const path = `${LOCAL_FILE_DIR}/${id}-${safeFileName(name)}`;
  await writeFile(path, bytes);
  const rec: LocalFileRecord = {
    id,
    name,
    size: bytes.length,
    mime,
    kind: localKind(name, mime),
    path,
    addedAt: Date.now(),
    transcribed: false,
  };
  localFiles.set([rec, ...localFiles()]);
  persistSoon(80);
  return rec;
}

export async function importLocalFile(input: { name: string; type?: string; size?: number; file: File | null }): Promise<LocalFileRecord> {
  if (!input.file) throw new Error("文件过大或无法读取");
  const bytes = new Uint8Array(await input.file.arrayBuffer());
  return writeLocalRecord(input.name, input.type || "", bytes);
}

export async function importLocalFromLink(rawUrl: string): Promise<LocalFileRecord> {
  const url = rawUrl.trim();
  if (!/^https?:\/\//i.test(url)) throw new Error("请输入 http(s) 链接");
  const res = await fetch(url);
  if (!res.ok) throw new Error(`HTTP ${res.status}`);
  const bytes = new Uint8Array(await res.arrayBuffer());
  const pathname = url.split("?")[0].split("#")[0];
  const last = pathname.slice(pathname.lastIndexOf("/") + 1);
  const name = last && last.includes(".") ? decodeURIComponent(last) : `link-${Date.now()}.audio`;
  const mime = res.headers.get("content-type") || "application/octet-stream";
  return writeLocalRecord(name, mime, bytes);
}

export async function readLocalFileBytes(rec: LocalFileRecord): Promise<Uint8Array> {
  return readFile(rec.path);
}

export function removeLocalFile(id: string): void {
  const rec = localFiles().find((f) => f.id === id);
  localFiles.set(localFiles().filter((f) => f.id !== id));
  persistSoon(50);
  if (rec?.path) void unlink(rec.path).catch(() => {});
}

export function markLocalTranscribed(id: string): void {
  localFiles.set(localFiles().map((f) => (f.id === id ? { ...f, transcribed: true } : f)));
  persistSoon(80);
}

export function playLocalFile(rec: LocalFileRecord): boolean {
  const filePath = rec.path;
  if (!filePath) {
    showToast("本地文件路径不可用");
    return false;
  }
  const source = /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(filePath)
    ? filePath
    : filePath.startsWith("/")
      ? `file://${filePath}`
      : `file:${filePath}`;
  const t: Track = {
    id: `local-file:${rec.id}`,
    kind: "podcast",
    title: rec.name,
    subtitle: "本地文件",
    source,
    isLive: false,
    durationSec: undefined,
  };
  startTrack(t, { openPlayer: true });
  return true;
}

// ---------- Persistence ----------

interface LibraryPayload {
  favorites?: SavedEpisode[];
  bookmarks?: BookmarkRecord[];
  notes?: EpisodeNote[];
  records?: Record<string, PlaybackRecord>;
  dismissed?: Record<string, number>;
  inbox?: InboxState;
  downloads?: DownloadRecord[];
  downloadPrefs?: DownloadPrefs;
  localFiles?: LocalFileRecord[];
}

let booted = false;
let libraryLoaded = false;
let bootPromise: Promise<void> | null = null;
let saveTimer: ReturnType<typeof setTimeout> | undefined;

function snapshotPayload(): LibraryPayload {
  return {
    favorites: episodeFavorites(),
    bookmarks: bookmarks(),
    notes: episodeNotes(),
    records: { ...records },
    dismissed: dismissedHistory(),
    inbox: inboxState(),
    downloads: downloads(),
    downloadPrefs: downloadPrefs(),
    localFiles: localFiles(),
  };
}

async function persistNow(): Promise<void> {
  try {
    await Storage.setItem(LIBRARY_STATE_KEY, JSON.stringify(snapshotPayload()));
  } catch {
    /* storage unavailable/full: keep in-memory state, surface nothing as saved */
  }
}

export function persistSoon(delay = 250): void {
  if (saveTimer !== undefined) return;
  saveTimer = setTimeout(() => {
    saveTimer = undefined;
    void persistNow();
  }, delay);
}

// Canonical notes/bookmarks mutation (including transcript-side writes) refreshes the library payload mirror once booted.
registerNotesChangeListener(() => {
  if (libraryLoaded) persistSoon();
});

function sanitizePayload(raw: any): LibraryPayload {
  if (!raw || typeof raw !== "object") return {};
  const out: LibraryPayload = {};
  if (Array.isArray(raw.favorites)) out.favorites = raw.favorites.filter((x: any) => x && typeof x.subId === "string" && typeof x.guid === "string" && typeof x.title === "string");
  if (Array.isArray(raw.bookmarks)) out.bookmarks = raw.bookmarks.filter((x: any) => x && typeof x.id === "string" && typeof x.text === "string");
  if (Array.isArray(raw.notes)) out.notes = raw.notes.filter((x: any) => x && typeof x.id === "string" && typeof x.body === "string");
  if (raw.records && typeof raw.records === "object") {
    const recs: Record<string, PlaybackRecord> = {};
    for (const [k, v] of Object.entries<any>(raw.records)) {
      if (!v || typeof v.subId !== "string" || typeof v.guid !== "string") continue;
      recs[k] = {
        key: typeof v.key === "string" ? v.key : k,
        subId: v.subId,
        guid: v.guid,
        show: typeof v.show === "string" ? v.show : "",
        title: typeof v.title === "string" ? v.title : "未命名单集",
        artwork: typeof v.artwork === "string" ? v.artwork : "",
        positionSec: Number(v.positionSec) || 0,
        durationSec: Number(v.durationSec) || 0,
        finished: Boolean(v.finished),
        updatedAt: Number(v.updatedAt) || 0,
      };
    }
    out.records = recs;
  }
  if (raw.dismissed && typeof raw.dismissed === "object") out.dismissed = { ...raw.dismissed };
  if (raw.inbox && typeof raw.inbox === "object") {
    out.inbox = {
      auto: raw.inbox.auto !== false,
      read: raw.inbox.read && typeof raw.inbox.read === "object" ? { ...raw.inbox.read } : {},
      removed: raw.inbox.removed && typeof raw.inbox.removed === "object" ? { ...raw.inbox.removed } : {},
    };
  }
  if (Array.isArray(raw.downloads)) {
    out.downloads = raw.downloads
      .filter((x: any) => x && typeof x.key === "string" && typeof x.title === "string")
      .map((x: any) => ({
        ...x,
        status: x.status === "done" || x.status === "paused" || x.status === "error" ? x.status : "error",
        error: x.status === "downloading" ? "下载已中断" : typeof x.error === "string" ? x.error : "",
        received: x.status === "done" ? Number(x.bytes) || 0 : Number(x.received) || 0,
        total: Number(x.total) || Number(x.bytes) || 0,
        transcriptSaved: Boolean(x.transcriptSaved),
      }));
  }
  if (raw.downloadPrefs && typeof raw.downloadPrefs === "object") {
    out.downloadPrefs = {
      includeTranscript: Boolean(raw.downloadPrefs.includeTranscript),
      wifiOnly: Boolean(raw.downloadPrefs.wifiOnly),
    };
  }
  if (Array.isArray(raw.localFiles)) out.localFiles = raw.localFiles.filter((x: any) => x && typeof x.id === "string" && typeof x.path === "string");
  return out;
}

async function loadLibraryState(): Promise<void> {
  try {
    const raw = await Storage.getItem(LIBRARY_STATE_KEY);
    if (raw) {
      const p = sanitizePayload(JSON.parse(raw));
      if (p.favorites) episodeFavorites.set(p.favorites);
      if (p.dismissed) dismissedHistory.set(p.dismissed);
      if (p.inbox) inboxState.set(p.inbox);
      if (p.downloadPrefs) downloadPrefs.set(p.downloadPrefs);
      if (p.localFiles) localFiles.set(p.localFiles);
      if (p.downloads) {
        // Active downloads do not survive a process restart: mark interrupted ones as retryable errors.
        downloads.set(
          p.downloads.map((d) => (d.status === "downloading" ? { ...d, status: "error" as const, error: "下载已中断" } : d)),
        );
      }
      if (p.records) {
        for (const [k, rec] of Object.entries(p.records)) {
          const cur = records[k];
          if (!cur || rec.updatedAt > cur.updatedAt) records[k] = rec;
        }
      }
    }
  } catch {
    /* corrupt storage keeps empty state */
  }
  // Legacy library bookmarks/notes are imported into the unified notes vault by ensureNotesBoot().
  try {
    await ensureNotesBoot();
  } catch {}
  libraryLoaded = true;
  historyVersion.update((v) => v + 1);
}

export function ensureLibraryBoot(): Promise<void> {
  if (bootPromise) return bootPromise;
  booted = true;
  bootPromise = loadLibraryState().finally(() => {
    startPlaybackObserver();
  });
  return bootPromise;
}

export function isLibraryBooted(): boolean {
  return booted;
}

/** Navigate from an excerpt/bookmark source back to the transcript when it belongs to the active doc. */
export function openTranscriptExcerpt(episodeId: string, startSec: number): boolean {
  if (episodeId === currentEpisodeId()) {
    openScreen("transcript");
    const t = track();
    if (t && !t.isLive && startSec > 0) seekTo(startSec);
    return true;
  }
  return false;
}

export function playbackSnapshot(): PlaybackState {
  return playback();
}
