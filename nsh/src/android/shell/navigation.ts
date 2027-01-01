// Pure Android shell rules: route keys, dock model, back handling and chrome geometry.
// Kept free of nsh imports so the rules stay testable on their own.

import type { ScreenId, TabId } from "../../store";
import type { DockItem } from "./dockConfig";

/** Every screen other than `main` (which is qualified by the active tab). */
export type StandaloneScreen = Exclude<ScreenId, "main">;

/** One key per renderable Android destination (includes main:discover / main:music tab routes). */
export type RouteKey = `main:${TabId}` | StandaloneScreen;

export function routeKeyOf(screen: ScreenId, tab: TabId): RouteKey {
  return screen === "main" ? (`main:${tab}` as RouteKey) : (screen as StandaloneScreen);
}

// ---------- Bottom dock ----------

export type DockIcon = "headphones" | "radio" | "grid" | "music";

export interface DockTab {
  id: DockItem;
  label: string;
  icon: DockIcon;
  testID: string;
}

/** The four old-model dock destinations: 播客 / 电台 / 发现 / 音乐. */
export const DOCK_TABS: readonly DockTab[] = [
  { id: "home", label: "播客", icon: "headphones", testID: "android-dock-home" },
  { id: "radio", label: "电台", icon: "radio", testID: "android-dock-radio" },
  { id: "discover", label: "发现", icon: "grid", testID: "android-dock-discover" },
  { id: "music", label: "音乐", icon: "music", testID: "android-dock-music" },
];

export function activeDockIndex(tab: TabId, tabs: readonly DockTab[] = DOCK_TABS): number {
  return tabs.findIndex((item) => item.id === tab);
}

/** Dock tab definitions for the configured visible order (unknown ids dropped). */
export function orderedDockTabs(order: readonly DockItem[]): DockTab[] {
  const out: DockTab[] = [];
  for (const id of order) {
    const def = DOCK_TABS.find((item) => item.id === id);
    if (def) out.push(def);
  }
  return out;
}

export const DOCK_TRACK_INSET = 6;
export const DOCK_LENS_TOP = 4;
export const DOCK_TAB_HEIGHT = 56;

export interface LensRect {
  x: number;
  y: number;
  width: number;
  height: number;
}

/** Selected-tab lens inside the dock track; zero width until the track is measured or without a dock selection. */
export function dockLensRect(trackWidth: number, activeIndex: number, count: number): LensRect {
  if (!(trackWidth > 0) || count <= 0 || activeIndex < 0) {
    return { x: DOCK_TRACK_INSET, y: DOCK_LENS_TOP, width: 0, height: DOCK_TAB_HEIGHT };
  }
  const slot = Math.max(0, (trackWidth - DOCK_TRACK_INSET * 2) / count);
  const index = Math.max(0, Math.min(count - 1, activeIndex));
  return { x: DOCK_TRACK_INSET + slot * index, y: DOCK_LENS_TOP, width: slot, height: DOCK_TAB_HEIGHT };
}

// ---------- Chrome visibility ----------

export function shouldShowDock(screen: ScreenId): boolean {
  return screen === "main";
}

/** The mini capsule follows the active track everywhere except the full player. */
export function shouldShowMiniPlayer(screen: ScreenId, hasTrack: boolean): boolean {
  return hasTrack && screen !== "player";
}

export interface ChromeState {
  dock: boolean;
  mini: boolean;
}

export function chromeState(screen: ScreenId, hasTrack: boolean): ChromeState {
  return { dock: shouldShowDock(screen), mini: shouldShowMiniPlayer(screen, hasTrack) };
}

// ---------- Back ----------

export type BackOutcome = "back" | "exit";

/** Store `goBack()` returns to `main` (keeping the tab) and then to the home tab. */
export function backOutcome(screen: ScreenId, tab: TabId): BackOutcome {
  return screen !== "main" || tab !== "home" ? "back" : "exit";
}

// ---------- Chrome metrics ----------

export const CHROME_BOTTOM = 8;
export const CHROME_GAP = 10;
export const CHROME_HEIGHT = 64;
export const CHROME_GUTTER = 16;
export const TOAST_GAP = 14;

/** Distance from the bottom of the content box to the top of the floating chrome stack. */
export function chromeTopOffset(state: ChromeState): number {
  let y = CHROME_BOTTOM;
  if (state.dock) y += CHROME_HEIGHT;
  if (state.mini) y += (state.dock ? CHROME_GAP : 0) + CHROME_HEIGHT;
  return y;
}

/** Bottom offset for a toast: clears whichever floating pieces are on screen. */
export function toastBottomOffset(state: ChromeState): number {
  return chromeTopOffset(state) + TOAST_GAP;
}
