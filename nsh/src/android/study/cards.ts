// 学习卡片领域规则（对应旧 Android reader/StudyCards.kt 与 plugin_cards 偏好）。
import { Storage, signal } from "nsh";
import type { Doc } from "../../transcript/document";

const CARDS_ENABLED_KEY = "mt.android.cards.enabled";

/** 学习卡片插件开关；默认开启，与旧 Android plugin_cards 一致。 */
export const studyCardsEnabled = signal(true);
let cardsPrefBooted = false;

export async function bootStudyCardsPref(): Promise<void> {
  if (cardsPrefBooted) return;
  cardsPrefBooted = true;
  try {
    const raw = await Storage.getItem(CARDS_ENABLED_KEY);
    if (raw === "0" || raw === "false") studyCardsEnabled.set(false);
    else if (raw === "1" || raw === "true") studyCardsEnabled.set(true);
  } catch {}
}

export function setStudyCardsEnabled(enabled: boolean): void {
  studyCardsEnabled.set(enabled);
  void Storage.setItem(CARDS_ENABLED_KEY, enabled ? "1" : "0").catch(() => {});
}

export interface StudyCard {
  /** Index in the source transcript lines. */
  index: number;
  t: number;
  end: number;
  en: string;
  zh: string;
}

/**
 * 均匀挑 N 句，优先中英文都完整的行（1:1 移植 StudyCards.pickKotlin：
 * step = (size - 1) / (count - 1)，roundToInt 对正数即四舍五入，最后一张取末尾，跳过重复 index）。
 */
export function pickStudyCards(cues: Doc["cues"], count = 4): StudyCard[] {
  if (count <= 0) return [];
  const usable: StudyCard[] = [];
  cues.forEach((c, index) => {
    const en = (c.en ?? "").trim();
    const zh = (c.zh ?? "").trim();
    if (en && zh) usable.push({ index, t: c.t, end: c.end, en, zh });
  });
  if (usable.length === 0) return [];
  if (usable.length <= count) return usable;
  const out: StudyCard[] = [];
  const step = (usable.length - 1) / Math.max(1, count - 1);
  for (let i = 0; i < count; i++) {
    const idx =
      i === count - 1
        ? usable.length - 1
        : Math.min(usable.length - 1, Math.max(0, Math.round(i * step)));
    const candidate = usable[idx];
    if (!out.some((x) => x.index === candidate.index)) out.push(candidate);
  }
  return out;
}
