// Network orchestration for radio now-playing: plan resolution (never touches
// the network for unsupported stations or invalid configs), prepare cache,
// built-in provider fallback and AbortSignal/timeout-aware requests.

import type { RadioStation } from "../../../data/radio";
import { type HttpFailureKind, fetchText } from "./http";
import { buildNowPlayingRequest, parseConfig, parseConfiguredResponse, parsePrepared, prepareTtlMs } from "./config";
import { optObject } from "./configValues";
import {
  type NowPlayingProvider,
  type RadioNowPlaying,
  nowPlayingSourceLabel,
  parseRadioParadise,
  parseSomaFm,
  parseSrRightNow,
  providerFor,
  radioParadiseChannel,
  somafmChannelId,
  srChannelId,
} from "./nowplaying";

export type NowPlayingPlan =
  | { kind: "unsupported" }
  | { kind: "invalid-config" }
  | { kind: "ready"; stationId: string; configured: Record<string, any> | null; provider: NowPlayingProvider };

export type NowPlayingFetchResult =
  | { status: "ok"; nowPlaying: RadioNowPlaying }
  | { status: "empty" }
  | { status: "unsupported" }
  | { status: "invalid-config" }
  | { status: "error"; kind: HttpFailureKind; message: string }
  | { status: "aborted" };

export interface FetchNowPlayingOptions {
  fetchImpl?: typeof fetch;
  signal?: AbortSignal;
  nowMs?: number;
  timeoutMs?: number;
}

const DEFAULT_REQUEST_TIMEOUT_MS = 12_000;
const NOW_PLAYING_DEFAULT_HEADERS: Record<string, string> = {
  "User-Agent":
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36 MyTranscript/1.0",
  Accept: "application/json,application/xml,text/xml,text/html;q=0.9,*/*;q=0.8",
};

/** 决定一个电台要发什么请求：无来源/非法配置不发任何网络请求。 */
export function nowPlayingPlan(station: RadioStation): NowPlayingPlan {
  const provider = providerFor(station);
  const rawConfig = (station.nowPlayingConfig ?? "").trim();
  if (rawConfig) {
    const configured = parseConfig(rawConfig);
    if (configured) return { kind: "ready", stationId: station.id, configured, provider };
    if (provider === "NONE") return { kind: "invalid-config" };
    return { kind: "ready", stationId: station.id, configured: null, provider };
  }
  if (provider === "NONE") return { kind: "unsupported" };
  return { kind: "ready", stationId: station.id, configured: null, provider };
}

interface PreparedCacheEntry {
  prepared: { vars: Record<string, string>; expiresAtMs: number | null };
  fetchedAt: number;
  ttlMs: number;
}

const preparedCache = new Map<string, PreparedCacheEntry>();

type RequestOutcome =
  | { ok: true; text: string }
  | { ok: false; status: "aborted" }
  | { ok: false; status: "error"; kind: HttpFailureKind; message: string };

async function executeRequest(
  request: { method: string; url: string; headers: Record<string, string>; body: string | null },
  timeoutMs: number,
  options: FetchNowPlayingOptions,
): Promise<RequestOutcome> {
  const headers: Record<string, string> = { ...NOW_PLAYING_DEFAULT_HEADERS };
  for (const [key, value] of Object.entries(request.headers)) {
    const lower = key.toLowerCase();
    if (lower === "content-length" || lower === "host") continue;
    headers[key] = value;
  }
  const timeout = options.timeoutMs ?? timeoutMs;
  const res = await fetchText(request.url, {
    method: request.method,
    headers,
    body: request.body,
    signal: options.signal,
    timeoutMs: timeout,
    fetchImpl: options.fetchImpl,
  });
  if (res.ok) return { ok: true, text: res.text };
  if (res.aborted) return { ok: false, status: "aborted" };
  return { ok: false, status: "error", kind: res.kind, message: res.message };
}

async function fetchConfigured(
  station: RadioStation,
  config: Record<string, any>,
  nowMs: number,
  options: FetchNowPlayingOptions,
  timeoutMs: number,
): Promise<NowPlayingFetchResult> {
  let vars: Record<string, string> = {};
  const prepare = optObject(config, "prepare");
  if (prepare) {
    const ttlMs = prepareTtlMs(prepare);
    const cached = preparedCache.get(station.id);
    const reusable =
      cached !== undefined &&
      nowMs - cached.fetchedAt >= 0 &&
      nowMs - cached.fetchedAt < cached.ttlMs &&
      (cached.prepared.expiresAtMs === null || nowMs < cached.prepared.expiresAtMs);
    let prepared = reusable ? cached.prepared : null;
    if (!prepared) {
      const prepRequest = buildNowPlayingRequest(prepare, {}, nowMs);
      const prepOutcome = await executeRequest(prepRequest, timeoutMs, options);
      if (!prepOutcome.ok) {
        if (prepOutcome.status === "aborted") return { status: "aborted" };
        return { status: "error", kind: prepOutcome.kind, message: prepOutcome.message };
      }
      prepared = parsePrepared(prepare, prepOutcome.text, nowMs);
      if (Object.keys(prepared.vars).length > 0 || optObject(prepare, "extract") === null) {
        preparedCache.set(station.id, { prepared, fetchedAt: nowMs, ttlMs });
      } else {
        preparedCache.delete(station.id);
      }
    }
    vars = prepared.vars;
    if (Object.keys(vars).length === 0 && optObject(prepare, "extract") !== null) {
      return { status: "empty" };
    }
  }

  const request = buildNowPlayingRequest(config, vars, nowMs);
  const outcome = await executeRequest(request, timeoutMs, options);
  if (!outcome.ok) {
    if (outcome.status === "aborted") return { status: "aborted" };
    return { status: "error", kind: outcome.kind, message: outcome.message };
  }
  const np = parseConfiguredResponse(config, outcome.text, station.id, nowMs, nowPlayingSourceLabel(station), vars, request.url);
  return np ? { status: "ok", nowPlaying: np } : { status: "empty" };
}

async function fetchBuiltin(
  station: RadioStation,
  provider: NowPlayingProvider,
  nowMs: number,
  options: FetchNowPlayingOptions,
  timeoutMs: number,
): Promise<NowPlayingFetchResult> {
  if (provider === "SOMAFM") {
    const channel = somafmChannelId(station);
    if (!channel) return { status: "unsupported" };
    const request = { method: "GET", url: "https://api.somafm.com/channels.json", headers: {}, body: null };
    const outcome = await executeRequest(request, timeoutMs, options);
    if (!outcome.ok) {
      if (outcome.status === "aborted") return { status: "aborted" };
      return { status: "error", kind: outcome.kind, message: outcome.message };
    }
    const np = parseSomaFm(outcome.text, channel, station.id, nowMs);
    return np ? { status: "ok", nowPlaying: np } : { status: "empty" };
  }
  if (provider === "RADIO_PARADISE") {
    const channel = radioParadiseChannel(station);
    if (channel === null) return { status: "unsupported" };
    const request = {
      method: "GET",
      url: `https://api.radioparadise.com/api/now_playing?chan=${channel}`,
      headers: {},
      body: null,
    };
    const outcome = await executeRequest(request, timeoutMs, options);
    if (!outcome.ok) {
      if (outcome.status === "aborted") return { status: "aborted" };
      return { status: "error", kind: outcome.kind, message: outcome.message };
    }
    const np = parseRadioParadise(outcome.text, station.id, nowMs);
    return np ? { status: "ok", nowPlaying: np } : { status: "empty" };
  }
  if (provider === "SR") {
    const channel = srChannelId(station);
    if (channel === null) return { status: "unsupported" };
    const request = {
      method: "GET",
      url: `https://api.sr.se/api/v2/playlists/rightnow?channelid=${channel}&format=json`,
      headers: {},
      body: null,
    };
    const outcome = await executeRequest(request, timeoutMs, options);
    if (!outcome.ok) {
      if (outcome.status === "aborted") return { status: "aborted" };
      return { status: "error", kind: outcome.kind, message: outcome.message };
    }
    const np = parseSrRightNow(outcome.text, station.id, nowMs);
    return np ? { status: "ok", nowPlaying: np } : { status: "empty" };
  }
  return { status: "unsupported" };
}

/**
 * 拉取一次在播元数据。配置解析失败但有内置 provider 时回退内置 API（对齐旧逻辑）；
 * 不支持/非法配置直接返回且不调用 fetch。
 */
export async function fetchNowPlaying(
  station: RadioStation,
  options: FetchNowPlayingOptions = {},
): Promise<NowPlayingFetchResult> {
  const plan = nowPlayingPlan(station);
  if (plan.kind === "unsupported") return { status: "unsupported" };
  if (plan.kind === "invalid-config") return { status: "invalid-config" };
  const nowMs = options.nowMs ?? Date.now();
  const timeoutMs = options.timeoutMs ?? DEFAULT_REQUEST_TIMEOUT_MS;
  if (plan.configured) {
    const configured = await fetchConfigured(station, plan.configured, nowMs, options, timeoutMs);
    if (configured.status === "ok" || configured.status === "aborted") return configured;
    if (plan.provider === "NONE") return configured;
    const fallback = await fetchBuiltin(station, plan.provider, nowMs, options, timeoutMs);
    if (fallback.status === "ok" || fallback.status === "aborted" || fallback.status === "error") return fallback;
    return configured;
  }
  return fetchBuiltin(station, plan.provider, nowMs, options, timeoutMs);
}
