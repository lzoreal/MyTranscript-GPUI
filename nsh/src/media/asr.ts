// 本地 ASR 适配：默认走 nshm `MediaAsr`（本机 Python 3.10 + faster-whisper 后台作业），
// 也可注入自定义后端。没有模型/引擎时返回 `engine_unavailable` 并保留原因，绝不伪造识别结果。

import { MediaAsr } from "myt-core";
import { bytesToBase64 } from "../plugins/base64";
import { androidAsrBackend as hostAndroidAsrBackend, androidHostMediaActive } from "./android";
import {
  buildTimedWords,
  docFromLines,
  estimateLineEnd,
  type Doc,
} from "../transcript/document";
import { errorText, fail, fromRawFailure, type MediaErr } from "./types";

export const DEFAULT_MODEL = "small.en";
export const DEFAULT_LANGUAGE = "en";
export const DEFAULT_POLL_MS = 200;

export interface AsrInput {
  bytes: Uint8Array;
  fileName?: string;
}

export interface AsrSegment {
  t: number;
  end: number;
  text: string;
}

export interface AsrEngineStatus {
  ok: boolean;
  backend: string;
  python: string;
  version: string;
  reason?: string;
  platform: string;
}

export interface AsrStartRequest {
  bytes: Uint8Array;
  fileName: string;
  model: string;
  language: string;
  maxSecs: number;
}

export type AsrStartOutcome = { ok: true; jobId: string } | MediaErr;

export type AsrJobStateName = "running" | "done" | "error" | "cancelled" | "unknown";

export interface AsrJobState {
  jobId: string;
  state: AsrJobStateName;
  phase: string;
  pct: number;
  atSecs: number;
  durationSecs: number;
  segments: AsrSegment[];
  error?: { code: string; message: string };
  model: string;
  language: string;
}

/** 可注入的 ASR 后端接口（测试/平台原生桥接实现）。 */
export interface AsrBackend {
  readonly label: string;
  detect(): Promise<AsrEngineStatus>;
  start(req: AsrStartRequest): Promise<AsrStartOutcome>;
  poll(jobId: string): Promise<AsrJobState>;
  cancel(jobId: string): Promise<boolean>;
}

function normalizeJobState(raw: ReturnType<typeof MediaAsr.pollTranscribe>): AsrJobState {
  const stateName = (raw.state || "unknown") as AsrJobStateName;
  const known = ["running", "done", "error", "cancelled", "unknown"].includes(stateName)
    ? stateName
    : "unknown";
  const hasError = raw.errorCode && raw.errorCode.trim().length > 0;
  return {
    jobId: raw.jobId,
    state: known as AsrJobStateName,
    phase: raw.phase,
    pct: raw.pct,
    atSecs: raw.atSecs,
    durationSecs: raw.durationSecs,
    segments: raw.segments.map((s) => ({ t: s.t, end: s.end, text: s.text })),
    error: hasError ? { code: raw.errorCode, message: raw.error || "转写失败" } : undefined,
    model: raw.model,
    language: raw.language,
  };
}

export const nativeAsrBackend: AsrBackend = {
  label: "native:myt-core",
  async detect() {
    try {
      const raw = MediaAsr.detect();
      return {
        ok: raw.ok,
        backend: raw.backend || "faster-whisper",
        python: raw.python,
        version: raw.version,
        reason: raw.ok ? undefined : raw.reason || "本机没有可用的本地转写引擎",
        platform: raw.platform,
      };
    } catch (e) {
      return {
        ok: false,
        backend: "faster-whisper",
        python: "",
        version: "",
        reason: `原生 ASR 模块不可用：${errorText(e)}`,
        platform: "unknown",
      };
    }
  },
  async start(req) {
    try {
      const raw = MediaAsr.startTranscribeBase64(
        bytesToBase64(req.bytes),
        req.fileName,
        req.model,
        req.language,
        req.maxSecs,
      );
      if (!raw.ok) {
        return fromRawFailure(raw.errorCode, raw.error, "engine_unavailable", "无法启动转写");
      }
      return { ok: true, jobId: raw.jobId };
    } catch (e) {
      return fail("capability_unavailable", `原生 ASR 模块不可用：${errorText(e)}`);
    }
  },
  async poll(jobId) {
    try {
      return normalizeJobState(MediaAsr.pollTranscribe(jobId));
    } catch (e) {
      return {
        jobId,
        state: "error",
        phase: "error",
        pct: 0,
        atSecs: 0,
        durationSecs: 0,
        segments: [],
        error: { code: "capability_unavailable", message: `原生 ASR 模块不可用：${errorText(e)}` },
        model: "",
        language: "",
      };
    }
  },
  async cancel(jobId) {
    try {
      return MediaAsr.cancelTranscribe(jobId);
    } catch {
      return false;
    }
  },
};

let activeAsrBackend: AsrBackend = nativeAsrBackend;

/** 未显式注入后端时，Android + 宿主桥可用则自动切换到宿主语音识别后端。 */
function effectiveAsrBackend(): AsrBackend {
  return activeAsrBackend === nativeAsrBackend && androidHostMediaActive()
    ? hostAndroidAsrBackend
    : activeAsrBackend;
}

/** 注入自定义 ASR 后端（传 `null` 恢复原生实现）。 */
export function setAsrBackend(backend: AsrBackend | null): void {
  activeAsrBackend = backend ?? nativeAsrBackend;
}

export function getAsrBackend(): AsrBackend {
  return effectiveAsrBackend();
}

/** 检测本机 ASR 引擎是否可用（失败也返回结构化状态，不抛异常）。 */
export async function detectAsrEngine(backend?: AsrBackend): Promise<AsrEngineStatus> {
  const b = backend ?? effectiveAsrBackend();
  try {
    return await b.detect();
  } catch (e) {
    return {
      ok: false,
      backend: "faster-whisper",
      python: "",
      version: "",
      reason: `检测转写引擎失败：${errorText(e)}`,
      platform: "unknown",
    };
  }
}

export interface AsrJobHandle {
  ok: true;
  jobId: string;
  poll(): Promise<AsrJobState>;
  cancel(): Promise<boolean>;
}

export type AsrJobStartResult = AsrJobHandle | MediaErr;

export interface StartTranscriptionOptions {
  model?: string;
  language?: string;
  maxSecs?: number;
}

/** 只启动转写作业并返回句柄（供需要自行轮询/取消的调用方使用）。 */
export async function startAsrJob(
  input: AsrInput,
  options: StartTranscriptionOptions = {},
  backend?: AsrBackend,
): Promise<AsrJobStartResult> {
  const b = backend ?? effectiveAsrBackend();
  if (!input.bytes || input.bytes.length === 0) {
    return fail("invalid_input", "没有可转写的音频数据");
  }
  const model = options.model?.trim() || DEFAULT_MODEL;
  const language = options.language?.trim() || DEFAULT_LANGUAGE;
  const maxSecs = options.maxSecs && options.maxSecs > 0 ? options.maxSecs : 0;
  const started = await b.start({
    bytes: input.bytes,
    fileName: input.fileName || "audio",
    model,
    language,
    maxSecs,
  });
  if (!started.ok) return started;
  return {
    ok: true,
    jobId: started.jobId,
    poll: () => b.poll(started.jobId),
    cancel: () => b.cancel(started.jobId),
  };
}

export interface TranscribeProgress {
  state: AsrJobStateName;
  phase: string;
  pct: number;
  atSecs: number;
  durationSecs: number;
}

export interface TranscribeCallbacks {
  onProgress?: (progress: TranscribeProgress) => void;
  pollMs?: number;
  shouldCancel?: () => boolean;
}

export interface TranscriptionSuccess {
  ok: true;
  segments: AsrSegment[];
  text: string;
  durationSecs: number;
  model: string;
  language: string;
}

export interface TranscriptionFailure {
  ok: false;
  code: string;
  error: string;
  cancelled: boolean;
  segments: AsrSegment[];
  text: string;
  durationSecs: number;
  model: string;
  language: string;
}

export type TranscriptionResult = TranscriptionSuccess | TranscriptionFailure;

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function transcriptionFailure(
  code: string,
  error: string,
  model: string,
  language: string,
  cancelled = false,
  durationSecs = 0,
): TranscriptionFailure {
  return { ok: false, code, error, cancelled, segments: [], text: "", durationSecs, model, language };
}

/**
 * 完整转写流程：检测引擎 -> 启动后台作业 -> 轮询直到完成/失败/取消。
 * 每一步失败都返回结构化结果；取消通过 `callbacks.shouldCancel` 轮询触发。
 */
export async function transcribeAudio(
  input: AsrInput,
  options: StartTranscriptionOptions = {},
  callbacks: TranscribeCallbacks = {},
  backend?: AsrBackend,
): Promise<TranscriptionResult> {
  const b = backend ?? effectiveAsrBackend();
  const model = options.model?.trim() || DEFAULT_MODEL;
  const language = options.language?.trim() || DEFAULT_LANGUAGE;
  if (!input.bytes || input.bytes.length === 0) {
    return transcriptionFailure("invalid_input", "没有可转写的音频数据", model, language);
  }
  const engine = await detectAsrEngine(b);
  if (!engine.ok) {
    return transcriptionFailure(
      "engine_unavailable",
      engine.reason || "本机没有可用的本地转写引擎",
      model,
      language,
    );
  }
  const started = await startAsrJob(input, options, b);
  if (!started.ok) {
    return transcriptionFailure(started.error.code, started.error.message, model, language);
  }
  const pollMs = callbacks.pollMs === undefined ? DEFAULT_POLL_MS : Math.max(0, callbacks.pollMs);
  let lastKey = "";
  for (;;) {
    if (callbacks.shouldCancel?.()) {
      await started.cancel();
      return transcriptionFailure("cancelled", "已取消转写", model, language, true);
    }
    const snap = await started.poll();
    const progress: TranscribeProgress = {
      state: snap.state,
      phase: snap.phase,
      pct: snap.pct,
      atSecs: snap.atSecs,
      durationSecs: snap.durationSecs,
    };
    const key = `${snap.state}|${snap.phase}|${Math.round(snap.pct * 10)}|${Math.round(snap.atSecs * 10)}|${snap.segments.length}`;
    if (key !== lastKey) {
      lastKey = key;
      callbacks.onProgress?.(progress);
    }
    if (snap.state === "done") {
      const text = snap.segments.map((s) => s.text).join(" ").trim();
      return {
        ok: true,
        segments: snap.segments,
        text,
        durationSecs: snap.durationSecs,
        model: snap.model || model,
        language: snap.language || language,
      };
    }
    if (snap.state === "cancelled") {
      return transcriptionFailure(
        "cancelled",
        snap.error?.message || "已取消转写",
        snap.model || model,
        snap.language || language,
        true,
        snap.durationSecs,
      );
    }
    if (snap.state === "error") {
      return transcriptionFailure(
        snap.error?.code || "transcription_failed",
        snap.error?.message || "转写失败",
        snap.model || model,
        snap.language || language,
        false,
        snap.durationSecs,
      );
    }
    if (snap.state === "unknown") {
      return transcriptionFailure(
        "job_not_found",
        snap.error?.message || "转写任务不存在或已过期",
        snap.model || model,
        snap.language || language,
      );
    }
    await sleep(pollMs);
  }
}

/** 主动取消指定转写作业；返回后端是否接受取消。 */
export async function cancelAsrJob(jobId: string, backend?: AsrBackend): Promise<boolean> {
  const b = backend ?? effectiveAsrBackend();
  try {
    return await b.cancel(jobId);
  } catch {
    return false;
  }
}

/** 把 ASR 分段转成播放器/字幕页使用的 `Doc`（时间轴与逐词时间戳按句内均分）。 */
export function segmentsToDoc(segments: AsrSegment[], durationSecs = 0): Doc {
  const lines = segments.map((s) => ({ time: s.t, text: s.text }));
  const base = docFromLines(lines, durationSecs);
  const cues = base.cues.map((cue, i) => {
    const seg = segments[i];
    const nextStart = i + 1 < segments.length ? segments[i + 1].t : null;
    const end =
      seg.end > seg.t
        ? seg.end
        : nextStart !== null && nextStart > seg.t
          ? nextStart
          : estimateLineEnd(seg.text, seg.t, null);
    return {
      ...cue,
      t: seg.t,
      end,
      en: seg.text,
      zh: null,
      words: buildTimedWords(seg.text, seg.t, end),
    };
  });
  const audioSecs =
    durationSecs > 0 ? durationSecs : cues.reduce((m, c) => Math.max(m, c.end), 0);
  return { ...base, cues, audio_secs: audioSecs };
}
