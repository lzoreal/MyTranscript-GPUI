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

// ---------- bookmarks ----------

export interface LocalBookmark {
  id: string;
  episodeId: string;
  startSec: number;
  quote: string;
  zh: string;
  source: string;
  createdAt: number;
}

export const bookmarks = signal<LocalBookmark[]>([]);

function bookmarkId(episodeId: string, startSec: number): string {
  return `${episodeId}|${startSec.toFixed(2)}`;
}

export function bookmarksFor(episodeId: string): LocalBookmark[] {
  return bookmarks()
    .filter((b) => b.episodeId === episodeId)
    .sort((a, b) => a.startSec - b.startSec);
}

export function isBookmarked(episodeId: string, startSec: number): boolean {
  const id = bookmarkId(episodeId, startSec);
  return bookmarks().some((b) => b.id === id);
}

export function toggleBookmark(item: Omit<LocalBookmark, "id" | "createdAt">): boolean {
  const id = bookmarkId(item.episodeId, item.startSec);
  const current = bookmarks();
  const exists = current.some((b) => b.id === id);
  const next = exists
    ? current.filter((b) => b.id !== id)
    : [{ ...item, id, createdAt: Date.now() }, ...current].slice(0, 500);
  bookmarks.set(next);
  void Storage.setItem(KEYS.bookmarks, JSON.stringify(next)).catch(() => {});
  return !exists;
}

export function removeTranscriptBookmark(id: string): void {
  const next = bookmarks().filter((b) => b.id !== id);
  bookmarks.set(next);
  void Storage.setItem(KEYS.bookmarks, JSON.stringify(next)).catch(() => {});
}

// ---------- local notes (intensive retell notes + sentence notes) ----------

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

export const localNotes = signal<LocalNote[]>([]);

export function notesFor(episodeId: string): LocalNote[] {
  return localNotes()
    .filter((n) => n.episodeId === episodeId)
    .sort((a, b) => b.at - a.at);
}

export function addLocalNote(input: Omit<LocalNote, "id" | "at">): LocalNote {
  const note: LocalNote = { ...input, id: `note-${Date.now()}-${Math.floor(Math.random() * 1e6)}`, at: Date.now() };
  const next = [note, ...localNotes()].slice(0, 1000);
  localNotes.set(next);
  void Storage.setItem(KEYS.notes, JSON.stringify(next)).catch(() => {});
  return note;
}

export function updateLocalNoteBody(id: string, body: string): void {
  const next = localNotes().map((n) => (n.id === id ? { ...n, body } : n));
  localNotes.set(next);
  void Storage.setItem(KEYS.notes, JSON.stringify(next)).catch(() => {});
}

export function removeLocalNote(id: string): void {
  const next = localNotes().filter((n) => n.id !== id);
  localNotes.set(next);
  void Storage.setItem(KEYS.notes, JSON.stringify(next)).catch(() => {});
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

export const intensiveProgress = signal<Record<string, boolean[]>>({});
export const intensiveOpen = signal(false);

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
  return steps[0] === true && steps[1] !== true;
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

// ---------- bootstrap ----------

let booted = false;
export async function bootstrapAndroidTranscript(): Promise<void> {
  if (booted) return;
  booted = true;
  try {
    const raw = await Storage.getItem(KEYS.prefs);
    if (raw) readerPrefs.set(normalizeReaderPrefs(JSON.parse(raw)));
  } catch {}
  try {
    const raw = await Storage.getItem(KEYS.bookmarks);
    const arr = raw ? JSON.parse(raw) : null;
    if (Array.isArray(arr)) {
      bookmarks.set(
        arr
          .filter((b: any) => b && typeof b.episodeId === "string" && Number.isFinite(Number(b.startSec)))
          .map((b: any) => ({
            id: typeof b.id === "string" ? b.id : bookmarkId(b.episodeId, Number(b.startSec) || 0),
            episodeId: b.episodeId,
            startSec: Number(b.startSec) || 0,
            quote: typeof b.quote === "string" ? b.quote : "",
            zh: typeof b.zh === "string" ? b.zh : "",
            source: typeof b.source === "string" ? b.source : "",
            createdAt: Number(b.createdAt) || 0,
          })),
      );
    }
  } catch {}
  try {
    const raw = await Storage.getItem(KEYS.notes);
    const arr = raw ? JSON.parse(raw) : null;
    if (Array.isArray(arr)) {
      localNotes.set(
        arr
          .filter((n: any) => n && typeof n.episodeId === "string" && typeof n.body === "string")
          .map((n: any) => ({
            id: typeof n.id === "string" ? n.id : `note-${n.at || 0}`,
            episodeId: n.episodeId,
            episodeTitle: typeof n.episodeTitle === "string" ? n.episodeTitle : "",
            show: typeof n.show === "string" ? n.show : "",
            kind: n.kind === "intensive" ? "intensive" : "line",
            title: typeof n.title === "string" ? n.title : "精听复述",
            body: n.body,
            quote: typeof n.quote === "string" ? n.quote : "",
            source: typeof n.source === "string" ? n.source : "",
            startSec: Number(n.startSec) || 0,
            at: Number(n.at) || 0,
          })),
      );
    }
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
