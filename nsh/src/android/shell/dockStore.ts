// Reactive dock configuration store for the Android shell: persists the pure DockConfig
// through nsh Storage and keeps the active tab valid when its dock entry gets hidden.

import { Storage, signal } from "nsh";
import { navigateTab, screen, tab } from "../../store";
import {
  DOCK_CONFIG_STORAGE_KEY,
  FIXED_ITEM,
  available,
  defaultDockConfig,
  encodeDockConfig,
  encodeHidden,
  encodeOrder,
  isDefaultDockConfig,
  move,
  parseDockConfig,
  sameDockConfig,
  toggleHidden,
  visibleOrder,
  type DockConfig,
  type DockItem,
} from "./dockConfig";

export const dockConfig = signal<DockConfig>(defaultDockConfig());
export const dockConfigOpen = signal(false);

let booted = false;
let bootPromise: Promise<void> | null = null;
let dirty = false;

/**
 * Loads the saved dock config once per process. Defaults stay in effect when nothing is
 * stored or storage is corrupt; user edits made before the read resolves always win.
 */
export function ensureDockConfigBoot(): Promise<void> {
  if (booted) return Promise.resolve();
  if (bootPromise) return bootPromise;
  bootPromise = Storage.getItem(DOCK_CONFIG_STORAGE_KEY)
    .then((raw) => {
      if (dirty) return;
      const loaded = parseDockConfig(raw);
      if (!sameDockConfig(dockConfig(), loaded)) dockConfig.set(loaded);
      syncActiveTabWithDock();
    })
    .catch(() => {})
    .finally(() => {
      booted = true;
      bootPromise = null;
    });
  return bootPromise;
}

/** Keeps content and dock selection aligned: a hidden active tab falls back to the fixed landing tab. */
export function syncActiveTabWithDock(): void {
  const cfg = dockConfig();
  const visible = visibleOrder(cfg.order, cfg.hidden, available());
  const active = tab();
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
  const nextHidden = toggleHidden(current.hidden, item, available());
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
