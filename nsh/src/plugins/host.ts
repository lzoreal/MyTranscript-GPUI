// 提供给插件运行时的宿主 API 桥：`providers.register`、`sources.register` 与权限断言。
// 原生 QuickJS 运行时激活脚本时把该对象注入全局 `mytranscript` 名称空间；
// 单元测试也通过同一入口注册进程内 mock 实现。

import { pluginHasGranted } from "./permissions";
import { registerProviderImplementation, type ProviderImplementation } from "./providers";
import { findPlugin } from "./registry";
import { registerSourceImplementation, type SourceImplementation } from "./sources";
import { pluginError } from "./types";

export interface PluginHostApi {
  readonly pluginId: string;
  readonly providers: {
    register(role: string, implementation: ProviderImplementation): void;
  };
  readonly sources: {
    register(implementation: SourceImplementation): void;
  };
  authorize(permission: string): void;
}

export function authorizePlugin(pluginId: string, permission: string): void {
  const plugin = findPlugin(pluginId);
  if (!plugin) throw pluginError("NOT_FOUND", "插件不存在");
  if (!plugin.enabled) throw pluginError("NOT_ENABLED", `插件未启用：${plugin.manifest.name}`);
  if (!pluginHasGranted(plugin, permission)) {
    throw pluginError("PERMISSION_DENIED", `插件未授予权限：${permission}`);
  }
}

export function createPluginHostApi(pluginId: string): PluginHostApi {
  return {
    pluginId,
    providers: {
      register(role: string, implementation: ProviderImplementation): void {
        registerProviderImplementation(pluginId, role, implementation);
      },
    },
    sources: {
      register(implementation: SourceImplementation): void {
        registerSourceImplementation(pluginId, implementation);
      },
    },
    authorize(permission: string): void {
      authorizePlugin(pluginId, permission);
    },
  };
}
