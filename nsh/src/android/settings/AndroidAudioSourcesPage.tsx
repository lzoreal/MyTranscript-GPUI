// Android 音源页：只展示插件提供的音源/Provider 契约状态并跳转插件管理；不提供独立音源导入或商店。
import { Scroll, View } from "nsh";
import { goBack, openScreen, resolvedTheme } from "../../store";
import { ScreenHeader, Txt } from "../../ui";
import {
  hasAnyProviderImplementation,
  hasSourceImplementation,
  isRuntimeAvailable,
  missingPermissions,
  permissionLabel,
  pluginDisplayStatus,
  pluginRuntimeErrors,
  plugins,
  type InstalledPlugin,
} from "../../plugins";
import { InfoRow, PillButton, SectionTitle } from "./parts";

function isAudioPlugin(pl: InstalledPlugin): boolean {
  const m = pl.manifest;
  return Boolean(m.audioSource) || m.provides.includes("media.home") || m.provides.some((r) => r.startsWith("audio"));
}

function sourceKind(pl: InstalledPlugin): string {
  const m = pl.manifest;
  if (m.audioSource) return m.audioSource.media === "audiobook" ? "有声书音源 · 声明式" : "音乐音源 · 声明式";
  if (m.provides.includes("media.home")) return "音乐 Provider";
  if (m.provides.some((r) => r.startsWith("audio"))) return `音源 · ${m.provides.filter((r) => r.startsWith("audio")).join(" / ")}`;
  return "插件能力";
}

function sourceStatus(pl: InstalledPlugin, qjsReady: boolean): { label: string; ready: boolean; note?: string } {
  const m = pl.manifest;
  const runtimeReady = m.runtime === "declarative" || qjsReady;
  const missing = missingPermissions(m.permissions, pl.grantedPermissions);
  if (!runtimeReady) {
    return { label: "需 QuickJS 运行时", ready: false, note: "当前宿主未提供 QuickJS 运行时" };
  }
  if (!pl.enabled) return { label: "未启用", ready: false };
  if (missing.length > 0) {
    return { label: "缺少权限", ready: false, note: `缺少：${missing.map(permissionLabel).join("、")}` };
  }
  if (m.runtime === "quickjs" && !hasSourceImplementation(m.id) && !hasAnyProviderImplementation(m.id)) {
    return { label: "未注册实现", ready: false, note: "插件已启用，但音源实现尚未注册" };
  }
  return { label: "可用", ready: true };
}

function SourceCard(props: { plugin: InstalledPlugin; qjsReady: boolean; runtimeError?: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pl = props.plugin;
    const m = pl.manifest;
    const status = sourceStatus(pl, props.qjsReady);
    const display = pluginDisplayStatus(pl);
    return (
      <View testID={`android-audio-source-${m.id}`} style={{ paddingVertical: 12, gap: 4 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
          <Txt size={16} weight={600} numberOfLines={1} style={{ flexShrink: 1 }}>{m.name}</Txt>
          <Txt size={12} tone="dim">{m.version}</Txt>
          {pl.builtin ? (
            <View style={{ paddingVertical: 2, paddingHorizontal: 7, borderRadius: 999, backgroundColor: p.panel2 }}>
              <Txt size={11} tone="dim">内置</Txt>
            </View>
          ) : null}
        </View>
        <Txt size={13} weight={500} tone={status.ready ? "accent" : display === "needs-runtime" ? "muted" : "soft"} testID={`android-audio-source-status-${m.id}`}>
          {status.label}
        </Txt>
        {status.note ? (
          <Txt size={12.5} tone={status.label === "缺少权限" ? "danger" : "muted"} testID={`android-audio-source-note-${m.id}`}>
            {status.note}
          </Txt>
        ) : null}
        <View style={{ gap: 0, marginTop: 2 }}>
          <InfoRow label="类型" value={sourceKind(pl)} />
          <InfoRow label="运行方式" value={m.runtime === "declarative" ? "声明式" : "QuickJS 脚本"} />
          {m.audioSource ? (
            <>
              <InfoRow label="搜索接口" value={m.audioSource.search.url} />
              <InfoRow label="作品详情" value={m.audioSource.detail ? "已声明" : "未声明"} />
            </>
          ) : null}
          {m.provides.length > 0 ? <InfoRow label="提供能力" value={m.provides.join(" · ")} /> : null}
          <InfoRow label="权限" value={`已授予 ${(pl.grantedPermissions ?? []).filter((x) => m.permissions.includes(x)).length} / ${m.permissions.length}`} />
        </View>
        {props.runtimeError ? (
          <Txt size={12.5} tone="danger" testID={`android-audio-source-error-${m.id}`}>{props.runtimeError}</Txt>
        ) : null}
      </View>
    );
  };
}

export function AndroidAudioSourcesPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = plugins().filter(isAudioPlugin);
    const runtimeErrors = pluginRuntimeErrors();
    const qjsReady = isRuntimeAvailable("quickjs");
    const readyCount = list.filter((pl) => sourceStatus(pl, qjsReady).ready).length;

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="音源" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 2, paddingBottom: 150, gap: 16 }}>
            <Txt size={13} tone="muted" testID="android-audio-sources-summary">
              由插件提供 · 可用 {readyCount} / {list.length}
            </Txt>

            {list.length === 0 ? (
              <View testID="android-audio-sources-empty" style={{ alignItems: "center", paddingVertical: 44, gap: 10 }}>
                <Txt size={16} weight={600} tone="soft">暂无插件提供音源</Txt>
                <Txt size={13} tone="muted" align="center">在插件管理中导入音源插件后，这里会显示可用状态</Txt>
                <PillButton label="打开插件管理" primary testID="android-audio-sources-open-plugins" onPress={() => openScreen("android-plugin-management")} />
              </View>
            ) : (
              <>
                <View style={{ gap: 2 }}>
                  <SectionTitle label="插件音源" />
                  {list.map((pl) => (
                    <SourceCard plugin={pl} qjsReady={qjsReady} runtimeError={runtimeErrors[pl.manifest.id]} />
                  ))}
                </View>
                <View style={{ gap: 8 }}>
                  <Txt size={12.5} tone="muted" leading={18}>
                    音源的导入、启停与权限在插件管理中完成。
                  </Txt>
                  <PillButton label="打开插件管理" testID="android-audio-sources-open-plugins" onPress={() => openScreen("android-plugin-management")} />
                </View>
              </>
            )}
          </View>
        </Scroll>
      </View>
    );
  };
}
