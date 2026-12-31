// 插件运行时抽象：声明式由宿主直接执行；QuickJS 依赖原生运行时注入，
// TS 侧提供明确的降级实现（不可用即拒绝启用/调用），并暴露接入点。

import { pluginError, type InstalledPlugin, type RuntimeKind } from "./types";

export interface PluginRuntime {
  readonly kind: RuntimeKind;
  readonly available: boolean;
  activate(plugin: InstalledPlugin): Promise<void> | void;
  deactivate(pluginId: string): Promise<void> | void;
  invoke(pluginId: string, method: string, params: unknown): Promise<unknown>;
  /** 可选：向正在运行的脚本运行时同步最新授权集合（撤销权限后立即生效）。 */
  updateGrants?(pluginId: string, granted: readonly string[]): void;
}

class DeclarativeRuntime implements PluginRuntime {
  readonly kind = "declarative" as const;
  readonly available = true;

  activate(_plugin: InstalledPlugin): void {
    /* 声明式插件由宿主按其清单直接执行，无需激活脚本 */
  }

  deactivate(_pluginId: string): void {
    /* no-op */
  }

  async invoke(_pluginId: string, method: string, _params: unknown): Promise<unknown> {
    throw pluginError("UNSUPPORTED", `声明式插件由宿主直接执行，不支持 ${method} 调用`);
  }
}

class QuickJsFallbackRuntime implements PluginRuntime {
  readonly kind = "quickjs" as const;
  readonly available = false;

  activate(_plugin: InstalledPlugin): never {
    throw pluginError("RUNTIME_UNAVAILABLE", "需 QuickJS 运行时");
  }

  deactivate(_pluginId: string): void {
    /* no-op */
  }

  async invoke(_pluginId: string, method: string, _params: unknown): Promise<unknown> {
    throw pluginError("RUNTIME_UNAVAILABLE", `需 QuickJS 运行时，无法调用 ${method}`);
  }
}

const declarativeRuntime = new DeclarativeRuntime();
const quickJsFallback = new QuickJsFallbackRuntime();
let quickJsRuntime: PluginRuntime | null = null;

/**
 * 原生运行时接入点：由携带 QuickJS 能力的模块注入（如 nshm 绑定的运行时）。
 * 传入 null 可回到降级实现。运行时内部通过 `createPluginHostApi(pluginId)`
 * 使用 providers.register / sources.register / authorize。
 */
export function registerQuickJsRuntime(runtime: PluginRuntime | null): void {
  quickJsRuntime = runtime && runtime.kind === "quickjs" && runtime.available ? runtime : null;
}

export function activeQuickJsRuntime(): PluginRuntime {
  return quickJsRuntime ?? quickJsFallback;
}

export function runtimeFor(kind: RuntimeKind): PluginRuntime {
  return kind === "quickjs" ? activeQuickJsRuntime() : declarativeRuntime;
}

export function isRuntimeAvailable(kind: RuntimeKind): boolean {
  return runtimeFor(kind).available;
}

export function resetRuntimeForTest(): void {
  quickJsRuntime = null;
}
