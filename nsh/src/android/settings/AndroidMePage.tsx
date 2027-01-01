// Android「我的」页：头像与版本、真实收听摘要、浏览/内容/智能工具/管理入口（只挂真实可路由页面）。
import { Scroll, View, effect, untracked } from "nsh";
import {
  activeThemeId,
  appVersionLabel,
  favorites,
  findTheme,
  history,
  navigateTab,
  openScreen,
  queue,
  queueIndex,
  resolvedTheme,
} from "../../store";
import { bootstrapAiState, excerptStore, settings as aiSettings, studyStore } from "../../ai/state";
import { pluginDisplayStatus } from "../../plugins/manager";
import { plugins } from "../../plugins/registry";
import { listeningLog } from "../../study/listening_store";
import {
  completedDownloads,
  ensureLibraryBoot,
  episodeFavorites,
  historyTimeline,
  inboxItems,
} from "../library/state";
import { allBookmarks, allNotes, bootstrapAndroidTranscript } from "../transcript/transcriptState";
import { openNotesTab } from "../library/AndroidNotesPage";
import { bootStudyCardsPref, studyCardsEnabled } from "../study/cards";
import { discoverModuleEnabled, musicSourceAvailable } from "../shell/dockAvailability";
import { openDockConfig } from "../shell/dockStore";
import { computeListeningStats } from "./stats";
import { formatMinutes, NavRow, SectionTitle } from "./parts";
import { Icon, Txt, pressMotion } from "../../ui";

function ProfileHeader() {
  return () => {
    const r = resolvedTheme();
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 14, paddingTop: 18 }}>
        <View
          style={{
            width: 56,
            height: 56,
            borderRadius: 16,
            backgroundColor: "#1E3E59",
            alignItems: "center",
            justifyContent: "center",
            gap: 5,
          }}
        >
          <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 5 }}>
            <View style={{ width: 6, height: 17, borderRadius: 3, backgroundColor: "#FFFFFF" }} />
            <View style={{ width: 6, height: 12, borderRadius: 3, backgroundColor: "#FFFFFF" }} />
            <View style={{ width: 6, height: 21, borderRadius: 3, backgroundColor: "#FFFFFF" }} />
          </View>
          <View style={{ width: 27, height: 5, borderRadius: 3, backgroundColor: "#7FE5C6" }} />
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt font="title" size={20} weight={700}>MyTranscript</Txt>
          <Txt size={13} tone="muted" testID="android-me-version">{appVersionLabel()}</Txt>
        </View>
      </View>
    );
  };
}

function ListeningSummary() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const stats = computeListeningStats(listeningLog());
    const hasData = stats.totalSeconds >= 1;
    return (
      <View
        role="button"
        accessibilityLabel="收听统计"
        testID="android-me-stats"
        onPress={() => openScreen("android-stats")}
        style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 8, ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.65 } as any}
      >
        <View style={{ flex: 1, gap: 4 }}>
          {hasData ? (
            <>
              <Txt font="title" size={24} weight={700} testID="android-me-total">
                累计 {formatMinutes(stats.totalSeconds)}
              </Txt>
              <Txt size={13} tone="muted" testID="android-me-summary">
                本月 {formatMinutes(stats.currentMonthSeconds)} · 连续 {stats.streakDays} 天 · 听过 {stats.listenedEpisodes} 集
              </Txt>
            </>
          ) : (
            <>
              <Txt size={17} weight={600} tone="soft">还没有收听记录</Txt>
              <Txt size={12.5} tone="muted">开始播放后自动统计</Txt>
            </>
          )}
        </View>
        <Icon name="chevron-right" size={17} color={p.dim} />
      </View>
    );
  };
}

export function AndroidMePage() {
  effect(() => {
    queueMicrotask(() => {
      untracked(() => {
        void ensureLibraryBoot();
        void bootstrapAndroidTranscript();
        void bootstrapAiState();
        void bootStudyCardsPref();
      });
    });
  });
  return () => {
    const theme = findTheme(activeThemeId());
    const list = plugins();
    const enabledCount = list.filter((pl) => pluginDisplayStatus(pl) === "running").length;
    const audioSourceCount = list.filter((pl) => Boolean(pl.manifest.audioSource) || pl.manifest.provides.includes("media.home")).length;
    const study = studyStore();
    const excerpts = excerptStore();
    const favoriteCount = favorites().length + episodeFavorites().length + excerpts.items.length;
    const historyCount = history().length + historyTimeline().length;
    const downloadCount = completedDownloads().length;
    const bookmarkCount = allBookmarks().length;
    const noteCount = allNotes().length;
    const excerptCount = excerpts.items.length;
    const inbox = inboxItems();
    const unreadCount = inbox.filter((it) => it.unread).length;
    const upcoming = queueIndex() >= 0 ? Math.max(0, queue().length - queueIndex() - 1) : queue().length;
    const aiModel = aiSettings().llm.model;
    const r = resolvedTheme();
    const p = r.palette;

    return (
      <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
        <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingBottom: 160, gap: 12 }}>
          <ProfileHeader />
          <ListeningSummary />

          <View style={{ gap: 2 }}>
            <SectionTitle label="浏览" />
            <NavRow icon="library" label="我的播客" testID="android-me-library" onPress={() => navigateTab("library")} />
            <NavRow icon="info" label="更新日历" testID="android-me-calendar" onPress={() => openScreen("android-calendar")} />
            {discoverModuleEnabled() ? (
              <NavRow icon="search" label="发现" testID="android-me-discover" onPress={() => navigateTab("discover")} />
            ) : null}
            <NavRow icon="radio" label="电台" testID="android-me-radio" onPress={() => navigateTab("radio")} />
            {musicSourceAvailable() ? (
              <NavRow icon="disc" label="音乐" testID="android-me-music" onPress={() => navigateTab("music")} />
            ) : null}
          </View>

          <View style={{ gap: 2 }}>
            <SectionTitle label="内容" />
            <NavRow icon="heart" label="收藏" value={`${favoriteCount} 个`} testID="android-me-favorites" onPress={() => openScreen("android-favorites")} />
            <NavRow icon="queue" label="历史" value={`${historyCount} 条`} testID="android-me-history" onPress={() => openScreen("android-history")} />
            <NavRow icon="download" label="下载" value={`${downloadCount} 个`} testID="android-me-downloads" onPress={() => openScreen("android-downloads")} />
            <NavRow icon="library" label="笔记" value={`书签 ${bookmarkCount} · 笔记 ${noteCount} · 摘录 ${excerptCount}`} testID="android-me-notes" onPress={() => openNotesTab("bookmarks")} />
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingLeft: 46, paddingBottom: 2 }}>
              {[
                { id: "excerpts" as const, label: `摘录 ${excerptCount}`, testID: "android-me-excerpts" },
                { id: "bookmarks" as const, label: `书签 ${bookmarkCount}`, testID: "android-me-bookmarks" },
                { id: "notes" as const, label: `笔记 ${noteCount}`, testID: "android-me-notes-tab" },
              ].map((entry) => (
                <View
                  role="button"
                  accessibilityLabel={`打开${entry.label}`}
                  testID={entry.testID}
                  onPress={() => openNotesTab(entry.id)}
                  style={{ height: 32, paddingHorizontal: 12, borderRadius: 16, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
                >
                  <Txt size={12.5} weight={600} color={p.muted} numberOfLines={1}>
                    {entry.label}
                  </Txt>
                </View>
              ))}
            </View>
            <NavRow icon="disc" label="本地文件" testID="android-me-localfiles" onPress={() => openScreen("android-localfiles")} />
            <NavRow icon="theme" label="学习与摘录" value={`${study.vocab.length} 词 · ${excerpts.items.length} 摘录`} testID="android-me-study" onPress={() => openScreen("study")} />
            {studyCardsEnabled() ? (
              <NavRow icon="library" label="学习卡片" testID="android-me-cards" onPress={() => openScreen("android-cards")} />
            ) : null}
            <NavRow icon="settings" label="转写与字幕" testID="android-me-transcript" onPress={() => openScreen("transcript")} />
            <NavRow icon="info" label="年度回顾" testID="android-me-year-end" onPress={() => openScreen("year-end")} />
            <NavRow icon="download" label="收件箱" value={unreadCount > 0 ? `${unreadCount} 未读` : `${inbox.length} 条`} testID="android-me-inbox" onPress={() => openScreen("android-inbox")} />
            <NavRow icon="queue" label="队列" value={upcoming > 0 ? `${upcoming} 待播` : "空"} testID="android-me-queue" onPress={() => openScreen("android-queue")} />
          </View>

          <View style={{ gap: 2 }}>
            <SectionTitle label="智能与分享" />
            <NavRow icon="search" label="AI 助手" value={aiModel || "未配置模型"} testID="android-me-ai" onPress={() => openScreen("ai")} />
            <NavRow icon="theme" label="分享卡片" testID="android-me-share" onPress={() => openScreen("share")} />
          </View>

          <View style={{ gap: 2 }}>
            <SectionTitle label="管理" />
            <NavRow icon="settings" label="设置" testID="android-me-settings" onPress={() => openScreen("android-settings")} />
            <NavRow icon="theme" label="主题与样式" value={theme ? theme.name : undefined} testID="android-me-themes" onPress={() => openScreen("android-theme-editor")} />
            <NavRow icon="plugin" label="插件管理" value={`${enabledCount} / ${list.length} 启用`} testID="android-me-plugins" onPress={() => openScreen("android-plugin-management")} />
            <NavRow icon="disc" label="音源" value={audioSourceCount > 0 ? `${audioSourceCount} 个来源` : "由插件提供"} testID="android-me-audio-sources" onPress={() => openScreen("android-audio-sources")} />
            <NavRow icon="home" label="底栏自定义" testID="android-me-dock-config" onPress={openDockConfig} />
            <NavRow icon="queue" label="全部功能" testID="android-me-features" onPress={() => openScreen("android-features")} />
          </View>
        </View>
      </Scroll>
    );
  };
}
