import { Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import { goBack, openScreen, resolvedTheme, track } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
import { createHttpChatClient } from "../ai/llm";
import { buildMindMap, mindmapMarkdown, mindmapSvg } from "../ai/mindmap";
import { extractMentions, overviewSystem, overviewUser, parseOverview } from "../ai/overview";
import { askEpisode, splitCitations, type AskCue } from "../ai/ask";
import { copyText, localOverview, settings, transcriptDoc, transcriptMeta } from "../ai/state";

const tab = signal<"overview" | "mindmap" | "ask">("overview");
const question = signal("");
const answer = signal<{ text: string; error?: string } | null>(null);
const overviewText = signal<{ one_line: string; points: Array<{ at: number; text: string }>; mentions: Array<{ kind: string; name: string }> } | null>(null);
const overviewError = signal<string | null>(null);
const busy = signal(false);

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
    const submit = async (q: string) => {
      const text = q.trim();
      if (!text || busy()) return;
      question.set(text);
      busy.set(true);
      answer.set(null);
      try {
        const cues: AskCue[] = doc.cues.map((c) => [c.t, c.end, c.en || c.zh || "", c.zh ?? ""] as AskCue);
        const prompt = askEpisode(cues, text);
        const http = createHttpChatClient(settings().llm);
        const raw = await http.chat(prompt.system, prompt.user);
        answer.set({ text: raw.trim() });
      } catch (e: any) {
        answer.set({ text: "", error: e?.message ?? String(e) });
      } finally {
        busy.set(false);
      }
    };
    return (
      <View style={{ gap: 12 }}>
        <Input
          testID="ai-ask-input"
          value={question()}
          placeholder="问这一集"
          onChange={(e: { value: string }) => question.set(e.value)}
          style={{ height: 44, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 15, fontFamily: r.typography.ui }}
        />
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
          {suggestions.map((sg, i) => (
            <Chip label={sg} testID={`ai-ask-suggestion-${i}`} onPress={() => void submit(sg)} />
          ))}
        </View>
        <View
          role="button"
          accessibilityLabel="提问"
          testID="ai-ask-send"
          onPress={() => void submit(question())}
          style={{ alignSelf: "flex-start", height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        >
          <Txt size={13.5} weight={600} color={p.on_accent}>{busy() ? "思考中" : "提问"}</Txt>
        </View>
        {ans?.error ? (
          <Txt size={13.5} tone="danger" testID="ai-ask-error">{ans.error}</Txt>
        ) : null}
        {ans && !ans.error ? (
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
      </View>
    );
  };
}

export function AiPage() {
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
      if (!ready || busy()) return;
      busy.set(true);
      overviewError.set(null);
      try {
        const client = createHttpChatClient(settings().llm);
        const lines: Array<[number, string]> = doc.cues.map((c) => [c.t, c.en || c.zh || ""]);
        const raw = await client.chat(overviewSystem(settings().lang), overviewUser(meta.show, title, "", lines, doc.audio_secs));
        overviewText.set(parseOverview(raw));
      } catch (e: any) {
        overviewError.set(e?.message ?? String(e));
      } finally {
        busy.set(false);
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
          </View>
        </Scroll>
      </View>
    );
  };
}
