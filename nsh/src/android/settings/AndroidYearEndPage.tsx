// Android 年度回顾页：复用 yearreview 纯函数与真实收听/学习/摘录数据，单列布局，空态与错误态如实展示。
import { Scroll, View, effect, signal, untracked } from "nsh";
import { alpha } from "../../theme/color";
import { goBack, navigateTab, resolvedTheme } from "../../store";
import { ScreenHeader, Txt } from "../../ui";
import { shareText } from "../../platform/android";
import { copyText, excerptStore, studyStore } from "../../ai/state";
import { listeningLog } from "../../study/listening_store";
import { hasRealListening, listeningYears } from "../../study/listening";
import { buildYearReview, sampleListening, yearReviewText, type YearReview } from "../../study/yearreview";
import { formatMinutes, PillButton, SectionTitle } from "./parts";

const pickedYear = signal<number | null>(null);
const showSample = signal<boolean>(false);
const actionNote = signal<string | null>(null);

function StatTile(props: { value: string; label: string; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexGrow: 1, flexBasis: "44%", paddingVertical: 12, paddingHorizontal: 14, borderRadius: r.cardRadius, backgroundColor: p.panel2, gap: 3 }}>
        <Txt font="title" size={21} weight={700} testID={props.testID}>{props.value}</Txt>
        <Txt size={12.5} tone="muted">{props.label}</Txt>
      </View>
    );
  };
}

function ListRow(props: { title: string; sub: string }) {
  return () => {
    return (
      <View style={{ paddingVertical: 9, gap: 2 }}>
        <Txt size={14.5} weight={500} numberOfLines={1}>{props.title}</Txt>
        <Txt size={12} tone="muted" numberOfLines={1}>{props.sub}</Txt>
      </View>
    );
  };
}

function ReviewBody(props: { review: YearReview; sample: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const review = props.review;
    const maxMonth = Math.max(1, ...review.months.map((m) => m.minutes));
    return (
      <View style={{ gap: 24 }}>
        <View style={{ gap: 6 }}>
          <Txt size={14} tone={props.sample ? "accent" : "muted"} testID="android-year-end-source">
            {props.sample ? "示例数据" : `${review.year} 年真实记录`}
          </Txt>
          <Txt font="title" size={22} weight={700} leading={30} testID="android-year-end-summary">
            {review.summary}
          </Txt>
        </View>

        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 10 }}>
          <StatTile value={`${review.minutes}`} label="分钟" testID="year-end-minutes" />
          <StatTile value={`${review.episodes}`} label="听过单集" testID="year-end-episodes" />
          <StatTile value={`${review.shows}`} label="节目" testID="year-end-shows" />
          <StatTile value={`${review.finished}`} label="听完记录" testID="year-end-finished" />
        </View>

        <View style={{ gap: 8 }}>
          <SectionTitle label="月份分布" />
          {review.months.map((m) => {
            const pct = m.minutes > 0 ? Math.max(3, Math.round((m.minutes / maxMonth) * 100)) : 0;
            const hot = review.busiestMonth === m.month && m.minutes > 0;
            return (
              <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
                <Txt size={12.5} tone={hot ? "accent" : "muted"} weight={hot ? 600 : 400} style={{ width: 34 }}>
                  {m.month} 月
                </Txt>
                <View style={{ flex: 1, height: 8, borderRadius: 4, backgroundColor: p.panel2, overflow: "hidden" }}>
                  <View style={{ width: `${pct}%`, height: 8, borderRadius: 4, backgroundColor: hot ? p.accent : alpha(p.accent, 0.5) }} />
                </View>
                <Txt size={12} tone={m.minutes > 0 ? "soft" : "dim"} style={{ width: 54, textAlign: "right" } as any}>
                  {m.minutes > 0 ? `${m.minutes} 分` : "—"}
                </Txt>
              </View>
            );
          })}
        </View>

        <View style={{ gap: 2 }}>
          <SectionTitle label="最常听的节目" />
          {review.topShows.length === 0 ? (
            <Txt size={13} tone="muted" style={{ paddingVertical: 8 }}>这一年还没有收听节目</Txt>
          ) : (
            review.topShows.map((s) => <ListRow title={s.show} sub={`${s.minutes} 分钟 · ${s.episodes} 集`} />)
          )}
        </View>

        <View style={{ gap: 2 }}>
          <SectionTitle label="听最久的单集" />
          {review.topEpisodes.length === 0 ? (
            <Txt size={13} tone="muted" style={{ paddingVertical: 8 }}>暂无单集记录</Txt>
          ) : (
            review.topEpisodes.map((e) => <ListRow title={e.title} sub={`${e.show} · ${formatMinutes(e.minutes * 60)}`} />)
          )}
        </View>

        <View style={{ gap: 4 }}>
          <SectionTitle label="学习" />
          <ListRow title={`生词 ${review.vocabTotal} 条 · 已掌握 ${review.vocabKnown} 条`} sub="学习记录" />
          <ListRow title={`摘录 ${review.excerptCount} 条 · ${review.excerptWords} 词`} sub="摘录统计" />
          {review.topWord ? <ListRow title={`高频词：${review.topWord}`} sub="摘录中出现最多" /> : null}
        </View>

        {!props.sample ? (
          <View style={{ gap: 8 }}>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <PillButton
                label="分享文案"
                primary
                testID="android-year-end-share"
                onPress={() => {
                  actionNote.set(null);
                  void shareText(review.shareLines.join("\n"), `${review.year} 年度回顾`)
                    .then((res) => {
                      if (res === "chooser") actionNote.set("已打开系统分享");
                      else if (res === "clipboard") actionNote.set("文案已复制");
                      else actionNote.set("无法分享");
                    })
                    .catch(() => actionNote.set("无法分享"));
                }}
              />
              <PillButton
                label="复制 Markdown"
                testID="android-year-end-copy"
                onPress={() => {
                  actionNote.set(null);
                  void copyText("年度回顾", yearReviewText(review));
                }}
              />
            </View>
            {actionNote() ? (
              <Txt size={12.5} tone="dim" testID="android-year-end-note">{actionNote()}</Txt>
            ) : null}
          </View>
        ) : null}
      </View>
    );
  };
}

export function AndroidYearEndPage() {
  effect(() => {
    const reset = () => {
      pickedYear.set(null);
      showSample.set(false);
      actionNote.set(null);
    };
    queueMicrotask(() => untracked(reset));
    return () => untracked(reset);
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const log = listeningLog();
    const real = hasRealListening(log);
    const sampleMode = !real && showSample();
    const study = studyStore();
    const excerpts = excerptStore().items;

    let years: number[] = [];
    let year = new Date().getFullYear();
    let sourceListening = log.entries;
    let sourceFinished = log.finished;
    let error: string | null = null;
    let review: YearReview | null = null;

    if (sampleMode) {
      const sample = sampleListening(year);
      sourceListening = sample.listening;
      sourceFinished = sample.finished;
    } else if (real) {
      years = listeningYears(log);
      const picked = pickedYear();
      year = picked !== null && years.includes(picked) ? picked : years[0] ?? year;
    }

    if (real || sampleMode) {
      try {
        review = buildYearReview({ year, listening: sourceListening, finished: sourceFinished, excerpts, study });
      } catch (e: any) {
        error = `年度回顾生成失败：${String(e?.message ?? e ?? "数据异常")}`;
      }
    }

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="年度回顾" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 4, paddingBottom: 150, gap: 18 }}>
            {!real && !sampleMode ? (
              <View testID="android-year-end-empty" style={{ alignItems: "center", paddingVertical: 56, gap: 10 }}>
                <Txt size={17} weight={600} tone="soft">还没有真实收听记录</Txt>
                <Txt size={13} tone="muted" align="center">年度回顾基于本机收听、摘录与学习记录</Txt>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", justifyContent: "center", paddingTop: 4 }}>
                  <PillButton label="去听一期" primary testID="android-year-end-go-home" onPress={() => navigateTab("home")} />
                  <PillButton label="查看示例" testID="android-year-end-sample" onPress={() => showSample.set(true)} />
                </View>
              </View>
            ) : (
              <>
                {sampleMode ? (
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
                    <Txt size={12.5} tone="muted" style={{ flex: 1 }}>示例数据仅用于预览版式，不会写入收听记录</Txt>
                    <PillButton label="退出示例" testID="android-year-end-exit-sample" onPress={() => showSample.set(false)} />
                  </View>
                ) : years.length > 1 ? (
                  <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                    {years.map((y) => (
                      <View
                        role="button"
                       
                        accessibilityLabel={`${y} 年`}
                        accessibilityState={{ selected: y === year }}
                        testID={`android-year-end-year-${y}`}
                        onPress={() => {
                          pickedYear.set(y);
                          actionNote.set(null);
                        }}
                        style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: y === year ? p.accent : p.panel2, alignItems: "center", justifyContent: "center" }}
                      >
                        <Txt size={13.5} weight={600} color={y === year ? p.on_accent : p.soft}>{y} 年</Txt>
                      </View>
                    ))}
                  </View>
                ) : null}

                {error ? (
                  <View testID="android-year-end-error" style={{ alignItems: "center", paddingVertical: 40, gap: 10 }}>
                    <Txt size={14} tone="danger">{error}</Txt>
                    <Txt size={12.5} tone="muted">本机数据可能已损坏，可先检查收听记录</Txt>
                  </View>
                ) : review ? (
                  <ReviewBody review={review} sample={sampleMode} />
                ) : null}
              </>
            )}
          </View>
        </Scroll>
      </View>
    );
  };
}
