// 视频/媒体探测与抽帧模块：默认走 nshm `MediaVideo`（纯 Rust 元数据解析 + 本机 ffmpeg 抽帧），
// 也可注入平台后端；没有 ffmpeg 时明确返回 `ffmpeg_unavailable`，不伪造画面。

import { MediaVideo } from "myt-core";
import { bytesToBase64 } from "../plugins/base64";
import { androidHostMediaActive, androidVideoBackend as hostAndroidVideoBackend } from "./android";
import {
  errorText,
  fail,
  fromRawFailure,
  type MediaErr,
  type MediaInput,
} from "./types";

export interface MediaStreamInfo {
  kind: string;
  codec: string;
  durationSecs: number;
  width: number;
  height: number;
  sampleRate: number;
  channels: number;
  bitDepth: number;
  bitrateKbps: number;
}

export interface MediaProbeSuccess {
  ok: true;
  format: string;
  container: string;
  mime: string;
  durationSecs: number;
  sizeBytes: number;
  streams: MediaStreamInfo[];
}

export type MediaProbeResult = MediaProbeSuccess | MediaErr;

export interface FrameExtractionSuccess {
  ok: true;
  base64: string;
  /** 可直接作为 nsh `Image` 的 data URI。 */
  dataUrl: string;
  mime: string;
  width: number;
  height: number;
  timeSecs: number;
  bytes: number;
}

export type FrameExtractionResult = FrameExtractionSuccess | MediaErr;

export interface FfmpegStatus {
  available: boolean;
  path: string;
  version: string;
  error?: string;
  /** 实际提供媒体能力的外部后端标识（如 `android-media`），原生 myt-core 时不填。 */
  backend?: string;
  /** 非 ffmpeg 的原生抽帧/探测是否可用（如 Android 系统媒体框架）。 */
  nativeExtraction?: boolean;
}

/** 可注入的视频后端接口（测试/平台原生桥接实现）。 */
export interface VideoBackend {
  readonly label: string;
  probe(input: MediaInput, bucketHint?: string): Promise<MediaProbeResult>;
  extractFrame(input: MediaInput, timeSecs: number, maxWidth: number): Promise<FrameExtractionResult>;
  ffmpeg(): Promise<FfmpegStatus>;
}

function normalizeProbe(raw: ReturnType<typeof MediaVideo.probeBase64>): MediaProbeResult {
  if (!raw.ok) {
    return fromRawFailure<MediaProbeSuccess>(
      raw.errorCode,
      raw.error,
      "probe_failed",
      "媒体探测失败",
    );
  }
  return {
    ok: true,
    format: raw.format,
    container: raw.container,
    mime: raw.mime,
    durationSecs: raw.durationSecs,
    sizeBytes: raw.sizeBytes,
    streams: raw.streams.map((s) => ({
      kind: s.kind,
      codec: s.codec,
      durationSecs: s.durationSecs,
      width: s.width,
      height: s.height,
      sampleRate: s.sampleRate,
      channels: s.channels,
      bitDepth: s.bitDepth,
      bitrateKbps: s.bitrateKbps,
    })),
  };
}

function normalizeFrame(raw: ReturnType<typeof MediaVideo.extractFrameBase64>): FrameExtractionResult {
  if (!raw.ok) {
    return fromRawFailure<FrameExtractionSuccess>(
      raw.errorCode,
      raw.error,
      "ffmpeg_failed",
      "视频抽帧失败",
    );
  }
  const mime = raw.mime || "image/jpeg";
  return {
    ok: true,
    base64: raw.base64,
    dataUrl: `data:${mime};base64,${raw.base64}`,
    mime,
    width: raw.width,
    height: raw.height,
    timeSecs: raw.timeSecs,
    bytes: raw.bytes,
  };
}

export const nativeVideoBackend: VideoBackend = {
  label: "native:myt-core",
  async probe(input, hint) {
    try {
      const raw =
        input.kind === "file"
          ? MediaVideo.probeFile(input.path)
          : MediaVideo.probeBase64(
              input.kind === "bytes" ? bytesToBase64(input.bytes) : input.base64,
              hint ?? input.fileName ?? "",
            );
      return normalizeProbe(raw);
    } catch (e) {
      return fail<MediaProbeSuccess>("capability_unavailable", `原生视频模块不可用：${errorText(e)}`);
    }
  },
  async extractFrame(input, timeSecs, maxWidth) {
    try {
      const raw =
        input.kind === "file"
          ? MediaVideo.extractFrameFile(input.path, timeSecs, maxWidth)
          : MediaVideo.extractFrameBase64(
              input.kind === "bytes" ? bytesToBase64(input.bytes) : input.base64,
              input.kind === "bytes" ? (input.fileName ?? "") : (input.fileName ?? ""),
              timeSecs,
              maxWidth,
            );
      return normalizeFrame(raw);
    } catch (e) {
      return fail<FrameExtractionSuccess>("capability_unavailable", `原生视频模块不可用：${errorText(e)}`);
    }
  },
  async ffmpeg() {
    try {
      const info = MediaVideo.ffmpegInfo();
      return {
        available: info.available,
        path: info.path,
        version: info.version,
        error: info.error || undefined,
      };
    } catch (e) {
      return { available: false, path: "", version: "", error: `原生视频模块不可用：${errorText(e)}` };
    }
  },
};

let activeVideoBackend: VideoBackend = nativeVideoBackend;

/** 未显式注入后端时，Android + 宿主桥可用则自动切换到系统媒体后端。 */
function effectiveVideoBackend(): VideoBackend {
  return activeVideoBackend === nativeVideoBackend && androidHostMediaActive()
    ? hostAndroidVideoBackend
    : activeVideoBackend;
}

/** 注入自定义视频后端（传 `null` 恢复原生实现）。 */
export function setVideoBackend(backend: VideoBackend | null): void {
  activeVideoBackend = backend ?? nativeVideoBackend;
}

export function getVideoBackend(): VideoBackend {
  return effectiveVideoBackend();
}

/** 探测媒体容器/时长/轨道元数据（音频容器同样可用）。 */
export async function probeMedia(
  input: MediaInput,
  hint?: string,
  backend?: VideoBackend,
): Promise<MediaProbeResult> {
  const b = backend ?? effectiveVideoBackend();
  return b.probe(input, hint);
}

/** 提取指定时间点的一帧 JPEG（需要 ffmpeg 或平台原生后端；默认 640 宽，保持比例）。 */
export async function extractVideoFrame(
  input: MediaInput,
  timeSecs: number,
  options: { maxWidth?: number } = {},
  backend?: VideoBackend,
): Promise<FrameExtractionResult> {
  if (!Number.isFinite(timeSecs) || timeSecs < 0) {
    return fail<FrameExtractionSuccess>("invalid_input", "抽帧时间必须是非负秒数");
  }
  const b = backend ?? effectiveVideoBackend();
  const maxWidth = options.maxWidth && options.maxWidth > 0 ? Math.min(4096, Math.round(options.maxWidth)) : 640;
  return b.extractFrame(input, timeSecs, maxWidth);
}

/** 查询当前后端的 ffmpeg 可用性；不可用时 `error` 说明原因。 */
export async function ffmpegStatus(backend?: VideoBackend): Promise<FfmpegStatus> {
  const b = backend ?? effectiveVideoBackend();
  return b.ffmpeg();
}

export function firstVideoStream(probe: MediaProbeSuccess): MediaStreamInfo | null {
  return probe.streams.find((s) => s.kind === "video") ?? null;
}

export function firstAudioStream(probe: MediaProbeSuccess): MediaStreamInfo | null {
  return probe.streams.find((s) => s.kind === "audio") ?? null;
}
