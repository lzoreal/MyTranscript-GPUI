// Pure Android shell rules: route keys, dock model, back handling and chrome geometry.
// Kept free of nsh imports so the rules stay testable on their own.

import type { ScreenId, TabId } from "../../store";
import { DEFAULT_SEARCH_VISIBLE, dockExtrasFor, type DockExtras, type DockItem } from "./dockConfig";

/** Every screen other than `main` (which is qualified by the active tab). */
export type StandaloneScreen = Exclude<ScreenId, "main">;

/** One key per renderable Android destination. */
export type RouteKey = `main:${TabId}` | StandaloneScreen;

export function routeKeyOf(screen: ScreenId, tab: TabId): RouteKey {
  return screen === "main" ? (`main:${tab}` as RouteKey) : (screen as StandaloneScreen);
}

// ---------- Bottom dock ----------

export type DockIcon = "home" | "radio" | "library" | "me";

export interface DockTab {
  id: TabId;
  label: string;
  icon: DockIcon;
  testID: string;
}

/** The four first-level destinations; order matches the store's TabId set. */
export const DOCK_TABS: readonly DockTab[] = [
  { id: "home", label: "首页", icon: "home", testID: "android-dock-home" },
  { id: "radio", label: "电台", icon: "radio", testID: "android-dock-radio" },
  { id: "library", label: "资料库", icon: "library", testID: "android-dock-library" },
  { id: "me", label: "我的", icon: "me", testID: "android-dock-me" },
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

export type { DockExtras } from "./dockConfig";

/**
 * Auxiliary dock buttons. Music follows the music provider: with no callable
 * media.home plugin the entry is omitted entirely rather than shown dead.
 * Search follows the persisted dock config toggle.
 */
export function dockExtras(mediaHomeAvailable: boolean, searchVisible: boolean = DEFAULT_SEARCH_VISIBLE): DockExtras {
  return dockExtrasFor(mediaHomeAvailable, searchVisible);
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

/** Selected-tab lens inside the dock track; zero width until the track is measured. */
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
