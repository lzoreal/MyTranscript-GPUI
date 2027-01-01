// Android transcript sub-panels rendered inside the More sheet: episode Q&A, ad ranges, offline ASR.

import { View, effect, signal } from "nsh";
import { Input } from "nsh/base";
import { playback, resolvedTheme, showToast, track } from "../../store";
import { Txt } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import { chatText, createHttpChatClient, provider } from "../../ai/llm";
import { isAbortError } from "../../ai/http";
import {
  AskSearchDebounce,
  askHitsPreview,
  planEpisodeAsk,
  requestEpisodeAnswer,
  splitCitations,
  type AskCue,
  type Hit,
} from "../../ai/ask";
import { adLevelLabel, adRangesForTrack, adTagLabel, nextAdLevel } from "../../ai/adplayer";
import { adPlayerSettings, updateAdPlayerSettings } from "../../ai/adplayer_state";
import { adsSystem, adsUser, analyzeAds, mergeAdRanges, parseAiAds, type AdRange } from "../../ai/adscan";
import { DEFAULT_LANGUAGE, DEFAULT_MODEL, detectAsrEngine, segmentsToDoc, transcribeAudio, type AsrEngineStatus } from "../../media/asr";
import { pickFiles } from "../../platform/android";
import { base64ToBytes } from "../../plugins/base64";
import { clockLabel } from "../../transcript/document";
import { commitTranscript, currentEpisodeId, settings, transcriptDoc } from "../../ai/state";
import { ActionChip, InlineError, SheetLabel } from "./AndroidUi";
import { closeTrSheet, openTrSheet } from "./transcriptState";
import { importSubtitleFromClipboard, pickAndImportSubtitle, transferError } from "./transcriptTransfer";
import { askJump, seekToTranscriptTime } from "./transcriptPlayback";

function llmClient() {
  const cfg = settings().llm;
  if (!cfg.key.trim()) return null;
  if (cfg.provider === "custom" && !cfg.endpoint.trim()) return null;
  return createHttpChatClient(cfg);
}

function askCues(): AskCue[] {
  return transcriptDoc().cues.map((c) => [c.t, c.end, c.en, c.zh ?? ""] as AskCue);
}

// ---------- Episode Q&A ----------

const askQuery = signal("");
const askHits = signal<Hit[]>([]);
const askSearched = signal(false);
const askAiBusy = signal(false);
const askAiQuestion = signal("");
const askAiAnswer = signal("");
const askAiNotice = signal("");
const askAiError = signal<string | null>(null);
const askSearchDebounce = new AskSearchDebounce();
let askSeq = 0;
let askActive = 0;
let askAbort: AbortController | null = null;

function abortAsk(): void {
  const ctrl = askAbort;
  askAbort = null;
  if (!ctrl) return;
  try {
    ctrl.abort();
  } catch {}
}

function invalidateAsk(): void {
  askSeq += 1;
  askActive = 0;
  abortAsk();
  askSearchDebounce.cancel();
}

export function openAskPanel(): void {
  invalidateAsk();
  askQuery.set("");
  askHits.set([]);
  askSearched.set(false);
  askAiBusy.set(false);
  askAiQuestion.set("");
  askAiAnswer.set("");
  askAiNotice.set("");
  askAiError.set(null);
  openTrSheet("ask");
}

export function AskPanel() {
  // Leaving the sheet aborts any in-flight AI request and pending debounce.
  effect(() => {
    return () => {
      invalidateAsk();
    };
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const doc = transcriptDoc();
    const hasLines = doc.cues.length > 0;
    const hits = askHits();
    const searched = askSearched();
    const answer = askAiAnswer();
    const notice = askAiNotice();
    const parts = answer ? splitCitations(answer) : [];
    const cites = parts.filter((x) => x[1] !== null) as Array<[string, number]>;
    const preview = (q: string) => {
      const cues = askCues();
      askHits.set(askHitsPreview(cues, q));
      askSearched.set(true);
    };
    const onAskQueryChange = (v: string) => {
      askQuery.set(v);
      if (askActive !== 0) {
        askSeq += 1;
        askActive = 0;
        abortAsk();
        askAiBusy.set(false);
      }
      askAiAnswer.set("");
      askAiNotice.set("");
      askAiError.set(null);
      askHits.set([]);
      askSearched.set(false);
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      askSearchDebounce.schedule(v, (q) => {
        if (docAtStart !== transcriptDoc() || epAtStart !== currentEpisodeId()) return;
        preview(q);
      });
    };
    const searchQuestion = () => {
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      askSearchDebounce.now(askQuery(), (q) => {
        if (docAtStart !== transcriptDoc() || epAtStart !== currentEpisodeId()) return;
        preview(q);
      });
      if (!askQuery().trim()) {
        askHits.set([]);
        askSearched.set(false);
      }
    };
    const askWithAi = async () => {
      const q = askQuery().trim();
      if (!q) {
        showToast("先输入问题");
        return;
      }
      if (askActive !== 0) return;
      askSearchDebounce.cancel();
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      const cues = askCues();
      const plan = planEpisodeAsk(cues, q);
      askHits.set(askHitsPreview(cues, q));
      askSearched.set(true);
      askAiQuestion.set(q);
      askAiAnswer.set("");
      askAiNotice.set("");
      askAiError.set(null);
      if (docAtStart.cues.length === 0) {
        askAiError.set("文字稿加载后可用");
        return;
      }
      if (!plan.ok) {
        // Old Android rule: no matching transcript lines -> local notice, no model request.
        askAiNotice.set(plan.message);
        return;
      }
      const cfg = settings().llm;
      if (!cfg.key.trim() || (cfg.provider === "custom" && !cfg.endpoint.trim())) {
        askAiError.set("需先配置在线模型");
        return;
      }
      const gen = ++askSeq;
      askActive = gen;
      const ctrl = new AbortController();
      askAbort = ctrl;
      askAiBusy.set(true);
      try {
        const client = createHttpChatClient(cfg);
        const raw = await requestEpisodeAnswer(client, plan, ctrl.signal);
        if (askActive !== gen || ctrl.signal.aborted || docAtStart !== transcriptDoc() || epAtStart !== currentEpisodeId()) return;
        askAiAnswer.set(raw.trim());
      } catch (e: any) {
        if (
          askActive !== gen ||
          ctrl.signal.aborted ||
          isAbortError(e) ||
          docAtStart !== transcriptDoc() ||
          epAtStart !== currentEpisodeId()
        ) {
          return;
        }
        askAiError.set(e?.message ?? String(e));
      } finally {
        if (askAbort === ctrl) askAbort = null;
        if (askActive === gen) {
          askActive = 0;
          askAiBusy.set(false);
        }
      }
    };
    return (
      <View style={{ paddingHorizontal: 20, paddingBottom: 10, gap: 4 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View
            style={{
              flex: 1,
              height: 46,
              borderRadius: 23,
              paddingHorizontal: 16,
              justifyContent: "center",
              backgroundColor: alpha(p.ink, dark ? 0.08 : 0.05),
            }}
          >
            <Input
              testID="ask-input"
              value={askQuery()}
              placeholder="问这一集"
              onChange={(e: { value: string }) => onAskQueryChange(e.value)}
              onSubmit={() => searchQuestion()}
              style={{
                height: 44,
                color: p.ink,
                placeholderColor: p.dim,
                caretColor: p.accent,
                fontSize: 14,
                fontWeight: 500,
                fontFamily: r.typography.ui,
                backgroundColor: "transparent",
              } as any}
            />
          </View>
          <ActionChip testID="ask-search" label="检索原话" tone="accent" onPress={searchQuestion} />
        </View>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10, marginTop: 8, flexWrap: "wrap" }}>
          <ActionChip testID="ask-ai" label={askAiBusy() ? "AI 回答中…" : "AI 回答"} onPress={() => void askWithAi()} />
          {!settings().llm.key.trim() ? (
            <Txt size={11.5} weight={500} color={p.dim}>
              需先配置在线模型
            </Txt>
          ) : !hasLines ? (
            <Txt size={11.5} weight={500} color={p.dim}>
              文字稿加载后可用
            </Txt>
          ) : null}
        </View>
        {notice ? (
          <Txt size={13} weight={500} color={p.muted} style={{ marginTop: 10 }} testID="ask-ai-notice">
            {notice}
          </Txt>
        ) : null}
        {askAiBusy() || answer || askAiError() ? (
          <View style={{ marginTop: 10, borderRadius: 16, paddingHorizontal: 14, paddingVertical: 12, backgroundColor: alpha(p.accent, dark ? 0.16 : 0.08) }}>
            <Txt size={11.5} weight={700} color={p.accent} numberOfLines={1}>
              {`AI 回答 · ${Array.from(askAiQuestion()).slice(0, 28).join("")}`}
            </Txt>
            {askAiBusy() ? (
              <Txt size={13} weight={500} color={p.muted} style={{ marginTop: 6 }}>
                正在组织回答…
              </Txt>
            ) : askAiError() ? (
              <Txt size={13} weight={500} color="#D0574B" leading={19} style={{ marginTop: 6 }} testID="ask-ai-error">
                {`AI 回答失败：${askAiError()}`}
              </Txt>
            ) : (
              <>
                <Txt size={14} leading={22} weight={400} color={p.ink} style={{ marginTop: 6 }} testID="ask-ai-answer">
                  {answer}
                </Txt>
                {cites.length > 0 ? (
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginTop: 8, flexWrap: "wrap" }}>
                    <Txt size={11.5} weight={500} color={p.dim}>
                      引用
                    </Txt>
                    {cites.map((c, i) => (
                      <ActionChip
                        label={`跳到 ${c[0]}`}
                        height={30}
                        onPress={() => {
                          askJump(c[1]);
                        }}
                      />
                    ))}
                  </View>
                ) : null}
              </>
            )}
          </View>
        ) : null}
        {!hasLines ? (
          <Txt size={13} weight={500} color={p.dim} style={{ marginTop: 10 }}>
            文字稿尚未加载
          </Txt>
        ) : searched ? (
          hits.length === 0 ? (
            <Txt size={13} weight={500} color={p.dim} style={{ marginTop: 10 }} testID="ask-empty">
              没有找到相关原话
            </Txt>
          ) : (
            <>
              <Txt size={12} weight={500} color={p.dim} style={{ marginTop: 12, marginBottom: 2 }}>
                {`命中 ${hits.length} 条`}
              </Txt>
              {hits.map((hit, i) => (
                <View
                  role="button"
                  accessibilityLabel={`跳到 ${clockLabel(hit.start)}`}
                  testID={`ask-hit-${i}`}
                  onPress={() => {
                    askJump(hit.start);
                  }}
                  style={{ marginTop: 8, borderRadius: 14, paddingHorizontal: 13, paddingVertical: 10, backgroundColor: alpha(p.ink, dark ? 0.07 : 0.04) }}
                >
                  <Txt size={11.5} weight={700} color={p.accent}>
                    {clockLabel(hit.start)}
                  </Txt>
                  <Txt size={14} leading={21} weight={500} color={p.ink} numberOfLines={3} style={{ marginTop: 3 }}>
                    {hit.text}
                  </Txt>
                  {hit.zh ? (
                    <Txt size={12} leading={18} weight={500} color={p.muted} numberOfLines={2} style={{ marginTop: 2 }}>
                      {hit.zh}
                    </Txt>
                  ) : null}
                </View>
              ))}
            </>
          )
        ) : null}
      </View>
    );
  };
}

// ---------- Ad ranges ----------

const adHidden = signal<string[]>([]);
const adAiRanges = signal<AdRange[]>([]);
const adAiBusy = signal(false);
const adAiError = signal<string | null>(null);
const adAiHasResult = signal(false);
const adManual = signal<AdRange[]>([]);
const adMarkStart = signal<number | null>(null);

export function openAdPanel(): void {
  adHidden.set([]);
  adAiRanges.set([]);
  adAiBusy.set(false);
  adAiError.set(null);
  adAiHasResult.set(false);
  adManual.set([]);
  adMarkStart.set(null);
  openTrSheet("ad");
}

function rangeKey(r: AdRange): string {
  return `${r.start.toFixed(1)}-${r.end.toFixed(1)}`;
}

function currentAutoAdRanges(): AdRange[] {
  const tr = track();
  if (tr && tr.transcript && tr.transcript.length > 0) {
    return adRangesForTrack(tr as any);
  }
  const doc = transcriptDoc();
  return analyzeAds(doc.cues.map((c, i) => [c.t, c.end > c.t ? c.end : c.t + 2, c.en || c.zh || ""] as [number, number, string]));
}

function allAdRanges(): AdRange[] {
  const hidden = adHidden();
  const base = currentAutoAdRanges().filter((r) => !hidden.includes(rangeKey(r)));
  const merged = mergeAdRanges(base, adAiRanges());
  const extra = [...merged, ...adManual()].filter((r) => !hidden.includes(rangeKey(r)));
  return extra.sort((a, b) => a.start - b.start || a.end - b.end);
}

function scanAdsWithAi(): void {
  if (adAiBusy()) return;
  const doc = transcriptDoc();
  if (doc.cues.length === 0) {
    adAiError.set("当前还没有文字稿，无法扫描广告区间");
    return;
  }
  const client = llmClient();
  if (!client) {
    adAiError.set("需先配置在线模型");
    return;
  }
  const duration = Math.max(doc.audio_secs || 0, doc.cues[doc.cues.length - 1]?.end || 0);
  const lines: Array<[number, string]> = doc.cues.map((c) => [c.t, c.en || c.zh || ""]);
  adAiBusy.set(true);
  adAiError.set(null);
  void chatText(client, adsSystem(settings().lang), adsUser(duration, lines))
    .then((text) => {
      const ranges = parseAiAds(text, duration);
      adAiRanges.set(ranges);
      adAiHasResult.set(true);
    })
    .catch((e: any) => {
      adAiError.set(e?.message ?? String(e));
    })
    .finally(() => adAiBusy.set(false));
}

export function AdPanel() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const ad = adPlayerSettings();
    const ranges = allAdRanges();
    const aiBusy = adAiBusy();
    const mark = adMarkStart();
    const stateText = aiBusy
      ? "正在用 AI 分析…"
      : ranges.length === 0
        ? adAiHasResult()
          ? "AI 未发现广告段"
          : "未发现广告段"
        : ranges.some((x) => x.ai)
          ? `疑似 ${ranges.length} 段 · 含 AI`
          : `疑似 ${ranges.length} 段`;
    const aiLabel = aiBusy ? "AI 扫描中…" : adAiHasResult() ? "AI 重新扫描" : "AI 语义扫描";
    return (
      <View style={{ paddingHorizontal: 20, paddingBottom: 10 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <Txt size={15} weight={700} color={p.ink}>
            广告区间
          </Txt>
          <Txt size={12} weight={500} color={p.muted} style={{ flex: 1 }} numberOfLines={1}>
            {stateText}
          </Txt>
        </View>
        <View style={{ flexDirection: "row", gap: 8, marginTop: 10, flexWrap: "wrap" }}>
          <ActionChip
            testID="ad-autoskip"
            label={ad.autoSkip ? "自动跳过 · 开" : "自动跳过 · 关"}
            selected={ad.autoSkip}
            onPress={() => updateAdPlayerSettings({ ...ad, autoSkip: !ad.autoSkip })}
          />
          <ActionChip
            testID="ad-level"
            label={`级别：${adLevelLabel(ad.level)}`}
            onPress={() => updateAdPlayerSettings({ ...ad, level: nextAdLevel(ad.level) })}
          />
          <ActionChip testID="ad-ai-scan" label={aiLabel} onPress={scanAdsWithAi} />
        </View>
        {!settings().llm.key.trim() ? (
          <Txt size={11.5} weight={500} color={p.dim} style={{ marginTop: 8 }}>
            需先配置在线模型
          </Txt>
        ) : null}
        <InlineError text={adAiError()} testID="ad-ai-error" />
        {ranges.length === 0 ? (
          <Txt size={13} weight={500} color={p.dim} style={{ marginTop: 10 }}>
            未发现明显广告
          </Txt>
        ) : (
          ranges.map((rr, index) => (
            <View
              testID={`ad-range-${index}`}
              style={{ marginTop: 10, borderRadius: 16, paddingHorizontal: 13, paddingVertical: 9, backgroundColor: alpha(p.ink, dark ? 0.07 : 0.045) }}
            >
              <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                <Txt size={12.5} weight={700} color={p.ink}>
                  {`${clockLabel(rr.start)}–${clockLabel(rr.end)}`}
                </Txt>
                <Txt size={11.5} weight={600} color={p.accent} style={{ flex: 1 }} numberOfLines={1}>
                  {`${adTagLabel(rr.tag)}${rr.ai ? " · AI" : ""}${rr.strong ? " · 强" : ""}`}
                </Txt>
                <ActionChip
                  label="移除区间"
                  height={30}
                  testID={`ad-remove-${index}`}
                  onPress={() => adHidden.set([...adHidden(), rangeKey(rr)])}
                />
              </View>
              <Txt size={12} weight={500} color={p.muted} leading={17} numberOfLines={2} style={{ marginTop: 3 }}>
                {rr.why}
              </Txt>
              <View style={{ flexDirection: "row", gap: 8, marginTop: 8, alignItems: "center", flexWrap: "wrap" }}>
                <ActionChip
                  testID={`ad-skip-${index}`}
                  label="跳过这段"
                  height={32}
                  onPress={() => {
                    seekToTranscriptTime(rr.end);
                    closeTrSheet();
                  }}
                />
                <ActionChip
                  testID={`ad-listen-${index}`}
                  label="听开头"
                  height={32}
                  onPress={() => {
                    seekToTranscriptTime(rr.start);
                    closeTrSheet();
                  }}
                />
              </View>
            </View>
          ))
        )}
        <View style={{ marginTop: 12 }}>
          {mark === null ? (
            <ActionChip
              testID="ad-mark-begin"
              label="从当前时间标记广告"
              onPress={() => {
                const cur = track() && !track()!.isLive ? playback().current : 0;
                adMarkStart.set(Math.max(0, cur));
              }}
            />
          ) : (
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
              <Txt size={12.5} weight={700} color={p.accent} style={{ flex: 1 }}>
                {`起点 ${clockLabel(mark)}`}
              </Txt>
              <ActionChip
                testID="ad-mark-finish"
                label="到此为止"
                height={32}
                onPress={() => {
                  const cur = track() && !track()!.isLive ? playback().current : 0;
                  if (cur <= mark + 0.3) {
                    showToast("区间太短");
                    return;
                  }
                  adManual.set([
                    ...adManual(),
                    { start: mark, end: cur, why: "手动标记", strong: true, ai: false, tag: "ad" },
                  ]);
                  adMarkStart.set(null);
                }}
              />
              <ActionChip testID="ad-mark-cancel" label="取消" height={32} onPress={() => adMarkStart.set(null)} />
            </View>
          )}
        </View>
      </View>
    );
  };
}

// ---------- Offline ASR / subtitle import ----------

const asrEngine = signal<AsrEngineStatus | null>(null);
const asrChecking = signal(false);
const asrBusy = signal(false);
const asrStatus = signal<string | null>(null);
const asrError = signal<string | null>(null);
let asrCancelRequested = false;
let lastAsrInput: { bytes: Uint8Array; fileName: string } | null = null;

function refreshAsrEngine(): void {
  if (asrChecking()) return;
  asrChecking.set(true);
  void detectAsrEngine()
    .then((res) => asrEngine.set(res))
    .catch((e: any) =>
      asrEngine.set({
        ok: false,
        backend: "faster-whisper",
        python: "",
        version: "",
        reason: `检测转写引擎失败：${e?.message ?? String(e)}`,
        platform: "unknown",
      }),
    )
    .finally(() => asrChecking.set(false));
}

export function openAsrPanel(): void {
  openTrSheet("asr");
  // 正在转写时重新打开面板不能把忙碌态/取消标记清掉，否则会出现并行转写任务。
  if (!asrBusy()) {
    asrCancelledReset();
    refreshAsrEngine();
  }
}

function asrCancelledReset(): void {
  asrCancelRequested = false;
}

function fileStem(name: string): string {
  return name.replace(/\.[^.]+$/, "").trim() || "本地转写";
}

async function runTranscription(bytes: Uint8Array, fileName: string): Promise<void> {
  if (asrBusy()) return;
  lastAsrInput = { bytes, fileName };
  asrError.set(null);
  asrCancelRequested = false;
  asrBusy.set(true);
  asrStatus.set("检测转写引擎…");
  try {
    const res = await transcribeAudio(
      { bytes, fileName },
      { model: DEFAULT_MODEL, language: DEFAULT_LANGUAGE },
      {
        onProgress: (prog) => {
          if (asrCancelRequested) return;
          if (prog.state === "running") asrStatus.set(prog.phase ? `${prog.phase} ${Math.round(prog.pct)}%` : `转写中 ${Math.round(prog.pct)}%`);
          else if (prog.state === "done") asrStatus.set("转写完成");
          else if (prog.phase) asrStatus.set(prog.phase);
          else asrStatus.set("准备音频…");
        },
        shouldCancel: () => asrCancelRequested,
      },
    );
    if (!res.ok) {
      if (res.cancelled) showToast("已取消转写");
      else asrError.set(res.error || "转写失败");
      return;
    }
    const next = segmentsToDoc(res.segments, res.durationSecs);
    if (next.cues.length === 0) {
      asrError.set("没有识别出文字");
      return;
    }
    commitTranscript(next, { title: fileStem(fileName), show: "本地转写", date: "" });
    showToast("转写完成");
    closeTrSheet();
  } catch (e: any) {
    asrError.set(e?.message ?? String(e));
  } finally {
    asrCancelRequested = false;
    asrBusy.set(false);
    asrStatus.set(null);
  }
}

async function pickAudioAndTranscribe(): Promise<void> {
  if (asrBusy()) return;
  asrError.set(null);
  try {
    const files = await pickFiles({ multiple: false, mimeTypes: ["audio/*", "video/*"], maxBytes: 320 * 1024 * 1024 });
    const picked = files[0];
    if (!picked) return;
    if (picked.tooLarge || !picked.base64) {
      asrError.set(picked.tooLarge ? "文件过大，无法读取" : "无法读取音频文件");
      return;
    }
    const bytes = base64ToBytes(picked.base64);
    if (bytes.length === 0) {
      asrError.set("音频文件为空");
      return;
    }
    await runTranscription(bytes, picked.name || "audio");
  } catch (e: any) {
    asrError.set(e?.message ?? String(e));
  }
}

export function AsrPanel() {
  return () => {
    const p = resolvedTheme().palette;
    const eng = asrEngine();
    const busy = asrBusy();
    const checking = asrChecking();
    const engineOk = !!eng && eng.ok;
    return (
      <View style={{ paddingHorizontal: 20, paddingBottom: 10 }}>
        <SheetLabel text="本集文字稿" />
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", marginTop: 2 }}>
          <ActionChip
            testID="asr-import-file"
            label="导入字幕文件"
            onPress={() => {
              void pickAndImportSubtitle().then((ok) => {
                if (ok) closeTrSheet();
              });
            }}
          />
          <ActionChip
            testID="asr-import-clipboard"
            label="从剪贴板导入"
            onPress={() => {
              void importSubtitleFromClipboard().then((ok) => {
                if (ok) closeTrSheet();
              });
            }}
          />
        </View>
        <SheetLabel text="离线语音转写" />
        <Txt size={12.5} weight={500} color={p.muted} style={{ marginBottom: 4 }} testID="asr-engine-status">
          {checking
            ? "正在检测转写引擎…"
            : eng
              ? eng.ok
                ? `已就绪 · ${eng.backend || "本地引擎"}`
                : eng.reason || "本机没有可用的本地转写引擎"
              : "尚未检测"}
        </Txt>
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", marginTop: 6, alignItems: "center" }}>
          <ActionChip
            testID="asr-pick-audio"
            label={busy ? "转写中…" : "选择音频转写"}
            tone="accent"
            disabled={busy || checking || !engineOk}
            onPress={() => void pickAudioAndTranscribe()}
          />
          {!busy ? (
            <ActionChip
              testID="asr-retry"
              label="重试转写"
              disabled={!engineOk || !lastAsrInput || !asrError()}
              onPress={() => {
                const input = lastAsrInput;
                if (input) void runTranscription(input.bytes, input.fileName);
              }}
            />
          ) : null}
          {!busy ? (
            <ActionChip
              testID="asr-redetect"
              label={checking ? "检测中…" : "重新检测"}
              disabled={checking}
              onPress={refreshAsrEngine}
            />
          ) : null}
          {busy ? (
            <ActionChip
              testID="asr-cancel"
              label="取消转写"
              tone="danger"
              onPress={() => {
                asrCancelRequested = true;
                asrStatus.set("正在取消…");
              }}
            />
          ) : null}
        </View>
        {asrStatus() ? (
          <Txt size={12.5} weight={500} color={p.muted} style={{ marginTop: 8 }} testID="asr-status">
            {asrStatus()}
          </Txt>
        ) : null}
        <InlineError text={asrError()} testID="asr-error" />
        <InlineError text={transferError()} testID="import-error" />
      </View>
    );
  };
}
