// 插件包可选签名校验：Ed25519 + 包摘要 SHA-256。
// 签名消息为包内除根目录 signature.json 外全部文件按相对路径排序后的摘要，
// 摘要输入为每个文件的 `path + NUL + length(u64 BE) + bytes + NUL`。

import { utf8Decode, utf8Encode } from "./base64";
import { pluginError, type PluginSignature } from "./types";

const SIGNATURE_FILE = "signature.json";
const MAX_SIGNATURE_FILES = 200;
const MAX_SIGNATURE_BYTES = 16 * 1024 * 1024;
const MAX_FILE_PATH_BYTES = 4 * 1024 * 1024;

function fail(message: string): never {
  throw pluginError("MANIFEST", message);
}

export function encodeHex(bytes: Uint8Array): string {
  let out = "";
  for (const byte of bytes) out += byte.toString(16).padStart(2, "0");
  return out;
}

function hexNibble(ch: string): number {
  if (ch >= "0" && ch <= "9") return ch.charCodeAt(0) - 48;
  if (ch >= "a" && ch <= "f") return ch.charCodeAt(0) - 97 + 10;
  if (ch >= "A" && ch <= "F") return ch.charCodeAt(0) - 65 + 10;
  fail("签名十六进制字段无效");
}

function decodeHex(input: string, expectedBytes: number, field: string): Uint8Array {
  const text = input.trim().replace(/^0x/i, "");
  if (text.length !== expectedBytes * 2) fail(`签名字段 ${field} 长度无效`);
  const out = new Uint8Array(expectedBytes);
  for (let i = 0; i < expectedBytes; i++) {
    const hi = hexNibble(text[i * 2]);
    const lo = hexNibble(text[i * 2 + 1]);
    out[i] = (hi << 4) | lo;
  }
  return out;
}

/** 规范化 Ed25519 公钥为 64 位小写十六进制（无 0x 前缀）。 */
export function normalizePublicKey(input: string): string {
  if (typeof input !== "string") fail("签名字段 publicKey 长度无效");
  return encodeHex(decodeHex(input, 32, "publicKey"));
}

interface SignatureFile {
  algorithm: string;
  keyId: string;
  publicKey: string;
  signature: string;
}

export function parseSignatureFile(rawText: string): SignatureFile {
  let value: unknown;
  try {
    value = JSON.parse(rawText.replace(/^\uFEFF/, ""));
  } catch (err) {
    fail(`signature.json 格式无效：${err instanceof Error ? err.message : String(err)}`);
  }
  if (!value || typeof value !== "object" || Array.isArray(value)) {
    fail("signature.json 格式无效：顶层必须是对象");
  }
  const obj = value as Record<string, unknown>;
  if (typeof obj.algorithm !== "string" || typeof obj.publicKey !== "string" || typeof obj.signature !== "string") {
    fail("signature.json 格式无效：缺少 algorithm / publicKey / signature");
  }
  if (obj.keyId !== undefined && typeof obj.keyId !== "string") {
    fail("signature.json 格式无效：keyId 必须是字符串");
  }
  if (obj.algorithm !== "ed25519") fail(`不支持的插件签名算法：${obj.algorithm}`);
  return {
    algorithm: obj.algorithm,
    keyId: typeof obj.keyId === "string" ? obj.keyId : "",
    publicKey: obj.publicKey,
    signature: obj.signature,
  };
}

/** 计算包摘要（文件路径使用 `/`，字典序排序）。 */
export async function packageDigest(files: Record<string, Uint8Array>): Promise<Uint8Array> {
  const paths = Object.keys(files)
    .filter((path) => path !== SIGNATURE_FILE)
    .sort((a, b) => (a < b ? -1 : a > b ? 1 : 0));
  if (paths.length > MAX_SIGNATURE_FILES) fail(`插件包文件数超过 ${MAX_SIGNATURE_FILES}`);
  let total = 0;
  const encodedPaths: Array<{ path: string; pathBytes: Uint8Array; bytes: Uint8Array }> = [];
  for (const path of paths) {
    const bytes = files[path];
    total += bytes.length;
    if (total > MAX_SIGNATURE_BYTES) fail(`插件包总大小超过 ${MAX_SIGNATURE_BYTES / (1024 * 1024)} MB`);
    encodedPaths.push({ path, pathBytes: utf8Encode(path), bytes });
  }
  let bufferSize = 0;
  for (const item of encodedPaths) bufferSize += item.pathBytes.length + 1 + 8 + item.bytes.length + 1;
  const buffer = new Uint8Array(bufferSize);
  const view = new DataView(buffer.buffer);
  let offset = 0;
  for (const item of encodedPaths) {
    buffer.set(item.pathBytes, offset);
    offset += item.pathBytes.length;
    buffer[offset++] = 0;
    const len = item.bytes.length;
    const high = Math.floor(len / 0x100000000);
    const low = len >>> 0;
    view.setUint32(offset, high, false);
    view.setUint32(offset + 4, low, false);
    offset += 8;
    buffer.set(item.bytes, offset);
    offset += len;
    buffer[offset++] = 0;
  }
  const digest = await crypto.subtle.digest("SHA-256", buffer);
  return new Uint8Array(digest);
}

function bufferSource(bytes: Uint8Array): ArrayBuffer {
  const copy = new ArrayBuffer(bytes.length);
  new Uint8Array(copy).set(bytes);
  return copy;
}

/** 校验原生 Ed25519 签名（公钥/签名均为十六进制）。 */
export async function verifyEd25519(publicKeyHex: string, message: Uint8Array, signatureHex: string): Promise<boolean> {
  const publicBytes = decodeHex(publicKeyHex, 32, "publicKey");
  const signature = decodeHex(signatureHex, 64, "signature");
  try {
    const key = await crypto.subtle.importKey("raw", bufferSource(publicBytes), { name: "Ed25519" } as any, false, [
      "verify",
    ]);
    const ok = await crypto.subtle.verify(
      { name: "Ed25519" } as any,
      key,
      bufferSource(signature),
      bufferSource(message),
    );
    return Boolean(ok);
  } catch {
    return false;
  }
}

/**
 * 校验插件包签名。`require` 为 true 时未签名包直接拒绝。
 * 与 Rust `verify_plugin_package` 返回一致的状态对象。
 */
export async function verifyPackageSignature(
  files: Record<string, Uint8Array>,
  trustedPublicKeys: readonly string[],
  require: boolean,
): Promise<PluginSignature> {
  const sigBytes = files[SIGNATURE_FILE];
  if (!sigBytes) {
    if (require) fail("插件包未签名，当前策略要求签名后才能安装");
    return { state: "unsigned" };
  }
  let raw: string;
  try {
    raw = utf8Decode(sigBytes);
  } catch (err) {
    fail(`读取 signature.json 失败：${err instanceof Error ? err.message : String(err)}`);
  }
  const parsed = parseSignatureFile(raw);
  const publicKey = decodeHex(parsed.publicKey, 32, "publicKey");
  decodeHex(parsed.signature, 64, "signature");
  const publicHex = encodeHex(publicKey);
  const trusted = trustedPublicKeys.some((key) => {
    const candidate = key.trim().replace(/^0x/i, "");
    return (
      candidate.toLowerCase() === parsed.publicKey.trim().replace(/^0x/i, "").toLowerCase() ||
      candidate.toLowerCase() === publicHex
    );
  });
  if (!trusted) fail("插件签名公钥不在宿主受信列表中");
  const digest = await packageDigest(files);
  const ok = await verifyEd25519(publicHex, digest, parsed.signature);
  if (!ok) fail("插件签名校验失败：文件内容已被修改");
  return { state: "trusted", keyId: parsed.keyId, publicKey: publicHex };
}

export const SIGNATURE_LIMITS = {
  maxFiles: MAX_SIGNATURE_FILES,
  maxBytes: MAX_SIGNATURE_BYTES,
  maxPathBytes: MAX_FILE_PATH_BYTES,
};
