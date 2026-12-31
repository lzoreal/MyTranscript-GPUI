import { Scroll, View } from "nsh";
import { appVersionLabel, resolvedTheme } from "../store";
import { ScreenHeader, Txt } from "../ui";
import { platform } from "nsh";
import { DESKTOP_SHORTCUTS, desktopAvailable, formatShortcut, shortcutStatus } from "../desktop";

function InfoRow(props: { label: string; value: string; testID?: string }) {
  return () => {
    return (
      <View style={{ flexDirection: "row", alignItems: "baseline", justifyContent: "space-between", gap: 16, paddingVertical: 8 }}>
        <Txt size={14} tone="muted">{props.label}</Txt>
        <Txt size={14} weight={500} tone="soft" style={{ flexShrink: 1, textAlign: "right" }} testID={props.testID}>{props.value}</Txt>
      </View>
    );
  };
}

export function AboutPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const info = platform;
    return (
      <View style={{ flex: 1 }}>
        <ScreenHeader title="关于" />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 680, alignSelf: "center", paddingHorizontal: 20, paddingBottom: 120, gap: 24 }}>
            <View style={{ alignItems: "center", gap: 10, paddingVertical: 16 }}>
              <View style={{ width: 78, height: 78, borderRadius: 22, backgroundColor: "#1E3E59", alignItems: "center", justifyContent: "center", gap: 6 }}>
                <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 6 }}>
                  <View style={{ width: 8, height: 24, borderRadius: 4, backgroundColor: "#FFFFFF" }} />
                  <View style={{ width: 8, height: 17, borderRadius: 4, backgroundColor: "#FFFFFF" }} />
                  <View style={{ width: 8, height: 29, borderRadius: 4, backgroundColor: "#FFFFFF" }} />
                </View>
                <View style={{ width: 38, height: 6, borderRadius: 3, backgroundColor: "#7FE5C6" }} />
              </View>
              <Txt font="title" size={22} weight={800}>MyTranscript</Txt>
              <Txt size={13} tone="muted">{appVersionLabel()}</Txt>
            </View>

            <View>
              <InfoRow label="界面" value={`nsh · ${info.os}`} testID="about-platform" />
              <InfoRow label="主题规范" value="theme.json schema v2" />
              <InfoRow label="插件协议" value="manifestVersion 1 · apiVersion 1" />
              <InfoRow label="电台目录" value="Radio Browser 精选子集" />
              <InfoRow label="广播数据" value="本地电台目录" />
            </View>

            {desktopAvailable ? (
              <View>
                <InfoRow label="桌面集成" value="应用菜单 · 托盘 · 全局快捷键" testID="about-desktop" />
                {DESKTOP_SHORTCUTS.map((s) => {
                  const status = shortcutStatus()[s.id];
                  const statusText = status === true ? "已生效" : status === false ? "被占用" : "未注册";
                  return (
                    <InfoRow
                      label={s.label}
                      value={`${formatShortcut(s.accelerator)} · ${statusText}`}
                      testID={`about-shortcut-${s.id}`}
                    />
                  );
                })}
              </View>
            ) : null}

            <View style={{ flexDirection: "row", alignItems: "center", gap: 6, justifyContent: "center" }}>
              <View style={{ width: 6, height: 6, borderRadius: 3, backgroundColor: p.accent }} />
              <Txt size={12.5} tone="dim">Rust 内核 · TSX 界面</Txt>
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
