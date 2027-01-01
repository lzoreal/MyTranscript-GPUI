// 极简插件包 zip 解压（stored / deflate），带路径、规模与深度限制。
// 行为对齐 crates/mt-plugin-manager/src/zip.rs：拒绝 zip64、加密条目、符号链接、
// 绝对路径、..、重复路径与超配额内容。

import { InflateLimitError, inflateRaw } from "./inflate";
import { pluginError } from "./types";

export const MAX_ZIP_FILES = 200;
export const MAX_ZIP_DEPTH = 6;
export const MAX_ZIP_TOTAL_BYTES = 16 * 1024 * 1024;
export const MAX_ZIP_ARCHIVE_BYTES = 32 * 1024 * 1024;
export const MAX_ZIP_ENTRY_BYTES = 4 * 1024 * 1024;

const EOCD_SIG = 0x06054b50;
const CENTRAL_SIG = 0x02014b50;
const LOCAL_SIG = 0x04034b50;

function fail(message: string): never {
  throw pluginError("MANIFEST", message);
}

function u16At(data: Uint8Array, off: number): number {
  if (off < 0 || off + 2 > data.length) fail("zip 文件结构损坏");
  return data[off] | (data[off + 1] << 8);
}

function u32At(data: Uint8Array, off: number): number {
  if (off < 0 || off + 4 > data.length) fail("zip 文件结构损坏");
  return (data[off] | (data[off + 1] << 8) | (data[off + 2] << 16) | (data[off + 3] << 24)) >>> 0;
}

/** 规范化 zip 条目路径；目录条目返回 null。 */
export function sanitizeEntryPath(raw: string): string | null {
  if (!raw || raw.includes("\0")) fail("zip 条目路径无效");
  const normalized = raw.replace(/\\/g, "/");
  if (normalized.startsWith("/") || normalized.includes(":")) {
    fail(`zip 条目不能使用绝对路径：${raw}`);
  }
  const isDir = normalized.endsWith("/");
  const trimmed = normalized.replace(/\/+$/, "");
  if (!trimmed) return null;
  const parts: string[] = [];
  for (const part of trimmed.split("/")) {
    if (!part || part === ".") continue;
    if (part === "..") fail(`zip 条目不能越出插件目录：${raw}`);
    if (parts.length + 1 > MAX_ZIP_DEPTH) fail(`zip 条目目录层级超过 ${MAX_ZIP_DEPTH}：${raw}`);
    parts.push(part);
  }
  if (isDir) return null;
  if (parts.length === 0) return null;
  return parts.join("/");
}

interface ZipEntry {
  name: string;
  method: number;
  compressedSize: number;
  uncompressedSize: number;
  localOffset: number;
}

function readEntries(data: Uint8Array): ZipEntry[] {
  if (data.length > MAX_ZIP_ARCHIVE_BYTES) fail(`zip 插件包超过 ${MAX_ZIP_ARCHIVE_BYTES / (1024 * 1024)} MB`);
  const minEocd = 22;
  if (data.length < minEocd) fail("zip 文件过短");
  const searchStart = Math.max(0, data.length - (22 + 65535));
  let eocd = -1;
  for (let pos = data.length - minEocd; pos >= searchStart; pos--) {
    if (u32At(data, pos) === EOCD_SIG) {
      const commentLen = u16At(data, pos + 20);
      if (pos + minEocd + commentLen === data.length) {
        eocd = pos;
        break;
      }
    }
  }
  if (eocd < 0) fail("找不到 zip 结束目录");
  const totalEntries = u16At(data, eocd + 10);
  const cdSize = u32At(data, eocd + 12);
  const cdOffset = u32At(data, eocd + 16);
  if (totalEntries === 0xffff || cdSize === 0xffffffff || cdOffset === 0xffffffff) {
    fail("暂不支持 zip64 插件包");
  }
  if (totalEntries > MAX_ZIP_FILES) fail(`zip 插件包文件数超过上限 ${MAX_ZIP_FILES}`);
  if (cdOffset + cdSize > data.length) fail("zip 中央目录越界");
  const entries: ZipEntry[] = [];
  let cursor = cdOffset;
  const decoder = new TextDecoder();
  for (let i = 0; i < totalEntries; i++) {
    if (u32At(data, cursor) !== CENTRAL_SIG) fail("zip 中央目录签名无效");
    const flags = u16At(data, cursor + 8);
    if ((flags & 0x1) !== 0) fail("不支持加密的 zip 插件包");
    const method = u16At(data, cursor + 10);
    const compressedSize = u32At(data, cursor + 20);
    const uncompressedSize = u32At(data, cursor + 24);
    const nameLen = u16At(data, cursor + 28);
    const extraLen = u16At(data, cursor + 30);
    const commentLen = u16At(data, cursor + 32);
    const externalAttrs = u32At(data, cursor + 38);
    const localOffset = u32At(data, cursor + 42);
    const nameStart = cursor + 46;
    if (nameStart + nameLen > data.length) fail("zip 条目名称越界");
    const name = decoder.decode(data.subarray(nameStart, nameStart + nameLen));
    if (((externalAttrs >>> 16) & 0o170000) === 0o120000) {
      fail(`zip 条目不能是符号链接：${name}`);
    }
    if (compressedSize > MAX_ZIP_ENTRY_BYTES || uncompressedSize > MAX_ZIP_ENTRY_BYTES) {
      fail(`zip 条目超过单文件上限 ${MAX_ZIP_ENTRY_BYTES / (1024 * 1024)} MB：${name}`);
    }
    if (compressedSize === 0xffffffff || uncompressedSize === 0xffffffff || localOffset === 0xffffffff) {
      fail("暂不支持 zip64 插件包");
    }
    entries.push({ name, method, compressedSize, uncompressedSize, localOffset });
    cursor = nameStart + nameLen + extraLen + commentLen;
    if (cursor > data.length) fail("zip 中央目录项越界");
  }
  return entries;
}

function readEntryData(data: Uint8Array, entry: ZipEntry): Uint8Array {
  const off = entry.localOffset;
  if (u32At(data, off) !== LOCAL_SIG) fail(`zip 本地文件头签名无效：${entry.name}`);
  const nameLen = u16At(data, off + 26);
  const extraLen = u16At(data, off + 28);
  const start = off + 30 + nameLen + extraLen;
  const end = start + entry.compressedSize;
  if (start > data.length || end > data.length) fail("zip 条目数据越界");
  const compressed = data.subarray(start, end);
  let out: Uint8Array;
  if (entry.method === 0) {
    out = compressed.slice();
  } else if (entry.method === 8) {
    try {
      out = inflateRaw(compressed, entry.uncompressedSize);
    } catch (err) {
      if (err instanceof InflateLimitError) {
        fail(`zip 条目解压后超过声明大小：${entry.name}`);
      }
      fail(`解压 zip 条目失败：${err instanceof Error ? err.message : String(err)}`);
    }
  } else {
    fail(`不支持的 zip 压缩方式 ${entry.method}（仅支持 stored / deflate）`);
  }
  if (out.length !== entry.uncompressedSize) {
    fail(`zip 条目大小与声明不一致：${entry.name}`);
  }
  return out;
}

export interface ExtractedZip {
  files: Record<string, Uint8Array>;
}

/** 解压插件 zip 并把包根（支持单层包装目录）下的文件按相对路径返回。 */
export function extractPluginZip(zipBytes: Uint8Array): ExtractedZip {
  const entries = readEntries(zipBytes);
  const flat = new Map<string, Uint8Array>();
  let total = 0;
  for (const entry of entries) {
    const rel = sanitizeEntryPath(entry.name);
    if (rel === null) continue;
    if (flat.has(rel)) fail(`zip 包含重复条目：${entry.name}`);
    const content = readEntryData(zipBytes, entry);
    total += content.length;
    if (total > MAX_ZIP_TOTAL_BYTES) fail(`zip 解压后总大小超过 ${MAX_ZIP_TOTAL_BYTES / (1024 * 1024)} MB`);
    flat.set(rel, content);
  }
  if (flat.has("manifest.json")) {
    const files: Record<string, Uint8Array> = {};
    for (const [path, bytes] of flat) files[path] = bytes;
    return { files };
  }
  const topDirs = new Set<string>();
  for (const path of flat.keys()) {
    const slash = path.indexOf("/");
    if (slash > 0) topDirs.add(path.slice(0, slash));
  }
  if (topDirs.size === 1) {
    const dir = [...topDirs][0];
    const prefix = `${dir}/`;
    if (flat.has(`${prefix}manifest.json`)) {
      const files: Record<string, Uint8Array> = {};
      for (const [path, bytes] of flat) {
        if (path.startsWith(prefix)) files[path.slice(prefix.length)] = bytes;
      }
      return { files };
    }
  }
  fail("zip 插件包根目录缺少 manifest.json");
}
