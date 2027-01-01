import { Scroll, View } from "nsh";
import {
  a11y,
  appearance,
  appVersionLabel,
  openScreen,
  plugins,
  resolvedTheme,
  themeSpecs,
} from "../store";
import type { ScreenId } from "../store";
import { Icon, Txt, pressMotion } from "../ui";
import type { IconName } from "../ui";
import { excerptStore, studyStore } from "../ai/state";
import { ruleEntries } from "../ai/rules_state";

interface RowProps {
  icon: IconName;
  label: string;
  value?: string;
  testID?: string;
  onPress: () => void;
}

function SettingsRow(props: RowProps) {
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
            flexDirection: "row",
            alignItems: "center",
            gap: 14,
            paddingVertical: 12,
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.65 } as any}
      >
        <View
          style={{
            width: 38,
            height: 38,
            borderRadius: 12,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Icon name={props.icon} size={20} color={p.soft} />
        </View>
        <Txt size={16} weight={500} style={{ flex: 1 }} numberOfLines={1}>
          {props.label}
        </Txt>
        {props.value ? (
          <Txt size={13.5} tone="muted" numberOfLines={1}>
            {props.value}
          </Txt>
        ) : null}
        <Icon name="chevron-right" size={16} color={p.dim} />
      </View>
    );
  };
}

export function MePage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const enabledPlugins = plugins().filter((pl) => pl.enabled).length;
    const modeLabel = appearance() === "system" ? "跟随系统" : appearance() === "light" ? "浅色" : "深色";
    const a11yCount = (a11y().highContrast ? 1 : 0) + (a11y().eink ? 1 : 0) + (Math.abs(a11y().fontScale - 1) > 0.001 ? 1 : 0);

    return (
      <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
        <View style={{ width: "100%", maxWidth: 920, alignSelf: "center", paddingHorizontal: 20, paddingTop: 14, paddingBottom: 170, gap: 20 }}>
          <Txt font="title" size={26} weight={800} tracking={-0.4}>
            我的
          </Txt>

          <View style={{ flexDirection: "row", alignItems: "center", gap: 14 }}>
            <View
              style={{
                width: 58,
                height: 58,
                borderRadius: 16,
                backgroundColor: "#1E3E59",
                alignItems: "center",
                justifyContent: "center",
                gap: 5,
              }}
            >
              <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 5 }}>
                <View style={{ width: 6, height: 18, borderRadius: 3, backgroundColor: "#FFFFFF" }} />
                <View style={{ width: 6, height: 13, borderRadius: 3, backgroundColor: "#FFFFFF" }} />
                <View style={{ width: 6, height: 22, borderRadius: 3, backgroundColor: "#FFFFFF" }} />
              </View>
              <View style={{ width: 28, height: 5, borderRadius: 3, backgroundColor: "#7FE5C6" }} />
            </View>
            <View style={{ flex: 1, gap: 2 }}>
              <Txt font="title" size={20} weight={700}>MyTranscript</Txt>
              <Txt size={13} tone="muted" testID="app-version">{appVersionLabel()}</Txt>
            </View>
          </View>

          <View style={{ gap: 2 }}>
            <SettingsRow
              icon="theme"
              label="外观"
              value={`${modeLabel}${a11yCount > 0 ? ` · ${a11yCount} 项辅助` : ""}`}
              testID="row-appearance"
              onPress={() => openScreen("appearance" as ScreenId)}
            />
            <SettingsRow
              icon="disc"
              label="我的主题"
              value={`${r.spec.name} · ${themeSpecs().length}`}
              testID="row-themes"
              onPress={() => openScreen("themes")}
            />
            <SettingsRow
              icon="plugin"
              label="插件"
              value={`${enabledPlugins} / ${plugins().length}`}
              testID="row-plugins"
              onPress={() => openScreen("plugins")}
            />
            <SettingsRow
              icon="search"
              label="AI 助手"
              testID="row-ai"
              onPress={() => openScreen("ai")}
            />
            <SettingsRow
              icon="settings"
              label="智能规则"
              value={`${ruleEntries().filter((e) => e.enabled).length} 条启用`}
              testID="row-rules"
              onPress={() => openScreen("rules")}
            />
            <SettingsRow
              icon="queue"
              label="转写与字幕"
              testID="row-transcript"
              onPress={() => openScreen("transcript")}
            />
            <SettingsRow
              icon="library"
              label="学习与摘录"
              value={`${studyStore().vocab.length} 词 · ${excerptStore().items.length} 摘录`}
              testID="row-study"
              onPress={() => openScreen("study")}
            />
            <SettingsRow
              icon="disc"
              label="年度回顾"
              testID="row-year-end"
              onPress={() => openScreen("year-end")}
            />
            <SettingsRow
              icon="settings"
              label="AI 设置"
              testID="row-ai-settings"
              onPress={() => openScreen("ai-settings")}
            />
            <SettingsRow
              icon="info"
              label="关于"
              testID="row-about"
              onPress={() => openScreen("about")}
            />
          </View>

          <View style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingTop: 4 }}>
            <View style={{ width: 6, height: 6, borderRadius: 3, backgroundColor: p.accent }} />
            <Txt size={12.5} tone="dim">nsh 0.12 · Rust 内核 · TSX 界面</Txt>
          </View>
        </View>
      </Scroll>
    );
  };
}
