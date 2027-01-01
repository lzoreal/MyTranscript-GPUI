// Shared Android library page shell & small controls (cool-minimal, theme-token driven).

import { Scroll, View } from "nsh";
import { Input, Switch } from "nsh/base";
import { goBack, resolvedTheme } from "../../store";
import { Cover, IconButton, ScreenHeader, Txt, pressMotion, type IconName } from "../../ui";
import { ensureLibraryBoot, showTone } from "./state";

export function AndroidPage(props: { title: string; onBack?: () => void; hideHeader?: boolean; right?: any; testID?: string; children: any }) {
  return () => {
    void ensureLibraryBoot();
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID={props.testID}>
        {props.hideHeader ? null : <ScreenHeader title={props.title} onBack={props.onBack ?? goBack} right={props.right} />}
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 720, alignSelf: "center", paddingHorizontal: 20, paddingTop: props.hideHeader ? 4 : 4, paddingBottom: 160, gap: 16 }}>
            {props.children}
          </View>
        </Scroll>
      </View>
    );
  };
}

export function ActionPill(props: {
  label: string;
  onPress: () => void;
  primary?: boolean;
  active?: boolean;
  disabled?: boolean;
  testID?: string;
  accessibilityLabel?: string;
  small?: boolean;
  style?: any;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const disabled = Boolean(props.disabled);
    const primary = Boolean(props.primary);
    const active = Boolean(props.active);
    const bg = primary ? p.accent : active ? p.accent : p.panel2;
    const fg = primary || active ? p.on_accent : p.ink;
    return (
      <View
        role="button"
        accessibilityLabel={props.accessibilityLabel ?? props.label}
        accessibilityState={{ disabled, selected: active }}
        testID={props.testID}
        onPress={() => {
          if (!disabled) props.onPress();
        }}
        style={{
          height: props.small ? 32 : 40,
          paddingHorizontal: props.small ? 12 : 16,
          borderRadius: 999,
          backgroundColor: bg,
          alignItems: "center",
          justifyContent: "center",
          opacity: disabled ? 0.4 : 1,
          ...pressMotion(r),
          ...(props.style ?? {}),
        } as any}
      >
        <Txt size={props.small ? 12.5 : 13.5} weight={600} color={fg} numberOfLines={1}>
          {props.label}
        </Txt>
      </View>
    );
  };
}

export function SectionTitle(props: { title: string; trailing?: any; style?: any }) {
  return () => {
    const r = resolvedTheme();
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 10, ...(props.style ?? {}) } as any}>
        <Txt font="title" size={18} weight={700} style={{ flex: 1 }}>
          {props.title}
        </Txt>
        {props.trailing ?? null}
      </View>
    );
  };
}

export function EmptyState(props: { title: string; hint?: string; actionLabel?: string; onAction?: () => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View testID={props.testID} style={{ alignItems: "center", justifyContent: "center", paddingVertical: 48, gap: 10 }}>
        <Txt size={16} weight={600} tone="soft" align="center">
          {props.title}
        </Txt>
        {props.hint ? (
          <Txt size={13} tone="dim" align="center" leading={20}>
            {props.hint}
          </Txt>
        ) : null}
        {props.actionLabel && props.onAction ? <ActionPill label={props.actionLabel} onPress={props.onAction} testID={props.testID ? `${props.testID}-action` : undefined} /> : null}
      </View>
    );
  };
}

export function ToggleRow(props: { label: string; hint?: string; checked: boolean; onChange: (v: boolean) => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 8 }}>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15} weight={500}>
            {props.label}
          </Txt>
          {props.hint ? (
            <Txt size={12} tone="dim" leading={17}>
              {props.hint}
            </Txt>
          ) : null}
        </View>
        <Switch
          testID={props.testID}
          accessibilityLabel={props.label}
          checked={props.checked}
          onChange={(e: { checked?: boolean }) => props.onChange(Boolean(e.checked))}
          style={{ width: 46, height: 28 }}
          trackStyle={{ width: 46, height: 28, borderRadius: 14, backgroundColor: props.checked ? p.accent : p.track }}
          thumbStyle={{ width: 22, height: 22, borderRadius: 11, backgroundColor: props.checked ? p.on_accent : p.bright, transform: `translateX(${props.checked ? 18 : 0}px)` }}
        />
      </View>
    );
  };
}

export function ProgressLine(props: { value: number; height?: number; color?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pct = Math.max(0, Math.min(100, Number.isFinite(props.value) ? props.value * 100 : 0));
    const h = props.height ?? 3;
    return (
      <View style={{ height: h, borderRadius: h, backgroundColor: p.track, overflow: "hidden", width: "100%" }}>
        <View style={{ height: h, borderRadius: h, width: `${pct}%`, backgroundColor: props.color ?? p.accent }} />
      </View>
    );
  };
}

export function CountPill(props: { text: string; accent?: boolean; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        testID={props.testID}
        style={{
          paddingHorizontal: 8,
          height: 22,
          borderRadius: 999,
          alignItems: "center",
          justifyContent: "center",
          backgroundColor: props.accent ? p.accent : p.panel2,
        }}
      >
        <Txt size={11} weight={600} color={props.accent ? p.on_accent : p.muted} numberOfLines={1}>
          {props.text}
        </Txt>
      </View>
    );
  };
}

export function EpisodeCover(props: { title: string; artwork?: string; toneId: string; size: number; radius?: number }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <Cover
        title={props.title}
        artwork={props.artwork || undefined}
        size={props.size}
        shape="square"
        radius={props.radius ?? 14}
        glyphSize={Math.round(props.size * 0.38)}
        tone={props.artwork ? p.coverbg : showTone(props.toneId)}
      />
    );
  };
}

export function HeaderTextButton(props: { label: string; onPress: () => void; disabled?: boolean; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        accessibilityState={{ disabled: Boolean(props.disabled) }}
        testID={props.testID}
        onPress={() => {
          if (!props.disabled) props.onPress();
        }}
        style={{ paddingHorizontal: 10, height: 34, alignItems: "center", justifyContent: "center", opacity: props.disabled ? 0.4 : 1, ...pressMotion(r) } as any}
      >
        <Txt size={13} weight={600} tone="accent">
          {props.label}
        </Txt>
      </View>
    );
  };
}

export function IconAction(props: { icon: IconName; label: string; onPress: () => void; disabled?: boolean; testID?: string; color?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <IconButton
        icon={props.icon}
        label={props.label}
        testID={props.testID}
        size={34}
        iconSize={17}
        color={props.color ?? p.muted}
        disabled={props.disabled}
        onPress={props.onPress}
      />
    );
  };
}

export function DetailRow(props: { label: string; value: string }) {
  return () => {
    const r = resolvedTheme();
    return (
      <View style={{ flexDirection: "row", alignItems: "baseline", gap: 12, paddingVertical: 5 }}>
        <Txt size={13} tone="dim" style={{ width: 64 }}>
          {props.label}
        </Txt>
        <Txt size={13.5} tone="soft" style={{ flex: 1 }} leading={20}>
          {props.value}
        </Txt>
      </View>
    );
  };
}

export function SearchField(props: { value: string; placeholder: string; onChange: (v: string) => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <Input
        testID={props.testID}
        value={props.value}
        placeholder={props.placeholder}
        onChange={(e: { value: string }) => props.onChange(e.value)}
        style={{
          height: 42,
          paddingHorizontal: 16,
          borderRadius: 999,
          backgroundColor: p.panel2,
          color: p.ink,
          placeholderColor: p.dim,
          caretColor: p.accent,
          fontSize: 14,
          fontFamily: r.typography.ui,
        }}
      />
    );
  };
}
