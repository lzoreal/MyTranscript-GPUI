// Android 原生 AI 助手页：单集概览、思维导图、单集问答与跨集资料库检索。
// 领域逻辑全部复用 src/ai/**；未配置模型时如实展示未配置状态与配置入口。
import { Scroll, View, signal } from "nsh";
import { goBack, openScreen, resolvedTheme, track } from "../../store";
import { ScreenHeader, Txt } from "../../ui";
import { createHttpChatClient } from "../../ai/llm";
import { buildMindMap, mindmapMarkdown, mindmapSvg } from "../../ai/mindmap";
import { extractMentions, overviewSystem, overviewUser, parseOverview, type Overview } from "../../ai/overview";
import { askEpisode, askLibrary, clockLabel, splitCitations, splitLibraryCitations, type AskCue, type LibHit } from "../../ai/ask";
import { hitSourceLine, libraryCorpus, uniqueLibraryHits } from "../../ai/library";
import { archivedTranscripts, copyText, localOverview, settings, transcriptDoc, transcriptMeta } from "../../ai/state";
import { ActionChip } from "../transcript/AndroidUi";
import { PillButton } from "../settings/parts";
import { ANDROID_DANGER, PillInput, errorText, llmModelReady } from "./parts";

const activeTab = signal<"overview" | "mindmap" | "ask" | "library">("overview");
const question = signal("");
const answer = signal<{ text: string; error?: string } | null>(null);
const askBusy = signal(false);
const libQuestion = signal("");
const libAnswer = signal<{ text: string; error?: string } | null>(null);
const libHits = signal<LibHit[]>([]);
const libSearched = signal(false);
const libBusy = signal(false);
const overviewText = signal<Overview | null>(null);
const overviewError = signal<string | null>(null);
const overviewBusy = signal(false);

function AskTab() {
  return () => {
    const ready = llmModelReady();
    const doc = transcriptDoc();
    const ans = answer();
    if (!ready) {
      return (
        <View style={{ gap: 14 }} testID="ai-ask-panel">
          <Txt size={14} tone="muted" testID="ai-ask-unconfigured">未配置 AI 模型</Txt>
          <PillButton label="配置模型" primary testID="ai-ask-open-settings" onPress={() => openScreen("ai-settings")} />
        </View>
      );
    }
    const suggestions = ["这集的核心观点是什么？", "有哪些值得记下来的方法或例子？"];
    const submit = async (q: string) => {
      const text = q.trim();
      if (!text || askBusy()) return;
      question.set(text);
      askBusy.set(true);
      answer.set(null);
      try {
        const cues: AskCue[] = doc.cues.map((c) => [c.t, c.end, c.en || c.zh || "", c.zh ?? ""] as AskCue);
        const prompt = askEpisode(cues, text);
        const http = createHttpChatClient(settings().llm);
        const raw = await http.chat(prompt.system, prompt.user);
        answer.set({ text: raw.trim() });
      } catch (e: any) {
        answer.set({ text: "", error: errorText(e) });
      } finally {
        askBusy.set(false);
      }
    };
    return (
      <View style={{ gap: 12 }} testID="ai-ask-panel">
        <PillInput
          testID="ai-ask-input"
          value={question()}
          placeholder="问这一集"
          onChange={(v) => question.set(v)}
          onSubmit={() => void submit(question())}
        />
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
          {suggestions.map((sg, i) => (
            <ActionChip label={sg} testID={`ai-ask-suggestion-${i}`} height={32} onPress={() => void submit(sg)} />
          ))}
        </View>
        <PillButton label={askBusy() ? "思考中" : "提问"} primary disabled={askBusy()} testID="ai-ask-send" onPress={() => void submit(question())} />
        {ans?.error ? (
          <Txt size={13.5} weight={500} color={ANDROID_DANGER} testID="ai-ask-error">{ans.error}</Txt>
        ) : null}
        {ans && !ans.error && ans.text ? (
          <View testID="ai-ask-answer" style={{ gap: 8 }}>
            {splitCitations(ans.text).map((part) =>
              part[1] === null ? (
                <Txt size={15} leading={24} tone="ink">{part[0]}</Txt>
              ) : (
                <Txt size={12.5} font="mono" weight={600} tone="accent">{`[${part[0]}]`}</Txt>
              ),
            )}
          </View>
        ) : null}
      </View>
    );
  };
}

function LibraryTab() {
  return () => {
    const ready = llmModelReady();
    const corpus = libraryCorpus(transcriptMeta(), transcriptDoc(), archivedTranscripts());
    if (corpus.length === 0) {
      return (
        <View style={{ gap: 14 }} testID="ai-lib-panel">
          <Txt size={14} tone="muted" testID="ai-lib-empty">资料库还没有转写</Txt>
          <PillButton label="打开转写" primary testID="ai-lib-open-transcript" onPress={() => openScreen("transcript")} />
        </View>
      );
    }
    const hits = libHits();
    const ans = libAnswer();
    const submit = async (q: string) => {
      const text = q.trim();
      if (!text || libBusy()) return;
      libQuestion.set(text);
      libBusy.set(true);
      libAnswer.set(null);
      try {
        const prompt = askLibrary(corpus, text);
        const found = uniqueLibraryHits(prompt.hits);
        libHits.set(found);
        libSearched.set(true);
        if (found.length === 0) return;
        if (!ready) return;
        const http = createHttpChatClient(settings().llm);
        const raw = await http.chat(prompt.system, prompt.user);
        libAnswer.set({ text: raw.trim() });
      } catch (e: any) {
        libAnswer.set({ text: "", error: errorText(e) });
      } finally {
        libBusy.set(false);
      }
    };
    return (
      <View style={{ gap: 12 }} testID="ai-lib-panel">
        <Txt size={12.5} tone="dim" testID="ai-lib-count">{`资料库 ${corpus.length} 集`}</Txt>
        {!ready ? (
          <View style={{ flexDirection: "row", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
            <Txt size={13} tone="muted" testID="ai-lib-unconfigured">未配置 AI 模型，仅显示检索来源</Txt>
            <ActionChip label="配置模型" testID="ai-lib-open-settings" height={32} onPress={() => openScreen("ai-settings")} />
          </View>
        ) : null}
        <PillInput
          testID="ai-lib-input"
          value={libQuestion()}
          placeholder="问资料库"
          onChange={(v) => libQuestion.set(v)}
          onSubmit={() => void submit(libQuestion())}
        />
        <PillButton
          label={libBusy() ? "思考中" : ready ? "提问" : "检索"}
          primary
          disabled={libBusy()}
          testID="ai-lib-send"
          onPress={() => void submit(libQuestion())}
        />
        {libSearched() && hits.length === 0 ? <Txt size={13.5} tone="muted" testID="ai-lib-nomatch">没有找到相关片段</Txt> : null}
        {ans?.error ? <Txt size={13.5} weight={500} color={ANDROID_DANGER} testID="ai-lib-error">{ans.error}</Txt> : null}
        {ans && !ans.error && ans.text ? (
          <View testID="ai-lib-answer" style={{ gap: 8 }}>
            {splitLibraryCitations(ans.text).map((part) =>
              part[1] === null ? (
                <Txt size={15} leading={24} tone="ink">{part[0]}</Txt>
              ) : (
                <Txt size={12.5} font="mono" weight={600} tone="accent">{`[${part[1][0]} ${clockLabel(part[1][1])}]`}</Txt>
              ),
            )}
          </View>
        ) : null}
        {hits.length > 0 ? (
          <View style={{ gap: 12 }} testID="ai-lib-hits">
            <Txt size={12.5} tone="muted">来源</Txt>
            {hits.map((h, i) => (
              <View style={{ gap: 3 }} testID={`ai-lib-hit-${i}`}>
                <Txt size={12} font="mono" weight={600} tone="accent">{hitSourceLine(h)}</Txt>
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

export function AndroidAiPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const active = activeTab();
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const title = track()?.title ?? meta.title;
    const local = localOverview(doc);
    const ai = overviewText();
    const map = buildMindMap(title, [], doc.cues.map((c) => [c.t, c.en || c.zh || ""] as [number, string]));
    const ready = llmModelReady();
    const shown = ai ?? local;
    const mentions = shown.mentions.length ? shown.mentions : extractMentions(doc.cues.map((c) => c.en).join(" "));

    const generateOverview = async () => {
      if (!ready || overviewBusy()) return;
      overviewBusy.set(true);
      overviewError.set(null);
      try {
        const client = createHttpChatClient(settings().llm);
        const lines: Array<[number, string]> = doc.cues.map((c) => [c.t, c.en || c.zh || ""]);
        const raw = await client.chat(overviewSystem(settings().lang), overviewUser(meta.show, title, "", lines, doc.audio_secs));
        overviewText.set(parseOverview(raw));
      } catch (e: any) {
        overviewError.set(errorText(e));
      } finally {
        overviewBusy.set(false);
      }
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID="android-ai-page">
        <ScreenHeader title="AI 助手" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 4, paddingBottom: 150, gap: 18 }}>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <ActionChip label="概览" selected={active === "overview"} testID="ai-tab-overview" height={34} onPress={() => activeTab.set("overview")} />
              <ActionChip label="思维导图" selected={active === "mindmap"} testID="ai-tab-mindmap" height={34} onPress={() => activeTab.set("mindmap")} />
              <ActionChip label="问答" selected={active === "ask"} testID="ai-tab-ask" height={34} onPress={() => activeTab.set("ask")} />
              <ActionChip label="资料库" selected={active === "library"} testID="ai-tab-library" height={34} onPress={() => activeTab.set("library")} />
            </View>

            {active === "overview" ? (
              <View style={{ gap: 16 }} testID="ai-overview-panel">
                <View style={{ flexDirection: "row", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
                  <Txt size={12.5} tone="dim" testID="ai-overview-source">{ai ? "AI 概览" : "本地提炼"}</Txt>
                  {ready ? (
                    <ActionChip
                      label={overviewBusy() ? "生成中" : ai ? "重新生成" : "AI 生成"}
                      testID="ai-overview-generate"
                      height={32}
                      disabled={overviewBusy()}
                      onPress={() => void generateOverview()}
                    />
                  ) : (
                    <ActionChip label="配置模型" testID="ai-overview-config" height={32} onPress={() => openScreen("ai-settings")} />
                  )}
                </View>
                {overviewError() ? <Txt size={13} weight={500} color={ANDROID_DANGER} testID="ai-overview-error">{overviewError()}</Txt> : null}
                <Txt size={20} weight={700} leading={28} testID="ai-overview-line">{shown.one_line}</Txt>
                <View style={{ gap: 12 }}>
                  {shown.points.map((pt) => (
                    <View style={{ flexDirection: "row", gap: 10 }}>
                      <Txt size={12.5} font="mono" weight={600} tone="accent" style={{ width: 42 }}>{clockLabel(pt.at)}</Txt>
                      <Txt size={14.5} leading={22} tone="soft" style={{ flex: 1 }}>{pt.text}</Txt>
                    </View>
                  ))}
                </View>
                {mentions.length > 0 ? (
                  <View style={{ gap: 6 }}>
                    <Txt size={12.5} tone="muted">提及</Txt>
                    <View style={{ flexDirection: "row", gap: 10, flexWrap: "wrap" }}>
                      {mentions.map((m) => (
                        <Txt size={12.5} tone="soft">{`${m.kind} · ${m.name}`}</Txt>
                      ))}
                    </View>
                  </View>
                ) : null}
              </View>
            ) : null}

            {active === "mindmap" ? (
              <View style={{ gap: 14 }} testID="ai-mindmap-panel">
                <Txt size={14} tone="muted" testID="ai-mindmap-title">{title}</Txt>
                <View style={{ gap: 16 }}>
                  {map.branches.map((b, i) => (
                    <View style={{ gap: 6 }}>
                      <View style={{ flexDirection: "row", gap: 10 }}>
                        <Txt size={12.5} font="mono" weight={600} tone="accent" style={{ width: 42 }}>{clockLabel(b.t)}</Txt>
                        <Txt size={15.5} weight={700} style={{ flex: 1 }} testID={`ai-mindmap-branch-${i}`}>{b.label}</Txt>
                      </View>
                      {b.children.map((c) => (
                        <View style={{ flexDirection: "row", gap: 10, paddingLeft: 24 }}>
                          <Txt size={12} font="mono" tone="dim" style={{ width: 42 }}>{clockLabel(c.t)}</Txt>
                          <Txt size={14} leading={21} tone="soft" style={{ flex: 1 }}>{c.label}</Txt>
                        </View>
                      ))}
                    </View>
                  ))}
                </View>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  <ActionChip
                    label="复制 Markdown"
                    testID="ai-mindmap-copy-md"
                    height={34}
                    onPress={() => void copyText("Markdown", mindmapMarkdown(map))}
                  />
                  <ActionChip
                    label="复制 SVG"
                    testID="ai-mindmap-copy-svg"
                    height={34}
                    onPress={() => void copyText("SVG", mindmapSvg(map))}
                  />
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
