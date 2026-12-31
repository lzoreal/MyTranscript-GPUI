// Theme asset helpers: base64/data URLs, magic checks, sha256, persisted asset records.

import { createHash } from "crypto";
import type { ThemeAsset } from "./types";

export interface StoredAsset {
  id: string;
  kind: "image" | "font";
  path: string;
  mime: string;
  /** Base64 (no data: prefix). */
  data: string;
  bytes: number;
  sha256: string;
}

export type ThemeAssetMap = Record<string, StoredAsset>;

const B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

export function base64Encode(bytes: Uint8Array): string {
  let out = "";
  const len = bytes.length;
  for (let i = 0; i < len; i += 3) {
    const b0 = bytes[i];
    const b1 = i + 1 < len ? bytes[i + 1] : 0;
    const b2 = i + 2 < len ? bytes[i + 2] : 0;
    out += B64_CHARS[b0 >> 2];
    out += B64_CHARS[((b0 & 3) << 4) | (b1 >> 4)];
    out += i + 1 < len ? B64_CHARS[((b1 & 15) << 2) | (b2 >> 6)] : "=";
    out += i + 2 < len ? B64_CHARS[b2 & 63] : "=";
  }
  return out;
}

export function base64Decode(text: string): Uint8Array {
  const clean = text.replace(/[\r\n\s]/g, "");
  const out: number[] = [];
  let buffer = 0;
  let bits = 0;
  for (let i = 0; i < clean.length; i++) {
    const ch = clean[i];
    if (ch === "=") break;
    const v = B64_CHARS.indexOf(ch);
    if (v < 0) throw new Error("invalid base64");
    buffer = (buffer << 6) | v;
    bits += 6;
    if (bits >= 8) {
      bits -= 8;
      out.push((buffer >> bits) & 0xff);
      buffer &= (1 << bits) - 1;
    }
  }
  return new Uint8Array(out);
}

export function utf8Encode(text: string): Uint8Array {
  return new TextEncoder().encode(text);
}

export function utf8Decode(bytes: Uint8Array): string {
  return new TextDecoder().decode(bytes);
}

export function sha256Hex(bytes: Uint8Array): string {
  return createHash("sha256").update(bytes).digest("hex");
}

function startsWith(bytes: Uint8Array, sig: number[], offset = 0): boolean {
  if (bytes.length < offset + sig.length) return false;
  for (let i = 0; i < sig.length; i++) {
    if (bytes[offset + i] !== sig[i]) return false;
  }
  return true;
}

export function sniffImageMime(bytes: Uint8Array): string | null {
  if (startsWith(bytes, [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])) return "image/png";
  if (startsWith(bytes, [0xff, 0xd8, 0xff])) return "image/jpeg";
  if (startsWith(bytes, [0x47, 0x49, 0x46, 0x38])) return "image/gif";
  if (startsWith(bytes, [0x52, 0x49, 0x46, 0x46]) && startsWith(bytes, [0x57, 0x45, 0x42, 0x50], 8)) return "image/webp";
  if (startsWith(bytes, [0x42, 0x4d])) return "image/bmp";
  return null;
}

export function isFontBytes(bytes: Uint8Array): boolean {
  if (startsWith(bytes, [0x00, 0x01, 0x00, 0x00])) return true; // TrueType
  if (startsWith(bytes, [0x4f, 0x54, 0x54, 0x4f])) return true; // OpenType CFF
  if (startsWith(bytes, [0x74, 0x72, 0x75, 0x65])) return true; // Apple TrueType
  if (startsWith(bytes, [0x74, 0x74, 0x63, 0x66])) return true; // TrueType collection
  if (startsWith(bytes, [0x77, 0x4f, 0x46, 0x46])) return true; // WOFF
  if (startsWith(bytes, [0x77, 0x4f, 0x46, 0x32])) return true; // WOFF2
  return false;
}

export function dataUrl(mime: string, b64: string): string {
  return `data:${mime};base64,${b64}`;
}

export function storedAssetUrl(asset: StoredAsset | undefined): string | null {
  if (!asset) return null;
  return dataUrl(asset.mime || (asset.kind === "font" ? "font/ttf" : "application/octet-stream"), asset.data);
}

export const MAX_ASSET_BYTES = 5 * 1024 * 1024;
export const MAX_THEME_ASSET_TOTAL = 12 * 1024 * 1024;

export interface ParsedAsset {
  stored: StoredAsset;
  bytes: Uint8Array;
}

/** Verifies declared asset bytes against its manifest (kind magic, bytes, sha256). */
export function buildStoredAsset(decl: ThemeAsset, bytes: Uint8Array): { ok: true; asset: ParsedAsset } | { ok: false; error: string } {
  if (bytes.length > MAX_ASSET_BYTES) return { ok: false, error: `资源过大：${decl.path}` };
  const sha = sha256Hex(bytes);
  if (decl.bytes !== undefined && decl.bytes !== bytes.length) {
    return { ok: false, error: `资源大小不匹配：${decl.path}` };
  }
  if (decl.sha256 && decl.sha256.toLowerCase() !== sha.toLowerCase()) {
    return { ok: false, error: `资源校验失败：${decl.path}` };
  }
  let mime = "application/octet-stream";
  if (decl.kind === "image") {
    const imageMime = sniffImageMime(bytes);
    if (!imageMime) return { ok: false, error: `图片格式不支持：${decl.path}` };
    mime = imageMime;
  } else {
    if (!isFontBytes(bytes)) return { ok: false, error: `字体格式不支持：${decl.path}` };
    mime = "font/ttf";
  }
  const stored: StoredAsset = {
    id: decl.id,
    kind: decl.kind,
    path: decl.path,
    mime,
    data: base64Encode(bytes),
    bytes: bytes.length,
    sha256: sha,
  };
  return { ok: true, asset: { stored, bytes } };
}

/** Rehydrates a persisted asset record, checking that its base64 bytes still match sha256. */
export function restoreStoredAsset(raw: any): StoredAsset | null {
  if (!raw || typeof raw !== "object") return null;
  if (typeof raw.id !== "string" || typeof raw.path !== "string" || typeof raw.data !== "string") return null;
  if (raw.kind !== "image" && raw.kind !== "font") return null;
  try {
    const bytes = base64Decode(raw.data);
    const sha = sha256Hex(bytes);
    if (typeof raw.sha256 === "string" && raw.sha256.toLowerCase() !== sha.toLowerCase()) return null;
    const mime = typeof raw.mime === "string" ? raw.mime : raw.kind === "image" ? (sniffImageMime(bytes) ?? "image/png") : "font/ttf";
    return { id: raw.id, kind: raw.kind, path: raw.path, mime, data: raw.data, bytes: bytes.length, sha256: sha };
  } catch {
    return null;
  }
}
