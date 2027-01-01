import { expect, test } from "nsh/test";
import { localDate, type ListeningLog } from "../../study/listening";
import type { ListeningEntry } from "../../study/yearreview";
import { computeListeningStats } from "../settings/stats";

function day(year: number, monthIndex: number, dayOfMonth: number, hour = 12): number {
  return new Date(year, monthIndex, dayOfMonth, hour, 0, 0, 0).getTime();
}

function entry(episodeId: string, show: string, seconds: number, date: string, title = "Episode"): ListeningEntry {
  return { episodeId, show, title, seconds, month: date.slice(0, 7), date };
}

test("empty listening log yields a neutral seven-day and twelve-month frame", () => {
  const now = day(2026, 2, 10, 18);
  const stats = computeListeningStats({ entries: [], finished: [] }, now);
  expect(stats.totalSeconds).toBe(0);
  expect(stats.listenedEpisodes).toBe(0);
  expect(stats.finishedCount).toBe(0);
  expect(stats.finishedEpisodes).toBe(0);
  expect(stats.currentMonthSeconds).toBe(0);
  expect(stats.currentMonthEpisodes).toBe(0);
  expect(stats.streakDays).toBe(0);
  expect(stats.todaySeconds).toBe(0);
  expect(stats.year).toBe(2026);
  expect(stats.topShows).toEqual([]);
  expect(stats.monthTopShows).toEqual([]);

  expect(stats.week.length).toBe(7);
  expect(stats.week[0].date).toBe("2026-03-04");
  expect(stats.week[0].weekday).toBe("三");
  expect(stats.week[6].date).toBe("2026-03-10");
  expect(stats.week[6].weekday).toBe("二");
  expect(stats.week.every((d) => d.totalSeconds === 0 && d.entries.length === 0)).toBe(true);
  expect(stats.week.map((d) => d.isToday)).toEqual([false, false, false, false, false, false, true]);

  expect(stats.yearMonths.length).toBe(12);
  expect(stats.yearMonths.map((m) => m.month)).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
  expect(stats.yearMonths.every((m) => m.seconds === 0 && m.episodes === 0)).toBe(true);
});

test("stats aggregate totals, current month, shows, week bars and streaks", () => {
  const now = day(2026, 2, 10, 18);
  const entries: ListeningEntry[] = [
    entry("ep1", "夜航", 30, "2026-03-10"),
    entry("ep2", "书桌", 60, "2026-03-10"),
    entry("ep1", "夜航", 20, "2026-03-10"),
    entry("ep3", "", 15, "2026-03-09"),
    entry("ep4", "夜航", 40, "2026-03-07"),
    entry("ep5", "旧节目", 100, "2026-02-20"),
    entry("ep6", "去年", 1000, "2025-12-31"),
  ];
  const finished: ListeningEntry[] = [
    entry("ep2", "书桌", 60, "2026-03-10"),
    entry("ep2", "书桌", 60, "2026-03-09"),
    entry("ep5", "旧节目", 100, "2026-02-20"),
    entry("ep6", "去年", 1000, "2025-12-31"),
  ];
  const stats = computeListeningStats({ entries, finished }, now);

  expect(stats.totalSeconds).toBe(1265);
  expect(stats.listenedEpisodes).toBe(6);
  expect(stats.finishedCount).toBe(4);
  expect(stats.finishedEpisodes).toBe(3);
  expect(stats.currentMonthSeconds).toBe(165);
  expect(stats.currentMonthEpisodes).toBe(4);
  expect(stats.todaySeconds).toBe(110);
  expect(stats.streakDays).toBe(2);

  expect(stats.topShows).toEqual([
    { show: "去年", seconds: 1000, episodes: 1 },
    { show: "旧节目", seconds: 100, episodes: 1 },
    { show: "夜航", seconds: 90, episodes: 2 },
    { show: "书桌", seconds: 60, episodes: 1 },
    { show: "未知节目", seconds: 15, episodes: 1 },
  ]);
  expect(stats.monthTopShows).toEqual([
    { show: "夜航", seconds: 90, episodes: 2 },
    { show: "书桌", seconds: 60, episodes: 1 },
    { show: "未知节目", seconds: 15, episodes: 1 },
  ]);

  expect(stats.week.map((d) => d.date)).toEqual([
    "2026-03-04",
    "2026-03-05",
    "2026-03-06",
    "2026-03-07",
    "2026-03-08",
    "2026-03-09",
    "2026-03-10",
  ]);
  expect(stats.week.map((d) => d.weekday)).toEqual(["三", "四", "五", "六", "日", "一", "二"]);
  expect(stats.week.map((d) => d.totalSeconds)).toEqual([0, 0, 0, 40, 0, 15, 110]);
  expect(stats.week[6].entries.map((e) => e.seconds)).toEqual([60, 30, 20]);
  expect(stats.week[3].entries.map((e) => e.episodeId)).toEqual(["ep4"]);

  const march = stats.yearMonths[2];
  expect(march).toEqual({ month: 3, seconds: 165, episodes: 4 });
  const feb = stats.yearMonths[1];
  expect(feb).toEqual({ month: 2, seconds: 100, episodes: 1 });
  // Previous-year entries stay in lifetime totals but not in this year's months.
  expect(stats.yearMonths[11]).toEqual({ month: 12, seconds: 0, episodes: 0 });
  expect(stats.yearMonths[0]).toEqual({ month: 1, seconds: 0, episodes: 0 });
});

test("streak and week bars handle year boundaries and ignored future/gap days", () => {
  const now = day(2026, 0, 2, 8);
  const entries = [
    entry("a", "Show", 10, "2025-12-31"),
    entry("b", "Show", 20, "2026-01-01"),
    entry("c", "Show", 30, "2025-12-29"),
  ];
  const stats = computeListeningStats({ entries, finished: [] }, now);
  expect(stats.streakDays).toBe(2);
  expect(stats.todaySeconds).toBe(0);
  expect(stats.week.length).toBe(7);
  expect(stats.week[0].date).toBe("2025-12-27");
  expect(stats.week[6].date).toBe("2026-01-02");
  expect(stats.week[6].isToday).toBe(true);
  expect(stats.week[5].date).toBe("2026-01-01");
  expect(stats.week[5].totalSeconds).toBe(20);
  expect(stats.week[4].date).toBe("2025-12-31");
  expect(stats.week[4].totalSeconds).toBe(10);
  // Two separate year buckets: Dec 2025 lives only in totals, Jan 2026 in month 1.
  expect(stats.yearMonths[0].seconds).toBe(20);
  expect(stats.totalSeconds).toBe(60);

  const today = localDate(now);
  expect(today.date).toBe("2026-01-02");
});
