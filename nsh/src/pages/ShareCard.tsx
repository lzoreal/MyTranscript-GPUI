import { Image, Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import { goBack, playback, resolvedTheme } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
import { shareCardSvg, shareCardText, shareCardFilename, shareCardPngFilename, type ShareCardKind } from "../transcript/sharecard";
import { PNG_UNSUPPORTED_MESSAGE, shareCardPng } from "../transcript/sharepng";
import { copyText, transcriptDoc, transcriptMeta } from "../ai/state";
import { saveBytesFile } from "../ai/files";

const kind = signal<ShareCardKind>("share");
const enDraft = signal<string | null>(null);
const zhDraft = signal<string | null>(null);
const pngNote = signal<string | null>(null);
const pngBusy = signal(false);

export function ShareCardPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const current = playback().current;
    let idx = 0;
    for (let i = 0; i < doc.cues.length; i++) if (doc.cues[i].t <= current + 0.05) idx = i;
    const cue = doc.cues[idx];
    const en = enDraft() ?? (cue?.en || cue?.zh || "");
    const zh = zhDraft() ?? (cue?.zh ?? "");
    const k = kind();
    const card = { kind: k, show: meta.show, title: meta.title, en, zh, time: `${Math.floor((cue?.t ?? 0) / 60)}:${String(Math.floor((cue?.t ?? 0) % 60)).padStart(2, "0")}`, stem: `share-${idx + 1}` };
    const svg = shareCardSvg(card);
    const previewSrc = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
    const savePng = async () => {
      pngNote.set(null);
      pngBusy.set(true);
      try {
        const bytes = await shareCardPng(card);
        const ok = await saveBytesFile(shareCardPngFilename(card), bytes);
        pngNote.set(ok ? "已保存 PNG" : "未保存 PNG");
      } catch (e: any) {
        const code = typeof e?.code === "string" ? e.code : "";
        const msg = String(e?.message ?? e ?? "");
        if (code === "ERR_FEATURE_UNAVAILABLE_ON_PLATFORM" || msg.includes("FEATURE_UNAVAILABLE")) pngNote.set(PNG_UNSUPPORTED_MESSAGE);
        else pngNote.set("PNG 导出失败，已保留 SVG");
      } finally {
        pngBusy.set(false);
      }
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="分享卡片" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 760, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 16 }}>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <Chip label="当前句" selected={k === "share"} testID="share-kind-share" onPress={() => kind.set("share")} />
              <Chip label="金句" selected={k === "quote"} testID="share-kind-quote" onPress={() => kind.set("quote")} />
            </View>
            <View style={{ aspectRatio: k === "quote" ? 0.8 : 1, width: "100%", maxWidth: 420, alignSelf: "center", borderRadius: 14, overflow: "hidden", backgroundColor: "#101216" }}>
              <Image src={previewSrc} style={{ width: "100%", height: "100%" }} testID="share-preview" />
            </View>
            <View style={{ gap: 6 }}>
              <Txt size={12.5} tone="muted">原文</Txt>
              <Input
                testID="share-en-input"
                value={en}
                onChange={(e: { value: string }) => enDraft.set(e.value)}
                style={{ minHeight: 42, paddingHorizontal: 14, paddingVertical: 8, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
              />
              <Txt size={12.5} tone="muted">译文</Txt>
              <Input
                testID="share-zh-input"
                value={zh}
                onChange={(e: { value: string }) => zhDraft.set(e.value)}
                style={{ minHeight: 42, paddingHorizontal: 14, paddingVertical: 8, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
              />
            </View>
            <Txt size={12.5} tone="dim" testID="share-meta">{`${card.time} · ${meta.show}`}</Txt>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <View role="button" accessibilityLabel="复制文案" testID="share-copy-text" onPress={() => void copyText("文案", shareCardText(card))} style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={12.5} weight={600} tone="soft">复制文案</Txt>
              </View>
              <View role="button" accessibilityLabel="复制 SVG" testID="share-copy-svg" onPress={() => void copyText("SVG", svg)} style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={12.5} weight={600} tone="soft">复制 SVG</Txt>
              </View>
              <View role="button" accessibilityLabel="保存 PNG" testID="share-save-png" onPress={() => void savePng()} style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={12.5} weight={600} color={p.on_accent}>{pngBusy() ? "导出中" : "保存 PNG"}</Txt>
              </View>
              <View role="button" accessibilityLabel="保存 SVG" testID="share-save-svg" onPress={() => void saveBytesFile(shareCardFilename(card), svg)} style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={12.5} weight={600} tone="soft">保存 SVG</Txt>
              </View>
            </View>
            {pngNote() ? <Txt size={12.5} tone="dim" testID="share-png-note">{pngNote()}</Txt> : null}
          </View>
        </Scroll>
      </View>
    );
  };
}
