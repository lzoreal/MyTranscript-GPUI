// Android 原生关于页：版本与应用信息、真实应用更新状态机、项目主页与开源许可。
// 更新能力复用 desktopUpdate/nsh/updater；桌面独有的退出时安装等入口不在移动端展示。
import { Scroll, View, openUrl, platform, signal } from "nsh";
import { appVersionLabel, goBack, resolvedTheme } from "../../store";
import { ScreenHeader, Txt } from "../../ui";
import {
  checkAppUpdate,
  downloadAppUpdate,
  installUpdateAndRestart,
  openUpdatePage,
  updateSourceConfigured,
  updateState,
} from "../../desktopUpdate";
import { downloadPercent, updateStatusText } from "../../desktopUpdateState";
import { NavRow, PillButton, SectionTitle, InfoRow } from "../settings/parts";
import { ActionChip } from "../transcript/AndroidUi";
import { ANDROID_DANGER } from "./parts";

const HOMEPAGE = "https://github.com/lzoreal/MyTranscript-GPUI";

const LICENSE_MIT =
  'MIT License\n\nCopyright (c) 2026 MyTranscript\n\nPermission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:\n\nThe above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.\n\nTHE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.';

const THIRD_PARTY =
  "· Native Shell (nsh) 运行时与 Android 宿主\n· Kotlin / AndroidX（Apache-2.0）\n· Rust 依赖 crate（MIT / Apache-2.0）\n\n各组件版权归其作者所有；完整许可文本见对应依赖仓库与打包元数据。";

const licensesOpen = signal(false);
const homeError = signal<string | null>(null);

function UpdatePanel() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const configured = updateSourceConfigured();
    const st = updateState();
    const status = updateStatusText(st, configured);
    const failed = Boolean(st.error);
    const pct = downloadPercent(st.received, st.total);
    const notes = (st.available?.notes || "").trim();

    return (
      <View testID="about-update" style={{ gap: 10 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <Txt size={14.5} tone="soft" style={{ flex: 1 }}>软件更新</Txt>
          <Txt
            size={13}
            weight={500}
            tone={failed ? "danger" : "muted"}
            numberOfLines={2}
            style={{ maxWidth: "64%", textAlign: "right" } as any}
            testID="update-status"
          >
            {status}
          </Txt>
        </View>

        {st.phase === "downloading" ? (
          <View testID="update-progress" style={{ height: 4, borderRadius: 2, backgroundColor: p.panel2, overflow: "hidden" }}>
            <View style={{ height: 4, width: `${pct ?? 100}%` as any, borderRadius: 2, backgroundColor: p.accent, opacity: pct === null ? 0.35 : 1 }} />
          </View>
        ) : null}

        {st.error && st.failedAt !== "check" ? (
          <Txt size={12.5} weight={500} color={ANDROID_DANGER} testID="update-error">{st.error}</Txt>
        ) : null}

        {notes && (st.phase === "available" || st.phase === "downloading" || st.phase === "downloaded") ? (
          <Txt size={12.5} leading={19} tone="muted" numberOfLines={5} testID="update-notes">{notes}</Txt>
        ) : null}

        {configured && (st.phase === "idle" || st.phase === "up-to-date" || st.phase === "error") ? (
          <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
            <PillButton label={st.phase === "error" ? "重试" : "检查更新"} primary testID="update-check" onPress={() => void checkAppUpdate()} />
          </View>
        ) : null}

        {st.phase === "available" ? (
          <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
            {st.available?.canInstall ? (
              <PillButton
                label={st.failedAt === "download" ? "重试下载" : "下载更新"}
                primary
                testID="update-download"
                onPress={() => void downloadAppUpdate()}
              />
            ) : (
              <ActionChip label="打开发布页" testID="update-open-url" height={38} tone="accent" onPress={() => void openUpdatePage()} />
            )}
          </View>
        ) : null}

        {st.phase === "downloaded" ? (
          <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
            <PillButton label="重启并安装" primary testID="update-install-restart" onPress={() => void installUpdateAndRestart()} />
          </View>
        ) : null}
      </View>
    );
  };
}

export function AndroidAboutPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;

    const openHomepage = () => {
      homeError.set(null);
      void openUrl(HOMEPAGE)
        .then((res) => {
          if (!res?.opened) homeError.set("无法打开浏览器");
        })
        .catch(() => homeError.set("无法打开浏览器"));
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID="android-about-page">
        <ScreenHeader title="关于" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 6, paddingBottom: 150, gap: 24 }}>
            <View style={{ alignItems: "center", gap: 10, paddingTop: 6 }}>
              <View style={{ width: 68, height: 68, borderRadius: 19, backgroundColor: "#1E3E59", justifyContent: "center", gap: 4, paddingHorizontal: 14 }}>
                <View style={{ flexDirection: "column", gap: 3 }}>
                  <View style={{ height: 4, borderRadius: 2, backgroundColor: "#F2F5F7", width: "86%" }} />
                  <View style={{ height: 4, borderRadius: 2, backgroundColor: "#F2F5F7", width: "64%" }} />
                  <View style={{ height: 4, borderRadius: 2, backgroundColor: "#5CC8BE", width: "74%" }} />
                </View>
              </View>
              <Txt font="title" size={22} weight={800} style={{ letterSpacing: -0.4 }}>MyTranscript</Txt>
              <Txt size={13} weight={500} tone="muted" testID="about-version">{appVersionLabel()}</Txt>
            </View>

            <View style={{ gap: 2 }}>
              <SectionTitle label="应用信息" />
              <InfoRow label="界面" value={`nsh · ${platform.os}`} testID="about-platform" />
              <InfoRow label="主题规范" value="theme.json schema v2" />
              <InfoRow label="插件协议" value="manifestVersion 1 · apiVersion 1" />
              <InfoRow label="电台目录" value="Radio Browser 精选子集" />
            </View>

            <View style={{ gap: 4 }}>
              <SectionTitle label="更新" />
              <UpdatePanel />
            </View>

            <View style={{ gap: 2 }}>
              <SectionTitle label="更多" />
              <NavRow label="项目主页" value="在浏览器打开" testID="about-homepage" onPress={openHomepage} />
              {homeError() ? <Txt size={12.5} weight={500} color={ANDROID_DANGER} testID="about-homepage-error">{homeError()}</Txt> : null}
              <NavRow
                label="开源许可"
                value={licensesOpen() ? "MIT · 收起" : "MIT"}
                testID="about-licenses"
                onPress={() => licensesOpen.set(!licensesOpen())}
              />
              {licensesOpen() ? (
                <View style={{ gap: 12, paddingTop: 4 }}>
                  <Txt size={12.5} leading={19} tone="muted" testID="about-license-mit">{LICENSE_MIT}</Txt>
                  <Txt size={12.5} leading={19} tone="muted" testID="about-license-third-party">{THIRD_PARTY}</Txt>
                </View>
              ) : null}
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
