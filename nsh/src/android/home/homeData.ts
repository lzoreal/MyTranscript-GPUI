// Pure derivations behind the Android home data/review modules (Heatmap, Milestone,
// Categories, Achievements, YearMonths, RandomPick). No nsh runtime and no IO: every
// value is computed from the real listening log / podcast subscriptions, or returned
// as an honest empty shape when there is nothing to show.

import { localDate } from "../../study/listening";
import type { ListeningEntry } from "../../study/yearreview";
import type { ListeningStats } from "../settings/stats";

/** Home heat calendar window: the trailing 18 weeks (126 local calendar days). */
export const HEATMAP_WEEKS = 18;
export const HEATMAP_DAYS = HEATMAP_WEEKS * 7;

const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

export interface HeatDay {
  date: string;
  seconds: number;
  today: boolean;
}

/**
 * Daily listened seconds for the trailing `days` local calendar days (oldest → newest).
 * Days without listening stay 0; entries with malformed dates or non-positive seconds
 * are ignored so dirty logs never fabricate activity.
 */
export function buildHeatDays(
  entries: readonly ListeningEntry[],
  nowMs: number,
  days: number = HEATMAP_DAYS,
): HeatDay[] {
  const count = Number.isFinite(days) ? Math.max(1, Math.floor(days)) : HEATMAP_DAYS;
  const totals = new Map<string, number>();
  for (const entry of entries) {
    if (!entry || typeof entry.date !== "string" || !DATE_RE.test(entry.date)) continue;
    if (!Number.isFinite(entry.seconds) || entry.seconds <= 0) continue;
    totals.set(entry.date, (totals.get(entry.date) ?? 0) + entry.seconds);
  }
  const today = localDate(nowMs).date;
  const out: HeatDay[] = [];
  for (let back = count - 1; back >= 0; back--) {
    const d = new Date(nowMs);
    d.setHours(12, 0, 0, 0);
    d.setDate(d.getDate() - back);
    const key = localDate(d.getTime()).date;
    const seconds = totals.get(key) ?? 0;
    out.push({ date: key, seconds: Math.round(seconds * 10) / 10, today: key === today });
  }
  return out;
}

export interface MilestoneData {
  totalSeconds: number;
  listenedEpisodes: number;
  finishedEpisodes: number;
  streakDays: number;
  hasData: boolean;
}

/** Milestone totals: cumulative listened seconds, distinct listened/finished episodes and streak. */
export function buildMilestoneData(stats: ListeningStats): MilestoneData {
  const totalSeconds = Number.isFinite(stats.totalSeconds) ? Math.max(0, stats.totalSeconds) : 0;
  const listenedEpisodes = Number.isFinite(stats.listenedEpisodes) ? Math.max(0, stats.listenedEpisodes) : 0;
  const finishedEpisodes = Number.isFinite(stats.finishedEpisodes) ? Math.max(0, stats.finishedEpisodes) : 0;
  const streakDays = Number.isFinite(stats.streakDays) ? Math.max(0, stats.streakDays) : 0;
  return {
    totalSeconds,
    listenedEpisodes,
    finishedEpisodes,
    streakDays,
    hasData: totalSeconds > 0 || listenedEpisodes > 0 || finishedEpisodes > 0 || streakDays > 0,
  };
}

/**
 * Big listened-time figure as (value, unit): minutes below an hour, hours otherwise.
 * Whole hours and ≥10 hours drop decimals; other hour values keep one decimal, matching
 * the legacy ExFormat.listenedValue contract.
 */
export function listenedParts(seconds: number): { value: string; unit: string } {
  const safe = Number.isFinite(seconds) && seconds > 0 ? seconds : 0;
  const minutes = safe / 60;
  if (minutes < 60) return { value: String(Math.round(minutes)), unit: "分钟" };
  const hours = safe / 3600;
  if (hours >= 10 || hours === Math.floor(hours)) return { value: String(Math.floor(hours)), unit: "小时" };
  return { value: hours.toFixed(1), unit: "小时" };
}

export interface ShowPreference {
  show: string;
  seconds: number;
  episodes: number;
  /** Relative length against the top row (0..1), used for the bar width. */
  share: number;
}

/**
 * Listening-time preference per show (top `limit`). nsh podcast subscriptions carry no
 * genre/category metadata, so the legacy category distribution is derived from the real
 * per-show listening time recorded in the log instead of inventing categories.
 */
export function buildShowPreferences(entries: readonly ListeningEntry[], limit: number = 3): ShowPreference[] {
  const take = Number.isFinite(limit) ? Math.floor(limit) : 3;
  if (take <= 0) return [];
  const map = new Map<string, { seconds: number; episodes: Set<string> }>();
  for (const entry of entries) {
    if (!entry) continue;
    if (!Number.isFinite(entry.seconds) || entry.seconds <= 0) continue;
    const show = typeof entry.show === "string" && entry.show.trim() ? entry.show.trim() : "未知节目";
    const cur = map.get(show) ?? { seconds: 0, episodes: new Set<string>() };
    cur.seconds += entry.seconds;
    if (entry.episodeId) cur.episodes.add(entry.episodeId);
    map.set(show, cur);
  }
  if (map.size === 0) return [];
  const ranked = [...map.entries()]
    .map(([show, v]) => ({ show, seconds: Math.round(v.seconds * 10) / 10, episodes: v.episodes.size }))
    .sort((a, b) => b.seconds - a.seconds || a.show.localeCompare(b.show))
    .slice(0, take);
  const top = Math.max(1, ranked[0]?.seconds ?? 1);
  return ranked.map((row) => ({ ...row, share: Math.min(1, Math.max(0, row.seconds / top)) }));
}

export const ACHIEVEMENT_TARGETS = {
  streakDays: 7,
  finishedEpisodes: 10,
  totalSeconds: 10 * 3600,
} as const;

export interface AchievementBadge {
  key: "streak7" | "finished10" | "hours10";
  label: string;
  unlocked: boolean;
}

export interface AchievementSummary {
  badges: AchievementBadge[];
  unlocked: number;
  total: number;
}

/**
 * Three real milestone badges with the legacy thresholds: a 7-day streak, 10 finished
 * episodes and 10 cumulative hours. Nothing is ever unlocked without real listening data.
 */
export function buildAchievements(
  data: Pick<MilestoneData, "totalSeconds" | "finishedEpisodes" | "streakDays">,
): AchievementSummary {
  const badges: AchievementBadge[] = [
    {
      key: "streak7",
      label: `连续 ${ACHIEVEMENT_TARGETS.streakDays} 天`,
      unlocked: data.streakDays >= ACHIEVEMENT_TARGETS.streakDays,
    },
    {
      key: "finished10",
      label: `听完 ${ACHIEVEMENT_TARGETS.finishedEpisodes} 集`,
      unlocked: data.finishedEpisodes >= ACHIEVEMENT_TARGETS.finishedEpisodes,
    },
    {
      key: "hours10",
      label: `累计 ${ACHIEVEMENT_TARGETS.totalSeconds / 3600} 小时`,
      unlocked: data.totalSeconds >= ACHIEVEMENT_TARGETS.totalSeconds,
    },
  ];
  return { badges, unlocked: badges.filter((badge) => badge.unlocked).length, total: badges.length };
}

export interface YearMonthBar {
  month: number;
  seconds: number;
  episodes: number;
  current: boolean;
}

/** The current year's twelve monthly bars with the current local month flagged. */
export function buildYearMonths(stats: ListeningStats, nowMs: number): YearMonthBar[] {
  const currentMonth = new Date(nowMs).getMonth() + 1;
  return stats.yearMonths.map((cell) => ({
    month: cell.month,
    seconds: Math.max(0, cell.seconds),
    episodes: Math.max(0, cell.episodes),
    current: cell.month === currentMonth,
  }));
}

export function yearMonthsHaveData(months: readonly YearMonthBar[]): boolean {
  return months.some((month) => month.seconds > 0);
}

/**
 * Map a press counter to an index in the random-pick pool. The seed steps by one on each
 * "换一期" press, so consecutive presses always land on a different candidate as long as
 * the pool (minus the excluded currently-playing episode) has more than one item.
 */
export function pickRandomIndex(poolSize: number, seed: number, excludeIndex: number = -1): number {
  if (!Number.isFinite(poolSize) || poolSize <= 0) return -1;
  const size = Math.floor(poolSize);
  const hasExclude = Number.isFinite(excludeIndex) && excludeIndex >= 0 && excludeIndex < size;
  const count = hasExclude && size > 1 ? size - 1 : size;
  const raw = Number.isFinite(seed) ? Math.trunc(seed) : 0;
  const pos = ((raw % count) + count) % count;
  if (!hasExclude || size <= 1) return pos;
  return pos >= excludeIndex ? pos + 1 : pos;
}
