// Reactive dock configuration store for the Android shell: persists the pure DockConfig
// through nsh Storage and keeps the active tab valid when its dock entry gets hidden.

import { Storage, signal } from "nsh";
import { navigateTab, screen, tab } from "../../store";
import {
  DOCK_CONFIG_STORAGE_KEY,
  FIXED_ITEM,
  LEGACY_DOCK_CONFIG_STORAGE_KEY,
  defaultDockConfig,
  encodeDockConfig,
  encodeHidden,
  encodeOrder,
  isDefaultDockConfig,
  isDockItem,
  move,
  parseDockConfig,
  sameDockConfig,
  toggleHidden,
  visibleOrder,
  type DockConfig,
  type DockItem,
} from "./dockConfig";
import { dockAvailableItems } from "./dockAvailability";

export const dockConfig = signal<DockConfig>(defaultDockConfig());
export const dockConfigOpen = signal(false);

let booted = false;
let bootPromise: Promise<void> | null = null;
let dirty = false;

async function readStoredConfig(): Promise<{ config: DockConfig; migrated: boolean }> {
  const raw = await Storage.getItem(DOCK_CONFIG_STORAGE_KEY).catch(() => null);
  if (typeof raw === "string" && raw.trim()) return { config: parseDockConfig(raw), migrated: false };
  const legacy = await Storage.getItem(LEGACY_DOCK_CONFIG_STORAGE_KEY).catch(() => null);
  if (typeof legacy === "string" && legacy.trim()) return { config: parseDockConfig(legacy), migrated: true };
  return { config: defaultDockConfig(), migrated: false };
}

/**
 * Loads the saved dock config once per process. The four-tab key wins; when it is absent the
 * legacy v1 key (which still stored library/me) is migrated in place and written to v2, leaving
 * the old key untouched. Defaults stay in effect when nothing is stored or storage is corrupt;
 * user edits made before the read resolves always win.
 */
export function ensureDockConfigBoot(): Promise<void> {
  if (booted) return Promise.resolve();
  if (bootPromise) return bootPromise;
  bootPromise = readStoredConfig()
    .then(({ config, migrated }) => {
      if (dirty) return;
      if (!sameDockConfig(dockConfig(), config)) dockConfig.set(config);
      if (migrated) void Storage.setItem(DOCK_CONFIG_STORAGE_KEY, encodeDockConfig(config)).catch(() => {});
      syncActiveTabWithDock();
    })
    .catch(() => {})
    .finally(() => {
      booted = true;
      bootPromise = null;
    });
  return bootPromise;
}

/**
 * Keeps content and dock selection aligned: a hidden/unavailable active dock tab falls back to the
 * fixed landing tab. Non-dock pages (library/me) are top-bar entries, not dock tabs, and are left alone.
 */
export function syncActiveTabWithDock(): void {
  const cfg = dockConfig();
  const visible = visibleOrder(cfg.order, cfg.hidden, dockAvailableItems());
  const active = tab();
  if (!isDockItem(active)) return;
  if (visible.includes(active)) return;
  if (screen() === "main") navigateTab(FIXED_ITEM);
  else tab.set(FIXED_ITEM);
}

function commit(next: DockConfig): void {
  dirty = true;
  dockConfig.set(next);
  void Storage.setItem(DOCK_CONFIG_STORAGE_KEY, encodeDockConfig(next)).catch(() => {});
}

export function moveDockItem(item: DockItem, delta: number): void {
  const current = dockConfig();
  const nextOrder = move(current.order, item, delta);
  if (encodeOrder(nextOrder) === encodeOrder(current.order)) return;
  commit({ ...current, order: nextOrder });
}

export function toggleDockItem(item: DockItem): void {
  const current = dockConfig();
  const nextHidden = toggleHidden(current.hidden, item, dockAvailableItems());
  if (encodeHidden(nextHidden).join(",") === encodeHidden(current.hidden).join(",")) return;
  commit({ ...current, hidden: nextHidden });
  syncActiveTabWithDock();
}

export function setDockSearchVisible(on: boolean): void {
  const current = dockConfig();
  const next = Boolean(on);
  if (current.searchVisible === next) return;
  commit({ ...current, searchVisible: next });
}

export function resetDockConfig(): void {
  const current = dockConfig();
  if (isDefaultDockConfig(current)) return;
  commit(defaultDockConfig());
  syncActiveTabWithDock();
}

export function openDockConfig(): void {
  void ensureDockConfigBoot();
  dockConfigOpen.set(true);
}

export function closeDockConfig(): void {
  dockConfigOpen.set(false);
}
