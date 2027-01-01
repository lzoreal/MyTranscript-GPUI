import { View, signal } from "nsh";
import { goBack, navigateTab, podcastSubscriptions, resolvedTheme } from "../../store";
import { Cover, Icon, Txt, pressMotion } from "../../ui";
import {
  buildMonthGrid,
  calendarDateTitle,
  dayKey,
  formatDate,
  openPodcastShow,
  playPodcastEpisode,
  podcastTone,
  relativeDayLabel,
  releasePredictions,
  releasesByDay,
  type ReleasePrediction,
} from "./adapters";
import { EmptyState, EpisodeRow, MobileScroll, PillButton, SectionHeader, StatusLine, TopBar } from "./components";

interface MonthCursor {
  year: number;
  monthIndex: number;
}

const calCursor = signal<MonthCursor | null>(null);
const calSelectedDay = signal<string | null>(null);
const calFilterOpen = signal(false);
const calHiddenShows = signal<string[]>([]);

function shiftMonth(delta: number, now: number): void {
  const cur = calCursor() ?? { year: new Date(now).getFullYear(), monthIndex: new Date(now).getMonth() };
  let year = cur.year;
  let monthIndex = cur.monthIndex + delta;
  if (monthIndex < 0) {
    monthIndex = 11;
    year--;
  } else if (monthIndex > 11) {
    monthIndex = 0;
    year++;
  }
  calCursor.set({ year, monthIndex });
  calSelectedDay.set(null);
}

function toggleHidden(subId: string): void {
  const hidden = calHiddenShows();
  if (hidden.includes(subId)) calHiddenShows.set(hidden.filter((id) => id !== subId));
  else calHiddenShows.set([...hidden, subId]);
}

function PredictionRow(props: { prediction: ReleasePrediction; overdue?: boolean; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const pred = props.prediction;
    const label = props.overdue ? `超期 ${pred.overdueDays} 天` : relativeDayLabel(pred.dueMs, Date.now());
    return (
      <View
        role="button"
        accessibilityLabel={`打开节目 ${pred.sub.title}`}
        testID={props.testID}
        onPress={() => openPodcastShow(pred.sub.id)}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingVertical: 7,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.72 } as any}
      >
        <Cover
          title={pred.sub.title}
          artwork={pred.sub.imageUrl || undefined}
          size={46}
          shape="square"
          radius={12}
          glyphSize={18}
          tone={podcastTone(pred.sub.id)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={14.5} weight={600} numberOfLines={1}>
            {pred.sub.title}
          </Txt>
          <Txt size={12} tone="muted" numberOfLines={1}>
            {props.overdue ? `${label} · 上次 ${formatDate(pred.lastMs)}` : `${formatDate(pred.dueMs)} · 上次 ${formatDate(pred.lastMs)}`}
          </Txt>
        </View>
        <Txt size={12} weight={600} tone={props.overdue ? "danger" : "accent"}>
          {label}
        </Txt>
      </View>
    );
  };
}

function DayPanel(props: { dayMs: number; now: number; releases: ReturnType<typeof releasesByDay>; predByDay: Map<string, ReleasePrediction[]> }) {
  return () => {
    const key = dayKey(props.dayMs);
    const entries = props.releases.get(key) ?? [];
    const preds = props.predByDay.get(key) ?? [];
    if (entries.length === 0 && preds.length === 0) {
      return (
        <View style={{ paddingHorizontal: 8, paddingVertical: 8 }}>
          <StatusLine text={`${calendarDateTitle(props.dayMs, props.now)} · 暂无更新`} testID="android-calendar-day-empty" />
        </View>
      );
    }
    return (
      <View style={{ paddingHorizontal: 4, paddingTop: 6, paddingBottom: 2, gap: 4 }} testID={`android-calendar-panel-${key}`}>
        <Txt size={12.5} weight={700} tone="soft">
          {calendarDateTitle(props.dayMs, props.now)}
        </Txt>
        {entries.map((entry) => (
          <EpisodeRow
            episode={{ sub: entry.sub, item: entry.item }}
            showSubtitle
            tag="已更新"
            testID={`android-calendar-release-${entry.sub.id}-${encodeURIComponent(entry.item.guid)}`}
            onPress={() => playPodcastEpisode(entry.sub, entry.item, { openPlayer: true })}
          />
        ))}
        {preds.map((pred) => (
          <PredictionRow
            prediction={pred}
            testID={`android-calendar-pred-${pred.sub.id}`}
          />
        ))}
      </View>
    );
  };
}

export function AndroidCalendarPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const now = Date.now();
    const subs = podcastSubscriptions();
    const hidden = calHiddenShows();
    const visibleSubs = subs.filter((sub) => !hidden.includes(sub.id));
    const cursor = calCursor();
    const year = cursor?.year ?? new Date(now).getFullYear();
    const monthIndex = cursor?.monthIndex ?? new Date(now).getMonth();
    const grid = buildMonthGrid(year, monthIndex);
    const selectedKey = calSelectedDay();
    const todayKey = dayKey(now);
    const releases = releasesByDay(visibleSubs);
    const predictions = releasePredictions(visibleSubs, now);
    const predByDay = new Map<string, ReleasePrediction[]>();
    for (const pred of predictions) {
      if (pred.overdueDays > 0) continue;
      const key = dayKey(pred.dueMs);
      const list = predByDay.get(key);
      if (list) list.push(pred);
      else predByDay.set(key, [pred]);
    }
    const upcoming = predictions.filter((pred) => pred.overdueDays === 0);
    const overdue = predictions.filter((pred) => pred.overdueDays > 0);
    const visibleCount = visibleSubs.length;

    return (
      <MobileScroll testID="android-calendar-scroll" gap={14}>
        <TopBar
          mode="back"
          title="更新日历"
          onBack={goBack}
          testID="android-calendar-topbar"
          right={
            <PillButton
              label="今天"
              variant="soft"
              height={32}
              testID="android-calendar-today"
              onPress={() => {
                calCursor.set(null);
                calSelectedDay.set(todayKey);
              }}
            />
          }
        />

        {subs.length === 0 ? (
          <EmptyState
            title="还没有订阅节目"
            actionLabel="去资料库"
            onAction={() => navigateTab("library")}
            testID="android-calendar-empty"
          />
        ) : (
          <>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <View
                role="button"
                accessibilityLabel="上个月"
                testID="android-calendar-prev"
                onPress={() => shiftMonth(-1, now)}
                style={{ width: 38, height: 38, borderRadius: 19, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
              >
                <Icon name="back" size={17} color={p.soft} />
              </View>
              <Txt font="title" size={18} weight={700} align="center" style={{ flex: 1 }} testID="android-calendar-month">
                {year}年{monthIndex + 1}月
              </Txt>
              <View
                role="button"
                accessibilityLabel="下个月"
                testID="android-calendar-next"
                onPress={() => shiftMonth(1, now)}
                style={{ width: 38, height: 38, borderRadius: 19, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
              >
                <Icon name="chevron-right" size={17} color={p.soft} />
              </View>
              <PillButton
                label={`节目 ${visibleCount}/${subs.length}`}
                variant={calFilterOpen() ? "primary" : "soft"}
                height={34}
                testID="android-calendar-filter-toggle"
                onPress={() => calFilterOpen.set(!calFilterOpen())}
              />
            </View>

            {calFilterOpen() ? (
              <View style={{ gap: 8 }}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                  <Txt size={13} weight={600} tone="soft" style={{ flex: 1 }}>
                    显示节目
                  </Txt>
                  <PillButton label="全选" height={30} testID="android-calendar-show-all" onPress={() => calHiddenShows.set([])} />
                  <PillButton label="全不选" height={30} testID="android-calendar-hide-all" onPress={() => calHiddenShows.set(subs.map((sub) => sub.id))} />
                </View>
                <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                  {subs.map((sub) => {
                    const visible = !hidden.includes(sub.id);
                    return (
                      <View
                        role="button"
                        accessibilityLabel={sub.title}
                        accessibilityState={{ selected: visible }}
                        testID={`android-calendar-show-${sub.id}`}
                        onPress={() => toggleHidden(sub.id)}
                        style={{
                          height: 32,
                          maxWidth: "100%",
                          paddingHorizontal: 12,
                          borderRadius: 999,
                          backgroundColor: visible ? p.accent : p.panel2,
                          alignItems: "center",
                          justifyContent: "center",
                        }}
                      >
                        <Txt size={12.5} weight={visible ? 600 : 500} color={visible ? p.on_accent : p.dim} numberOfLines={1}>
                          {sub.title}
                        </Txt>
                      </View>
                    );
                  })}
                </View>
              </View>
            ) : null}

            {visibleCount === 0 ? (
              <EmptyState
                title="已隐藏全部节目"
                actionLabel="全部显示"
                onAction={() => calHiddenShows.set([])}
                testID="android-calendar-all-hidden"
              />
            ) : (
              <>
                <View testID="android-calendar-grid" style={{ gap: 4 }}>
                  <View style={{ flexDirection: "row" }}>
                    {grid.weekDays.map((label) => (
                      <View style={{ flex: 1, alignItems: "center", paddingVertical: 4 }}>
                        <Txt size={11.5} weight={600} tone="dim">
                          {label}
                        </Txt>
                      </View>
                    ))}
                  </View>
                  {grid.weeks.map((week) => {
                    const selectedCell = week.find((cell) => dayKey(cell.dayMs) === selectedKey);
                    return (
                      <View style={{ gap: 2 }}>
                        <View style={{ flexDirection: "row" }}>
                          {week.map((cell) => {
                            const key = dayKey(cell.dayMs);
                            const isSelected = selectedKey === key;
                            const isToday = key === todayKey;
                            const released = releases.get(key) ?? [];
                            const predicted = predByDay.get(key) ?? [];
                            const hasDot = released.length > 0;
                            const hasPred = predicted.length > 0;
                            return (
                              <View style={{ flex: 1, alignItems: "center" }}>
                                <View
                                  role="button"
                                  accessibilityLabel={`${key}${hasDot ? ` 已更新 ${released.length}` : ""}${hasPred ? ` 预计更新 ${predicted.length}` : ""}`}
                                  testID={`android-calendar-day-${key}`}
                                  onPress={() => calSelectedDay.set(selectedKey === key ? null : key)}
                                  style={{
                                    width: 42,
                                    height: 46,
                                    borderRadius: 13,
                                    backgroundColor: isSelected ? p.accent : "transparent",
                                    alignItems: "center",
                                    justifyContent: "center",
                                    gap: 4,
                                    opacity: cell.inMonth ? 1 : 0.32,
                                  }}
                                >
                                  <Txt
                                    size={13.5}
                                    weight={isToday || isSelected ? 700 : 500}
                                    color={isSelected ? p.on_accent : isToday ? p.accent : p.ink}
                                  >
                                    {cell.day}
                                  </Txt>
                                  <View style={{ flexDirection: "row", gap: 2, height: 5, alignItems: "center" }}>
                                    {released.slice(0, 3).map(() => (
                                      <View style={{ width: 5, height: 5, borderRadius: 2.5, backgroundColor: isSelected ? p.on_accent : p.accent }} />
                                    ))}
                                    {released.length === 0 && hasPred ? (
                                      <View
                                        style={{
                                          width: 5,
                                          height: 5,
                                          borderRadius: 2.5,
                                          borderWidth: 1,
                                          borderColor: isSelected ? p.on_accent : p.dim,
                                        }}
                                      />
                                    ) : null}
                                    {released.length > 3 ? (
                                      <Txt size={9} weight={600} color={isSelected ? p.on_accent : p.accent}>
                                        +{released.length - 3}
                                      </Txt>
                                    ) : null}
                                  </View>
                                </View>
                              </View>
                            );
                          })}
                        </View>
                        {selectedCell ? (
                          <DayPanel dayMs={selectedCell.dayMs} now={now} releases={releases} predByDay={predByDay} />
                        ) : null}
                      </View>
                    );
                  })}
                </View>

                <StatusLine text={`共 ${[...releases.values()].reduce((sum, list) => sum + list.length, 0)} 条发布记录 · 预计更新 ${upcoming.length}`} testID="android-calendar-summary" />

                <View style={{ gap: 4 }}>
                  <SectionHeader title="即将更新" />
                  {upcoming.length === 0 ? (
                    <StatusLine
                      text={overdue.length > 0 ? "暂无即将更新" : "发布记录还不足以推算下集日期"}
                      testID="android-calendar-no-upcoming"
                    />
                  ) : (
                    upcoming.map((pred) => <PredictionRow prediction={pred} testID={`android-calendar-upcoming-${pred.sub.id}`} />)
                  )}
                </View>

                {overdue.length > 0 ? (
                  <View style={{ gap: 4 }}>
                    <SectionHeader title="已超期" />
                    {overdue.map((pred) => (
                      <PredictionRow prediction={pred} overdue testID={`android-calendar-overdue-${pred.sub.id}`} />
                    ))}
                  </View>
                ) : null}
              </>
            )}
          </>
        )}
      </MobileScroll>
    );
  };
}
