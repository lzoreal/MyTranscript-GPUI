// Runtime availability for the four Android dock destinations, derived from real app state.
// Kept separate from the pure dockConfig rules so the rules stay free of nsh imports.

import { mediaHomeAvailable } from "../../plugins";
import { homeLayoutState, parseHidden } from "../home/modules";
import { available, type DockItem } from "./dockConfig";

/**
 * Discover availability: the new architecture has no standalone "Discover module" boolean yet,
 * so it follows the real persisted home-module config — the `Discover` ("发现新节目") module
 * toggle in the home module sheet (Storage key `mt.nsh.android.home.modules.v1`).
 * Hiding that module makes the Discover destination unavailable instead of a dead tab.
 */
export function discoverModuleEnabled(): boolean {
  return !parseHidden(homeLayoutState().hidden).has("Discover");
}

/**
 * Music availability: the old dock rule `extras.mediaHomeAvailable` — at least one enabled,
 * permission-granted, runtime-ready `media.home` music plugin from the real plugin registry.
 * Without a usable music plugin the dock omits the Music tab entirely (no configurable dead
 * entry); disabling/removing the plugin makes the reactive plugins signal hide the tab at once.
 */
export function musicSourceAvailable(): boolean {
  return mediaHomeAvailable();
}

export function dockAvailableItems(): DockItem[] {
  return available(discoverModuleEnabled(), musicSourceAvailable());
}
