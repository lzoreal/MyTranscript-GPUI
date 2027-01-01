import { Scroll, View, effect, signal } from "nsh";
import {
  clearQueue,
  goBack,
  openScreen,
  playbackActive,
  playbackStatus,
  playFromQueue,
  queue,
  queueIndex,
  removeQueueItem,
  resolvedTheme,
  showToast,
  track,
  type Track,
} from "../../store";
import { Cover, Icon, IconButton, Txt, pressMotion } from "../../ui";
import {
  GlyphButton,
  Notice,
  SectionLabel,
  currentPlaybackError,
  isRadioTrack,
  moveQueueItem,
  playbackStatusLabel,
  restoreQueueSnapshot,
  togglePlaybackOrRestart,
} from "./parts";

interface QueueSnapshot {
  list: Track[];
  index: number;
}

const confirmClear = signal(false);
const undoSnapshot = signal<QueueSnapshot | null>(null);

function dismissConfirm(): void {
  confirmClear.set(false);
}

function upcomingCount(list: Track[], index: number): number {
  return index >= 0 ? Math.max(0, list.length - index - 1) : list.length;
}

function clearUpcoming(): void {
  const list = queue();
  const index = queueIndex();
  if (upcomingCount(list, index) <= 0) {
    confirmClear.set(false);
    return;
  }
  undoSnapshot.set({ list: list.slice(), index });
  clearQueue();
  confirmClear.set(false);
  showToast("已清空队列");
}

function undoClear(): void {
  const snap = undoSnapshot();
  if (!snap) return;
  restoreQueueSnapshot(snap.list, snap.index);
  undoSnapshot.set(null);
  showToast("已恢复队列");
}

function QueueTopBar() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const count = upcomingCount(queue(), queueIndex());
    const confirming = confirmClear();
    return (
      <View style={{ height: 58, paddingHorizontal: 8, flexDirection: "row", alignItems: "center", gap: 4 }}>
        <IconButton icon="back" label="返回" testID="android-queue-back" size={42} iconSize={22} onPress={goBack} />
        <Txt font="title" size={21} weight={700} style={{ flex: 1 }} numberOfLines={1} testID="android-queue-title">
          队列
        </Txt>
        {count > 0 ? (
          confirming ? (
            <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
              <CancelChip />
              <ConfirmClearButton />
            </View>
          ) : (
            <ClearButton />
          )
        ) : null}
      </View>
    );
  };
}

function ClearButton() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel="清空队列"
        testID="android-queue-clear"
        onPress={() => confirmClear.set(true)}
        style={{ height: 32, paddingHorizontal: 13, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.7 } as any}
      >
        <Txt size={13} weight={600} tone="soft">
          清空
        </Txt>
      </View>
    );
  };
}

function ConfirmClearButton() {
  return () => {
    const r = resolvedTheme();
    return (
      <View
        role="button"
        accessibilityLabel="确认清空队列"
        testID="android-queue-clear-confirm"
        onPress={clearUpcoming}
        style={{ height: 32, paddingHorizontal: 13, borderRadius: 999, backgroundColor: "#d64541", alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.78 } as any}
      >
        <Txt size={13} weight={600} color="#ffffff">
          清空队列
        </Txt>
      </View>
    );
  };
}

function CancelChip() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel="取消清空"
        testID="android-queue-clear-cancel"
        onPress={dismissConfirm}
        style={{ height: 32, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.7 } as any}
      >
        <Txt size={13} weight={500} tone="muted">
          取消
        </Txt>
      </View>
    );
  };
}

function NowPlayingCard() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    if (!t) {
      return (
        <View
          testID="android-queue-empty-current"
          style={{
            borderRadius: r.cardRadius,
            backgroundColor: p.panel2,
            paddingVertical: 24,
            paddingHorizontal: 18,
            alignItems: "center",
            gap: 12,
          }}
        >
          <Txt size={14.5} tone="muted" align="center">
            还没有正在播放的内容
          </Txt>
          <View
            role="button"
            accessibilityLabel="去发现"
            testID="android-queue-discover"
            onPress={() => openScreen("android-discover")}
            style={{ height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
            activeStyle={{ opacity: 0.8 } as any}
          >
            <Txt size={13.5} weight={600} color={p.on_accent}>
              去发现
            </Txt>
          </View>
        </View>
      );
    }
    const playing = playbackActive();
    const statusText = playbackStatusLabel(playbackStatus(), isRadioTrack(t));
    const err = currentPlaybackError();
    return (
      <View
        testID="android-queue-current"
        style={{
          borderRadius: r.cardRadius,
          backgroundColor: p.panel2,
          padding: 13,
          flexDirection: "row",
          alignItems: "center",
          gap: 12,
        }}
      >
        <View
          role="button"
          accessibilityLabel={`打开播放页 ${t.title}`}
          testID="android-queue-current-open"
          onPress={() => openScreen("player")}
          style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 } as any}
        >
          <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={54} radius={15} glyphSize={20} />
          <View style={{ flex: 1, gap: 3 }}>
            <Txt size={11.5} weight={700} color={p.accent} numberOfLines={1}>
              正在播放
            </Txt>
            <Txt size={15.5} weight={700} numberOfLines={1} testID="android-queue-current-title">
              {t.title}
            </Txt>
            <Txt size={12} tone={err ? "danger" : "muted"} numberOfLines={1}>
              {err ?? `${t.subtitle}${statusText ? ` · ${statusText}` : ""}`}
            </Txt>
          </View>
        </View>
        <View
          role="button"
          accessibilityLabel={playing ? "暂停" : "继续播放"}
          testID="android-queue-current-toggle"
          onPress={togglePlaybackOrRestart}
          style={{
            width: 44,
            height: 44,
            borderRadius: 22,
            backgroundColor: p.accent,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as any}
          activeStyle={{ opacity: 0.82, transform: [{ scale: 0.95 }] } as any}
        >
          <Icon name={playing ? "pause" : "play"} size={20} color={p.on_accent} />
        </View>
      </View>
    );
  };
}

function UpcomingRow(props: { index: number; t: Track; canUp: boolean; canDown: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { index, t, canUp, canDown } = props;
    return (
      <View
        testID={`android-queue-row-${index}`}
        style={{ flexDirection: "row", alignItems: "center", gap: 4, minHeight: 58 }}
      >
        <GlyphButton
          glyph="up"
          label={`上移 ${t.title}`}
          testID={`android-queue-up-${index}`}
          size={34}
          iconSize={16}
          disabled={!canUp}
          onPress={() => moveQueue(index, index - 1)}
        />
        <GlyphButton
          glyph="down"
          label={`下移 ${t.title}`}
          testID={`android-queue-down-${index}`}
          size={34}
          iconSize={16}
          disabled={!canDown}
          onPress={() => moveQueue(index, index + 1)}
        />
        <View
          role="button"
          accessibilityLabel={`播放 ${t.title}`}
          testID={`android-queue-play-${index}`}
          onPress={() => {
            undoSnapshot.set(null);
            playFromQueue(index);
            openScreen("player");
          }}
          style={{ flex: 1, flexDirection: "row", alignItems: "center", gap: 10, ...pressMotion(r) } as any}
          activeStyle={{ opacity: 0.68 } as any}
        >
          <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={42} radius={12} glyphSize={16} />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={14.5} weight={600} numberOfLines={1}>
              {t.title}
            </Txt>
            <Txt size={12} tone="muted" numberOfLines={1}>
              {t.subtitle}
            </Txt>
          </View>
          {t.durationSec && t.durationSec > 0 ? (
            <Txt font="mono" size={11} tone="dim">
              {formatDuration(t.durationSec)}
            </Txt>
          ) : null}
        </View>
        <IconButton
          icon="x"
          label={`从队列移除 ${t.title}`}
          testID={`android-queue-remove-${index}`}
          size={34}
          iconSize={15}
          color={p.dim}
          onPress={() => {
            undoSnapshot.set(null);
            removeQueueItem(index);
          }}
        />
      </View>
    );
  };
}

function formatDuration(sec: number): string {
  const total = Math.max(0, Math.round(sec));
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${s < 10 ? "0" : ""}${s}`;
}

function moveQueue(from: number, to: number): void {
  const moved = moveQueueItem(from, to);
  if (!moved) showToast("无法移动");
}

function UndoStrip() {
  return () => {
    const snap = undoSnapshot();
    if (!snap) return null;
    return (
      <Notice
        testID="android-queue-undo"
        text="队列已清空"
        actionLabel="撤销"
        onAction={undoClear}
      />
    );
  };
}

function UpcomingSection() {
  return () => {
    const list = queue();
    const cur = queueIndex();
    // Only items after the current entry are "up next"; entries before it have already been played.
    const entries = list.map((t, index) => ({ t, index })).filter((e) => (cur >= 0 ? e.index > cur : true));
    return (
      <View style={{ gap: 6 }}>
        <View style={{ flexDirection: "row", alignItems: "baseline", gap: 8 }}>
          <SectionLabel style={{ flex: 1 }}>接下来</SectionLabel>
          {entries.length > 0 ? (
            <Txt size={12} tone="dim">
              {entries.length} 项
            </Txt>
          ) : null}
        </View>
        {entries.length === 0 ? (
          <Txt testID="android-queue-empty-upcoming" size={14} tone="muted" style={{ paddingVertical: 18, paddingHorizontal: 4 }}>
            队列是空的
          </Txt>
        ) : (
          entries.map(({ t, index }) => (
            <UpcomingRow
              index={index}
              t={t}
              canUp={cur >= 0 ? index > cur + 1 : index > 0}
              canDown={index < list.length - 1}
            />
          ))
        )}
      </View>
    );
  };
}

export function AndroidQueuePage() {
  effect(() => {
    queueMicrotask(() => {
      confirmClear.set(false);
      undoSnapshot.set(null);
    });
    return () => {
      confirmClear.set(false);
      undoSnapshot.set(null);
    };
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View testID="android-queue-page" style={{ flex: 1, backgroundColor: p.bg }}>
        <QueueTopBar />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }} testID="android-queue-scroll">
          <View style={{ width: "100%", paddingHorizontal: 16, paddingTop: 4, paddingBottom: 180, gap: 16 }}>
            <UndoStrip />
            <View style={{ gap: 8 }}>
              <SectionLabel>正在播放</SectionLabel>
              <NowPlayingCard />
            </View>
            <UpcomingSection />
          </View>
        </Scroll>
      </View>
    );
  };
}
