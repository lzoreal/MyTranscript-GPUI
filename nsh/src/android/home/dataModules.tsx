// Android home data/review modules that were still missing against the legacy registry:
// Heatmap, Milestone, Categories, Achievements, YearMonths and RandomPick.
// Every figure is derived from the real listening log / podcast subscriptions; when there
// is no data each module shows its honest empty state instead of placeholder numbers.

import { Canvas, View, signal } from "nsh";
import { openScreen, podcastSubscriptions, resolvedTheme, track } from "../../store";
import { listeningLog } from "../../study/listening_store";
import { Cover, Icon, Txt, pressMotion } from "../../ui";
import { alpha } from "../../theme/color";
import { computeListeningStats } from "../settings/stats";
import {
  allPodcastEpisodes,
  episodeKey,
  episodePlayable,
  formatDuration,
  formatMinutes,
  playPodcastEpisode,
  podcastTone,
} from "./adapters";
import { EmptyState, SectionHeader, StatusLine } from "./components";
import {
  HEATMAP_WEEKS,
  buildAchievements,
  buildHeatDays,
  buildMilestoneData,
  buildShowPreferences,
  buildYearMonths,
  listenedParts,
  pickRandomIndex,
  yearMonthsHaveData,
} from "./homeData";

/** Press counter for RandomPick; each "换一期" press steps to the next candidate. */
export const randomPickSeed = signal(0);

function openStats(): void {
  openScreen("android-stats");
}

function dataCardStyle(r: any, extra?: Record<string, any>): any {
  return {
    borderRadius: r.cardRadius,
    backgroundColor: r.palette.panel2,
    ...pressMotion(r),
    ...(extra ?? {}),
  };
}

/** Trace a rounded rectangle on a Canvas 2D context and fill it with the current fillStyle. */
function fillRoundRect(cx: any, x: number, y: number, w: number, h: number, radius: number): void {
  const r = Math.max(0, Math.min(radius, w / 2, h / 2));
  cx.beginPath();
  cx.moveTo(x + r, y);
  cx.lineTo(x + w - r, y);
  cx.quadraticCurveTo(x + w, y, x + w, y + r);
  cx.lineTo(x + w, y + h - r);
  cx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  cx.lineTo(x + r, y + h);
  cx.quadraticCurveTo(x, y + h, x, y + h - r);
  cx.lineTo(x, y + r);
  cx.quadraticCurveTo(x, y, x + r, y);
  cx.closePath();
  cx.fill();
}

/** Heatmap: trailing 18-week listening calendar (real daily seconds) + current streak. */
export function HeatmapModule() {
  return () => {
    const r = resolvedTheme();
    const now = Date.now();
    const log = listeningLog();
    const stats = computeListeningStats(log, now);
    const heat = buildHeatDays(log.entries, now);
    const hasHeat = heat.some((day) => day.seconds > 0);
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="收听日历" actionLabel="统计" onAction={openStats} actionTestID="android-home-heatmap-stats" />
        {!hasHeat ? (
          <StatusLine text="还没有收听记录" testID="android-home-heatmap-empty" />
        ) : (
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-heatmap"
            onPress={openStats}
            style={dataCardStyle(r, { paddingHorizontal: 14, paddingVertical: 12, gap: 10 })}
            activeStyle={{ opacity: 0.82 } as any}
          >
            <View style={{ flexDirection: "row", alignItems: "center" }}>
              <Txt size={15} weight={600} testID="android-home-heatmap-streak" style={{ flex: 1 }}>
                {`连续 ${stats.streakDays} 天`}
              </Txt>
              <Txt size={11.5} weight={500} tone="muted">
                {`最近 ${HEATMAP_WEEKS} 周`}
              </Txt>
            </View>
            <Canvas
              style={{ width: "100%", height: 62 }}
              draw={(cx: any, size: any) => {
                const palette = resolvedTheme().palette;
                const cols = HEATMAP_WEEKS;
                const rows = 7;
                const gap = 2;
                const cellW = Math.max(0, (size.width - gap * (cols - 1)) / cols);
                const cellH = Math.max(0, (size.height - gap * (rows - 1)) / rows);
                const radius = Math.min(cellW, cellH) * 0.24;
                const maxSeconds = Math.max(1, ...heat.map((day) => day.seconds));
                cx.clearRect(0, 0, size.width, size.height);
                heat.forEach((day, idx) => {
                  const col = Math.floor(idx / rows);
                  const row = idx % rows;
                  if (col >= cols) return;
                  const level = Math.min(1, Math.max(0, day.seconds / maxSeconds));
                  cx.fillStyle = day.seconds > 0 ? alpha(palette.accent, 0.26 + 0.74 * level) : palette.track;
                  fillRoundRect(cx, col * (cellW + gap), row * (cellH + gap), cellW, cellH, radius);
                });
              }}
            />
          </View>
        )}
      </View>
    );
  };
}

/** Milestone: cumulative listened time plus finished / listened / streak totals. */
export function MilestoneModule() {
  return () => {
    const r = resolvedTheme();
    const now = Date.now();
    const data = buildMilestoneData(computeListeningStats(listeningLog(), now));
    const parts = listenedParts(data.totalSeconds);
    const metrics = [
      { key: "finished", value: data.finishedEpisodes, label: "集听完" },
      { key: "listened", value: data.listenedEpisodes, label: "集听过" },
      { key: "streak", value: data.streakDays, label: "天连续" },
    ];
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="收听里程碑" actionLabel="统计" onAction={openStats} actionTestID="android-home-milestone-stats" />
        {!data.hasData ? (
          <StatusLine text="还没有收听记录" testID="android-home-milestone-empty" />
        ) : (
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-milestone"
            onPress={openStats}
            style={dataCardStyle(r, { paddingHorizontal: 16, paddingVertical: 14 })}
            activeStyle={{ opacity: 0.82 } as any}
          >
            <View style={{ flexDirection: "row", alignItems: "flex-end" }}>
              <Txt size={30} weight={800} tracking={-0.6} numberOfLines={1} testID="android-home-milestone-total">
                {parts.value}
              </Txt>
              <Txt size={12} weight={500} tone="muted" style={{ marginLeft: 4, marginBottom: 5 }}>
                {parts.unit}
              </Txt>
            </View>
            <Txt size={12} weight={500} tone="muted" style={{ marginTop: 1 }}>
              累计收听
            </Txt>
            <View style={{ flexDirection: "row", gap: 14, marginTop: 12 }}>
              {metrics.map((metric) => (
                <View style={{ flex: 1 }}>
                  <Txt size={17} weight={700} numberOfLines={1} testID={`android-home-milestone-${metric.key}`}>
                    {String(metric.value)}
                  </Txt>
                  <Txt size={11} weight={500} tone="muted" numberOfLines={1}>
                    {metric.label}
                  </Txt>
                </View>
              ))}
            </View>
          </View>
        )}
      </View>
    );
  };
}

/**
 * Categories (retitled 常听节目): nsh subscriptions have no genre/category field, so the
 * real listening-time preference is grouped by show instead of inventing categories.
 */
export function CategoriesModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const rows = buildShowPreferences(listeningLog().entries, 3);
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="常听节目" actionLabel="统计" onAction={openStats} actionTestID="android-home-categories-stats" />
        {rows.length === 0 ? (
          <StatusLine text="还没有收听记录" testID="android-home-categories-empty" />
        ) : (
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-categories"
            onPress={openStats}
            style={dataCardStyle(r, { paddingHorizontal: 16, paddingVertical: 14, gap: 10 })}
            activeStyle={{ opacity: 0.82 } as any}
          >
            {rows.map((row, i) => (
              <View style={{ gap: 5 }} testID={`android-home-category-${i}`}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                  <Txt size={13} weight={600} numberOfLines={1} style={{ flex: 1 }}>
                    {row.show}
                  </Txt>
                  <Txt size={11.5} weight={500} tone="muted" numberOfLines={1}>
                    {formatMinutes(row.seconds)}
                  </Txt>
                </View>
                <View style={{ height: 4, borderRadius: 2, backgroundColor: p.track, overflow: "hidden" }}>
                  <View
                    style={{
                      width: `${Math.max(4, Math.round(row.share * 100))}%`,
                      height: 4,
                      borderRadius: 2,
                      backgroundColor: p.accent,
                    }}
                  />
                </View>
              </View>
            ))}
          </View>
        )}
      </View>
    );
  };
}

/** Achievements: three real-threshold badges (7-day streak, 10 finished, 10 hours). */
export function AchievementsModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const now = Date.now();
    const data = buildMilestoneData(computeListeningStats(listeningLog(), now));
    const summary = buildAchievements(data);
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="收听成就" actionLabel="统计" onAction={openStats} actionTestID="android-home-achievements-stats" />
        {!data.hasData ? (
          <StatusLine text="还没有收听记录" testID="android-home-achievements-empty" />
        ) : (
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-achievements"
            onPress={openStats}
            style={dataCardStyle(r, { paddingHorizontal: 16, paddingVertical: 14 })}
            activeStyle={{ opacity: 0.82 } as any}
          >
            <Txt size={12} weight={500} tone="muted" testID="android-home-achievements-count">
              {`已点亮 ${summary.unlocked} / ${summary.total}`}
            </Txt>
            <View style={{ flexDirection: "row", gap: 10, marginTop: 10 }}>
              {summary.badges.map((badge) => (
                <View style={{ flex: 1, alignItems: "center" }} testID={`android-home-badge-${badge.key}`}>
                  <View
                    style={{
                      width: 42,
                      height: 42,
                      borderRadius: 21,
                      backgroundColor: badge.unlocked ? alpha(p.accent, 0.16) : p.track,
                      alignItems: "center",
                      justifyContent: "center",
                    }}
                  >
                    {badge.unlocked ? (
                      <Icon name="check" size={18} color={p.accent} />
                    ) : (
                      <Canvas
                        style={{ width: 12, height: 12 }}
                        draw={(cx: any, size: any) => {
                          cx.clearRect(0, 0, size.width, size.height);
                          cx.strokeStyle = resolvedTheme().palette.dim;
                          cx.lineWidth = 1.6;
                          cx.beginPath();
                          cx.arc(size.width / 2, size.height / 2, Math.min(size.width, size.height) / 2 - 1.5, 0, Math.PI * 2);
                          cx.stroke();
                        }}
                      />
                    )}
                  </View>
                  <Txt size={11} weight={badge.unlocked ? 600 : 500} tone={badge.unlocked ? "ink" : "dim"} numberOfLines={1} style={{ marginTop: 5 }}>
                    {badge.label}
                  </Txt>
                </View>
              ))}
            </View>
          </View>
        )}
      </View>
    );
  };
}

/** YearMonths: the current year's twelve monthly bars with the current month highlighted. */
export function YearMonthsModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const now = Date.now();
    const stats = computeListeningStats(listeningLog(), now);
    const months = buildYearMonths(stats, now);
    const hasData = yearMonthsHaveData(months);
    const current = months.find((month) => month.current) ?? months[months.length - 1] ?? null;
    const maxSeconds = Math.max(1, ...months.map((month) => month.seconds));
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="月度节奏" actionLabel="统计" onAction={openStats} actionTestID="android-home-yearmonths-stats" />
        {!hasData || !current ? (
          <StatusLine text={`${stats.year} 年还没有收听记录`} testID="android-home-yearmonths-empty" />
        ) : (
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-yearmonths"
            onPress={openStats}
            style={dataCardStyle(r, { paddingHorizontal: 16, paddingVertical: 14 })}
            activeStyle={{ opacity: 0.82 } as any}
          >
            <View style={{ flexDirection: "row", alignItems: "center" }}>
              <Txt size={15} weight={600} testID="android-home-yearmonths-current-month" style={{ flex: 1 }}>
                {`${current.month} 月`}
              </Txt>
              <Txt size={12} weight={500} tone="muted" testID="android-home-yearmonths-current-total">
                {formatMinutes(current.seconds)}
              </Txt>
            </View>
            <View style={{ flexDirection: "row", gap: 4, marginTop: 12, height: 62, alignItems: "flex-end" }}>
              {months.map((month) => {
                const fraction = Math.min(1, Math.max(0, month.seconds / maxSeconds));
                const height = Math.max(month.seconds > 0 ? 3 : 2, Math.round(42 * fraction));
                return (
                  <View style={{ flex: 1, alignItems: "center", justifyContent: "flex-end" }}>
                    <View
                      style={{
                        width: 8,
                        height,
                        borderRadius: 4,
                        backgroundColor: month.current ? p.accent : alpha(p.accent, month.seconds > 0 ? 0.38 : 0.14),
                      }}
                    />
                    <Txt
                      size={9}
                      weight={month.current ? 700 : 400}
                      color={month.current ? p.accent : p.dim}
                      style={{ marginTop: 4 }}
                    >
                      {String(month.month)}
                    </Txt>
                  </View>
                );
              })}
            </View>
          </View>
        )}
      </View>
    );
  };
}

/** RandomPick: one real playable episode from current subscriptions, never the playing one when avoidable. */
export function RandomPickModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const subs = podcastSubscriptions();
    const pool = allPodcastEpisodes(subs).filter((ref) => episodePlayable(ref.item));
    const currentId = track()?.id ?? "";
    const excludeIndex = currentId ? pool.findIndex((ref) => episodeKey(ref.sub, ref.item) === currentId) : -1;
    const seed = randomPickSeed();
    const index = pickRandomIndex(pool.length, seed, excludeIndex);
    const pick = index >= 0 ? pool[index] : null;
    if (!pick) {
      return (
        <View style={{ gap: 6 }} testID="android-home-random-block">
          <SectionHeader title="随机推荐" />
          <EmptyState
            title="还没有可推荐的节目"
            actionLabel="去发现"
            onAction={() => openScreen("android-discover")}
            testID="android-home-random-empty"
          />
        </View>
      );
    }
    const meta = [pick.sub.title, pick.item.durationSec ? formatDuration(pick.item.durationSec) : ""].filter(Boolean).join(" · ");
    return (
      <View style={{ gap: 6 }} testID="android-home-random-block">
        <SectionHeader
          title="随机推荐"
          actionLabel="换一期"
          onAction={() => randomPickSeed.set(seed + 1)}
          actionTestID="android-home-random-change"
        />
        <View
          role="button"
          accessibilityLabel={`播放 ${pick.item.title}`}
          testID="android-home-random"
          onPress={() => playPodcastEpisode(pick.sub, pick.item, { openPlayer: true })}
          style={dataCardStyle(r, { flexDirection: "row", alignItems: "center", gap: 12, paddingHorizontal: 12, paddingVertical: 10 })}
          activeStyle={{ opacity: 0.82 } as any}
        >
          <Cover
            title={pick.item.title || pick.sub.title}
            artwork={pick.item.imageUrl || pick.sub.imageUrl || undefined}
            tone={podcastTone(pick.sub.id)}
            size={58}
            shape="square"
            radius={14}
            glyphSize={20}
          />
          <View style={{ flex: 1, gap: 3 }}>
            <Txt size={14} weight={600} numberOfLines={2} leading={18} testID="android-home-random-title">
              {pick.item.title}
            </Txt>
            <Txt size={11.5} weight={500} tone="muted" numberOfLines={1}>
              {meta}
            </Txt>
          </View>
          <View style={{ width: 36, height: 36, borderRadius: 18, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
            <Icon name="play" size={16} color={p.on_accent} />
          </View>
        </View>
      </View>
    );
  };
}
