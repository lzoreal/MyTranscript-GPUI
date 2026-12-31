// Annual review aggregation (nsh adaptation of src/pages/discover/year_end.rs).
// Computes a year-in-review from local listening history, study and excerpt data.

import { clockLabel } from "../transcript/document";
import type { Excerpt } from "./excerpts";
import type { Study } from "./srs";

export interface ListeningEntry {
  episodeId: string;
  show: string;
  title: string;
  seconds: number;
  /** local year-month "YYYY-MM" */
  month: string;
  date: string;
}

export interface YearReviewInput {
  year: number;
  listening: ListeningEntry[];
  finished: ListeningEntry[];
  excerpts: Excerpt[];
  study: Study;
}

export interface YearReview {
  year: number;
  minutes: number;
  episodes: number;
  shows: number;
  finished: number;
  topShows: Array<{ show: string; minutes: number; episodes: number }>;
  months: Array<{ month: number; minutes: number }>;
  topEpisodes: Array<{ title: string; show: string; minutes: number }>;
  vocabTotal: number;
  vocabKnown: number;
  excerptCount: number;
  excerptWords: number;
  topWord: string;
  busiestMonth: number | null;
  summary: string;
  shareLines: string[];
}

export function buildYearReview(input: YearReviewInput): YearReview {
  const prefix = `${input.year}-`;
  const entries = input.listening.filter((e) => e.month.startsWith(prefix));
  const showMap = new Map<string, { minutes: number; episodes: Set<string> }>();
  const months = Array.from({ length: 12 }, (_, i) => ({ month: i + 1, minutes: 0 }));
  let totalSeconds = 0;
  for (const e of entries) {
    totalSeconds += Math.max(0, e.seconds);
    const m = Number(e.month.slice(5, 7));
    if (m >= 1 && m <= 12) months[m - 1].minutes += Math.max(0, e.seconds) / 60;
    const key = e.show || "未知节目";
    const cur = showMap.get(key) ?? { minutes: 0, episodes: new Set<string>() };
    cur.minutes += Math.max(0, e.seconds) / 60;
    cur.episodes.add(e.episodeId);
    showMap.set(key, cur);
  }
  const finishedEntries = input.finished.filter((e) => e.month.startsWith(prefix));
  const epMap = new Map<string, { title: string; show: string; minutes: number }>();
  for (const e of entries) {
    const cur = epMap.get(e.episodeId) ?? { title: e.title, show: e.show, minutes: 0 };
    cur.minutes += Math.max(0, e.seconds) / 60;
    epMap.set(e.episodeId, cur);
  }
  const yearExcerpts = input.excerpts.filter((ex) => new Date(ex.createdAt).getFullYear() === input.year);
  const excerptWords = yearExcerpts.reduce((n, ex) => n + ex.text.split(/\s+/).filter(Boolean).length, 0);
  const stats = input.study.stats(Date.UTC(input.year + 1, 0, 1) - 1);
  let topWord = "";
  let topWordCount = 0;
  const wordCounts = new Map<string, number>();
  for (const ex of yearExcerpts) {
    for (const raw of ex.text.toLowerCase().match(/[a-z][a-z'\-]{2,}/g) ?? []) {
      const w = raw.replace(/^['\-]+|['\-]+$/g, "");
      if (w.length < 4) continue;
      const n = (wordCounts.get(w) ?? 0) + 1;
      wordCounts.set(w, n);
      if (n > topWordCount) {
        topWordCount = n;
        topWord = w;
      }
    }
  }
  const topShows = [...showMap.entries()]
    .map(([show, v]) => ({ show, minutes: Math.round(v.minutes), episodes: v.episodes.size }))
    .sort((a, b) => b.minutes - a.minutes)
    .slice(0, 5);
  const topEpisodes = [...epMap.values()].map((e) => ({ ...e, minutes: Math.round(e.minutes) })).sort((a, b) => b.minutes - a.minutes).slice(0, 5);
  const busiest = months.reduce((best, m) => (m.minutes > best.minutes ? m : best), months[0]);
  const busiestMonth = busiest.minutes > 0 ? busiest.month : null;
  const minutes = Math.round(totalSeconds / 60);
  const summary = `${input.year} 年听了 ${minutes} 分钟，${epMap.size} 集，${showMap.size} 个节目。`;
  const shareLines = [
    `${input.year} 年度收听`,
    `${minutes} 分钟 · ${epMap.size} 集 · ${showMap.size} 个节目`,
    busiestMonth ? `最投入的月份：${busiestMonth} 月` : "这一年还没开始收听",
    topShows[0] ? `最常听：${topShows[0].show}（${topShows[0].minutes} 分钟）` : "",
    topWord ? `摘录高频词：${topWord}` : "",
  ].filter(Boolean);
  return {
    year: input.year,
    minutes,
    episodes: epMap.size,
    shows: showMap.size,
    finished: finishedEntries.length,
    topShows,
    months: months.map((m) => ({ month: m.month, minutes: Math.round(m.minutes) })),
    topEpisodes,
    vocabTotal: stats.total,
    vocabKnown: stats.known,
    excerptCount: yearExcerpts.length,
    excerptWords,
    topWord,
    busiestMonth,
    summary,
    shareLines,
  };
}

export function yearReviewText(r: YearReview): string {
  const lines = [`# ${r.year} 年度回顾`, "", r.summary, ""];
  if (r.topShows.length) {
    lines.push("## 最常听的节目", "");
    for (const s of r.topShows) lines.push(`- ${s.show}：${s.minutes} 分钟（${s.episodes} 集）`);
    lines.push("");
  }
  if (r.topEpisodes.length) {
    lines.push("## 听最久的单集", "");
    for (const e of r.topEpisodes) lines.push(`- ${e.title}（${e.show}）：${clockLabel(e.minutes * 60)}`);
    lines.push("");
  }
  lines.push("## 学习", "", `- 生词：${r.vocabTotal} 条，已掌握 ${r.vocabKnown} 条`, `- 摘录：${r.excerptCount} 条，${r.excerptWords} 词`);
  if (r.topWord) lines.push(`- 摘录高频词：${r.topWord}`);
  return lines.join("\n") + "\n";
}

/** Demo listening data used when no real history exists (clearly labelled in UI). */
export function sampleListening(year: number): { listening: ListeningEntry[]; finished: ListeningEntry[] } {
  const items: Array<[string, string, string, number, string, string]> = [
    ["ep-1", "硬地骇客", "从零构建桌面应用", 2400, "01", "2026-01-12"],
    ["ep-2", "硬地骇客", "Rust 与 GPUI 实战", 3100, "02", "2026-02-08"],
    ["ep-3", "Byte Talk", "AI 产品的一年", 3600, "03", "2026-03-21"],
    ["ep-4", "Byte Talk", "设计工程师的日常", 1800, "05", "2026-05-09"],
    ["ep-5", "半拿铁", "商业史特别篇", 4200, "07", "2026-07-18"],
    ["ep-6", "硬地骇客", "听众问答", 1500, "09", "2026-09-02"],
    ["ep-7", "Byte Talk", "年度总结", 2800, "12", "2026-12-20"],
  ];
  const all = items.map(([episodeId, show, title, seconds, mm, date]) => ({ episodeId, show, title, seconds, month: `${year}-${mm}`, date }));
  return { listening: all, finished: all.filter((x) => x.seconds > 2000) };
}
