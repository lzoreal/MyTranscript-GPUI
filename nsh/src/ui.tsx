// Shared primitives: themed text, canvas icons, pressable controls, cover art, rows.

import {
  Canvas,
  Image,
  Scroll,
  Text,
  View,
  type TextProps,
  type ViewProps,
  type ViewStyle,
} from "nsh";
import { lighten } from "./theme/color";
import type { ResolvedPalette, ResolvedTheme } from "./theme/types";
import type { RadioStation } from "./data/radio";
import {
  favorites,
  followed,
  playback,
  playStation,
  resolvedTheme,
  toggleFavorite,
  toggleFollow,
  track,
} from "./store";

export type Tone = "ink" | "soft" | "muted" | "dim" | "bright" | "accent" | "onAccent" | "danger" | "navIn" | "navMuted";

export function toneColor(tone: Tone, p: ResolvedPalette): string {
  switch (tone) {
    case "soft":
      return p.soft;
    case "muted":
      return p.muted;
    case "dim":
      return p.dim;
    case "bright":
      return p.bright;
    case "accent":
      return p.accent;
    case "onAccent":
      return p.on_accent;
    case "danger":
      return "#d64541";
    case "navIn":
      return p.nav_in;
    case "navMuted":
      return p.nav_muted;
    default:
      return p.ink;
  }
}

export interface TxtExtras {
  tone?: Tone;
  size?: number;
  weight?: 400 | 500 | 600 | 700 | 800 | "normal" | "bold";
  font?: "ui" | "title" | "body" | "mono";
  color?: string;
  leading?: number;
  tracking?: number;
  align?: "left" | "center" | "right";
  numberOfLines?: number;
}

export function Txt(props: TextProps & TxtExtras) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { tone = "ink", size = 15, weight = 400, font = "ui", color, leading, tracking, align, numberOfLines, style, children, ...rest } = props;
    return (
      <Text
        {...rest}
        style={[
          {
            color: color ?? toneColor(tone, p),
            fontSize: size,
            fontWeight: weight as any,
            fontFamily: r.typography[font],
            ...(leading !== undefined ? { lineHeight: leading } : {}),
            ...(tracking !== undefined ? { letterSpacing: tracking } : {}),
            ...(align !== undefined ? { textAlign: align } : {}),
            ...(numberOfLines !== undefined ? { numberOfLines } : {}),
          },
          style,
        ]}
      >
        {children}
      </Text>
    );
  };
}

// ---------- Icons (Canvas) ----------

export type IconName =
  | "play" | "pause" | "prev" | "next" | "shuffle" | "repeat" | "repeat-one"
  | "heart" | "heart-filled" | "search" | "home" | "radio" | "library" | "settings"
  | "back" | "chevron-right" | "theme" | "plugin" | "volume" | "queue" | "check"
  | "plus" | "download" | "trash" | "x" | "info" | "disc" | "close";

export interface IconProps {
  name: IconName;
  size?: number;
  color?: string;
  strokeWidth?: number;
}

function drawIcon(cx: any, s: number, name: IconName, color: string, sw: number): void {
  const k = s / 24;
  cx.clearRect(0, 0, s, s);
  cx.save();
  cx.scale(k, k);
  cx.strokeStyle = color;
  cx.fillStyle = color;
  cx.lineWidth = sw;
  cx.lineCap = "round";
  cx.lineJoin = "round";
  const stroke = () => cx.stroke();
  const fill = () => cx.fill();
  const line = (x1: number, y1: number, x2: number, y2: number) => {
    cx.beginPath();
    cx.moveTo(x1, y1);
    cx.lineTo(x2, y2);
    stroke();
  };
  switch (name) {
    case "play":
      cx.beginPath();
      cx.moveTo(8, 5.2);
      cx.lineTo(19, 12);
      cx.lineTo(8, 18.8);
      cx.closePath();
      fill();
      break;
    case "pause":
      cx.beginPath();
      cx.moveTo(8.2, 5.5); cx.lineTo(10.4, 5.5); cx.lineTo(10.4, 18.5); cx.lineTo(8.2, 18.5); cx.closePath(); fill();
      cx.beginPath();
      cx.moveTo(13.6, 5.5); cx.lineTo(15.8, 5.5); cx.lineTo(15.8, 18.5); cx.lineTo(13.6, 18.5); cx.closePath(); fill();
      break;
    case "prev":
      cx.beginPath(); cx.moveTo(6.5, 5.5); cx.lineTo(8.7, 5.5); cx.lineTo(8.7, 18.5); cx.lineTo(6.5, 18.5); cx.closePath(); fill();
      cx.beginPath(); cx.moveTo(18.5, 5.5); cx.lineTo(18.5, 18.5); cx.lineTo(9.5, 12); cx.closePath(); fill();
      break;
    case "next":
      cx.beginPath(); cx.moveTo(17.5, 5.5); cx.lineTo(15.3, 5.5); cx.lineTo(15.3, 18.5); cx.lineTo(17.5, 18.5); cx.closePath(); fill();
      cx.beginPath(); cx.moveTo(5.5, 5.5); cx.lineTo(5.5, 18.5); cx.lineTo(14.5, 12); cx.closePath(); fill();
      break;
    case "shuffle":
      cx.beginPath(); cx.moveTo(3, 7); cx.lineTo(7, 7); cx.bezierCurveTo(12.5, 7, 11.5, 17, 17, 17); cx.lineTo(21, 17); stroke();
      cx.beginPath(); cx.moveTo(3, 17); cx.lineTo(7, 17); cx.bezierCurveTo(9.4, 17, 10.7, 15.2, 11.7, 13.4); stroke();
      cx.beginPath(); cx.moveTo(15, 7); cx.lineTo(21, 7); stroke();
      cx.beginPath(); cx.moveTo(18, 4); cx.lineTo(21, 7); cx.lineTo(18, 10); stroke();
      cx.beginPath(); cx.moveTo(18, 14); cx.lineTo(21, 17); cx.lineTo(18, 20); stroke();
      break;
    case "repeat":
      cx.beginPath(); cx.moveTo(17, 3.5); cx.lineTo(20, 6.5); cx.lineTo(17, 9.5); stroke();
      cx.beginPath(); cx.moveTo(4, 12); cx.lineTo(4, 10); cx.quadraticCurveTo(4, 6.5, 7.5, 6.5); cx.lineTo(20, 6.5); stroke();
      cx.beginPath(); cx.moveTo(7, 20.5); cx.lineTo(4, 17.5); cx.lineTo(7, 14.5); stroke();
      cx.beginPath(); cx.moveTo(20, 12); cx.lineTo(20, 14); cx.quadraticCurveTo(20, 17.5, 16.5, 17.5); cx.lineTo(4, 17.5); stroke();
      break;
    case "repeat-one":
      cx.beginPath(); cx.moveTo(17, 3.5); cx.lineTo(20, 6.5); cx.lineTo(17, 9.5); stroke();
      cx.beginPath(); cx.moveTo(4, 12); cx.lineTo(4, 10); cx.quadraticCurveTo(4, 6.5, 7.5, 6.5); cx.lineTo(20, 6.5); stroke();
      cx.beginPath(); cx.moveTo(7, 20.5); cx.lineTo(4, 17.5); cx.lineTo(7, 14.5); stroke();
      cx.beginPath(); cx.moveTo(20, 12); cx.lineTo(20, 14); cx.quadraticCurveTo(20, 17.5, 16.5, 17.5); cx.lineTo(4, 17.5); stroke();
      cx.font = "700 9px sans-serif";
      cx.textAlign = "center";
      cx.textBaseline = "middle";
      cx.fillText("1", 12, 12.4);
      break;
    case "heart":
    case "heart-filled": {
      cx.beginPath();
      cx.moveTo(12, 20.2);
      cx.bezierCurveTo(6.5, 16.3, 3.2, 13.2, 3.2, 9.3);
      cx.bezierCurveTo(3.2, 6.4, 5.5, 4.2, 8.2, 4.2);
      cx.bezierCurveTo(10, 4.2, 11.3, 5.2, 12, 6.6);
      cx.bezierCurveTo(12.7, 5.2, 14, 4.2, 15.8, 4.2);
      cx.bezierCurveTo(18.5, 4.2, 20.8, 6.4, 20.8, 9.3);
      cx.bezierCurveTo(20.8, 13.2, 17.5, 16.3, 12, 20.2);
      cx.closePath();
      if (name === "heart-filled") fill();
      else stroke();
      break;
    }
    case "search":
      cx.beginPath(); cx.arc(11, 11, 6.5, 0, Math.PI * 2); stroke();
      line(16, 16, 20.5, 20.5);
      break;
    case "home":
      cx.beginPath();
      cx.moveTo(3.5, 11.2); cx.lineTo(12, 4); cx.lineTo(20.5, 11.2); stroke();
      cx.beginPath();
      cx.moveTo(5.8, 9.8); cx.lineTo(5.8, 19.5); cx.lineTo(18.2, 19.5); cx.lineTo(18.2, 9.8); stroke();
      break;
    case "radio":
      cx.beginPath(); cx.moveTo(7, 8.5); cx.lineTo(16.5, 3.5); stroke();
      cx.beginPath();
      cx.moveTo(5.2, 8.5); cx.lineTo(18.8, 8.5); cx.quadraticCurveTo(20.8, 8.5, 20.8, 10.5);
      cx.lineTo(20.8, 18.5); cx.quadraticCurveTo(20.8, 20.5, 18.8, 20.5); cx.lineTo(5.2, 20.5);
      cx.quadraticCurveTo(3.2, 20.5, 3.2, 18.5); cx.lineTo(3.2, 10.5); cx.quadraticCurveTo(3.2, 8.5, 5.2, 8.5); cx.closePath(); stroke();
      cx.beginPath(); cx.arc(8.2, 14.5, 2.4, 0, Math.PI * 2); stroke();
      line(13, 13, 17.5, 13);
      line(13, 16.5, 17.5, 16.5);
      break;
    case "library":
      cx.beginPath(); cx.moveTo(5, 4); cx.lineTo(5, 20); stroke();
      cx.beginPath(); cx.moveTo(10, 4); cx.lineTo(10, 20); stroke();
      cx.beginPath(); cx.moveTo(15.2, 5.2); cx.lineTo(19.2, 4); cx.lineTo(20.5, 19); cx.lineTo(16.5, 20.2); cx.closePath(); stroke();
      break;
    case "settings":
      line(4, 7, 20, 7);
      line(4, 12, 20, 12);
      line(4, 17, 20, 17);
      cx.beginPath(); cx.arc(9, 7, 2.2, 0, Math.PI * 2); fill();
      cx.beginPath(); cx.arc(15, 12, 2.2, 0, Math.PI * 2); fill();
      cx.beginPath(); cx.arc(7.5, 17, 2.2, 0, Math.PI * 2); fill();
      break;
    case "back":
      cx.beginPath(); cx.moveTo(15, 5); cx.lineTo(8, 12); cx.lineTo(15, 19); stroke();
      break;
    case "chevron-right":
      cx.beginPath(); cx.moveTo(9.5, 5.5); cx.lineTo(16, 12); cx.lineTo(9.5, 18.5); stroke();
      break;
    case "theme":
      cx.beginPath();
      cx.arc(12, 12, 8.2, 0.4, Math.PI * 1.55);
      cx.bezierCurveTo(9, 13.2, 12.2, 8, 19.8, 7.2);
      stroke();
      break;
    case "plugin":
      cx.beginPath(); cx.moveTo(4, 4); cx.lineTo(11, 4); cx.lineTo(11, 11); cx.lineTo(4, 11); cx.closePath(); stroke();
      cx.beginPath(); cx.moveTo(13, 4); cx.lineTo(20, 4); cx.lineTo(20, 11); cx.lineTo(13, 11); cx.closePath(); stroke();
      cx.beginPath(); cx.moveTo(4, 13); cx.lineTo(11, 13); cx.lineTo(11, 20); cx.lineTo(4, 20); cx.closePath(); stroke();
      cx.beginPath(); cx.arc(16.5, 16.5, 3.5, 0, Math.PI * 2); stroke();
      break;
    case "volume":
      cx.beginPath(); cx.moveTo(4, 9.5); cx.lineTo(8, 9.5); cx.lineTo(12.5, 5.5); cx.lineTo(12.5, 18.5); cx.lineTo(8, 14.5); cx.lineTo(4, 14.5); cx.closePath(); stroke();
      cx.beginPath(); cx.arc(12.5, 12, 5.5, -0.9, 0.9); stroke();
      cx.beginPath(); cx.arc(12.5, 12, 9, -0.8, 0.8); stroke();
      break;
    case "queue":
      cx.beginPath(); cx.arc(5, 7, 1.2, 0, Math.PI * 2); fill();
      cx.beginPath(); cx.arc(5, 12, 1.2, 0, Math.PI * 2); fill();
      cx.beginPath(); cx.arc(5, 17, 1.2, 0, Math.PI * 2); fill();
      line(9, 7, 20, 7);
      line(9, 12, 20, 12);
      line(9, 17, 20, 17);
      break;
    case "check":
      cx.beginPath(); cx.moveTo(5, 12.5); cx.lineTo(10, 17.5); cx.lineTo(19.5, 6.5); stroke();
      break;
    case "plus":
      line(12, 5, 12, 19);
      line(5, 12, 19, 12);
      break;
    case "download":
      line(12, 4, 12, 15);
      cx.beginPath(); cx.moveTo(7.5, 10.8); cx.lineTo(12, 15.3); cx.lineTo(16.5, 10.8); stroke();
      cx.beginPath(); cx.moveTo(4.5, 19.5); cx.lineTo(19.5, 19.5); stroke();
      break;
    case "trash":
      line(4.5, 6.5, 19.5, 6.5);
      cx.beginPath(); cx.moveTo(9, 6.5); cx.lineTo(9.8, 4.2); cx.lineTo(14.2, 4.2); cx.lineTo(15, 6.5); stroke();
      cx.beginPath(); cx.moveTo(6.5, 6.5); cx.lineTo(7.6, 20); cx.lineTo(16.4, 20); cx.lineTo(17.5, 6.5); stroke();
      line(10.2, 10, 10.6, 16.5);
      line(13.8, 10, 13.4, 16.5);
      break;
    case "x":
    case "close":
      line(6, 6, 18, 18);
      line(18, 6, 6, 18);
      break;
    case "info":
      cx.beginPath(); cx.arc(12, 12, 8.5, 0, Math.PI * 2); stroke();
      cx.beginPath(); cx.arc(12, 8, 1.2, 0, Math.PI * 2); fill();
      line(12, 11, 12, 16.5);
      break;
    case "disc":
      cx.beginPath(); cx.arc(12, 12, 8.5, 0, Math.PI * 2); stroke();
      cx.beginPath(); cx.arc(12, 12, 2.6, 0, Math.PI * 2); stroke();
      break;
    default:
      break;
  }
  cx.restore();
}

export function Icon(props: IconProps) {
  return () => {
    const { name, size = 22, color, strokeWidth = 1.8 } = props;
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <Canvas
        style={{ width: size, height: size }}
        draw={(cx, canvasSize) => {
          // Read the theme inside draw so the canvas redraws when the theme changes.
          const palette = resolvedTheme().palette;
          const c = color ?? palette.ink;
          drawIcon(cx, Math.min(canvasSize.width, canvasSize.height), name, c, strokeWidth);
        }}
      />
    );
  };
}

// ---------- Pressable & buttons ----------

export function pressMotion(r: ResolvedTheme): ViewStyle {
  return {
    transitionProperty: "opacity, transform, background-color",
    transitionDuration: r.reduceMotion ? 0 : 180,
    transitionTimingFunction: "ease-out",
  } as ViewStyle;
}

export interface IconButtonProps {
  icon: IconName;
  onPress: () => void;
  label: string;
  testID?: string;
  size?: number;
  iconSize?: number;
  tone?: Tone;
  color?: string;
  disabled?: boolean;
  style?: ViewStyle | ViewStyle[];
}

export function IconButton(props: IconButtonProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { icon, onPress, label, testID, size = 40, iconSize = 22, tone, color, disabled, style } = props;
    const c = color ?? (tone ? toneColor(tone, p) : p.ink);
    return (
      <View
        role="button"
        accessibilityLabel={label}
        testID={testID}
        disabled={disabled}
        onPress={onPress}
        style={[
          {
            width: size,
            height: size,
            borderRadius: size / 2,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as ViewStyle,
          style as any,
        ]}
        activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as ViewStyle}
      >
        <Icon name={icon} size={iconSize} color={c} />
      </View>
    );
  };
}

export interface ChipProps {
  label: string;
  selected?: boolean;
  onPress: () => void;
  testID?: string;
  style?: ViewStyle;
}

export function Chip(props: ChipProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { label, selected, onPress, testID, style } = props;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        accessibilityState={{ selected: Boolean(selected) }}
        testID={testID}
        onPress={onPress}
        style={[
          {
            height: 34,
            paddingHorizontal: 14,
            borderRadius: 999,
            alignItems: "center",
            justifyContent: "center",
            backgroundColor: selected ? p.accent : p.panel2,
            ...pressMotion(r),
          } as ViewStyle,
          style as any,
        ]}
        activeStyle={{ opacity: 0.75, transform: [{ scale: 0.98 }] } as ViewStyle}
      >
        <Txt size={13.5} weight={selected ? 600 : 500} color={selected ? p.on_accent : p.soft} numberOfLines={1}>
          {label}
        </Txt>
      </View>
    );
  };
}

// ---------- Page header ----------

export interface ScreenHeaderProps {
  title: string;
  onBack?: () => void;
  right?: any;
  testID?: string;
}

export function ScreenHeader(props: ScreenHeaderProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        style={{
          flexDirection: "row",
          alignItems: "center",
          gap: 6,
          paddingHorizontal: 12,
          paddingTop: 10,
          paddingBottom: 8,
          minHeight: 56,
        }}
      >
        <IconButton icon="back" label="返回" onPress={props.onBack ?? (() => {})} testID="header-back" />
        <Txt font="title" size={21} weight={700} tone="ink" style={{ flex: 1 }} numberOfLines={1} testID={props.testID}>
          {props.title}
        </Txt>
        {props.right ?? null}
      </View>
    );
  };
}

// ---------- Cover ----------

export interface CoverProps {
  title: string;
  artwork?: string;
  tone?: string;
  size: number;
  shape?: "square" | "circle" | "disc" | "hidden";
  radius?: number;
  glyphSize?: number;
  spinning?: boolean;
  testID?: string;
}

export function Cover(props: CoverProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { title, artwork, tone, size, shape = "square", radius, glyphSize, spinning, testID } = props;
    if (shape === "hidden") return null;
    const disc = shape === "disc";
    const round = shape === "circle" || disc;
    const outerRadius = round ? size / 2 : (radius ?? Math.max(8, Math.round(size * 0.16)));
    const base = tone ?? p.track;
    const gradient = `linear-gradient(140deg, ${lighten(base, 0.18)}, ${base})`;
    const glyph = Array.from(title.trim())[0] ?? "M";

    const inner = (
      <View
        testID={testID}
        style={{
          width: size,
          height: size,
          borderRadius: outerRadius,
          backgroundColor: disc ? p.ink : p.coverbg,
          overflow: "hidden",
          alignItems: "center",
          justifyContent: "center",
          ...(spinning && !r.reduceMotion
            ? {
                animationName: "spin" as const,
                animationDuration: "22s",
                animationTimingFunction: "linear" as const,
                animationIterationCount: "infinite" as const,
              }
            : {}),
        }}
      >
        <View
          style={{
            position: "absolute",
            left: disc ? size * 0.13 : 0,
            top: disc ? size * 0.13 : 0,
            width: disc ? size * 0.74 : size,
            height: disc ? size * 0.74 : size,
            borderRadius: round ? size / 2 : outerRadius,
            backgroundColor: p.coverbg,
            backgroundImage: gradient,
            alignItems: "center",
            justifyContent: "center",
            overflow: "hidden",
          }}
        >
          <Txt
            color="#ffffff"
            size={glyphSize ?? Math.max(14, Math.round(size * 0.36))}
            weight={700}
            font={r.typography.serif ? "title" : "ui"}
            style={{ opacity: 0.92 }}
          >
            {glyph}
          </Txt>
        </View>
        {artwork ? (
          <Image
            src={artwork}
            fadeDuration={160}
            style={{
              position: "absolute",
              left: 0,
              top: 0,
              width: size,
              height: size,
              borderRadius: outerRadius,
              objectFit: "cover",
            }}
          />
        ) : null}
      </View>
    );
    return inner;
  };
}

// ---------- Station row ----------

export interface StationRowProps {
  station: RadioStation;
  onPlay: (station: RadioStation) => void;
  showFollow?: boolean;
  showFavorite?: boolean;
  testID?: string;
}

export function StationRow(props: StationRowProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { station, onPlay, showFollow = true, showFavorite = showFollow, testID } = props;
    const isCurrent = track()?.stationId === station.id;
    const isPlaying = isCurrent && (playback().status === "playing" || playback().status === "loading");
    const isFollowed = followed().includes(station.id);
    const isFavorite = favorites().includes(station.id);
    const sub = [station.country || station.countryCode, station.tags].filter(Boolean).join(" · ");
    return (
      <View
        testID={testID ?? `station-row-${station.id}`}
        style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 9 }}
      >
        <View
          role="button"
          accessibilityLabel={`播放 ${station.name}`}
          testID={`station-play-${station.id}`}
          onPress={() => onPlay(station)}
          style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1, ...pressMotion(r) } as ViewStyle}
          activeStyle={{ opacity: 0.7 } as ViewStyle}
        >
          <Cover title={station.name} artwork={station.favicon || undefined} size={46} shape="square" radius={12} tone={station.favicon ? p.coverbg : undefined} glyphSize={18} />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={15} weight={isCurrent ? 700 : 600} tone={isCurrent ? "accent" : "ink"} numberOfLines={1}>
              {station.name}
            </Txt>
            <Txt size={12.5} tone="muted" numberOfLines={1} style={{ color: isCurrent ? p.accent_ink : p.muted }}>
              {isCurrent && isPlaying ? "正在播放 · " : ""}{sub}
            </Txt>
          </View>
        </View>
        {showFavorite ? (
          <IconButton
            icon={isFavorite ? "heart-filled" : "heart"}
            label={isFavorite ? `取消收藏 ${station.name}` : `收藏 ${station.name}`}
            testID={`station-favorite-${station.id}`}
            size={34}
            iconSize={17}
            color={isFavorite ? p.accent : p.dim}
            onPress={() => toggleFavorite(station.id)}
          />
        ) : null}
        {showFollow ? (
          <IconButton
            icon={isFollowed ? "check" : "plus"}
            label={isFollowed ? `取消订阅 ${station.name}` : `订阅 ${station.name}`}
            testID={`station-follow-${station.id}`}
            size={36}
            iconSize={18}
            color={isFollowed ? p.accent : p.dim}
            onPress={() => toggleFollow(station.id)}
          />
        ) : null}
      </View>
    );
  };
}

// ---------- Utilities ----------

export function formatTime(sec: number): string {
  if (!Number.isFinite(sec) || sec < 0) return "0:00";
  const s = Math.floor(sec);
  const m = Math.floor(s / 60);
  const r = s % 60;
  return `${m}:${r.toString().padStart(2, "0")}`;
}

export function formatBitrate(station: RadioStation): string {
  const parts: string[] = [];
  if (station.codec) parts.push(station.codec);
  if (station.bitrate > 0) parts.push(`${station.bitrate} kbps`);
  return parts.join(" · ");
}

export function HorizontalChips(props: { children: any; style?: ViewStyle }) {
  return () => {
    return (
      <Scroll
        horizontal
        style={[{ flexGrow: 0, flexShrink: 0 }, props.style] as any}
        contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8, paddingHorizontal: 20 } as ViewStyle}
      >
        {props.children}
      </Scroll>
    );
  };
}
