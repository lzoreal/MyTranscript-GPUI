// 音频图/波形/采样模块：默认走 nshm `MediaAudio`（Rust + symphonia），
// 也可注入平台后端；保留纯 TS 的 PCM16 波形计算供实时采样/无原生环境降级使用。

import { MediaAudio } from "myt-core";
import { bytesToBase64 } from "../plugins/base64";
import { androidAudioBackend as hostAndroidAudioBackend, androidHostMediaActive } from "./android";
import {
  clampBucketMs,
  errorText,
  fail,
  fromRawFailure,
  type MediaErr,
  type MediaInput,
} from "./types";

export const DEFAULT_BUCKET_MS = 50;
export const SILENT_RMS = 0.0056;
export const SILENT_MIN_SECS = 1.2;
export const TARGET_SAMPLE_RATE = 16000;

export interface AudioSilence {
  start: number;
  end: number;
}

export interface WaveformData {
  durationSecs: number;
  bucketMs: number;
  peaks: number[];
  peak: number;
  rmsMean: number;
  silences: AudioSilence[];
}

export interface AudioAnalysisSuccess extends WaveformData {
  ok: true;
  format: string;
  sampleRate: number;
  channels: number;
}

export type AudioAnalysis = AudioAnalysisSuccess | MediaErr;

export interface Wav16kSuccess {
  ok: true;
  base64?: string;
  outputPath?: string;
  sampleRate: number;
  channels: number;
  samples: number;
  durationSecs: number;
  peak: number;
  usedFfmpeg: boolean;
}

export type Wav16kResult = Wav16kSuccess | MediaErr;

/** 可注入的音频后端接口（测试/平台原生桥接实现）。 */
export interface AudioBackend {
  readonly label: string;
  analyze(input: MediaInput, bucketMs: number): Promise<AudioAnalysis>;
  toWav16k(input: MediaInput, outputPath?: string): Promise<Wav16kResult>;
}

export const nativeAudioBackend: AudioBackend = {
  label: "native:myt-core",
  async analyze(input, bucketMs) {
    try {
      const raw =
        input.kind === "file"
          ? MediaAudio.analyzeFile(input.path, bucketMs)
          : MediaAudio.analyzeBase64(
              input.kind === "bytes" ? bytesToBase64(input.bytes) : input.base64,
              bucketMs,
            );
      if (!raw.ok) {
        return fromRawFailure<AudioAnalysisSuccess>(raw.errorCode, raw.error, "audio_failed", "音频分析失败");
      }
      return {
        ok: true,
        format: raw.format,
        sampleRate: raw.sampleRate,
        channels: raw.channels,
        bucketMs: raw.bucketMs,
        durationSecs: raw.durationSecs,
        peaks: raw.peaks.slice(),
        peak: raw.peak,
        rmsMean: raw.rmsMean,
        silences: raw.silences.map((s) => ({ start: s.start, end: s.end })),
      };
    } catch (e) {
      return fail<AudioAnalysisSuccess>("capability_unavailable", `原生音频模块不可用：${errorText(e)}`);
    }
  },
  async toWav16k(input, outputPath) {
    try {
      const raw =
        input.kind === "file"
          ? MediaAudio.toWav16kFile(input.path, outputPath ?? "")
          : MediaAudio.toWav16kBase64(
              input.kind === "bytes" ? bytesToBase64(input.bytes) : input.base64,
              input.fileName ?? "",
            );
      if (!raw.ok) {
        return fromRawFailure<Wav16kSuccess>(raw.errorCode, raw.error, "decode_failed", "WAV 转换失败");
      }
      return {
        ok: true,
        base64: raw.base64 || undefined,
        outputPath: raw.outputPath || undefined,
        sampleRate: raw.sampleRate,
        channels: raw.channels,
        samples: raw.samples,
        durationSecs: raw.durationSecs,
        peak: raw.peak,
        usedFfmpeg: raw.usedFfmpeg,
      };
    } catch (e) {
      return fail<Wav16kSuccess>("capability_unavailable", `原生音频模块不可用：${errorText(e)}`);
    }
  },
};

let activeAudioBackend: AudioBackend = nativeAudioBackend;

/** 未显式注入后端时，Android + 宿主桥可用则自动切换到系统媒体后端。 */
function effectiveAudioBackend(): AudioBackend {
  return activeAudioBackend === nativeAudioBackend && androidHostMediaActive()
    ? hostAndroidAudioBackend
    : activeAudioBackend;
}

/** 注入自定义音频后端（传 `null` 恢复原生实现）。 */
export function setAudioBackend(backend: AudioBackend | null): void {
  activeAudioBackend = backend ?? nativeAudioBackend;
}

export function getAudioBackend(): AudioBackend {
  return effectiveAudioBackend();
}

/** 生成 RMS 包络上的静音区间（阈值 `< SILENT_RMS`，最短 `SILENT_MIN_SECS`）。 */
export function silencesFromPeaks(peaks: number[], stepSecs: number): AudioSilence[] {
  const step = Math.max(0.001, stepSecs);
  const out: AudioSilence[] = [];
  let runStart: number | null = null;
  for (let i = 0; i < peaks.length; i++) {
    if (peaks[i] < SILENT_RMS) {
      if (runStart === null) runStart = i;
    } else if (runStart !== null) {
      const a = runStart * step;
      const b = i * step;
      if (b - a >= SILENT_MIN_SECS) out.push({ start: a, end: b });
      runStart = null;
    }
  }
  if (runStart !== null) {
    const a = runStart * step;
    const b = peaks.length * step;
    if (b - a >= SILENT_MIN_SECS) out.push({ start: a, end: b });
  }
  return out;
}

/**
 * 纯 TS 的 PCM16 波形计算（输入为交错声道的有符号 16-bit 采样）。
 * 与 Rust `analyze_bytes` 同口径：按帧算跨声道 RMS，再按 `bucketMs` 求均方根。
 */
export function waveformFromPcm16(
  samples: ArrayLike<number>,
  sampleRate: number,
  channels: number,
  bucketMsNum = DEFAULT_BUCKET_MS,
): WaveformData {
  if (!Number.isFinite(sampleRate) || sampleRate <= 0) {
    throw new RangeError("sampleRate 必须大于 0");
  }
  if (!Number.isInteger(channels) || channels < 1) {
    throw new RangeError("channels 必须是正整数");
  }
  const bucketMs = clampBucketMs(bucketMsNum);
  const bucketFrames = Math.max(1, Math.round((sampleRate * bucketMs) / 1000));
  const totalFrames = Math.floor(samples.length / channels);
  const peaks: number[] = [];
  let acc = 0;
  let n = 0;
  let peak = 0;
  for (let i = 0; i < totalFrames; i++) {
    let sum = 0;
    const base = i * channels;
    for (let c = 0; c < channels; c++) {
      const v = samples[base + c] / 32768;
      sum += v * v;
    }
    const frameRms = Math.sqrt(sum / channels);
    if (frameRms > peak) peak = frameRms;
    acc += frameRms * frameRms;
    n++;
    if (n >= bucketFrames) {
      peaks.push(Math.sqrt(acc / n));
      acc = 0;
      n = 0;
    }
  }
  if (n > 0) peaks.push(Math.sqrt(acc / n));
  const rmsMean = peaks.length ? peaks.reduce((a, b) => a + b, 0) / peaks.length : 0;
  return {
    durationSecs: totalFrames / sampleRate,
    bucketMs,
    peaks,
    peak,
    rmsMean,
    silences: silencesFromPeaks(peaks, bucketMs / 1000),
  };
}

/** 与原桌面端 `audiograph::gain_at` 一致的响度均衡增益（0.25..2.0）。 */
export function loudnessGain(rmsAt: number): number {
  const r = Math.max(rmsAt, 1e-4);
  const g = Math.pow(0.125 / r, 0.6);
  return Math.min(2.0, Math.max(0.25, g));
}

/** 返回当前时间落入的静音区间结束点（用于自动跳静音），否则返回 `null`。 */
export function silenceEndAt(silences: AudioSilence[], secs: number): number | null {
  for (const s of silences) {
    if (secs >= s.start && secs < s.end) return s.end;
  }
  return null;
}

/** 分析音频输入（字节/base64/文件），返回波形、静音区间与基本参数。 */
export async function analyzeAudio(
  input: MediaInput,
  options: { bucketMs?: number } = {},
  backend?: AudioBackend,
): Promise<AudioAnalysis> {
  const b = backend ?? effectiveAudioBackend();
  const bucketMs = clampBucketMs(options.bucketMs);
  return b.analyze(input, bucketMs);
}

/** 把任意受支持音频转成 16 kHz 单声道 WAV（文件输入可指定 `outputPath`）。 */
export async function toWav16k(
  input: MediaInput,
  outputPath?: string,
  backend?: AudioBackend,
): Promise<Wav16kResult> {
  const b = backend ?? effectiveAudioBackend();
  return b.toWav16k(input, outputPath);
}
