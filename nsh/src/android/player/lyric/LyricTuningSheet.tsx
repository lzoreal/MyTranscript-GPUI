// "歌词排版" entry row and Android bottom sheet: layout / align / highlight / effect chips
// plus size, line gap and effect intensity sliders. All controls write the persisted
// lyric tuning override, so the lyrics panel updates immediately.

import { Scroll, View } from "nsh";
import { Slider } from "nsh/base";
import { resolvedTheme } from "../../../store";
import { Chip, Txt, pressMotion } from "../../../ui";
import { Sheet } from "../parts";
import { lyricTuning, resetLyricTuning, updateLyricTuning } from "./state";
import {
  ALIGN_OPTIONS,
  CURRENT_MAX,
  CURRENT_MIN,
  EFFECT_OPTIONS,
  GAP_MAX,
  GAP_MIN,
  HIGHLIGHT_OPTIONS,
  INTENSITY_MAX,
  INTENSITY_MIN,
  LAYOUT_OPTIONS,
  OTHER_MAX,
  OTHER_MIN,
  TUNING_STEP,
  effectiveLyricTuning,
  isDefaultLyricTuning,
  lyricTuningCaps,
  lyricTuningSummary,
  snapTuning,
} from "./tuning";

function TuningPillButton(props: { label: string; testID: string; onPress: () => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        testID={props.testID}
        onPress={props.onPress}
        style={{
          height: 32,
          paddingHorizontal: 13,
          borderRadius: 16,
          backgroundColor: p.panel2,
          alignItems: "center",
          justifyContent: "center",
          ...pressMotion(r),
        } as any}
        activeStyle={{ opacity: 0.6, transform: "scale(0.98)" } as any}
      >
        <Txt size={12.5} weight={600} tone="soft">
          {props.label}
        </Txt>
      </View>
    );
  };
}

function OptionChips(props: {
  label: string;
  options: ReadonlyArray<{ value: string; label: string }>;
  selected: string;
  prefix: string;
  onSelect: (value: string) => void;
}) {
  return () => {
    return (
      <View style={{ gap: 8 }}>
        <Txt size={12.5} weight={600} tone="dim">
          {props.label}
        </Txt>
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          {props.options.map((option) => (
            <Chip
              testID={`${props.prefix}-${option.value}`}
              label={option.label}
              selected={option.value === props.selected}
              onPress={() => props.onSelect(option.value)}
            />
          ))}
        </View>
      </View>
    );
  };
}

function TuningSlider(props: {
  label: string;
  valueText: string;
  value: number;
  min: number;
  max: number;
  step: number;
  testID: string;
  onChange: (value: number) => void;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ gap: 2 }}>
        <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", paddingTop: 4 }}>
          <Txt size={14} weight={500} tone="soft">
            {props.label}
          </Txt>
          <Txt size={14} weight={600} tone="accent">
            {props.valueText}
          </Txt>
        </View>
        <Slider
          testID={props.testID}
          accessibilityLabel={props.label}
          value={props.value}
          min={props.min}
          max={props.max}
          step={props.step}
          onChange={(e: any) => props.onChange(Number(e.value))}
          style={{ width: "100%", height: 36 }}
          trackStyle={{ height: 36, justifyContent: "center" }}
          indicatorStyle={{ backgroundColor: p.track, height: 4, borderRadius: 2 }}
          rangeStyle={{ backgroundColor: p.accent, height: 4, borderRadius: 2 }}
          thumbStyle={{ backgroundColor: p.accent, width: 18, height: 18, borderRadius: 9 }}
        />
      </View>
    );
  };
}

export function LyricTuningEntry(props: { onOpen: () => void }) {
  return () => {
    const r = resolvedTheme();
    const tune = lyricTuning();
    const effective = effectiveLyricTuning(r.lyricStyle, tune, lyricTuningCaps(r));
    const customized = !isDefaultLyricTuning(tune);
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingHorizontal: 4, paddingVertical: 2 }}>
        <View style={{ flex: 1, gap: 1 }}>
          <Txt size={13.5} weight={600} tone="soft">
            歌词排版
          </Txt>
          <Txt testID="android-lyric-tuning-summary" size={12} weight={500} tone="muted" numberOfLines={2}>
            {lyricTuningSummary(effective)}
          </Txt>
        </View>
        {customized ? (
          <TuningPillButton label="恢复" testID="android-lyric-tuning-reset" onPress={resetLyricTuning} />
        ) : null}
        <TuningPillButton label="调整" testID="android-lyric-tuning-entry" onPress={props.onOpen} />
      </View>
    );
  };
}

function TuningSheetBody() {
  return () => {
    const r = resolvedTheme();
    const tune = lyricTuning();
    const caps = lyricTuningCaps(r);
    const effective = effectiveLyricTuning(r.lyricStyle, tune, caps);
    const customized = !isDefaultLyricTuning(tune);
    const highlightOptions = caps.richHighlight
      ? HIGHLIGHT_OPTIONS
      : HIGHLIGHT_OPTIONS.filter((option) => option.value === "line" || option.value === "word");

    return (
      <Scroll style={{ maxHeight: 520 }} contentStyle={{ paddingHorizontal: 20, paddingBottom: 8, gap: 12 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingTop: 2 }}>
          <Txt testID="android-lyric-tuning-sheet-summary" size={12.5} weight={500} tone="muted" style={{ flex: 1 }} numberOfLines={2}>
            {lyricTuningSummary(effective)}
          </Txt>
          {customized ? (
            <TuningPillButton label="恢复默认" testID="android-lyric-tuning-sheet-reset" onPress={resetLyricTuning} />
          ) : null}
        </View>

        <OptionChips
          label="布局"
          options={LAYOUT_OPTIONS}
          selected={effective.layout}
          prefix="android-lyric-tuning-layout"
          onSelect={(value) => updateLyricTuning({ layout: value as any })}
        />
        <OptionChips
          label="对齐"
          options={ALIGN_OPTIONS}
          selected={effective.align}
          prefix="android-lyric-tuning-align"
          onSelect={(value) => updateLyricTuning({ align: value as any })}
        />
        <OptionChips
          label="高亮"
          options={highlightOptions}
          selected={effective.highlight}
          prefix="android-lyric-tuning-highlight"
          onSelect={(value) => updateLyricTuning({ highlight: value as any })}
        />
        {caps.effects ? (
          <OptionChips
            label="特效"
            options={EFFECT_OPTIONS}
            selected={effective.effect}
            prefix="android-lyric-tuning-effect"
            onSelect={(value) => updateLyricTuning({ effect: value as any })}
          />
        ) : null}

        <TuningSlider
          label="当前句字号"
          valueText={`${effective.currentScale.toFixed(2)}×`}
          value={effective.currentScale}
          min={CURRENT_MIN}
          max={CURRENT_MAX}
          step={TUNING_STEP}
          testID="android-lyric-tuning-current"
          onChange={(value) => updateLyricTuning({ currentScale: snapTuning(value, CURRENT_MIN) })}
        />
        <TuningSlider
          label="其余句字号"
          valueText={`${effective.otherScale.toFixed(2)}×`}
          value={effective.otherScale}
          min={OTHER_MIN}
          max={OTHER_MAX}
          step={TUNING_STEP}
          testID="android-lyric-tuning-other"
          onChange={(value) => updateLyricTuning({ otherScale: snapTuning(value, OTHER_MIN) })}
        />
        <TuningSlider
          label="行距"
          valueText={`${effective.lineGapScale.toFixed(2)}×`}
          value={effective.lineGapScale}
          min={GAP_MIN}
          max={GAP_MAX}
          step={TUNING_STEP}
          testID="android-lyric-tuning-gap"
          onChange={(value) => updateLyricTuning({ lineGapScale: snapTuning(value, GAP_MIN) })}
        />
        {caps.effects && effective.effect !== "none" ? (
          <TuningSlider
            label="特效强度"
            valueText={`${Math.round(effective.effectIntensity * 100)}%`}
            value={effective.effectIntensity}
            min={INTENSITY_MIN}
            max={INTENSITY_MAX}
            step={TUNING_STEP}
            testID="android-lyric-tuning-intensity"
            onChange={(value) => updateLyricTuning({ effectIntensity: snapTuning(value, 0) })}
          />
        ) : null}
      </Scroll>
    );
  };
}

export function LyricTuningSheet(props: { open: boolean; onClose: () => void }) {
  return () => {
    if (!props.open) return null;
    return (
      <Sheet open onClose={props.onClose} title="歌词排版">
        <TuningSheetBody />
      </Sheet>
    );
  };
}
