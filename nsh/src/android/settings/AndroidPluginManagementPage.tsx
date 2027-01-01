// Android 插件管理页：本地导入插件、查看状态/权限/签名/错误，启停与移除确认；不提供插件市场入口。
import { Scroll, View, effect, signal, untracked } from "nsh";
import { Switch } from "nsh/base";
import { goBack, openScreen, resolvedTheme, showToast } from "../../store";
import { Icon, IconButton, ScreenHeader, Txt } from "../../ui";
import { pickFiles } from "../../platform/android";
import {
  base64ToBytes,
  disablePlugin,
  enablePlugin,
  importPluginBytes,
  isHighRiskPermission,
  isRuntimeAvailable,
  missingPermissions,
  permissionLabel,
  pluginDisplayStatus,
  pluginRuntimeErrors,
  plugins,
  pluginTrustPolicy,
  removePlugin,
  togglePermission,
  type InstalledPlugin,
} from "../../plugins";
import { ConfirmDialog, InfoRow, PillButton, SectionTitle } from "./parts";
import { isAudioPlugin, sourceKind, sourceStatus } from "./audioSources";

const MAX_IMPORT_BYTES = 16 * 1024 * 1024;

const importError = signal<string | null>(null);
const importBusy = signal<boolean>(false);
const pendingRemoveId = signal<string | null>(null);
const authTargetId = signal<string | null>(null);
const authChecked = signal<Record<string, boolean>>({});
const authError = signal<string | null>(null);

function closeAuthDialog(): void {
  authTargetId.set(null);
  authChecked.set({});
  authError.set(null);
}

function closeRemoveDialog(): void {
  pendingRemoveId.set(null);
}

async function pickPluginFile(): Promise<void> {
  if (importBusy()) return;
  importError.set(null);
  importBusy.set(true);
  try {
    const files = await pickFiles({
      mimeTypes: ["application/zip", "application/json", "text/javascript", "application/javascript"],
      multiple: false,
      maxBytes: MAX_IMPORT_BYTES,
    });
    if (!files || files.length === 0) return;
    const picked = files[0];
    if (picked.tooLarge) {
      importError.set("文件过大（上限 16 MB）");
      showToast("文件过大");
      return;
    }
    let bytes: Uint8Array | null = null;
    if (typeof picked.base64 === "string" && picked.base64.length > 0) {
      bytes = base64ToBytes(picked.base64);
    } else if (typeof picked.text === "string") {
      if (/\.zip$/i.test(picked.name)) {
        importError.set("当前环境无法读取插件压缩包");
        showToast("无法读取插件文件");
        return;
      }
      bytes = new TextEncoder().encode(picked.text);
    }
    if (!bytes || bytes.length === 0) {
      importError.set("无法读取插件文件");
      showToast("无法读取插件文件");
      return;
    }
    const res = await importPluginBytes(picked.name, bytes);
    if (!res.ok) {
      importError.set(res.message);
      showToast(res.message);
      return;
    }
    showToast(res.message);
  } catch {
    importError.set("无法读取插件文件");
    showToast("无法读取插件文件");
  } finally {
    importBusy.set(false);
  }
}

function pluginStatus(plugin: InstalledPlugin): { label: string; missing: string[] } {
  const missing = missingPermissions(plugin.manifest.permissions, plugin.grantedPermissions ?? []);
  switch (pluginDisplayStatus(plugin)) {
    case "running":
      return { label: missing.length > 0 ? "缺少权限" : "运行中", missing };
    case "needs-runtime":
      return { label: "需 QuickJS 运行时", missing };
    default:
      return { label: "未启用", missing };
  }
}

function signatureLabel(plugin: InstalledPlugin): string {
  return plugin.signature?.state === "trusted" ? "已验证签名" : "未签名";
}

function requestToggle(plugin: InstalledPlugin, nextEnabled: boolean): void {
  const id = plugin.manifest.id;
  if (!nextEnabled) {
    const res = disablePlugin(id);
    if (res.message) showToast(res.message);
    return;
  }
  const res = enablePlugin(id);
  if (res.ok) {
    if (res.message) showToast(res.message);
    return;
  }
  if (res.needsConfirmation) {
    const granted = new Set(plugin.grantedPermissions ?? []);
    const checked: Record<string, boolean> = {};
    for (const perm of plugin.manifest.permissions) checked[perm] = granted.has(perm);
    authChecked.set(checked);
    authError.set(null);
    authTargetId.set(id);
    return;
  }
  showToast(res.message);
}

function toggleAuthPermission(perm: string): void {
  authChecked.update((cur) => ({ ...cur, [perm]: !cur[perm] }));
  authError.set(null);
}

function confirmAuth(): void {
  const id = authTargetId();
  if (!id) return;
  const plugin = plugins().find((p) => p.manifest.id === id);
  if (!plugin) {
    closeAuthDialog();
    return;
  }
  const checked = authChecked();
  const selected = plugin.manifest.permissions.filter((perm) => checked[perm]);
  const res = enablePlugin(id, selected);
  if (res.ok) {
    closeAuthDialog();
    if (res.message) showToast(res.message);
    return;
  }
  if (res.needsConfirmation) {
    authError.set("请确认全部权限后再启用");
    return;
  }
  authError.set(res.message);
}

function confirmRemove(): void {
  const id = pendingRemoveId();
  if (!id) return;
  closeRemoveDialog();
  const res = removePlugin(id);
  if (res.message) showToast(res.message);
}

function PluginRow(props: { plugin: InstalledPlugin; runtimeError?: string; quickjsReady: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pl = props.plugin;
    const m = pl.manifest;
    const quickjs = m.runtime === "quickjs";
    const statusInfo = pluginStatus(pl);
    const status = statusInfo.label;
    const missing = statusInfo.missing;
    const on = pl.enabled && status !== "需 QuickJS 运行时";
    const granted = new Set(pl.grantedPermissions ?? []);
    const sourceLabel = m.audioSource
      ? m.audioSource.media === "audiobook"
        ? "有声书音源"
        : "音乐音源"
      : m.provides.includes("media.home")
        ? "音乐 Provider"
        : null;
    return (
      <View testID={`android-plugin-row-${m.id}`} style={{ flexDirection: "row", alignItems: "flex-start", gap: 12, paddingVertical: 14 }}>
        <View style={{ width: 40, height: 40, borderRadius: 12, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
          <Icon name="plugin" size={20} color={quickjs ? p.dim : p.soft} />
        </View>
        <View style={{ flex: 1, gap: 4 }}>
          <View style={{ flexDirection: "row", alignItems: "center", gap: 8, flexWrap: "wrap" }}>
            <Txt size={15.5} weight={600} numberOfLines={1} style={{ flexShrink: 1 }}>{m.name}</Txt>
            <Txt size={12} tone="dim">{m.version}</Txt>
            {pl.builtin ? (
              <View style={{ paddingVertical: 2, paddingHorizontal: 7, borderRadius: 999, backgroundColor: p.panel2 }}>
                <Txt size={11} tone="dim">内置</Txt>
              </View>
            ) : null}
            {sourceLabel ? (
              <View style={{ paddingVertical: 2, paddingHorizontal: 7, borderRadius: 999, backgroundColor: p.panel2 }}>
                <Txt size={11} tone="soft">{sourceLabel}</Txt>
              </View>
            ) : null}
          </View>
          <Txt size={12.5} tone={status === "运行中" ? "accent" : status === "缺少权限" ? "danger" : "muted"} testID={`android-plugin-status-${m.id}`}>
            {status} · {m.runtime}
          </Txt>
          {pl.enabled && missing.length > 0 ? (
            <Txt size={12} tone="danger" testID={`android-plugin-missing-${m.id}`}>
              缺少权限：{missing.map(permissionLabel).join("、")}
            </Txt>
          ) : null}
          {status === "需 QuickJS 运行时" && !props.quickjsReady ? (
            <Txt size={12} tone="dim" testID={`android-plugin-runtime-reason-${m.id}`}>
              QuickJS 运行时不可用
            </Txt>
          ) : null}
          {m.description ? <Txt size={13} tone="muted" leading={19}>{m.description}</Txt> : null}
          {m.permissions.length > 0 || m.provides.length > 0 ? (
            <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center", gap: 6, marginTop: 2 }}>
              {m.permissions.map((perm) => {
                const has = granted.has(perm);
                const highRisk = isHighRiskPermission(perm);
                const label = permissionLabel(perm);
                return (
                  <View
                    role="checkbox"
                   
                    testID={`android-plugin-perm-${m.id}-${perm}`}
                    accessibilityLabel={`${label}（${perm}）${highRisk ? " 高危" : ""} ${has ? "已授予" : "未授予"}`}
                    accessibilityState={{ checked: has }}
                    onPress={() => {
                      const res = togglePermission(m.id, perm);
                      if (res.message) showToast(res.message);
                    }}
                    style={{ flexDirection: "row", alignItems: "center", gap: 4, paddingVertical: 4, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, opacity: has ? 1 : 0.5 }}
                  >
                    <Txt size={11.5} weight={has ? 600 : 400} tone={has ? "accent" : "muted"}>{label}</Txt>
                    {highRisk ? <Txt size={10.5} weight={600} tone="danger">高危</Txt> : null}
                  </View>
                );
              })}
              {m.provides.map((role) => (
                <View style={{ paddingVertical: 4, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, opacity: 0.75 }}>
                  <Txt size={11.5} tone="dim">{role}</Txt>
                </View>
              ))}
            </View>
          ) : null}
          {!pl.builtin ? (
            <Txt size={11.5} tone="dim" testID={`android-plugin-signature-${m.id}`}>{m.id} · {signatureLabel(pl)}</Txt>
          ) : (
            <Txt size={11.5} tone="dim" testID={`android-plugin-id-${m.id}`}>{m.id}</Txt>
          )}
          {props.runtimeError ? (
            <Txt size={12} tone="danger" testID={`android-plugin-error-${m.id}`}>{props.runtimeError}</Txt>
          ) : null}
        </View>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 4 }}>
          <Switch
            testID={`android-plugin-switch-${m.id}`}
            accessibilityLabel={`${m.name} ${status}`}
            checked={on}
            disabled={status === "需 QuickJS 运行时"}
            onChange={(e) => requestToggle(pl, Boolean(e.checked))}
            style={{ width: 46, height: 28 }}
            trackStyle={{ width: 46, height: 28, borderRadius: 14, backgroundColor: on ? p.accent : p.track }}
            thumbStyle={{ width: 22, height: 22, borderRadius: 11, backgroundColor: on ? p.on_accent : p.bright, transform: `translateX(${on ? 18 : 0}px)` }}
          />
          {!pl.builtin ? (
            <IconButton
              icon="trash"
              label={`移除 ${m.name}`}
              testID={`android-plugin-remove-${m.id}`}
              size={34}
              iconSize={17}
              color={p.muted}
              onPress={() => pendingRemoveId.set(m.id)}
            />
          ) : null}
        </View>
      </View>
    );
  };
}

export function AndroidPluginManagementPage() {
  effect(() => {
    const reset = () => {
      importError.set(null);
      closeAuthDialog();
      closeRemoveDialog();
    };
    queueMicrotask(() => untracked(reset));
    return () => untracked(reset);
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = plugins();
    const runtimeErrors = pluginRuntimeErrors();
    const quickjsReady = isRuntimeAvailable("quickjs");
    const declarativeCount = list.filter((pl) => pl.manifest.runtime === "declarative").length;
    const quickjsCount = list.filter((pl) => pl.manifest.runtime === "quickjs").length;
    const enabledCount = list.filter((pl) => pluginDisplayStatus(pl) === "running").length;
    const audioList = list.filter(isAudioPlugin);
    const audioReady = audioList.filter((pl) => sourceStatus(pl, quickjsReady).ready).length;
    const importing = importBusy();

    const removeTarget = pendingRemoveId() ? list.find((pl) => pl.manifest.id === pendingRemoveId()) ?? null : null;
    const authTarget = authTargetId() ? list.find((pl) => pl.manifest.id === authTargetId()) ?? null : null;
    const authState = authChecked();

    return (
      <View style={{ flex: 1, backgroundColor: p.bg, position: "relative" }}>
        <ScreenHeader
          title="插件管理"
          onBack={goBack}
          right={
            <View
              role="button"
              accessibilityLabel="导入插件文件"
              accessibilityState={{ disabled: importing }}
              testID="android-plugin-import"
              onPress={() => void pickPluginFile()}
              style={{ flexDirection: "row", alignItems: "center", gap: 4, height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, opacity: importing ? 0.55 : 1 }}
            >
              <Icon name="download" size={16} color={p.soft} />
              <Txt size={13.5} weight={600} tone="soft">{importing ? "导入中" : "导入"}</Txt>
            </View>
          }
        />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 2, paddingBottom: 150, gap: 14 }}>
            <View testID="android-plugin-runtime" style={{ paddingVertical: 10, paddingHorizontal: 12, borderRadius: r.cardRadius, backgroundColor: p.panel2, gap: 3 }}>
              <Txt size={13.5} weight={600} tone={quickjsReady ? "accent" : "soft"}>
                {quickjsReady ? "QuickJS 运行时可用" : "QuickJS 运行时不可用"}
              </Txt>
              {!quickjsReady ? (
                <Txt size={12.5} tone="muted" leading={18}>
                  脚本插件可导入与查看，启用依赖宿主注入 QuickJS 运行时；声明式插件不受影响。
                </Txt>
              ) : null}
            </View>

            <Txt size={13} tone="muted" testID="android-plugin-summary">
              已启用 {enabledCount} · 声明式 {declarativeCount} · QuickJS {quickjsCount}
            </Txt>

            {importError() ? (
              <Txt size={13} tone="danger" testID="android-plugin-import-error">{importError()}</Txt>
            ) : null}

            <View style={{ gap: 2 }}>
              <SectionTitle label="已安装" />
              {list.length === 0 ? (
                <View testID="android-plugin-empty" style={{ paddingVertical: 32, alignItems: "center" }}>
                  <Txt size={13.5} tone="muted">暂无插件</Txt>
                </View>
              ) : (
                list.map((pl) => (
                  <PluginRow plugin={pl} runtimeError={runtimeErrors[pl.manifest.id]} quickjsReady={quickjsReady} />
                ))
              )}
            </View>

            <View style={{ gap: 2 }}>
              <SectionTitle label="音源" />
              <Txt size={12.5} tone="muted" leading={18}>音乐与有声书音源随插件提供，不提供独立音源导入；启用状态与权限在插件内管理。</Txt>
              {audioList.length === 0 ? (
                <Txt size={12.5} tone="muted" testID="android-plugin-audio-empty" style={{ paddingVertical: 6 }}>暂无插件提供音源</Txt>
              ) : (
                <View style={{ gap: 0 }}>
                  <InfoRow label="音源状态" value={`可用 ${audioReady} / ${audioList.length}`} testID="android-plugin-audio-summary" />
                  {audioList.map((pl) => {
                    const st = sourceStatus(pl, quickjsReady);
                    const err = runtimeErrors[pl.manifest.id];
                    const missing = missingPermissions(pl.manifest.permissions, pl.grantedPermissions ?? []);
                    const detail = missing.length > 0 && pl.enabled
                      ? `${st.label}（缺少：${missing.map(permissionLabel).join("、")}）`
                      : st.label;
                    return (
                      <InfoRow
                        label={pl.manifest.name}
                        value={`${sourceKind(pl)} · ${detail}${err ? " · 运行错误" : ""}`}
                        testID={`android-plugin-audio-${pl.manifest.id}`}
                      />
                    );
                  })}
                </View>
              )}
              <PillButton label="查看音源" testID="android-plugin-open-audio-sources" onPress={() => openScreen("android-audio-sources")} />
            </View>

            <View style={{ gap: 2 }}>
              <SectionTitle label="导入" />
              <InfoRow label="支持格式" value=".zip 插件包 / manifest JSON / 洛雪 .js" />
              <InfoRow label="签名要求" value={pluginTrustPolicy().requireSignature ? "仅允许签名包" : "未强制签名"} testID="android-plugin-signature-policy" />
              <InfoRow label="受信公钥" value={`${pluginTrustPolicy().trustedPublicKeys.length} 个`} />
            </View>
          </View>
        </Scroll>

        {authTarget ? (
          <View
            testID="android-plugin-auth-overlay"
            style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: "rgba(0,0,0,0.55)", alignItems: "center", justifyContent: "center", padding: 24 }}
          >
            <View testID={`android-plugin-auth-dialog-${authTarget.manifest.id}`} style={{ width: "100%", maxWidth: 420, backgroundColor: p.panel, borderRadius: 20, padding: 20, gap: 12 }}>
              <Txt size={16} weight={600}>启用「{authTarget.manifest.name}」</Txt>
              <Txt size={12.5} tone="muted">确认全部权限后启用</Txt>
              <View style={{ gap: 2 }}>
                {authTarget.manifest.permissions.map((perm) => {
                  const checked = Boolean(authState[perm]);
                  const highRisk = isHighRiskPermission(perm);
                  const label = permissionLabel(perm);
                  return (
                    <View
                      role="checkbox"
                     
                      testID={`android-plugin-auth-perm-${authTarget.manifest.id}-${perm}`}
                      accessibilityLabel={`${label}（${perm}）${highRisk ? " 高危" : ""}`}
                      accessibilityState={{ checked }}
                      onPress={() => toggleAuthPermission(perm)}
                      style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 8 }}
                    >
                      <View style={{ width: 20, height: 20, borderRadius: 6, backgroundColor: checked ? p.accent : p.track, alignItems: "center", justifyContent: "center" }}>
                        {checked ? <Icon name="check" size={14} color={p.on_accent} /> : null}
                      </View>
                      <View style={{ flex: 1, gap: 1 }}>
                        <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
                          <Txt size={14} weight={500}>{label}</Txt>
                          {highRisk ? <Txt size={11} weight={600} tone="danger">高危</Txt> : null}
                        </View>
                        <Txt size={11.5} tone="dim">{perm}</Txt>
                      </View>
                    </View>
                  );
                })}
                {authTarget.manifest.permissions.length === 0 ? (
                  <Txt size={12.5} tone="muted">该插件未声明权限</Txt>
                ) : null}
              </View>
              {authError() ? <Txt size={12.5} tone="danger" testID="android-plugin-auth-error">{authError()}</Txt> : null}
              <View style={{ flexDirection: "row", justifyContent: "flex-end", gap: 8, marginTop: 4 }}>
                <View role="button" testID={`android-plugin-auth-cancel-${authTarget.manifest.id}`} accessibilityLabel="取消" onPress={closeAuthDialog} style={{ height: 38, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
                  <Txt size={13.5} weight={600} tone="soft">取消</Txt>
                </View>
                <View role="button" testID={`android-plugin-auth-confirm-${authTarget.manifest.id}`} accessibilityLabel="启用" onPress={confirmAuth} style={{ height: 38, paddingHorizontal: 18, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
                  <Txt size={13.5} weight={600} tone="onAccent">启用</Txt>
                </View>
              </View>
            </View>
          </View>
        ) : null}

        {removeTarget ? (
          <ConfirmDialog
            testID={`android-plugin-remove-dialog-${removeTarget.manifest.id}`}
            title={`移除「${removeTarget.manifest.name}」`}
            message="插件文件与已授予权限将一并删除。"
            confirmLabel="移除"
            danger
            onCancel={closeRemoveDialog}
            onConfirm={confirmRemove}
          />
        ) : null}
      </View>
    );
  };
}
