import { Scroll, View, effect, signal } from "nsh";
import { Input } from "nsh/base";
import { goBack, openScreen, resolvedTheme, track } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
import { createHttpChatClient } from "../ai/llm";
import { isAbortError } from "../ai/http";
import { buildMindMap, mindmapMarkdown, mindmapSvg } from "../ai/mindmap";
import { extractMentions, overviewSystem, overviewUser, parseOverview } from "../ai/overview";
import {
  AskSearchDebounce,
  askHitsPreview,
  askLibrary,
  clockLabel,
  planEpisodeAsk,
  requestEpisodeAnswer,
  splitCitations,
  splitLibraryCitations,
  type AskCue,
  type Hit,
  type LibHit,
} from "../ai/ask";
import { hitSourceLine, libraryCorpus, uniqueLibraryHits } from "../ai/library";
import type { Doc } from "../transcript/document";
import {
  archivedTranscripts,
  copyText,
  currentEpisodeId,
  localOverview,
  settings,
  transcriptDoc,
  transcriptMeta,
} from "../ai/state";

const tab = signal<"overview" | "mindmap" | "ask" | "library">("overview");
const question = signal("");
const askHits = signal<Hit[]>([]);
const askSearched = signal(false);
const answer = signal<{ text: string; error?: string; notice?: string } | null>(null);
const askBusy = signal(false);
const libQuestion = signal("");
const libAnswer = signal<{ text: string; error?: string } | null>(null);
const libHits = signal<LibHit[]>([]);
const libSearched = signal(false);
const libBusy = signal(false);
const overviewText = signal<{ one_line: string; points: Array<{ at: number; text: string }>; mentions: Array<{ kind: string; name: string }> } | null>(null);
const overviewError = signal<string | null>(null);
const busy = signal(false);

// Request epochs mirror the Android page: page entry/exit or episode switches bump the epoch
// and abort the real AbortController, so stale replies cannot write into new state.
let askSeq = 0;
let askActive = 0;
let askAbort: AbortController | null = null;
let libSeq = 0;
let libActive = 0;
let libAbort: AbortController | null = null;
let overviewSeq = 0;
let overviewActive = 0;
let overviewAbort: AbortController | null = null;
const askSearchDebounce = new AskSearchDebounce();

function abortCtrl(ctrl: AbortController | null): void {
  if (!ctrl) return;
  try {
    ctrl.abort();
  } catch {}
}

function invalidateRequests(): void {
  askSeq += 1;
  askActive = 0;
  abortCtrl(askAbort);
  askAbort = null;
  askSearchDebounce.cancel();
  libSeq += 1;
  libActive = 0;
  abortCtrl(libAbort);
  libAbort = null;
  overviewSeq += 1;
  overviewActive = 0;
  abortCtrl(overviewAbort);
  overviewAbort = null;
}

function clearEpisodeState(): void {
  question.set("");
  askHits.set([]);
  askSearched.set(false);
  answer.set(null);
  askBusy.set(false);
  libQuestion.set("");
  libAnswer.set(null);
  libHits.set([]);
  libSearched.set(false);
  libBusy.set(false);
  overviewText.set(null);
  overviewError.set(null);
  busy.set(false);
}

function clearPageState(): void {
  tab.set("overview");
  clearEpisodeState();
}

function askCuesFrom(cues: Doc["cues"]): AskCue[] {
  return cues.map((c) => [c.t, c.end, c.en || c.zh || "", c.zh ?? ""] as AskCue);
}

function modelReady(): boolean {
  const s = settings().llm;
  if (!s.key.trim()) return false;
  if (s.provider === "custom" && !s.endpoint.trim()) return false;
  return true;
}

function clock(sec: number): string {
  const s = Math.max(0, Math.floor(sec));
  const m = Math.floor(s / 60);
  const r = s % 60;
  return `${m}:${String(r).padStart(2, "0")}`;
}

function AskTab() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ready = modelReady();
    const doc = transcriptDoc();
    const ans = answer();
    const hits = askHits();
    const searched = askSearched();
    const hasCues = doc.cues.length > 0;
    if (!ready) {
      return (
        <View style={{ gap: 12 }}>
          <Txt size={14} tone="muted" testID="ai-ask-unconfigured">
            未配置 AI 模型
          </Txt>
          <View
            role="button"
            accessibilityLabel="配置模型"
            testID="ai-ask-open-settings"
            onPress={() => openScreen("ai-settings")}
            style={{ alignSelf: "flex-start", height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
          >
            <Txt size={13.5} weight={600} color={p.on_accent}>配置模型</Txt>
          </View>
        </View>
      );
    }
    const suggestions = ["这集的核心观点是什么？", "有哪些值得记下来的方法或例子？"];
    const onQuestionChange = (v: string) => {
      question.set(v);
      if (askActive !== 0) {
        askSeq += 1;
        askActive = 0;
        abortCtrl(askAbort);
        askAbort = null;
        askBusy.set(false);
      }
      answer.set(null);
      askHits.set([]);
      askSearched.set(false);
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      askSearchDebounce.schedule(v, (q) => {
        if (docAtStart !== transcriptDoc() || epAtStart !== currentEpisodeId()) return;
        askHits.set(askHitsPreview(askCuesFrom(docAtStart.cues), q));
        askSearched.set(true);
      });
    };
    const searchNow = () => {
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      askSearchDebounce.now(question(), (q) => {
        if (docAtStart !== transcriptDoc() || epAtStart !== currentEpisodeId()) return;
        askHits.set(askHitsPreview(askCuesFrom(docAtStart.cues), q));
        askSearched.set(true);
      });
      if (!question().trim()) {
        askHits.set([]);
        askSearched.set(false);
      }
    };
    const submit = async (q: string) => {
      const text = q.trim();
      if (!text || askActive !== 0) return;
      askSearchDebounce.cancel();
      question.set(text);
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      const cues = askCuesFrom(docAtStart.cues);
      askHits.set(askHitsPreview(cues, text));
      askSearched.set(true);
      if (docAtStart.cues.length === 0) {
        answer.set({ text: "", error: "这一集还没有可用文字稿，无法让 AI 回答" });
        return;
      }
      const plan = planEpisodeAsk(cues, text);
      if (!plan.ok) {
        // No matching transcript lines -> local notice, never call the model.
        answer.set({ text: "", notice: plan.message });
        return;
      }
      const gen = ++askSeq;
      askActive = gen;
      const ctrl = new AbortController();
      askAbort = ctrl;
      askBusy.set(true);
      answer.set(null);
      try {
        const http = createHttpChatClient(settings().llm);
        const raw = await requestEpisodeAnswer(http, plan, ctrl.signal);
        if (askActive !== gen || ctrl.signal.aborted || docAtStart !== transcriptDoc() || epAtStart !== currentEpisodeId()) return;
        answer.set({ text: raw.trim() });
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
        answer.set({ text: "", error: e?.message ?? String(e) });
      } finally {
        if (askAbort === ctrl) askAbort = null;
        if (askActive === gen) {
          askActive = 0;
          askBusy.set(false);
        }
      }
    };
    return (
      <View style={{ gap: 12 }}>
        <Input
          testID="ai-ask-input"
          value={question()}
          placeholder="问这一集"
          onChange={(e: { value: string }) => onQuestionChange(e.value)}
          onSubmit={() => void submit(question())}
          style={{ height: 44, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 15, fontFamily: r.typography.ui }}
        />
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
          {suggestions.map((sg, i) => (
            <Chip label={sg} testID={`ai-ask-suggestion-${i}`} onPress={() => void submit(sg)} />
          ))}
        </View>
        <View style={{ flexDirection: "row", gap: 8, alignItems: "center", flexWrap: "wrap" }}>
          <View
            role="button"
            accessibilityLabel={askBusy() ? "思考中" : "提问"}
            testID="ai-ask-send"
            onPress={() => void submit(question())}
            style={{ alignSelf: "flex-start", height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", opacity: askBusy() ? 0.6 : 1, ...pressMotion(r) } as any}
          >
            <Txt size={13.5} weight={600} color={p.on_accent}>{askBusy() ? "思考中" : "提问"}</Txt>
          </View>
          <View
            role="button"
            accessibilityLabel="检索原话"
            testID="ai-ask-search"
            onPress={searchNow}
            style={{ height: 34, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
          >
            <Txt size={12.5} weight={600} tone="soft">检索原话</Txt>
          </View>
        </View>
        {!hasCues ? <Txt size={13} tone="dim" testID="ai-ask-empty">文字稿加载后可用</Txt> : null}
        {askBusy() ? <Txt size={13} tone="muted" testID="ai-ask-busy">正在组织回答…</Txt> : null}
        {ans?.notice ? <Txt size={13.5} tone="muted" testID="ai-ask-nohits">{ans.notice}</Txt> : null}
        {ans?.error ? (
          <Txt size={13.5} tone="danger" testID="ai-ask-error">{ans.error}</Txt>
        ) : null}
        {ans && !ans.error && !ans.notice && ans.text ? (
          <View testID="ai-ask-answer" style={{ gap: 8 }}>
            {splitCitations(ans.text).map((part, i) =>
              part[1] === null ? (
                <Txt size={15} leading={24} tone="ink">{part[0]}</Txt>
              ) : (
                <Txt size={12.5} font="mono" tone="accent">{`[${part[0]}]`}</Txt>
              ),
            )}
          </View>
        ) : null}
        {searched && hits.length === 0 && !ans?.notice ? <Txt size={13} tone="dim" testID="ai-ask-nomatch">没有找到相关原话</Txt> : null}
        {hits.length > 0 ? (
          <View style={{ gap: 10 }} testID="ai-ask-hits">
            <Txt size={12.5} tone="muted">{`命中 ${hits.length} 条`}</Txt>
            {hits.map((h, i) => (
              <View style={{ gap: 3 }} testID={`ai-ask-hit-${i}`}>
                <Txt size={12} font="mono" weight={600} tone="accent">{clockLabel(h.start)}</Txt>
                <Txt size={14} leading={21} tone="soft">{h.text}</Txt>
                {h.zh && h.zh !== h.text ? <Txt size={12.5} leading={19} tone="muted">{h.zh}</Txt> : null}
              </View>
            ))}
          </View>
        ) : null}
      </View>
    );
  };
}

function LibraryTab() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ready = modelReady();
    const corpus = libraryCorpus(transcriptMeta(), transcriptDoc(), archivedTranscripts());
    if (corpus.length === 0) {
      return (
        <View style={{ gap: 12 }}>
          <Txt size={14} tone="muted" testID="ai-lib-empty">资料库还没有转写</Txt>
          <View
            role="button"
            accessibilityLabel="打开转写"
            testID="ai-lib-open-transcript"
            onPress={() => openScreen("transcript")}
            style={{ alignSelf: "flex-start", height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
          >
            <Txt size={13.5} weight={600} color={p.on_accent}>打开转写</Txt>
          </View>
        </View>
      );
    }
    const hits = libHits();
    const ans = libAnswer();
    const onLibQuestionChange = (v: string) => {
      libQuestion.set(v);
      if (libActive !== 0) {
        libSeq += 1;
        libActive = 0;
        abortCtrl(libAbort);
        libAbort = null;
        libBusy.set(false);
      }
      libAnswer.set(null);
      libHits.set([]);
      libSearched.set(false);
    };
    const submit = async (q: string) => {
      const text = q.trim();
      if (!text || libActive !== 0) return;
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      const archivedAtStart = archivedTranscripts();
      const corpusAtStart = libraryCorpus(transcriptMeta(), docAtStart, archivedAtStart);
      libQuestion.set(text);
      libAnswer.set(null);
      libHits.set([]);
      libSearched.set(false);
      const prompt = askLibrary(corpusAtStart, text);
      const found = uniqueLibraryHits(prompt.hits);
      libHits.set(found);
      libSearched.set(true);
      if (found.length === 0) return;
      if (!ready) return;
      const gen = ++libSeq;
      libActive = gen;
      const ctrl = new AbortController();
      libAbort = ctrl;
      libBusy.set(true);
      try {
        const http = createHttpChatClient(settings().llm);
        const raw = await http.chat(prompt.system, prompt.user, { signal: ctrl.signal });
        if (
          libActive !== gen ||
          ctrl.signal.aborted ||
          docAtStart !== transcriptDoc() ||
          epAtStart !== currentEpisodeId() ||
          archivedAtStart !== archivedTranscripts()
        ) {
          return;
        }
        libAnswer.set({ text: raw.trim() });
      } catch (e: any) {
        if (
          libActive !== gen ||
          ctrl.signal.aborted ||
          isAbortError(e) ||
          docAtStart !== transcriptDoc() ||
          epAtStart !== currentEpisodeId() ||
          archivedAtStart !== archivedTranscripts()
        ) {
          return;
        }
        libAnswer.set({ text: "", error: e?.message ?? String(e) });
      } finally {
        if (libAbort === ctrl) libAbort = null;
        if (libActive === gen) {
          libActive = 0;
          libBusy.set(false);
        }
      }
    };
    return (
      <View style={{ gap: 12 }}>
        <Txt size={12.5} tone="dim" testID="ai-lib-count">{`资料库 ${corpus.length} 集`}</Txt>
        {!ready ? (
          <View style={{ flexDirection: "row", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
            <Txt size={13} tone="muted" testID="ai-lib-unconfigured">未配置 AI 模型，仅显示检索来源</Txt>
            <View role="button" accessibilityLabel="配置模型" testID="ai-lib-open-settings" onPress={() => openScreen("ai-settings")} style={{ height: 30, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
              <Txt size={12.5} weight={600} tone="soft">配置模型</Txt>
            </View>
          </View>
        ) : null}
        <Input
          testID="ai-lib-input"
          value={libQuestion()}
          placeholder="问资料库"
          onChange={(e: { value: string }) => onLibQuestionChange(e.value)}
          style={{ height: 44, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 15, fontFamily: r.typography.ui }}
        />
        <View
          role="button"
          accessibilityLabel="检索并提问"
          testID="ai-lib-send"
          onPress={() => void submit(libQuestion())}
          style={{ alignSelf: "flex-start", height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        >
          <Txt size={13.5} weight={600} color={p.on_accent}>{libBusy() ? "思考中" : ready ? "提问" : "检索"}</Txt>
        </View>
        {libSearched() && hits.length === 0 ? <Txt size={13.5} tone="muted" testID="ai-lib-nomatch">没有找到相关片段</Txt> : null}
        {ans?.error ? <Txt size={13.5} tone="danger" testID="ai-lib-error">{ans.error}</Txt> : null}
        {ans && !ans.error && ans.text ? (
          <View testID="ai-lib-answer" style={{ gap: 8 }}>
            {splitLibraryCitations(ans.text).map((part, i) =>
              part[1] === null ? (
                <Txt size={15} leading={24} tone="ink">{part[0]}</Txt>
              ) : (
                <Txt size={12.5} font="mono" tone="accent">{`[${part[1][0]} ${clockLabel(part[1][1])}]`}</Txt>
              ),
            )}
          </View>
        ) : null}
        {hits.length > 0 ? (
          <View style={{ gap: 10 }} testID="ai-lib-hits">
            <Txt size={12.5} tone="muted">来源</Txt>
            {hits.map((h, i) => (
              <View style={{ gap: 2 }} testID={`ai-lib-hit-${i}`}>
                <Txt size={12} font="mono" tone="accent">{hitSourceLine(h)}</Txt>
                <Txt size={14} leading={21} tone="soft">{h.text}</Txt>
                {h.zh && h.zh !== h.text ? <Txt size={12.5} leading={19} tone="muted">{h.zh}</Txt> : null}
              </View>
            ))}
          </View>
        ) : null}
      </View>
    );
  };
}

export function AiPage() {
  let lastEpisode = currentEpisodeId();
  let lastDoc = transcriptDoc();
  // Page entry: reset tab/state and abort stale requests; leaving the page aborts whatever runs.
  effect(() => {
    invalidateRequests();
    queueMicrotask(() => clearPageState());
    return () => {
      invalidateRequests();
    };
  });
  // Episode or transcript document changed while the page stays open: reset per-episode state.
  effect(() => {
    const ep = currentEpisodeId();
    const doc = transcriptDoc();
    if (ep === lastEpisode && doc === lastDoc) return;
    lastEpisode = ep;
    lastDoc = doc;
    invalidateRequests();
    queueMicrotask(() => clearEpisodeState());
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const active = tab();
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const title = track()?.title ?? meta.title;
    const local = localOverview(doc);
    const ai = overviewText();
    const map = buildMindMap(title, [], doc.cues.map((c) => [c.t, c.en || c.zh || ""] as [number, string]));
    const ready = modelReady();
    const shown = ai ?? local;
    const mentions = shown.mentions.length ? shown.mentions : extractMentions(doc.cues.map((c) => c.en).join(" "));

    const generateOverview = async () => {
      if (!ready || overviewActive !== 0) return;
      const docAtStart = transcriptDoc();
      const epAtStart = currentEpisodeId();
      if (docAtStart.cues.length === 0) {
        overviewError.set("这一集还没有可用文字稿，无法生成概览");
        return;
      }
      const metaAtStart = transcriptMeta();
      const titleAtStart = track()?.title ?? metaAtStart.title;
      const gen = ++overviewSeq;
      overviewActive = gen;
      const ctrl = new AbortController();
      overviewAbort = ctrl;
      busy.set(true);
      overviewError.set(null);
      try {
        const client = createHttpChatClient(settings().llm);
        const lines: Array<[number, string]> = docAtStart.cues.map((c) => [c.t, c.en || c.zh || ""]);
        const raw = await client.chat(
          overviewSystem(settings().lang),
          overviewUser(metaAtStart.show, titleAtStart, "", lines, docAtStart.audio_secs),
          { signal: ctrl.signal },
        );
        if (
          overviewActive !== gen ||
          ctrl.signal.aborted ||
          docAtStart !== transcriptDoc() ||
          epAtStart !== currentEpisodeId()
        ) {
          return;
        }
        overviewText.set(parseOverview(raw));
      } catch (e: any) {
        if (
          overviewActive !== gen ||
          ctrl.signal.aborted ||
          isAbortError(e) ||
          docAtStart !== transcriptDoc() ||
          epAtStart !== currentEpisodeId()
        ) {
          return;
        }
        overviewError.set(e?.message ?? String(e));
      } finally {
        if (overviewAbort === ctrl) overviewAbort = null;
        if (overviewActive === gen) {
          overviewActive = 0;
          busy.set(false);
        }
      }
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="AI 助手" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 820, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 18 }}>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <Chip label="概览" selected={active === "overview"} testID="ai-tab-overview" onPress={() => tab.set("overview")} />
              <Chip label="思维导图" selected={active === "mindmap"} testID="ai-tab-mindmap" onPress={() => tab.set("mindmap")} />
              <Chip label="问答" selected={active === "ask"} testID="ai-tab-ask" onPress={() => tab.set("ask")} />
              <Chip label="资料库" selected={active === "library"} testID="ai-tab-library" onPress={() => tab.set("library")} />
            </View>

            {active === "overview" ? (
              <View style={{ gap: 16 }}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
                  <Txt size={12.5} tone="dim" testID="ai-overview-source">{ai ? "AI 概览" : "本地提炼"}</Txt>
                  {ready ? (
                    <View role="button" accessibilityLabel="生成概览" testID="ai-overview-generate" onPress={() => void generateOverview()} style={{ height: 30, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                      <Txt size={12.5} weight={600} tone="soft">{busy() ? "生成中" : ai ? "重新生成" : "AI 生成"}</Txt>
                    </View>
                  ) : (
                    <View role="button" accessibilityLabel="配置模型" testID="ai-overview-config" onPress={() => openScreen("ai-settings")} style={{ height: 30, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                      <Txt size={12.5} weight={600} tone="soft">配置模型</Txt>
                    </View>
                  )}
                </View>
                {overviewError() ? <Txt size={13} tone="danger" testID="ai-overview-error">{overviewError()}</Txt> : null}
                <Txt size={20} weight={700} leading={28} testID="ai-overview-line">{shown.one_line}</Txt>
                <View style={{ gap: 10 }}>
                  {shown.points.map((pt, i) => (
                    <View style={{ flexDirection: "row", gap: 10 }}>
                      <Txt size={12.5} font="mono" tone="accent" style={{ width: 42 }}>{clock(pt.at)}</Txt>
                      <Txt size={14.5} leading={22} tone="soft" style={{ flex: 1 }}>{pt.text}</Txt>
                    </View>
                  ))}
                </View>
                {mentions.length > 0 ? (
                  <View style={{ gap: 6 }}>
                    <Txt size={12.5} tone="muted">提及</Txt>
                    <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                      {mentions.map((m, i) => (
                        <Txt size={12.5} tone="soft">{`${m.kind} · ${m.name}`}</Txt>
                      ))}
                    </View>
                  </View>
                ) : null}
              </View>
            ) : null}

            {active === "mindmap" ? (
              <View style={{ gap: 14 }}>
                <Txt size={14} tone="muted" testID="ai-mindmap-title">{title}</Txt>
                <View style={{ gap: 14 }}>
                  {map.branches.map((b, i) => (
                    <View style={{ gap: 6 }}>
                      <View style={{ flexDirection: "row", gap: 10 }}>
                        <Txt size={12.5} font="mono" tone="accent" style={{ width: 42 }}>{clock(b.t)}</Txt>
                        <Txt size={15.5} weight={700} style={{ flex: 1 }} testID={`ai-mindmap-branch-${i}`}>{b.label}</Txt>
                      </View>
                      {b.children.map((c, j) => (
                        <View style={{ flexDirection: "row", gap: 10, paddingLeft: 24 }}>
                          <Txt size={12} font="mono" tone="dim" style={{ width: 42 }}>{clock(c.t)}</Txt>
                          <Txt size={14} leading={21} tone="soft" style={{ flex: 1 }}>{c.label}</Txt>
                        </View>
                      ))}
                    </View>
                  ))}
                </View>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  <View role="button" accessibilityLabel="复制 Markdown" testID="ai-mindmap-copy-md" onPress={() => void copyText("Markdown", mindmapMarkdown(map))} style={{ height: 32, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} tone="soft">复制 Markdown</Txt>
                  </View>
                  <View role="button" accessibilityLabel="复制 SVG" testID="ai-mindmap-copy-svg" onPress={() => void copyText("SVG", mindmapSvg(map))} style={{ height: 32, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                    <Txt size={12.5} weight={600} tone="soft">复制 SVG</Txt>
                  </View>
                </View>
              </View>
            ) : null}

            {active === "ask" ? <AskTab /> : null}
            {active === "library" ? <LibraryTab /> : null}
          </View>
        </Scroll>
      </View>
    );
  };
}
