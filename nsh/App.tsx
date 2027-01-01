import { Image, View, effect, mount, safeArea, windowSize } from "nsh";
import {
  appearance,
  bootstrap,
  navigateTab,
  nextTrack,
  openScreen,
  playback,
  playbackActive,
  playbackStatus,
  playStation,
  prevTrack,
  queue,
  queueIndex,
  resolvedTheme,
  screen,
  seekTo,
  stationById,
  stopPlayback,
  tab,
  toast,
  togglePlayback,
  track,
  trackIsPlaying,
} from "./src/store";
import {
  nativeMediaHostActive,
  notificationPermission,
  onDeepLink,
  onTransport,
  requestNotificationPermission,
  syncLyrics,
  syncSession,
} from "./src/platform/android";
import {
  currentOs,
  notificationPlanFor,
  requestNotificationPermissionFor,
  systemNotificationBridge,
} from "./src/platform/adaptation";
import type { TabId } from "./src/store";
import { Cover, Icon, IconButton, Txt, pressMotion } from "./src/ui";
import type { IconName } from "./src/ui";
import { alpha } from "./src/theme/color";
import { HomePage } from "./src/pages/Home";
import { RadioPage } from "./src/pages/Radio";
import { LibraryPage } from "./src/pages/Library";
import { MePage } from "./src/pages/Me";
import { PlayerScreen } from "./src/pages/Player";
import { AppearancePage } from "./src/pages/Appearance";
import { ThemesPage } from "./src/pages/Themes";
import { PluginsPage } from "./src/pages/Plugins";
import { AboutPage } from "./src/pages/About";
import { DesktopHost } from "./src/desktop";
import { MusicHomePage } from "./src/pages/MusicHome";
import { AiPage } from "./src/pages/Ai";
import { TranscriptPage } from "./src/pages/Transcript";
import { StudyPage } from "./src/pages/Study";
import { YearEndPage } from "./src/pages/YearEnd";
import { RulesPage } from "./src/pages/Rules";
import { ShareCardPage } from "./src/pages/ShareCard";
import { AiSettingsPage } from "./src/pages/AiSettings";
import { bootstrapAiState } from "./src/ai/state";
import { AndroidShell, androidToastOffset } from "./src/android/AndroidShell";

const TABS: Array<{ id: TabId; label: string; icon: IconName }> = [
  { id: "home", label: "首页", icon: "home" },
  { id: "radio", label: "电台", icon: "radio" },
  { id: "library", label: "资料库", icon: "library" },
  { id: "me", label: "我的", icon: "settings" },
];

function Sidebar() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const current = tab();
    return (
      <View
        style={{
          width: 228,
          height: "100%",
          paddingHorizontal: 14,
          paddingTop: 20,
          paddingBottom: 16,
          backgroundColor: p.nav,
        }}
      >
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingHorizontal: 8, marginBottom: 20 }}>
          <View style={{ width: 30, height: 30, borderRadius: 9, backgroundColor: "#1E3E59", alignItems: "center", justifyContent: "center" }}>
            <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 2.5 }}>
              <View style={{ width: 3.5, height: 10, borderRadius: 2, backgroundColor: "#FFFFFF" }} />
              <View style={{ width: 3.5, height: 7, borderRadius: 2, backgroundColor: "#FFFFFF" }} />
              <View style={{ width: 3.5, height: 13, borderRadius: 2, backgroundColor: "#FFFFFF" }} />
            </View>
            <View style={{ width: 16, height: 2.5, borderRadius: 2, backgroundColor: "#7FE5C6", marginTop: 3 }} />
          </View>
          <Txt font="title" size={18} weight={800} color={p.nav_in}>
            MyTranscript
          </Txt>
        </View>

        <View style={{ gap: 4 }}>
          {TABS.map((item) => {
            const active = current === item.id && screen() === "main";
            return (
              <View
                role="button"
                accessibilityLabel={item.label}
                accessibilityState={{ selected: active }}
                testID={`nav-${item.id}`}
                onPress={() => navigateTab(item.id)}
                style={
                  {
                    flexDirection: "row",
                    alignItems: "center",
                    gap: 12,
                    height: 44,
                    paddingHorizontal: 12,
                    borderRadius: r.radius + 2,
                    backgroundColor: active ? p.nav2 : "transparent",
                    ...pressMotion(r),
                  } as any
                }
                activeStyle={{ opacity: 0.7 } as any}
              >
                <Icon name={item.icon} size={20} color={active ? p.nav_in : p.nav_muted} />
                <Txt size={15} weight={active ? 700 : 500} color={active ? p.nav_in : p.nav_muted}>
                  {item.label}
                </Txt>
              </View>
            );
          })}
        </View>

        <View style={{ flex: 1 }} />

        <View
          role="button"
          accessibilityLabel={`当前主题 ${r.spec.name}`}
          testID="sidebar-theme"
          onPress={() => openScreen("themes")}
          style={
            {
              flexDirection: "row",
              alignItems: "center",
              gap: 10,
              paddingHorizontal: 12,
              paddingVertical: 10,
              borderRadius: r.radius + 2,
              backgroundColor: p.nav2,
              ...pressMotion(r),
            } as any
          }
          activeStyle={{ opacity: 0.7 } as any}
        >
          <Icon name="theme" size={18} color={p.nav_muted} />
          <View style={{ flex: 1, gap: 1 }}>
            <Txt size={13.5} weight={600} color={p.nav_in} numberOfLines={1}>
              {r.spec.name}
            </Txt>
            <Txt size={11.5} color={p.nav_muted} numberOfLines={1}>
              {appearance() === "system" ? "跟随系统" : appearance() === "light" ? "浅色" : "深色"}
            </Txt>
          </View>
        </View>
      </View>
    );
  };
}

function BottomTabs() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const current = tab();
    return (
      <View
        testID="bottom-tabs"
        style={{
          height: 62,
          flexDirection: "row",
          alignItems: "center",
          justifyContent: "space-around",
          paddingHorizontal: 6,
          backgroundColor: p.bg,
        }}
      >
        {TABS.map((item) => {
          const active = current === item.id && screen() === "main";
          return (
            <View
              role="button"
              accessibilityLabel={item.label}
              accessibilityState={{ selected: active }}
              testID={`nav-${item.id}`}
              onPress={() => navigateTab(item.id)}
              style={{ flex: 1, alignItems: "center", justifyContent: "center", gap: 3, height: 54, ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.7 } as any}
            >
              <Icon name={item.icon} size={22} color={active ? p.accent : p.muted} />
              <Txt size={11} weight={active ? 700 : 500} color={active ? p.accent : p.muted}>
                {item.label}
              </Txt>
            </View>
          );
        })}
      </View>
    );
  };
}

function MiniPlayer(props: { wide: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const st = playbackStatus();
    const ws = windowSize().width;
    if (!t) return null;
    const playing = playbackActive();
    const status =
      st === "playing"
        ? t.isLive ? "直播中" : "播放中"
        : st === "loading"
          ? "缓冲中"
          : st === "paused"
            ? "已暂停"
            : st === "error"
              ? "连接失败"
              : st === "ended"
                ? "已播完"
                : "";
    const width = props.wide ? 320 : Math.min(320, Math.max(220, (ws > 0 ? ws : 400) - 28));
    return (
      <View
        testID="mini-player"
        style={{
          position: "absolute",
          right: props.wide ? 26 : 14,
          bottom: props.wide ? 22 : 74,
          width,
          height: 56,
          borderRadius: 999,
          backgroundColor: p.panel,
          flexDirection: "row",
          alignItems: "center",
          paddingLeft: 6,
          paddingRight: 6,
          gap: 6,
          boxShadow: [{ x: 0, y: 6, blur: 16, spread: 0, color: "#0000002e" }],
        }}
      >
        <View
          role="button"
          accessibilityLabel={`打开播放器 ${t.title}`}
          testID="mini-open"
          onPress={() => openScreen("player")}
          style={{ flex: 1, flexDirection: "row", alignItems: "center", gap: 10, height: "100%", overflow: "hidden" }}
        >
          <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={44} shape="circle" glyphSize={17} />
          <View style={{ flex: 1, gap: 1, justifyContent: "center" }}>
            <Txt size={14} weight={600} numberOfLines={1} testID="mini-title">
              {t.title}
            </Txt>
            <Txt size={11.5} tone={st === "error" ? "danger" : "muted"} numberOfLines={1} testID="mini-status">
              {status}
            </Txt>
          </View>
        </View>
        <IconButton
          icon={playing ? "pause" : "play"}
          label={playing ? "暂停" : "播放"}
          testID="mini-play-toggle"
          size={42}
          iconSize={19}
          color={p.on_accent}
          style={{ backgroundColor: p.accent }}
          onPress={togglePlayback}
        />
      </View>
    );
  };
}

function ToastOverlay(props: { wide: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const message = toast();
    if (!message) return null;
    // Android floats a dock and a mini capsule at the bottom: lift the toast above them.
    const bottom =
      currentOs() === "android"
        ? androidToastOffset() + safeArea().bottom
        : props.wide
          ? 96
          : 148;
    return (
      <View style={{ position: "absolute", left: 0, right: 0, bottom, alignItems: "center", pointerEvents: "none" }}>
        <View testID="toast" style={{ backgroundColor: p.ink, paddingHorizontal: 16, paddingVertical: 9, borderRadius: 999 }}>
          <Txt size={13.5} weight={500} color={p.bg}>{message}</Txt>
        </View>
      </View>
    );
  };
}

function MainScreen() {
  return () => {
    const s = screen();
    if (s === "player") return <PlayerScreen />;
    if (s === "appearance") return <AppearancePage />;
    if (s === "themes") return <ThemesPage />;
    if (s === "plugins") return <PluginsPage />;
    if (s === "about") return <AboutPage />;
    if (s === "music") return <MusicHomePage />;
    if (s === "ai") return <AiPage />;
    if (s === "transcript") return <TranscriptPage />;
    if (s === "study") return <StudyPage />;
    if (s === "year-end") return <YearEndPage />;
    if (s === "share") return <ShareCardPage />;
    if (s === "ai-settings") return <AiSettingsPage />;
    if (s === "rules") return <RulesPage />;
    const current = tab();
    if (current === "radio") return <RadioPage />;
    if (current === "library") return <LibraryPage />;
    if (current === "me") return <MePage />;
    return <HomePage />;
  };
}

function ThemeBackdrop() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const bg = r.background;
    const fx = r.effects;
    if (!bg && fx.background === "none") return null;
    const fit = bg ? (bg.fit === "contain" ? "contain" : bg.fit === "stretch" ? "fill" : "cover") : "cover";
    const lineCount = 36;
    return (
      <View testID="theme-backdrop" style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, pointerEvents: "none", overflow: "hidden" }}>
        {bg ? (
          <Image
            src={bg.url}
            style={{
              position: "absolute", left: 0, top: 0, width: "100%", height: "100%",
              objectFit: fit as any, opacity: bg.opacity,
              ...(bg.blur > 0 ? { filter: `blur(${bg.blur}px)` } : {}),
            } as any}
          />
        ) : null}
        {bg && bg.dim > 0 ? (
          <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: alpha("#000000", Math.min(0.85, bg.dim * 0.8)) }} />
        ) : null}
        {fx.background === "glow" ? (
          <View style={{ position: "absolute", left: 0, top: 0, right: 0, height: "58%", backgroundImage: `linear-gradient(180deg, ${alpha(p.accent, 0.2 * fx.intensity)}, transparent)` }} />
        ) : null}
        {fx.background === "scanlines" ? (
          <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, justifyContent: "space-between" }}>
            {Array.from({ length: lineCount }).map(() => (
              <View style={{ height: 1, backgroundColor: alpha(p.ink, 0.025 + 0.04 * fx.intensity) }} />
            ))}
          </View>
        ) : null}
        {fx.background === "grain" || fx.background === "ripple" ? (
          <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundImage: `linear-gradient(135deg, ${alpha(p.accent, 0.1 * fx.intensity)}, transparent 55%, ${alpha(p.accent2, 0.08 * fx.intensity)})` }} />
        ) : null}
      </View>
    );
  };
}

let notificationPermissionAsked = false;
let lastBridgeStatus = "";

/**
 * Asks for notification permission once when playback first starts: the native Android host
 * owns POST_NOTIFICATIONS on Android, nsh's Notifications asks on iOS and the web, and desktops
 * skip the prompt.
 */
async function ensureNotificationPermission(): Promise<void> {
  if (notificationPermissionAsked) return;
  const os = currentOs();
  const plan = notificationPlanFor(os, nativeMediaHostActive());
  if (plan === "skip-desktop") return;
  notificationPermissionAsked = true;
  if (plan === "android-host") {
    const state = await notificationPermission();
    if (state === "prompt") await requestNotificationPermission();
    return;
  }
  await requestNotificationPermissionFor(os, false, systemNotificationBridge());
}

/** Routes myt:// links delivered through nsh's UrlScheme on every platform (and the Android host). */
function useAppLinkBridge() {
  effect(() => {
    const offDeepLink = onDeepLink((route) => {
      if (route.tab) navigateTab(route.tab);
      if (route.stationId) {
        const station = stationById(route.stationId);
        if (station) {
          playStation(station, undefined, { openPlayer: true });
          return;
        }
      }
      if (route.screen) openScreen(route.screen);
    });
    return () => offDeepLink();
  });
}

/** Bridges the app's playback and navigation to the native Android host (no-op elsewhere). */
function useAndroidHostBridge() {
  effect(() => {
    const status = playback().status;
    if (status === lastBridgeStatus) return;
    lastBridgeStatus = status;
    if (status === "playing") void ensureNotificationPermission();
  });

  effect(() => {
    if (!nativeMediaHostActive()) return;
    const t = track();
    const st = playback();
    if (!t || st.status === "idle") {
      syncSession({ title: "", status: "idle", isLive: false });
      return;
    }
    const q = queue();
    const qi = queueIndex();
    const durationMs = !t.isLive && Number.isFinite(st.duration) && st.duration > 0 ? Math.round(st.duration * 1000) : undefined;
    syncSession({
      title: t.title,
      artist: t.subtitle,
      album: t.isLive ? "直播电台" : "MyTranscript",
      status: st.status,
      isLive: t.isLive,
      durationMs,
      positionMs: Math.max(0, Math.round(st.current * 1000)),
      canNext: q.length > 1,
      canPrev: q.length > 1 || (!t.isLive && st.current > 3),
      artwork: t.artwork,
      queueIndex: qi,
      queueCount: q.length,
    });
  });

  effect(() => {
    if (!nativeMediaHostActive()) return;
    const t = track();
    const st = playback();
    if (!t) {
      syncLyrics({ enabled: false, lines: [] });
      return;
    }
    const lines = (t.lyrics ?? []).map((line) => ({ timeMs: Math.round(line.time * 1000), text: line.text }));
    syncLyrics({
      enabled: lines.length > 0,
      synced: lines.length > 0,
      trackTitle: t.title,
      artist: t.subtitle,
      stationName: t.isLive ? t.title : "",
      positionMs: Math.max(0, Math.round(st.current * 1000)),
      lines,
    });
  });

  effect(() => {
    if (!nativeMediaHostActive()) return;
    const offTransport = onTransport((event) => {
      switch (event.action) {
        case "play":
          if (!trackIsPlaying()) togglePlayback();
          break;
        case "pause":
          if (trackIsPlaying()) togglePlayback();
          break;
        case "toggle":
          togglePlayback();
          break;
        case "next":
          nextTrack();
          break;
        case "prev":
          prevTrack();
          break;
        case "stop":
          stopPlayback();
          break;
        case "seek":
          if (typeof event.positionMs === "number") seekTo(Math.max(0, event.positionMs / 1000));
          break;
      }
    });
    return () => {
      offTransport();
    };
  });
}

function App() {
  void bootstrap();
  void bootstrapAiState();
  useAppLinkBridge();
  useAndroidHostBridge();

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    if (currentOs() === "android") {
      return (
        <View testID="android-root" style={{ flex: 1, position: "relative", overflow: "hidden", backgroundColor: p.bg }}>
          <ThemeBackdrop />
          <AndroidShell />
          <ToastOverlay wide={false} />
        </View>
      );
    }
    const ws = windowSize();
    const wide = ws.width >= 900;

    return (
      <View
        class="pl-[env(safe-area-inset-left)] pr-[env(safe-area-inset-right)] pt-[env(safe-area-inset-top)] pb-[env(safe-area-inset-bottom)]"
        style={{
          flex: 1,
          flexDirection: "row",
          backgroundColor: p.bg,
        }}
      >
        {wide ? <Sidebar /> : null}
        <DesktopHost />
        <View style={{ flex: 1, position: "relative", overflow: "hidden" }}>
          <ThemeBackdrop />
          <View style={{ flex: 1 }}>
            <MainScreen />
          </View>
          {!wide ? <BottomTabs /> : null}
          {track() && screen() !== "player" ? <MiniPlayer wide={wide} /> : null}
          <ToastOverlay wide={wide} />
        </View>
      </View>
    );
  };
}

mount(App);
