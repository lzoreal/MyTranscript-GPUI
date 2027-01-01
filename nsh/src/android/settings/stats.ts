// 收听统计聚合：只基于本机真实收听记录计算，不引入样例数据。
import type { ListeningEntry } from "../../study/yearreview";
import { localDate } from "../../study/listening";
import type { ListeningLog } from "../../study/listening";

export interface DayBar {
  date: string;
  weekday: string;
  totalSeconds: number;
  entries: ListeningEntry[];
  isToday: boolean;
}

export interface ShowStat {
  show: string;
  seconds: number;
  episodes: number;
}

export interface MonthCell {
  month: number;
  seconds: number;
  episodes: number;
}

export interface ListeningStats {
  totalSeconds: number;
  listenedEpisodes: number;
  finishedCount: number;
  finishedEpisodes: number;
  currentMonthSeconds: number;
  currentMonthEpisodes: number;
  streakDays: number;
  todaySeconds: number;
  year: number;
  week: DayBar[];
  topShows: ShowStat[];
  monthTopShows: ShowStat[];
  yearMonths: MonthCell[];
}

const WEEKDAYS = ["日", "一", "二", "三", "四", "五", "六"];

function secondsOf(entries: ListeningEntry[]): number {
  return entries.reduce((n, e) => n + Math.max(0, e.seconds), 0);
}

function aggregateShows(entries: ListeningEntry[]): ShowStat[] {
  const map = new Map<string, { seconds: number; episodes: Set<string> }>();
  for (const e of entries) {
    const key = e.show || "未知节目";
    const cur = map.get(key) ?? { seconds: 0, episodes: new Set<string>() };
    cur.seconds += Math.max(0, e.seconds);
    cur.episodes.add(e.episodeId);
    map.set(key, cur);
  }
  return [...map.entries()]
    .map(([show, v]) => ({ show, seconds: v.seconds, episodes: v.episodes.size }))
    .sort((a, b) => b.seconds - a.seconds);
}

export function computeListeningStats(log: ListeningLog, nowMs: number = Date.now()): ListeningStats {
  const entries = log.entries;
  const now = localDate(nowMs);
  const monthPrefix = now.month;
  const yearPrefix = `${now.year}-`;
  const yearEntries = entries.filter((e) => e.month.startsWith(yearPrefix));
  const monthEntries = entries.filter((e) => e.month === monthPrefix);

  const dayMap = new Map<string, ListeningEntry[]>();
  for (const e of entries) {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(e.date)) continue;
    const list = dayMap.get(e.date) ?? [];
    list.push(e);
    dayMap.set(e.date, list);
  }

  // 连续收听天数：从今天开始计；今天还没听则从昨天开始计。
  let streakDays = 0;
  const cursor = new Date(nowMs);
  if (!dayMap.has(now.date)) cursor.setDate(cursor.getDate() - 1);
  for (let i = 0; i < 3660; i++) {
    const d = localDate(cursor.getTime());
    if (!dayMap.has(d.date)) break;
    streakDays++;
    cursor.setDate(cursor.getDate() - 1);
  }

  const week: DayBar[] = [];
  for (let offset = 6; offset >= 0; offset--) {
    const d = new Date(nowMs);
    d.setHours(12, 0, 0, 0);
    d.setDate(d.getDate() - offset);
    const key = localDate(d.getTime());
    const dayEntries = dayMap.get(key.date) ?? [];
    week.push({
      date: key.date,
      weekday: WEEKDAYS[d.getDay()],
      totalSeconds: secondsOf(dayEntries),
      entries: dayEntries.slice().sort((a, b) => b.seconds - a.seconds),
      isToday: key.date === now.date,
    });
  }

  const yearMonths: MonthCell[] = Array.from({ length: 12 }, (_, i) => {
    const prefix = `${now.year}-${String(i + 1).padStart(2, "0")}`;
    const list = yearEntries.filter((e) => e.month === prefix);
    return { month: i + 1, seconds: secondsOf(list), episodes: new Set(list.map((e) => e.episodeId)).size };
  });

  const listened = new Set(entries.map((e) => e.episodeId));
  const finished = new Set(log.finished.map((e) => e.episodeId));

  return {
    totalSeconds: secondsOf(entries),
    listenedEpisodes: listened.size,
    finishedCount: log.finished.length,
    finishedEpisodes: finished.size,
    currentMonthSeconds: secondsOf(monthEntries),
    currentMonthEpisodes: new Set(monthEntries.map((e) => e.episodeId)).size,
    streakDays,
    todaySeconds: secondsOf(dayMap.get(now.date) ?? []),
    year: now.year,
    week,
    topShows: aggregateShows(entries),
    monthTopShows: aggregateShows(monthEntries),
    yearMonths,
  };
}
