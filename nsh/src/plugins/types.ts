// 插件平台类型定义：与 Rust 端 mt-plugin-protocol / mt-core::audio_plugins 的协议字段对齐。

export type RuntimeKind = "declarative" | "quickjs";

export const HOST_API_MAJOR = 1;
export const HOST_VERSION = "0.1.1";

export const MAX_MANIFEST_BYTES = 64 * 1024;
export const MAX_MANIFEST_VERSION = 1;
export const MAX_TRIGGERS = 16;
export const MIN_INTERVAL_TRIGGER_SECONDS = 30;

export const HOST_SLOTS = ["settings.plugins", "player.footer", "library.header", "discover.banner"] as const;

export const HOME_SLOT_IDS = ["home.picks", "home.headlines"] as const;
export type HomeSlotId = (typeof HOME_SLOT_IDS)[number];

/** nsh 端正对被声明为首页插槽的声明式插件配置（对应旧版 nsh 清单字段）。 */
export interface DeclarativeSlotConfig {
  slot: HomeSlotId;
  title: string;
  categories?: string[];
  subcategories?: string[];
  limit?: number;
}

export interface AudioFieldMap {
  id: string;
  title: string;
  artist?: string;
  album?: string;
  cover?: string;
  stream?: string;
  durationSeconds?: string;
}

export interface AudioFilterSpec {
  path: string;
  equals?: string;
  endsWith?: string;
  contains?: string;
}

export interface AudioQuerySpec {
  url: string;
  items: string;
  filter?: AudioFilterSpec;
  map: AudioFieldMap;
}

/** 声明式音源接口（`runtime: "declarative"` + `audioSource`）。 */
export interface AudioSourceSpec {
  media: "music" | "audiobook";
  search: AudioQuerySpec;
  detail?: AudioQuerySpec;
}

export interface AudioWork {
  pluginId: string;
  id: string;
  title: string;
  artist: string;
  album: string;
  cover: string;
  stream: string;
  durationSeconds?: number;
}

export interface AudioTrack {
  pluginId: string;
  workId: string;
  id: string;
  title: string;
  artist: string;
  album: string;
  cover: string;
  stream: string;
  durationSeconds?: number;
}

export type TriggerKind = "startup" | "interval" | "event";

export interface PluginTrigger {
  id: string;
  type: TriggerKind;
  intervalSeconds?: number;
  event?: string;
}

export interface PluginCompatibility {
  minHostVersion?: string;
  /** 洛雪（LX Music）自定义源兼容加载。 */
  lx?: boolean;
  /** MusicFree 插件兼容加载。 */
  musicfree?: boolean;
}

export interface PluginUiSpec {
  slots: string[];
  overlays: string[];
}

export interface PluginManifest {
  manifestVersion: 1;
  id: string;
  name: string;
  version: string;
  apiVersion: string;
  runtime: RuntimeKind;
  entry?: string;
  permissions: string[];
  compatibility: PluginCompatibility;
  ui: PluginUiSpec;
  provides: string[];
  audioSource?: AudioSourceSpec;
  triggers: PluginTrigger[];
  author: string;
  description: string;
  /** nsh 端声明式首页插槽（与 audioSource 至少声明其一）。 */
  declarative?: DeclarativeSlotConfig;
}

export type ApiCompatibility =
  | { status: "supported" }
  | { status: "deprecated"; pluginMajor: number; hostMajor: number }
  | { status: "unsupported"; reason: string };

export interface PluginValidation {
  ok: boolean;
  errors: string[];
  manifest?: PluginManifest;
  compatibility?: ApiCompatibility;
}

export interface ManifestParseResult extends PluginValidation {
  /** 旧版 JSON 音源清单（无 runtime / apiVersion）被自动迁移。 */
  migrated?: boolean;
}

export type SignatureState = "unsigned" | "trusted";

export interface PluginSignature {
  state: SignatureState;
  keyId?: string;
  publicKey?: string;
}

export type PluginSource = "builtin" | "local" | "legacy";

export interface InstalledPlugin {
  manifest: PluginManifest;
  enabled: boolean;
  builtin: boolean;
  /** 用户已逐项确认授权的权限（总是 manifest.permissions 的子集）。 */
  grantedPermissions?: string[];
  signature?: PluginSignature;
  source?: PluginSource;
  /** 包内文本/二进制文件（相对路径 -> base64），供后续原生 QuickJS 运行时加载。 */
  files?: Record<string, string>;
  installedAt?: number;
  updatedAt?: number;
}

export interface TrustPolicy {
  requireSignature: boolean;
  trustedPublicKeys: string[];
}

export interface PluginOperationResult {
  ok: boolean;
  message: string;
  code?: string;
  pluginId?: string;
  needsConfirmation?: boolean;
  missing?: string[];
}

export class PluginError extends Error {
  code: string;
  constructor(code: string, message: string) {
    super(message);
    this.name = "PluginError";
    this.code = code;
  }
}

export function pluginError(code: string, message: string): PluginError {
  return new PluginError(code, message);
}
