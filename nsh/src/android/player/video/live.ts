// Live / real-time subtitle session controller for AndroidLivePage.
// Reuses the real ASR engine probe + microphone permission bridge. The nsh runtime has no streaming
// audio capture (no PCM tap from playback or microphone), so when engine + permission are ready we
// honestly fall back to following the current track's transcript lines (labelled as 字幕跟随) or
// report the real runtime gap instead of faking recognition state.

import { Clipboard, signal } from "nsh";
import { playback, showToast, track, type Track } from "../../../store";
import { detectAsrEngine, type AsrEngineStatus } from "../../../media/asr";
import {
  permissionStatus,
  requestPermission,
  type AndroidPermissionState,
} from "../../../platform/android";
import { formatTime } from "../../../ui";

export interface AsrProbeState {
  phase: "idle" | "checking" | "done";
  status?: AsrEngineStatus;
}

export const asrProbe = signal<AsrProbeState>({ phase: "idle" });
let probeSeq = 0;

/** Drop any in-flight probe result (called when the live page unmounts). */
export function invalidateAsrProbe(): void {
  probeSeq++;
  // An invalidated in-flight probe never settles the signal; reset the transient "checking" phase
  // so the next visit restarts detection instead of staying stuck on "检测中…".
  if (asrProbe().phase === "checking") asrProbe.set({ phase: "idle" });
}

export async function refreshAsrProbe(): Promise<AsrEngineStatus> {
  const seq = ++probeSeq;
  asrProbe.set({ phase: "checking" });
  try {
    const status = await detectAsrEngine();
    if (seq === probeSeq) asrProbe.set({ phase: "done", status });
    return status;
  } catch (err) {
    const status: AsrEngineStatus = {
      ok: false,
      backend: "unknown",
      python: "",
      version: "",
      reason: `检测失败：${err instanceof Error ? err.message : String(err)}`,
      platform: "unknown",
    };
    if (seq === probeSeq) asrProbe.set({ phase: "done", status });
    return status;
  }
}

export function engineSummary(): { label: string; detail: string } {
  const probe = asrProbe();
  if (probe.phase === "idle") return { label: "未检测", detail: "点击重新检测以探测本机识别引擎" };
  if (probe.phase === "checking") return { label: "检测中…", detail: "正在探测本地转写引擎" };
  const st = probe.status;
  if (!st) return { label: "未检测", detail: "" };
  if (st.ok) {
    return {
      label: "本地引擎可用",
      detail: [st.backend, st.version, st.platform].filter(Boolean).join(" · "),
    };
  }
  return {
    label: "不可用",
    detail: [st.reason || "未检测到本地转写引擎", st.platform ? `平台 ${st.platform}` : ""].filter(Boolean).join(" · "),
  };
}

// ---------- microphone permission ----------

export type MicPermissionState = AndroidPermissionState | "unknown";

export const micPermission = signal<MicPermissionState>("unknown");

export async function refreshMicPermission(): Promise<MicPermissionState> {
  try {
    const st = await permissionStatus("microphone");
    micPermission.set(st);
    return st;
  } catch {
    micPermission.set("unavailable");
    return "unavailable";
  }
}

export async function requestMicPermission(): Promise<MicPermissionState> {
  micPermission.set("unknown");
  try {
    const st = await requestPermission("microphone");
    micPermission.set(st);
    return st;
  } catch {
    micPermission.set("denied");
    return "denied";
  }
}

export function micPermissionLabel(st: MicPermissionState): string {
  switch (st) {
    case "granted":
      return "已允许";
    case "denied":
      return "已拒绝";
    case "prompt":
      return "未授权";
    case "unavailable":
      return "不可用";
    default:
      return "请求中…";
  }
}

export function micPermissionDetail(st: MicPermissionState): string {
  switch (st) {
    case "granted":
      return "已允许应用访问麦克风";
    case "denied":
      return "需在系统设置中允许麦克风权限后重试";
    case "prompt":
      return "开始识别时请求系统授权";
    case "unavailable":
      return "仅 Android 宿主提供权限桥";
    default:
      return "正在读取权限状态";
  }
}

// ---------- session ----------

export type LiveSessionPhase = "off" | "starting" | "follow" | "error";

export interface LiveSessionState {
  phase: LiveSessionPhase;
  targetId?: string;
  error?: string;
  notice?: string;
  startedAt?: number;
}

export const liveSession = signal<LiveSessionState>({ phase: "off" });
let sessionSeq = 0;

export function effectiveLiveSession(t: Track | null): LiveSessionState {
  const s = liveSession();
  if (s.phase === "off") return s;
  if (s.targetId === undefined) {
    // Error raised with nothing playing ("还没有播放内容") belongs only to the no-track state.
    return t ? { phase: "off" } : s;
  }
  if (t?.id !== s.targetId) return { phase: "off" };
  return s;
}

export function stopLiveSession(): void {
  sessionSeq++;
  if (liveSession().phase !== "off") liveSession.set({ phase: "off" });
}

export async function startLiveSession(): Promise<void> {
  const cur = effectiveLiveSession(track());
  if (cur.phase === "starting" || cur.phase === "follow") return;
  const seq = ++sessionSeq;
  const t0 = track();
  liveSession.set({ phase: "starting", targetId: t0?.id, startedAt: Date.now() });

  const fail = (message: string): void => {
    if (seq !== sessionSeq) return;
    liveSession.set({ phase: "error", targetId: t0?.id, error: `实时识别不可用：${message}` });
    showToast("实时识别不可用");
  };

  const t = track();
  if (!t) {
    fail("还没有播放内容，先播放节目、电台或内置试听");
    return;
  }

  const status = await refreshAsrProbe();
  if (seq !== sessionSeq) return;
  if (!status.ok) {
    fail(status.reason || "本机没有可用的本地转写引擎");
    return;
  }

  let perm = await refreshMicPermission();
  if (seq !== sessionSeq) return;
  if (perm === "prompt") {
    perm = await requestMicPermission();
    if (seq !== sessionSeq) return;
  }
  if (perm === "denied") {
    fail("未授予麦克风权限，请在系统设置中允许后重试");
    return;
  }

  // The runtime exposes offline file ASR jobs only; no streaming audio tap exists yet.
  if (t.isLive) {
    fail("运行时未提供直播音频流采集，无法生成实时字幕");
    return;
  }
  const lines = t.transcript ?? [];
  if (lines.length > 0) {
    showToast("已开始字幕跟随");
    liveSession.set({
      phase: "follow",
      targetId: t.id,
      notice: "实时音频采集未接入，当前跟随文字稿字幕显示（非语音识别结果）",
      startedAt: Date.now(),
    });
    return;
  }
  fail("运行时未提供播放音频流或麦克风实时采集，无法生成实时字幕");
}

// ---------- views ----------

export function activeLine(t: Track): { time: number; speaker: string; text: string } | null {
  const lines = t.transcript ?? [];
  if (lines.length === 0) return null;
  const current = playback().current;
  let idx = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].time <= current + 0.05) idx = i;
    else break;
  }
  return lines[idx];
}

export interface LiveStatusView {
  text: string;
  tone: "accent" | "danger" | "muted";
}

export function liveStatusView(t: Track | null): LiveStatusView {
  const sess = effectiveLiveSession(t);
  if (sess.phase === "starting") return { text: "正在启动实时识别…", tone: "muted" };
  if (sess.phase === "error") return { text: "实时识别不可用", tone: "danger" };
  if (sess.phase === "follow") {
    const st = playback().status;
    if (st === "ended") return { text: "字幕跟随 · 已播完", tone: "muted" };
    if (st === "paused") return { text: "已暂停", tone: "muted" };
    return { text: "字幕跟随 · 跟随播放", tone: "accent" };
  }
  const probe = asrProbe();
  if (probe.phase === "checking") return { text: "正在检测识别能力…", tone: "muted" };
  if (probe.phase === "done" && probe.status && !probe.status.ok) return { text: "实时识别不可用", tone: "danger" };
  if (!t) return { text: "还没有播放内容", tone: "muted" };
  if (playback().status === "paused") return { text: "已暂停", tone: "muted" };
  if (probe.phase === "done" && probe.status?.ok) return { text: "等待音频采集", tone: "accent" };
  return { text: "实时识别不可用", tone: "muted" };
}

export interface LiveCaptionView {
  caption: string;
  meta: string;
  waiting: boolean;
  tone: "accent" | "danger" | "muted";
  hasLine: boolean;
}

export function liveCaptionView(t: Track | null): LiveCaptionView {
  const sess = effectiveLiveSession(t);
  const probe = asrProbe();
  const line = t ? activeLine(t) : null;
  if (sess.phase === "starting") {
    return { caption: "正在启动实时识别…", meta: "", waiting: false, tone: "muted", hasLine: false };
  }
  if (sess.phase === "error") {
    return {
      caption: sess.error || "实时识别不可用",
      meta: "",
      waiting: false,
      tone: "danger",
      hasLine: false,
    };
  }
  if (sess.phase === "follow" && t) {
    if (line) {
      return {
        caption: line.text,
        meta: [formatTime(line.time), line.speaker].filter(Boolean).join(" · "),
        waiting: false,
        tone: "accent",
        hasLine: true,
      };
    }
    return {
      caption: playback().status === "paused" ? "已暂停" : "等待字幕",
      meta: "",
      waiting: playback().status !== "paused",
      tone: "muted",
      hasLine: false,
    };
  }
  const status = liveStatusView(t);
  if (status.tone === "danger") {
    return { caption: "实时识别不可用", meta: "", waiting: false, tone: "danger", hasLine: false };
  }
  if (!t) {
    return { caption: "未在播放", meta: "", waiting: false, tone: "muted", hasLine: false };
  }
  if (playback().status === "paused") {
    return { caption: "已暂停", meta: "", waiting: false, tone: "muted", hasLine: false };
  }
  if (line) {
    return {
      caption: line.text,
      meta: [formatTime(line.time), line.speaker].filter(Boolean).join(" · "),
      waiting: false,
      tone: "muted",
      hasLine: true,
    };
  }
  if (probe.phase === "done" && probe.status?.ok) {
    return { caption: "等待音频采集", meta: "", waiting: true, tone: "muted", hasLine: false };
  }
  return { caption: "实时识别中…", meta: "", waiting: true, tone: "muted", hasLine: false };
}

/** Copy the synchronized lines up to the current playback position (real transcript lines). */
export async function copyLiveSubtitle(t: Track): Promise<void> {
  const lines = t.transcript ?? [];
  if (lines.length === 0) {
    showToast("没有可复制的字幕");
    return;
  }
  const cur = playback().current;
  const upto = lines.filter((l) => l.time <= cur + 0.05);
  const use = upto.length > 0 ? upto : [lines[0]];
  const text = use
    .map((l) => `[${formatTime(l.time)}] ${l.speaker ? `${l.speaker}：` : ""}${l.text}`)
    .join("\n");
  try {
    const res = await Clipboard.writeText(text);
    showToast(res === "failed" ? "复制失败" : `已复制 ${use.length} 句字幕`);
  } catch {
    showToast("复制失败");
  }
}
