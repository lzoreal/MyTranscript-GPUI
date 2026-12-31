import { Scroll, View } from "nsh";
import { Slider, Switch } from "nsh/base";
import {
  a11y,
  appearance,
  openScreen,
  resetAppearance,
  resolvedTheme,
  setAppearance,
  updateA11y,
} from "../store";
import type { Appearance } from "../store";
import { Chip, Icon, ScreenHeader, Txt } from "../ui";

type A11yBool = "highContrast" | "eink" | "reduceMotion";

function ToggleRow(props: { label: string; hint?: string; field: A11yBool; testID: string; onChange: (v: boolean) => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const on = a11y()[props.field];
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 10 }}>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={16} weight={500}>{props.label}</Txt>
          {props.hint ? <Txt size={12.5} tone="muted">{props.hint}</Txt> : null}
        </View>
        <Switch
          testID={props.testID}
          accessibilityLabel={props.label}
          checked={on}
          onChange={(e) => props.onChange(Boolean(e.checked))}
          style={{ width: 46, height: 28 }}
          trackStyle={{ width: 46, height: 28, borderRadius: 14, backgroundColor: on ? p.accent : p.track }}
          thumbStyle={{ width: 22, height: 22, borderRadius: 11, backgroundColor: on ? p.on_accent : p.bright, transform: `translateX(${on ? 18 : 0}px)` }}
        />
      </View>
    );
  };
}

function FontScaleValue() {
  return () => {
    const v = a11y().fontScale;
    return (
      <Txt size={14} weight={600} tone="accent" testID="font-scale-value">
        {Math.round(v * 100)}%
      </Txt>
    );
  };
}

// The slider itself is not rebuilt while dragging: only its value binding reads the signal.
function FontScaleSlider() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <Slider
        testID="a11y-font-scale"
        accessibilityLabel="界面字号"
        value={a11y().fontScale}
        min={0.8}
        max={1.6}
        step={0.05}
        onChange={(e) => updateA11y({ fontScale: Number(e.value) })}
        style={{ width: "100%", height: 36 }}
        trackStyle={{ backgroundColor: p.track, height: 4, borderRadius: 2 }}
        indicatorStyle={{ backgroundColor: p.accent }}
        thumbStyle={{ backgroundColor: p.accent, width: 20, height: 20, borderRadius: 10 }}
      />
    );
  };
}

export function AppearancePage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const current = appearance();
    const modes: Array<{ id: Appearance; label: string }> = [
      { id: "system", label: "跟随系统" },
      { id: "light", label: "浅色" },
      { id: "dark", label: "深色" },
    ];

    return (
      <View style={{ flex: 1 }}>
        <ScreenHeader title="外观" />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 760, alignSelf: "center", paddingHorizontal: 20, paddingBottom: 120, gap: 28 }}>
            <View style={{ gap: 12 }}>
              <Txt font="title" size={17} weight={700}>显示模式</Txt>
              <View style={{ flexDirection: "row", gap: 8 }}>
                {modes.map((m) => (
                  <Chip
                    label={m.label}
                    selected={current === m.id}
                    testID={`appearance-mode-${m.id}`}
                    onPress={() => setAppearance(m.id)}
                  />
                ))}
              </View>
            </View>

            <View style={{ gap: 4 }}>
              <Txt font="title" size={17} weight={700}>主题</Txt>
              <View
                role="button"
                accessibilityLabel={`当前主题 ${r.spec.name}，打开我的主题`}
                testID="appearance-open-themes"
                onPress={() => openScreen("themes")}
                style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 12 }}
              >
                <View style={{ flexDirection: "row" }}>
                  <View style={{ width: 26, height: 26, borderRadius: 13, backgroundColor: p.bg }} />
                  <View style={{ width: 26, height: 26, borderRadius: 13, backgroundColor: p.accent, marginLeft: -8 }} />
                  <View style={{ width: 26, height: 26, borderRadius: 13, backgroundColor: p.ink, marginLeft: -8 }} />
                </View>
                <View style={{ flex: 1, gap: 2 }}>
                  <Txt size={16} weight={600}>{r.spec.name}</Txt>
                  <Txt size={12.5} tone="muted" numberOfLines={1}>{r.spec.id}</Txt>
                </View>
                <Icon name="chevron-right" size={16} color={p.dim} />
              </View>
            </View>

            <View style={{ gap: 4 }}>
              <Txt font="title" size={17} weight={700}>辅助显示</Txt>
              <ToggleRow
                label="高对比度"
                hint="加强文字与强调色对比，关闭歌词特效与封面取色"
                field="highContrast"
                testID="a11y-high-contrast"
                onChange={(v) => updateA11y({ highContrast: v })}
              />
              <ToggleRow
                label="E-Ink 模式"
                hint="灰度配色，关闭背景图与模糊"
                field="eink"
                testID="a11y-eink"
                onChange={(v) => updateA11y({ eink: v })}
              />
              <ToggleRow
                label="减少动效"
                field="reduceMotion"
                testID="a11y-reduce-motion"
                onChange={(v) => updateA11y({ reduceMotion: v })}
              />
            </View>

            <View style={{ gap: 10 }}>
              <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between" }}>
                <Txt font="title" size={17} weight={700}>界面字号</Txt>
                <FontScaleValue />
              </View>
              <FontScaleSlider />
              <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
                <Txt size={12} tone="dim">80%</Txt>
                <Txt size={12} tone="dim">160%</Txt>
              </View>
            </View>

            <View style={{ flexDirection: "row" }}>
              <Chip label="重置外观" testID="reset-appearance" onPress={resetAppearance} />
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
