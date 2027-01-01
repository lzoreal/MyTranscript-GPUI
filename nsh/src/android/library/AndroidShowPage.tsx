// Android-first Show (podcast subscription) detail: hero, actions, sort/filter, episode list.

import { View, effect, signal } from "nsh";
import {
  goBack,
  playback,
  podcastRefreshingId,
  podcastSubscriptions,
  refreshPodcastSubscription,
  removePodcastSubscription,
  resolvedTheme,
  showToast,
  togglePlayback,
  track,
} from "../../store";
import { Chip, Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, HeaderTextButton, IconAction, ProgressLine, SearchField } from "./ui";
import {
  downloadFor,
  episodeKey,
  findEpisodeRef,
  formatDate,
  formatDuration,
  openEpisode,
  openShow,
  plainDescription,
  playEpisodeRef,
  progressForKey,
  selectedShowId,
  shareShow,
  type EpisodeRef,
} from "./state";

const showTab = signal<"new" | "old" | "unheard" | "downloaded">("new");
const showQuery = signal("");
const introExpanded = signal(false);
const confirmUnsubscribe = signal(false);

function EpisodeRow(props: { episode: EpisodeRef }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { sub, item } = props.episode;
    const t = track();
    const pb = playback();
    const isCurrent = t?.id === `episode:${sub.id}:${item.guid}`;
    const playing = isCurrent && (pb.status === "playing" || pb.status === "loading");
    const prog = progressForKey(props.episode.key);
    const date = formatDate(item.pubDateMillis);
    const dur = formatDuration(item.durationSec);
    const meta = [date, dur, item.chapters && item.chapters.length ? `${item.chapters.length} 章` : ""].filter(Boolean).join(" · ");
    const partial = prog && !prog.finished && prog.positionSec > 2;
    const pct = prog && prog.durationSec > 0 ? prog.positionSec / prog.durationSec : 0;
    return (
      <View testID={`show-episode-${props.episode.key}`} style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 10 }}>
        <View
          role="button"
          accessibilityLabel={`打开单集 ${item.title}`}
          onPress={() => openEpisode(sub.id, item.guid)}
          style={{ flex: 1, gap: 4 }}
        >
          <Txt size={14.5} weight={playing ? 700 : 600} leading={21} numberOfLines={2} color={playing ? p.accent : undefined}>
            {item.title}
          </Txt>
          {meta ? (
            <Txt size={12} tone="dim" numberOfLines={1}>
              {meta}
            </Txt>
          ) : null}
          {partial ? <ProgressLine value={pct} /> : null}
          {prog?.finished ? (
            <Txt size={11.5} tone="dim">
              已听完
            </Txt>
          ) : null}
        </View>
        <IconAction
          icon={playing ? "pause" : "play"}
          label={playing ? `暂停 ${item.title}` : `播放 ${item.title}`}
          testID={`show-episode-play-${props.episode.key}`}
          color={p.accent}
          onPress={() => {
            if (isCurrent) togglePlayback();
            else playEpisodeRef(props.episode, { openPlayer: false });
          }}
        />
      </View>
    );
  };
}

export function AndroidShowPage() {
  effect(() => {
    queueMicrotask(() => confirmUnsubscribe.set(false));
  });
  let lastShowId: string | null = null;
  effect(() => {
    const id = selectedShowId();
    if (id === lastShowId) return;
    lastShowId = id;
    queueMicrotask(() => {
      showTab.set("new");
      showQuery.set("");
      introExpanded.set(false);
      confirmUnsubscribe.set(false);
    });
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const subId = selectedShowId();
    const sub = subId ? podcastSubscriptions().find((s) => s.id === subId) : null;
    if (!sub) {
      return (
        <AndroidPage title="节目" testID="android-show-page">
          <EmptyState testID="show-missing-empty" title="节目不存在或已取消订阅" actionLabel="返回" onAction={goBack} />
        </AndroidPage>
      );
    }
    const tab = showTab();
    const q = showQuery().trim().toLowerCase();
    const refreshing = podcastRefreshingId() === sub.id;
    const expanded = introExpanded();
    const confirming = confirmUnsubscribe();
    const desc = plainDescription(sub.description);
    const itemsNew = sub.items;
    const itemsOld = [...sub.items].reverse();
    const requested = tab === "old" ? itemsOld : itemsNew;
    const progressEntries = itemsNew
      .map((it) => progressForKey(episodeKey(sub.id, it.guid)))
      .filter((x): x is NonNullable<typeof x> => Boolean(x));
    const resumable = progressEntries.filter((x) => !x.finished && x.positionSec > 2).sort((a, b) => b.updatedAt - a.updatedAt)[0];
    const seen = new Set<string>();
    const list = requested.filter((it) => {
      const key = episodeKey(sub.id, it.guid);
      if (seen.has(key)) return false;
      seen.add(key);
      if (q && !`${it.title} ${plainDescription(it.description)}`.toLowerCase().includes(q)) return false;
      if (tab === "unheard") return !progressForKey(key)?.finished;
      if (tab === "downloaded") return downloadFor(sub.id, it.guid)?.status === "done";
      return true;
    });
    const latest = sub.items.find((it) => Boolean(it.audioUrl || it.videoUrl)) ?? sub.items[0];
    const latestRef = latest ? findEpisodeRef(sub.id, latest.guid) : null;
    const resumableRef = resumable
      ? (() => {
          const it = sub.items.find((x) => x.guid === resumable.guid);
          return it ? { key: resumable.key, sub, item: it } : null;
        })()
      : null;
    return (
      <AndroidPage
        title="节目"
        testID="android-show-page"
        right={<HeaderTextButton label="分享" testID="show-share" onPress={() => void shareShow(sub)} />}
      >
        <View style={{ flexDirection: "row", alignItems: "flex-start", gap: 16, paddingTop: 2 }}>
          <EpisodeCover title={sub.title} artwork={sub.imageUrl} toneId={sub.id} size={112} radius={22} />
          <View style={{ flex: 1, gap: 5, paddingTop: 2 }}>
            <Txt font="title" size={22} weight={800} leading={28} numberOfLines={3}>
              {sub.title}
            </Txt>
            <Txt size={12.5} tone="dim" numberOfLines={1}>
              {`${sub.items.length} 集${formatDate(sub.items[0]?.pubDateMillis) ? ` · 更新 ${formatDate(sub.items[0]?.pubDateMillis)}` : ""} · 已订阅`}
            </Txt>
            {desc ? (
              <Txt size={13} tone="muted" leading={19} numberOfLines={expanded ? 20 : 3}>
                {desc}
              </Txt>
            ) : null}
            {desc.length > 90 ? (
              <View role="button" accessibilityLabel={expanded ? "收起简介" : "展开简介"} testID="show-intro-toggle" onPress={() => introExpanded.update((v) => !v)} style={{ alignSelf: "flex-start", paddingVertical: 2 }}>
                <Txt size={12.5} weight={600} tone="accent">
                  {expanded ? "收起" : "展开"}
                </Txt>
              </View>
            ) : null}
          </View>
        </View>

        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
          <ActionPill
            label="播放最新"
            primary
            disabled={!latestRef}
            testID="show-play-latest"
            onPress={() => {
              if (latestRef) playEpisodeRef(latestRef, { openPlayer: true });
            }}
          />
          {resumableRef && resumable ? (
            <ActionPill
              label={`继续 ${formatDuration(resumable.positionSec)}`}
              testID="show-resume"
              onPress={() => playEpisodeRef(resumableRef, { openPlayer: true, startAt: resumable.positionSec })}
            />
          ) : null}
          <ActionPill
            label={refreshing ? "刷新中…" : "刷新"}
            disabled={refreshing}
            testID="show-refresh"
            onPress={() => {
              if (refreshing) return;
              void refreshPodcastSubscription(sub.id).then((ok) => showToast(ok ? "已刷新" : "刷新失败"));
            }}
          />
          {confirming ? (
            <>
              <ActionPill label="取消" small testID="show-unsubscribe-cancel" onPress={() => confirmUnsubscribe.set(false)} />
              <ActionPill
                label="确认取消订阅"
                small
                primary
                testID="show-unsubscribe-confirm"
                onPress={() => {
                  removePodcastSubscription(sub.id);
                  confirmUnsubscribe.set(false);
                  showToast("已取消订阅");
                  goBack();
                }}
              />
            </>
          ) : (
            <ActionPill label="已订阅" active testID="show-unsubscribe" onPress={() => confirmUnsubscribe.set(true)} />
          )}
        </View>

        <SearchField value={showQuery()} placeholder="搜索单集" onChange={(v) => showQuery.set(v)} testID="show-search" />
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          <Chip label="最新" selected={tab === "new"} testID="show-tab-new" onPress={() => showTab.set("new")} />
          <Chip label="最早" selected={tab === "old"} testID="show-tab-old" onPress={() => showTab.set("old")} />
          <Chip label="未听" selected={tab === "unheard"} testID="show-tab-unheard" onPress={() => showTab.set("unheard")} />
          <Chip label="已下载" selected={tab === "downloaded"} testID="show-tab-downloaded" onPress={() => showTab.set("downloaded")} />
        </View>

        {sub.items.length === 0 ? (
          <EmptyState
            testID="show-episodes-empty"
            title="还没有单集"
            actionLabel={refreshing ? "刷新中…" : "刷新"}
            onAction={() => {
              if (refreshing) return;
              void refreshPodcastSubscription(sub.id).then((ok) => showToast(ok ? "已刷新" : "刷新失败"));
            }}
          />
        ) : list.length === 0 ? (
          <EmptyState
            testID="show-episodes-no-match"
            title={tab === "downloaded" ? "还没有下载的单集" : tab === "unheard" ? "单集都听完了" : "没有匹配的单集"}
            actionLabel={q ? "清除搜索" : tab !== "new" ? "查看最新" : undefined}
            onAction={() => {
              if (q) showQuery.set("");
              else showTab.set("new");
            }}
          />
        ) : (
          <View style={{ gap: 2 }}>
            {list.map((it) => {
              const ref = findEpisodeRef(sub.id, it.guid);
              return ref ? <EpisodeRow episode={ref} /> : null;
            })}
          </View>
        )}
      </AndroidPage>
    );
  };
}

