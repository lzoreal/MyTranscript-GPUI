// Local Android transcript primitives: footer bottom sheet, chips, canvas glyphs.
// Self-contained so the transcript stream does not edit shared UI or other Android streams.

import { Canvas, Scroll, View, safeArea, windowSize } from "nsh";
import { resolvedTheme } from "../../store";
import { Icon, Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";

export type AndroidGlyphName =
  | "more"
  | "search"
  | "focus"
  | "fold"
  | "unfold"
  | "note"
  | "bookmark"
  | "captions"
  | "book"
  | "list"
  | "chevron-left"
  | "chevron-right";

function drawGlyph(cx: any, s: number, name: AndroidGlyphName, color: string, sw: number): void {
  const k = s / 24;
  cx.clearRect(0, 0, s, s);
  cx.save();
  cx.scale(k, k);
  cx.strokeStyle = color;
  cx.fillStyle = color;
  cx.lineWidth = sw;
  cx.lineCap = "round";
  cx.lineJoin = "round";
  const line = (x1: number, y1: number, x2: number, y2: number) => {
    cx.beginPath();
    cx.moveTo(x1, y1);
    cx.lineTo(x2, y2);
    cx.stroke();
  };
  switch (name) {
    case "more":
      for (const x of [6, 12, 18]) {
        cx.beginPath();
        cx.arc(x, 12, 1.6, 0, Math.PI * 2);
        cx.fill();
      }
      break;
    case "search":
      cx.beginPath();
      cx.arc(11, 11, 6, 0, Math.PI * 2);
      cx.stroke();
      line(15.5, 15.5, 20, 20);
      break;
    case "focus":
      line(4, 9, 4, 4);
      line(4, 4, 9, 4);
      line(15, 4, 20, 4);
      line(20, 4, 20, 9);
      line(20, 15, 20, 20);
      line(20, 20, 15, 20);
      line(9, 20, 4, 20);
      line(4, 20, 4, 15);
      break;
    case "fold":
      line(6, 9, 12, 15);
      line(18, 9, 12, 15);
      line(6, 15, 12, 9);
      line(18, 15, 12, 9);
      break;
    case "unfold":
      line(6, 9, 12, 3);
      line(18, 9, 12, 3);
      line(6, 15, 12, 21);
      line(18, 15, 12, 21);
      break;
    case "note":
      cx.beginPath();
      cx.rect(6, 4, 12, 16);
      cx.stroke();
      line(9, 9, 15, 9);
      line(9, 13, 15, 13);
      line(9, 17, 13, 17);
      break;
    case "bookmark":
      cx.beginPath();
      cx.moveTo(7, 4);
      cx.lineTo(17, 4);
      cx.lineTo(17, 20);
      cx.lineTo(12, 16);
      cx.lineTo(7, 20);
      cx.closePath();
      cx.stroke();
      break;
    case "captions":
      cx.beginPath();
      cx.rect(4, 6, 16, 12);
      cx.stroke();
      line(7, 14, 11, 14);
      line(13, 14, 17, 14);
      break;
    case "book":
      cx.beginPath();
      cx.moveTo(12, 6);
      cx.quadraticCurveTo(8, 4, 4, 5);
      cx.lineTo(4, 18);
      cx.quadraticCurveTo(8, 17, 12, 19);
      cx.quadraticCurveTo(16, 17, 20, 18);
      cx.lineTo(20, 5);
      cx.quadraticCurveTo(16, 4, 12, 6);
      cx.lineTo(12, 19);
      cx.stroke();
      break;
    case "list":
      for (const y of [7, 12, 17]) {
        cx.beginPath();
        cx.arc(5, y, 1.3, 0, Math.PI * 2);
        cx.fill();
        line(9, y, 20, y);
      }
      break;
    case "chevron-left":
      cx.beginPath();
      cx.moveTo(15, 5);
      cx.lineTo(8, 12);
      cx.lineTo(15, 19);
      cx.stroke();
      break;
    case "chevron-right":
      cx.beginPath();
      cx.moveTo(9, 5);
      cx.lineTo(16, 12);
      cx.lineTo(9, 19);
      cx.stroke();
      break;
    default:
      break;
  }
  cx.restore();
}

export function Glyph(props: { name: AndroidGlyphName; size?: number; color?: string; strokeWidth?: number }) {
  return () => {
    const p = resolvedTheme().palette;
    const { name, size = 20, color, strokeWidth = 1.8 } = props;
    return (
      <Canvas
        style={{ width: size, height: size }}
        draw={(cx, canvasSize) => {
          const c = color ?? resolvedTheme().palette.ink;
          drawGlyph(cx, Math.min(canvasSize.width, canvasSize.height), name, c, strokeWidth);
        }}
      />
    );
  };
}

export function GlyphButton(props: { name: AndroidGlyphName; label: string; onPress: () => void; testID?: string; size?: number; iconSize?: number; color?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { name, label, onPress, testID, size = 40, iconSize = 20, color } = props;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        testID={testID}
        onPress={onPress}
        style={{ width: size, height: size, borderRadius: size / 2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as any}
      >
        <Glyph name={name} size={iconSize} color={color ?? p.ink} />
      </View>
    );
  };
}

export function ActionChip(props: {
  label: string;
  onPress: () => void;
  selected?: boolean;
  testID?: string;
  height?: number;
  tone?: "accent" | "plain" | "danger";
  disabled?: boolean;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { label, onPress, selected, testID, height = 36, tone = "plain", disabled } = props;
    const bg = selected
      ? alpha(p.accent, luminance(p.bg) < 0.5 ? 0.24 : 0.14)
      : tone === "accent"
        ? alpha(p.accent, luminance(p.bg) < 0.5 ? 0.24 : 0.14)
        : alpha(p.ink, luminance(p.bg) < 0.5 ? 0.09 : 0.05);
    const fg = tone === "danger" ? "#D0574B" : selected || tone === "accent" ? p.accent : p.soft;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        accessibilityState={{ selected: Boolean(selected), disabled: Boolean(disabled) }}
        testID={testID}
        onPress={disabled ? undefined : onPress}
        style={{
          height,
          paddingHorizontal: 13,
          borderRadius: 999,
          backgroundColor: bg,
          alignItems: "center",
          justifyContent: "center",
          opacity: disabled ? 0.45 : 1,
          ...pressMotion(r),
        } as any}
        activeStyle={disabled ? undefined : ({ opacity: 0.72 } as any)}
      >
        <Txt size={13} weight={600} color={fg} numberOfLines={1}>
          {label}
        </Txt>
      </View>
    );
  };
}

export function SheetFrame(props: { title: string; closeLabel?: string; onClose: () => void; children?: any; maxHeightRatio?: number }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const insets = safeArea();
    const ws = windowSize();
    const maxH = Math.max(320, Math.round(ws.height * (props.maxHeightRatio ?? 0.84)));
    const dark = luminance(p.bg) < 0.5;
    return (
      <View style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, zIndex: 40 } as any}>
        <View
          accessibilityLabel={props.closeLabel ?? "关闭浮层"}
          onPress={props.onClose}
          style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, backgroundColor: alpha("#000000", dark ? 0.55 : 0.32) }}
        />
        <View
          testID="android-sheet"
          style={{
            position: "absolute",
            left: 0,
            right: 0,
            bottom: 0,
            maxHeight: maxH,
            backgroundColor: p.bg,
            borderTopLeftRadius: 26,
            borderTopRightRadius: 26,
            paddingTop: 6,
            paddingBottom: Math.max(insets.bottom, 10) + 8,
            borderTopWidth: 1,
            borderColor: alpha(p.ink, dark ? 0.08 : 0.06),
          } as any}
        >
          <View style={{ flexDirection: "row", alignItems: "center", paddingLeft: 20, paddingRight: 8, height: 50 }}>
            <Txt size={18} weight={700} color={p.ink} style={{ flex: 1 }} testID="android-sheet-title">
              {props.title}
            </Txt>
            <View
              role="button"
              accessibilityLabel={props.closeLabel ?? "关闭"}
              testID="android-sheet-close"
              onPress={props.onClose}
              style={{ width: 42, height: 42, borderRadius: 21, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as any}
            >
              <Icon name="close" size={18} color={p.muted} />
            </View>
          </View>
          {props.children}
        </View>
      </View>
    );
  };
}

export function SheetScroll(props: { children?: any; testID?: string }) {
  return () => {
    const ws = windowSize();
    return (
      <Scroll testID={props.testID} style={{ maxHeight: Math.max(240, Math.round(ws.height * 0.66)) }} contentStyle={{ paddingBottom: 6 }}>
        {props.children}
      </Scroll>
    );
  };
}

export function SheetLabel(props: { text: string }) {
  return () => {
    const p = resolvedTheme().palette;
    return (
      <Txt size={11.5} weight={700} color={p.dim} tracking={1.1} style={{ paddingHorizontal: 20, paddingTop: 12, paddingBottom: 4 }}>
        {props.text}
      </Txt>
    );
  };
}

export function SheetSupporting(props: { text: string }) {
  return () => {
    const p = resolvedTheme().palette;
    return (
      <Txt size={12} weight={500} color={p.dim} leading={18} style={{ paddingHorizontal: 20, paddingTop: 4, paddingBottom: 2 }}>
        {props.text}
      </Txt>
    );
  };
}

export function SheetRow(props: {
  label: string;
  value?: string;
  selected?: boolean;
  onPress?: () => void;
  testID?: string;
  disabled?: boolean;
  danger?: boolean;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { label, value, selected, onPress, testID, disabled, danger } = props;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        accessibilityState={{ selected: Boolean(selected), disabled: Boolean(disabled) }}
        testID={testID}
        onPress={disabled ? undefined : onPress}
        style={{
          marginHorizontal: 10,
          height: 48,
          borderRadius: 16,
          paddingHorizontal: 12,
          flexDirection: "row",
          alignItems: "center",
          opacity: disabled ? 0.4 : 1,
          ...pressMotion(r),
        } as any}
        activeStyle={disabled ? undefined : { backgroundColor: alpha(p.ink, 0.05) } as any}
      >
        <Txt size={15} weight={selected ? 700 : 500} color={danger ? "#D0574B" : selected ? p.accent : p.ink} style={{ flex: 1 }} numberOfLines={1}>
          {label}
        </Txt>
        {value ? (
          <Txt size={12.5} weight={500} color={p.muted} numberOfLines={1} style={{ marginLeft: 10 }}>
            {value}
          </Txt>
        ) : null}
        {selected ? (
          <View style={{ marginLeft: 8 }}>
            <Icon name="check" size={16} color={p.accent} />
          </View>
        ) : null}
      </View>
    );
  };
}

export function SwitchRow(props: { label: string; value: boolean; onChange: (next: boolean) => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const on = props.value;
    return (
      <View
        role="switch"
        accessibilityLabel={props.label}
        accessibilityState={{ checked: on }}
        testID={props.testID}
        onPress={() => props.onChange(!on)}
        style={{ marginHorizontal: 10, height: 48, borderRadius: 16, paddingHorizontal: 12, flexDirection: "row", alignItems: "center", ...pressMotion(r) } as any}
      >
        <Txt size={15} weight={500} color={p.ink} style={{ flex: 1 }}>
          {props.label}
        </Txt>
        <View
          style={{
            width: 44,
            height: 26,
            borderRadius: 13,
            padding: 3,
            alignItems: on ? "flex-end" : "flex-start",
            backgroundColor: on ? p.accent : alpha(p.ink, 0.18),
            ...(pressMotion(r) as any),
          }}
        >
          <View style={{ width: 20, height: 20, borderRadius: 10, backgroundColor: on ? p.on_accent : p.bg }} />
        </View>
      </View>
    );
  };
}

export function StepperRow(props: {
  label: string;
  valueLabel: string;
  onMinus: () => void;
  onPlus: () => void;
  minusDisabled?: boolean;
  plusDisabled?: boolean;
  testID?: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const btn = (label: string, glyph: "−" | "+", onPress: () => void, disabled: boolean, id: string) => (
      <View
        role="button"
        accessibilityLabel={`${props.label}${glyph === "+" ? "增加" : "减少"}`}
        testID={id}
        onPress={disabled ? undefined : onPress}
        style={{
          width: 40,
          height: 40,
          borderRadius: 20,
          alignItems: "center",
          justifyContent: "center",
          backgroundColor: alpha(p.ink, 0.07),
          opacity: disabled ? 0.35 : 1,
          ...pressMotion(r),
        } as any}
        activeStyle={disabled ? undefined : ({ opacity: 0.65 } as any)}
      >
        <Txt size={20} weight={500} color={p.ink}>
          {glyph}
        </Txt>
      </View>
    );
    return (
      <View style={{ marginHorizontal: 10, height: 52, borderRadius: 16, paddingHorizontal: 12, flexDirection: "row", alignItems: "center" }}>
        <Txt size={15} weight={500} color={p.soft} style={{ flex: 1 }}>
          {props.label}
        </Txt>
        <Txt size={13.5} weight={600} color={p.accent} style={{ marginRight: 10 }} testID={props.testID ? `${props.testID}-value` : undefined}>
          {props.valueLabel}
        </Txt>
        {btn("minus", "−", props.onMinus, Boolean(props.minusDisabled), props.testID ? `${props.testID}-minus` : "stepper-minus")}
        <View style={{ width: 6 }} />
        {btn("plus", "+", props.onPlus, Boolean(props.plusDisabled), props.testID ? `${props.testID}-plus` : "stepper-plus")}
      </View>
    );
  };
}

export function EmptyHint(props: { text: string; testID?: string }) {
  return () => {
    const p = resolvedTheme().palette;
    return (
      <Txt size={14} weight={500} color={p.dim} testID={props.testID} style={{ paddingHorizontal: 20, paddingTop: 22 }}>
        {props.text}
      </Txt>
    );
  };
}

export function InlineError(props: { text: string | null; testID?: string }) {
  return () => {
    if (!props.text) return <View />;
    return (
      <Txt size={12.5} weight={500} color="#D0574B" leading={18} testID={props.testID} style={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: 4 }}>
        {props.text}
      </Txt>
    );
  };
}
