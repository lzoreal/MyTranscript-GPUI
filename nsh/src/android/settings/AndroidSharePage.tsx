// Android 分享卡片页：原生预览 + 平台分享（文本/文件）与剪贴板兜底，空态如实展示。
import { Scroll, View, effect, signal, untracked } from "nsh";
import { Input } from "nsh/base";
import { goBack, openScreen, playback, resolvedTheme } from "../../store";
import { Chip, IconButton, ScreenHeader, Txt } from "../../ui";
import { shareCardFilename, shareCardPngFilename, shareCardSvg, shareCardText, type ShareCardKind } from "../../transcript/sharecard";
import { PNG_UNSUPPORTED_MESSAGE, shareCardPng } from "../../transcript/sharepng";
import { copyText, transcriptDoc, transcriptMeta } from "../../ai/state";
import { shareFile, shareText } from "../../platform/android";
import { bytesToBase64 } from "../../plugins/base64";
import { PillButton } from "./parts";

const kind = signal<ShareCardKind>("share");
const cueSel = signal<number | null>(null);
const enDraft = signal<{ idx: number; value: string } | null>(null);
const zhDraft = signal<{ idx: number; value: string } | null>(null);
const busy = signal<"text" | "png" | "svg" | null>(null);
const note = signal<string | null>(null);

function clock(t: number): string {
  return `${Math.floor(t / 60)}:${String(Math.floor(t % 60)).padStart(2, "0")}`;
}

function SharePreview(props: { kind: ShareCardKind; en: string; zh: string; time: string; show: string; title: string }) {
  return () => {
    const { kind: k, en, zh, time, show, title } = props;
    if (k === "share") {
      return (
        <View
          testID="android-share-preview"
          style={{ aspectRatio: 1, width: "100%", maxWidth: 380, alignSelf: "center", borderRadius: 14, backgroundColor: "#101216", padding: 18, justifyContent: "space-between" }}
        >
          <View style={{ flexDirection: "row", gap: 12, flex: 1 }}>
            <View style={{ width: 3, borderRadius: 2, backgroundColor: "#e9c46a" }} />
            <View style={{ flex: 1, gap: 8 }}>
              <Txt font="title" size={19} weight={700} color="#f4f1ea" leading={26} numberOfLines={6}>
                {en || " "}
              </Txt>
              {zh.trim() ? (
                <Txt size={15} color="#c9c5ba" leading={22} numberOfLines={5}>
                  {zh}
                </Txt>
              ) : null}
            </View>
          </View>
          <View style={{ gap: 3 }}>
            <Txt size={12} color="#9aa0ad" numberOfLines={1}>
              {time}{show ? ` · ${show}` : ""}
            </Txt>
            <Txt size={11} color="#6f7583">MyTranscript · 逐词字幕</Txt>
          </View>
        </View>
      );
    }
    return (
      <View
        testID="android-share-preview"
        style={{
          aspectRatio: 0.8,
          width: "100%",
          maxWidth: 380,
          alignSelf: "center",
          borderRadius: 14,
          backgroundColor: "#15171d",
          backgroundImage: "linear-gradient(160deg, #15171d 0%, #231d14 55%, #3a2a12 100%)",
          padding: 20,
          justifyContent: "space-between",
          gap: 12,
        }}
      >
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View style={{ width: 3, height: 20, borderRadius: 2, backgroundColor: "#e9c46a" }} />
          <Txt size={11.5} weight={600} color="#e9c46a" tracking={1.2}>MYTRANSCRIPT · 金句卡片</Txt>
        </View>
        <View style={{ flex: 1, justifyContent: "center", gap: 10 }}>
          <Txt size={20} color="#f6ead0" leading={30} numberOfLines={5} style={{ fontFamily: "Georgia, serif" }}>
            {en || " "}
          </Txt>
          {zh.trim() ? (
            <Txt size={15} color="#cdbf9f" leading={22} numberOfLines={4}>
              {zh}
            </Txt>
          ) : null}
        </View>
        <View style={{ gap: 5 }}>
          <View style={{ height: 1, backgroundColor: "#e9c46a", opacity: 0.7 }} />
          <Txt size={13} weight={500} color="#e9c46a">{time}</Txt>
          <Txt size={12.5} color="#d8d2c4" numberOfLines={2}>{title || show}</Txt>
          <Txt size={11} color="#8f8674">MyTranscript · 逐词字幕</Txt>
        </View>
      </View>
    );
  };
}

export function AndroidSharePage() {
  effect(() => {
    const reset = () => {
      kind.set("share");
      cueSel.set(null);
      enDraft.set(null);
      zhDraft.set(null);
      busy.set(null);
      note.set(null);
    };
    queueMicrotask(() => untracked(reset));
    return () => untracked(reset);
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const doc = transcriptDoc();
    const meta = transcriptMeta();

    const candidates: number[] = [];
    for (let i = 0; i < doc.cues.length; i++) {
      const c = doc.cues[i];
      if ((c.en || "").trim() || (c.zh || "").trim()) candidates.push(i);
    }

    if (candidates.length === 0) {
      return (
        <View style={{ flex: 1, backgroundColor: p.bg }}>
          <ScreenHeader title="分享卡片" onBack={goBack} />
          <View testID="android-share-empty" style={{ alignItems: "center", paddingVertical: 56, paddingHorizontal: 24, gap: 10 }}>
            <Txt size={17} weight={600} tone="soft">当前没有可分享的字幕</Txt>
            <Txt size={13} tone="muted" align="center">导入或生成字幕后可生成分享卡片</Txt>
            <PillButton label="打开转写" primary testID="android-share-open-transcript" onPress={() => openScreen("transcript")} />
          </View>
        </View>
      );
    }

    const current = playback().current;
    const sel = cueSel();
    let idx = candidates[0];
    if (sel !== null && candidates.includes(sel)) {
      idx = sel;
    } else {
      for (const ci of candidates) {
        if (doc.cues[ci].t <= current + 0.05) idx = ci;
      }
    }
    const pos = candidates.indexOf(idx);
    const cue = doc.cues[idx];
    const en = (enDraft()?.idx === idx ? enDraft()!.value : null) ?? (cue.en || "");
    const zh = (zhDraft()?.idx === idx ? zhDraft()!.value : null) ?? (cue.zh ?? "");
    const k = kind();
    const card = {
      kind: k,
      show: meta.show,
      title: meta.title,
      en,
      zh,
      time: clock(cue.t),
      stem: `share-${idx + 1}`,
    };
    const hasText = en.trim().length > 0 || zh.trim().length > 0;
    const svg = shareCardSvg(card);
    const busyNow = busy();

    const selectCue = (nextPos: number) => {
      if (nextPos < 0 || nextPos >= candidates.length) return;
      cueSel.set(candidates[nextPos]);
      enDraft.set(null);
      zhDraft.set(null);
      note.set(null);
    };

    const doShareText = async () => {
      if (busyNow) return;
      note.set(null);
      busy.set("text");
      try {
        const res = await shareText(shareCardText(card), "分享卡片");
        if (res === "chooser") note.set("已打开系统分享");
        else if (res === "clipboard") note.set("文案已复制");
        else note.set("无法分享");
      } catch {
        note.set("无法分享");
      } finally {
        busy.set(null);
      }
    };

    const doSharePng = async () => {
      if (busyNow) return;
      note.set(null);
      busy.set("png");
      try {
        const bytes = await shareCardPng(card);
        const ok = await shareFile({ name: shareCardPngFilename(card), base64: bytesToBase64(bytes) });
        note.set(ok ? "已打开系统分享" : "当前环境无法分享文件，可改用复制文案");
      } catch (e: any) {
        const code = typeof e?.code === "string" ? e.code : "";
        const msg = String(e?.message ?? e ?? "");
        if (code === "ERR_FEATURE_UNAVAILABLE_ON_PLATFORM" || msg.includes("FEATURE_UNAVAILABLE")) note.set(PNG_UNSUPPORTED_MESSAGE);
        else note.set("PNG 导出失败，可改用 SVG");
      } finally {
        busy.set(null);
      }
    };

    const doShareSvg = async () => {
      if (busyNow) return;
      note.set(null);
      busy.set("svg");
      try {
        const ok = await shareFile({ name: shareCardFilename(card), text: svg });
        if (ok) note.set("已打开系统分享");
        else {
          await copyText("SVG", svg);
          note.set("无法分享文件，SVG 已复制");
        }
      } catch {
        note.set("SVG 导出失败，可改用复制 SVG");
      } finally {
        busy.set(null);
      }
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="分享卡片" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 4, paddingBottom: 150, gap: 16 }}>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <Chip label="当前句" selected={k === "share"} testID="android-share-kind-share" onPress={() => { kind.set("share"); note.set(null); }} />
              <Chip label="金句" selected={k === "quote"} testID="android-share-kind-quote" onPress={() => { kind.set("quote"); note.set(null); }} />
            </View>

            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <IconButton icon="back" label="上一句" testID="android-share-prev" disabled={pos <= 0} onPress={() => selectCue(pos - 1)} color={pos <= 0 ? p.dim : p.soft} />
              <Txt size={12.5} tone="muted" style={{ flex: 1, textAlign: "center" } as any} testID="android-share-position">
                {`${pos + 1} / ${candidates.length} · ${card.time}`}
              </Txt>
              <IconButton icon="chevron-right" label="下一句" testID="android-share-next" disabled={pos >= candidates.length - 1} onPress={() => selectCue(pos + 1)} color={pos >= candidates.length - 1 ? p.dim : p.soft} />
            </View>

            <SharePreview kind={k} en={en} zh={zh} time={card.time} show={meta.show} title={meta.title} />

            <View style={{ gap: 6 }}>
              <Txt size={12.5} tone="muted">原文</Txt>
              <Input
                testID="android-share-en-input"
                value={en}
                onChange={(e: { value: string }) => {
                  enDraft.set({ idx, value: e.value });
                  note.set(null);
                }}
                style={{ minHeight: 44, paddingHorizontal: 14, paddingVertical: 8, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
              />
              <Txt size={12.5} tone="muted">译文</Txt>
              <Input
                testID="android-share-zh-input"
                value={zh}
                onChange={(e: { value: string }) => {
                  zhDraft.set({ idx, value: e.value });
                  note.set(null);
                }}
                style={{ minHeight: 44, paddingHorizontal: 14, paddingVertical: 8, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
              />
            </View>

            {!hasText ? <Txt size={12.5} tone="muted">原文与译文均为空</Txt> : null}

            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <PillButton label={busyNow === "text" ? "分享中" : "分享文案"} primary disabled={!hasText || busyNow !== null} testID="android-share-text" onPress={() => void doShareText()} />
              <PillButton label="复制文案" disabled={!hasText} testID="android-share-copy-text" onPress={() => void copyText("文案", shareCardText(card))} />
              <PillButton label={busyNow === "png" ? "导出中" : "分享 PNG"} disabled={!hasText || busyNow !== null} testID="android-share-png" onPress={() => void doSharePng()} />
              <PillButton label={busyNow === "svg" ? "导出中" : "分享 SVG"} disabled={!hasText || busyNow !== null} testID="android-share-svg" onPress={() => void doShareSvg()} />
              <PillButton label="复制 SVG" disabled={!hasText} testID="android-share-copy-svg" onPress={() => void copyText("SVG", svg)} />
            </View>

            {note() ? <Txt size={12.5} tone="dim" testID="android-share-note">{note()}</Txt> : null}
          </View>
        </Scroll>
      </View>
    );
  };
}
