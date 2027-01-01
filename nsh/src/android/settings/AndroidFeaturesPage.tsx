// Android「全部功能」页（对齐旧 ExpressiveSheets.kt FeaturesSheet）：
// 9 个快捷格 + 宽条入口，全部指向 nsh 已存在的真实路由/操作，不做假入口。

import { Scroll, View } from "nsh";
import {
  clearSleepTimer,
  cyclePlaybackRate,
  enqueueTrack,
  goBack,
  navigateTab,
  openScreen,
  playbackRate,
  queue,
  resolvedTheme,
  setSleepTimer,
  showToast,
  sleepTimer,
  track,
} from "../../store";
import { Txt, pressMotion } from "../../ui";
import { ScreenHeader } from "../../ui";
import { toggleEpisodeFavorite, isEpisodeFavorite, findEpisodeRef } from "../library/state";
import { sleepSummary } from "../player/parts";
import { studyCardsEnabled } from "../study/cards";

function quickCell(label: string, testID: string, onPress: () => void, selected = false, disabled = false) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const fg = selected ? p.accent : p.ink;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        accessibilityState={{ selected, disabled }}
        testID={testID}
        onPress={() => {
          if (!disabled) onPress();
        }}
        style={{
          flex: 1,
          height: 80,
          borderRadius: 18,
          alignItems: "center",
          justifyContent: "center",
          paddingHorizontal: 4,
          backgroundColor: selected ? resolvedThemeColor(0.12) : "transparent",
          opacity: disabled ? 0.4 : 1,
        } as any}
      >
        <Txt size={12} weight={600} color={fg} numberOfLines={1}>
          {label}
        </Txt>
      </View>
    );
  };
}

function resolvedThemeColor(alpha: number): string {
  const p = resolvedTheme().palette;
  return p.accent && p.accent.startsWith("#") && p.accent.length === 7
    ? `${p.accent}${Math.round(Math.max(0, Math.min(1, alpha)) * 255).toString(16).padStart(2, "0")}`
    : p.panel2;
}

function wideRow(label: string, testID: string, onPress: () => void) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        testID={testID}
        onPress={onPress}
        style={{ height: 54, borderRadius: 18, paddingHorizontal: 15, flexDirection: "row", alignItems: "center", ...pressMotion(r) } as any}
      >
        <Txt size={15.5} weight={700} color={p.ink} style={{ flex: 1 }} numberOfLines={1}>
          {label}
        </Txt>
        <Txt size={16} weight={500} color={p.muted} numberOfLines={1}>
          ›
        </Txt>
      </View>
    );
  };
}

export function AndroidFeaturesPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const inQueue = !!t && queue().some((x) => x.id === t.id);
    const ref = t?.podcastId && t?.episodeGuid ? findEpisodeRef(t.podcastId, t.episodeGuid) : undefined;
    const liked = ref ? isEpisodeFavorite(ref.sub.id, ref.item.guid) : false;
    const timer = sleepTimer();
    const sleepLabel = timer.kind === "off" ? "睡眠定时" : sleepSummary();
    const toggleSleep = () => {
      if (timer.kind !== "off") {
        clearSleepTimer();
        showToast("已关闭睡眠定时");
        return;
      }
      setSleepTimer(30);
      showToast("睡眠定时 30 分钟");
    };
    const toggleLike = () => {
      if (!ref) {
        showToast("当前没有可收藏的单集");
        return;
      }
      toggleEpisodeFavorite(ref);
    };
    const addQueue = () => {
      if (!t) {
        showToast("当前没有可加入队列的播放内容");
        return;
      }
      if (inQueue) {
        openScreen("android-queue");
        return;
      }
      enqueueTrack(t);
      showToast("已加入队列");
    };
    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID="android-features-page">
        <ScreenHeader title="全部功能" onBack={goBack} />
        <Scroll testID="features-scroll" style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 720, alignSelf: "center", paddingHorizontal: 14, paddingTop: 4, paddingBottom: 160 }}>
            <View style={{ flexDirection: "row", gap: 8 }}>
              {quickCell("播放队列", "features-queue", () => openScreen("android-queue"))()}
              {quickCell("文字稿", "features-transcript", () => openScreen("android-reader"))()}
              {quickCell("搜索", "features-search", () => openScreen("android-search"))()}
            </View>
            <View style={{ flexDirection: "row", gap: 8, marginTop: 8 }}>
              {quickCell("设置", "features-settings", () => openScreen("android-settings"))()}
              {quickCell(inQueue ? "已在队列" : "加入队列", "features-queue-add", addQueue, inQueue, !t)()}
              {quickCell(`倍速 ${playbackRate()}×`, "features-speed", () => cyclePlaybackRate())()}
            </View>
            <View style={{ flexDirection: "row", gap: 8, marginTop: 8 }}>
              {quickCell(sleepLabel, "features-sleep", toggleSleep, timer.kind !== "off")()}
              {quickCell("下载", "features-download", () => openScreen("android-downloads"))()}
              {quickCell(liked ? "已喜欢" : "喜欢", "features-like", toggleLike, liked, !ref)()}
            </View>
            <View style={{ marginTop: 4 }}>
              {wideRow("播放页", "features-open-player", () => openScreen("player"))()}
              {wideRow("我的", "features-open-me", () => navigateTab("me"))()}
              {wideRow("发现", "features-open-discover", () => navigateTab("discover"))()}
              {wideRow("全部节目", "features-open-allshows", () => openScreen("android-all-shows"))()}
              {wideRow("我的播客", "features-open-library", () => navigateTab("library"))()}
              {wideRow("电台", "features-open-radio", () => navigateTab("radio"))()}
              {wideRow("收藏单集", "features-open-favorites", () => openScreen("android-favorites"))()}
              {wideRow("视频播放", "features-open-video", () => openScreen("android-video"))()}
              {wideRow("阅读页", "features-open-reader", () => openScreen("android-reader"))()}
              {wideRow("摘录与笔记", "features-open-notes", () => openScreen("android-notes"))()}
              {studyCardsEnabled() ? wideRow("学习卡片", "features-open-cards", () => openScreen("android-cards"))() : null}
              {wideRow("本地文件", "features-open-localfiles", () => openScreen("android-localfiles"))()}
              {wideRow("下载管理", "features-open-downloads", () => openScreen("android-downloads"))()}
              {wideRow("主题外观", "features-open-themes", () => openScreen("android-theme-editor"))()}
              {wideRow("插件管理", "features-open-plugins", () => openScreen("android-plugin-management"))()}
              {wideRow("关于与诊断", "features-open-about", () => openScreen("about"))()}
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
