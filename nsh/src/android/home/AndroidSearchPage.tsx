import { Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import type { RadioStation } from "../../data/radio";
import {
  favorites,
  followed,
  goBack,
  history,
  playStation,
  podcastSubscriptions,
  resolvedTheme,
  stationById,
  stations,
  toggleFollow,
} from "../../store";
import { Cover, Icon, IconButton, Txt, pressMotion } from "../../ui";
import {
  addRecentSearch,
  ensureRecentSearches,
  episodePlayable,
  localRadioHits,
  openPodcastShow,
  playPodcastEpisode,
  recentSearches,
  removeRecentSearch,
  searchCatalogStations,
  searchPodcastEpisodes,
  searchPodcastShows,
  stationMeta,
  stationTone,
  suggestedSearchTerms,
} from "./adapters";
import { EpisodeRow, PillButton, ShowRow, StatusLine } from "./components";

type SearchScope = "all" | "show" | "episode" | "radio" | "online";

const SCOPES: Array<{ id: SearchScope; label: string }> = [
  { id: "all", label: "全部" },
  { id: "show", label: "节目" },
  { id: "episode", label: "单集" },
  { id: "radio", label: "电台" },
  { id: "online", label: "在线" },
];

const ONLINE_DEBOUNCE_MS = 420;
const searchQuery = signal("");
const searchScope = signal<SearchScope>("all");
const onlineApplied = signal("");
const onlinePending = signal(false);
let onlineTimer: ReturnType<typeof setTimeout> | undefined;

function cancelOnlineTimer(): void {
  if (onlineTimer !== undefined) {
    clearTimeout(onlineTimer);
    onlineTimer = undefined;
  }
}

function scheduleOnline(raw: string, immediate = false): void {
  cancelOnlineTimer();
  const q = raw.trim();
  if (!q) {
    onlineApplied.set("");
    onlinePending.set(false);
    return;
  }
  if (immediate) {
    onlineApplied.set(q);
    onlinePending.set(false);
    return;
  }
  onlinePending.set(true);
  onlineTimer = setTimeout(() => {
    onlineTimer = undefined;
    onlineApplied.set(q);
    onlinePending.set(false);
  }, ONLINE_DEBOUNCE_MS);
}

function setQuery(raw: string): void {
  searchQuery.set(raw);
  scheduleOnline(raw);
}

function submit(raw?: string): void {
  const q = (raw ?? searchQuery()).trim();
  if (raw !== undefined) searchQuery.set(q);
  if (!q) return;
  addRecentSearch(q);
  scheduleOnline(q, true);
}

function clearQuery(): void {
  cancelOnlineTimer();
  searchQuery.set("");
  onlineApplied.set("");
  onlinePending.set(false);
}

function RadioSearchRow(props: { station: RadioStation; onPress: () => void; followLabel?: string; onFollow?: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const s = props.station;
    return (
      <View
        role="button"
        accessibilityLabel={`播放 ${s.name}`}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingVertical: 7,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.72 } as any}
      >
        <Cover
          title={s.name}
          artwork={s.favicon || undefined}
          size={48}
          shape="square"
          radius={12}
          glyphSize={18}
          tone={s.favicon ? p.coverbg : stationTone(s.id)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15} weight={600} numberOfLines={1}>
            {s.name}
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1}>
            {stationMeta(s)}
          </Txt>
        </View>
        {props.onFollow && props.followLabel ? (
          <View
            role="button"
            accessibilityLabel={props.followLabel}
            testID={props.testID ? `${props.testID}-follow` : undefined}
            onPress={props.onFollow}
            style={{ height: 30, paddingHorizontal: 11, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
          >
            <Txt size={12} weight={600} tone="soft">
              {props.followLabel}
            </Txt>
          </View>
        ) : (
          <Txt size={11.5} weight={600} tone="dim">
            电台
          </Txt>
        )}
      </View>
    );
  };
}

function RecentBody() {
  return () => {
    const recent = recentSearches();
    const tries = suggestedSearchTerms(8);
    return (
      <View style={{ gap: 12 }}>
        <View style={{ gap: 4 }}>
          <Txt size={12} weight={600} tone="dim" tracking={1}>
            最近搜索
          </Txt>
          {recent.length === 0 ? (
            <StatusLine text="还没有搜索记录" testID="android-search-recent-empty" />
          ) : (
            recent.map((term) => (
              <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }} testID={`android-search-recent-${encodeURIComponent(term)}`}>
                <View
                  role="button"
                  accessibilityLabel={`搜索 ${term}`}
                  onPress={() => submit(term)}
                  style={{ flex: 1, flexDirection: "row", alignItems: "center", gap: 10, height: 44 }}
                >
                  <Icon name="search" size={15} color={resolvedTheme().palette.muted} />
                  <Txt size={15} numberOfLines={1}>
                    {term}
                  </Txt>
                </View>
                <IconButton
                  icon="x"
                  label={`删除最近搜索 ${term}`}
                  testID={`android-search-recent-delete-${encodeURIComponent(term)}`}
                  size={34}
                  iconSize={14}
                  tone="muted"
                  onPress={() => removeRecentSearch(term)}
                />
              </View>
            ))
          )}
        </View>
        {tries.length > 0 ? (
          <View style={{ gap: 8 }}>
            <Txt size={12} weight={600} tone="dim" tracking={1}>
              试试搜索
            </Txt>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
              {tries.map((term) => (
                <View
                  role="button"
                  accessibilityLabel={term}
                  testID={`android-search-try-${encodeURIComponent(term)}`}
                  onPress={() => submit(term)}
                  style={{ height: 32, paddingHorizontal: 13, borderRadius: 999, backgroundColor: resolvedTheme().palette.panel2, alignItems: "center", justifyContent: "center" }}
                >
                  <Txt size={13} weight={500} tone="soft">
                    {term}
                  </Txt>
                </View>
              ))}
            </View>
          </View>
        ) : null}
      </View>
    );
  };
}

function ResultsBody() {
  return () => {
    const raw = searchQuery();
    const q = raw.trim();
    if (!q) return null;
    const scope = searchScope();
    const subs = podcastSubscriptions();
    const shows = scope === "all" || scope === "show" ? searchPodcastShows(subs, q) : [];
    const episodes = scope === "all" || scope === "episode" ? searchPodcastEpisodes(subs, q) : [];
    const localRadio =
      scope === "all" || scope === "radio"
        ? localRadioHits(q, followed(), favorites(), history(), stationById)
        : [];
    const onlineSettled = onlineApplied() === q;
    const onlineSearching = !onlineSettled && (onlinePending() || searchScope() === "online" || scope === "all");
    const onlineResults = scope === "all" || scope === "online" ? (onlineSettled ? searchCatalogStations(q, stations()) : []) : [];
    const showOnlineSection = scope === "all" || scope === "online";
    const localTotal = shows.length + episodes.length + localRadio.length;
    const nothing = localTotal === 0 && onlineResults.length === 0 && !onlineSearching;

    return (
      <View style={{ gap: 14 }}>
        {nothing ? <StatusLine text="没有匹配结果" testID="android-search-empty" /> : null}

        {shows.length > 0 ? (
          <View style={{ gap: 2 }}>
            <Txt size={12} weight={600} tone="dim" tracking={1}>
              节目 {shows.length}
            </Txt>
            {shows.slice(0, 12).map((sub) => (
              <ShowRow
                sub={sub}
                testID={`android-search-show-${sub.id}`}
                onPress={() => {
                  addRecentSearch(q);
                  openPodcastShow(sub.id);
                }}
                right={<Txt size={11.5} weight={600} tone="dim">节目</Txt>}
              />
            ))}
          </View>
        ) : null}

        {episodes.length > 0 ? (
          <View style={{ gap: 2 }}>
            <Txt size={12} weight={600} tone="dim" tracking={1}>
              单集 {episodes.length}
            </Txt>
            {episodes.slice(0, 16).map((ref) => (
              <EpisodeRow
                episode={ref}
                showSubtitle
                tag={episodePlayable(ref.item) ? "单集" : "不可播放"}
                testID={`android-search-episode-${ref.sub.id}-${encodeURIComponent(ref.item.guid)}`}
                onPress={() => {
                  addRecentSearch(q);
                  playPodcastEpisode(ref.sub, ref.item, { openPlayer: true });
                }}
              />
            ))}
          </View>
        ) : null}

        {localRadio.length > 0 ? (
          <View style={{ gap: 2 }}>
            <Txt size={12} weight={600} tone="dim" tracking={1}>
              电台 {localRadio.length}
            </Txt>
            {localRadio.slice(0, 12).map((station) => (
              <RadioSearchRow
                station={station}
                testID={`android-search-radio-${station.id}`}
                onPress={() => {
                  addRecentSearch(q);
                  playStation(station, localRadio, { openPlayer: true });
                }}
              />
            ))}
          </View>
        ) : null}

        {showOnlineSection ? (
          <View style={{ gap: 2 }}>
            <Txt size={12} weight={600} tone="dim" tracking={1}>
              在线电台{onlineResults.length > 0 ? ` ${onlineResults.length}` : ""}
            </Txt>
            {onlineSearching ? (
              <StatusLine text="在线检索中" testID="android-search-online-loading" />
            ) : onlineResults.length === 0 ? (
              <StatusLine text="在线目录没有匹配的电台" testID="android-search-online-empty" />
            ) : (
              onlineResults.slice(0, 20).map((station) => {
                const isFollowed = followed().includes(station.id);
                return (
                  <RadioSearchRow
                    station={station}
                    followLabel={isFollowed ? "已订阅" : "订阅"}
                    onFollow={() => toggleFollow(station.id)}
                    testID={`android-search-online-${station.id}`}
                    onPress={() => {
                      addRecentSearch(q);
                      playStation(station, onlineResults, { openPlayer: true });
                    }}
                  />
                );
              })
            )}
          </View>
        ) : null}

        {scope === "radio" && localRadio.length === 0 ? (
          <StatusLine text="本地收藏、订阅与历史中没有匹配电台" testID="android-search-local-radio-empty" />
        ) : null}
        {scope === "show" && shows.length === 0 ? <StatusLine text="没有匹配的节目" /> : null}
        {scope === "episode" && episodes.length === 0 ? <StatusLine text="没有匹配的单集" /> : null}
      </View>
    );
  };
}

export function AndroidSearchPage() {
  ensureRecentSearches();
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const raw = searchQuery();
    const hasQuery = raw.trim().length > 0;
    const scope = searchScope();

    return (
      <View testID="android-search-page" style={{ flex: 1 }}>
        <View style={{ paddingHorizontal: 16, paddingTop: 8, gap: 10 }}>
          <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
            <IconButton icon="back" label="关闭搜索" testID="android-search-close" size={40} iconSize={20} onPress={() => { cancelOnlineTimer(); searchQuery.set(""); onlineApplied.set(""); onlinePending.set(false); searchScope.set("all"); goBack(); }} />
            <View style={{ flex: 1 }}>
              <Input
                testID="android-search-input"
                value={searchQuery()}
                placeholder="搜索节目、单集、电台"
                onChange={(e: { value: string }) => setQuery(e.value)}
                onSubmit={() => submit()}
                style={{
                  height: 46,
                  paddingHorizontal: 15,
                  borderRadius: 14,
                  backgroundColor: p.panel2,
                  color: p.ink,
                  placeholderColor: p.dim,
                  caretColor: p.accent,
                  fontSize: 15,
                  fontFamily: r.typography.ui,
                }}
              />
            </View>
            {raw.length > 0 ? (
              <IconButton icon="x" label="清除搜索" testID="android-search-clear" size={38} iconSize={16} tone="muted" onPress={clearQuery} />
            ) : null}
            <PillButton
              label="搜索"
              variant="primary"
              height={44}
              testID="android-search-submit"
              disabled={!hasQuery}
              onPress={() => submit()}
            />
          </View>
          <Scroll
            testID="android-search-scopes"
            horizontal
            style={{ width: "100%", flexGrow: 0, flexShrink: 0 }}
            contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8 } as any}
          >
            {SCOPES.map((item) => (
              <View
                role="button"
                accessibilityLabel={item.label}
                accessibilityState={{ selected: scope === item.id }}
                testID={`android-search-scope-${item.id}`}
                onPress={() => searchScope.set(item.id)}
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
        </View>
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", paddingHorizontal: 16, paddingTop: 10, paddingBottom: 168, gap: 12 }}>
            {hasQuery ? <ResultsBody /> : <RecentBody />}
          </View>
        </Scroll>
      </View>
    );
  };
}
