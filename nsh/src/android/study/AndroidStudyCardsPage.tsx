// Android 学习卡片页（对齐旧 ExpressiveCards.kt / PluginCardsScreen）：
// 从当前在播单集的文字稿里均匀挑 4 句中英文完整的句子做卡片，四态齐全。

import { View, effect } from "nsh";
import { openScreen, resolvedTheme, track } from "../../store";
import { Txt } from "../../ui";
import { clockLabel } from "../../transcript/document";
import { currentEpisodeId, transcriptDoc, transcriptMeta } from "../../ai/state";
import { ActionPill, AndroidPage, EpisodeCover } from "../library/ui";
import { bootStudyCardsPref, pickStudyCards, setStudyCardsEnabled, studyCardsEnabled } from "./cards";
import { reloadSavedTranscript, trLoadError, trLoading, transferError } from "../transcript/transcriptTransfer";
import { seekToTranscriptTime } from "../transcript/transcriptPlayback";

export function AndroidStudyCardsPage() {
  effect(() => {
    queueMicrotask(() => {
      void bootStudyCardsPref();
      if (transcriptDoc().cues.length === 0 && !trLoading()) void reloadSavedTranscript({ silent: true });
    });
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const enabled = studyCardsEnabled();
    const t = track();
    const meta = transcriptMeta();
    const doc = transcriptDoc();
    const epId = currentEpisodeId();
    const hasEpisode = !!t || !!meta.show || !!meta.title;
    const title = meta.title || t?.title || "当前单集";
    const showName = meta.show || t?.subtitle || "";
    const cards = enabled && hasEpisode ? pickStudyCards(doc.cues, 4) : [];
    const loading = trLoading() && doc.cues.length === 0;
    const error = trLoadError() || transferError();
    const artwork = t?.artwork;
    return (
      <AndroidPage title="学习卡片" testID="android-cards-page">
        {!enabled ? (
          <View testID="cards-disabled" style={{ paddingTop: 18, gap: 14, alignItems: "flex-start" }}>
            <Txt size={14} weight={500} color={p.muted} leading={21}>
              学习卡片已停用
            </Txt>
            <ActionPill testID="cards-enable" label="重新启用学习卡片" primary onPress={() => setStudyCardsEnabled(true)} />
          </View>
        ) : !hasEpisode ? (
          <View testID="cards-no-episode" style={{ paddingTop: 18, gap: 14, alignItems: "flex-start" }}>
            <Txt size={14} weight={500} color={p.muted}>
              还没有选中的单集
            </Txt>
            <ActionPill testID="cards-go-discover" label="去发现" onPress={() => openScreen("android-discover")} />
          </View>
        ) : loading ? (
          <View testID="cards-loading" style={{ paddingTop: 18, gap: 12 }}>
            <Txt size={13.5} weight={500} tone="muted">
              正在加载文字稿…
            </Txt>
            <View style={{ height: 12, width: "72%", borderRadius: 6, backgroundColor: p.panel2 }} />
            <View style={{ height: 12, width: "48%", borderRadius: 6, backgroundColor: p.panel2 }} />
          </View>
        ) : error && doc.cues.length === 0 ? (
          <View testID="cards-error" style={{ paddingTop: 18, gap: 14, alignItems: "flex-start" }}>
            <Txt size={13} weight={500} color={p.muted} leading={19}>
              {error}
            </Txt>
            <ActionPill testID="cards-retry" label="重试加载文字稿" onPress={() => void reloadSavedTranscript()} />
          </View>
        ) : (
          <View style={{ gap: 0 }}>
            <View testID="cards-head" style={{ flexDirection: "row", alignItems: "center", paddingTop: 8, paddingBottom: 6, gap: 14 }}>
              <EpisodeCover title={title} artwork={artwork} toneId={epId} size={56} radius={6} />
              <View style={{ flex: 1, gap: 4 }}>
                <Txt size={16} weight={600} color={p.ink} tracking={-0.2} leading={22} numberOfLines={2}>
                  {title}
                </Txt>
                {showName ? (
                  <Txt size={12} weight={500} tone="dim" numberOfLines={1}>
                    {showName}
                  </Txt>
                ) : null}
              </View>
            </View>
            {doc.cues.length > 0 && cards.length === 0 ? (
              <Txt size={14} weight={500} color={p.muted} leading={21} style={{ paddingTop: 18 }} testID="cards-empty">
                这一集的文字稿没有可用来做卡片的中英文句子
              </Txt>
            ) : null}
            {cards.map((card, i) => (
              <View testID={`card-${i}`} style={{ paddingTop: 20, gap: 0 }}>
                <Txt size={17} weight={600} color={p.ink} tracking={-0.2} leading={25} numberOfLines={4}>
                  {`“${card.en}”`}
                </Txt>
                {card.zh ? (
                  <Txt size={13} weight={500} color={p.muted} leading={20} numberOfLines={2} style={{ marginTop: 7 }}>
                    {card.zh}
                  </Txt>
                ) : null}
                <View style={{ flexDirection: "row", alignItems: "center", marginTop: 8, gap: 8 }}>
                  <Txt size={12} weight={500} tone="dim" numberOfLines={1} style={{ flex: 1 }}>
                    {`${showName || "当前节目"} · ${clockLabel(card.t)}`}
                  </Txt>
                  <View
                    role="button"
                    accessibilityLabel={`去听 ${clockLabel(card.t)}`}
                    testID={`card-play-${i}`}
                    onPress={() => {
                      seekToTranscriptTime(card.t);
                      openScreen("player");
                    }}
                    style={{ paddingHorizontal: 8, paddingVertical: 7, borderRadius: 10 } as any}
                  >
                    <Txt size={12.5} weight={600} color={p.accent}>
                      去听
                    </Txt>
                  </View>
                </View>
              </View>
            ))}
          </View>
        )}
      </AndroidPage>
    );
  };
}
