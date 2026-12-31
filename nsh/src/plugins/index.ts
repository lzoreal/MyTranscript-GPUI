// nsh 插件平台：协议、清单校验、权限、导入、注册表、运行时抽象与 provider 契约。

export * from "./types";
export * from "./version";
export * from "./permissions";
export * from "./declarative";
export * from "./manifest";
export * from "./builtin";
export { bytesToBase64, base64ToBytes } from "./base64";
export { extractPluginZip, sanitizeEntryPath } from "./zip";
export {
  encodeHex,
  normalizePublicKey,
  packageDigest,
  parseSignatureFile,
  verifyEd25519,
  verifyPackageSignature,
} from "./signature";
export { buildLxScriptPlugin } from "./lx";
