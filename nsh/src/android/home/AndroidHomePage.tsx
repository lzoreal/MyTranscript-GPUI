import { Canvas, Scroll, View, signal } from "nsh";
import type { DeclarativeSlotConfig } from "../../data/content";
import type { RadioStation } from "../../data/radio";
import { activeSlotPlugins, pickStationsForSlot } from "../../plugins";
import {
  favorites,
  followed,
  history,
  navigateTab,
  openScreen,
  playFromQueue,
  playStation,
  playbackActive,
  playbackStatus,
  podcastSubscriptions,
  queue,
  queueIndex,
  resolvedTheme,
  setAppearance,
  stationById,
  stations,
  track,
  togglePlayback,
} from "../../store";
import { listeningLog } from "../../study/listening_store";
import { studyStore } from "../../ai/state";
import { STATUS_LEARNING } from "../../study/srs";
import { ensureLibraryBoot, episodeFavorites, findEpisodeRef, inboxItems, progressFor } from "../library/state";
import type { IconName } from "../../ui";
import { Chip, Cover, Icon, StationRow, Txt, pressMotion } from "../../ui";
import {
  DAY_MS,
  allPodcastEpisodes,
  dayKey,
  dayStart,
  episodePlayable,
  formatMinutes,
  latestPodcastEpisodes,
  musicAvailability,
  openPodcastShow,
  playPodcastEpisode,
  podcastTone,
  relativeDayLabel,
  releasePredictions,
  resolveEpisodeRef,
  resumeEpisodes,
  stationMeta,
  summarizeListening,
  topStations,
  type EpisodeRef,
  type ReleasePrediction,
} from "./adapters";
import {
  CircleButton,
  EmptyState,
  EpisodeRow,
  HorizontalRail,
  IconBadge,
  MobileScroll,
  SectionHeader,
  SearchEntry,
  StationTile,
  StatusLine,
  TopBar,
} from "./components";
import {
  ensureHomeLayout,
  excludedSet,
  homeLayoutState,
  parseHidden,
  styleOf,
  visibleLayout,
  type HomeModuleKey,
} from "./modules";
import { HomeModulesEntryButton, HomeModulesSheet } from "./HomeModulesSheet";
import {
  AchievementsModule,
  CategoriesModule,
  HeatmapModule,
  MilestoneModule,
  RandomPickModule,
  YearMonthsModule,
} from "./dataModules";

type HomeFilter = "all" | "episodes" | "radio" | "favorites";
const homeFilter = signal<HomeFilter>("all");

function nowPlayingLabel(st: string, isLive: boolean): string {
  if (st === "playing") return isLive ? "直播中" : "播放中";
  if (st === "loading") return "缓冲中";
  if (st === "paused") return "已暂停";
  if (st === "error") return "连接失败";
  if (st === "ended") return "已播完";
  return "";
}

function HeroResumeCard() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    if (!t) return null;
    const status = nowPlayingLabel(playbackStatus(), t.isLive);
    const playing = playbackActive();
    return (
      <View style={{ gap: 8 }}>
        <SectionHeader title="当前播放" actionLabel="播放器" onAction={() => openScreen("player")} actionTestID="android-home-player" />
        <View
          role="button"
          accessibilityLabel={`打开播放器 ${t.title}`}
          testID="android-home-hero"
          onPress={() => openScreen("player")}
          style={
            {
              flexDirection: "row",
              alignItems: "center",
              gap: 14,
              borderRadius: r.cardRadius,
              backgroundColor: p.panel2,
              padding: 14,
              ...pressMotion(r),
            } as any
          }
          activeStyle={{ opacity: 0.82 } as any}
        >
          <Cover
            title={t.title}
            artwork={t.artwork}
            tone={t.tone}
            size={70}
            shape="square"
            radius={16}
            glyphSize={26}
          />
          <View style={{ flex: 1, gap: 3 }}>
            {status ? (
              <Txt size={11.5} weight={600} color={p.accent} tracking={0.4}>
                {status}
              </Txt>
            ) : null}
            <Txt font="title" size={18} weight={700} numberOfLines={2} leading={23}>
              {t.title}
            </Txt>
            <Txt size={12.5} tone="muted" numberOfLines={1}>
              {t.subtitle}
            </Txt>
          </View>
          <View
            role="button"
            accessibilityLabel={playing ? "暂停" : "播放"}
            testID="android-home-hero-toggle"
            onPress={togglePlayback}
            style={{
              width: 44,
              height: 44,
              borderRadius: 22,
              backgroundColor: p.accent,
              alignItems: "center",
              justifyContent: "center",
            }}
          >
            <Icon name={playing ? "pause" : "play"} size={19} color={p.on_accent} />
          </View>
        </View>
      </View>
    );
  };
}

function resumeDetail(ref: EpisodeRef, log: ReturnType<typeof listeningLog>): { fraction: number; detail: string } {
  const rec = progressFor(ref.sub.id, ref.item.guid);
  if (rec && rec.durationSec > 0 && rec.positionSec > 0) {
    const fraction = Math.min(1, rec.positionSec / rec.durationSec);
    const remaining = Math.max(0, rec.durationSec - rec.positionSec);
    return { fraction, detail: `已听 ${Math.round(fraction * 100)}% · 剩余 ${formatMinutes(remaining)}` };
  }
  const id = `episode:${ref.sub.id}:${ref.item.guid}`;
  let listened = 0;
  for (const e of log.entries) if (e.episodeId === id && e.seconds > listened) listened = e.seconds;
  for (const e of log.finished) if (e.episodeId === id && e.seconds > listened) listened = e.seconds;
  const dur = ref.item.durationSec || 0;
  const fraction = dur > 0 ? Math.min(1, listened / dur) : 0;
  if (listened > 0) {
    return { fraction, detail: dur > 0 ? `已听 ${Math.max(1, Math.round(fraction * 100))}%` : `已听 ${formatMinutes(listened)}` };
  }
  return { fraction: 0, detail: "继续收听" };
}

function RecentStationResume() {
  return () => {
    const t = track();
    if (t) return null;
    if (resumeEpisodes(podcastSubscriptions(), listeningLog(), 1).length > 0) return null;
    const historyStations = history().map(stationById).filter((s): s is RadioStation => Boolean(s));
    if (historyStations.length === 0) return null;
    const r = resolvedTheme();
    const p = r.palette;
    const first = historyStations[0];
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader title="继续收听" actionLabel="历史" onAction={() => openScreen("android-history")} />
        <View
          role="button"
          accessibilityLabel={`播放 ${first.name}`}
          testID="android-home-resume-station"
          onPress={() => playStation(first, historyStations, { openPlayer: true })}
          style={
            {
              flexDirection: "row",
              alignItems: "center",
              gap: 12,
              paddingVertical: 8,
              ...pressMotion(r),
            } as any
          }
          activeStyle={{ opacity: 0.7 } as any}
        >
          <Cover
            title={first.name}
            artwork={first.favicon || undefined}
            size={52}
            shape="square"
            radius={14}
            glyphSize={20}
            tone={first.favicon ? p.coverbg : undefined}
          />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={15.5} weight={600} numberOfLines={1}>
              {first.name}
            </Txt>
            <Txt size={12.5} tone="muted" numberOfLines={1}>
              {stationMeta(first)}
            </Txt>
          </View>
          <View style={{ width: 40, height: 40, borderRadius: 20, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
            <Icon name="play" size={17} color={p.on_accent} />
          </View>
        </View>
      </View>
    );
  };
}

function ResumeModule(props: { styleKey: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const subs = podcastSubscriptions();
    const log = listeningLog();
    const styleKey = props.styleKey;
    const items = resumeEpisodes(subs, log, styleKey === "compact" ? 8 : 5);
    if (items.length === 0) return <RecentStationResume />;

    const progressBar = (fraction: number, width?: any) => (
      <View style={{ width: width ?? "100%", height: 3, borderRadius: 2, backgroundColor: p.track, overflow: "hidden" }}>
        {fraction > 0 ? (
          <View
            style={{
              width: `${Math.max(4, Math.min(100, Math.round(fraction * 100)))}%`,
              height: 3,
              borderRadius: 2,
              backgroundColor: p.accent,
            }}
          />
        ) : null}
      </View>
    );

    const compactRow = (ref: EpisodeRef) => {
      const meta = resumeDetail(ref, log);
      return (
        <View
          role="button"
          accessibilityLabel={`继续播放 ${ref.item.title}`}
          testID={`android-home-resume-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
          onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
          style={
            {
              flexDirection: "row",
              alignItems: "center",
              gap: 10,
              paddingVertical: 7,
              ...pressMotion(r),
            } as any
          }
          activeStyle={{ opacity: 0.7 } as any}
        >
          <Cover
            title={ref.item.title || ref.sub.title}
            artwork={ref.item.imageUrl || ref.sub.imageUrl || undefined}
            size={36}
            shape="square"
            radius={10}
            glyphSize={14}
            tone={podcastTone(ref.sub.id)}
          />
          <View style={{ flex: 1, gap: 4 }}>
            <Txt size={14} weight={600} numberOfLines={1}>
              {ref.item.title}
            </Txt>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <View style={{ flex: 1 }}>{progressBar(meta.fraction)}</View>
              <Txt size={11} tone="muted" numberOfLines={1}>
                {meta.detail}
              </Txt>
            </View>
          </View>
        </View>
      );
    };

    const header = (
      <SectionHeader
        title="继续收听"
        actionLabel="历史"
        onAction={() => openScreen("android-history")}
        actionTestID="android-home-resume-history"
      />
    );

    if (styleKey === "compact") {
      return (
        <View style={{ gap: 4 }}>
          {header}
          {items.map((ref) => compactRow(ref))}
        </View>
      );
    }

    if (styleKey === "stack") {
      const first = items[0];
      const meta = resumeDetail(first, log);
      return (
        <View style={{ gap: 6 }}>
          {header}
          <View style={{ gap: 4 }}>
            <View style={{ marginHorizontal: 22, height: 6, borderTopLeftRadius: 10, borderTopRightRadius: 10, backgroundColor: p.panel2, opacity: 0.55 }} />
            <View style={{ marginHorizontal: 11, height: 6, borderTopLeftRadius: 10, borderTopRightRadius: 10, backgroundColor: p.panel2, opacity: 0.82 }} />
            <View
              role="button"
              accessibilityLabel={`继续播放 ${first.item.title}`}
              testID={`android-home-resume-${first.sub.id}-${encodeURIComponent(first.item.guid)}`}
              onPress={() => playPodcastEpisode(first.sub, first.item, { openPlayer: true })}
              style={
                {
                  flexDirection: "row",
                  alignItems: "center",
                  gap: 14,
                  padding: 14,
                  borderRadius: r.cardRadius,
                  backgroundColor: p.panel2,
                  ...pressMotion(r),
                } as any
              }
              activeStyle={{ opacity: 0.82 } as any}
            >
              <Cover
                title={first.item.title || first.sub.title}
                artwork={first.item.imageUrl || first.sub.imageUrl || undefined}
                size={88}
                shape="square"
                radius={16}
                glyphSize={28}
                tone={podcastTone(first.sub.id)}
              />
              <View style={{ flex: 1, gap: 6 }}>
                <Txt font="title" size={17} weight={700} numberOfLines={2} leading={22}>
                  {first.item.title}
                </Txt>
                <Txt size={12.5} tone="muted" numberOfLines={1}>
                  {first.sub.title}
                </Txt>
                {progressBar(meta.fraction)}
                <Txt size={12} tone="muted" numberOfLines={1}>
                  {meta.detail}
                </Txt>
              </View>
            </View>
          </View>
          {items.slice(1).map((ref) => compactRow(ref))}
        </View>
      );
    }

    return (
      <View style={{ gap: 8 }}>
        {header}
        <HorizontalRail>
          {items.map((ref) => {
            const meta = resumeDetail(ref, log);
            return (
              <View
                role="button"
                accessibilityLabel={`继续播放 ${ref.item.title}`}
                testID={`android-home-resume-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
                onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
                style={{ width: 148, gap: 6, ...pressMotion(r) } as any}
                activeStyle={{ opacity: 0.75 } as any}
              >
                <Cover
                  title={ref.item.title || ref.sub.title}
                  artwork={ref.item.imageUrl || ref.sub.imageUrl || undefined}
                  size={148}
                  shape="square"
                  radius={16}
                  glyphSize={34}
                  tone={podcastTone(ref.sub.id)}
                />
                <Txt size={13.5} weight={600} numberOfLines={2} leading={18}>
                  {ref.item.title}
                </Txt>
                <Txt size={11.5} tone="muted" numberOfLines={1}>
                  {ref.sub.title}
                </Txt>
                {progressBar(meta.fraction)}
                <Txt size={11} tone="dim" numberOfLines={1}>
                  {meta.detail}
                </Txt>
              </View>
            );
          })}
        </HorizontalRail>
      </View>
    );
  };
}

function queuePreviewItems() {
  const list = queue();
  const current = queueIndex();
  const curId = track()?.id;
  if (list.length < 2) return [];
  const start = current >= 0 ? current : 0;
  const ordered: Array<{ item: (typeof list)[number]; index: number }> = [];
  for (let step = 1; step < list.length && ordered.length < 3; step++) {
    const idx = (start + step) % list.length;
    const item = list[idx];
    if (!item || item.id === curId) continue;
    ordered.push({ item, index: idx });
  }
  return ordered;
}

function QueueNext() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ordered = queuePreviewItems();
    if (ordered.length === 0) return null;
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader title="接下来播放" actionLabel="队列" onAction={() => openScreen("android-queue")} actionTestID="android-home-queue" />
        {ordered.map(({ item, index }) => (
          <View
            role="button"
            accessibilityLabel={`播放 ${item.title}`}
            testID={`android-home-queue-item-${item.id}`}
            onPress={() => playFromQueue(index)}
            style={
              {
                flexDirection: "row",
                alignItems: "center",
                gap: 12,
                paddingVertical: 6,
                ...pressMotion(r),
              } as any
            }
            activeStyle={{ opacity: 0.7 } as any}
          >
            <Cover title={item.title} artwork={item.artwork} tone={item.tone} size={44} shape="square" radius={12} glyphSize={16} />
            <View style={{ flex: 1, gap: 1 }}>
              <Txt size={14.5} weight={600} numberOfLines={1}>
                {item.title}
              </Txt>
              <Txt size={12} tone="muted" numberOfLines={1}>
                {item.subtitle}
              </Txt>
            </View>
            <View style={{ width: 30, height: 30, borderRadius: 15, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
              <Icon name="play" size={13} color={p.accent} />
            </View>
          </View>
        ))}
      </View>
    );
  };
}

function QueueCards() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ordered = queuePreviewItems();
    if (ordered.length === 0) return null;
    return (
      <View style={{ gap: 8 }}>
        <SectionHeader title="接下来播放" actionLabel="队列" onAction={() => openScreen("android-queue")} actionTestID="android-home-queue" />
        <HorizontalRail>
          {ordered.map(({ item, index }) => (
            <View
              role="button"
              accessibilityLabel={`播放 ${item.title}`}
              testID={`android-home-queue-item-${item.id}`}
              onPress={() => playFromQueue(index)}
              style={{ width: 132, gap: 6, ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.72 } as any}
            >
              <Cover title={item.title} artwork={item.artwork} tone={item.tone} size={132} shape="square" radius={16} glyphSize={30} />
              <Txt size={13.5} weight={600} numberOfLines={2} leading={18}>
                {item.title}
              </Txt>
              <Txt size={11.5} tone="muted" numberOfLines={1}>
                {item.subtitle}
              </Txt>
              <View style={{ width: 26, height: 26, borderRadius: 13, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
                <Icon name="play" size={12} color={p.accent} />
              </View>
            </View>
          ))}
        </HorizontalRail>
      </View>
    );
  };
}

function QueueModule(props: { styleKey: string }) {
  return () => {
    return props.styleKey === "cards" ? <QueueCards /> : <QueueNext />;
  };
}

function weekListeningSeries(nowMs: number) {
  const log = listeningLog();
  const byDate = new Map<string, number>();
  for (const entry of log.entries) {
    if (!Number.isFinite(entry.seconds) || entry.seconds <= 0 || !entry.date) continue;
    byDate.set(entry.date, (byDate.get(entry.date) ?? 0) + entry.seconds);
  }
  const todayStart = dayStart(nowMs);
  const weekDays: Array<{ label: string; sec: number }> = [];
  for (let i = 6; i >= 0; i--) {
    const ms = todayStart - i * DAY_MS;
    const d = new Date(ms);
    weekDays.push({ label: ["日", "一", "二", "三", "四", "五", "六"][d.getDay()], sec: byDate.get(dayKey(ms)) ?? 0 });
  }
  const weekSec = weekDays.reduce((sum, d) => sum + d.sec, 0);
  const activeDays = weekDays.filter((d) => d.sec > 0).length;
  const maxSec = Math.max(1, ...weekDays.map((d) => d.sec));
  return { weekDays, weekSec, activeDays, maxSec };
}

function StatsModule(props: { styleKey: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const now = Date.now();
    const log = listeningLog();
    const summary = summarizeListening(log.entries, log.finished, now);
    const { weekDays, weekSec, activeDays, maxSec } = weekListeningSeries(now);
    const header = (
      <SectionHeader title="收听小结" actionLabel="统计" onAction={() => openScreen("android-stats")} actionTestID="android-home-stats" />
    );

    if (props.styleKey === "ring") {
      return (
        <View style={{ gap: 6 }}>
          {header}
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-insight"
            onPress={() => openScreen("android-stats")}
            style={
              {
                borderRadius: r.cardRadius,
                backgroundColor: p.panel2,
                paddingVertical: 14,
                paddingHorizontal: 16,
                ...pressMotion(r),
              } as any
            }
            activeStyle={{ opacity: 0.82 } as any}
          >
            <View style={{ flexDirection: "row", alignItems: "center", gap: 16 }}>
              <View style={{ width: 74, height: 74, alignItems: "center", justifyContent: "center" }}>
                <Canvas
                  style={{ width: 74, height: 74 }}
                  draw={(cx: any, size: any) => {
                    const palette = resolvedTheme().palette;
                    const s = Math.min(size.width, size.height);
                    cx.clearRect(0, 0, size.width, size.height);
                    const stroke = 5;
                    const center = s / 2;
                    const radius = (s - stroke) / 2;
                    cx.lineWidth = stroke;
                    cx.lineCap = "round";
                    cx.strokeStyle = palette.track;
                    cx.beginPath();
                    cx.arc(center, center, radius, Math.PI * 0.75, Math.PI * 2.25);
                    cx.stroke();
                    if (activeDays > 0) {
                      cx.strokeStyle = palette.accent;
                      cx.beginPath();
                      cx.arc(center, center, radius, Math.PI * 0.75, Math.PI * 0.75 + Math.PI * 1.5 * (activeDays / 7));
                      cx.stroke();
                    }
                  }}
                />
                <View style={{ position: "absolute", alignItems: "center", justifyContent: "center" }}>
                  <Txt size={14} weight={700} numberOfLines={1}>
                    {`${activeDays}/7`}
                  </Txt>
                  <Txt size={10} tone="muted">
                    天
                  </Txt>
                </View>
              </View>
              <View style={{ flex: 1, gap: 3 }}>
                <Txt size={11.5} tone="muted">
                  本周收听
                </Txt>
                <Txt size={19} weight={700} numberOfLines={1}>
                  {formatMinutes(weekSec)}
                </Txt>
                <Txt size={12.5} tone="muted" numberOfLines={1}>
                  {summary.topShow ? `最常听 · ${summary.topShow.name}` : "还没有收听记录"}
                </Txt>
              </View>
            </View>
          </View>
        </View>
      );
    }

    if (props.styleKey === "bars") {
      return (
        <View style={{ gap: 6 }}>
          {header}
          <View
            role="button"
            accessibilityLabel="打开收听统计"
            testID="android-home-insight"
            onPress={() => openScreen("android-stats")}
            style={
              {
                borderRadius: r.cardRadius,
                backgroundColor: p.panel2,
                paddingVertical: 14,
                paddingHorizontal: 16,
                gap: 10,
                ...pressMotion(r),
              } as any
            }
            activeStyle={{ opacity: 0.82 } as any}
          >
            <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 8 }}>
              {weekDays.map((day, i) => (
                <View style={{ flex: 1, alignItems: "center", gap: 6 }}>
                  <View style={{ height: 48, width: "100%", alignItems: "center", justifyContent: "flex-end" }}>
                    <View
                      style={{
                        width: 14,
                        height: day.sec > 0 ? Math.max(4, Math.round((day.sec / maxSec) * 46)) : 3,
                        borderRadius: 4,
                        backgroundColor: day.sec > 0 ? p.accent : p.track,
                        opacity: day.sec > 0 && i < 6 ? 0.4 : 1,
                      }}
                    />
                  </View>
                  <Txt size={10.5} tone="muted">
                    {day.label}
                  </Txt>
                </View>
              ))}
            </View>
            <View style={{ flexDirection: "row", justifyContent: "space-between", alignItems: "center" }}>
              <Txt size={12.5} tone="muted" numberOfLines={1}>
                {`本周 ${formatMinutes(weekSec)}`}
              </Txt>
              <Txt size={12.5} weight={600} color={p.accent} numberOfLines={1}>
                {summary.streakDays > 0 ? `连续 ${summary.streakDays} 天` : "还没有收听记录"}
              </Txt>
            </View>
          </View>
        </View>
      );
    }

    const cells: Array<{ label: string; value: string }> = [
      { label: "今日", value: formatMinutes(summary.todaySec) },
      { label: "本月", value: formatMinutes(summary.monthSec) },
      { label: "连续", value: `${summary.streakDays} 天` },
    ];
    return (
      <View style={{ gap: 6 }}>
        {header}
        <View
          role="button"
          accessibilityLabel="打开收听统计"
          testID="android-home-insight"
          onPress={() => openScreen("android-stats")}
          style={
            {
              borderRadius: r.cardRadius,
              backgroundColor: p.panel2,
              paddingVertical: 14,
              paddingHorizontal: 16,
              gap: 10,
              ...pressMotion(r),
            } as any
          }
          activeStyle={{ opacity: 0.82 } as any}
        >
          <View style={{ flexDirection: "row" }}>
            {cells.map((cell) => (
              <View style={{ flex: 1, gap: 3 }}>
                <Txt size={11.5} tone="muted">
                  {cell.label}
                </Txt>
                <Txt size={17} weight={700} numberOfLines={1}>
                  {cell.value}
                </Txt>
              </View>
            ))}
          </View>
          {summary.topShow ? (
            <Txt size={12.5} tone="muted" numberOfLines={1}>
              最常听 · {summary.topShow.name} · {formatMinutes(summary.topShow.seconds)}
            </Txt>
          ) : (
            <View
              role="button"
              accessibilityLabel="去电台"
              onPress={() => navigateTab("radio")}
              style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between" }}
            >
              <Txt size={12.5} tone="muted">
                还没有收听记录
              </Txt>
              <Txt size={12.5} weight={600} color={p.accent}>
                去电台
              </Txt>
            </View>
          )}
        </View>
      </View>
    );
  };
}

function CalendarPredictionRow(props: { pred: ReleasePrediction; todayMs: number; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pred = props.pred;
    const due = relativeDayLabel(pred.dueMs, props.todayMs);
    const basis =
      pred.overdueDays > 0
        ? `已延期 ${pred.overdueDays} 天`
        : pred.basis === "weekday"
          ? "每周更新"
          : `约 ${pred.stepDays} 天`;
    return (
      <View
        role="button"
        accessibilityLabel={`打开节目 ${pred.sub.title}`}
        testID={props.testID}
        onPress={() => openPodcastShow(pred.sub.id)}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingVertical: 7,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.7 } as any}
      >
        <Cover
          title={pred.sub.title}
          artwork={pred.sub.imageUrl || undefined}
          size={42}
          shape="square"
          radius={12}
          glyphSize={16}
          tone={podcastTone(pred.sub.id)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={14.5} weight={600} numberOfLines={1}>
            {pred.sub.title}
          </Txt>
          <Txt size={12} tone="muted" numberOfLines={1}>
            {`预计 ${due} · ${basis}`}
          </Txt>
        </View>
        <Icon name="chevron-right" size={15} color={p.dim} />
      </View>
    );
  };
}

function CalendarModule(props: { styleKey: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const now = Date.now();
    const preds = releasePredictions(podcastSubscriptions(), now);
    if (preds.length === 0) return null;
    const header = (
      <SectionHeader title="更新日历" actionLabel="日历" onAction={() => openScreen("android-calendar")} actionTestID="android-home-calendar" />
    );
    if (props.styleKey === "week") {
      const todayStart = dayStart(now);
      const week = [0, 1, 2, 3, 4, 5, 6].map((i) => {
        const ms = todayStart + i * DAY_MS;
        const d = new Date(ms);
        return {
          ms,
          day: d.getDate(),
          weekDay: ["日", "一", "二", "三", "四", "五", "六"][d.getDay()],
          count: preds.filter((pred) => dayStart(pred.dueMs) === ms).length,
        };
      });
      const inWeek = preds.filter((pred) => pred.dueMs >= todayStart && pred.dueMs < todayStart + 7 * DAY_MS).slice(0, 3);
      return (
        <View style={{ gap: 6 }}>
          {header}
          <View style={{ borderRadius: r.cardRadius, backgroundColor: p.panel2, paddingVertical: 12, paddingHorizontal: 12, gap: 8 }}>
            <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
              {week.map((day) => (
                <View style={{ alignItems: "center", gap: 4, flex: 1 }}>
                  <Txt size={10.5} tone="muted">
                    {day.weekDay}
                  </Txt>
                  <View
                    style={{
                      width: 28,
                      height: 28,
                      borderRadius: 14,
                      backgroundColor: day.count > 0 ? p.accent : "transparent",
                      alignItems: "center",
                      justifyContent: "center",
                    }}
                  >
                    <Txt size={12} weight={day.count > 0 ? 700 : 500} color={day.count > 0 ? p.on_accent : p.soft}>
                      {day.day}
                    </Txt>
                  </View>
                </View>
              ))}
            </View>
            {inWeek.map((pred) => (
              <CalendarPredictionRow pred={pred} todayMs={now} testID={`android-home-calendar-${pred.sub.id}`} />
            ))}
          </View>
          {inWeek.length === 0 ? <StatusLine text="近 7 天没有预测更新" testID="android-home-calendar-empty" /> : null}
        </View>
      );
    }
    return (
      <View style={{ gap: 4 }}>
        {header}
        {preds.slice(0, 3).map((pred) => (
          <CalendarPredictionRow pred={pred} todayMs={now} testID={`android-home-calendar-${pred.sub.id}`} />
        ))}
      </View>
    );
  };
}

function InboxModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const items = inboxItems();
    const unread = items.filter((item) => item.unread).length;
    if (items.length === 0 || unread === 0) return null;
    return (
      <View
        role="button"
        accessibilityLabel={`打开待听摘要，${unread} 个待听新集`}
        testID="android-home-inbox"
        onPress={() => openScreen("android-inbox")}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 14,
            paddingHorizontal: 16,
            paddingVertical: 14,
            borderRadius: r.cardRadius,
            backgroundColor: p.panel2,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.78 } as any}
      >
        <Txt size={26} weight={800} color={p.accent}>
          {String(unread)}
        </Txt>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={14.5} weight={600} numberOfLines={1}>
            待听新集
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1}>
            {`${items.length} 个节目`}
          </Txt>
        </View>
        <Icon name="chevron-right" size={17} color={p.dim} />
      </View>
    );
  };
}

function ReplayModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const log = listeningLog();
    const subs = podcastSubscriptions();
    const seen = new Set<string>();
    const items: EpisodeRef[] = [];
    for (let i = log.finished.length - 1; i >= 0 && items.length < 5; i--) {
      const entry = log.finished[i];
      if (!entry || seen.has(entry.episodeId)) continue;
      seen.add(entry.episodeId);
      const ref = resolveEpisodeRef(subs, entry.episodeId);
      if (ref && episodePlayable(ref.item)) items.push(ref);
    }
    if (items.length === 0) return null;
    return (
      <View style={{ gap: 8 }}>
        <SectionHeader title="再听一遍" />
        <HorizontalRail>
          {items.map((ref) => (
            <View
              role="button"
              accessibilityLabel={`重听 ${ref.item.title}`}
              testID={`android-home-replay-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
              onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
              style={{ width: 132, gap: 6, ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.72 } as any}
            >
              <Cover
                title={ref.item.title || ref.sub.title}
                artwork={ref.item.imageUrl || ref.sub.imageUrl || undefined}
                size={132}
                shape="square"
                radius={16}
                glyphSize={30}
                tone={podcastTone(ref.sub.id)}
              />
              <Txt size={13.5} weight={600} numberOfLines={2} leading={18}>
                {ref.item.title}
              </Txt>
              <Txt size={11.5} tone="muted" numberOfLines={1}>
                {ref.sub.title}
              </Txt>
            </View>
          ))}
        </HorizontalRail>
      </View>
    );
  };
}

function VocabModule() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const study = studyStore();
    const learning = study.vocab.filter((item) => item.status === STATUS_LEARNING);
    if (learning.length === 0) return null;
    const first = learning[0];
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="复习生词" actionLabel="复习" onAction={() => openScreen("study")} actionTestID="android-home-vocab-review" />
        <View
          role="button"
          accessibilityLabel={`复习 ${learning.length} 个生词`}
          testID="android-home-vocab"
          onPress={() => openScreen("study")}
          style={
            {
              gap: 6,
              paddingHorizontal: 16,
              paddingVertical: 14,
              borderRadius: r.cardRadius,
              backgroundColor: p.panel2,
              ...pressMotion(r),
            } as any
          }
          activeStyle={{ opacity: 0.78 } as any}
        >
          <View style={{ flexDirection: "row", alignItems: "baseline", gap: 8 }}>
            <Txt size={18} weight={700} numberOfLines={1} style={{ flex: 1 }}>
              {first.word}
            </Txt>
            <Txt size={12} tone="muted" numberOfLines={1}>
              {`共 ${learning.length} 个`}
            </Txt>
          </View>
          {first.meaning ? (
            <Txt size={12.5} tone="muted" numberOfLines={1}>
              {first.meaning}
            </Txt>
          ) : null}
        </View>
      </View>
    );
  };
}

function Shortcut(props: { icon: IconName; label: string; onPress: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            width: "48%",
            flexGrow: 1,
            flexDirection: "row",
            alignItems: "center",
            gap: 10,
            height: 58,
            paddingHorizontal: 12,
            borderRadius: 16,
            backgroundColor: p.panel2,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.75 } as any}
      >
        <IconBadge icon={props.icon} size={34} />
        <Txt size={14} weight={600} numberOfLines={1} style={{ flex: 1 }}>
          {props.label}
        </Txt>
      </View>
    );
  };
}

function ShortcutsModule() {
  return () => {
    return (
      <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 10 }}>
        <Shortcut icon="library" label="全部节目" onPress={() => openScreen("android-all-shows")} testID="android-home-shortcut-shows" />
        <Shortcut icon="queue" label="更新日历" onPress={() => openScreen("android-calendar")} testID="android-home-shortcut-calendar" />
        <Shortcut icon="heart" label="收藏" onPress={() => homeFilter.set("favorites")} testID="android-home-shortcut-favorites" />
        <Shortcut icon="radio" label="电台" onPress={() => navigateTab("radio")} testID="android-home-shortcut-radio" />
      </View>
    );
  };
}

function PluginSlot(props: { slot: "home.picks" | "home.headlines" }) {
  return () => {
    const active = activeSlotPlugins(props.slot);
    if (active.length === 0) return null;
    return (
      <>
        {active.map((plugin) => {
          const cfg = plugin.manifest.declarative as DeclarativeSlotConfig;
          const picks = pickStationsForSlot(cfg, stations());
          if (picks.length === 0) return null;
          return (
            <View testID={`android-home-slot-${plugin.manifest.id}`} style={{ gap: 8 }}>
              <SectionHeader title={cfg.title} actionLabel={plugin.manifest.name} onAction={() => openScreen("android-plugin-management")} />
              <HorizontalRail testID={`android-home-slot-rail-${plugin.manifest.id}`}>
                {picks.slice(0, 12).map((station) => (
                  <StationTile
                    station={station}
                    size={126}
                    testID={`android-home-slot-pick-${plugin.manifest.id}-${station.id}`}
                    onPress={() => playStation(station, picks, { openPlayer: true })}
                  />
                ))}
              </HorizontalRail>
            </View>
          );
        })}
      </>
    );
  };
}

function MusicEntry() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const availability = musicAvailability();
    if (!availability.available) return null;
    return (
      <View
        role="button"
        accessibilityLabel="打开音乐"
        testID="android-home-music"
        onPress={() => openScreen("music")}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingHorizontal: 14,
            paddingVertical: 12,
            borderRadius: r.cardRadius,
            backgroundColor: p.panel2,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.78 } as any}
      >
        <IconBadge icon="disc" />
        <Txt font="title" size={16} weight={700} style={{ flex: 1 }}>
          音乐
        </Txt>
        <Icon name="chevron-right" size={18} color={p.dim} />
      </View>
    );
  };
}

function DiscoverEntry() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel="打开发现"
        testID="android-home-discover"
        onPress={() => openScreen("android-discover")}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingHorizontal: 14,
            paddingVertical: 14,
            borderRadius: r.cardRadius,
            backgroundColor: p.panel2,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.78 } as any}
      >
        <IconBadge icon="search" />
        <Txt font="title" size={16} weight={700} style={{ flex: 1 }}>
          发现
        </Txt>
        <Icon name="chevron-right" size={18} color={p.dim} />
      </View>
    );
  };
}

function YourShows() {
  return () => {
    const r = resolvedTheme();
    const subs = podcastSubscriptions();
    if (subs.length === 0) return null;
    return (
      <View style={{ gap: 8 }}>
        <SectionHeader title="你的节目" actionLabel="全部" onAction={() => openScreen("android-all-shows")} actionTestID="android-home-shows-all" />
        <HorizontalRail>
          {subs.slice(0, 12).map((sub) => (
            <View
              role="button"
              accessibilityLabel={`打开节目 ${sub.title}`}
              testID={`android-home-show-${sub.id}`}
              onPress={() => openPodcastShow(sub.id)}
              style={{ width: 104, gap: 6, ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.72 } as any}
            >
              <Cover
                title={sub.title}
                artwork={sub.imageUrl || undefined}
                size={104}
                shape="square"
                radius={14}
                glyphSize={30}
                tone={podcastTone(sub.id)}
              />
              <Txt size={13} weight={600} numberOfLines={2} leading={17}>
                {sub.title}
              </Txt>
              <Txt size={11.5} tone="muted" numberOfLines={1}>
                {sub.items.length} 集
              </Txt>
            </View>
          ))}
        </HorizontalRail>
      </View>
    );
  };
}

function LatestEpisodes() {
  return () => {
    const latest = latestPodcastEpisodes(podcastSubscriptions(), 6);
    if (latest.length === 0) return null;
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader title="最近更新" actionLabel="全部" onAction={() => openScreen("android-all-shows")} />
        {latest.map((ref) => (
          <EpisodeRow
            testID={`android-home-latest-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
            episode={ref}
            showSubtitle
            onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
          />
        ))}
      </View>
    );
  };
}

function RecentRadio() {
  return () => {
    const catalog = stations();
    if (catalog.length === 0) return null;
    const historyStations = history().map(stationById).filter((s): s is RadioStation => Boolean(s));
    const list = historyStations.length > 0 ? historyStations.slice(0, 4) : topStations(catalog, 4);
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader
          title={historyStations.length > 0 ? "最近收听" : "精选电台"}
          actionLabel="全部"
          onAction={() => navigateTab("radio")}
          actionTestID="android-home-radio-all"
        />
        {list.map((station) => (
          <StationRow
            testID={`android-home-radio-${station.id}`}
            station={station}
            showFollow={false}
            showFavorite={false}
            onPlay={(st) => playStation(st, list, { openPlayer: true })}
          />
        ))}
      </View>
    );
  };
}

function FilterResult() {
  return () => {
    const filter = homeFilter();
    const subs = podcastSubscriptions();
    if (filter === "episodes") {
      const episodes = allPodcastEpisodes(subs);
      return (
        <View style={{ gap: 4 }}>
          <SectionHeader title={`单集 ${episodes.length}`} />
          {episodes.length === 0 ? (
            <EmptyState
              title="还没有单集"
              actionLabel="去资料库"
              onAction={() => navigateTab("library")}
              testID="android-home-episodes-empty"
            />
          ) : (
            episodes.slice(0, 30).map((ref) => (
              <EpisodeRow
                episode={ref}
                showSubtitle
                onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
              />
            ))
          )}
        </View>
      );
    }
    if (filter === "favorites") {
      const favs = favorites().map(stationById).filter((s): s is RadioStation => Boolean(s));
      const savedRefs = episodeFavorites()
        .map((f) => findEpisodeRef(f.subId, f.guid))
        .filter((ref): ref is NonNullable<typeof ref> => Boolean(ref))
        .map((ref) => ({ sub: ref.sub, item: ref.item }));
      const total = favs.length + savedRefs.length;
      return (
        <View style={{ gap: 4 }}>
          <SectionHeader title={`收藏 ${total}`} />
          {total === 0 ? (
            <EmptyState
              title="还没有收藏"
              actionLabel="查看收藏"
              onAction={() => openScreen("android-favorites")}
              testID="android-home-favorites-empty"
            />
          ) : (
            <>
              {savedRefs.length > 0 ? (
                <>
                  <Txt size={12} weight={600} tone="dim" style={{ paddingTop: 2 }}>
                    {`单集 ${savedRefs.length}`}
                  </Txt>
                  {savedRefs.map((ref) => (
                    <EpisodeRow
                      episode={ref}
                      showSubtitle
                      testID={`android-home-favorite-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
                      onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
                    />
                  ))}
                </>
              ) : null}
              {favs.length > 0 ? (
                <>
                  {savedRefs.length > 0 ? (
                    <Txt size={12} weight={600} tone="dim" style={{ paddingTop: 6 }}>
                      {`电台 ${favs.length}`}
                    </Txt>
                  ) : null}
                  {favs.map((station) => (
                    <StationRow
                      station={station}
                      testID={`android-home-favorite-station-${station.id}`}
                      onPlay={(st) => playStation(st, favs, { openPlayer: true })}
                    />
                  ))}
                </>
              ) : null}
            </>
          )}
        </View>
      );
    }
    const followedStations = followed().map(stationById).filter((s): s is RadioStation => Boolean(s));
    const pool = followedStations.length > 0 ? followedStations : topStations(stations(), 20);
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader
          title={followedStations.length > 0 ? `订阅电台 ${followedStations.length}` : "精选电台"}
          actionLabel="全部"
          onAction={() => navigateTab("radio")}
        />
        {pool.length === 0 ? (
          <EmptyState title="还没有电台" actionLabel="同步目录" onAction={() => openScreen("android-discover")} />
        ) : (
          pool.map((station) => (
            <StationRow
              station={station}
              showFollow
              showFavorite={false}
              onPlay={(st) => playStation(st, pool, { openPlayer: true })}
            />
          ))
        )}
      </View>
    );
  };
}

function renderHomeModule(key: HomeModuleKey, styleKey: string) {
  switch (key) {
    case "Hero":
      return <HeroResumeCard />;
    case "Resume":
      return <ResumeModule styleKey={styleKey} />;
    case "Queue":
      return <QueueModule styleKey={styleKey} />;
    case "Inbox":
      return <InboxModule />;
    case "Shows":
      return <YourShows />;
    case "Latest":
      return <LatestEpisodes />;
    case "Replay":
      return <ReplayModule />;
    case "Shortcuts":
      return <ShortcutsModule />;
    case "Discover":
      return <DiscoverEntry />;
    case "Calendar":
      return <CalendarModule styleKey={styleKey} />;
    case "Stats":
      return <StatsModule styleKey={styleKey} />;
    case "Vocab":
      return <VocabModule />;
    case "Music":
      return <MusicEntry />;
    case "Radio":
      return <RecentRadio />;
    case "Heatmap":
      return <HeatmapModule />;
    case "Milestone":
      return <MilestoneModule />;
    case "Categories":
      return <CategoriesModule />;
    case "Achievements":
      return <AchievementsModule />;
    case "YearMonths":
      return <YearMonthsModule />;
    case "RandomPick":
      return <RandomPickModule />;
  }
}

function HomeBody() {
  return () => {
    const subs = podcastSubscriptions();
    const catalog = stations();
    const filter = homeFilter();
    const episodeCount = subs.reduce((sum, sub) => sum + sub.items.length, 0);
    const hasPodcasts = subs.length > 0 && episodeCount > 0;
    const hasAnything =
      subs.length > 0 ||
      catalog.length > 0 ||
      Boolean(track()) ||
      history().length > 0 ||
      favorites().length > 0 ||
      episodeFavorites().length > 0;
    const layout = homeLayoutState();
    const hidden = parseHidden(layout.hidden);
    const blocked = new Set<HomeModuleKey>();
    if (!musicAvailability().available) blocked.add("Music");
    const visible = visibleLayout(layout.order, excludedSet(hidden, blocked));
    const filters: Array<{ id: HomeFilter; label: string }> = [
      { id: "all", label: "全部" },
      { id: "episodes", label: `单集 ${episodeCount}` },
      { id: "radio", label: "电台" },
      { id: "favorites", label: `收藏 ${favorites().length + episodeFavorites().length}` },
    ];

    return (
      <>
        <Scroll
          testID="android-home-filters"
          horizontal
          style={{ width: "100%", flexGrow: 0, flexShrink: 0 }}
          contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8 } as any}
        >
          {filters.map((item) => (
            <Chip
              label={item.label}
              selected={filter === item.id}
              testID={`android-home-filter-${item.id}`}
              onPress={() => homeFilter.set(item.id)}
            />
          ))}
        </Scroll>

        {!hasAnything ? (
          <EmptyState
            title="还没有内容"
            actionLabel="去发现"
            onAction={() => openScreen("android-discover")}
            testID="android-home-empty"
          />
        ) : filter !== "all" ? (
          <FilterResult />
        ) : (
          <>
            {visible.map((key) => renderHomeModule(key, styleOf(layout.styles, key)))}
            <PluginSlot slot="home.headlines" />
            <PluginSlot slot="home.picks" />

            {!hasPodcasts && catalog.length > 0 ? (
              <StatusLine text="还没有播客单集" testID="android-home-no-podcast" />
            ) : null}
          </>
        )}
      </>
    );
  };
}

export function AndroidHomePage() {
  void ensureLibraryBoot();
  void ensureHomeLayout();
  return () => {
    const r = resolvedTheme();
    return (
      <View style={{ flex: 1, position: "relative" }}>
        <MobileScroll testID="android-home-scroll" gap={16}>
          <TopBar
            mode="me"
            testID="android-home-topbar"
            right={
              <>
                <CircleButton
                  icon="theme"
                  label={r.mode === "dark" ? "切换到亮色" : "切换到暗色"}
                  testID="android-home-appearance"
                  onPress={() => setAppearance(r.mode === "dark" ? "light" : "dark")}
                />
                <HomeModulesEntryButton />
                <CircleButton icon="settings" label="设置" testID="android-home-settings" onPress={() => openScreen("android-settings")} />
              </>
            }
          />
          <SearchEntry placeholder="搜索节目、单集、电台" testID="android-home-search" onPress={() => openScreen("android-search")} />
          <HomeBody />
        </MobileScroll>
        <HomeModulesSheet />
      </View>
    );
  };
}
