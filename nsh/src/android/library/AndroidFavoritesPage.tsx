// Android-first Favorites: saved episodes, radio stations and excerpts.

import { View, signal } from "nsh";
import { favorites as radioFavorites, playStation, resolvedTheme, showToast, stationById, stations } from "../../store";
import { commitExcerpts, excerptStore } from "../../ai/state";
import { StationRow, Chip, Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, IconAction } from "./ui";
import {
  episodeFavorites,
  findEpisodeRef,
  formatDuration,
  openEpisode,
  openTranscriptExcerpt,
  playEpisodeRef,
  removeEpisodeFavorite,
} from "./state";

const favTab = signal<"episodes" | "radio" | "excerpts">("episodes");

function EpisodeFavorites() {
  return () => {
    const list = episodeFavorites();
    if (list.length === 0) {
      return <EmptyState testID="favorites-episodes-empty" title="还没有收藏的单集" />;
    }
    return (
      <View style={{ gap: 4 }}>
        {list.map((f) => {
          const ref = findEpisodeRef(f.subId, f.guid);
          const title = ref?.item.title ?? f.title;
          const show = ref?.sub.title ?? f.show;
          const art = ref?.item.imageUrl || ref?.sub.imageUrl || f.artwork;
          return (
            <View testID={`favorite-episode-${f.subId}-${encodeURIComponent(f.guid)}`} style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 10 }}>
              <View
                role="button"
                accessibilityLabel={`打开单集 ${title}`}
                onPress={() => {
                  if (ref) openEpisode(ref.sub.id, ref.item.guid);
                  else showToast("该单集已不在当前订阅");
                }}
                style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 }}
              >
                <EpisodeCover title={title} artwork={art} toneId={f.subId} size={50} radius={13} />
                <View style={{ flex: 1, gap: 3 }}>
                  <Txt size={14.5} weight={600} numberOfLines={2}>
                    {title}
                  </Txt>
                  <Txt size={12} tone="dim" numberOfLines={1}>
                    {`${show}${f.durationSec > 0 ? ` · ${formatDuration(f.durationSec)}` : ""}`}
                  </Txt>
                  {!ref ? (
                    <Txt size={11.5} tone="dim" numberOfLines={1}>
                      来源已不在订阅
                    </Txt>
                  ) : null}
                </View>
              </View>
              {ref ? (
                <IconAction
                  icon="play"
                  label={`播放 ${title}`}
                  testID={`favorite-play-${f.subId}-${encodeURIComponent(f.guid)}`}
                  color={resolvedTheme().palette.accent}
                  onPress={() => playEpisodeRef(ref, { openPlayer: true })}
                />
              ) : null}
              <ActionPill
                label="取消"
                small
                testID={`favorite-remove-${f.subId}-${encodeURIComponent(f.guid)}`}
                onPress={() => removeEpisodeFavorite(f.subId, f.guid)}
              />
            </View>
          );
        })}
      </View>
    );
  };
}

function RadioFavorites() {
  return () => {
    const ids = radioFavorites();
    const list = ids.map((id) => stationById(id)).filter(Boolean) as ReturnType<typeof stations>;
    if (list.length === 0) {
      return <EmptyState testID="favorites-radio-empty" title="还没有收藏的电台" />;
    }
    return (
      <View style={{ gap: 2 }}>
        {list.map((s) => (
          <StationRow
            station={s}
            testID={`favorite-radio-${s.id}`}
            showFollow={false}
            showFavorite
            onPlay={(st) => playStation(st, list, { openPlayer: true })}
          />
        ))}
      </View>
    );
  };
}

function ExcerptFavorites() {
  return () => {
    const store = excerptStore();
    const items = store.items;
    if (items.length === 0) {
      return <EmptyState testID="favorites-excerpts-empty" title="还没有摘录" />;
    }
    return (
      <View style={{ gap: 4 }}>
        {items.map((ex) => (
          <View testID={`favorite-excerpt-${ex.id}`} style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 10 }}>
            <View
              role="button"
              accessibilityLabel="打开摘录来源"
              onPress={() => {
                if (!openTranscriptExcerpt(ex.episodeId, ex.start)) showToast("来源转写已不在当前内容");
              }}
              style={{ flex: 1, gap: 4 }}
            >
              <Txt size={12} tone="accent" font="mono">
                {`${formatDuration(ex.start) || "0:00"} – ${formatDuration(ex.end) || "0:00"}`}
              </Txt>
              <Txt size={14} leading={21} numberOfLines={3}>
                {ex.text}
              </Txt>
              <Txt size={11.5} tone="dim" numberOfLines={1}>
                {[ex.show, ex.episodeTitle].filter(Boolean).join(" · ") || "未知单集"}
              </Txt>
            </View>
            <ActionPill
              label="移除"
              small
              testID={`favorite-excerpt-remove-${ex.id}`}
              onPress={() => {
                const next = excerptStore();
                next.remove(ex.id);
                commitExcerpts(next);
              }}
            />
          </View>
        ))}
      </View>
    );
  };
}

export function AndroidFavoritesPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const tab = favTab();
    const epCount = episodeFavorites().length;
    const radioCount = radioFavorites().length;
    const exCount = excerptStore().items.length;
    return (
      <AndroidPage title="收藏" testID="android-favorites-page">
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          <Chip label={`单集 ${epCount}`} selected={tab === "episodes"} testID="favorites-tab-episodes" onPress={() => favTab.set("episodes")} />
          <Chip label={`电台 ${radioCount}`} selected={tab === "radio"} testID="favorites-tab-radio" onPress={() => favTab.set("radio")} />
          <Chip label={`摘录 ${exCount}`} selected={tab === "excerpts"} testID="favorites-tab-excerpts" onPress={() => favTab.set("excerpts")} />
        </View>
        {tab === "episodes" ? <EpisodeFavorites /> : null}
        {tab === "radio" ? <RadioFavorites /> : null}
        {tab === "excerpts" ? <ExcerptFavorites /> : null}
      </AndroidPage>
    );
  };
}

