import { Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import { CATEGORIES } from "../../data/content";
import { goBack, navigateTab, openScreen, playStation, podcastSubscriptions, resolvedTheme, stations } from "../../store";
import { Chip, IconButton, StationRow, Txt } from "../../ui";
import { openPodcastShow, searchCatalogStations, searchPodcastShows } from "./adapters";
import { EmptyState, MobileScroll, PillButton, SectionHeader, ShowRow, StatusLine, TopBar } from "./components";

type ShowsScope = "all" | "podcast" | "radio";
const PAGE_SIZE = 60;
const allShowsScope = signal<ShowsScope>("all");
const allShowsQuery = signal("");
const allShowsCategory = signal<string | null>(null);
const allShowsLimit = signal(PAGE_SIZE);

export function AndroidAllShowsPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const scope = allShowsScope();
    const rawQuery = allShowsQuery();
    const q = rawQuery.trim();
    const category = allShowsCategory();
    const subs = podcastSubscriptions();
    const catalog = stations();

    const matchedShows = q ? searchPodcastShows(subs, q) : subs;
    const showsVisible = scope === "all" || scope === "podcast";
    const stationsVisible = scope === "all" || scope === "radio";
    const effectiveCategory = stationsVisible ? category : null;
    const categoryPool = effectiveCategory ? catalog.filter((station) => station.categories.includes(effectiveCategory)) : catalog;
    const matchedStations = q ? searchCatalogStations(q, categoryPool) : categoryPool;
    const limit = allShowsLimit();
    const visibleShows = matchedShows.slice(0, limit);
    const visibleStations = matchedStations.slice(0, limit);
    const totalMatched = (showsVisible ? matchedShows.length : 0) + (stationsVisible ? matchedStations.length : 0);
    const shownTotal = (showsVisible ? visibleShows.length : 0) + (stationsVisible ? visibleStations.length : 0);
    const hasMore =
      (showsVisible && matchedShows.length > visibleShows.length) ||
      (stationsVisible && matchedStations.length > visibleStations.length);

    const scopes: Array<{ id: ShowsScope; label: string }> = [
      { id: "all", label: `全部 ${subs.length + catalog.length}` },
      { id: "podcast", label: `播客 ${subs.length}` },
      { id: "radio", label: `电台 ${catalog.length}` },
    ];

    return (
      <MobileScroll testID="android-all-shows-scroll" gap={14}>
        <TopBar mode="back" title="全部节目" subtitle={`播客 ${subs.length} · 电台 ${catalog.length}`} onBack={goBack} testID="android-all-shows-topbar" />

        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View style={{ flex: 1 }}>
            <Input
              testID="android-all-shows-search"
              value={rawQuery}
              placeholder="搜索节目或电台"
              onChange={(e: { value: string }) => {
                allShowsQuery.set(e.value);
                allShowsLimit.set(PAGE_SIZE);
              }}
              style={{
                height: 44,
                paddingHorizontal: 15,
                borderRadius: 999,
                backgroundColor: p.panel2,
                color: p.ink,
                placeholderColor: p.dim,
                caretColor: p.accent,
                fontSize: 14,
                fontFamily: r.typography.ui,
              }}
            />
          </View>
          {rawQuery.length > 0 ? (
            <IconButton
              icon="x"
              label="清除搜索"
              testID="android-all-shows-clear"
              size={38}
              iconSize={16}
              tone="muted"
              onPress={() => {
                allShowsQuery.set("");
                allShowsLimit.set(PAGE_SIZE);
              }}
            />
          ) : null}
        </View>

        <Scroll
          testID="android-all-shows-scopes"
          horizontal
          style={{ width: "100%", flexGrow: 0, flexShrink: 0 }}
          contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8 } as any}
        >
          {scopes.map((item) => (
            <View
              role="button"
              accessibilityLabel={item.label}
              accessibilityState={{ selected: scope === item.id }}
              testID={`android-all-shows-scope-${item.id}`}
              onPress={() => {
                allShowsScope.set(item.id);
                allShowsLimit.set(PAGE_SIZE);
              }}
              style={{
                height: 32,
                paddingHorizontal: 13,
                borderRadius: 999,
                backgroundColor: scope === item.id ? p.accent : p.panel2,
                alignItems: "center",
                justifyContent: "center",
              }}
            >
              <Txt size={13} weight={scope === item.id ? 600 : 500} color={scope === item.id ? p.on_accent : p.soft}>
                {item.label}
              </Txt>
            </View>
          ))}
        </Scroll>

        {stationsVisible ? (
          <Scroll
            testID="android-all-shows-categories"
            horizontal
            style={{ width: "100%", flexGrow: 0, flexShrink: 0 }}
            contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8 } as any}
          >
            {CATEGORIES.map((cat) => (
              <Chip
                label={cat.label}
                selected={category === cat.id}
                testID={`android-all-shows-category-${cat.id}`}
                onPress={() => {
                  allShowsCategory.set(category === cat.id ? null : cat.id);
                  allShowsLimit.set(PAGE_SIZE);
                }}
              />
            ))}
          </Scroll>
        ) : null}

        {q || effectiveCategory ? (
          <Txt size={12.5} tone="muted" testID="android-all-shows-summary">
            匹配 {totalMatched} 项
          </Txt>
        ) : null}

        {showsVisible ? (
          <View style={{ gap: 2 }}>
            <SectionHeader title={`播客 ${matchedShows.length}`} />
            {matchedShows.length === 0 ? (
              subs.length === 0 ? (
                <EmptyState
                  title="还没有订阅播客"
                  actionLabel="去资料库"
                  onAction={() => navigateTab("library")}
                  testID="android-all-shows-podcast-empty"
                />
              ) : (
                <StatusLine text="没有匹配的播客" testID="android-all-shows-podcast-none" />
              )
            ) : (
              visibleShows.map((sub) => (
                <ShowRow
                  sub={sub}
                  testID={`android-all-shows-podcast-${sub.id}`}
                  onPress={() => openPodcastShow(sub.id)}
                />
              ))
            )}
          </View>
        ) : null}

        {stationsVisible ? (
          <View style={{ gap: 2 }}>
            <SectionHeader title={`电台 ${matchedStations.length}`} />
            {matchedStations.length === 0 ? (
              catalog.length === 0 ? (
                <EmptyState
                  title="还没有电台目录"
                  actionLabel="去发现"
                  onAction={() => openScreen("android-discover")}
                  testID="android-all-shows-radio-empty"
                />
              ) : (
                <StatusLine text="没有匹配的电台" testID="android-all-shows-radio-none" />
              )
            ) : (
              visibleStations.map((station) => (
                <StationRow
                  station={station}
                  testID={`android-all-shows-radio-${station.id}`}
                  showFollow
                  showFavorite={false}
                  onPlay={(st) => playStation(st, matchedStations, { openPlayer: true })}
                />
              ))
            )}
          </View>
        ) : null}

        {hasMore ? (
          <View style={{ alignItems: "center", paddingTop: 8 }}>
            <PillButton
              label={`加载更多 ${shownTotal}/${totalMatched}`}
              testID="android-all-shows-more"
              onPress={() => allShowsLimit.update((n) => n + PAGE_SIZE)}
            />
          </View>
        ) : null}
      </MobileScroll>
    );
  };
}
