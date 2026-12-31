// 插件生命周期与本地导入管理：安装 / 更新 / 启停与权限确认 / 赋权撤销 / 卸载 / 本地信任策略。

import { signal } from "nsh";
import { bytesToBase64 } from "./base64";
import { buildLxScriptPlugin } from "./lx";
import { parseManifestText } from "./manifest";
import { missingPermissions, sanitizeGranted } from "./permissions";
import {
  cleanPluginError,
  clearProviderImplementations,
  hasAnyProviderImplementation,
  unregisterProviderImplementations,
} from "./providers";
import {
  findPlugin,
  isBuiltinId,
  pluginTrustPolicy,
  plugins,
  pluginDisplayName,
  resetRegistryStateForTest,
  schedulePluginPersist,
} from "./registry";
import { isRuntimeAvailable, resetRuntimeForTest, runtimeFor } from "./runtime";
import {
  clearSourceImplementations,
  hasSourceImplementation,
  unregisterSourceImplementation,
} from "./sources";
import { normalizePublicKey, verifyPackageSignature } from "./signature";
import {
  PluginError,
  pluginError,
  type HomeSlotId,
  type InstalledPlugin,
  type PluginManifest,
  type PluginOperationResult,
  type PluginSignature,
  type PluginSource,
} from "./types";
import { compareVersions } from "./version";
import { extractPluginZip } from "./zip";

/** 最近一次激活/调用失败的运行时错误（按插件 id 记录）。 */
export const pluginRuntimeErrors = signal<Record<string, string>>({});

function setRuntimeError(id: string, message: string | null): void {
  pluginRuntimeErrors.update((cur) => {
    const next = { ...cur };
    if (message) next[id] = message;
    else delete next[id];
    return next;
  });
}

function replaceRecord(next: InstalledPlugin): void {
  plugins.update((list) => list.map((p) => (p.manifest.id === next.manifest.id ? next : p)));
}

function runtimeUsableFor(plugin: InstalledPlugin): boolean {
  if (isRuntimeAvailable(plugin.manifest.runtime)) return true;
  if (plugin.manifest.runtime !== "quickjs") return false;
  // 原生运行时或单元测试通过宿主桥预先注册了实现时，也视为可运行。
  return hasAnyProviderImplementation(plugin.manifest.id) || hasSourceImplementation(plugin.manifest.id);
}

function handleActivationFailure(id: string, err: unknown): void {
  const message = cleanPluginError(err);
  const plugin = findPlugin(id);
  if (plugin && plugin.enabled) {
    replaceRecord({ ...plugin, enabled: false });
    schedulePluginPersist();
  }
  setRuntimeError(id, message);
}

function activateRecord(record: InstalledPlugin): void {
  try {
    const runtime = runtimeFor(record.manifest.runtime);
    // 降级运行时没有脚本执行能力；仅当原生运行时可用时才激活脚本。
    // 已通过宿主桥注册实现（进程内桥 / 测试）的插件无需脚本激活即可服务调用。
    if (!runtime.available) return;
    const result = runtime.activate(record);
    if (result && typeof (result as Promise<void>).then === "function") {
      (result as Promise<void>).catch((err) => handleActivationFailure(record.manifest.id, err));
    }
  } catch (err) {
    handleActivationFailure(record.manifest.id, err);
  }
}

function deactivateRecord(id: string): void {
  try {
    const plugin = findPlugin(id);
    if (!plugin) return;
    const result = runtimeFor(plugin.manifest.runtime).deactivate(id);
    if (result && typeof (result as Promise<void>).then === "function") {
      (result as Promise<void>).catch(() => {});
    }
  } catch {
    /* 停用失败不阻塞状态更新 */
  }
}

function result(ok: boolean, message: string, extra: Partial<PluginOperationResult> = {}): PluginOperationResult {
  return { ok, message, ...extra };
}

/** 启用/停用插件；启用前必须已确认清单声明的全部权限（可通过 grantedOverride 传入逐项确认结果）。 */
export function setPluginEnabled(id: string, enabled: boolean, grantedOverride?: readonly string[]): PluginOperationResult {
  const plugin = findPlugin(id);
  if (!plugin) return result(false, "插件不存在", { code: "NOT_FOUND", pluginId: id });
  if (!enabled) {
    if (!plugin.enabled) return result(true, "", { pluginId: id });
    replaceRecord({ ...plugin, enabled: false });
    setRuntimeError(id, null);
    deactivateRecord(id);
    schedulePluginPersist();
    return result(true, `已停用「${pluginDisplayName(plugin)}」`, { pluginId: id });
  }
  if (!runtimeUsableFor(plugin)) {
    return result(false, "需 QuickJS 运行时", { code: "RUNTIME_UNAVAILABLE", pluginId: id });
  }
  const declared = plugin.manifest.permissions;
  const granted = grantedOverride !== undefined ? sanitizeGranted(declared, grantedOverride) : sanitizeGranted(declared, plugin.grantedPermissions);
  const missing = missingPermissions(declared, granted);
  if (missing.length > 0) {
    return result(false, `启用前必须确认全部权限：${missing.join("、")}`, {
      code: "PERMISSION_REQUIRED",
      pluginId: id,
      needsConfirmation: true,
      missing,
    });
  }
  if (plugin.enabled && missing.length === 0 && sanitizeGranted(declared, plugin.grantedPermissions).length === granted.length) {
    return result(true, "", { pluginId: id });
  }
  const next: InstalledPlugin = { ...plugin, enabled: true, grantedPermissions: granted };
  replaceRecord(next);
  setRuntimeError(id, null);
  schedulePluginPersist();
  activateRecord(next);
  return result(true, `已启用「${pluginDisplayName(plugin)}」`, { pluginId: id });
}

export function enablePlugin(id: string, grantedOverride?: readonly string[]): PluginOperationResult {
  return setPluginEnabled(id, true, grantedOverride);
}

export function disablePlugin(id: string): PluginOperationResult {
  return setPluginEnabled(id, false);
}

/** 逐项授予/撤销某条已声明权限；撤销后下一次受权调用会被拒绝。 */
export function setPermissionGranted(id: string, permission: string, granted: boolean): PluginOperationResult {
  const plugin = findPlugin(id);
  if (!plugin) return result(false, "插件不存在", { code: "NOT_FOUND", pluginId: id });
  if (!plugin.manifest.permissions.includes(permission)) {
    return result(false, `插件未声明权限：${permission}`, { code: "UNSUPPORTED", pluginId: id });
  }
  const current = sanitizeGranted(plugin.manifest.permissions, plugin.grantedPermissions);
  const nextSet = new Set(current);
  if (granted) nextSet.add(permission);
  else nextSet.delete(permission);
  const nextGranted = plugin.manifest.permissions.filter((p) => nextSet.has(p));
  replaceRecord({ ...plugin, grantedPermissions: nextGranted });
  if (plugin.enabled && runtimeFor("quickjs").available) {
    try {
      runtimeFor("quickjs").updateGrants?.(id, nextGranted);
    } catch {
      /* 同步授权失败不阻塞权限状态落盘，宿主调用仍由权限表拦截 */
    }
  }
  schedulePluginPersist();
  if (granted) setRuntimeError(id, null);
  return result(true, granted ? `已授予 ${permission}` : `已撤销 ${permission}`, { pluginId: id });
}

export function togglePermission(id: string, permission: string): PluginOperationResult {
  const plugin = findPlugin(id);
  if (!plugin) return result(false, "插件不存在", { code: "NOT_FOUND", pluginId: id });
  const has = (plugin.grantedPermissions ?? []).includes(permission);
  return setPermissionGranted(id, permission, !has);
}

/** 移除本地插件（内置插件不可移除）。 */
export function removePlugin(id: string): PluginOperationResult {
  const plugin = findPlugin(id);
  if (!plugin) return result(false, "插件不存在", { code: "NOT_FOUND", pluginId: id });
  if (plugin.builtin || isBuiltinId(id)) return result(false, "内置插件不可移除", { code: "BUILTIN", pluginId: id });
  deactivateRecord(id);
  unregisterProviderImplementations(id);
  unregisterSourceImplementation(id);
  setRuntimeError(id, null);
  plugins.update((list) => list.filter((p) => p.manifest.id !== id));
  schedulePluginPersist();
  return result(true, `已移除「${pluginDisplayName(plugin)}」`, { pluginId: id });
}

/** 写入已校验的插件清单与包文件：新装入默认禁用，同 id 高版本走更新并保留已有授权。 */
export function installPluginRecord(
  manifest: PluginManifest,
  options: {
    files?: Record<string, string>;
    signature?: PluginSignature;
    source?: PluginSource;
  } = {},
): PluginOperationResult {
  const id = manifest.id;
  if (isBuiltinId(id)) {
    return result(false, "不能覆盖内置插件", { code: "BUILTIN", pluginId: id });
  }
  const signature = options.signature ?? { state: "unsigned" };
  const source = options.source ?? "local";
  const now = Date.now();
  const existing = findPlugin(id);
  if (existing) {
    const cmp = compareVersions(manifest.version, existing.manifest.version);
    if (cmp < 0) {
      return result(false, `已安装更高版本「${existing.manifest.version}」`, { code: "VERSION_TOO_OLD", pluginId: id });
    }
    const granted = sanitizeGranted(manifest.permissions, existing.grantedPermissions);
    const missing = missingPermissions(manifest.permissions, granted);
    let enabled = existing.enabled && missing.length === 0;
    const next: InstalledPlugin = {
      manifest,
      enabled,
      builtin: false,
      grantedPermissions: granted,
      signature,
      source,
      installedAt: existing.installedAt ?? now,
      updatedAt: now,
    };
    if (options.files) next.files = options.files;
    deactivateRecord(id);
    replaceRecord(next);
    schedulePluginPersist();
    if (enabled) activateRecord(next);
    const needsPermission = existing.enabled && missing.length > 0;
    return result(true, needsPermission ? `已更新「${manifest.name}」，新增权限需重新确认` : `已更新「${manifest.name}」`, {
      pluginId: id,
    });
  }
  const record: InstalledPlugin = {
    manifest,
    enabled: false,
    builtin: false,
    grantedPermissions: [],
    signature,
    source,
    installedAt: now,
    updatedAt: now,
  };
  if (options.files) record.files = options.files;
  plugins.update((list) => [...list, record]);
  schedulePluginPersist();
  return result(true, `已安装「${manifest.name}」`, { pluginId: id });
}

function baseName(fileName: string): string {
  const clean = fileName.replace(/\\/g, "/").split("/").pop() ?? fileName;
  const dot = clean.lastIndexOf(".");
  return dot > 0 ? clean.slice(0, dot) : clean;
}

function extensionOf(fileName: string): string {
  const clean = fileName.replace(/\\/g, "/").split("/").pop() ?? fileName;
  const dot = clean.lastIndexOf(".");
  return dot > 0 ? clean.slice(dot + 1).toLowerCase() : "";
}

function decodeUtf8Strict(bytes: Uint8Array, errorMessage: string): string {
  try {
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    throw pluginError("MANIFEST", errorMessage);
  }
}

function isZipMagic(bytes: Uint8Array): boolean {
  return bytes.length >= 4 && bytes[0] === 0x50 && bytes[1] === 0x4b && (bytes[2] === 0x03 || bytes[2] === 0x05 || bytes[2] === 0x07);
}

function looksLikeJson(bytes: Uint8Array): boolean {
  let i = 0;
  if (bytes.length >= 3 && bytes[0] === 0xef && bytes[1] === 0xbb && bytes[2] === 0xbf) i = 3;
  while (i < bytes.length && (bytes[i] === 0x20 || bytes[i] === 0x09 || bytes[i] === 0x0a || bytes[i] === 0x0d)) i++;
  return i < bytes.length && bytes[i] === 0x7b;
}

/** 本地导入入口：按内容识别 .zip 插件包 / manifest JSON / 洛雪 .js 脚本。 */
export async function importPluginBytes(fileName: string, bytes: Uint8Array): Promise<PluginOperationResult> {
  const ext = extensionOf(fileName);
  const trust = pluginTrustPolicy();
  try {
    const zip = ext === "zip" || isZipMagic(bytes);
    if (zip) {
      const { files } = extractPluginZip(bytes);
      const manifestBytes = files["manifest.json"];
      if (!manifestBytes) throw pluginError("MANIFEST", "zip 插件包根目录缺少 manifest.json");
      const manifestText = decodeUtf8Strict(manifestBytes, "插件清单必须是 UTF-8 文本");
      const parsed = parseManifestText(manifestText);
      if (!parsed.ok || !parsed.manifest) {
        throw pluginError("MANIFEST", `插件包清单无效：${parsed.errors.join("；")}`);
      }
      const signature = await verifyPackageSignature(files, trust.trustedPublicKeys, trust.requireSignature);
      const encoded: Record<string, string> = {};
      for (const [path, content] of Object.entries(files)) encoded[path] = bytesToBase64(content);
      return installPluginRecord(parsed.manifest, { files: encoded, signature, source: "local" });
    }
    if (ext === "js" || ext === "mjs") {
      if (trust.requireSignature) {
        return result(false, "当前策略要求导入带签名的 .zip 插件包", { code: "SIGNATURE_REQUIRED" });
      }
      const built = await buildLxScriptPlugin(bytes, baseName(fileName));
      return installPluginRecord(built.manifest, { files: built.files, signature: { state: "unsigned" }, source: "local" });
    }
    if (ext === "json" || looksLikeJson(bytes)) {
      if (trust.requireSignature) {
        return result(false, "当前策略要求导入带签名的 .zip 插件包", { code: "SIGNATURE_REQUIRED" });
      }
      const text = decodeUtf8Strict(bytes, "插件清单必须是 UTF-8 文本");
      const parsed = parseManifestText(text);
      if (!parsed.ok || !parsed.manifest) {
        return result(false, parsed.errors[0] ?? "插件清单无效", { code: "MANIFEST" });
      }
      return installPluginRecord(parsed.manifest, { signature: { state: "unsigned" }, source: "local" });
    }
    return result(false, "不支持的插件文件（支持 .zip、manifest JSON 与 .js）", { code: "UNSUPPORTED" });
  } catch (err) {
    if (err instanceof PluginError) return result(false, err.message, { code: err.code });
    return result(false, err instanceof Error ? err.message : "导入插件失败", { code: "MANIFEST" });
  }
}

/** 直接安装清单 JSON 文本（与 importPluginBytes 的 JSON 分支同规则）。 */
export function installManifestJson(text: string): PluginOperationResult {
  if (pluginTrustPolicy().requireSignature) {
    return result(false, "当前策略要求导入带签名的 .zip 插件包", { code: "SIGNATURE_REQUIRED" });
  }
  const parsed = parseManifestText(text);
  if (!parsed.ok || !parsed.manifest) {
    return result(false, parsed.errors[0] ?? "插件清单无效", { code: "MANIFEST" });
  }
  return installPluginRecord(parsed.manifest, { signature: { state: "unsigned" }, source: "local" });
}

// ---------- 本地签名信任策略 ----------

export function setRequireSignature(required: boolean): PluginOperationResult {
  pluginTrustPolicy.update((cur) => ({ ...cur, requireSignature: required }));
  schedulePluginPersist();
  return result(true, required ? "已开启签名要求" : "已关闭签名要求");
}

export function addTrustedPublicKey(input: string): PluginOperationResult {
  let key: string;
  try {
    key = normalizePublicKey(input);
  } catch (err) {
    return result(false, err instanceof Error ? err.message : "公钥无效", { code: "MANIFEST" });
  }
  pluginTrustPolicy.update((cur) =>
    cur.trustedPublicKeys.includes(key)
      ? cur
      : { ...cur, trustedPublicKeys: [...cur.trustedPublicKeys, key] },
  );
  schedulePluginPersist();
  return result(true, "已添加受信公钥");
}

export function removeTrustedPublicKey(input: string): PluginOperationResult {
  let key: string;
  try {
    key = normalizePublicKey(input);
  } catch (err) {
    return result(false, err instanceof Error ? err.message : "公钥无效", { code: "MANIFEST" });
  }
  pluginTrustPolicy.update((cur) => ({
    ...cur,
    trustedPublicKeys: cur.trustedPublicKeys.filter((k) => k !== key),
  }));
  schedulePluginPersist();
  return result(true, "已移除受信公钥");
}

/** 当前已启用且权限齐全的首页插槽声明式插件（供首页渲染插件插槽）。 */
export function activeSlotPlugins(slot: HomeSlotId): InstalledPlugin[] {
  return plugins().filter((plugin) => {
    if (!plugin.enabled) return false;
    if (plugin.manifest.runtime !== "declarative") return false;
    if (plugin.manifest.declarative?.slot !== slot) return false;
    return missingPermissions(plugin.manifest.permissions, plugin.grantedPermissions).length === 0;
  });
}

export type PluginDisplayStatus = "running" | "disabled" | "needs-runtime";

export function pluginDisplayStatus(plugin: InstalledPlugin): PluginDisplayStatus {
  if (plugin.manifest.runtime === "quickjs" && !runtimeUsableFor(plugin)) return "needs-runtime";
  return plugin.enabled ? "running" : "disabled";
}

/**
 * 启动时激活所有已启用且持久化的 QuickJS 插件（需原生运行时已接入）。
 * 激活失败的插件走 handleActivationFailure 自动停用并记录错误，不影响其余插件。
 */
export function activateEnabledPlugins(): void {
  if (!runtimeFor("quickjs").available) return;
  for (const plugin of plugins()) {
    if (!plugin.enabled || plugin.manifest.runtime !== "quickjs") continue;
    activateRecord(plugin);
  }
}

/** 单测复位：插件注册表、运行时与进程内实现注册表。 */
export function resetPluginPlatformForTest(): void {
  clearProviderImplementations();
  clearSourceImplementations();
  resetRuntimeForTest();
  resetRegistryStateForTest();
  pluginRuntimeErrors.set({});
}

export function pluginIoErrorMessage(err: unknown): string {
  return err instanceof Error ? err.message : typeof err === "string" ? err : "插件操作失败";
}
