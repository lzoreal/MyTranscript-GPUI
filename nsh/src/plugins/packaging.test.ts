import { expect, test } from "nsh/test";
import { base64ToBytes, bytesToBase64, utf8Decode, utf8Encode } from "./base64";
import { InflateLimitError, inflateRaw } from "./inflate";
import { extractPluginZip, MAX_ZIP_FILES, sanitizeEntryPath } from "./zip";
import {
  encodeHex,
  normalizePublicKey,
  packageDigest,
  parseSignatureFile,
  verifyEd25519,
  verifyPackageSignature,
} from "./signature";
import { buildLxScriptPlugin } from "./lx";
import type { PluginSignature } from "./types";

const REPEAT_TEXT = "hello plugin zip deflate 12345 ".repeat(20);
const REPEAT_DEFLATE =
  "y0jNyclXKMgpTc/MU6jKLFBISU3LSSxJVTA0MjYxVcgYlR6VppY0AA==";
const DYNAMIC_DEFLATE =
  "HVPtVtpAFHwVH0A9wSKUnxSoRguCGlr9NzP7GUgFhCI+fW9Mzu4mZ++dnZl7l14hAnfkhUqXEB/cNuMQiAc1i/WrRuosAPYV6cQQlrmYXmbM+suwZmlx00uMBB7niGj4eOYuiADIUB/YqySXgo9XTg05cB4KiBFRmastkPtUINtJR4QNOSJUgyw1BdOTCI/xHThOY4JDC5VegG+P5+oW3JXJWToCx1jWr1UVsLM0p6tIztzJsn9i+Dq+QZwZqJc+0D6DKdq8ZAIspJERDieNotFdqRZ9Demxo2pIYZKehnnjW1lt9qP5hftcdsMP/HNrvHdAf2tAcS/aC/dd76j32blUAe8vph0tRdbXXGlqH3BmGT9w6YLKG++aqTY9kU3uTVtGq1nFB+oNKMmQQTmEa3kw4+k3rnTcM5sh+172JqSxOUU8JxiVJvhkrqHZ+625Nbf9o63+yHtDxslAtZu8BwjeAE8YPXflQxzUZlh4wzE5Y2ewSb73jGE0pvAF5zVmoWi2HHdm2rsvG13tlai9UDV2RGjxDRdfAxYjrWygb4oRbfeNn+qY8RP7yd/DFwjSEgM3erkyB7+BvyDmAttN6V/NzpMjmrg2A9bQway4T4u5qo35rOu2JMlgU7AWteqewqc3wBugj2fDuY3pMGcQyjCBNz/p4DdK1hwXBkAUb4vzWHh1l1131MULO8Bf2kXY2dHbndXClBxWg7OF2iJ4TqmnMa3bWvOAo84+z1q9bZta89qqmP9Yqx6G7ta31KrfysUkmADkS2/9MVLPeOjXbRERvON/";
const DYNAMIC_TEXT_B64 =
  "YmVjZmdhYUpiYi1jSWRoYWdPZHFpYXVmYmFPY21RbFpjQ2MxUWFhYjdjZ2JkY2JmZlZpME0uaWFON1ZmbGJJZmJhTS5hQ2NhYndQYWdhbWJSIGQtYmFmYWFjZ2FhT2I2VWNjZGhmZWcyZGNtYmI5ZGVhY2ZhZ2dhZ2NpYmtxYWFpN2JjZmJiYmNmYmN3YWZwYmJDYmFjamFiYkljTWFiaFNjYmFlYURKYWJEaERiYWJBYmJjY2NZYWEzUixjNDBickloZGJiYmFmYkRhVmpaVVVmYXJhYmhkYzJnYmJOZHliYWVGYUFaREdhZ05hYmJlY2N4YWFhYWE5TWFkYmJiaGZiYWJhZW1jYWFjZnljQ2djY2RrY2pjYmVqYWNjUjFjVUFiY2FFaFNBaXBlYWZhYXhhYWFSYWFKYUtpSTRmQmF2ZGxhczFhYmVIYmFiZ3RjYmNiY2FkOGNzYWp0aWRkaFVhYXNZZGNtYWJhZmJiajVia2NNZmJiYWRjYWJieGEuZGZjSUdlZG1NY3A2Y2JibWk2TWJhYmFrTlViT2Jjb2FhSWJiZmlhYmNkYWY1Y2VhYmlhU1dhMmN3dGJpaERidDZpZWFkYm1pZWFoZ2FUaGExYWJtZmVoY2JhYW10ZXFiYmNQYWRid2JiY2V3YkthYmFheW9hYWNyRXNmYWNhZWVhYnlhQ1Q0Y2VmZzlqYk5kZm9hd2hkZGNhZWFkaGNlNlRhQWdhYmJhZTBiUGphTmYwbXFiRDFOY3RkYWFhYWFkamVjaGJjdGNhVW1iY2VmYmFheWFjYWFhY2FhYWFkYWFjY2thY2NhN2JhZGFnYmFhb2J6YzFiYmJFZ2JhaThmYWFhYWFhaFZhOWRDWTJhYmczYWJMYWNiaTBhcXBJZVpiY2J5ZGJhbWdsY2RhbGFjdWlhYktoUVBjVXBiY2FjNWFmYWFoYmFhaGZhYjdiZWN5ZnplYWFhR2FhN2FUYWNiSGdodVBiZmNhSWZFYWVjb2FiZGFlcGNoZ2JiLWJjYWJhMG9RLGcwZWM0VjRkd2MtWWIxYWFuYmRoYXJiY2JxcmJhYmNhYXVrOSBRY2FiY2RlYk1iY1NEYmJEYWFlZWFhYXdjIHogYWFhY2JhZWFiYkNjYmFjZ2lYRGJhdUFkSGViYWFoVVdjaTBFZmNkYWFpLmVjYmNDYzZhYmRjTEgwZ2FmZWRi";

interface ZipInput {
  name: string;
  content: Uint8Array;
  method?: number;
  compressed?: Uint8Array;
  externalAttrs?: number;
  flags?: number;
}

function u16(value: number): number[] {
  return [value & 0xff, (value >> 8) & 0xff];
}

function u32(value: number): number[] {
  return [value & 0xff, (value >> 8) & 0xff, (value >> 16) & 0xff, (value >>> 24) & 0xff];
}

function makeZip(entries: ZipInput[]): Uint8Array {
  const out: number[] = [];
  const central: number[] = [];
  for (const entry of entries) {
    const nameBytes = Array.from(utf8Encode(entry.name));
    const method = entry.method ?? 0;
    const data = Array.from(entry.compressed ?? entry.content);
    const localOffset = out.length;
    out.push(...u32(0x04034b50), ...u16(20), ...u16(entry.flags ?? 0), ...u16(method), ...u16(0), ...u16(0), ...u32(0));
    out.push(...u32(data.length), ...u32(entry.content.length), ...u16(nameBytes.length), ...u16(0), ...nameBytes, ...data);
    central.push(
      ...u32(0x02014b50),
      ...u16(20),
      ...u16(20),
      ...u16(entry.flags ?? 0),
      ...u16(method),
      ...u16(0),
      ...u16(0),
      ...u32(0),
      ...u32(data.length),
      ...u32(entry.content.length),
      ...u16(nameBytes.length),
      ...u16(0),
      ...u16(0),
      ...u16(0),
      ...u16(0),
      ...u32(entry.externalAttrs ?? 0),
      ...u32(localOffset),
      ...nameBytes,
    );
  }
  const cdOffset = out.length;
  out.push(...central);
  out.push(...u32(0x06054b50), ...u16(0), ...u16(0), ...u16(entries.length), ...u16(entries.length), ...u32(central.length), ...u32(cdOffset), ...u16(0));
  return new Uint8Array(out);
}

function errorText(fn: () => unknown): string {
  try {
    fn();
  } catch (err) {
    return err instanceof Error ? err.message : String(err);
  }
  return "";
}

async function asyncErrorText(fn: () => Promise<unknown>): Promise<string> {
  try {
    await fn();
  } catch (err) {
    return err instanceof Error ? err.message : String(err);
  }
  return "";
}

test("base64 and inflate handle stored, fixed and dynamic deflate blocks", () => {
  const bytes = new Uint8Array([0, 1, 2, 127, 128, 254, 255]);
  expect(bytesToBase64(bytes)).toBe("AAECf4D+/w==");
  expect(Array.from(base64ToBytes("AAECf4D+/w=="))).toEqual(Array.from(bytes));
  expect(() => base64ToBytes("****")).toThrow();

  const repeat = inflateRaw(base64ToBytes(REPEAT_DEFLATE), 1024);
  expect(utf8Decode(repeat)).toBe(REPEAT_TEXT);
  const dynamic = inflateRaw(base64ToBytes(DYNAMIC_DEFLATE), 4096);
  expect(dynamic.length).toBe(900);
  expect(dynamic).toEqual(base64ToBytes(DYNAMIC_TEXT_B64));
  let limited = "";
  try {
    inflateRaw(base64ToBytes(DYNAMIC_DEFLATE), 10);
  } catch (err) {
    limited = err instanceof InflateLimitError ? "limit" : String(err);
  }
  expect(limited).toBe("limit");
});

test("zip extraction supports stored/deflate and rejects unsafe archives", () => {
  const manifest = utf8Encode("{}");
  const repeatBytes = utf8Encode(REPEAT_TEXT);
  const zip = makeZip([
    { name: "manifest.json", content: manifest },
    { name: "data.txt", content: repeatBytes, method: 8, compressed: base64ToBytes(REPEAT_DEFLATE) },
  ]);
  const extracted = extractPluginZip(zip);
  expect(Object.keys(extracted.files).sort()).toEqual(["data.txt", "manifest.json"]);
  expect(utf8Decode(extracted.files["manifest.json"])).toBe("{}");
  expect(extracted.files["data.txt"]).toEqual(repeatBytes);

  const wrapped = extractPluginZip(
    makeZip([
      { name: "pkg/manifest.json", content: manifest },
      { name: "pkg/main.js", content: utf8Encode("export {}") },
    ]),
  );
  expect(Object.keys(wrapped.files).sort()).toEqual(["main.js", "manifest.json"]);

  expect(errorText(() => extractPluginZip(makeZip([{ name: "../evil.txt", content: manifest }])))).toContain("不能越出插件目录");
  expect(errorText(() => sanitizeEntryPath("/abs.txt"))).toContain("绝对路径");
  expect(errorText(() => extractPluginZip(makeZip([{ name: "a/b.txt", content: manifest }, { name: "a/b.txt", content: manifest }])))).toContain("重复条目");
  expect(errorText(() => extractPluginZip(makeZip([{ name: "a/readme.txt", content: manifest }])))).toContain("缺少 manifest.json");
  expect(errorText(() => extractPluginZip(makeZip([{ name: "link", content: manifest, externalAttrs: (0o120000 << 16) >>> 0 }])))).toContain("符号链接");
  expect(errorText(() => extractPluginZip(makeZip([{ name: "a.bin", content: manifest, method: 99 }])))).toContain("不支持的 zip 压缩方式");
  expect(errorText(() => extractPluginZip(makeZip([{ name: "a.txt", content: manifest, flags: 1 }])))).toContain("加密");
  expect(errorText(() => extractPluginZip(new Uint8Array([1, 2, 3])))).toContain("zip 文件过短");
  expect(MAX_ZIP_FILES).toBe(200);
});

test("package digest excludes signature.json and is deterministic", async () => {
  const files: Record<string, Uint8Array> = {
    "b.txt": utf8Encode("B"),
    "a.txt": utf8Encode("A"),
    "signature.json": utf8Encode("{}"),
  };
  const d1 = await packageDigest(files);
  const d2 = await packageDigest({ "a.txt": utf8Encode("A"), "b.txt": utf8Encode("B") });
  expect(encodeHex(d1)).toBe(encodeHex(d2));
  expect(d1.length).toBe(32);
  const changed = await packageDigest({ "a.txt": utf8Encode("AA"), "b.txt": utf8Encode("B") });
  expect(encodeHex(changed)).not.toBe(encodeHex(d1));
});

test("Ed25519 signature verification accepts trusted packages and rejects tampering", async () => {
  // RFC 8032 测试向量 1：空消息
  expect(
    await verifyEd25519(
      "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
      new Uint8Array(0),
      "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
    ),
  ).toBe(true);
  expect(
    await verifyEd25519(
      "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
      utf8Encode("tampered"),
      "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
    ),
  ).toBe(false);

  expect(normalizePublicKey("0xD75A980182B10AB7D54BFED3C964073A0EE172F3DAA62325AF021A68F707511A")).toBe(
    "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
  );
  expect(errorText(() => normalizePublicKey("abcd"))).toContain("长度无效");
  expect(errorText(() => parseSignatureFile("{oops"))).toContain("signature.json 格式无效");
  expect(errorText(() => parseSignatureFile(JSON.stringify({ algorithm: "rsa", publicKey: "a", signature: "b" })))).toContain("不支持的插件签名算法");

  const kp: any = await crypto.subtle.generateKey({ name: "Ed25519" } as any, true, ["sign", "verify"]);
  const publicBytes = new Uint8Array(await crypto.subtle.exportKey("raw", kp.publicKey));
  const publicHex = encodeHex(publicBytes);
  const files: Record<string, Uint8Array> = {
    "manifest.json": utf8Encode(JSON.stringify({ id: "com.example.signed", name: "签名插件", version: "1.0.0" })),
    "main.js": utf8Encode("export default {}"),
  };
  const digest = await packageDigest(files);
  const digestCopy = digest.slice();
  const signature = new Uint8Array(
    await crypto.subtle.sign({ name: "Ed25519" } as any, kp.privateKey, digestCopy.buffer as ArrayBuffer),
  );
  const sigFile = utf8Encode(
    JSON.stringify({ algorithm: "ed25519", keyId: "publisher", publicKey: publicHex, signature: encodeHex(signature) }),
  );
  const signedFiles = { ...files, "signature.json": sigFile };
  const status: PluginSignature = await verifyPackageSignature(signedFiles, [publicHex], true);
  expect(status.state).toBe("trusted");
  expect(status.publicKey).toBe(publicHex);
  expect(status.keyId).toBe("publisher");

  const untrusted = await asyncErrorText(() => verifyPackageSignature(signedFiles, [], true));
  expect(untrusted).toContain("不在宿主受信列表");
  const tampered = await asyncErrorText(() =>
    verifyPackageSignature({ ...signedFiles, "main.js": utf8Encode("export default { hacked: true }") }, [publicHex], true),
  );
  expect(tampered).toContain("签名校验失败");
  const unsignedStatus = await verifyPackageSignature(files, [publicHex], false);
  expect(unsignedStatus.state).toBe("unsigned");
  const unsignedRequired = await asyncErrorText(() => verifyPackageSignature(files, [publicHex], true));
  expect(unsignedRequired).toContain("插件包未签名");
});

test("LX .js import extracts header metadata and wraps quickjs manifest", async () => {
  const source = utf8Encode(
    "/*\n * @name 我的洛雪音源\n * @version v1.2\n * @author 测试作者\n * @description ignored\n */\nexport default { sources: {} };",
  );
  const result = await buildLxScriptPlugin(source, "script.js");
  expect(result.manifest.runtime).toBe("quickjs");
  expect(result.manifest.entry).toBe("main.js");
  expect(result.manifest.id.startsWith("lx.")).toBe(true);
  expect(result.manifest.id.length).toBe(19);
  expect(result.manifest.name).toBe("我的洛雪音源");
  expect(result.manifest.version).toBe("1.2.0");
  expect(result.manifest.author).toBe("测试作者");
  expect(result.manifest.description).toBe("洛雪音乐自定义源（兼容导入）");
  expect(result.manifest.compatibility.lx).toBe(true);
  expect(result.manifest.permissions).toEqual(["audio.music", "audio.audiobook", "network.http"]);
  expect(result.files["main.js"]).toBe(bytesToBase64(source));
  expect(JSON.parse(utf8Decode(base64ToBytes(result.files["manifest.json"]))).id).toBe(result.manifest.id);

  const again = await buildLxScriptPlugin(source, "other.js");
  expect(again.manifest.id).toBe(result.manifest.id);

  const bare = await buildLxScriptPlugin(utf8Encode("console.log('no header')"), "很长的脚本名称".repeat(10));
  expect(bare.manifest.name.length).toBeLessThanOrEqual(40);
  expect(bare.manifest.version).toBe("1.0.0");
  expect(bare.manifest.author).toBe("社区");
  expect(bare.manifest.id).not.toBe(result.manifest.id);

  const badUtf8 = await asyncErrorText(() => buildLxScriptPlugin(new Uint8Array([0xff, 0xfe, 0x00]), "bad.js"));
  expect(badUtf8).toContain("UTF-8");
  const tooLarge = await asyncErrorText(() => buildLxScriptPlugin(new Uint8Array(4 * 1024 * 1024 + 1), "big.js"));
  expect(tooLarge).toContain("4 MB");
});
