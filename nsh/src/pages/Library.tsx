import { Scroll, View } from "nsh";
import { CATEGORIES } from "../data/content";
import type { RadioStation } from "../data/radio";
import {
  followed,
  history,
  jumpToCategory,
  libraryTab,
  navigateTab,
  playDemo,
  playStation,
  playerTab,
  podcastSubscriptions,
  resolvedTheme,
  stationById,
  stations,
} from "../store";
import { Chip, Cover, Icon, StationRow, Txt } from "../ui";
import { PodcastLibrary } from "./Podcasts";

export function LibraryPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const mode = libraryTab();
    const followedList = followed().map(stationById).filter((s): s is RadioStation => Boolean(s));
    const historyList = history().map(stationById).filter((s): s is RadioStation => Boolean(s));
    const rows = mode === "followed" ? followedList : mode === "recent" ? historyList : [];
    const catalog = stations();

    return (
      <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
        <View style={{ width: "100%", maxWidth: 920, alignSelf: "center", paddingHorizontal: 20, paddingTop: 14, paddingBottom: 170, gap: 20 }}>
          <Txt font="title" size={26} weight={800} tracking={-0.4}>
            资料库
          </Txt>

          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
            <Chip
              label={`订阅 ${followedList.length}`}
              selected={mode === "followed"}
              testID="library-tab-followed"
              onPress={() => libraryTab.set("followed")}
            />
            <Chip
              label={`最近 ${historyList.length}`}
              selected={mode === "recent"}
              testID="library-tab-recent"
              onPress={() => libraryTab.set("recent")}
            />
            <Chip
              label={`播客 ${podcastSubscriptions().length}`}
              selected={mode === "podcasts"}
              testID="library-tab-podcasts"
              onPress={() => libraryTab.set("podcasts")}
            />
          </View>

          {mode === "followed" || mode === "recent" ? (
            <View style={{ gap: 2 }}>
              {rows.length === 0 ? (
                <View style={{ paddingVertical: 28, alignItems: "center", gap: 14 }}>
                  <Txt size={15.5} weight={600} tone="soft">
                    {mode === "followed" ? "还没有订阅电台" : "还没有收听记录"}
                  </Txt>
                  <Chip label="去电台看看" testID="library-go-radio" onPress={() => navigateTab("radio")} />
                </View>
              ) : (
                rows.map((s) => (
                  <StationRow
                    station={s}
                    onPlay={(st) => playStation(st, rows, { openPlayer: true })}
                    showFollow={mode === "followed"}
                  />
                ))
              )}
            </View>
          ) : null}

          {mode === "podcasts" ? <PodcastLibrary /> : null}

          <View style={{ gap: 12 }}>
            <Txt font="title" size={20} weight={700}>
              内置试听
            </Txt>
            <View
              role="button"
              accessibilityLabel="播放 夜航 并查看转写"
              testID="library-demo"
              onPress={() => {
                playerTab.set("transcript");
                playDemo({ openPlayer: true });
              }}
              style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 6 }}
            >
              <Cover title="夜航" size={52} shape="square" radius={14} glyphSize={20} tone="hsl(212, 44%, 36%)" />
              <View style={{ flex: 1, gap: 2 }}>
                <Txt size={15.5} weight={600} numberOfLines={1}>夜航</Txt>
                <Txt size={12.5} tone="muted" numberOfLines={1}>MyTranscript Studio · 0:28 · 歌词与转写</Txt>
              </View>
              <View style={{ width: 40, height: 40, borderRadius: 20, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
                <Icon name="play" size={18} color={p.on_accent} />
              </View>
            </View>
          </View>

          <View style={{ gap: 12 }}>
            <Txt font="title" size={20} weight={700}>
              频道分类
            </Txt>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 16 }}>
              {CATEGORIES.map((c) => {
                const count = catalog.filter((s) => s.categories.includes(c.id)).length;
                return (
                  <View
                    role="button"
                    accessibilityLabel={`${c.label} ${count} 个电台`}
                    testID={`library-category-${c.id}`}
                    onPress={() => jumpToCategory(c.id)}
                    style={{ width: "29%", minWidth: 96, gap: 4, paddingVertical: 10 }}
                  >
                    <Txt size={16} weight={600} tone="ink">{c.label}</Txt>
                    <Txt size={12.5} tone="dim">{count} 个电台</Txt>
                  </View>
                );
              })}
            </View>
          </View>
        </View>
      </Scroll>
    );
  };
}
