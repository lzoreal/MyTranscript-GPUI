import { Scroll, View, signal } from "nsh";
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
import { ensureLibraryBoot } from "../library/state";
import type { IconName } from "../../ui";
import { Chip, Cover, Icon, StationRow, Txt, pressMotion } from "../../ui";
import {
  allPodcastEpisodes,
  formatMinutes,
  latestPodcastEpisodes,
  musicAvailability,
  openPodcastShow,
  playPodcastEpisode,
  podcastTone,
  resumeEpisodes,
  stationMeta,
  summarizeListening,
  topStations,
  type EpisodeRef,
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

function ResumeShelf() {
  return () => {
    const subs = podcastSubscriptions();
    const log = listeningLog();
    const items = resumeEpisodes(subs, log, 5);
    if (items.length === 0) return null;
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader
          title="继续收听"
          actionLabel="历史"
          onAction={() => openScreen("android-history")}
          actionTestID="android-home-resume-history"
        />
        {items.map((ref: EpisodeRef) => (
          <EpisodeRow
            testID={`android-home-resume-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
            episode={ref}
            showSubtitle
            onPress={() => playPodcastEpisode(ref.sub, ref.item, { openPlayer: true })}
          />
        ))}
      </View>
    );
  };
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

function QueueNext() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = queue();
    const current = queueIndex();
    const curId = track()?.id;
    if (list.length < 2) return null;
    const start = current >= 0 ? current : 0;
    const ordered: Array<{ item: (typeof list)[number]; index: number }> = [];
    for (let step = 1; step < list.length && ordered.length < 3; step++) {
      const idx = (start + step) % list.length;
      const item = list[idx];
      if (!item || item.id === curId) continue;
      ordered.push({ item, index: idx });
    }
    if (ordered.length === 0) return null;
    return (
      <View style={{ gap: 4 }}>
        <SectionHeader title="接下来播放" actionLabel="队列" onAction={() => openScreen("android-queue")} actionTestID="android-home-queue" />
        {ordered.map(({ item, index }) => (
          <View
            role="button"
            accessibilityLabel={`播放 ${item.title}`}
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

function InsightsCard() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const log = listeningLog();
    const summary = summarizeListening(log.entries, log.finished, Date.now());
    const cells: Array<{ label: string; value: string }> = [
      { label: "今日", value: formatMinutes(summary.todaySec) },
      { label: "本月", value: formatMinutes(summary.monthSec) },
      { label: "连续", value: `${summary.streakDays} 天` },
    ];
    return (
      <View style={{ gap: 6 }}>
        <SectionHeader title="收听小结" actionLabel="统计" onAction={() => openScreen("android-stats")} actionTestID="android-home-stats" />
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
      return (
        <View style={{ gap: 4 }}>
          <SectionHeader title={`收藏 ${favs.length}`} />
          {favs.length === 0 ? (
            <EmptyState
              title="还没有收藏电台"
              actionLabel="去电台"
              onAction={() => navigateTab("radio")}
              testID="android-home-favorites-empty"
            />
          ) : (
            favs.map((station) => (
              <StationRow
                station={station}
                onPlay={(st) => playStation(st, favs, { openPlayer: true })}
              />
            ))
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

function HomeBody() {
  return () => {
    const subs = podcastSubscriptions();
    const catalog = stations();
    const filter = homeFilter();
    const episodeCount = subs.reduce((sum, sub) => sum + sub.items.length, 0);
    const hasPodcasts = subs.length > 0 && episodeCount > 0;
    const hasAnything = subs.length > 0 || catalog.length > 0 || Boolean(track()) || history().length > 0 || favorites().length > 0;
    const filters: Array<{ id: HomeFilter; label: string }> = [
      { id: "all", label: "全部" },
      { id: "episodes", label: `单集 ${episodeCount}` },
      { id: "radio", label: "电台" },
      { id: "favorites", label: `收藏 ${favorites().length}` },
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
            <HeroResumeCard />
            <ResumeShelf />
            <RecentStationResume />

            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 10 }}>
              <Shortcut icon="library" label="全部节目" onPress={() => openScreen("android-all-shows")} testID="android-home-shortcut-shows" />
              <Shortcut icon="queue" label="更新日历" onPress={() => openScreen("android-calendar")} testID="android-home-shortcut-calendar" />
              <Shortcut icon="heart" label="收藏" onPress={() => homeFilter.set("favorites")} testID="android-home-shortcut-favorites" />
              <Shortcut icon="radio" label="电台" onPress={() => navigateTab("radio")} testID="android-home-shortcut-radio" />
            </View>

            <DiscoverEntry />
            <MusicEntry />

            <PluginSlot slot="home.headlines" />
            <QueueNext />
            <InsightsCard />
            <YourShows />
            <LatestEpisodes />
            <PluginSlot slot="home.picks" />
            <RecentRadio />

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
  return () => {
    const r = resolvedTheme();
    return (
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
              <CircleButton icon="settings" label="设置" testID="android-home-settings" onPress={() => openScreen("android-settings")} />
            </>
          }
        />
        <SearchEntry placeholder="搜索节目、单集、电台" testID="android-home-search" onPress={() => openScreen("android-search")} />
        <HomeBody />
      </MobileScroll>
    );
  };
}
