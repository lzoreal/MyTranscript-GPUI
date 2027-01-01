// 原生 QuickJS 插件运行时适配层（myt-core nshm）。
//
// 脚本由 Rust 侧的真实 QuickJS 引擎加载执行：桌面端（Windows/macOS/Linux）与 Android 端
// 每个插件独立 Runtime/Context，入口为 files[entry]（ES Module），注入
// mytranscript.providers.register / sources.register / authorize。激活成功后，适配层通过
// createPluginHostApi(pluginId) 把脚本注册的提供者/音源映射为宿主注册表里的转发实现，
// 调用时再回到同一 QuickJS 实例执行。
// Web / iOS 等未编入引擎的平台由 myt-core 明确返回不可用，这里不注入运行时。

import { QuickJs } from "myt-core";
import { base64ToBytes, utf8Decode } from "./base64";
import { createPluginHostApi } from "./host";
import { cleanPluginError, unregisterProviderImplementations } from "./providers";
import { registerQuickJsRuntime, type PluginRuntime } from "./runtime";
import { unregisterSourceImplementation } from "./sources";
import { pluginError, type InstalledPlugin } from "./types";

export interface NativeQuickJsOptions {
  /** 单次激活/调用的执行超时（毫秒），默认 10000，范围 50–60000。 */
  timeoutMs?: number;
  /** QuickJS 堆上限（字节），默认 64 MiB。 */
  memoryLimitBytes?: number;
  /** QuickJS 栈上限（字节），默认 1 MiB。 */
  stackSizeBytes?: number;
}

interface NativeProviderReport {
  role: string;
  methods: string[];
}

interface NativeRegistrationReport {
  providers?: NativeProviderReport[];
  sources?: string[];
}

interface NativeActivateResult {
  ok?: boolean;
  registrations?: NativeRegistrationReport;
}

const MAX_SCRIPT_FILES = 256;
const MAX_SCRIPT_FILE_BYTES = 4 * 1024 * 1024;

function rawErrorMessage(err: unknown): string {
  const text = err instanceof Error ? err.message : typeof err === "string" ? err : String(err ?? "");
  return text.trim().split(/\r?\n/)[0]?.trim() || "插件执行失败";
}

function runtimeError(err: unknown): Error {
  return pluginError("RUNTIME_ERROR", cleanPluginError(new Error(rawErrorMessage(err))));
}

function isScriptModuleFile(path: string): boolean {
  const lower = path.toLowerCase();
  return lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs");
}

function normalizeEntry(entry: string | undefined): string {
  const cleaned = (entry ?? "").trim().replace(/\\/g, "/").replace(/^\.?\//, "");
  return cleaned || "main.mjs";
}

/** 从插件的包文件表解码入口与同包脚本模块（相对导入用）。 */
function decodeScriptFiles(plugin: InstalledPlugin, entry: string): { entry: string; source: string; files: Record<string, string> } {
  const stored = plugin.files ?? {};
  const files: Record<string, string> = {};
  const names = Object.keys(stored);
  if (names.length === 0) {
    throw pluginError("RUNTIME_ERROR", `插件缺少入口脚本：${entry}`);
  }
  if (names.length > MAX_SCRIPT_FILES) {
    throw pluginError("RUNTIME_ERROR", `插件包文件数量超过上限（${MAX_SCRIPT_FILES}）`);
  }
  const wanted = new Set<string>([entry]);
  for (const name of names) {
    const normalized = name.replace(/^\.?\//, "");
    if (isScriptModuleFile(normalized)) wanted.add(normalized);
  }
  for (const name of names) {
    const normalized = name.replace(/^\.?\//, "");
    if (!wanted.has(normalized)) continue;
    const encoded = stored[name];
    if (typeof encoded !== "string") continue;
    let text: string;
    try {
      const bytes = base64ToBytes(encoded);
      if (bytes.length > MAX_SCRIPT_FILE_BYTES) {
        throw pluginError("RUNTIME_ERROR", `插件脚本超过 ${MAX_SCRIPT_FILE_BYTES} 字节上限：${normalized}`);
      }
      text = utf8Decode(bytes);
    } catch (err) {
      if (err instanceof Error && (err as any).code === "RUNTIME_ERROR") throw err;
      throw pluginError("RUNTIME_ERROR", `插件脚本无法解码为 UTF-8：${normalized}`);
    }
    files[normalized] = text;
  }
  // 入口按规范化后的键查找（包内路径可能带前置 "./"）。
  const source = files[entry];
  if (typeof source !== "string") {
    throw pluginError("RUNTIME_ERROR", `插件缺少入口脚本：${entry}`);
  }
  return { entry, source, files };
}

class NativeQuickJsRuntime implements PluginRuntime {
  readonly kind = "quickjs" as const;
  readonly available = true;
  private readonly options: NativeQuickJsOptions;

  constructor(options: NativeQuickJsOptions = {}) {
    this.options = options;
  }

  activate(plugin: InstalledPlugin): void {
    if (!QuickJs.available()) {
      throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
    }
    const id = plugin.manifest.id;
    const entry = normalizeEntry(plugin.manifest.entry);
    const decoded = decodeScriptFiles(plugin, entry);
    const config = {
      pluginId: id,
      entry: decoded.entry,
      source: decoded.source,
      files: decoded.files,
      provides: plugin.manifest.provides,
      permissions: plugin.manifest.permissions,
      granted: plugin.grantedPermissions ?? [],
      ...(this.options.timeoutMs !== undefined ? { timeoutMs: this.options.timeoutMs } : {}),
      ...(this.options.memoryLimitBytes !== undefined ? { memoryLimitBytes: this.options.memoryLimitBytes } : {}),
      ...(this.options.stackSizeBytes !== undefined ? { stackSizeBytes: this.options.stackSizeBytes } : {}),
    };
    let raw: string;
    try {
      raw = QuickJs.activate(JSON.stringify(config));
    } catch (err) {
      throw runtimeError(err);
    }
    let report: NativeRegistrationReport;
    try {
      const parsed = JSON.parse(raw) as NativeActivateResult;
      report = parsed.registrations ?? {};
    } catch {
      QuickJs.deactivate(id);
      throw pluginError("RUNTIME_ERROR", "QuickJS 运行时返回了无法解析的注册结果");
    }
    try {
      this.mountHostBridge(plugin, report);
    } catch (err) {
      QuickJs.deactivate(id);
      unregisterProviderImplementations(id);
      unregisterSourceImplementation(id);
      throw err;
    }
  }

  deactivate(pluginId: string): void {
    unregisterProviderImplementations(pluginId);
    unregisterSourceImplementation(pluginId);
    try {
      QuickJs.deactivate(pluginId);
    } catch {
      /* 原生实例已不存在时忽略 */
    }
  }

  async invoke(pluginId: string, method: string, params: unknown): Promise<unknown> {
    return this.invokeNative(pluginId, method, params);
  }

  updateGrants(pluginId: string, granted: readonly string[]): void {
    try {
      QuickJs.updateGrants(pluginId, JSON.stringify([...granted]));
    } catch {
      /* 插件未激活或平台不支持时无操作 */
    }
  }

  private invokeNative(pluginId: string, method: string, params: unknown): unknown {
    let encodedParams: string;
    try {
      encodedParams = JSON.stringify(params === undefined ? null : params);
    } catch (err) {
      throw pluginError("RUNTIME_ERROR", `插件调用参数无法序列化：${rawErrorMessage(err)}`);
    }
    let output: string;
    try {
      output = QuickJs.invoke(pluginId, method, encodedParams ?? "null");
    } catch (err) {
      throw runtimeError(err);
    }
    try {
      return JSON.parse(output);
    } catch {
      throw pluginError("RUNTIME_ERROR", `插件返回值不是合法 JSON：${method}`);
    }
  }

  /** 把脚本注册的提供者/音源经 createPluginHostApi 挂到宿主注册表，调用时转发回 QuickJS。 */
  private mountHostBridge(plugin: InstalledPlugin, report: NativeRegistrationReport): void {
    const id = plugin.manifest.id;
    const api = createPluginHostApi(id);
    for (const provider of report.providers ?? []) {
      const role = typeof provider?.role === "string" ? provider.role : "";
      if (!role) continue;
      const implementation: Record<string, (payload?: unknown) => Promise<unknown>> = {};
      for (const method of provider.methods ?? []) {
        if (typeof method !== "string" || !method) continue;
        implementation[method] = (payload?: unknown) =>
          Promise.resolve().then(() => this.invokeNative(id, `${role}.${method}`, payload));
      }
      api.providers.register(role, implementation);
    }
    const sourceMethods = (report.sources ?? []).filter((name): name is string => typeof name === "string" && name.length > 0);
    if (sourceMethods.length > 0) {
      const source: Record<string, (...args: any[]) => Promise<unknown>> = {};
      for (const method of sourceMethods) {
        switch (method) {
          case "search":
            source.search = (query: unknown, options?: unknown) =>
              Promise.resolve().then(() =>
                this.invokeNative(id, "sources.search", { query, options: options === undefined ? {} : options }),
              );
            break;
          case "getDetail":
            source.getDetail = (workId: unknown) =>
              Promise.resolve().then(() => this.invokeNative(id, "sources.getDetail", { id: workId }));
            break;
          case "getTracks":
            source.getTracks = (workId: unknown) =>
              Promise.resolve().then(() => this.invokeNative(id, "sources.getTracks", { workId }));
            break;
          case "getStream":
            source.getStream = (track: unknown, quality: unknown, payload: unknown) =>
              Promise.resolve().then(() =>
                this.invokeNative(id, "sources.getStream", { track, quality, payload: payload ?? null }),
              );
            break;
          case "getLyrics":
          case "getCover":
            source[method] = (track: unknown) =>
              Promise.resolve().then(() => this.invokeNative(id, `sources.${method}`, { track }));
            break;
          case "getPlaylists":
            source.getPlaylists = (query: unknown) =>
              Promise.resolve().then(() => this.invokeNative(id, "sources.getPlaylists", { query }));
            break;
          default:
            source[method] = (payload: unknown) =>
              Promise.resolve().then(() => this.invokeNative(id, `sources.${method}`, payload ?? {}));
            break;
        }
      }
      api.sources.register(source as any);
    }
  }
}

/** 原生 QuickJS 在当前平台是否可用（桌面端与 Android 为 true，Web/iOS 为 false）。 */
export function nativeQuickJsAvailable(): boolean {
  try {
    return QuickJs.available() === true;
  } catch {
    return false;
  }
}

/** 创建一个基于 myt-core 原生 QuickJS 的插件运行时。 */
export function createNativeQuickJsRuntime(options: NativeQuickJsOptions = {}): PluginRuntime | null {
  if (!nativeQuickJsAvailable()) return null;
  return new NativeQuickJsRuntime(options);
}

/**
 * 启动时接入原生 QuickJS 运行时；不支持的平台明确回退到降级实现（registerQuickJsRuntime(null)）。
 * 返回是否成功接入。
 */
export function registerNativeQuickJsRuntime(options: NativeQuickJsOptions = {}): boolean {
  const runtime = createNativeQuickJsRuntime(options);
  registerQuickJsRuntime(runtime);
  return runtime !== null;
}
