import { Picker, Scroll, signal, View } from "nsh";
import { Switch } from "nsh/base";
import {
  disablePlugin,
  enablePlugin,
  importPluginBytes,
  isHighRiskPermission,
  pluginDisplayStatus,
  pluginRuntimeErrors,
  plugins,
  permissionLabel,
  removePlugin,
  togglePermission,
  type InstalledPlugin,
} from "../plugins";
import { resolvedTheme, showToast } from "../store";
import { Icon, IconButton, ScreenHeader, Txt } from "../ui";

const MAX_IMPORT_BYTES = 16 * 1024 * 1024;

// 页面内的瞬时交互状态：全部在 PluginsPage 内消费，不进入持久化注册表。
const importError = signal<string | null>(null);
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
  importError.set(null);
  try {
    const files = await Picker.pickFiles({
      filters: [{ name: "插件文件", extensions: ["zip", "json", "js", "mjs"] }],
      maxSize: MAX_IMPORT_BYTES,
    });
    if (!files || files.length === 0) return;
    const picked = files[0];
    if (!picked.file) {
      importError.set("文件过大（上限 16 MB）");
      showToast("文件过大");
      return;
    }
    const bytes = new Uint8Array(await picked.file.arrayBuffer());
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
  }
}

function statusLabel(plugin: InstalledPlugin): string {
  switch (pluginDisplayStatus(plugin)) {
    case "running":
      return "运行中";
    case "needs-runtime":
      return "需 QuickJS 运行时";
    default:
      return "未启用";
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

export function PluginsPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = plugins();
    const runtimeErrors = pluginRuntimeErrors();
    const declarativeCount = list.filter((pl) => pl.manifest.runtime === "declarative").length;
    const quickjsCount = list.filter((pl) => pl.manifest.runtime === "quickjs").length;
    const enabledCount = list.filter((pl) => pluginDisplayStatus(pl) === "running").length;

    const removeTarget = pendingRemoveId() ? list.find((pl) => pl.manifest.id === pendingRemoveId()) ?? null : null;
    const authTarget = authTargetId() ? list.find((pl) => pl.manifest.id === authTargetId()) ?? null : null;
    const authState = authChecked();

    return (
      <View style={{ flex: 1, position: "relative" }}>
        <ScreenHeader
          title="插件"
          right={
            <View
              role="button"
              accessibilityLabel="导入插件文件"
              testID="plugin-import"
              onPress={() => void pickPluginFile()}
              style={{ flexDirection: "row", alignItems: "center", gap: 4, height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2 }}
            >
              <Icon name="download" size={16} color={p.soft} />
              <Txt size={13.5} weight={600} tone="soft">导入</Txt>
            </View>
          }
        />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 760, alignSelf: "center", paddingHorizontal: 20, paddingBottom: 140, gap: 16 }}>
            <Txt size={13} tone="muted" testID="plugin-summary">
              已启用 {enabledCount} · 声明式 {declarativeCount} · QuickJS {quickjsCount}
            </Txt>

            {importError() ? (
              <Txt size={13} tone="danger" testID="plugin-import-error">
                {importError()}
              </Txt>
            ) : null}

            {list.length === 0 ? (
              <View testID="plugin-empty" style={{ paddingVertical: 32, alignItems: "center" }}>
                <Txt size={13.5} tone="muted">暂无插件</Txt>
              </View>
            ) : (
              <View style={{ gap: 6 }}>
                {list.map((pl) => {
                  const m = pl.manifest;
                  const quickjs = m.runtime === "quickjs";
                  const status = statusLabel(pl);
                  const on = pl.enabled && status !== "需 QuickJS 运行时";
                  const granted = new Set(pl.grantedPermissions ?? []);
                  const runtimeError = runtimeErrors[m.id];
                  return (
                    <View testID={`plugin-row-${m.id}`} style={{ flexDirection: "row", alignItems: "flex-start", gap: 12, paddingVertical: 12 }}>
                      <View style={{ width: 40, height: 40, borderRadius: 12, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
                        <Icon name="plugin" size={20} color={quickjs ? p.dim : p.soft} />
                      </View>
                      <View style={{ flex: 1, gap: 4 }}>
                        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                          <Txt size={15.5} weight={600} numberOfLines={1} style={{ flexShrink: 1 }}>{m.name}</Txt>
                          <Txt size={12} tone="dim">{m.version}</Txt>
                          {pl.builtin ? (
                            <View style={{ paddingVertical: 2, paddingHorizontal: 7, borderRadius: 999, backgroundColor: p.panel2 }}>
                              <Txt size={11} tone="dim">内置</Txt>
                            </View>
                          ) : null}
                        </View>
                        <Txt size={12.5} tone={status === "运行中" ? "accent" : "muted"} testID={`plugin-status-${m.id}`}>
                          {status} · {m.runtime}
                        </Txt>
                        {m.description ? (
                          <Txt size={13} tone="muted" leading={19}>{m.description}</Txt>
                        ) : null}
                        {m.permissions.length > 0 || m.provides.length > 0 ? (
                          <View style={{ flexDirection: "row", flexWrap: "wrap", alignItems: "center", gap: 6, marginTop: 2 }}>
                            {m.permissions.map((perm) => {
                              const has = granted.has(perm);
                              const highRisk = isHighRiskPermission(perm);
                              const label = permissionLabel(perm);
                              return (
                                <View
                                  role="checkbox"
                                  testID={`plugin-perm-${m.id}-${perm}`}
                                  accessibilityLabel={`${label}（${perm}）${highRisk ? " 高危" : ""} ${has ? "已授予" : "未授予"}`}
                                  accessibilityState={{ checked: has }}
                                  onPress={() => {
                                    const res = togglePermission(m.id, perm);
                                    if (res.message) showToast(res.message);
                                  }}
                                  style={{
                                    flexDirection: "row",
                                    alignItems: "center",
                                    gap: 4,
                                    paddingVertical: 3,
                                    paddingHorizontal: 8,
                                    borderRadius: 999,
                                    backgroundColor: p.panel2,
                                    opacity: has ? 1 : 0.5,
                                  }}
                                >
                                  <Txt size={11.5} weight={has ? 600 : 400} tone={has ? "accent" : "muted"}>
                                    {label}
                                  </Txt>
                                  {highRisk ? (
                                    <Txt size={10.5} weight={600} tone="danger">高危</Txt>
                                  ) : null}
                                </View>
                              );
                            })}
                            {m.provides.map((role) => (
                              <View
                                style={{ paddingVertical: 3, paddingHorizontal: 8, borderRadius: 999, backgroundColor: p.panel2, opacity: 0.75 }}
                              >
                                <Txt size={11.5} tone="dim">{role}</Txt>
                              </View>
                            ))}
                          </View>
                        ) : null}
                        {!pl.builtin ? (
                          <Txt size={11.5} tone="dim" testID={`plugin-signature-${m.id}`}>
                            {m.id} · {signatureLabel(pl)}
                          </Txt>
                        ) : (
                          <Txt size={11.5} tone="dim" testID={`plugin-id-${m.id}`}>{m.id}</Txt>
                        )}
                        {runtimeError ? (
                          <Txt size={12} tone="danger" testID={`plugin-error-${m.id}`}>{runtimeError}</Txt>
                        ) : null}
                      </View>
                      <View style={{ flexDirection: "row", alignItems: "center", gap: 4 }}>
                        <Switch
                          testID={`plugin-switch-${m.id}`}
                          accessibilityLabel={`${m.name} ${status}`}
                          checked={on}
                          disabled={status === "需 QuickJS 运行时"}
                          onChange={(e) => {
                            requestToggle(pl, Boolean(e.checked));
                          }}
                          style={{ width: 46, height: 28 }}
                          trackStyle={{ width: 46, height: 28, borderRadius: 14, backgroundColor: on ? p.accent : p.track }}
                          thumbStyle={{ width: 22, height: 22, borderRadius: 11, backgroundColor: on ? p.on_accent : p.bright, transform: `translateX(${on ? 18 : 0}px)` }}
                        />
                        {!pl.builtin ? (
                          <IconButton
                            icon="trash"
                            label={`移除 ${m.name}`}
                            testID={`plugin-remove-${m.id}`}
                            size={34}
                            iconSize={17}
                            color={p.muted}
                            onPress={() => {
                              pendingRemoveId.set(m.id);
                            }}
                          />
                        ) : null}
                      </View>
                    </View>
                  );
                })}
              </View>
            )}
          </View>
        </Scroll>

        {authTarget ? (
          <View
            testID="plugin-auth-overlay"
            style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: "rgba(0,0,0,0.55)", alignItems: "center", justifyContent: "center", padding: 24 }}
          >
            <View
              testID={`plugin-auth-dialog-${authTarget.manifest.id}`}
              style={{ width: "100%", maxWidth: 420, backgroundColor: p.panel, borderRadius: 20, padding: 20, gap: 12 }}
            >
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
                      testID={`plugin-auth-perm-${authTarget.manifest.id}-${perm}`}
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
                          {highRisk ? (
                            <Txt size={11} weight={600} tone="danger">高危</Txt>
                          ) : null}
                        </View>
                        <Txt size={11.5} tone="dim">{perm}</Txt>
                      </View>
                    </View>
                  );
                })}
              </View>
              {authError() ? (
                <Txt size={12.5} tone="danger" testID="plugin-auth-error">{authError()}</Txt>
              ) : null}
              <View style={{ flexDirection: "row", justifyContent: "flex-end", gap: 8, marginTop: 4 }}>
                <View
                  role="button"
                  testID={`plugin-auth-cancel-${authTarget.manifest.id}`}
                  accessibilityLabel="取消"
                  onPress={closeAuthDialog}
                  style={{ height: 38, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                >
                  <Txt size={13.5} weight={600} tone="soft">取消</Txt>
                </View>
                <View
                  role="button"
                  testID={`plugin-auth-confirm-${authTarget.manifest.id}`}
                  accessibilityLabel="启用"
                  onPress={confirmAuth}
                  style={{ height: 38, paddingHorizontal: 18, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}
                >
                  <Txt size={13.5} weight={600} tone="onAccent">启用</Txt>
                </View>
              </View>
            </View>
          </View>
        ) : null}

        {removeTarget ? (
          <View
            testID="plugin-remove-overlay"
            style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: "rgba(0,0,0,0.55)", alignItems: "center", justifyContent: "center", padding: 24 }}
          >
            <View
              testID={`plugin-remove-dialog-${removeTarget.manifest.id}`}
              style={{ width: "100%", maxWidth: 380, backgroundColor: p.panel, borderRadius: 20, padding: 20, gap: 10 }}
            >
              <Txt size={16} weight={600}>移除「{removeTarget.manifest.name}」</Txt>
              <Txt size={13} tone="muted">插件文件与已授予权限将一并删除。</Txt>
              <View style={{ flexDirection: "row", justifyContent: "flex-end", gap: 8, marginTop: 6 }}>
                <View
                  role="button"
                  testID={`plugin-remove-cancel-${removeTarget.manifest.id}`}
                  accessibilityLabel="取消"
                  onPress={closeRemoveDialog}
                  style={{ height: 38, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                >
                  <Txt size={13.5} weight={600} tone="soft">取消</Txt>
                </View>
                <View
                  role="button"
                  testID={`plugin-remove-confirm-${removeTarget.manifest.id}`}
                  accessibilityLabel="移除"
                  onPress={confirmRemove}
                  style={{ height: 38, paddingHorizontal: 18, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                >
                  <Txt size={13.5} weight={600} tone="danger">移除</Txt>
                </View>
              </View>
            </View>
          </View>
        ) : null}
      </View>
    );
  };
}



