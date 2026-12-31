// Spaced repetition study store (ported from crates/mt-core/src/study.rs).

export const DAY_MS = 86_400_000;
export const AGAIN_MS = 600_000;
export const STATUS_LEARNING = "learning";
export const STATUS_KNOWN = "known";
export const STATUS_IGNORED = "ignored";

export interface RootWord { word: string; meaning: string }

export interface VocabItem {
  word: string;
  phonetic: string;
  meaning: string;
  example: string;
  example_zh: string;
  source: string;
  at: number;
  status: string;
  ease: number;
  interval: number;
  reps: number;
  lapses: number;
  due: number;
  last_review: number;
  start: number;
  end: number;
  episode_id: string;
  show_slug: string;
  episode_title: string;
  root_breakdown: string;
  root_meaning: string;
  same_root: RootWord[];
  memory_hook: string;
}

export function cleanWord(raw: string): string | null {
  let kept = "";
  for (const c of raw) if (/[A-Za-z'\-]/.test(c)) kept += c;
  const trimmed = kept.replace(/^['\-]+|['\-]+$/g, "").toLowerCase();
  return trimmed || null;
}

export function newVocabItem(word: string, nowMs: number): VocabItem {
  return {
    word,
    phonetic: "",
    meaning: "",
    example: "",
    example_zh: "",
    source: "",
    at: nowMs,
    status: STATUS_LEARNING,
    ease: 2.5,
    interval: 0,
    reps: 0,
    lapses: 0,
    due: nowMs,
    last_review: 0,
    start: 0,
    end: 0,
    episode_id: "",
    show_slug: "",
    episode_title: "",
    root_breakdown: "",
    root_meaning: "",
    same_root: [],
    memory_hook: "",
  };
}

export function normalizeVocabItem(item: VocabItem): void {
  if (!item.status) item.status = STATUS_LEARNING;
  if (!Number.isFinite(item.ease) || item.ease <= 0) item.ease = 2.5;
  if (!Number.isFinite(item.interval) || item.interval < 0) item.interval = 0;
  if (!item.due) item.due = item.at;
  if (!Array.isArray(item.same_root)) item.same_root = [];
}

/** grade: 0 again / 1 hard / 2 good / 3 easy (SM-2 variant). */
export function gradeItem(item: VocabItem, grade: number, nowMs: number): void {
  const ease0 = Math.max(1.3, item.ease);
  let interval = Math.max(0, item.interval);
  if (grade === 0) {
    interval = 0;
    item.ease = Math.max(1.3, ease0 - 0.2);
    item.lapses += 1;
  } else if (grade === 1) {
    interval = interval > 0 ? Math.max(1, Math.round(interval * 1.2)) : 1;
    item.ease = Math.max(1.3, ease0 - 0.15);
  } else if (grade === 2) {
    interval = interval > 0 ? Math.round(interval * ease0) : 1;
  } else {
    interval = interval > 0 ? Math.round(interval * ease0 * 1.3) : 2;
    item.ease = Math.min(4, ease0 + 0.15);
  }
  item.interval = interval;
  item.reps += 1;
  item.last_review = nowMs;
  item.due = interval > 0 ? nowMs + Math.floor(interval * DAY_MS) : nowMs + AGAIN_MS;
}

export interface StudyStats { total: number; known: number; due: number; reviewed: number }
export interface Coverage { total: number; known: number; pct: number }

export class Study {
  vocab: VocabItem[] = [];
  status: Record<string, string> = {};

  static fromJSON(raw: any): Study {
    const s = new Study();
    if (raw && typeof raw === "object") {
      if (Array.isArray(raw.vocab)) s.vocab = raw.vocab.filter((v: any) => v && typeof v.word === "string").map((v: any) => ({ ...newVocabItem(v.word, Number(v.at) || 0), ...v }));
      if (raw.status && typeof raw.status === "object") s.status = { ...raw.status };
    }
    s.normalize();
    return s;
  }

  normalize(): void {
    const pairs: Array<[string, string]> = [];
    for (const item of this.vocab) {
      normalizeVocabItem(item);
      const key = cleanWord(item.word);
      if (key) pairs.push([key, item.status]);
    }
    for (const [k, v] of pairs) if (!(k in this.status)) this.status[k] = v;
  }

  statusOf(raw: string): string | null {
    const key = cleanWord(raw);
    return key ? this.status[key] ?? null : null;
  }

  mark(raw: string, next: string | null): void {
    const key = cleanWord(raw);
    if (!key) return;
    if (next === null) delete this.status[key];
    else this.status[key] = next;
    const fallback = next ?? STATUS_LEARNING;
    for (const item of this.vocab) if (cleanWord(item.word) === key) item.status = fallback;
  }

  add(item: VocabItem): boolean {
    const key = cleanWord(item.word);
    if (!key) return false;
    if (this.vocab.some((v) => cleanWord(v.word) === key)) return false;
    item.status = STATUS_LEARNING;
    normalizeVocabItem(item);
    this.vocab.unshift(item);
    this.mark(item.word, STATUS_LEARNING);
    return true;
  }

  inVocab(raw: string): boolean {
    const key = cleanWord(raw);
    return !!key && this.vocab.some((v) => cleanWord(v.word) === key);
  }

  dueItems(nowMs: number): VocabItem[] {
    return this.vocab
      .filter((v) => v.status !== STATUS_KNOWN && v.status !== STATUS_IGNORED && v.due <= nowMs)
      .sort((a, b) => a.due - b.due);
  }

  review(raw: string, grade: number, nowMs: number): boolean {
    const key = cleanWord(raw);
    if (!key) return false;
    const item = this.vocab.find((v) => cleanWord(v.word) === key);
    if (!item) return false;
    gradeItem(item, grade, nowMs);
    return true;
  }

  stats(nowMs: number): StudyStats {
    const midnight = nowMs - (nowMs % DAY_MS);
    return {
      total: this.vocab.length,
      known: this.vocab.filter((v) => v.status === STATUS_KNOWN).length,
      due: this.dueItems(nowMs).length,
      reviewed: this.vocab.filter((v) => v.last_review >= midnight && v.last_review > 0).length,
    };
  }

  static statusLabel(status: string): string {
    if (status === STATUS_KNOWN) return "已掌握";
    if (status === STATUS_IGNORED) return "已忽略";
    return "学习中";
  }

  coverage(words: Iterable<string>): Coverage {
    const seen = new Set<string>();
    let total = 0;
    let known = 0;
    for (const raw of words) {
      const key = cleanWord(raw);
      if (!key || seen.has(key)) continue;
      seen.add(key);
      total += 1;
      if (this.status[key] === STATUS_KNOWN) known += 1;
    }
    return { total, known, pct: total === 0 ? 0 : Math.round((known / total) * 100) };
  }

  nextDue(): VocabItem | null {
    let best: VocabItem | null = null;
    for (const v of this.vocab) {
      if (v.status === STATUS_KNOWN || v.status === STATUS_IGNORED || v.due <= 0) continue;
      if (!best || v.due < best.due) best = v;
    }
    return best;
  }
}

export function dueLabel(due: number, now: number): string {
  if (due === 0) return "未排期";
  const diff = due - now;
  if (diff <= 0) return "现在";
  const mins = Math.round(diff / 60_000);
  if (mins < 60) return `${mins} 分钟后`;
  const hours = Math.round(mins / 60);
  if (hours < 36) return `${hours} 小时后`;
  return `${Math.round(hours / 24)} 天后`;
}

/** Civil date (UTC) from epoch ms; used for CSV file names. */
export function ymd(ms: number): [number, number, number] {
  const days = Math.floor(ms / DAY_MS);
  const z = days + 719_468;
  const era = Math.floor((z >= 0 ? z : z - 146_096) / 146_097);
  const doe = z - era * 146_097;
  const yoe = Math.floor((doe - Math.floor(doe / 1460) + Math.floor(doe / 36_524) - Math.floor(doe / 146_096)) / 365);
  const y = yoe + era * 400;
  const doy = doe - (365 * yoe + Math.floor(yoe / 4) - Math.floor(yoe / 100));
  const mp = Math.floor((5 * doy + 2) / 153);
  const d = doy - Math.floor((153 * mp + 2) / 5) + 1;
  const m = mp < 10 ? mp + 3 : mp - 9;
  return [m <= 2 ? y + 1 : y, m, d];
}

export function csvDate(ms: number): string {
  const [y, m, d] = ymd(ms);
  return `${y}-${String(m).padStart(2, "0")}-${String(d).padStart(2, "0")}`;
}
