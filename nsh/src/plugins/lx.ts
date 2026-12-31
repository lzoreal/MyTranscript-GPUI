// 本地导入洛雪（LX Music）自定义源 .js：解析文件头元数据，包装成 runtime=quickjs 清单。
// 仅做兼容导入与清单落盘；实际执行依赖插件运行时（QuickJS）。

import { bytesToBase64, utf8Encode } from "./base64";
import { parseManifestObject } from "./manifest";
import { encodeHex } from "./signature";
import { pluginError, type PluginManifest } from "./types";
import { normalizeVersion } from "./version";

const MAX_LX_SCRIPT_BYTES = 4 * 1024 * 1024;

export interface LxImportResult {
  manifest: PluginManifest;
  files: Record<string, string>;
}

function fail(message: string): never {
  throw pluginError("MANIFEST", message);
}

function stableLxId(bytes: Uint8Array): Promise<string> {
  return crypto.subtle.digest("SHA-256", bytes.slice().buffer).then((digest) => {
    return `lx.${encodeHex(new Uint8Array(digest)).slice(0, 16)}`;
  });
}

function headerMeta(header: string, key: string): string | null {
  for (const rawLine of header.split(/\r?\n/)) {
    const line = rawLine.trim().replace(/^[*/\s]+/, "");
    if (!line.startsWith("@")) continue;
    const rest = line.slice(1);
    if (!rest.startsWith(key)) continue;
    const value = rest.slice(key.length).trim().replace(/[*/\s]+$/, "").trim();
    if (value) return value;
  }
  return null;
}

function truncateChars(text: string, max: number): string {
  const chars = Array.from(text);
  return chars.length <= max ? text : chars.slice(0, max).join("");
}

/** 解析并包装 .js 洛雪脚本；失败抛 PluginError("MANIFEST", 中文原因)。 */
export async function buildLxScriptPlugin(sourceBytes: Uint8Array, fallbackName: string): Promise<LxImportResult> {
  if (sourceBytes.length > MAX_LX_SCRIPT_BYTES) fail("洛雪脚本超过 4 MB 上限");
  let source: string;
  try {
    source = new TextDecoder("utf-8", { fatal: true }).decode(sourceBytes);
  } catch {
    fail("洛雪脚本必须是 UTF-8 文本");
  }
  const header = source.split(/\r?\n/).slice(0, 40).join("\n");
  const fallback = truncateChars(fallbackName.trim() || "洛雪音源", 40);
  const rawName = headerMeta(header, "name") ?? fallback;
  const name = truncateChars(rawName, 40) || fallback;
  const rawVersion = headerMeta(header, "version") ?? "1.0.0";
  const version = normalizeVersion(rawVersion) ?? "1.0.0";
  const author = truncateChars(headerMeta(header, "author") ?? "社区", 80);
  const id = await stableLxId(sourceBytes);
  const manifestDraft = {
    manifestVersion: 1,
    id,
    name,
    version,
    apiVersion: "1",
    runtime: "quickjs",
    entry: "main.js",
    author,
    description: "洛雪音乐自定义源（兼容导入）",
    permissions: ["audio.music", "audio.audiobook", "network.http"],
    compatibility: { lx: true },
  };
  const parsed = parseManifestObject(manifestDraft);
  if (!parsed.ok || !parsed.manifest) fail(parsed.errors.join("；"));
  const manifestJson = utf8Encode(JSON.stringify(manifestDraft));
  return {
    manifest: parsed.manifest,
    files: {
      "main.js": bytesToBase64(sourceBytes),
      "manifest.json": bytesToBase64(manifestJson),
    },
  };
}
