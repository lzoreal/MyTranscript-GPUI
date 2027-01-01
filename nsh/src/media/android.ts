// Android 原生媒体后端：通过宿主桥（MediaExtractor / MediaMetadataRetriever / MediaCodec）
// 实现视频探测、抽帧与音频分析/16k WAV 转换，不依赖 ffmpeg。
// 仅在 Android 且宿主桥可用时由 video.ts / audio.ts 自动启用；宿主缺失时回退到 myt-core 原生后端。

import { bytesToBase64 } from "../plugins/base64";
import { callAndroidHost, hostAvailable, isAndroid } from "../platform/android";
import type {
  AsrBackend,
  AsrEngineStatus,
  AsrJobState,
  AsrJobStateName,
  AsrStartOutcome,
  AsrStartRequest,
} from "./asr";
import type { AudioAnalysis, AudioAnalysisSuccess, AudioBackend, Wav16kResult, Wav16kSuccess } from "./audio";
import { fail, fromRawFailure, type MediaInput } from "./types";
import type {
  FfmpegStatus,
  FrameExtractionResult,
  FrameExtractionSuccess,
  MediaProbeResult,
  MediaProbeSuccess,
  MediaStreamInfo,
  VideoBackend,
} from "./video";

const PROBE_TIMEOUT_MS = 30_000;
const FRAME_TIMEOUT_MS = 30_000;
const ANALYZE_TIMEOUT_MS = 120_000;
const WAV_TIMEOUT_MS = 120_000;

/** Android 且宿主桥可用时使用原生媒体后端。 */
export function androidHostMediaActive(): boolean {
  return isAndroid() && hostAvailable();
}

function num(value: unknown, fallback = 0): number {
  return typeof value === "number" && Number.isFinite(value) ? value : fallback;
}

function str(value: unknown, fallback = ""): string {
  return typeof value === "string" ? value : fallback;
}

type HostMediaPayload = Record<string, string>;

/** 把 MediaInput 编码成宿主桥参数（base64 / path / content:// uri）。 */
function hostMediaPayload(input: MediaInput): HostMediaPayload | null {
  if (input.kind === "file") {
    const path = (input.path ?? "").trim();
    if (!path) return null;
    return path.startsWith("content://") ? { uri: path } : { path };
  }
  if (input.kind === "bytes") {
    if (!input.bytes || input.bytes.length === 0) return null;
    return { base64: bytesToBase64(input.bytes), name: input.fileName ?? "" };
  }
  if (!input.base64 || !input.base64.trim()) return null;
  return { base64: input.base64, name: input.fileName ?? "" };
}

function bridgeUnavailable<T extends object>(message: string) {
  return fromRawFailure<T>("capability_unavailable", message, "capability_unavailable", message);
}

interface RawProbe {
  ok?: boolean;
  errorCode?: string;
  error?: string;
  format?: string;
  container?: string;
  mime?: string;
  durationSecs?: number;
  sizeBytes?: number;
  streams?: Array<Record<string, unknown>>;
}

export const androidVideoBackend: VideoBackend = {
  label: "android:host-media",
  async probe(input, hint): Promise<MediaProbeResult> {
    const payload = hostMediaPayload(input);
    if (!payload) {
      return fromRawFailure<MediaProbeSuccess>("invalid_input", "媒体输入为空", "probe_failed", "媒体探测失败");
    }
    const raw = await callAndroidHost<RawProbe>(
      "myt.android.media.probe",
      { ...payload, name: str(payload.name) || hint || "" },
      PROBE_TIMEOUT_MS,
    );
    if (!raw) return bridgeUnavailable<MediaProbeSuccess>("Android 媒体宿主桥不可用（probe）");
    if (raw.ok !== true) {
      return fromRawFailure<MediaProbeSuccess>(raw.errorCode, raw.error, "probe_failed", "媒体探测失败");
    }
    const streams: MediaStreamInfo[] = Array.isArray(raw.streams)
      ? raw.streams.map((s) => ({
          kind: str(s.kind),
          codec: str(s.codec),
          durationSecs: num(s.durationSecs),
          width: num(s.width),
          height: num(s.height),
          sampleRate: num(s.sampleRate),
          channels: num(s.channels),
          bitDepth: num(s.bitDepth),
          bitrateKbps: num(s.bitrateKbps),
        }))
      : [];
    const format = str(raw.format) || str(raw.container);
    return {
      ok: true,
      format,
      container: str(raw.container) || format,
      mime: str(raw.mime),
      durationSecs: num(raw.durationSecs),
      sizeBytes: num(raw.sizeBytes),
      streams,
    };
  },
  async extractFrame(input, timeSecs, maxWidth): Promise<FrameExtractionResult> {
    const payload = hostMediaPayload(input);
    if (!payload) {
      return fromRawFailure<FrameExtractionSuccess>("invalid_input", "媒体输入为空", "ffmpeg_failed", "视频抽帧失败");
    }
    const raw = await callAndroidHost<RawFrame>(
      "myt.android.media.frame",
      { ...payload, timeSecs, maxWidth },
      FRAME_TIMEOUT_MS,
    );
    if (!raw) return bridgeUnavailable<FrameExtractionSuccess>("Android 媒体宿主桥不可用（frame）");
    if (raw.ok !== true) {
      return fromRawFailure<FrameExtractionSuccess>(raw.errorCode, raw.error, "ffmpeg_failed", "视频抽帧失败");
    }
    const base64 = str(raw.base64);
    if (!base64) {
      return fromRawFailure<FrameExtractionSuccess>("ffmpeg_failed", "Android 抽帧返回空数据", "ffmpeg_failed", "视频抽帧失败");
    }
    const mime = str(raw.mime) || "image/jpeg";
    return {
      ok: true,
      base64,
      dataUrl: `data:${mime};base64,${base64}`,
      mime,
      width: num(raw.width),
      height: num(raw.height),
      timeSecs: num(raw.timeSecs, timeSecs),
      bytes: num(raw.bytes, base64.length),
    };
  },
  async ffmpeg(): Promise<FfmpegStatus> {
    // 该后端不走 ffmpeg：status 端点用于确认宿主桥是否在线。
    const status = await callAndroidHost<{ ok?: boolean; backend?: string }>("myt.android.media.status", {}, 2500);
    if (!status?.ok) {
      return {
        available: false,
        path: "",
        version: "",
        error: "Android 媒体宿主桥不可用",
        backend: "android-media",
        nativeExtraction: false,
      };
    }
    return {
      available: false,
      path: "",
      version: "",
      error: "Android 后端不使用 ffmpeg：探测/抽帧/音频解码走系统 MediaExtractor/MediaMetadataRetriever/MediaCodec",
      backend: str(status.backend) || "android-media",
      nativeExtraction: true,
    };
  },
};

interface RawFrame {
  ok?: boolean;
  errorCode?: string;
  error?: string;
  base64?: string;
  mime?: string;
  width?: number;
  height?: number;
  timeSecs?: number;
  bytes?: number;
}

interface RawAudioAnalysis {
  ok?: boolean;
  errorCode?: string;
  error?: string;
  format?: string;
  sampleRate?: number;
  channels?: number;
  bucketMs?: number;
  durationSecs?: number;
  peaks?: unknown;
  peak?: number;
  rmsMean?: number;
  silences?: Array<{ start?: number; end?: number }>;
}

interface RawWav {
  ok?: boolean;
  errorCode?: string;
  error?: string;
  base64?: string;
  outputPath?: string;
  sampleRate?: number;
  channels?: number;
  samples?: number;
  durationSecs?: number;
  peak?: number;
  usedFfmpeg?: boolean;
}

export const androidAudioBackend: AudioBackend = {
  label: "android:host-media",
  async analyze(input, bucketMs): Promise<AudioAnalysis> {
    const payload = hostMediaPayload(input);
    if (!payload) {
      return fromRawFailure<AudioAnalysisSuccess>("invalid_input", "音频输入为空", "audio_failed", "音频分析失败");
    }
    const raw = await callAndroidHost<RawAudioAnalysis>(
      "myt.android.media.analyze",
      { ...payload, bucketMs },
      ANALYZE_TIMEOUT_MS,
    );
    if (!raw) return bridgeUnavailable<AudioAnalysisSuccess>("Android 媒体宿主桥不可用（analyze）");
    if (raw.ok !== true) {
      return fromRawFailure<AudioAnalysisSuccess>(raw.errorCode, raw.error, "audio_failed", "音频分析失败");
    }
    if (!Array.isArray(raw.peaks) || raw.peaks.length === 0) {
      return fromRawFailure<AudioAnalysisSuccess>("audio_failed", "Android 音频分析没有返回波形数据", "audio_failed", "音频分析失败");
    }
    const peaks = raw.peaks.map((p) => num(p));
    return {
      ok: true,
      format: str(raw.format),
      sampleRate: num(raw.sampleRate),
      channels: num(raw.channels, 1),
      bucketMs: num(raw.bucketMs, bucketMs),
      durationSecs: num(raw.durationSecs),
      peaks,
      peak: num(raw.peak),
      rmsMean: num(raw.rmsMean),
      silences: Array.isArray(raw.silences)
        ? raw.silences.map((s) => ({ start: num(s.start), end: num(s.end) }))
        : [],
    };
  },
  async toWav16k(input, outputPath): Promise<Wav16kResult> {
    const payload = hostMediaPayload(input);
    if (!payload) {
      return fromRawFailure<Wav16kSuccess>("invalid_input", "音频输入为空", "decode_failed", "WAV 转换失败");
    }
    const raw = await callAndroidHost<RawWav>(
      "myt.android.media.wav16k",
      { ...payload, outputPath: outputPath ?? "" },
      WAV_TIMEOUT_MS,
    );
    if (!raw) return bridgeUnavailable<Wav16kSuccess>("Android 媒体宿主桥不可用（wav16k）");
    if (raw.ok !== true) {
      return fromRawFailure<Wav16kSuccess>(raw.errorCode, raw.error, "decode_failed", "WAV 转换失败");
    }
    const base64 = str(raw.base64);
    const path = str(raw.outputPath);
    if (!base64 && !path) {
      return fromRawFailure<Wav16kSuccess>("decode_failed", "Android 转换没有返回 WAV 数据", "decode_failed", "WAV 转换失败");
    }
    return {
      ok: true,
      base64: base64 || undefined,
      outputPath: path || undefined,
      sampleRate: num(raw.sampleRate, 16000),
      channels: num(raw.channels, 1),
      samples: num(raw.samples),
      durationSecs: num(raw.durationSecs),
      peak: num(raw.peak),
      usedFfmpeg: false,
    };
  },
};

interface RawAsrStatus {
  ok?: boolean;
  backend?: string;
  version?: string;
  reason?: string;
}

interface RawAsrStart {
  ok?: boolean;
  jobId?: string;
  errorCode?: string;
  error?: string;
}

interface RawAsrJob {
  jobId?: string;
  state?: string;
  phase?: string;
  pct?: number;
  atSecs?: number;
  durationSecs?: number;
  segments?: Array<{ t?: number; end?: number; text?: string }>;
  errorCode?: string;
  error?: string;
  model?: string;
  language?: string;
}

const ASR_STATES: AsrJobStateName[] = ["running", "done", "error", "cancelled", "unknown"];

export const androidAsrBackend: AsrBackend = {
  label: "android:host-asr",
  async detect(): Promise<AsrEngineStatus> {
    const raw = await callAndroidHost<RawAsrStatus>("myt.android.asr.status", {}, 5000);
    if (!raw) {
      return {
        ok: false,
        backend: "android-speech",
        python: "",
        version: "",
        reason: "Android ASR 宿主桥不可用",
        platform: "android",
      };
    }
    const ok = raw.ok === true;
    return {
      ok,
      backend: str(raw.backend, "android-speech"),
      python: "",
      version: str(raw.version),
      reason: ok ? undefined : str(raw.reason, "Android 没有可用的本地语音识别引擎"),
      platform: "android",
    };
  },
  async start(req: AsrStartRequest): Promise<AsrStartOutcome> {
    const raw = await callAndroidHost<RawAsrStart>(
      "myt.android.asr.start",
      {
        base64: bytesToBase64(req.bytes),
        name: req.fileName,
        model: req.model,
        language: req.language,
        maxSecs: req.maxSecs,
      },
      30_000,
    );
    if (!raw) return fail("capability_unavailable", "Android ASR 宿主桥不可用（start）");
    if (raw.ok !== true || !raw.jobId) {
      return fromRawFailure(raw.errorCode, raw.error, "engine_unavailable", "无法启动转写");
    }
    return { ok: true, jobId: raw.jobId };
  },
  async poll(jobId: string): Promise<AsrJobState> {
    const raw = await callAndroidHost<RawAsrJob>("myt.android.asr.poll", { jobId }, 5000);
    if (!raw) {
      return {
        jobId,
        state: "error",
        phase: "error",
        pct: 0,
        atSecs: 0,
        durationSecs: 0,
        segments: [],
        error: { code: "capability_unavailable", message: "Android ASR 宿主桥不可用（poll）" },
        model: "",
        language: "",
      };
    }
    const rawState = str(raw.state, "unknown");
    const state = ASR_STATES.includes(rawState as AsrJobStateName)
      ? (rawState as AsrJobStateName)
      : "unknown";
    const errorCode = str(raw.errorCode);
    return {
      jobId: str(raw.jobId, jobId),
      state,
      phase: str(raw.phase, state),
      pct: num(raw.pct),
      atSecs: num(raw.atSecs),
      durationSecs: num(raw.durationSecs),
      segments: Array.isArray(raw.segments)
        ? raw.segments.map((s) => ({ t: num(s.t), end: num(s.end), text: str(s.text) }))
        : [],
      error: errorCode ? { code: errorCode, message: str(raw.error) || "转写失败" } : undefined,
      model: str(raw.model),
      language: str(raw.language),
    };
  },
  async cancel(jobId: string): Promise<boolean> {
    const raw = await callAndroidHost<{ ok?: boolean; cancelled?: boolean }>(
      "myt.android.asr.cancel",
      { jobId },
      4000,
    );
    return raw?.cancelled === true;
  },
};
