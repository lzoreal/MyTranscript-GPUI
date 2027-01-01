// Shared Android mobile building blocks for the home stream pages.
// Cold minimal surfaces: spacing, type scale and subtle tonal steps instead of lines.

import { Scroll, View, type ViewStyle } from "nsh";
import type { MediaPlaylist, MediaTrack } from "../../contracts/media";
import type { PodcastSubscription } from "../../content/podcast";
import type { RadioStation } from "../../data/radio";
import { goBack, navigateTab, resolvedTheme } from "../../store";
import { Cover, Icon, IconButton, Txt, pressMotion } from "../../ui";
import type { IconName } from "../../ui";
import {
  episodePlayable,
  formatDate,
  formatDuration,
  podcastTone,
  stationMeta,
  stationTone,
  type EpisodeRef,
} from "./adapters";

export function MobileScroll(props: { children: any; testID?: string; gap?: number; topPad?: number; bottomPad?: number }) {
  return () => {
    return (
      <Scroll testID={props.testID} style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
        <View
          style={{
            width: "100%",
            paddingHorizontal: 16,
            paddingTop: props.topPad ?? 6,
            paddingBottom: props.bottomPad ?? 168,
            gap: props.gap ?? 20,
          }}
        >
          {props.children}
        </View>
      </Scroll>
    );
  };
}

export interface TopBarProps {
  mode?: "me" | "back" | "plain";
  title?: string;
  subtitle?: string;
  onBack?: () => void;
  right?: any;
  testID?: string;
}

export function TopBar(props: TopBarProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const mode = props.mode ?? "me";
    return (
      <View
        testID={props.testID}
        style={{ height: 52, flexDirection: "row", alignItems: "center", gap: 8 }}
      >
        {mode === "me" ? (
          <View
            role="button"
            accessibilityLabel="我的"
            testID="android-topbar-me"
            onPress={() => navigateTab("me")}
            style={
              {
                width: 38,
                height: 38,
                borderRadius: 19,
                backgroundColor: p.panel2,
                alignItems: "center",
                justifyContent: "center",
                ...pressMotion(r),
              } as ViewStyle
            }
            activeStyle={{ opacity: 0.65, transform: [{ scale: 0.94 }] } as ViewStyle}
          >
            <Txt size={12} weight={700} tone="soft">
              我的
            </Txt>
          </View>
        ) : mode === "back" ? (
          <IconButton
            icon="back"
            label="返回"
            testID="android-topbar-back"
            size={40}
            iconSize={20}
            onPress={props.onBack ?? goBack}
          />
        ) : null}
        {props.title ? (
          <View style={{ flex: 1, gap: 1 }}>
            <Txt font="title" size={20} weight={700} numberOfLines={1}>
              {props.title}
            </Txt>
            {props.subtitle ? (
              <Txt size={12} tone="muted" numberOfLines={1}>
                {props.subtitle}
              </Txt>
            ) : null}
          </View>
        ) : (
          <View style={{ flex: 1 }} />
        )}
        {props.right ?? null}
      </View>
    );
  };
}

export function CircleButton(props: { icon: IconName; label: string; onPress: () => void; testID?: string; active?: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            width: 40,
            height: 40,
            borderRadius: 20,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.65, transform: [{ scale: 0.94 }] } as ViewStyle}
      >
        <Icon name={props.icon} size={18} color={props.active ? p.accent : p.soft} />
      </View>
    );
  };
}

export function SearchEntry(props: { placeholder: string; onPress: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.placeholder}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            height: 44,
            borderRadius: 999,
            backgroundColor: p.panel2,
            flexDirection: "row",
            alignItems: "center",
            gap: 8,
            paddingHorizontal: 15,
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.75 } as ViewStyle}
      >
        <Icon name="search" size={17} color={p.muted} />
        <Txt size={14} tone="muted" numberOfLines={1} style={{ flex: 1 }}>
          {props.placeholder}
        </Txt>
      </View>
    );
  };
}

export function SectionHeader(props: { title: string; actionLabel?: string; onAction?: () => void; testID?: string; actionTestID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 10 }}>
        <Txt font="title" size={18} weight={700} numberOfLines={1} testID={props.testID} style={{ flex: 1 }}>
          {props.title}
        </Txt>
        {props.actionLabel && props.onAction ? (
          <View
            role="button"
            accessibilityLabel={props.actionLabel}
            testID={props.actionTestID}
            onPress={props.onAction}
            style={{ paddingVertical: 4, paddingLeft: 10, ...pressMotion(r) } as ViewStyle}
            activeStyle={{ opacity: 0.6 } as ViewStyle}
          >
            <Txt size={13} weight={600} color={p.accent}>
              {props.actionLabel}
            </Txt>
          </View>
        ) : null}
      </View>
    );
  };
}

export function PillButton(props: {
  label: string;
  onPress: () => void;
  variant?: "primary" | "soft" | "ghost";
  testID?: string;
  disabled?: boolean;
  height?: number;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const variant = props.variant ?? "soft";
    const bg = variant === "primary" ? p.accent : variant === "soft" ? p.panel2 : "transparent";
    const fg = variant === "primary" ? p.on_accent : variant === "soft" ? p.soft : p.accent;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        accessibilityState={{ disabled: Boolean(props.disabled) }}
        testID={props.testID}
        disabled={props.disabled}
        onPress={props.onPress}
        style={
          {
            height: props.height ?? 36,
            paddingHorizontal: 15,
            borderRadius: 999,
            backgroundColor: bg,
            alignItems: "center",
            justifyContent: "center",
            opacity: props.disabled ? 0.45 : 1,
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.7, transform: [{ scale: 0.97 }] } as ViewStyle}
      >
        <Txt size={13.5} weight={600} color={fg} numberOfLines={1}>
          {props.label}
        </Txt>
      </View>
    );
  };
}

export function EmptyState(props: { title: string; hint?: string; actionLabel?: string; onAction?: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View testID={props.testID} style={{ paddingVertical: 46, alignItems: "center", gap: 10 }}>
        <Txt size={16} weight={600} tone="soft" align="center">
          {props.title}
        </Txt>
        {props.hint ? (
          <Txt size={13} tone="muted" align="center">
            {props.hint}
          </Txt>
        ) : null}
        {props.actionLabel && props.onAction ? (
          <View
            role="button"
            accessibilityLabel={props.actionLabel}
            testID={props.testID ? `${props.testID}-action` : undefined}
            onPress={props.onAction}
            style={
              {
                marginTop: 4,
                height: 36,
                paddingHorizontal: 16,
                borderRadius: 999,
                backgroundColor: p.panel2,
                alignItems: "center",
                justifyContent: "center",
                ...pressMotion(r),
              } as ViewStyle
            }
            activeStyle={{ opacity: 0.7 } as ViewStyle}
          >
            <Txt size={13.5} weight={600} tone="soft">
              {props.actionLabel}
            </Txt>
          </View>
        ) : null}
      </View>
    );
  };
}

export function StatusLine(props: { text: string; tone?: "muted" | "danger" | "accent"; testID?: string }) {
  return () => {
    return (
      <Txt size={13} tone={props.tone ?? "muted"} testID={props.testID}>
        {props.text}
      </Txt>
    );
  };
}

export function CountBadge(props: { count: number; testID?: string }) {
  return () => {
    const p = resolvedTheme().palette;
    if (props.count <= 0) return null;
    return (
      <View
        testID={props.testID}
        style={{
          minWidth: 22,
          height: 22,
          paddingHorizontal: 6,
          borderRadius: 11,
          backgroundColor: p.accent,
          alignItems: "center",
          justifyContent: "center",
        }}
      >
        <Txt size={11.5} weight={700} color={p.on_accent}>
          {props.count > 99 ? "99+" : String(props.count)}
        </Txt>
      </View>
    );
  };
}

export function EpisodeRow(props: {
  episode: EpisodeRef;
  onPress: () => void;
  active?: boolean;
  playing?: boolean;
  showSubtitle?: boolean;
  tag?: string;
  testID?: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { sub, item } = props.episode;
    const playable = episodePlayable(item);
    const date = formatDate(item.pubDateMillis);
    const duration = formatDuration(item.durationSec);
    const meta = [props.showSubtitle ? sub.title : "", date, duration].filter(Boolean).join(" · ");
    return (
      <View
        role="button"
        accessibilityLabel={`播放 ${item.title}`}
        accessibilityState={{ disabled: !playable }}
        testID={props.testID}
        onPress={() => {
          if (playable) props.onPress();
        }}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingVertical: 8,
            opacity: playable ? 1 : 0.45,
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.7 } as ViewStyle}
      >
        <Cover
          title={item.title || sub.title}
          artwork={item.imageUrl || sub.imageUrl || undefined}
          size={50}
          shape="square"
          radius={12}
          glyphSize={18}
          tone={podcastTone(sub.id)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15} weight={props.active ? 700 : 600} tone={props.active ? "accent" : "ink"} numberOfLines={2} leading={20}>
            {item.title}
          </Txt>
          {meta ? (
            <Txt size={12} tone={props.active ? "muted" : "muted"} numberOfLines={1} style={props.active ? { color: p.accent_ink } : undefined}>
              {meta}
            </Txt>
          ) : null}
        </View>
        {props.tag ? (
          <Txt size={11.5} weight={600} tone="dim" numberOfLines={1}>
            {props.tag}
          </Txt>
        ) : null}
        <View
          style={{
            width: 32,
            height: 32,
            borderRadius: 16,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Icon name={props.playing ? "pause" : "play"} size={14} color={playable ? p.accent : p.dim} />
        </View>
      </View>
    );
  };
}

export function ShowRow(props: { sub: PodcastSubscription; onPress: () => void; meta?: string; testID?: string; right?: any }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const sub = props.sub;
    const latest = sub.items.reduce<number | null>((max, item) => {
      if (!item.pubDateMillis) return max;
      return max == null || item.pubDateMillis > max ? item.pubDateMillis : max;
    }, null);
    const latestLabel = latest ? formatDate(latest) : "";
    const meta = props.meta ?? [`${sub.items.length} 集`, latestLabel ? `最近 ${latestLabel}` : ""].filter(Boolean).join(" · ");
    return (
      <View
        role="button"
        accessibilityLabel={`打开节目 ${sub.title}`}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 14,
            paddingVertical: 9,
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.7 } as ViewStyle}
      >
        <Cover
          title={sub.title}
          artwork={sub.imageUrl || undefined}
          size={52}
          shape="square"
          radius={12}
          glyphSize={20}
          tone={podcastTone(sub.id)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={16} weight={700} numberOfLines={2} leading={21}>
            {sub.title}
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1}>
            {meta}
          </Txt>
        </View>
        {props.right ?? <Icon name="chevron-right" size={16} color={p.dim} />}
      </View>
    );
  };
}

export function StationTile(props: { station: RadioStation; onPress: () => void; rank?: number; size?: number; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const s = props.station;
    const size = props.size ?? 118;
    return (
      <View
        role="button"
        accessibilityLabel={`播放 ${s.name}`}
        testID={props.testID}
        onPress={props.onPress}
        style={{ width: size, gap: 6, ...pressMotion(r) } as ViewStyle}
        activeStyle={{ opacity: 0.72 } as ViewStyle}
      >
        <Cover
          title={s.name}
          artwork={s.favicon || undefined}
          size={size}
          shape="square"
          radius={12}
          glyphSize={34}
          tone={s.favicon ? p.coverbg : stationTone(s.id)}
        />
        <View style={{ flexDirection: "row", gap: 4, alignItems: "baseline" }}>
          {props.rank !== undefined ? (
            <Txt size={12} weight={700} color={p.accent}>
              {props.rank}
            </Txt>
          ) : null}
          <Txt size={13.5} weight={600} numberOfLines={1} style={{ flex: 1 }}>
            {s.name}
          </Txt>
        </View>
        <Txt size={11.5} tone="muted" numberOfLines={1}>
          {stationMeta(s) || s.countryCode}
        </Txt>
      </View>
    );
  };
}

export function TrackRow(props: {
  track: MediaTrack;
  onPress: () => void;
  active?: boolean;
  showProviderTag?: boolean;
  testID?: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const mt = props.track;
    const duration = formatDuration(mt.duration);
    const sub = [mt.artist, mt.album].filter(Boolean).join(" · ");
    return (
      <View
        role="button"
        accessibilityLabel={`播放 ${mt.title}`}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingVertical: 7,
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.7 } as ViewStyle}
      >
        <Cover
          title={mt.title}
          artwork={mt.coverUrl || undefined}
          size={48}
          shape="square"
          radius={12}
          glyphSize={18}
          tone={stationTone(`${mt.provider}:${mt.id}`)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15} weight={props.active ? 700 : 600} tone={props.active ? "accent" : "ink"} numberOfLines={1}>
            {mt.title}
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1}>
            {sub || "音乐"}
          </Txt>
        </View>
        {duration ? (
          <Txt size={12} tone="dim">
            {duration}
          </Txt>
        ) : null}
        <View
          style={{
            width: 32,
            height: 32,
            borderRadius: 16,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Icon name={props.active ? "pause" : "play"} size={14} color={p.accent} />
        </View>
      </View>
    );
  };
}

export function PlaylistTile(props: { playlist: MediaPlaylist; onPress: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pl = props.playlist;
    return (
      <View
        role="button"
        accessibilityLabel={`打开歌单 ${pl.name}`}
        testID={props.testID}
        onPress={props.onPress}
        style={{ width: 132, gap: 6, ...pressMotion(r) } as ViewStyle}
        activeStyle={{ opacity: 0.72 } as ViewStyle}
      >
        <Cover
          title={pl.name}
          artwork={pl.coverUrl || undefined}
          size={132}
          shape="square"
          radius={16}
          glyphSize={32}
          tone={stationTone(`${pl.provider}:${pl.id}`)}
        />
        <Txt size={14} weight={600} numberOfLines={1}>
          {pl.name}
        </Txt>
        <Txt size={12} tone="dim" numberOfLines={1}>
          {pl.trackCount} 首{pl.creator ? ` · ${pl.creator}` : ""}
        </Txt>
      </View>
    );
  };
}

export function PlaylistRow(props: { playlist: MediaPlaylist; onPress: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pl = props.playlist;
    return (
      <View
        role="button"
        accessibilityLabel={`打开歌单 ${pl.name}`}
        testID={props.testID}
        onPress={props.onPress}
        style={
          {
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
            paddingVertical: 7,
            ...pressMotion(r),
          } as ViewStyle
        }
        activeStyle={{ opacity: 0.7 } as ViewStyle}
      >
        <Cover
          title={pl.name}
          artwork={pl.coverUrl || undefined}
          size={48}
          shape="square"
          radius={12}
          glyphSize={18}
          tone={stationTone(`${pl.provider}:${pl.id}`)}
        />
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15} weight={600} numberOfLines={1}>
            {pl.name}
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1}>
            {pl.trackCount} 首{pl.creator ? ` · ${pl.creator}` : ""}
          </Txt>
        </View>
        <Icon name="chevron-right" size={16} color={p.dim} />
      </View>
    );
  };
}

export function HorizontalRail(props: { children: any; gap?: number; testID?: string }) {
  return () => {
    return (
      <Scroll
        testID={props.testID}
        horizontal
        style={{ width: "100%" }}
        contentStyle={{ flexDirection: "row", gap: props.gap ?? 12, paddingRight: 4 } as ViewStyle}
      >
        {props.children}
      </Scroll>
    );
  };
}

export function IconBadge(props: { icon: IconName; size?: number }) {
  return () => {
    const p = resolvedTheme().palette;
    const size = props.size ?? 38;
    return (
      <View
        style={{
          width: size,
          height: size,
          borderRadius: 12,
          backgroundColor: p.panel2,
          alignItems: "center",
          justifyContent: "center",
        }}
      >
        <Icon name={props.icon} size={19} color={p.accent} />
      </View>
    );
  };
}
