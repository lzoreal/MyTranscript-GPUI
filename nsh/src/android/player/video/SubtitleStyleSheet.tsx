// "字幕样式" sheet body: 字号 / 行距 / 段间距 / 双语, reusing the shared reader prefs so video
// subtitles and the transcript reader stay in sync.

import { View } from "nsh";
import { Slider, Switch } from "nsh/base";
import { resolvedTheme } from "../../../store";
import { Txt } from "../../../ui";
import {
  MAX_FONT_SP,
  MAX_LEAD,
  MAX_PARA_DP,
  MIN_FONT_SP,
  MIN_LEAD,
  MIN_PARA_DP,
  fontLabel,
  leadLabel,
  paraLabel,
  readerPrefs,
  snapFont,
  snapLead,
  snapPara,
  updateReaderPrefs,
} from "../../transcript/transcriptState";

function SliderRow(props: {
  label: string;
  valueText: string;
  value: number;
  min: number;
  max: number;
  step: number;
  testID: string;
  onChange: (v: number) => void;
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
          trackStyle={{ backgroundColor: p.track, height: 4, borderRadius: 2 }}
          indicatorStyle={{ backgroundColor: p.accent }}
          thumbStyle={{ backgroundColor: p.accent, width: 18, height: 18, borderRadius: 9 }}
        />
      </View>
    );
  };
}

export function SubtitleStyleSheet() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const prefs = readerPrefs();
    return (
      <View style={{ paddingHorizontal: 20, paddingBottom: 8, gap: 10 }}>
        <SliderRow
          label="字号"
          valueText={fontLabel(prefs.fontSp)}
          value={prefs.fontSp}
          min={MIN_FONT_SP}
          max={MAX_FONT_SP}
          step={0.5}
          testID="android-video-style-font"
          onChange={(v) => updateReaderPrefs({ fontSp: snapFont(v) })}
        />
        <SliderRow
          label="行距"
          valueText={leadLabel(prefs.lead)}
          value={prefs.lead}
          min={MIN_LEAD}
          max={MAX_LEAD}
          step={0.05}
          testID="android-video-style-lead"
          onChange={(v) => updateReaderPrefs({ lead: snapLead(v) })}
        />
        <SliderRow
          label="段间距"
          valueText={paraLabel(prefs.paraDp)}
          value={prefs.paraDp}
          min={MIN_PARA_DP}
          max={MAX_PARA_DP}
          step={1}
          testID="android-video-style-para"
          onChange={(v) => updateReaderPrefs({ paraDp: snapPara(v) })}
        />
        <View style={{ flexDirection: "row", alignItems: "center", paddingVertical: 8, gap: 12 }}>
          <Txt size={15} weight={500} style={{ flex: 1 }}>
            双语
          </Txt>
          <Switch
            testID="android-video-style-bilingual"
            accessibilityLabel="双语"
            checked={prefs.bilingual}
            onChange={(e: any) => updateReaderPrefs({ bilingual: Boolean(e.checked) })}
            style={{ width: 46, height: 28 }}
            trackStyle={{ width: 46, height: 28, borderRadius: 14, backgroundColor: prefs.bilingual ? p.accent : p.track }}
            thumbStyle={{
              width: 22,
              height: 22,
              borderRadius: 11,
              backgroundColor: prefs.bilingual ? p.on_accent : p.bright,
              transform: `translateX(${prefs.bilingual ? 18 : 0}px)`,
            }}
          />
        </View>
      </View>
    );
  };
}
