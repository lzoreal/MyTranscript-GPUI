// Android 收听统计页：基于本机真实收听记录，空态如实展示。
import { Scroll, View, effect, signal, untracked } from "nsh";
import { alpha } from "../../theme/color";
import { goBack, navigateTab, openScreen, resolvedTheme } from "../../store";
import { ScreenHeader, Txt, pressMotion } from "../../ui";
import { listeningLog } from "../../study/listening_store";
import { computeListeningStats } from "./stats";
import { formatMinutes, PillButton, SectionTitle } from "./parts";

const selectedDay = signal<string | null>(null);

function Metric(props: { value: string; label: string; testID?: string }) {
  return () => {
    return (
      <View style={{ flex: 1, gap: 2 }}>
        <Txt font="title" size={21} weight={700} testID={props.testID}>{props.value}</Txt>
        <Txt size={12.5} tone="muted">{props.label}</Txt>
      </View>
    );
  };
}

function RankRow(props: { index: number; title: string; sub: string }) {
  return () => {
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 9 }}>
        <Txt size={12.5} tone="dim" style={{ width: 16 }}>{props.index}</Txt>
        <View style={{ flex: 1, gap: 1 }}>
          <Txt size={14.5} weight={500} numberOfLines={1}>{props.title}</Txt>
          <Txt size={12} tone="muted" numberOfLines={1}>{props.sub}</Txt>
        </View>
      </View>
    );
  };
}

export function AndroidStatsPage() {
  effect(() => {
    queueMicrotask(() => untracked(() => selectedDay.set(null)));
    return () => untracked(() => selectedDay.set(null));
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const stats = computeListeningStats(listeningLog());
    const hasData = stats.totalSeconds >= 1;

    const weekMax = Math.max(60, ...stats.week.map((d) => d.totalSeconds));
    const picked = selectedDay();
    const pickedDay = picked ? stats.week.find((d) => d.date === picked) ?? null : null;

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="收听统计" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 4, paddingBottom: 150, gap: 26 }}>
            {!hasData ? (
              <View testID="android-stats-empty" style={{ alignItems: "center", paddingVertical: 56, gap: 10 }}>
                <Txt size={17} weight={600} tone="soft">还没有收听记录</Txt>
                <Txt size={13} tone="muted" align="center">播放播客或电台后，这里会按天与按月汇总</Txt>
                <PillButton label="去听一期" primary testID="android-stats-go-home" onPress={() => navigateTab("home")} />
              </View>
            ) : (
              <>
                <View style={{ gap: 8 }}>
                  <SectionTitle label={`${stats.year} 年本月`} />
                  <View style={{ flexDirection: "row", gap: 16, paddingVertical: 2 }}>
                    <Metric value={formatMinutes(stats.currentMonthSeconds)} label="本月时长" testID="stats-month-minutes" />
                    <Metric value={`${stats.currentMonthEpisodes} 集`} label="本月单集" testID="stats-month-episodes" />
                    <Metric value={`${stats.streakDays} 天`} label="连续收听" testID="stats-streak" />
                  </View>
                </View>

                <View style={{ gap: 10 }}>
                  <SectionTitle label="最近 7 天" />
                  <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 8, height: 100 }}>
                    {stats.week.map((day) => {
                      const height = day.totalSeconds > 0 ? Math.max(8, Math.round((day.totalSeconds / weekMax) * 72)) : 4;
                      const active = picked === day.date;
                      return (
                        <View style={{ flex: 1, alignItems: "center", gap: 6, height: "100%" }}>
                          <View
                            role="button"
                            accessibilityLabel={`${day.date} ${formatMinutes(day.totalSeconds)}`}
                            accessibilityState={{ selected: active }}
                            testID={`stats-day-${day.date}`}
                            onPress={() => selectedDay.set(active ? null : day.date)}
                            style={{ flex: 1, width: "100%", alignItems: "center", justifyContent: "flex-end", ...pressMotion(r) } as any}
                          >
                            <View
                              style={{
                                width: 18,
                                height,
                                borderRadius: 6,
                                backgroundColor: active || day.isToday ? p.accent : day.totalSeconds > 0 ? alpha(p.accent, 0.32) : p.track,
                              }}
                            />
                          </View>
                          <Txt size={11.5} tone={day.isToday ? "ink" : "muted"} weight={day.isToday ? 600 : 400}>
                            {day.isToday ? "今" : day.weekday}
                          </Txt>
                        </View>
                      );
                    })}
                  </View>
                  {pickedDay ? (
                    <View style={{ gap: 3, paddingTop: 2 }} testID="stats-day-detail">
                      <Txt size={13} weight={600} tone="soft">
                        {pickedDay.date} · {formatMinutes(pickedDay.totalSeconds)}
                      </Txt>
                      {pickedDay.entries.length === 0 ? (
                        <Txt size={12.5} tone="muted">当天没有收听记录</Txt>
                      ) : (
                        pickedDay.entries.map((e) => (
                          <Txt size={12.5} tone="muted" numberOfLines={1}>
                            {e.title} · {formatMinutes(e.seconds)}
                          </Txt>
                        ))
                      )}
                    </View>
                  ) : null}
                </View>

                <View style={{ gap: 2 }}>
                  <SectionTitle label="本月常听节目" />
                  {stats.monthTopShows.length === 0 ? (
                    <Txt size={13} tone="muted" style={{ paddingVertical: 8 }}>本月还没有收听节目</Txt>
                  ) : (
                    stats.monthTopShows.slice(0, 5).map((s, i) => (
                      <RankRow index={i + 1} title={s.show} sub={`${formatMinutes(s.seconds)} · ${s.episodes} 集`} />
                    ))
                  )}
                </View>

                <View style={{ gap: 8 }}>
                  <SectionTitle label="累计" />
                  <View style={{ flexDirection: "row", gap: 16, paddingVertical: 2 }}>
                    <Metric value={formatMinutes(stats.totalSeconds)} label="总时长" testID="stats-total" />
                    <Metric value={`${stats.listenedEpisodes} 集`} label="听过单集" testID="stats-listened" />
                    <Metric value={`${stats.finishedEpisodes} 集`} label="听完单集" testID="stats-finished" />
                  </View>
                </View>

                <View style={{ gap: 2 }}>
                  <SectionTitle label="节目排行" />
                  {stats.topShows.slice(0, 8).map((s, i) => (
                    <RankRow index={i + 1} title={s.show} sub={`${formatMinutes(s.seconds)} · ${s.episodes} 集`} />
                  ))}
                </View>

                <View style={{ gap: 10 }}>
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
                    <View style={{ flex: 1 }}>
                      <SectionTitle label={`${stats.year} 年月度`} />
                    </View>
                    <PillButton label="年度回顾" testID="stats-open-year-end" onPress={() => openScreen("year-end")} />
                  </View>
                  <Scroll horizontal style={{ width: "100%" }} contentStyle={{ flexDirection: "row", gap: 8 } as any}>
                    {stats.yearMonths.map((m) => {
                      const current = m.month === new Date().getMonth() + 1;
                      return (
                        <View
                         
                          testID={`stats-month-${m.month}`}
                          style={{ width: 84, paddingVertical: 12, paddingHorizontal: 12, borderRadius: r.cardRadius, backgroundColor: current ? alpha(p.accent, 0.14) : p.panel2, gap: 4 }}
                        >
                          <Txt size={12.5} weight={600} tone={current ? "accent" : "soft"}>{m.month} 月</Txt>
                          <Txt size={14} weight={600} tone={m.seconds > 0 ? "ink" : "dim"} numberOfLines={1}>
                            {m.seconds > 0 ? formatMinutes(m.seconds) : "—"}
                          </Txt>
                          {m.seconds > 0 ? <Txt size={11.5} tone="muted">{m.episodes} 集</Txt> : null}
                        </View>
                      );
                    })}
                  </Scroll>
                </View>
              </>
            )}
          </View>
        </Scroll>
      </View>
    );
  };
}
