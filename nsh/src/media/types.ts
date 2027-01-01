// 媒体模块的公共类型：统一失败形状、输入形态与错误码说明。
// 所有失败都返回 `{ ok: false, error: { code, message } }`，不抛伪数据。

export interface MediaFailure {
  code: string;
  message: string;
}

export interface MediaOk {
  ok: true;
}

export interface MediaErr {
  ok: false;
  error: MediaFailure;
}

export type MediaResult<T = object> = (T & MediaOk) | MediaErr;

/** 媒体输入的三种形态：内存字节、base64、本地路径。 */
export type MediaInput =
  | { kind: "bytes"; bytes: Uint8Array; fileName?: string }
  | { kind: "base64"; base64: string; fileName?: string }
  | { kind: "file"; path: string };

export function failure(code: string, message: string): MediaFailure {
  return { code, message };
}

export function errorText(err: unknown): string {
  if (err instanceof Error) return err.message || String(err);
  return String(err ?? "未知错误");
}

export function fail<T extends object>(code: string, message: string): MediaResult<T> {
  return { ok: false, error: failure(code, message) };
}

export function fromRawFailure<T extends object>(
  errorCode: string | undefined,
  error: string | undefined,
  fallbackCode = "internal",
  fallbackMessage = "媒体操作失败",
): MediaResult<T> {
  return {
    ok: false,
    error: {
      code: errorCode && errorCode.trim() ? errorCode : fallbackCode,
      message: error && error.trim() ? error : fallbackMessage,
    },
  };
}

export function clampBucketMs(bucketMs: number | undefined): number {
  if (bucketMs === undefined || !Number.isFinite(bucketMs)) return 50;
  return Math.min(2000, Math.max(10, Math.round(bucketMs)));
}

export function base64Input(base64: string, fileName?: string): { kind: "base64"; base64: string; fileName?: string } {
  return { kind: "base64", base64, fileName };
}
