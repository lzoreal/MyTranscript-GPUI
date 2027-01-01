// Android-first Library hub: search, shortcuts, continue listening, subscription list & controls.

import { View, effect, signal } from "nsh";
import { Input } from "nsh/base";
import {
  addPodcastFeedByUrl,
  navigateTab,
  openScreen,
  podcastError,
  podcastLoading,
  podcastSubscriptions,
  reportPodcastError,
  resolvedTheme,
  showToast,
} from "../../store";
import { excerptStore } from "../../ai/state";
import { Chip, Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, ProgressLine, SearchField, SectionTitle } from "./ui";
import {
  bookmarks,
  downloads,
  ensureLibraryBoot,
  episodeFavorites,
  episodeNotes,
  formatDate,
  formatDuration,
  historyTimeline,
  inboxItems,
  localHistoryEntries,
  localFiles,
  openEpisode,
  openShow,
  playEpisodeRef,
} from "./state";
import { bookmarks as trBookmarks, bootstrapAndroidTranscript, localNotes } from "../transcript/transcriptState";

const libQuery = signal("");
const libFilter = signal<"all" | "updated" | "unread">("all");
const libSort = signal<"recent" | "title" | "episodes">("recent");
const addOpen = signal(false);
const addUrl = signal("");

function latestPubDate(items: Array<{ pubDateMillis: number | null }>): number {
  for (const it of items) if (it.pubDateMillis) return it.pubDateMillis;
  return 0;
}

function LibraryTopBar() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingTop: 12, paddingBottom: 2 }}>
        <Txt font="title" size={30} weight={800} style={{ flex: 1 }}>
          资料库
        </Txt>
        <View
          role="button"
          accessibilityLabel="我的"
          testID="android-library-me"
          onPress={() => navigateTab("me")}
          style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
        >
          <Txt size={13} weight={600} tone="soft">
            我的
          </Txt>
        </View>
      </View>
    );
  };
}

function Shortcuts() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const favCount = episodeFavorites().length;
    const histCount = historyTimeline().length;
    const doneCount = downloads().filter((d) => d.status === "done").length;
    const unreadCount = inboxItems().filter((x) => x.unread).length;
    const localCount = localFiles().length;
    const noteCount =
      bookmarks().length +
      trBookmarks().length +
      excerptStore().items.length +
      episodeNotes().length +
      excerptStore().items.filter((ex) => Boolean(ex.note.trim())).length +
      localNotes().length;
    const items: Array<{ label: string; value: string; onPress: () => void; testID: string }> = [
      { label: "收藏", value: String(favCount), onPress: () => openScreen("android-favorites"), testID: "lib-shortcut-favorites" },
      { label: "历史", value: String(histCount), onPress: () => openScreen("android-history"), testID: "lib-shortcut-history" },
      { label: "下载", value: String(doneCount), onPress: () => openScreen("android-downloads"), testID: "lib-shortcut-downloads" },
      { label: "收件箱", value: String(unreadCount), onPress: () => openScreen("android-inbox"), testID: "lib-shortcut-inbox" },
      { label: "本地文件", value: String(localCount), onPress: () => openScreen("android-localfiles"), testID: "lib-shortcut-localfiles" },
      { label: "笔记", value: String(noteCount), onPress: () => openScreen("android-notes"), testID: "lib-shortcut-notes" },
      { label: "学习", value: "生词", onPress: () => openScreen("study"), testID: "lib-shortcut-study" },
      { label: "全部节目", value: "浏览", onPress: () => openScreen("android-all-shows"), testID: "lib-shortcut-shows" },
    ];
    return (
      <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
        {items.map((it) => (
          <View
            role="button"
            accessibilityLabel={it.label}
            testID={it.testID}
            onPress={it.onPress}
            style={{ width: "23%", minWidth: 70, flexGrow: 1, paddingVertical: 12, paddingHorizontal: 8, borderRadius: 16, backgroundColor: p.panel2, alignItems: "center", gap: 3 }}
          >
            <Txt size={19} weight={700} tone="ink" numberOfLines={1}>
              {it.value}
            </Txt>
            <Txt size={12} tone="muted" numberOfLines={1}>
              {it.label}
            </Txt>
          </View>
        ))}
      </View>
    );
  };
}

function ContinueCard() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const entries = localHistoryEntries().filter((e) => !e.finished);
    const first = entries[0];
    if (!first) return null;
    const subs = podcastSubscriptions();
    const sub = subs.find((s) => s.id === first.subId);
    const item = sub?.items.find((it) => it.guid === first.guid);
    if (!sub || !item) return null;
    const ref = { key: first.key, sub, item };
    const pct = first.durationSec > 0 ? first.positionSec / first.durationSec : 0;
    return (
      <View style={{ gap: 10 }}>
        <SectionTitle title="继续收听" />
        <View
          role="button"
          accessibilityLabel={`打开单集 ${first.title}`}
          testID="lib-continue-card"
          onPress={() => openEpisode(first.subId, first.guid)}
          style={{ flexDirection: "row", alignItems: "center", gap: 12, padding: 12, borderRadius: 18, backgroundColor: p.panel2 }}
        >
          <EpisodeCover title={item.title} artwork={item.imageUrl || sub.imageUrl} toneId={sub.id} size={52} radius={14} />
          <View style={{ flex: 1, gap: 4 }}>
            <Txt size={14.5} weight={600} numberOfLines={1}>
              {item.title}
            </Txt>
            <Txt size={12} tone="dim" numberOfLines={1}>
              {`${sub.title} · 听到 ${formatDuration(first.positionSec) || "0:00"}`}
            </Txt>
            <ProgressLine value={pct} />
          </View>
          <View
            role="button"
            accessibilityLabel={`继续播放 ${item.title}`}
            testID="lib-continue-play"
            onPress={() => playEpisodeRef(ref, { openPlayer: true })}
            style={{ width: 38, height: 38, borderRadius: 19, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}
          >
            <Txt size={13} weight={700} color={p.on_accent}>
              播
            </Txt>
          </View>
        </View>
      </View>
    );
  };
}

function AddFeedForm() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const loading = podcastLoading();
    const err = podcastError();
    return (
      <View style={{ gap: 8 }}>
        <View style={{ flexDirection: "row", gap: 8, alignItems: "center" }}>
          <View style={{ flex: 1 }}>
            <Input
              testID="android-library-feed-url"
              value={addUrl()}
              placeholder="RSS 地址"
              onChange={(e: { value: string }) => addUrl.set(e.value)}
              style={{ height: 42, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
            />
          </View>
          <ActionPill
            label={loading ? "订阅中" : "订阅"}
            primary
            disabled={loading}
            testID="android-library-feed-add"
            onPress={() => {
              if (loading) return;
              const url = addUrl().trim();
              if (!url) {
                reportPodcastError("请输入 RSS 地址");
                return;
              }
              void addPodcastFeedByUrl(url).then((sub) => {
                if (sub) {
                  addUrl.set("");
                  addOpen.set(false);
                  showToast("已订阅");
                }
              });
            }}
          />
        </View>
        {err ? (
          <Txt size={12.5} tone="danger" testID="android-library-feed-error">
            {err}
          </Txt>
        ) : null}
      </View>
    );
  };
}

function LibraryList() {
  return () => {
    const subs = podcastSubscriptions();
    const q = libQuery().trim().toLowerCase();
    const filter = libFilter();
    const sort = libSort();
    const unreadMap = new Map<string, boolean>();
    for (const it of inboxItems()) unreadMap.set(it.ref.sub.id, true);
    const latestMap = new Map<string, number>();
    for (const sub of subs) latestMap.set(sub.id, latestPubDate(sub.items));
    const now = Date.now();
    let list = subs.filter((sub) => {
      if (q) {
        const hay = `${sub.title} ${sub.description} ${sub.items.slice(0, 20).map((i) => i.title).join(" ")}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      if (filter === "unread") return unreadMap.has(sub.id);
      if (filter === "updated") {
        const latest = Math.max(latestMap.get(sub.id) ?? 0, sub.lastFetchedAt || 0);
        return latest > 0 && now - latest <= 30 * 24 * 3600 * 1000;
      }
      return true;
    });
    list = [...list].sort((a, b) => {
      if (sort === "title") return a.title.localeCompare(b.title, "zh-Hans-CN");
      if (sort === "episodes") return b.items.length - a.items.length;
      return (latestMap.get(b.id) ?? 0) - (latestMap.get(a.id) ?? 0);
    });

    if (subs.length === 0) {
      return (
        <EmptyState
          testID="android-library-empty"
          title="还没有订阅"
          actionLabel="添加订阅"
          onAction={() => {
            addOpen.set(true);
            addUrl.set("");
          }}
        />
      );
    }
    if (list.length === 0) {
      return (
        <EmptyState
          testID="android-library-no-match"
          title="没有匹配的节目"
          actionLabel="清除筛选"
          onAction={() => {
            libQuery.set("");
            libFilter.set("all");
          }}
        />
      );
    }
    return (
      <View style={{ gap: 6 }}>
        {list.map((sub) => {
          const latest = sub.items[0];
          const date = formatDate(latest?.pubDateMillis ?? sub.lastFetchedAt);
          const unread = unreadMap.has(sub.id);
          return (
            <View
              role="button"
              accessibilityLabel={`打开节目 ${sub.title}`}
              testID={`android-library-show-${sub.id}`}
              onPress={() => openShow(sub.id)}
              style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 10 }}
            >
              <EpisodeCover title={sub.title} artwork={sub.imageUrl} toneId={sub.id} size={56} radius={15} />
              <View style={{ flex: 1, gap: 3 }}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
                  <Txt size={15.5} weight={unread ? 700 : 600} numberOfLines={1} style={{ flexShrink: 1 }}>
                    {sub.title}
                  </Txt>
                  {unread ? <CountPillInline text="未读" /> : null}
                </View>
                <Txt size={12} tone="dim" numberOfLines={1}>
                  {`${sub.items.length} 集${date ? ` · 更新 ${date}` : ""}`}
                </Txt>
                {latest ? (
                  <Txt size={12.5} tone="muted" numberOfLines={1}>
                    {latest.title}
                  </Txt>
                ) : null}
              </View>
            </View>
          );
        })}
      </View>
    );
  };
}

function CountPillInline(props: { text: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ paddingHorizontal: 7, height: 20, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
        <Txt size={10.5} weight={600} color={p.on_accent}>
          {props.text}
        </Txt>
      </View>
    );
  };
}

export function AndroidLibraryPage() {
  void ensureLibraryBoot();
  void bootstrapAndroidTranscript();
  effect(() => {
    queueMicrotask(() => {
      libQuery.set("");
      libFilter.set("all");
      libSort.set("recent");
      addOpen.set(false);
      addUrl.set("");
    });
  });
  return () => {
    const activeFilter = libFilter();
    const activeSort = libSort();
    const opened = addOpen();
    return (
      <AndroidPage title="资料库" hideHeader testID="android-library-page">
        <LibraryTopBar />
        <SearchField value={libQuery()} placeholder="搜索订阅与单集" onChange={(v) => libQuery.set(v)} testID="android-library-search" />
        <Shortcuts />
        <ContinueCard />

        <View style={{ gap: 10 }}>
          <SectionTitle
            title="订阅节目"
            trailing={
              <ActionPill
                label={opened ? "收起" : "添加订阅"}
                small
                testID="android-library-add-toggle"
                onPress={() => {
                  addOpen.update((v) => !v);
                  if (!opened) reportPodcastError("");
                }}
              />
            }
          />
          {opened ? <AddFeedForm /> : null}
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
            <Chip label="全部" selected={activeFilter === "all"} testID="android-library-filter-all" onPress={() => libFilter.set("all")} />
            <Chip label="最近更新" selected={activeFilter === "updated"} testID="android-library-filter-updated" onPress={() => libFilter.set("updated")} />
            <Chip label="有未读" selected={activeFilter === "unread"} testID="android-library-filter-unread" onPress={() => libFilter.set("unread")} />
          </View>
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
            <Txt size={12} tone="dim">
              排序
            </Txt>
            <Chip label="最近更新" selected={activeSort === "recent"} testID="android-library-sort-recent" onPress={() => libSort.set("recent")} />
            <Chip label="名称" selected={activeSort === "title"} testID="android-library-sort-title" onPress={() => libSort.set("title")} />
            <Chip label="集数" selected={activeSort === "episodes"} testID="android-library-sort-episodes" onPress={() => libSort.set("episodes")} />
          </View>
        </View>
        <LibraryList />
      </AndroidPage>
    );
  };
}

