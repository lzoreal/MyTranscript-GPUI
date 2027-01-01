// Android settings 「系统与通知」 section: real permission state, host summary and manual refresh.
import { View } from "nsh";
import { Txt } from "../../ui";
import { InfoRow, PillButton, SectionTitle } from "./parts";
import { buildSystemSummary, permissionDetail, permissionLabel, permissionTone } from "./system";
import {
  refreshSystemStatus,
  requestSystemNotificationPermission,
  systemEnvironment,
  systemError,
  systemLifecycle,
  systemLoaded,
  systemLoading,
  systemLyrics,
  systemNotice,
  systemPermission,
  systemPermissionLoaded,
  systemRequestingPermission,
  systemStatus,
} from "./systemState";

export function SystemSection() {
  return () => {
    const env = systemEnvironment();
    const loading = systemLoading();
    const loaded = systemLoaded();
    const permission = systemPermission();
    const permissionReady = systemPermissionLoaded();
    const requesting = systemRequestingPermission();
    const notice = systemNotice();
    const summary = buildSystemSummary(
      { status: systemStatus(), lyrics: systemLyrics(), lifecycle: systemLifecycle() },
      env,
      systemError(),
    );
    const initialLoading = loading && !loaded;
    const permissionLoading = loading && !permissionReady;
    const permissionNote = initialLoading || permissionLoading ? "" : permissionDetail(permission, env);
    const noticeTone = notice?.kind === "error" ? "danger" : notice?.kind === "success" ? "accent" : "muted";

    return (
      <View testID="android-settings-system" style={{ gap: 6 }}>
        <SectionTitle label="系统与通知" testID="android-settings-system-section" />
        <View style={{ gap: 0 }}>
          <InfoRow
            label="通知权限"
            value={permissionLoading ? "读取中…" : permissionLabel(permission)}
            valueTone={permissionReady ? permissionTone(permission) : "muted"}
            testID="android-settings-system-permission"
          />
          {permissionNote ? (
            <Txt size={12} tone="muted" testID="android-settings-system-permission-detail">
              {permissionNote}
            </Txt>
          ) : null}
          <InfoRow
            label="宿主"
            value={initialLoading ? "读取中…" : summary.hostValue}
            valueTone={summary.connected ? "soft" : "muted"}
            testID="android-settings-system-host"
          />
          {!initialLoading && summary.reason ? (
            <Txt size={12} tone="muted" testID="android-settings-system-host-reason">
              {summary.reason}
            </Txt>
          ) : null}
          {summary.rows.map((row) => (
            <InfoRow label={row.label} value={row.value} testID={row.testID} />
          ))}
        </View>
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", paddingTop: 4 }}>
          <PillButton
            label={requesting ? "申请中…" : "申请通知权限"}
            disabled={requesting || permission === "granted"}
            testID="android-settings-system-request-notification"
            onPress={() => {
              void requestSystemNotificationPermission();
            }}
          />
          <PillButton
            label={loading ? "刷新中…" : "刷新系统状态"}
            disabled={loading}
            testID="android-settings-system-refresh"
            onPress={() => {
              void refreshSystemStatus();
            }}
          />
        </View>
        {notice ? (
          <Txt size={12} tone={noticeTone} testID="android-settings-system-notice">
            {notice.text}
          </Txt>
        ) : null}
      </View>
    );
  };
}
