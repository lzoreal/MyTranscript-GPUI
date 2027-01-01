// Android-first Episode panels: description, chapters, persons, transcript lines, ad ranges.

import { View } from "nsh";
import { openScreen, resolvedTheme, showToast } from "../../store";
import { captureLineExcerpt, currentEpisodeId, transcriptDoc, transcriptMeta } from "../../ai/state";
import { analyzeAds, tagName, type AdRange } from "../../ai/adscan";
import { HeaderTextButton, SectionTitle, ActionPill } from "./ui";
import { Txt } from "../../ui";
import { formatDuration, playEpisodeRef, plainDescription, type EpisodeRef } from "./state";
import { isBookmarked, toggleBookmark } from "../transcript/transcriptState";

let adCacheDoc: any = null;
let adCacheRanges: AdRange[] = [];

function adsFor(doc: any): AdRange[] {
  if (adCacheDoc === doc) return adCacheRanges;
  try {
    adCacheRanges = analyzeAds(doc.cues.map((c: any) => [c.t, c.end, c.en || c.zh || ""] as [number, number, string]));
  } catch {
    adCacheRanges = [];
  }
  adCacheDoc = doc;
  return adCacheRanges;
}

export function EpisodePanels(props: { episode: EpisodeRef }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { sub, item } = props.episode;
    const desc = plainDescription(item.description || "");
    const chapters = [...(item.chapters || [])].sort((a, b) => a.startSec - b.startSec);
    const persons = item.persons || [];
    const meta = transcriptMeta();
    const doc = transcriptDoc();
    const epId = currentEpisodeId();
    const belongs = Boolean(doc.cues.length) && meta.title === item.title && (!meta.show || !sub.title || meta.show === sub.title);

    return (
      <View style={{ gap: 18 }}>
        {chapters.length > 0 ? (
          <View style={{ gap: 6 }}>
            <SectionTitle title="章节" trailing={<Txt size={12} tone="dim">{`${chapters.length} 章`}</Txt>} />
            {chapters.map((ch, i) => (
              <View
                role="button"
                accessibilityLabel={`播放章节 ${ch.title}`}
                testID={`episode-chapter-${i}`}
                onPress={() => playEpisodeRef(props.episode, { openPlayer: false, startAt: ch.startSec })}
                style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 8 }}
              >
                <Txt size={12} tone="accent" font="mono" style={{ width: 46 }}>
                  {formatDuration(ch.startSec) || "0:00"}
                </Txt>
                <Txt size={14} tone="soft" style={{ flex: 1 }} leading={20} numberOfLines={2}>
                  {ch.title}
                </Txt>
              </View>
            ))}
          </View>
        ) : null}

        {persons.length > 0 ? (
          <View style={{ gap: 4 }}>
            <SectionTitle title="人物" />
            {persons.map((person: any, i: number) => (
              <View style={{ flexDirection: "row", alignItems: "baseline", gap: 10, paddingVertical: 4 }}>
                <Txt size={14} weight={600}>
                  {person.name}
                </Txt>
                {person.role ? (
                  <Txt size={12.5} tone="dim">
                    {person.role}
                  </Txt>
                ) : null}
              </View>
            ))}
          </View>
        ) : null}

        {desc ? (
          <View style={{ gap: 6 }}>
            <SectionTitle title="节目说明" />
            <Txt size={13.5} tone="soft" leading={22}>
              {desc}
            </Txt>
          </View>
        ) : null}

        {belongs ? (
          <View style={{ gap: 8 }}>
            <SectionTitle title="文字稿" trailing={<HeaderTextButton label="全文" testID="episode-transcript-open" onPress={() => openScreen("transcript")} />} />
            {doc.cues.slice(0, 4).map((cue, i) => {
              const marked = isBookmarked(epId, cue.t);
              return (
                <View testID={`episode-cue-${i}`} style={{ gap: 4, paddingVertical: 6 }}>
                  <Txt size={12} tone="dim" font="mono">
                    {formatDuration(cue.t) || "0:00"}
                  </Txt>
                  <Txt size={14} leading={21}>
                    {cue.en}
                  </Txt>
                  {cue.zh ? (
                    <Txt size={12.5} tone="muted" leading={19}>
                      {cue.zh || ""}
                    </Txt>
                  ) : null}
                  <View style={{ flexDirection: "row", gap: 8, paddingTop: 2 }}>
                    <ActionPill
                      label={marked ? "已书签" : "书签"}
                      small
                      active={marked}
                      testID={`episode-cue-bookmark-${i}`}
                      onPress={() => {
                        const added = toggleBookmark({
                          episodeId: epId,
                          startSec: cue.t,
                          quote: cue.en || cue.zh || "",
                          zh: cue.zh || "",
                          source: `${meta.show || sub.title} · ${item.title}`,
                        });
                        showToast(added ? "已加书签" : "已移除书签");
                      }}
                    />
                    <ActionPill
                      label="摘录"
                      small
                      testID={`episode-cue-excerpt-${i}`}
                      onPress={() => {
                        const ex = captureLineExcerpt(i);
                        showToast(ex ? "已摘录" : "这句没有可摘录的文字");
                      }}
                    />
                  </View>
                </View>
              );
            })}
            {doc.cues.length > 4 ? (
              <Txt size={12} tone="dim">
                {`还有 ${doc.cues.length - 4} 句，打开全文查看。`}
              </Txt>
            ) : null}
          </View>
        ) : (
          <View style={{ gap: 6 }}>
            <SectionTitle title="文字稿" trailing={<HeaderTextButton label="转写" testID="episode-transcript-entry" onPress={() => openScreen("transcript")} />} />
            <Txt size={12.5} tone="dim" leading={19}>
              这一集暂无文字稿
            </Txt>
          </View>
        )}

        {belongs && adsFor(doc).length > 0 ? (
          <View style={{ gap: 6 }}>
            <SectionTitle title="广告片段" trailing={<Txt size={12} tone="dim">{`${adsFor(doc).length} 段`}</Txt>} />
            {adsFor(doc).map((ad, i) => (
              <View style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 6 }}>
                <View style={{ flex: 1, gap: 2 }}>
                  <Txt size={12} tone="accent" font="mono">
                    {`${tagName(ad)} · ${formatDuration(ad.start) || "0:00"} – ${formatDuration(ad.end) || "0:00"}`}
                  </Txt>
                  {ad.why ? (
                    <Txt size={12} tone="dim" numberOfLines={2}>
                      {ad.why}
                    </Txt>
                  ) : null}
                </View>
                <ActionPill
                  label="跳到结尾"
                  small
                  testID={`episode-ad-skip-${i}`}
                  onPress={() => playEpisodeRef(props.episode, { openPlayer: false, startAt: ad.end })}
                />
              </View>
            ))}
          </View>
        ) : null}
      </View>
    );
  };
}

