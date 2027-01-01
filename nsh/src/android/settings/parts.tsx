// Android 设置域通用小组件：单列移动端布局、真实控件与确认弹层。
import { View } from "nsh";
import { Input, Switch } from "nsh/base";
import { resolvedTheme } from "../../store";
import { Icon, Txt, pressMotion } from "../../ui";
import type { IconName } from "../../ui";

export function SectionTitle(props: { label: string; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    return (
      <Txt font="title" size={16} weight={700} tone="ink" testID={props.testID}>
        {props.label}
      </Txt>
    );
  };
}

export function NavRow(props: { label: string; value?: string; icon?: IconName; onPress: () => void; testID?: string; accessibilityLabel?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.accessibilityLabel ?? props.label}
        testID={props.testID}
        onPress={props.onPress}
        style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 12, ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.65 } as any}
      >
        {props.icon ? (
          <View style={{ width: 34, height: 34, borderRadius: 11, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
            <Icon name={props.icon} size={18} color={p.soft} />
          </View>
        ) : null}
        <Txt size={15.5} weight={500} style={{ flex: 1 }} numberOfLines={1}>
          {props.label}
        </Txt>
        {props.value ? (
          <Txt size={13} tone="muted" numberOfLines={1} style={{ maxWidth: "48%" }}>
            {props.value}
          </Txt>
        ) : null}
        <Icon name="chevron-right" size={15} color={p.dim} />
      </View>
    );
  };
}

export function InfoRow(props: { label: string; value: string; testID?: string; valueTone?: "ink" | "soft" | "muted" | "accent" | "danger" }) {
  return () => {
    const r = resolvedTheme();
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 9 }}>
        <Txt size={14.5} tone="soft" style={{ flex: 1 }}>
          {props.label}
        </Txt>
        <Txt size={13.5} weight={500} tone={props.valueTone ?? "ink"} numberOfLines={2} style={{ maxWidth: "62%", textAlign: "right" } as any} testID={props.testID}>
          {props.value}
        </Txt>
      </View>
    );
  };
}

export function PillButton(props: {
  label: string;
  onPress: () => void;
  primary?: boolean;
  danger?: boolean;
  disabled?: boolean;
  testID?: string;
  accessibilityLabel?: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const bg = props.primary ? p.accent : p.panel2;
    const color = props.primary ? p.on_accent : props.danger ? "#d64541" : p.soft;
    return (
      <View
        role="button"
        accessibilityLabel={props.accessibilityLabel ?? props.label}
        testID={props.testID}
        disabled={props.disabled}
        onPress={props.onPress}
        style={{ height: 38, paddingHorizontal: 16, borderRadius: 999, backgroundColor: bg, alignItems: "center", justifyContent: "center", opacity: props.disabled ? 0.4 : 1, ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.7, transform: [{ scale: 0.98 }] } as any}
      >
        <Txt size={13.5} weight={600} color={color} numberOfLines={1}>
          {props.label}
        </Txt>
      </View>
    );
  };
}

export function ToggleRow(props: { label: string; hint?: string; checked: boolean; onChange: (v: boolean) => void; disabled?: boolean; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 10 }}>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15} weight={500}>{props.label}</Txt>
          {props.hint ? <Txt size={12.5} tone="muted">{props.hint}</Txt> : null}
        </View>
        <Switch
          testID={props.testID}
          accessibilityLabel={props.label}
          checked={props.checked}
          disabled={props.disabled}
          onChange={(e) => props.onChange(Boolean(e.checked))}
          style={{ width: 46, height: 28 }}
          trackStyle={{ width: 46, height: 28, borderRadius: 14, backgroundColor: props.checked ? p.accent : p.track }}
          thumbStyle={{ width: 22, height: 22, borderRadius: 11, backgroundColor: props.checked ? p.on_accent : p.bright, transform: `translateX(${props.checked ? 18 : 0}px)` }}
        />
      </View>
    );
  };
}

export function TextField(props: { label?: string; value: string; placeholder?: string; secure?: boolean; onChange: (v: string) => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ gap: 6, flex: 1 }}>
        {props.label ? <Txt size={12.5} tone="muted">{props.label}</Txt> : null}
        <Input
          testID={props.testID}
          value={props.value}
          placeholder={props.placeholder ?? ""}
          onChange={(e: { value: string }) => props.onChange(e.value)}
          style={{ height: 42, paddingHorizontal: 14, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
        />
      </View>
    );
  };
}

export function ConfirmDialog(props: {
  title: string;
  message: string;
  confirmLabel: string;
  cancelLabel?: string;
  danger?: boolean;
  onCancel: () => void;
  onConfirm: () => void;
  testID?: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        testID={props.testID ? `${props.testID}-overlay` : undefined}
        style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: "rgba(0,0,0,0.55)", alignItems: "center", justifyContent: "center", padding: 24 }}
      >
        <View
          testID={props.testID}
          style={{ width: "100%", maxWidth: 380, backgroundColor: p.panel, borderRadius: 20, padding: 20, gap: 10 }}
        >
          <Txt size={16} weight={600}>{props.title}</Txt>
          <Txt size={13} tone="muted" leading={19}>{props.message}</Txt>
          <View style={{ flexDirection: "row", justifyContent: "flex-end", gap: 8, marginTop: 6 }}>
            <View
              role="button"
              testID={props.testID ? `${props.testID}-cancel` : undefined}
              accessibilityLabel={props.cancelLabel ?? "取消"}
              onPress={props.onCancel}
              style={{ height: 38, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
            >
              <Txt size={13.5} weight={600} tone="soft">{props.cancelLabel ?? "取消"}</Txt>
            </View>
            <View
              role="button"
              testID={props.testID ? `${props.testID}-confirm` : undefined}
              accessibilityLabel={props.confirmLabel}
              onPress={props.onConfirm}
              style={{ height: 38, paddingHorizontal: 18, borderRadius: 999, backgroundColor: props.danger ? p.panel2 : p.accent, alignItems: "center", justifyContent: "center" }}
            >
              <Txt size={13.5} weight={600} tone={props.danger ? "danger" : "onAccent"}>{props.confirmLabel}</Txt>
            </View>
          </View>
        </View>
      </View>
    );
  };
}

export function Stepper(props: { label: string; value: number; display?: string; min: number; max: number; step: number; onChange: (v: number) => void; testID?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const round = (v: number) => Math.round(v * 100) / 100;
    const clamp = (v: number) => Math.max(props.min, Math.min(props.max, round(v)));
    const btn = (label: string, aria: string, target: number, testID?: string) => (
      <View
        role="button"
        accessibilityLabel={aria}
        testID={testID}
        onPress={() => props.onChange(target)}
        style={{ width: 32, height: 32, borderRadius: 16, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.65 } as any}
      >
        <Txt size={16} weight={600} tone="soft">{label}</Txt>
      </View>
    );
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingVertical: 6 }}>
        <Txt size={14.5} tone="soft" style={{ flex: 1 }}>{props.label}</Txt>
        {btn("−", `${props.label} 减少`, clamp(props.value - props.step), props.testID ? `${props.testID}-dec` : undefined)}
        <Txt size={13.5} weight={600} align="center" style={{ minWidth: 46 }} testID={props.testID}>
          {props.display ?? String(round(props.value))}
        </Txt>
        {btn("+", `${props.label} 增加`, clamp(props.value + props.step), props.testID ? `${props.testID}-inc` : undefined)}
      </View>
    );
  };
}

export function formatMinutes(totalSeconds: number): string {
  const sec = Math.max(0, Math.round(totalSeconds));
  if (sec < 60) return `${sec} 秒`;
  const totalMin = Math.floor(sec / 60);
  if (totalMin < 60) return `${totalMin} 分钟`;
  const h = Math.floor(totalMin / 60);
  const m = totalMin % 60;
  return m > 0 ? `${h} 小时 ${m} 分` : `${h} 小时`;
}
