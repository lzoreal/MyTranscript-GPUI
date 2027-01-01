import { Scroll, View, signal } from "nsh";
import { CATEGORIES } from "../../data/content";
import {
  jumpToCategory,
  openScreen,
  playStation,
  podcastSubscriptions,
  radioSync,
  resolvedTheme,
  stations,
  syncRadioCatalog,
} from "../../store";
import { Chip, StationRow, Txt } from "../../ui";
import { openPodcastShow, topStations } from "./adapters";
import {
  CircleButton,
  EmptyState,
  HorizontalRail,
  MobileScroll,
  PillButton,
  SectionHeader,
  SearchEntry,
  ShowRow,
  StationTile,
  StatusLine,
  TopBar,
} from "./components";

const discoverCategory = signal<string | null>(null);

function syncStatusText(): string {
  const sync = radioSync();
  if (sync.status === "syncing") return "正在同步电台目录";
  if (sync.status === "updated") return sync.source === "delta" ? `已更新 · 增量 ${sync.appliedDeltas}` : "已更新 · 完整目录";
  if (sync.status === "up-to-date") return "目录已是最新";
  if (sync.status === "error") return sync.error || "目录同步失败";
  return "";
}

function CatalogBody() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const catalog = stations();
    const selected = discoverCategory();
    const selectedLabel = selected ? CATEGORIES.find((c) => c.id === selected)?.label ?? selected : "";
    const pool = selected ? catalog.filter((station) => station.categories.includes(selected)) : catalog;
    const sync = radioSync();
    const syncBusy = sync.status === "syncing";
    const syncText = syncStatusText();
    const ranked = topStations(pool, 8);
    const collectionCategories = selected
      ? CATEGORIES.filter((c) => c.id === selected)
      : CATEGORIES.map((c) => ({
          ...c,
          count: catalog.filter((station) => station.categories.includes(c.id)).length,
        }))
          .filter((c) => c.count > 0)
          .sort((a, b) => b.count - a.count)
          .slice(0, 4);
    const subs = podcastSubscriptions();
    const explore = pool.slice(0, 12);

    return (
      <>
        <Scroll
          testID="android-discover-chips"
          horizontal
          style={{ width: "100%", flexGrow: 0, flexShrink: 0 }}
          contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8 } as any}
        >
          {CATEGORIES.map((category) => (
            <Chip
              label={category.label}
              selected={selected === category.id}
              testID={`android-discover-chip-${category.id}`}
              onPress={() => discoverCategory.set(selected === category.id ? null : category.id)}
            />
          ))}
        </Scroll>

        {syncText ? (
          <StatusLine text={syncText} tone={sync.status === "error" ? "danger" : "muted"} testID="android-discover-sync-status" />
        ) : null}

        {selected ? (
          <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
            <Txt size={12.5} tone="muted" style={{ flex: 1 }} testID="android-discover-filter-summary">
              {pool.length > 0 ? `已筛选「${selectedLabel}」· ${pool.length} 个电台` : `「${selectedLabel}」暂无电台`}
            </Txt>
            <View
              role="button"
              accessibilityLabel="清除筛选"
              testID="android-discover-clear-filter"
              onPress={() => discoverCategory.set(null)}
              style={{ paddingVertical: 4, paddingLeft: 8 }}
            >
              <Txt size={12.5} weight={600} color={p.accent}>
                清除筛选
              </Txt>
            </View>
          </View>
        ) : null}

        {catalog.length === 0 ? (
          <EmptyState
            title="还没有电台目录"
            actionLabel={syncBusy ? "同步中" : "同步目录"}
            onAction={() => {
              if (!syncBusy) void syncRadioCatalog();
            }}
            testID="android-discover-empty"
          />
        ) : pool.length === 0 ? (
          <EmptyState
            title="该分类暂无电台"
            actionLabel="清除筛选"
            onAction={() => discoverCategory.set(null)}
            testID="android-discover-category-empty"
          />
        ) : (
          <>
            {ranked.length > 0 ? (
              <View style={{ gap: 8 }}>
                <SectionHeader title="排行榜" />
                <HorizontalRail testID="android-discover-rank-rail">
                  {ranked.map((station, index) => (
                    <StationTile
                      station={station}
                      rank={index + 1}
                      size={124}
                      testID={`android-discover-rank-${station.id}`}
                      onPress={() => playStation(station, ranked, { openPlayer: true })}
                    />
                  ))}
                </HorizontalRail>
              </View>
            ) : null}

            {subs.length > 0 ? (
              <View style={{ gap: 4 }}>
                <SectionHeader title="我的播客" actionLabel="全部" onAction={() => openScreen("android-all-shows")} />
                {subs.slice(0, 4).map((sub) => (
                  <ShowRow
                    sub={sub}
                    testID={`android-discover-show-${sub.id}`}
                    onPress={() => openPodcastShow(sub.id)}
                  />
                ))}
              </View>
            ) : null}

            {collectionCategories.map((category) => {
              const members = catalog.filter((station) => station.categories.includes(category.id));
              if (members.length === 0) return null;
              const picks = topStations(members, 6);
              return (
                <View style={{ gap: 8 }}>
                  <SectionHeader
                    title={`精选合集 · ${category.label}`}
                    actionLabel="全部"
                    actionTestID={`android-discover-collection-all-${category.id}`}
                    onAction={() => jumpToCategory(category.id)}
                  />
                  <HorizontalRail testID={`android-discover-collection-${category.id}`}>
                    {picks.map((station) => (
                      <StationTile
                        station={station}
                        size={112}
                        testID={`android-discover-collection-${category.id}-${station.id}`}
                        onPress={() => playStation(station, picks, { openPlayer: true })}
                      />
                    ))}
                  </HorizontalRail>
                </View>
              );
            })}

            <View style={{ gap: 4 }}>
              <SectionHeader
                title={`目录探索 · ${pool.length}`}
                actionLabel="查看全部"
                actionTestID="android-discover-explore-all"
                onAction={() => jumpToCategory(selected ?? "all")}
              />
              {explore.map((station) => (
                <StationRow
                  station={station}
                  testID={`android-discover-row-${station.id}`}
                  onPlay={(st) => playStation(st, explore, { openPlayer: true })}
                />
              ))}
              {pool.length > explore.length ? (
                <View style={{ alignItems: "center", paddingTop: 8 }}>
                  <PillButton
                    label={`查看全部 ${pool.length} 个`}
                    testID="android-discover-more"
                    onPress={() => jumpToCategory(selected ?? "all")}
                  />
                </View>
              ) : null}
            </View>
          </>
        )}
      </>
    );
  };
}

export function AndroidDiscoverPage() {
  return () => {
    const r = resolvedTheme();
    return (
      <MobileScroll testID="android-discover-scroll" gap={16}>
        <TopBar
          mode="me"
          testID="android-discover-topbar"
          right={
            <>
              <CircleButton
                icon="repeat"
                label="刷新目录"
                testID="android-discover-refresh"
                active={radioSync().status === "syncing"}
                onPress={() => {
                  if (radioSync().status !== "syncing") void syncRadioCatalog();
                }}
              />
              <CircleButton icon="settings" label="设置" testID="android-discover-settings" onPress={() => openScreen("android-settings")} />
            </>
          }
        />
        <SearchEntry placeholder="搜索节目、单集、电台" testID="android-discover-search" onPress={() => openScreen("android-search")} />
        <CatalogBody />
      </MobileScroll>
    );
  };
}
