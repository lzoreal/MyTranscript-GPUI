// Android transcript line row: time, speaker, timed word highlight, vocab underline, lookup tokens.

import { View } from "nsh";
import { playback, resolvedTheme } from "../../store";
import { Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import type { Cue } from "../../transcript/document";
import { clockLabel } from "../../transcript/document";
import { cleanWord, STATUS_IGNORED, STATUS_KNOWN, STATUS_LEARNING } from "../../study/srs";
import { studyStore } from "../../ai/state";
import { readerPrefs, type ReaderMetrics } from "./transcriptState";
import { openWordSheet } from "./WordSheet";
import { Glyph } from "./AndroidUi";

export interface RowMeta {
  episodeId: string;
  episodeTitle: string;
  show: string;
}

interface DisplayToken {
  text: string;
  word: string | null;
  spoken?: boolean;
}

function chunkTokens(text: string): DisplayToken[] {
  const trimmed = text.trim();
  if (!trimmed) return [];
  return trimmed.split(/\s+/).map((raw) => {
    const m = raw.match(/[A-Za-z][A-Za-z'\u2019-]*/);
    const word = m ? cleanWord(m[0]) : null;
    return { text: raw, word };
  });
}

function markColor(status: string | null, dark: boolean): string | null {
  if (status === STATUS_LEARNING) return dark ? "#E2B45A" : "#A36F18";
  if (status === STATUS_KNOWN) return dark ? "#63C89B" : "#2E8A64";
  return null;
}

export function TranscriptRow(props: {
  cue: Cue;
  index: number;
  current: boolean;
  bookmarked: boolean;
  searchHit: "none" | "hit" | "active";
  searchQuery?: string;
  meta: RowMeta;
  speakerLabel: string;
  lookupEnabled: boolean;
  metrics: ReaderMetrics;
  onPress: () => void;
  onLongPress: () => void;
  onRef?: (node: any) => void;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const pref = readerPrefs();
    const study = studyStore();
    const m = props.metrics;
    const c = props.cue;
    const text = c.en || c.zh || "";
    const showZh = !!c.zh && c.en.trim() !== "" && c.zh.trim() !== c.en.trim();
    const bilingual = pref.bilingual;
    const onlyZh = bilingual && pref.trLang === "zh";
    const showEn = !onlyZh;
    const showTrans = bilingual && showZh;

    const rowBg = props.current
      ? alpha(p.accent, dark ? 0.13 : 0.08)
      : props.searchHit === "active"
        ? alpha(p.accent, dark ? 0.16 : 0.11)
        : props.searchHit === "hit"
          ? alpha(p.ink, dark ? 0.05 : 0.035)
          : "transparent";

    const enSize = props.current ? m.currentEnSp : m.normalEnSp;
    const enLine = props.current ? m.currentEnLineSp : m.normalEnLineSp;
    const zhSize = props.current ? m.currentZhSp : m.normalZhSp;
    const zhLine = props.current ? m.currentZhLineSp : m.normalZhLineSp;

    const timed = showEn && pref.wordMode && props.current && c.words.length > 0;
    const rawTokens: DisplayToken[] = timed
      ? c.words.map((w) => ({ text: w.text, word: cleanWord(w.text) }))
      : chunkTokens(text);
    const curSec = props.current ? playback().current : -1;
    if (timed) {
      let lastSpoken = -1;
      for (let i = 0; i < c.words.length; i++) {
        if (c.words[i].s <= curSec + 0.04) lastSpoken = i;
        else break;
      }
      rawTokens.forEach((t, i) => (t.spoken = i <= lastSpoken));
    }

    const renderToken = (tok: DisplayToken, j: number) => {
      const st = tok.word ? study.statusOf(tok.word) : null;
      const underline = markColor(st, dark);
      const ignored = st === STATUS_IGNORED;
      const lookup = props.lookupEnabled && tok.word;
      const enWeight: any = props.current ? 600 : 400;
      const spokenColor = timed && tok.spoken ? p.accent : props.current ? p.ink : p.soft;
      const q = (props.searchQuery ?? "").trim().toLowerCase();
      const matched = !!q && !!tok.word && tok.text.toLowerCase().includes(q);
      const node = (
        <Txt
          size={enSize}
          leading={enLine}
          weight={matched ? 700 : enWeight}
          color={matched ? p.accent : spokenColor}
          style={{
            marginRight: timed && !/[A-Za-z]/.test(tok.text.slice(0, 1)) ? 0 : 4,
            opacity: ignored ? 0.5 : 1,
            ...(underline ? { textDecorationLine: "underline", textDecorationColor: underline } : {}),
          } as any}
        >
          {tok.text}
        </Txt>
      );
      if (!lookup) return node;
      return (
        <View
          role="button"
          testID={`tr-word-${props.index}-${j}`}
          accessibilityLabel={`查词 ${tok.word}`}
          onPress={() =>
            openWordSheet(tok.word!, {
              contextEn: c.en,
              contextZh: c.zh ?? "",
              episodeId: props.meta.episodeId,
              episodeTitle: props.meta.episodeTitle,
              show: props.meta.show,
              startSec: c.t,
            })
          }
        >
          {node}
        </View>
      );
    };

    return (
      <View
        ref={props.onRef}
        testID={`tr-row-${props.index}`}
        accessibilityLabel={`${clockLabel(c.t)} ${text}`}
        accessibilityState={{ selected: props.current }}
        onPress={props.lookupEnabled ? undefined : props.onPress}
        onLongPress={props.onLongPress}
        style={{
          marginHorizontal: 10,
          marginBottom: m.paragraphGapDp,
          paddingHorizontal: 12,
          paddingVertical: 10,
          borderRadius: 16,
          backgroundColor: rowBg,
          ...pressMotion(r),
        } as any}
        activeStyle={props.lookupEnabled ? undefined : ({ opacity: 0.86 } as any)}
      >
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8, marginBottom: 3 }}>
          <Txt size={11.5} font="mono" weight={props.current ? 700 : 500} color={props.current ? p.accent : p.dim}>
            {clockLabel(c.t)}
          </Txt>
          {props.speakerLabel ? (
            <Txt size={11.5} weight={600} color={p.muted} numberOfLines={1} style={{ flex: 1 }}>
              {props.speakerLabel}
            </Txt>
          ) : (
            <View style={{ flex: 1 }} />
          )}
          {props.bookmarked ? <Glyph name="bookmark" size={13} color={p.accent} /> : null}
        </View>
        {showEn ? (
          <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center" }}>
            {rawTokens.map(renderToken)}
          </View>
        ) : null}
        {showTrans ? (
          <Txt
            size={onlyZh ? enSize : zhSize}
            leading={onlyZh ? enLine : zhLine}
            weight={onlyZh ? (props.current ? 600 : 400) : 500}
            color={onlyZh ? (props.current ? p.ink : p.soft) : p.muted}
            style={{ marginTop: showEn ? 4 : 0 }}
          >
            {c.zh}
          </Txt>
        ) : null}
      </View>
    );
  };
}
