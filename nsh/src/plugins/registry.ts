// 插件注册表：已安装插件信号、信任策略与持久化（独立存储键，支持旧状态迁移）。

import { Storage, signal } from "nsh";
import { builtinManifest, createBuiltinPlugins, defaultBuiltinState } from "./builtin";
import { validatePluginManifest } from "./manifest";
import { sanitizeGranted } from "./permissions";
import { normalizePublicKey } from "./signature";
import type { InstalledPlugin, PluginManifest, PluginSignature, PluginSource, TrustPolicy } from "./types";

export const PLUGIN_REGISTRY_KEY = "myt.nsh.plugins.v1";
export const PLUGIN_REGISTRY_SCHEMA_VERSION = 1;

export const DEFAULT_TRUST_POLICY: TrustPolicy = { requireSignature: false, trustedPublicKeys: [] };

export const plugins = signal<InstalledPlugin[]>(createBuiltinPlugins());
export const pluginTrustPolicy = signal<TrustPolicy>({ ...DEFAULT_TRUST_POLICY, trustedPublicKeys: [] });

export function findPlugin(id: string): InstalledPlugin | undefined {
  return plugins().find((p) => p.manifest.id === id);
}

export function isBuiltinId(id: string): boolean {
  return builtinManifest(id) !== null;
}

export function pluginDisplayName(record: InstalledPlugin): string {
  return record.manifest.name || record.manifest.id;
}

function parseSignature(raw: unknown): PluginSignature {
  if (raw && typeof raw === "object" && (raw as any).state === "trusted") {
    const publicKey = typeof (raw as any).publicKey === "string" ? (raw as any).publicKey : undefined;
    const keyId = typeof (raw as any).keyId === "string" ? (raw as any).keyId : undefined;
    if (publicKey) {
      return { state: "trusted", publicKey, ...(keyId ? { keyId } : {}) };
    }
  }
  return { state: "unsigned" };
}

function parseFiles(raw: unknown): Record<string, string> | undefined {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return undefined;
  const out: Record<string, string> = {};
  let count = 0;
  for (const [key, value] of Object.entries(raw as Record<string, unknown>)) {
    if (typeof value !== "string") continue;
    if (count >= 200) break;
    out[key] = value;
    count++;
  }
  return count > 0 ? out : undefined;
}

function normalizeNonBuiltinRecord(item: any): InstalledPlugin | null {
  if (!item || typeof item !== "object") return null;
  const res = validatePluginManifest(item.manifest);
  if (!res.ok || !res.manifest) return null;
  const manifest: PluginManifest = res.manifest;
  if (isBuiltinId(manifest.id)) return null;
  const declared = manifest.permissions;
  const granted = sanitizeGranted(declared, Array.isArray(item.grantedPermissions) ? item.grantedPermissions : []);
  let enabled = item.enabled === true;
  if (manifest.runtime === "quickjs") enabled = false;
  if (enabled && declared.some((p) => !granted.includes(p))) enabled = false;
  const signature = parseSignature(item.signature);
  const source: PluginSource = item.source === "legacy" ? "legacy" : "local";
  const record: InstalledPlugin = {
    manifest,
    enabled,
    builtin: false,
    grantedPermissions: granted,
    signature,
    source,
  };
  const files = parseFiles(item.files);
  if (files) record.files = files;
  if (typeof item.installedAt === "number" && Number.isFinite(item.installedAt)) record.installedAt = item.installedAt;
  if (typeof item.updatedAt === "number" && Number.isFinite(item.updatedAt)) record.updatedAt = item.updatedAt;
  return record;
}

/** 同步内置清单并把缺失的内置插件补回列表，保留用户的启停与授权状态。 */
export function mergeBuiltinRecords(records: readonly InstalledPlugin[]): InstalledPlugin[] {
  const byId = new Map<string, InstalledPlugin>();
  const custom: InstalledPlugin[] = [];
  for (const record of records) {
    if (record.builtin || isBuiltinId(record.manifest.id)) {
      byId.set(record.manifest.id, record);
    } else if (!byId.has(record.manifest.id)) {
      byId.set(record.manifest.id, record);
      custom.push(record);
    }
  }
  const out: InstalledPlugin[] = [];
  for (const builtin of createBuiltinPlugins()) {
    const id = builtin.manifest.id;
    const existing = byId.get(id);
    if (!existing) {
      out.push(builtin);
      continue;
    }
    const manifest = builtinManifest(id)!;
    const defaults = defaultBuiltinState(id)!;
    const granted = sanitizeGranted(manifest.permissions, existing.grantedPermissions ?? defaults.grantedPermissions);
    let enabled = existing.enabled;
    if (manifest.runtime === "quickjs") enabled = defaults.enabled;
    if (enabled && manifest.permissions.some((p) => !granted.includes(p))) enabled = false;
    out.push({
      manifest,
      enabled,
      builtin: true,
      grantedPermissions: granted,
      signature: { state: "unsigned" },
      source: "builtin",
    });
  }
  for (const record of custom) out.push(record);
  return out;
}

/** 旧版 `myt.nsh.state.v1` 中的 plugins 数组迁移为新注册表记录。 */
export function migrateLegacyPlugins(rawList: readonly unknown[]): InstalledPlugin[] {
  const restored: InstalledPlugin[] = [];
  const seen = new Set<string>();
  for (const item of rawList) {
    if (!item || typeof item !== "object") continue;
    const anyItem = item as any;
    const res = validatePluginManifest(anyItem.manifest);
    if (!res.ok || !res.manifest) continue;
    const manifest = res.manifest;
    if (seen.has(manifest.id)) continue;
    seen.add(manifest.id);
    const builtin = isBuiltinId(manifest.id);
    const builtinDef = builtin ? builtinManifest(manifest.id)! : null;
    const defaultState = builtin ? defaultBuiltinState(manifest.id)! : null;
    const useManifest = builtinDef ?? manifest;
    let enabled = anyItem.enabled === true;
    if (useManifest.runtime === "quickjs") enabled = false;
    const granted = Array.isArray(anyItem.grantedPermissions)
      ? sanitizeGranted(useManifest.permissions, anyItem.grantedPermissions)
      : enabled || builtin
        ? [...useManifest.permissions]
        : [];
    if (enabled && useManifest.permissions.some((p) => !granted.includes(p))) enabled = false;
    restored.push({
      manifest: useManifest,
      enabled,
      builtin,
      grantedPermissions: builtin && defaultState && typeof anyItem.enabled !== "boolean" ? defaultState.grantedPermissions : granted,
      signature: { state: "unsigned" },
      source: builtin ? "builtin" : "legacy",
    });
  }
  return mergeBuiltinRecords(restored);
}

export interface ParsedRegistry {
  plugins: InstalledPlugin[];
  trustPolicy: TrustPolicy;
}

/** 解析持久化注册表 JSON；结构无效返回 null。 */
export function parseRegistryJson(text: string): ParsedRegistry | null {
  let raw: any;
  try {
    raw = JSON.parse(text);
  } catch {
    return null;
  }
  if (!raw || typeof raw !== "object" || raw.schemaVersion !== PLUGIN_REGISTRY_SCHEMA_VERSION) return null;
  const trust: TrustPolicy = { requireSignature: false, trustedPublicKeys: [] };
  if (raw.trustPolicy && typeof raw.trustPolicy === "object") {
    trust.requireSignature = raw.trustPolicy.requireSignature === true;
    if (Array.isArray(raw.trustPolicy.trustedPublicKeys)) {
      for (const key of raw.trustPolicy.trustedPublicKeys) {
        if (typeof key !== "string") continue;
        try {
          const normalized = normalizePublicKey(key);
          if (!trust.trustedPublicKeys.includes(normalized)) trust.trustedPublicKeys.push(normalized);
        } catch {
          /* 忽略无效受信公钥 */
        }
      }
    }
  }
  const list: InstalledPlugin[] = [];
  if (Array.isArray(raw.plugins)) {
    for (const item of raw.plugins) {
      if (!item || typeof item !== "object") continue;
      const res = validatePluginManifest((item as any).manifest);
      if (!res.ok || !res.manifest) continue;
      const manifest = res.manifest;
      const builtin = isBuiltinId(manifest.id);
      if (builtin) {
        const defaults = defaultBuiltinState(manifest.id)!;
        const builtinManifestValue = builtinManifest(manifest.id)!;
        const granted = sanitizeGranted(builtinManifestValue.permissions, (item as any).grantedPermissions ?? defaults.grantedPermissions);
        let enabled = (item as any).enabled === true;
        if (builtinManifestValue.runtime === "quickjs") enabled = defaults.enabled;
        if (enabled && builtinManifestValue.permissions.some((p) => !granted.includes(p))) enabled = false;
        list.push({
          manifest: builtinManifestValue,
          enabled,
          builtin: true,
          grantedPermissions: granted,
          signature: { state: "unsigned" },
          source: "builtin",
        });
      } else {
        const record = normalizeNonBuiltinRecord(item);
        if (record) list.push(record);
      }
    }
  }
  return { plugins: mergeBuiltinRecords(list), trustPolicy: trust };
}

export function serializeRegistry(): string {
  return JSON.stringify({
    schemaVersion: PLUGIN_REGISTRY_SCHEMA_VERSION,
    trustPolicy: pluginTrustPolicy(),
    plugins: plugins(),
  });
}

let persistTimer: ReturnType<typeof setTimeout> | undefined;

export function schedulePluginPersist(): void {
  if (persistTimer !== undefined) clearTimeout(persistTimer);
  persistTimer = setTimeout(() => {
    persistTimer = undefined;
    void flushPluginPersistence();
  }, 40);
}

export async function flushPluginPersistence(): Promise<void> {
  if (persistTimer !== undefined) {
    clearTimeout(persistTimer);
    persistTimer = undefined;
  }
  try {
    await Storage.setItem(PLUGIN_REGISTRY_KEY, serializeRegistry());
  } catch {
    /* 存储不可用时保留内存态 */
  }
}

/** 应用启动时调用：优先读取新注册表，其次迁移旧状态里的 plugins，最后回落到内置默认。 */
export async function hydratePluginRegistry(legacyPlugins?: unknown): Promise<void> {
  let text: string | null = null;
  try {
    text = await Storage.getItem(PLUGIN_REGISTRY_KEY);
  } catch {
    text = null;
  }
  if (text) {
    const parsed = parseRegistryJson(text);
    if (parsed) {
      pluginTrustPolicy.set(parsed.trustPolicy);
      plugins.set(parsed.plugins);
      return;
    }
  }
  if (Array.isArray(legacyPlugins)) {
    pluginTrustPolicy.set({ ...DEFAULT_TRUST_POLICY, trustedPublicKeys: [] });
    plugins.set(migrateLegacyPlugins(legacyPlugins));
    schedulePluginPersist();
    return;
  }
  pluginTrustPolicy.set({ ...DEFAULT_TRUST_POLICY, trustedPublicKeys: [] });
  plugins.set(createBuiltinPlugins());
}

/** 单测复位（不触碰持久化存储）。 */
export function resetRegistryStateForTest(): void {
  plugins.set(createBuiltinPlugins());
  pluginTrustPolicy.set({ ...DEFAULT_TRUST_POLICY, trustedPublicKeys: [] });
}
