// Excerpt capture (ported from mt-core excerpt.rs) + collection store.

import { clockLabel } from "../transcript/document";
import { cleanWord } from "./srs";

export interface CueRef { t: number; end: number; en: string }
export interface Excerpt {
  id: string;
  text: string;
  start: number;
  end: number;
  note: string;
  createdAt: number;
  episodeId: string;
  episodeTitle: string;
  show: string;
  vocab: string[];
}

export function cueIndexAt(cues: CueRef[], time: number, hint: number | null): number | null {
  if (hint !== null && Number.isInteger(hint) && hint >= 0 && hint < cues.length) return hint;
  let idx: number | null = null;
  for (let i = 0; i < cues.length; i++) {
    if (cues[i].t <= time + 0.05) idx = i;
    else break;
  }
  return idx;
}

export function excerptWindow(cues: CueRef[], idx: number): { text: string; start: number; end: number } | null {
  if (idx < 0 || idx >= cues.length) return null;
  const lo = Math.max(0, idx - 1);
  const hi = Math.min(idx + 2, cues.length);
  const slice = cues.slice(lo, hi);
  const text = slice.map((c) => c.en).join(" ").split(/\s+/).filter(Boolean).join(" ");
  return { text, start: slice[0].t, end: slice[slice.length - 1].end };
}

export function excerptId(episodeId: string, start: number, text: string): string {
  const s = `${episodeId}|${start.toFixed(1)}|${text}`;
  let h = 0x811c9dc5;
  for (let i = 0; i < s.length; i++) {
    h ^= s.charCodeAt(i);
    h = Math.imul(h, 0x01000193) >>> 0;
  }
  return `ex-${h.toString(16).padStart(8, "0")}`;
}

export function captureExcerpt(
  meta: { episodeId: string; episodeTitle: string; show: string },
  cues: CueRef[],
  idx: number,
  nowMs: number,
): Excerpt | null {
  const win = excerptWindow(cues, idx);
  if (!win) return null;
  return {
    id: excerptId(meta.episodeId, win.start, win.text),
    text: win.text,
    start: win.start,
    end: win.end,
    note: "",
    createdAt: nowMs,
    episodeId: meta.episodeId,
    episodeTitle: meta.episodeTitle,
    show: meta.show,
    vocab: [],
  };
}

export function excerptMarkdown(list: Excerpt[]): string {
  if (list.length === 0) return "";
  const byEp = new Map<string, Excerpt[]>();
  for (const ex of list) {
    const key = `${ex.show || "未分组"}\u0000${ex.episodeTitle || ex.episodeId || "未命名"}`;
    const arr = byEp.get(key) ?? [];
    arr.push(ex);
    byEp.set(key, arr);
  }
  const lines: string[] = [];
  for (const [key, items] of byEp) {
    const [show, title] = key.split("\u0000");
    lines.push(`## ${show === "未分组" ? title : `${show} · ${title}`}`, "");
    for (const ex of [...items].sort((a, b) => a.start - b.start)) {
      lines.push(`- [${clockLabel(ex.start)}] ${ex.text}`);
      if (ex.note.trim()) lines.push(`  - ${ex.note.trim()}`);
      if (ex.vocab.length) lines.push(`  - 生词：${ex.vocab.join(", ")}`);
    }
    lines.push("");
  }
  return lines.join("\n").trim() + "\n";
}

export class ExcerptStore {
  items: Excerpt[] = [];

  static fromJSON(raw: any): ExcerptStore {
    const store = new ExcerptStore();
    if (raw && Array.isArray(raw.items)) {
      store.items = raw.items.filter((e: any) => e && typeof e.text === "string").map((e: any) => ({
        id: typeof e.id === "string" ? e.id : excerptId(e.episodeId ?? "", Number(e.start) || 0, e.text),
        text: e.text,
        start: Number(e.start) || 0,
        end: Number(e.end) || 0,
        note: typeof e.note === "string" ? e.note : "",
        createdAt: Number(e.createdAt) || 0,
        episodeId: typeof e.episodeId === "string" ? e.episodeId : "",
        episodeTitle: typeof e.episodeTitle === "string" ? e.episodeTitle : "",
        show: typeof e.show === "string" ? e.show : "",
        vocab: Array.isArray(e.vocab) ? e.vocab.filter((w: any) => typeof w === "string") : [],
      }));
    }
    return store;
  }

  toJSON(): { items: Excerpt[] } {
    return { items: this.items };
  }

  /** Add (dedupe by id); existing excerpt keeps note/vocab. Returns true when newly added. */
  add(item: Excerpt): boolean {
    if (!item.text.trim()) return false;
    if (this.items.some((e) => e.id === item.id)) return false;
    this.items.unshift(item);
    return true;
  }

  remove(id: string): boolean {
    const before = this.items.length;
    this.items = this.items.filter((e) => e.id !== id);
    return this.items.length !== before;
  }

  setNote(id: string, note: string): void {
    const ex = this.items.find((e) => e.id === id);
    if (ex) ex.note = note;
  }

  /** Tag vocab words found in the excerpt text (deduped, lowercased). */
  addVocab(id: string, word: string): void {
    const ex = this.items.find((e) => e.id === id);
    const w = cleanWord(word);
    if (!ex || !w) return;
    if (!ex.vocab.includes(w)) ex.vocab.push(w);
  }

  list(filter: { episodeId?: string; query?: string } = {}): Excerpt[] {
    const q = (filter.query ?? "").trim().toLowerCase();
    return this.items.filter((e) => {
      if (filter.episodeId && e.episodeId !== filter.episodeId) return false;
      if (q && !`${e.text} ${e.note} ${e.episodeTitle} ${e.show}`.toLowerCase().includes(q)) return false;
      return true;
    });
  }

  markdown(): string {
    return excerptMarkdown(this.items);
  }
}
