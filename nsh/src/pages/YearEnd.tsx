import { Scroll, View, signal } from "nsh";
import { goBack, resolvedTheme } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
import { buildYearReview, sampleListening, yearReviewText } from "../study/yearreview";
import { hasRealListening, listeningYears } from "../study/listening";
import { listeningLog } from "../study/listening_store";
import { copyText, excerptStore, studyStore } from "../ai/state";

/** Year used for the clearly-labelled sample when no real listening history exists. */
const SAMPLE_YEAR = 2026;
const yearPick = signal<number | null>(null);

export function YearEndPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const log = listeningLog();
    const real = hasRealListening(log);
    const years = real ? listeningYears(log) : [SAMPLE_YEAR];
    const picked = yearPick();
    const year = picked !== null && years.includes(picked) ? picked : years[0];
    const sample = real ? null : sampleListening(year);
    const review = buildYearReview({
      year,
      listening: real ? log.entries : sample!.listening,
      finished: real ? log.finished : sample!.finished,
      excerpts: excerptStore().items,
      study: studyStore(),
    });
    const maxMonth = Math.max(1, ...review.months.map((m) => m.minutes));

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="年度回顾" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 760, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 20 }}>
            <View style={{ gap: 6 }}>
              <Txt font="title" size={28} weight={800} tracking={-0.4} testID="year-title">{`${year} 年度回顾`}</Txt>
              <Txt size={12.5} tone="dim" testID="year-sample">{real ? "真实收听记录" : "示例数据"}</Txt>
              {years.length > 1 ? (
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", paddingTop: 2 }}>
                  {years.map((y) => (
                    <Chip label={`${y}`} selected={y === year} testID={`year-pick-${y}`} onPress={() => yearPick.set(y)} />
                  ))}
                </View>
              ) : null}
            </View>

            <View style={{ flexDirection: "row", gap: 26, flexWrap: "wrap" }}>
              {[
                [String(review.minutes), "分钟"],
                [String(review.episodes), "集"],
                [String(review.shows), "个节目"],
                [String(review.excerptCount), "条摘录"],
              ].map(([num, label], i) => (
                <View style={{ gap: 2 }}>
                  <Txt font="title" size={30} weight={800} color={p.accent} testID={`year-stat-${i}`}>{num}</Txt>
                  <Txt size={12.5} tone="muted">{label}</Txt>
                </View>
              ))}
            </View>

            <Txt size={15} leading={23} tone="soft" testID="year-summary">{review.summary}</Txt>

            <View style={{ gap: 8 }}>
              <Txt size={12.5} tone="muted">按月份（分钟）</Txt>
              <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 6, height: 96 }} testID="year-months">
                {review.months.map((m) => (
                  <View style={{ flex: 1, alignItems: "center", gap: 4 }}>
                    <View style={{ width: "100%", maxWidth: 20, height: Math.max(2, Math.round((m.minutes / maxMonth) * 72)), borderRadius: 4, backgroundColor: m.month === review.busiestMonth ? p.accent : p.panel2 }} />
                    <Txt size={10} tone="dim">{m.month}</Txt>
                  </View>
                ))}
              </View>
            </View>

            {review.topShows.length ? (
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">最常听的节目</Txt>
                {review.topShows.map((s, i) => (
                  <View style={{ flexDirection: "row", justifyContent: "space-between", alignItems: "center" }}>
                    <Txt size={14.5} weight={600}>{s.show}</Txt>
                    <Txt size={12.5} tone="dim">{`${s.minutes} 分钟 · ${s.episodes} 集`}</Txt>
                  </View>
                ))}
              </View>
            ) : null}

            {review.topEpisodes.length ? (
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">听最久的单集</Txt>
                {review.topEpisodes.map((e, i) => (
                  <View style={{ gap: 2 }}>
                    <Txt size={14.5} weight={600}>{e.title}</Txt>
                    <Txt size={12.5} tone="dim">{`${e.show} · ${e.minutes} 分钟`}</Txt>
                  </View>
                ))}
              </View>
            ) : null}

            <View style={{ gap: 6 }}>
              <Txt size={12.5} tone="muted">学习</Txt>
              <Txt size={14} tone="soft">{`生词 ${review.vocabTotal} 条 · 已掌握 ${review.vocabKnown} 条 · 摘录 ${review.excerptWords} 词`}</Txt>
              {review.topWord ? <Txt size={13.5} tone="accent">{`摘录高频词：${review.topWord}`}</Txt> : null}
            </View>

            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <View role="button" accessibilityLabel="复制分享文案" testID="year-copy-share" onPress={() => void copyText("分享文案", review.shareLines.join("\n"))} style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={12.5} weight={600} tone="soft">复制分享文案</Txt>
              </View>
              <View role="button" accessibilityLabel="复制回顾" testID="year-copy-md" onPress={() => void copyText("年度回顾", yearReviewText(review))} style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={12.5} weight={600} tone="soft">复制 Markdown</Txt>
              </View>
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
