// Smart rules / show groups (ported from mt-core rules.rs).

export type RuleStatus = "any" | "unplayed" | "in_progress" | "played";
export type RuleSort = "newest" | "oldest" | "shortest" | "longest";

export const RULE_STATUSES: RuleStatus[] = ["any", "unplayed", "in_progress", "played"];
export const RULE_SORTS: RuleSort[] = ["newest", "oldest", "shortest", "longest"];

export function statusLabel(s: RuleStatus): string {
  return { any: "不限状态", unplayed: "未听", in_progress: "在听", played: "已听" }[s];
}
export function nextStatus(s: RuleStatus): RuleStatus {
  const i = RULE_STATUSES.indexOf(s);
  return RULE_STATUSES[(i + 1) % RULE_STATUSES.length];
}
export function sortLabel(s: RuleSort): string {
  return { newest: "最新优先", oldest: "最早优先", shortest: "短集优先", longest: "长集优先" }[s];
}
export function nextSort(s: RuleSort): RuleSort {
  const i = RULE_SORTS.indexOf(s);
  return RULE_SORTS[(i + 1) % RULE_SORTS.length];
}

export interface SmartRule {
  id: number;
  name: string;
  shows: string[];
  min_min: number;
  max_min: number;
  days: number;
  status: RuleStatus;
  fav_only: boolean;
  downloaded_only: boolean;
  transcript_only: boolean;
  kw: string;
  sort: RuleSort;
  limit: number;
  auto_next: boolean;
  excluded: string[];
}

export function presetRule(id: number, name: string): SmartRule {
  return {
    id, name, shows: [], min_min: 0, max_min: 0, days: 0, status: "unplayed", fav_only: false,
    downloaded_only: false, transcript_only: false, kw: "", sort: "newest", limit: 5, auto_next: false, excluded: [],
  };
}

export function ruleSummary(r: SmartRule): string {
  const out: string[] = [];
  out.push(r.shows.length === 0 ? "全部节目" : `${r.shows.length} 个节目`);
  if (r.min_min > 0 || r.max_min > 0) {
    if (r.min_min === 0) out.push(`≤${r.max_min} 分钟`);
    else if (r.max_min === 0) out.push(`≥${r.min_min} 分钟`);
    else out.push(`${r.min_min}–${r.max_min} 分钟`);
  }
  if (r.days > 0) out.push(`近 ${r.days} 天`);
  if (r.status !== "any") out.push(statusLabel(r.status));
  if (r.fav_only) out.push("收藏");
  if (r.downloaded_only) out.push("已下载");
  if (r.transcript_only) out.push("有文字稿");
  const kw = r.kw.trim();
  if (kw) out.push(`含“${kw}”`);
  out.push(sortLabel(r.sort));
  if (r.limit > 0) out.push(`最多 ${r.limit} 集`);
  if (r.auto_next) out.push("自动续播");
  return out.join(" · ");
}

export function cycleDays(r: SmartRule): void {
  r.days = r.days === 0 ? 7 : r.days < 30 ? 30 : r.days < 90 ? 90 : 0;
}

export function cycleLen(r: SmartRule): void {
  const { min_min: mn, max_min: mx } = r;
  let next: [number, number];
  if (mn === 0 && mx === 0) next = [0, 20];
  else if (mn === 0) next = [20, 60];
  else if (mx === 60 && mn <= 20) next = [60, 0];
  else next = [0, 0];
  r.min_min = next[0];
  r.max_min = next[1];
}

export interface ShowGroup { id: number; name: string; shows: string[] }

export interface RuleEpisode {
  id: string;
  slug: string;
  title: string;
  desc: string;
  seconds: number;
  /** UTC+8 calendar date */
  stamp: [number, number, number];
  audio_url?: string;
}

export interface RuleCtx {
  today: [number, number, number];
  progress: Record<string, number>;
  favorites: Set<string>;
  downloaded: Set<string>;
  indexed: Set<string>;
  subscribed_shows: Set<string>;
}

/** Days since 1970-01-01 (Howard Hinnant civil algorithm). */
export function daysFromCivil(y: number, m: number, d: number): number {
  const yy = m <= 2 ? y - 1 : y;
  const era = Math.floor((yy >= 0 ? yy : yy - 399) / 400);
  const yoe = yy - era * 400;
  const mp = m > 2 ? m - 3 : m + 9;
  const doy = Math.floor((153 * mp + 2) / 5) + d - 1;
  const doe = yoe * 365 + Math.floor(yoe / 4) - Math.floor(yoe / 100) + doy;
  return era * 146_097 + doe - 719_468;
}

export function ruleMatches(rule: SmartRule, ep: RuleEpisode, ctx: RuleCtx): boolean {
  if (rule.shows.length > 0 && !rule.shows.includes(ep.slug)) return false;
  if ((rule.shows.length > 0 || rule.days > 0) && ctx.subscribed_shows.size > 0 && !ctx.subscribed_shows.has(ep.slug)) return false;
  const mins = ep.seconds / 60;
  if (rule.min_min > 0 && mins < rule.min_min) return false;
  if (rule.max_min > 0 && mins > rule.max_min) return false;
  if (rule.days > 0) {
    const [y, m, d] = ep.stamp;
    if (y <= 0) return false;
    const age = daysFromCivil(...ctx.today) - daysFromCivil(y, m, d);
    if (age > rule.days) return false;
  }
  const prog = ctx.progress[ep.id] ?? 0;
  const played = ep.seconds > 0 && prog >= ep.seconds * 0.92;
  if (rule.status === "unplayed" && prog > 0.5) return false;
  if (rule.status === "in_progress" && (prog <= 0.5 || played)) return false;
  if (rule.status === "played" && !played) return false;
  if (rule.fav_only && !ctx.favorites.has(ep.id)) return false;
  if (rule.downloaded_only && !ctx.downloaded.has(ep.id)) return false;
  if (rule.transcript_only && !ctx.indexed.has(ep.id)) return false;
  const kw = rule.kw.trim().toLowerCase();
  if (kw) {
    const hay = `${ep.title} ${ep.desc}`.toLowerCase();
    if (!kw.split(/\s+/).every((w) => hay.includes(w))) return false;
  }
  return !rule.excluded.includes(ep.id);
}

export function applyRule(rule: SmartRule, eps: RuleEpisode[], ctx: RuleCtx): string[] {
  const hit = eps.filter((e) => ruleMatches(rule, e, ctx));
  const cmpStamp = (a: RuleEpisode, b: RuleEpisode) => {
    const x = daysFromCivil(...a.stamp);
    const y = daysFromCivil(...b.stamp);
    return x - y;
  };
  if (rule.sort === "newest") hit.sort((a, b) => cmpStamp(b, a));
  else if (rule.sort === "oldest") hit.sort(cmpStamp);
  else if (rule.sort === "shortest") hit.sort((a, b) => a.seconds - b.seconds);
  else hit.sort((a, b) => b.seconds - a.seconds);
  const limited = rule.limit > 0 ? hit.slice(0, rule.limit) : hit;
  return limited.map((e) => e.id);
}

export function nextInSameShow(episodes: RuleEpisode[], currentId: string): RuleEpisode | null {
  const start = episodes.findIndex((e) => e.id === currentId);
  if (start < 0) return null;
  const slug = episodes[start].slug;
  for (let i = start + 1; i < episodes.length; i++) {
    if (episodes[i].slug === slug && (episodes[i].audio_url ?? "") !== "") return episodes[i];
  }
  return null;
}

export function groupFilter(group: ShowGroup | null, slugs: string[]): string[] {
  if (!group) return [...slugs];
  return slugs.filter((s) => group.shows.includes(s));
}
