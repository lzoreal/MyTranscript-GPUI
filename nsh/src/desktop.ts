// Desktop shell integration: native application menu, tray icon, global shortcuts
// and window title / taskbar progress. Every API is a no-op (or returns false)
// outside desktop targets, so web and Android builds keep the same bundle.

import { MediaSession, effect, platform, signal } from "nsh";
import {
  Application,
  GlobalShortcut,
  Menu,
  Tray,
  Window,
  isAvailable,
  windows,
  type MenuItem,
} from "nsh/desktop";
import trayIcon from "../assets/icon.svg";
import {
  navigateTab,
  openScreen,
  nextTrack,
  prevTrack,
  seekTo,
  showToast,
  stopPlayback,
  togglePlayback,
  track,
  playback,
  type TabId,
} from "./store";
import { promptForAppUpdate } from "./desktopUpdate";
import { excerptNow, markMoment } from "./desktopActions";
import { toggleFloatingCaptions } from "./floatingCaptions";
import { desktopSmtcStateFor, mediaMetadataForTrack, syncDesktopSmtc } from "./desktopNative";

export const desktopAvailable = isAvailable;

export interface DesktopShortcut {
  id:
    | "toggle-window"
    | "play-pause"
    | "previous"
    | "next"
    | "seek-back"
    | "seek-fwd"
    | "mark-moment"
    | "excerpt-now"
    | "toggle-captions";
  accelerator: string;
  label: string;
}

export const DESKTOP_SHORTCUTS: readonly DesktopShortcut[] = [
  { id: "toggle-window", accelerator: "mod+alt+w", label: "显示/隐藏主窗口" },
  { id: "play-pause", accelerator: "mod+alt+space", label: "播放/暂停" },
  { id: "previous", accelerator: "mod+alt+left", label: "上一首" },
  { id: "next", accelerator: "mod+alt+right", label: "下一首" },
  { id: "seek-back", accelerator: "mod+alt+shift+left", label: "后退 15 秒" },
  { id: "seek-fwd", accelerator: "mod+alt+shift+right", label: "前进 30 秒" },
  { id: "mark-moment", accelerator: "mod+alt+m", label: "标记此刻" },
  { id: "excerpt-now", accelerator: "mod+alt+e", label: "摘录当前句" },
  { id: "toggle-captions", accelerator: "mod+alt+h", label: "悬浮字幕窗" },
];

/** Whether each global shortcut was accepted by the operating system. */
export const shortcutStatus = signal<Record<string, boolean>>({});
export const desktopInstalled = signal<boolean>(false);

let installed = false;
let lastTrayTooltip = "";
let lastTitle = "";
let lastSmtcKey = "";

function mainWindow() {
  const list = windows();
  return list.find((w) => w.main) ?? list[0] ?? null;
}

function toggleMainWindow(): void {
  if (!isAvailable) return;
  const win = mainWindow();
  if (!win) return;
  const state = win.state();
  if (state && state.visible && state.focused) {
    win.hide();
  } else {
    win.show();
    win.focus();
  }
}

function showMainWindow(): void {
  if (!isAvailable) return;
  const win = mainWindow();
  if (!win) return;
  win.show();
  win.focus();
}

function selectTab(id: TabId): void {
  navigateTab(id);
  showMainWindow();
}

function seekRelative(delta: number): void {
  const t = track();
  const st = playback();
  if (!t || t.isLive || st.duration <= 0 || !Number.isFinite(st.duration)) return;
  const next = Math.max(0, Math.min(st.duration, st.current + delta));
  seekTo(next);
}

function openAppScreen(next: "themes" | "plugins" | "appearance" | "about" | "player"): void {
  openScreen(next);
  showMainWindow();
}

export function buildAppMenu(): MenuItem[] {
  return [
    {
      label: "文件",
      submenu: [
        { label: "隐藏到后台", shortcut: "mod+w", onSelect: toggleMainWindow },
        { type: "separator" },
        { role: "close", label: "关闭窗口" },
        { role: "quit", label: "退出 MyTranscript" },
      ],
    },
    {
      label: "播放",
      submenu: [
        { label: "播放 / 暂停", shortcut: "space", when: "notEditing", onSelect: togglePlayback },
        { label: "上一首", shortcut: "[", when: "notEditing", onSelect: prevTrack },
        { label: "下一首", shortcut: "]", when: "notEditing", onSelect: nextTrack },
        { type: "separator" },
        { label: "后退 15 秒", onSelect: () => seekRelative(-15) },
        { label: "前进 30 秒", onSelect: () => seekRelative(30) },
        { type: "separator" },
        { label: "标记此刻", shortcut: "mod+alt+m", onSelect: markMoment },
        { label: "摘录当前句", shortcut: "mod+alt+e", onSelect: excerptNow },
        { type: "separator" },
        { label: "停止", onSelect: stopPlayback },
      ],
    },
    {
      label: "视图",
      submenu: [
        { label: "首页", shortcut: "mod+1", onSelect: () => selectTab("home") },
        { label: "电台", shortcut: "mod+2", onSelect: () => selectTab("radio") },
        { label: "资料库", shortcut: "mod+3", onSelect: () => selectTab("library") },
        { label: "我的", shortcut: "mod+4", onSelect: () => selectTab("me") },
        { type: "separator" },
        { label: "播放器", shortcut: "mod+5", onSelect: () => openAppScreen("player") },
        { label: "主题", shortcut: "mod+shift+t", onSelect: () => openAppScreen("themes") },
        { label: "插件", shortcut: "mod+shift+p", onSelect: () => openAppScreen("plugins") },
        { label: "外观", shortcut: "mod+,", onSelect: () => openAppScreen("appearance") },
        { label: "悬浮字幕窗", shortcut: "mod+alt+h", onSelect: toggleFloatingCaptions },
        { type: "separator" },
        { role: "minimize", label: "最小化" },
        { role: "zoom", label: "缩放" },
        { role: "toggleFullScreen", label: "切换全屏" },
      ],
    },
    {
      label: "帮助",
      submenu: [
        { label: "检查更新…", shortcut: "mod+shift+u", onSelect: promptForAppUpdate },
        { type: "separator" },
        { label: "关于 MyTranscript", shortcut: "f1", onSelect: () => openAppScreen("about") },
      ],
    },
  ];
}

export function buildTrayMenu(): MenuItem[] {
  return [
    { label: "显示主窗口", onSelect: showMainWindow },
    { type: "separator" },
    { label: "播放 / 暂停", onSelect: togglePlayback },
    { label: "上一首", onSelect: prevTrack },
    { label: "下一首", onSelect: nextTrack },
    { type: "separator" },
    { label: "标记此刻", onSelect: markMoment },
    { label: "摘录当前句", onSelect: excerptNow },
    { label: "悬浮字幕窗", onSelect: toggleFloatingCaptions },
    { type: "separator" },
    { label: "首页", onSelect: () => selectTab("home") },
    { label: "电台", onSelect: () => selectTab("radio") },
    { label: "资料库", onSelect: () => selectTab("library") },
    { label: "设置", onSelect: () => selectTab("me") },
    { type: "separator" },
    { label: "检查更新…", onSelect: promptForAppUpdate },
    { type: "separator" },
    { role: "quit", label: "退出 MyTranscript" },
  ];
}

function applyTray(): void {
  if (!isAvailable) return;
  const t = track();
  const st = playback().status;
  const status =
    st === "playing"
      ? "播放中"
      : st === "loading"
        ? "缓冲中"
        : st === "paused"
          ? "已暂停"
          : st === "error"
            ? "连接失败"
            : "";
  const tooltip = t ? `${t.title}${status ? " · " + status : ""} — MyTranscript` : "MyTranscript";
  if (tooltip === lastTrayTooltip) return;
  lastTrayTooltip = tooltip;
  try {
    Tray.set({
      icon: trayIcon,
      tooltip,
      menu: buildTrayMenu(),
      onClick: toggleMainWindow,
      onMenuOpen: applyTray,
    });
  } catch (err) {
    console.warn("tray unavailable", err);
  }
}

function applyWindowTitleAndProgress(): void {
  if (!isAvailable) return;
  const win = mainWindow();
  if (!win) return;
  const t = track();
  const st = playback();
  const title = t ? `${t.title} — MyTranscript` : "MyTranscript";
  const live = t?.isLive || !Number.isFinite(st.duration) || st.duration <= 0;
  let progress: { value?: number | null; state?: "normal" | "indeterminate" | "paused" | "error" } | null = null;
  if (st.status === "loading") {
    progress = { state: "indeterminate" };
  } else if (st.status === "playing" && !live) {
    progress = { value: Math.max(0, Math.min(1, st.current / st.duration)), state: "normal" };
  } else if (st.status === "paused" && !live) {
    progress = { value: Math.max(0, Math.min(1, st.current / st.duration)), state: "paused" };
  } else if (st.status === "error") {
    progress = { state: "error" };
  }
  if (title !== lastTitle) {
    lastTitle = title;
    try {
      win.set({ title });
    } catch {
      /* window may close while a track changes */
    }
  }
  try {
    win.set({ progress });
  } catch {
    /* ignore */
  }
}

/**
 * Windows SMTC / media flyout metadata via nsh MediaSession (title + artist +
 * play/pause/stop; the store already binds playback state and handlers).
 * Timeline, artwork and next/previous have no nsh 0.12 API and are forwarded
 * to the optional native bridge in `desktopNative.ts` (no-op without one).
 */
function applyMediaMetadata(): void {
  if (!isAvailable) return;
  const t = track();
  const st = playback();
  const metadata = mediaMetadataForTrack(t);
  const key = metadata ? `${metadata.title}\u0000${metadata.artist ?? ""}` : "";
  if (key !== lastSmtcKey) {
    lastSmtcKey = key;
    try {
      MediaSession.metadata = metadata;
    } catch (err) {
      console.warn("media metadata unavailable", err);
    }
  }
  syncDesktopSmtc(desktopSmtcStateFor(t, st));
}

/** Installs the desktop menu, tray and global shortcuts once. */
export function installDesktopShell(): void {
  if (!isAvailable || installed) return;
  installed = true;
  desktopInstalled.set(true);
  try {
    Menu.setApplicationMenu(buildAppMenu());
  } catch (err) {
    console.warn("application menu unavailable", err);
  }
  applyTray();
  const bindings: Array<[DesktopShortcut["id"], string, () => void]> = [
    ["toggle-window", "mod+alt+w", toggleMainWindow],
    ["play-pause", "mod+alt+space", togglePlayback],
    ["previous", "mod+alt+left", prevTrack],
    ["next", "mod+alt+right", nextTrack],
    ["seek-back", "mod+alt+shift+left", () => seekRelative(-15)],
    ["seek-fwd", "mod+alt+shift+right", () => seekRelative(30)],
    ["mark-moment", "mod+alt+m", markMoment],
    ["excerpt-now", "mod+alt+e", excerptNow],
    ["toggle-captions", "mod+alt+h", toggleFloatingCaptions],
  ];
  for (const [id, accelerator, action] of bindings) {
    void GlobalShortcut.register(accelerator, action)
      .then((ok) => {
        shortcutStatus.update((cur) => ({ ...cur, [id]: ok }));
        if (!ok) console.warn(`global shortcut not registered: ${accelerator}`);
      })
      .catch((err) => {
        shortcutStatus.update((cur) => ({ ...cur, [id]: false }));
        console.warn(`global shortcut failed: ${accelerator}`, err);
      });
  }
  try {
    Application.on("reopen", () => {
      showMainWindow();
    });
    Application.on("secondInstance", () => {
      showMainWindow();
    });
  } catch {
    /* application events are desktop-only */
  }
}

/**
 * A zero-size host component. It lives beside App's root so playback ticks only
 * re-run this effect and never re-render the whole interface tree.
 */
export function DesktopHost() {
  installDesktopShell();
  effect(() => {
    // Reading window list, track and playback subscribes this effect to changes.
    void windows();
    applyTray();
    applyWindowTitleAndProgress();
    applyMediaMetadata();
  });
  return () => null;
}

export function shortcutLabel(id: DesktopShortcut["id"]): string {
  return formatShortcut(DESKTOP_SHORTCUTS.find((s) => s.id === id)?.accelerator ?? "");
}

/** Human-readable shortcut text for the current desktop platform. */
export function formatShortcut(accelerator: string): string {
  const mac = platform.os === "macos";
  return accelerator
    .split("+")
    .map((part) => {
      if (part === "mod") return mac ? "⌘" : "Ctrl";
      if (part === "alt") return mac ? "⌥" : "Alt";
      if (part === "ctrl") return "Ctrl";
      if (part === "shift") return mac ? "⇧" : "Shift";
      if (part === "space") return "Space";
      if (part === "left") return "←";
      if (part === "right") return "→";
      if (part.length === 1) return part.toUpperCase();
      return part.charAt(0).toUpperCase() + part.slice(1);
    })
    .join(mac ? " " : " + ");
}

export function shortcutReady(id: DesktopShortcut["id"]): boolean {
  return shortcutStatus()[id] === true;
}

export function notifyDesktopUnavailable(): void {
  if (!isAvailable) showToast("当前平台不支持桌面集成");
}
