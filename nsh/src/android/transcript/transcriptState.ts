// Android-first transcript / study local adapter state.
// Reader prefs, bookmarks, notes and intensive progress have no shared nsh store yet,
// so they live here (persisted under `mt.android.transcript.*`) and are reported as gaps.

import { Storage, signal } from "nsh";

const KEYS = {
  prefs: "mt.android.transcript.prefs",
  bookmarks: "mt.android.transcript.bookmarks",
  notes: "mt.android.transcript.notes",
  intensive: "mt.android.transcript.intensive",
};

export type TrTab = "text" | "notes" | "marks" | "vocab" | "series";
export const TR_TABS: Array<{ id: TrTab; label: string }> = [
  { id: "text", label: "文字稿" },
  { id: "notes", label: "笔记" },
  { id: "marks", label: "书签" },
  { id: "vocab", label: "生词" },
  { id: "series", label: "章节" },
];

export type TrLang = "zh" | "en";

export interface ReaderPrefs {
  fontSp: number;
  lead: number;
  paraDp: number;
  bilingual: boolean;
  trLang: TrLang;
  wordMode: boolean;
  autoScroll: boolean;
}

export const MIN_FONT_SP = 16;
export const MAX_FONT_SP = 28;
export const FONT_STEP = 0.5;
export const MIN_LEAD = 1.3;
export const MAX_LEAD = 1.65;
export const LEAD_STEP = 0.05;
export const MIN_PARA_DP = 6;
export const MAX_PARA_DP = 36;
export const PARA_STEP = 1;

export function defaultReaderPrefs(): ReaderPrefs {
  return { fontSp: 17, lead: 1.5, paraDp: 18, bilingual: true, trLang: "en", wordMode: true, autoScroll: true };
}

function clamp(v: number, lo: number, hi: number): number {
  return Math.min(hi, Math.max(lo, v));
}

export function snapFont(sp: number): number {
  const v = clamp(Number.isFinite(sp) ? sp : 17, MIN_FONT_SP, MAX_FONT_SP);
  return Math.round(v / FONT_STEP) * FONT_STEP;
}
export function snapLead(lead: number): number {
  const v = clamp(Number.isFinite(lead) ? lead : 1.5, MIN_LEAD, MAX_LEAD);
  return Math.round(v / LEAD_STEP) * LEAD_STEP;
}
export function snapPara(dp: number): number {
  const v = clamp(Number.isFinite(dp) ? dp : 18, MIN_PARA_DP, MAX_PARA_DP);
  return Math.round(v / PARA_STEP) * PARA_STEP;
}

export function fontLabel(sp: number): string {
  const v = snapFont(sp);
  return Math.abs(v - Math.round(v)) < 0.01 ? `${Math.round(v)} pt` : `${v.toFixed(1)} pt`;
}
export function leadLabel(lead: number): string {
  return `${snapLead(lead).toFixed(2)} 倍`;
}
export function paraLabel(dp: number): string {
  return `${Math.round(snapPara(dp))} dp`;
}

export function normalizeReaderPrefs(raw: any): ReaderPrefs {
  const base = defaultReaderPrefs();
  if (!raw || typeof raw !== "object") return base;
  if (typeof raw.fontSp === "number") base.fontSp = snapFont(raw.fontSp);
  if (typeof raw.lead === "number") base.lead = snapLead(raw.lead);
  if (typeof raw.paraDp === "number") base.paraDp = snapPara(raw.paraDp);
  if (typeof raw.bilingual === "boolean") base.bilingual = raw.bilingual;
  if (raw.trLang === "zh" || raw.trLang === "en") base.trLang = raw.trLang;
  if (typeof raw.wordMode === "boolean") base.wordMode = raw.wordMode;
  if (typeof raw.autoScroll === "boolean") base.autoScroll = raw.autoScroll;
  return base;
}

export const readerPrefs = signal<ReaderPrefs>(defaultReaderPrefs());

export function updateReaderPrefs(patch: Partial<ReaderPrefs>): void {
  const next = normalizeReaderPrefs({ ...readerPrefs(), ...patch });
  readerPrefs.set(next);
  void Storage.setItem(KEYS.prefs, JSON.stringify(next)).catch(() => {});
}

export interface ReaderMetrics {
  scale: number;
  leadScale: number;
  paragraphGapDp: number;
  currentEnSp: number;
  normalEnSp: number;
  focusEnSp: number;
  currentEnLineSp: number;
  normalEnLineSp: number;
  focusEnLineSp: number;
  currentZhSp: number;
  normalZhSp: number;
  currentZhLineSp: number;
  normalZhLineSp: number;
}

export function readerMetrics(prefs: ReaderPrefs = readerPrefs()): ReaderMetrics {
  const f = snapFont(prefs.fontSp);
  const l = snapLead(prefs.lead);
  const gap = snapPara(prefs.paraDp);
  const scale = f / 17;
  const leadScale = l / 1.5;
  const normalEn = Math.max(12, f - 2.5);
  const currentEn = f + 6;
  const focusEn = f + 11;
  const normalZh = Math.max(10.5, f * 0.765);
  const currentZh = f * 0.97;
  return {
    scale,
    leadScale,
    paragraphGapDp: gap,
    currentEnSp: currentEn,
    normalEnSp: normalEn,
    focusEnSp: focusEn,
    currentEnLineSp: currentEn * 1.26 * leadScale,
    normalEnLineSp: normalEn * 1.38 * leadScale,
    focusEnLineSp: focusEn * 1.214 * leadScale,
    currentZhSp: currentZh,
    normalZhSp: normalZh,
    currentZhLineSp: currentZh * 1.34 * leadScale,
    normalZhLineSp: normalZh * 1.45 * leadScale,
  };
}

// ---------- sheets / page UI state ----------

export type TrSheetKind = "none" | "more" | "export" | "reader" | "ask" | "ad" | "asr" | "line" | "note";

export const trSheet = signal<TrSheetKind>("none");
export const lineSheetIndex = signal(-1);
export const lineSheetNoteDraft = signal("");
export const trSearchOpen = signal(false);
export const trSearchQuery = signal("");
export const trLookup = signal(false);

export function openTrSheet(kind: TrSheetKind): void {
  trSheet.set(kind);
}
export function closeTrSheet(): void {
  trSheet.set("none");
  lineSheetIndex.set(-1);
}

export function openLineSheet(index: number): void {
  lineSheetIndex.set(index);
  lineSheetNoteDraft.set("");
  trSheet.set("line");
}

// ---------- pending cross-page requests ----------

export const pendingTranscriptJump = signal<{ episodeId: string; sec: number; at: number } | null>(null);
export const pendingStudyTab = signal<"vocab" | "practice" | "excerpts" | "notes" | null>(null);

export function requestTranscriptJump(episodeId: string, sec: number): void {
  pendingTranscriptJump.set({ episodeId, sec, at: Date.now() });
}

// ---------- unified notes & bookmarks store (round 9) ----------
//
// One normalized source of truth for:
// - single-episode notes (`library/state.ts` EpisodeNote, legacy key inside `mt.nsh.android.library.v1`)
// - transcript sentence / intensive notes (`LocalNote`, legacy key `mt.android.transcript.notes`)
// - library bookmarks (`BookmarkRecord`, legacy key inside `mt.nsh.android.library.v1`)
// - transcript sentence bookmarks (`LocalBookmark`, legacy key `mt.android.transcript.bookmarks`)
//
// Canonical persistence: `mt.android.notes.v2` = { version, legacyImported, bookmarks, notes }.
// `origin` keeps the legacy partition so compatibility views never double count a record; legacy keys stay readable
// (one-time idempotent migration guarded by `legacyImported`) and are mirrored back on save for downgrade/backup compat.

export type NoteOrigin = "library" | "transcript";
export type UnifiedNoteKind = "episode" | "line" | "intensive";

export interface UnifiedBookmark {
  id: string;
  episodeId: string;
  subId: string;
  guid: string;
  episodeTitle: string;
  show: string;
  startSec: number;
  endSec: number;
  quote: string;
  zh: string;
  source: string;
  title: string;
  createdAt: number;
  origin: NoteOrigin;
}

export interface UnifiedNote {
  id: string;
  episodeId: string;
  subId: string;
  guid: string;
  episodeTitle: string;
  show: string;
  kind: UnifiedNoteKind;
  title: string;
  body: string;
  quote: string;
  source: string;
  startSec: number;
  createdAt: number;
  updatedAt: number;
  origin: NoteOrigin;
}

export interface NotesVault {
  version: number;
  legacyImported: boolean;
  bookmarks: UnifiedBookmark[];
  notes: UnifiedNote[];
}

export const NOTES_STORE_KEY = "mt.android.notes.v2";
export const NOTES_STORE_VERSION = 2;
const LIBRARY_STATE_KEY = "mt.nsh.android.library.v1";
const MAX_UNIFIED_BOOKMARKS = 2000;
const MAX_UNIFIED_NOTES = 2000;

export const notesVault = signal<NotesVault>({
  version: NOTES_STORE_VERSION,
  legacyImported: false,
  bookmarks: [],
  notes: [],
});

export interface CompatSignal<T> {
  (): T;
  set(value: T): void;
}

export interface LocalBookmark {
  id: string;
  episodeId: string;
  startSec: number;
  quote: string;
  zh: string;
  source: string;
  createdAt: number;
}

export interface LocalNote {
  id: string;
  episodeId: string;
  episodeTitle: string;
  show: string;
  kind: "intensive" | "line";
  title: string;
  body: string;
  quote: string;
  source: string;
  startSec: number;
  at: number;
}

function strOf(v: unknown, fallback = ""): string {
  return typeof v === "string" ? v : fallback;
}

function numOf(v: unknown, fallback = 0): number {
  const n = Number(v);
  return Number.isFinite(n) ? n : fallback;
}

function normText(s: string): string {
  return s.trim().toLowerCase().replace(/\s+/g, " ");
}

function bookmarkDedupeKey(b: UnifiedBookmark): string {
  return `${b.episodeId.trim()}@${b.startSec.toFixed(2)}@${normText(b.quote)}`;
}

function noteDedupeKey(n: UnifiedNote): string {
  return `${n.episodeId.trim()}@${Math.round(n.createdAt)}@${normText(n.body)}@${normText(n.quote)}`;
}

function mergeBookmarkPair(a: UnifiedBookmark, b: UnifiedBookmark): UnifiedBookmark {
  const primary =
    a.createdAt > b.createdAt || (a.createdAt === b.createdAt && a.id <= b.id) ? a : b;
  const secondary = primary === a ? b : a;
  return {
    ...primary,
    subId: primary.subId || secondary.subId,
    guid: primary.guid || secondary.guid,
    episodeTitle: primary.episodeTitle || secondary.episodeTitle,
    show: primary.show || secondary.show,
    endSec: primary.endSec || secondary.endSec,
    zh: primary.zh || secondary.zh,
    source: primary.source || secondary.source,
    title: primary.title || secondary.title,
    createdAt: Math.max(a.createdAt, b.createdAt),
  };
}

function mergeNotePair(a: UnifiedNote, b: UnifiedNote): UnifiedNote {
  const newerA = a.updatedAt || a.createdAt;
  const newerB = b.updatedAt || b.createdAt;
  const primary =
    newerA > newerB ||
    (newerA === newerB && (a.createdAt > b.createdAt || (a.createdAt === b.createdAt && a.id <= b.id)))
      ? a
      : b;
  const secondary = primary === a ? b : a;
  return {
    ...primary,
    subId: primary.subId || secondary.subId,
    guid: primary.guid || secondary.guid,
    episodeTitle: primary.episodeTitle || secondary.episodeTitle,
    show: primary.show || secondary.show,
    title: primary.title || secondary.title,
    quote: primary.quote || secondary.quote,
    source: primary.source || secondary.source,
    startSec: primary.startSec || secondary.startSec,
    createdAt: primary.createdAt || secondary.createdAt,
    updatedAt: Math.max(a.updatedAt || a.createdAt, b.updatedAt || b.createdAt),
  };
}

function mergeUnifiedBookmarks(lists: UnifiedBookmark[][]): UnifiedBookmark[] {
  const byId = new Map<string, UnifiedBookmark>();
  const order: string[] = [];
  for (const list of lists) {
    for (const rec of list) {
      if (!rec) continue;
      const prev = byId.get(rec.id);
      if (prev) byId.set(rec.id, mergeBookmarkPair(prev, rec));
      else {
        byId.set(rec.id, rec);
        order.push(rec.id);
      }
    }
  }
  const byKey = new Map<string, string>();
  const out: UnifiedBookmark[] = [];
  for (const id of order) {
    const rec = byId.get(id);
    if (!rec) continue;
    const key = bookmarkDedupeKey(rec);
    const prevId = byKey.get(key);
    if (prevId) {
      const idx = out.findIndex((x) => x.id === prevId);
      if (idx >= 0) {
        const merged = mergeBookmarkPair(out[idx], rec);
        out[idx] = merged;
        byKey.set(key, merged.id);
      }
    } else {
      byKey.set(key, rec.id);
      out.push(rec);
    }
  }
  return out;
}

function mergeUnifiedNotes(lists: UnifiedNote[][]): UnifiedNote[] {
  const byId = new Map<string, UnifiedNote>();
  const order: string[] = [];
  for (const list of lists) {
    for (const rec of list) {
      if (!rec) continue;
      const prev = byId.get(rec.id);
      if (prev) byId.set(rec.id, mergeNotePair(prev, rec));
      else {
        byId.set(rec.id, rec);
        order.push(rec.id);
      }
    }
  }
  const byKey = new Map<string, string>();
  const out: UnifiedNote[] = [];
  for (const id of order) {
    const rec = byId.get(id);
    if (!rec) continue;
    const key = noteDedupeKey(rec);
    const prevId = byKey.get(key);
    if (prevId) {
      const idx = out.findIndex((x) => x.id === prevId);
      if (idx >= 0) {
        const merged = mergeNotePair(out[idx], rec);
        out[idx] = merged;
        byKey.set(key, merged.id);
      }
    } else {
      byKey.set(key, rec.id);
      out.push(rec);
    }
  }
  return out;
}

function orderBookmarks(list: UnifiedBookmark[]): UnifiedBookmark[] {
  return [...list].sort((a, b) => b.createdAt - a.createdAt || a.id.localeCompare(b.id));
}

function orderNotes(list: UnifiedNote[]): UnifiedNote[] {
  return [...list].sort((a, b) => b.createdAt - a.createdAt || a.id.localeCompare(b.id));
}

function inferBookmarkOrigin(raw: any): NoteOrigin {
  if (raw && (raw.origin === "library" || raw.origin === "transcript")) return raw.origin;
  return raw && (strOf(raw.subId) || strOf(raw.guid)) ? "library" : "transcript";
}

function normalizeUnifiedBookmark(raw: any, fallbackOrigin: NoteOrigin): UnifiedBookmark | null {
  if (!raw || typeof raw !== "object") return null;
  const episodeId = strOf(raw.episodeId);
  if (!episodeId) return null;
  const startSec = Math.max(0, numOf(raw.startSec));
  const id = typeof raw.id === "string" && raw.id ? raw.id : `${episodeId}|${startSec.toFixed(2)}`;
  const origin: NoteOrigin =
    raw.origin === "library" || raw.origin === "transcript" ? raw.origin : fallbackOrigin;
  return {
    id,
    episodeId,
    subId: strOf(raw.subId),
    guid: strOf(raw.guid),
    episodeTitle: strOf(raw.episodeTitle),
    show: strOf(raw.show),
    startSec,
    endSec: Math.max(0, numOf(raw.endSec)),
    quote: strOf(raw.quote) || strOf(raw.text),
    zh: strOf(raw.zh),
    source: strOf(raw.source),
    title: strOf(raw.title),
    createdAt: Math.max(0, numOf(raw.createdAt ?? raw.at)),
    origin,
  };
}

function normalizeUnifiedNote(raw: any, fallbackOrigin: NoteOrigin): UnifiedNote | null {
  if (!raw || typeof raw !== "object") return null;
  const episodeId = strOf(raw.episodeId);
  if (!episodeId || typeof raw.body !== "string") return null;
  const origin: NoteOrigin =
    raw.origin === "library" || raw.origin === "transcript" ? raw.origin : fallbackOrigin;
  const createdAt = Math.max(0, numOf(raw.createdAt ?? raw.at));
  const id = typeof raw.id === "string" && raw.id ? raw.id : `note-${createdAt}`;
  const kind: UnifiedNoteKind =
    raw.kind === "episode" || raw.kind === "line" || raw.kind === "intensive"
      ? raw.kind
      : origin === "library"
        ? "episode"
        : "line";
  const title =
    typeof raw.title === "string"
      ? raw.title
      : origin === "library"
        ? strOf(raw.episodeTitle)
        : kind === "intensive"
          ? "精听复述"
          : "句子笔记";
  return {
    id,
    episodeId,
    subId: strOf(raw.subId),
    guid: strOf(raw.guid),
    episodeTitle: strOf(raw.episodeTitle),
    show: strOf(raw.show),
    kind,
    title,
    body: raw.body,
    quote: strOf(raw.quote),
    source: strOf(raw.source),
    startSec: Math.max(0, numOf(raw.startSec)),
    createdAt,
    updatedAt: Math.max(createdAt, numOf(raw.updatedAt, createdAt)),
    origin,
  };
}

function toLocalBookmark(b: UnifiedBookmark): LocalBookmark {
  return {
    id: b.id,
    episodeId: b.episodeId,
    startSec: b.startSec,
    quote: b.quote,
    zh: b.zh,
    source: b.source,
    createdAt: b.createdAt,
  };
}

function toLocalNote(n: UnifiedNote): LocalNote {
  return {
    id: n.id,
    episodeId: n.episodeId,
    episodeTitle: n.episodeTitle,
    show: n.show,
    kind: n.kind === "intensive" ? "intensive" : "line",
    title: n.title,
    body: n.body,
    quote: n.quote,
    source: n.source,
    startSec: n.startSec,
    at: n.createdAt,
  };
}

function toLocalNoteView(n: UnifiedNote): LocalNote {
  if (n.origin === "transcript") return toLocalNote(n);
  return {
    id: n.id,
    episodeId: n.episodeId,
    episodeTitle: n.episodeTitle,
    show: n.show,
    kind: "line",
    title: n.title || n.episodeTitle || "单集笔记",
    body: n.body,
    quote: "",
    source: n.source || n.show,
    startSec: n.startSec,
    at: n.createdAt,
  };
}

function toLocalBookmarkView(b: UnifiedBookmark): LocalBookmark {
  if (b.origin === "transcript") return toLocalBookmark(b);
  return {
    id: b.id,
    episodeId: b.episodeId,
    startSec: b.startSec,
    quote: b.quote,
    zh: b.zh,
    source: b.source || b.show || b.episodeTitle,
    createdAt: b.createdAt,
  };
}

function makeCompatSignal<T>(read: () => T, replace: (value: T) => void): CompatSignal<T> {
  const fn = (() => read()) as CompatSignal<T>;
  fn.set = (value: T) => replace(value);
  return fn;
}

function commitVault(
  next: NotesVault,
  opts: { persist?: boolean; notify?: boolean } = {},
): void {
  const ordered: NotesVault = {
    version: NOTES_STORE_VERSION,
    legacyImported: next.legacyImported,
    bookmarks: orderBookmarks(mergeUnifiedBookmarks([next.bookmarks])).slice(0, MAX_UNIFIED_BOOKMARKS),
    notes: orderNotes(mergeUnifiedNotes([next.notes])).slice(0, MAX_UNIFIED_NOTES),
  };
  notesVault.set(ordered);
  if (opts.notify !== false) notifyNotesChange();
  if (opts.persist !== false) scheduleNotesPersist();
}

function replaceBookmarksByOrigin(origin: NoteOrigin, value: unknown): void {
  const vault = notesVault();
  const incoming = (Array.isArray(value) ? value : [])
    .map((raw) => normalizeUnifiedBookmark(raw, origin))
    .filter((b): b is UnifiedBookmark => b !== null)
    .map((b) => ({ ...b, origin }));
  const kept = vault.bookmarks.filter((b) => b.origin !== origin);
  commitVault(
    { ...vault, legacyImported: true, bookmarks: mergeUnifiedBookmarks([kept, incoming]) },
    { notify: true },
  );
}

function replaceNotesByOrigin(origin: NoteOrigin, value: unknown): void {
  const vault = notesVault();
  const incoming = (Array.isArray(value) ? value : [])
    .map((raw) => normalizeUnifiedNote(raw, origin))
    .filter((n): n is UnifiedNote => n !== null)
    .map((n) => ({ ...n, origin }));
  const kept = vault.notes.filter((n) => n.origin !== origin);
  commitVault(
    { ...vault, legacyImported: true, notes: mergeUnifiedNotes([kept, incoming]) },
    { notify: true },
  );
}

// ---------- compatibility views (partitioned by legacy origin; never double count) ----------

export const bookmarks: CompatSignal<LocalBookmark[]> = makeCompatSignal(
  () => notesVault().bookmarks.filter((b) => b.origin === "transcript").map(toLocalBookmark),
  (value) => replaceBookmarksByOrigin("transcript", value),
);

export const localNotes: CompatSignal<LocalNote[]> = makeCompatSignal(
  () => notesVault().notes.filter((n) => n.origin === "transcript").map(toLocalNote),
  (value) => replaceNotesByOrigin("transcript", value),
);

export const libraryBookmarkView: CompatSignal<import("../library/state").BookmarkRecord[]> =
  makeCompatSignal(
    () =>
      notesVault()
        .bookmarks.filter((b) => b.origin === "library")
        .map((b) => ({
          id: b.id,
          episodeId: b.episodeId,
          episodeTitle: b.episodeTitle,
          show: b.show,
          subId: b.subId,
          guid: b.guid,
          startSec: b.startSec,
          endSec: b.endSec,
          text: b.quote,
          zh: b.zh,
          createdAt: b.createdAt,
        })),
    (value) => replaceBookmarksByOrigin("library", value),
  );

export const episodeNoteView: CompatSignal<import("../library/state").EpisodeNote[]> =
  makeCompatSignal(
    () =>
      notesVault()
        .notes.filter((n) => n.origin === "library")
        .map((n) => ({
          id: n.id,
          episodeId: n.episodeId,
          subId: n.subId,
          guid: n.guid,
          episodeTitle: n.episodeTitle,
          show: n.show,
          body: n.body,
          createdAt: n.createdAt,
        })),
    (value) => replaceNotesByOrigin("library", value),
  );

// ---------- canonical queries & mutations ----------

export function allBookmarks(): UnifiedBookmark[] {
  return orderBookmarks(notesVault().bookmarks);
}

export function allNotes(): UnifiedNote[] {
  return orderNotes(notesVault().notes);
}

export function upsertUnifiedBookmark(record: UnifiedBookmark): void {
  const vault = notesVault();
  const rest = vault.bookmarks.filter((b) => b.id !== record.id);
  commitVault(
    {
      ...vault,
      legacyImported: true,
      bookmarks: mergeUnifiedBookmarks([[record, ...rest]]).slice(0, MAX_UNIFIED_BOOKMARKS),
    },
    { notify: true },
  );
}

export function removeUnifiedBookmark(id: string): void {
  const vault = notesVault();
  if (!vault.bookmarks.some((b) => b.id === id)) return;
  commitVault({ ...vault, legacyImported: true, bookmarks: vault.bookmarks.filter((b) => b.id !== id) }, { notify: true });
}

export function addUnifiedNote(record: UnifiedNote): void {
  const vault = notesVault();
  const rest = vault.notes.filter((n) => n.id !== record.id);
  commitVault(
    {
      ...vault,
      legacyImported: true,
      notes: mergeUnifiedNotes([[record, ...rest]]).slice(0, MAX_UNIFIED_NOTES),
    },
    { notify: true },
  );
}

export function updateUnifiedNoteBody(id: string, body: string): void {
  const vault = notesVault();
  let changed = false;
  const now = Date.now();
  const notes = vault.notes.map((n) => {
    if (n.id !== id) return n;
    changed = true;
    return { ...n, body, updatedAt: now };
  });
  if (!changed) return;
  commitVault({ ...vault, legacyImported: true, notes }, { notify: true });
}

export function removeUnifiedNote(id: string): void {
  const vault = notesVault();
  if (!vault.notes.some((n) => n.id === id)) return;
  commitVault({ ...vault, legacyImported: true, notes: vault.notes.filter((n) => n.id !== id) }, { notify: true });
}

// ---------- transcript bookmark API (compat) ----------

function bookmarkId(episodeId: string, startSec: number): string {
  return `${episodeId}|${startSec.toFixed(2)}`;
}

export function bookmarksFor(episodeId: string): LocalBookmark[] {
  return allBookmarks()
    .filter((b) => b.episodeId === episodeId)
    .map(toLocalBookmarkView)
    .sort((a, b) => a.startSec - b.startSec);
}

export function isBookmarked(episodeId: string, startSec: number): boolean {
  const id = bookmarkId(episodeId, startSec);
  const rounded = startSec.toFixed(2);
  return notesVault().bookmarks.some(
    (b) => b.episodeId === episodeId && (b.id === id || b.startSec.toFixed(2) === rounded),
  );
}

export function toggleBookmark(item: Omit<LocalBookmark, "id" | "createdAt">): boolean {
  const id = bookmarkId(item.episodeId, item.startSec);
  const rounded = item.startSec.toFixed(2);
  const existing = notesVault().bookmarks.find(
    (b) => b.episodeId === item.episodeId && (b.id === id || b.startSec.toFixed(2) === rounded),
  );
  if (existing) {
    removeUnifiedBookmark(existing.id);
    return false;
  }
  const now = Date.now();
  upsertUnifiedBookmark({
    id,
    episodeId: item.episodeId,
    subId: "",
    guid: "",
    episodeTitle: "",
    show: "",
    startSec: item.startSec,
    endSec: 0,
    quote: item.quote,
    zh: item.zh,
    source: item.source,
    title: "",
    createdAt: now,
    origin: "transcript",
  });
  return true;
}

export function removeTranscriptBookmark(id: string): void {
  removeUnifiedBookmark(id);
}

// ---------- transcript local-note API (compat) ----------

export function notesFor(episodeId: string): LocalNote[] {
  return allNotes()
    .filter((n) => n.episodeId === episodeId)
    .map(toLocalNoteView)
    .sort((a, b) => b.at - a.at);
}

export function addLocalNote(input: Omit<LocalNote, "id" | "at">): LocalNote {
  const now = Date.now();
  const record: UnifiedNote = {
    id: `note-${now}-${Math.floor(Math.random() * 1e6)}`,
    episodeId: input.episodeId,
    subId: "",
    guid: "",
    episodeTitle: input.episodeTitle,
    show: input.show,
    kind: input.kind,
    title: input.title,
    body: input.body,
    quote: input.quote,
    source: input.source,
    startSec: input.startSec,
    createdAt: now,
    updatedAt: now,
    origin: "transcript",
  };
  addUnifiedNote(record);
  return toLocalNote(record);
}

export function updateLocalNoteBody(id: string, body: string): void {
  updateUnifiedNoteBody(id, body);
}

export function removeLocalNote(id: string): void {
  removeUnifiedNote(id);
}

// ---------- canonical persistence & legacy migration ----------

const notesChangeListeners: Array<() => void> = [];

export function registerNotesChangeListener(fn: () => void): void {
  notesChangeListeners.push(fn);
}

function notifyNotesChange(): void {
  for (const fn of [...notesChangeListeners]) {
    try {
      fn();
    } catch {
      /* keep core mutations independent from optional mirror callbacks */
    }
  }
}

let notesSaveTimer: ReturnType<typeof setTimeout> | undefined;

function scheduleNotesPersist(delay = 40): void {
  if (notesSaveTimer !== undefined) clearTimeout(notesSaveTimer);
  notesSaveTimer = setTimeout(() => {
    notesSaveTimer = undefined;
    void persistNotesNow();
  }, delay);
}

async function persistNotesNow(): Promise<void> {
  const vault = notesVault();
  const payload: NotesVault = {
    version: NOTES_STORE_VERSION,
    legacyImported: vault.legacyImported,
    bookmarks: vault.bookmarks,
    notes: vault.notes,
  };
  try {
    await Storage.setItem(NOTES_STORE_KEY, JSON.stringify(payload));
  } catch {}
  try {
    const legacyBookmarks = vault.bookmarks.filter((b) => b.origin === "transcript").map(toLocalBookmark);
    await Storage.setItem(KEYS.bookmarks, JSON.stringify(legacyBookmarks));
  } catch {}
  try {
    const legacyNotes = vault.notes.filter((n) => n.origin === "transcript").map(toLocalNote);
    await Storage.setItem(KEYS.notes, JSON.stringify(legacyNotes));
  } catch {}
}

export function flushNotesPersistence(): Promise<void> {
  if (notesSaveTimer !== undefined) {
    clearTimeout(notesSaveTimer);
    notesSaveTimer = undefined;
  }
  return persistNotesNow();
}

function parseCanonicalVault(raw: unknown): NotesVault | null {
  if (!raw || typeof raw !== "object") return null;
  const obj = raw as any;
  if (!Array.isArray(obj.bookmarks) || !Array.isArray(obj.notes)) return null;
  const bookmarks: UnifiedBookmark[] = [];
  for (const item of obj.bookmarks) {
    const fallback = inferBookmarkOrigin(item);
    const rec = normalizeUnifiedBookmark(item, fallback);
    if (rec) bookmarks.push(rec);
  }
  const notes: UnifiedNote[] = [];
  for (const item of obj.notes) {
    const rec = normalizeUnifiedNote(item, item && item.origin === "library" ? "library" : "transcript");
    if (rec) notes.push(rec);
  }
  return {
    version: NOTES_STORE_VERSION,
    legacyImported: obj.legacyImported === true,
    bookmarks: mergeUnifiedBookmarks([bookmarks]),
    notes: mergeUnifiedNotes([notes]),
  };
}

function parseLegacyTranscriptBookmarks(raw: unknown): UnifiedBookmark[] {
  if (!Array.isArray(raw)) return [];
  const out: UnifiedBookmark[] = [];
  for (const item of raw) {
    if (!item || typeof item !== "object" || typeof item.episodeId !== "string") continue;
    if (!Number.isFinite(Number(item.startSec))) continue;
    const rec = normalizeUnifiedBookmark({ ...item, origin: "transcript" }, "transcript");
    if (rec) out.push({ ...rec, origin: "transcript" });
  }
  return out;
}

function parseLegacyTranscriptNotes(raw: unknown): UnifiedNote[] {
  if (!Array.isArray(raw)) return [];
  const out: UnifiedNote[] = [];
  for (const item of raw) {
    if (!item || typeof item !== "object" || typeof item.episodeId !== "string" || typeof item.body !== "string") continue;
    const rec = normalizeUnifiedNote({ ...item, origin: "transcript" }, "transcript");
    if (rec) out.push({ ...rec, origin: "transcript", kind: rec.kind === "intensive" ? "intensive" : "line" });
  }
  return out;
}

function parseLegacyLibraryPayload(raw: unknown): { bookmarks: UnifiedBookmark[]; notes: UnifiedNote[] } {
  if (!raw || typeof raw !== "object") return { bookmarks: [], notes: [] };
  const obj = raw as any;
  const bookmarks: UnifiedBookmark[] = [];
  if (Array.isArray(obj.bookmarks)) {
    for (const item of obj.bookmarks) {
      if (!item || typeof item !== "object" || typeof item.id !== "string" || typeof item.text !== "string") continue;
      const rec = normalizeUnifiedBookmark({ ...item, origin: "library" }, "library");
      if (rec) bookmarks.push({ ...rec, origin: "library" });
    }
  }
  const notes: UnifiedNote[] = [];
  if (Array.isArray(obj.notes)) {
    for (const item of obj.notes) {
      if (!item || typeof item !== "object" || typeof item.id !== "string" || typeof item.body !== "string") continue;
      const rec = normalizeUnifiedNote({ ...item, kind: "episode", origin: "library" }, "library");
      if (rec) notes.push({ ...rec, kind: "episode", origin: "library" });
    }
  }
  return { bookmarks, notes };
}

let notesBootPromise: Promise<void> | null = null;

export function ensureNotesBoot(): Promise<void> {
  if (!notesBootPromise) notesBootPromise = loadNotesVault();
  return notesBootPromise;
}

async function loadNotesVault(): Promise<void> {
  let vault: NotesVault = {
    version: NOTES_STORE_VERSION,
    legacyImported: false,
    bookmarks: [],
    notes: [],
  };
  let canonicalExists = false;
  try {
    const raw = await Storage.getItem(NOTES_STORE_KEY);
    if (raw) {
      const parsed = parseCanonicalVault(JSON.parse(raw));
      if (parsed) {
        vault = parsed;
        canonicalExists = true;
      }
    }
  } catch {}
  let needsPersist = false;
  if (!vault.legacyImported) {
    const legacyBookmarks: UnifiedBookmark[] = [];
    const legacyNotes: UnifiedNote[] = [];
    try {
      const raw = await Storage.getItem(KEYS.bookmarks);
      if (raw) legacyBookmarks.push(...parseLegacyTranscriptBookmarks(JSON.parse(raw)));
    } catch {}
    try {
      const raw = await Storage.getItem(KEYS.notes);
      if (raw) legacyNotes.push(...parseLegacyTranscriptNotes(JSON.parse(raw)));
    } catch {}
    try {
      const raw = await Storage.getItem(LIBRARY_STATE_KEY);
      if (raw) {
        const lib = parseLegacyLibraryPayload(JSON.parse(raw));
        legacyBookmarks.push(...lib.bookmarks);
        legacyNotes.push(...lib.notes);
      }
    } catch {}
    if (canonicalExists || legacyBookmarks.length > 0 || legacyNotes.length > 0) {
      vault = {
        version: NOTES_STORE_VERSION,
        legacyImported: true,
        bookmarks: orderBookmarks(mergeUnifiedBookmarks([vault.bookmarks, legacyBookmarks])).slice(0, MAX_UNIFIED_BOOKMARKS),
        notes: orderNotes(mergeUnifiedNotes([vault.notes, legacyNotes])).slice(0, MAX_UNIFIED_NOTES),
      };
      needsPersist = true;
    }
  }
  notesVault.set({
    version: NOTES_STORE_VERSION,
    legacyImported: vault.legacyImported,
    bookmarks: orderBookmarks(vault.bookmarks),
    notes: orderNotes(vault.notes),
  });
  if (needsPersist) {
    try {
      await persistNotesNow();
    } catch {}
  }
}

// ---------- intensive four-step progress ----------

export const INTENSIVE_NAMES = ["盲听", "看稿", "跟读", "复述"];
export const INTENSIVE_HINTS = [
  "先不看文字，听 30 秒抓大意。文字会被模糊，但不锁滚动。",
  "恢复文字：对着当前句看一遍生词和连读。",
  "当前句连播 3 遍，跟着音频开口。",
  "合上文字，用一句话复述；写下来就存进本集笔记。",
];
export const INTENSIVE_DONE_HINT = "这集四步都走完了。可以重来，或去下一集。";
export const INTENSIVE_EMPTY_TOAST = "先播放一集，载入文字稿后再用精听四步。";

export const intensiveProgress = signal<Record<string, boolean[]>>({});
export const intensiveOpen = signal(false);
/** 精听「看稿」步骤请求把当前句滚回视野（页面 effect 订阅）。 */
export const intensiveRevealTick = signal(0);

export function normalizeSteps(raw: any): boolean[] {
  if (!Array.isArray(raw)) return [false, false, false, false];
  return [0, 1, 2, 3].map((i) => raw[i] === true);
}

export function stepsFor(episodeId: string): boolean[] {
  return normalizeSteps(intensiveProgress()[episodeId]);
}

export function doneCount(steps: boolean[]): number {
  return steps.filter(Boolean).length;
}

export function nextStep(steps: boolean[]): number | null {
  for (let i = 0; i < 4; i++) if (!steps[i]) return i;
  return null;
}

export function intensiveHint(steps: boolean[]): string {
  const n = nextStep(steps);
  return n === null ? INTENSIVE_DONE_HINT : INTENSIVE_HINTS[n];
}

export function isIntensiveBlind(steps: boolean[]): boolean {
  // 盲听在「看稿」或「复述」完成后都应解除（旧 NotesController 的 step 3 也会清 blind）。
  return steps[0] === true && steps[1] !== true && steps[3] !== true;
}

function persistIntensive(next: Record<string, boolean[]>): void {
  const clean: Record<string, boolean[]> = {};
  for (const [k, v] of Object.entries(next)) {
    const s = normalizeSteps(v);
    if (s.some(Boolean)) clean[k] = s;
  }
  intensiveProgress.set(clean);
  void Storage.setItem(KEYS.intensive, JSON.stringify(clean)).catch(() => {});
}

export function markIntensiveStep(episodeId: string, index: number): void {
  const steps = stepsFor(episodeId);
  if (index >= 0 && index < 4) steps[index] = true;
  persistIntensive({ ...intensiveProgress(), [episodeId]: steps });
}

export function resetIntensive(episodeId: string): void {
  const next = { ...intensiveProgress() };
  delete next[episodeId];
  persistIntensive(next);
}

// ---------- word lookup helpers ----------

/** 对齐旧 VocabStore.fallbackMeaning：无词典结果时给出词形提示，不伪造释义。 */
export function wordFormHint(word: string): string {
  const w = word.trim().toLowerCase();
  if (!w) return "";
  if (w.endsWith("ing") && w.length > 4) return "疑似 -ing 形式，可结合原句判断词义";
  if (w.endsWith("ed") && w.length > 3) return "疑似 -ed 过去式/过去分词形式";
  if (w.endsWith("s") && !w.endsWith("ss") && w.length > 4) return "疑似复数或第三人称单数形式";
  if (w.endsWith("ly") && w.length > 4) return "疑似 -ly 副词形式";
  return "";
}

/** 网页词典兜底地址（旧 SystemDictionary 的网页兜底同源）。 */
export function dictionaryUrl(word: string): string {
  return `https://cn.bing.com/dict/search?q=${encodeURIComponent(word.trim())}`;
}

// ---------- episode chapters (RSS chapters of the current podcast episode) ----------

export interface TrChapter {
  startSec: number;
  title: string;
}

export function episodeChapters(
  trackLike: { podcastId?: string; episodeGuid?: string } | null | undefined,
  subs: Array<{ id?: string; items?: Array<{ guid?: string; chapters?: Array<{ startSec?: number; title?: string }> }> }> | null | undefined,
): TrChapter[] {
  const podcastId = trackLike?.podcastId ?? "";
  const guid = trackLike?.episodeGuid ?? "";
  if (!podcastId || !guid || !Array.isArray(subs)) return [];
  const sub = subs.find((s) => s && s.id === podcastId);
  const item = sub && Array.isArray(sub.items) ? sub.items.find((it) => it && it.guid === guid) : null;
  const raw = item && Array.isArray(item.chapters) ? item.chapters : [];
  const chapters: TrChapter[] = [];
  for (const ch of raw) {
    if (!ch) continue;
    const start = Number(ch.startSec);
    if (!Number.isFinite(start) || start < 0) continue;
    chapters.push({ startSec: start, title: typeof ch.title === "string" ? ch.title.trim() : "" });
  }
  chapters.sort((a, b) => a.startSec - b.startSec);
  return chapters.map((ch, i) => ({ ...ch, title: ch.title || `第 ${i + 1} 章` }));
}

// ---------- bootstrap ----------

let booted = false;
export async function bootstrapAndroidTranscript(): Promise<void> {
  if (booted) return;
  booted = true;
  await ensureNotesBoot();
  try {
    const raw = await Storage.getItem(KEYS.prefs);
    if (raw) readerPrefs.set(normalizeReaderPrefs(JSON.parse(raw)));
  } catch {}
  try {
    const raw = await Storage.getItem(KEYS.intensive);
    const obj = raw ? JSON.parse(raw) : null;
    if (obj && typeof obj === "object" && !Array.isArray(obj)) {
      const clean: Record<string, boolean[]> = {};
      for (const [k, v] of Object.entries(obj)) {
        const s = normalizeSteps(v);
        if (s.some(Boolean)) clean[k] = s;
      }
      intensiveProgress.set(clean);
    }
  } catch {}
}
