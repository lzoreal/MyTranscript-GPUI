// 随应用内置的插件清单（不联网、不内置任何在线商店）。

import type { InstalledPlugin, PluginManifest } from "./types";

function builtin(manifest: PluginManifest, enabled: boolean): InstalledPlugin {
  return {
    manifest,
    enabled,
    builtin: true,
    grantedPermissions: enabled ? [...manifest.permissions] : [],
    signature: { state: "unsigned" },
    source: "builtin",
  };
}

export const DEEP_NIGHT_RADIO: PluginManifest = {
  manifestVersion: 1,
  id: "myt.deep-night-radio",
  name: "深夜爵士",
  version: "1.0.0",
  apiVersion: "1",
  runtime: "declarative",
  permissions: ["player.control"],
  compatibility: {},
  ui: { slots: [], overlays: [] },
  provides: ["home.picks"],
  triggers: [],
  author: "MyTranscript",
  description: "首页精选：深夜爵士、蓝调与古典。",
  declarative: {
    slot: "home.picks",
    title: "深夜爵士",
    categories: ["music"],
    subcategories: ["jazz", "blues", "classical", "ambient"],
    limit: 4,
  },
};

export const WORLD_NEWS: PluginManifest = {
  manifestVersion: 1,
  id: "myt.world-news",
  name: "环球新闻",
  version: "1.0.0",
  apiVersion: "1",
  runtime: "declarative",
  permissions: ["player.control"],
  compatibility: {},
  ui: { slots: [], overlays: [] },
  provides: ["home.headlines"],
  triggers: [],
  author: "MyTranscript",
  description: "首页精选：国际与财经新闻电台。",
  declarative: {
    slot: "home.headlines",
    title: "环球新闻",
    categories: ["news"],
    subcategories: ["world-news", "business", "news"],
    limit: 4,
  },
};

export const MUSIC_HOME: PluginManifest = {
  manifestVersion: 1,
  id: "music-home",
  name: "音乐首页",
  version: "0.9.0",
  apiVersion: "1",
  runtime: "quickjs",
  entry: "main.mjs",
  permissions: ["audio.music", "network.http", "storage", "credentials"],
  compatibility: { minHostVersion: "0.1.0" },
  ui: { slots: [], overlays: [] },
  provides: ["media.home"],
  triggers: [],
  author: "MyTranscript",
  description: "网易云音乐 / QQ 音乐扫码登录与歌单、跨来源音乐搜索。",
};

export function createBuiltinPlugins(): InstalledPlugin[] {
  return [
    builtin(JSON.parse(JSON.stringify(DEEP_NIGHT_RADIO)), true),
    builtin(JSON.parse(JSON.stringify(WORLD_NEWS)), true),
    builtin(JSON.parse(JSON.stringify(MUSIC_HOME)), false),
  ];
}

/** 兼容旧 store 的初始内置列表（每项均为独立副本）。 */
export const BUILTIN_PLUGINS: InstalledPlugin[] = createBuiltinPlugins();

export const BUILTIN_MANIFESTS: PluginManifest[] = [DEEP_NIGHT_RADIO, WORLD_NEWS, MUSIC_HOME];

export function builtinManifest(id: string): PluginManifest | null {
  const found = BUILTIN_MANIFESTS.find((m) => m.id === id);
  return found ? (JSON.parse(JSON.stringify(found)) as PluginManifest) : null;
}

export function defaultBuiltinState(id: string): { enabled: boolean; grantedPermissions: string[] } | null {
  if (id === DEEP_NIGHT_RADIO.id || id === WORLD_NEWS.id) {
    return { enabled: true, grantedPermissions: [...(builtinManifest(id)?.permissions ?? [])] };
  }
  if (id === MUSIC_HOME.id) return { enabled: false, grantedPermissions: [] };
  return null;
}
