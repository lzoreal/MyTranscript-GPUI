// WebDAV remote backup controls inside the Android settings backup section.
import { View } from "nsh";
import { Input } from "nsh/base";
import { resolvedTheme } from "../../store";
import { Txt } from "../../ui";
import { InfoRow, PillButton } from "./parts";
import { maskWebDavUser, webDavHostLabel } from "./webdav";
import {
  clearWebDavCredentials,
  saveWebDavConfig,
  runWebDavDownload,
  runWebDavUpload,
  webDavBusy,
  webDavNotice,
  webDavPassword,
  webDavSaved,
  webDavUrl,
  webDavUser,
} from "./webdavActions";

function WebDavField(props: {
  label: string;
  value: string;
  placeholder?: string;
  secure?: boolean;
  onChange: (v: string) => void;
  testID: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ gap: 6, flex: 1 }}>
        <Txt size={12.5} tone="muted">
          {props.label}
        </Txt>
        <Input
          testID={props.testID}
          value={props.value}
          masked={props.secure ?? false}
          placeholder={props.placeholder ?? ""}
          onChange={(e: { value: string }) => props.onChange(e.value)}
          style={{
            height: 42,
            paddingHorizontal: 14,
            borderRadius: 12,
            backgroundColor: p.panel2,
            color: p.ink,
            placeholderColor: p.dim,
            caretColor: p.accent,
            fontSize: 14,
            fontFamily: r.typography.ui,
          }}
        />
      </View>
    );
  };
}

export function BackupWebDavSection() {
  return () => {
    const busy = webDavBusy();
    const notice = webDavNotice();
    const noticeTone = notice?.kind === "error" ? "danger" : notice?.kind === "success" ? "accent" : "muted";
    const saved = webDavSaved();
    const status = saved.url
      ? `${webDavHostLabel(saved.url)}${saved.user ? ` · ${maskWebDavUser(saved.user)}` : ""}${saved.hasPassword ? " · 密码已输入" : ""}`
      : "未配置";
    return (
      <View testID="android-settings-webdav-section" style={{ gap: 8, paddingTop: 8 }}>
        <Txt size={14.5} weight={600} tone="ink">
          WebDAV 远端同步
        </Txt>
        <InfoRow label="远端" value={status} testID="android-settings-webdav-status" />
        <WebDavField
          label="WebDAV 地址（仅 https 目录）"
          value={webDavUrl()}
          placeholder="https://dav.example.com/dav/"
          testID="android-settings-webdav-url"
          onChange={(v) => webDavUrl.set(v)}
        />
        <WebDavField
          label="用户名"
          value={webDavUser()}
          placeholder="留空表示无需认证"
          testID="android-settings-webdav-user"
          onChange={(v) => webDavUser.set(v)}
        />
        <WebDavField
          label="密码 / 应用密码"
          value={webDavPassword()}
          secure
          testID="android-settings-webdav-password"
          onChange={(v) => webDavPassword.set(v)}
        />
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", paddingTop: 2 }}>
          <PillButton
            label={busy === "save" ? "处理中…" : "保存配置"}
            primary
            disabled={busy !== "idle"}
            testID="android-settings-webdav-save"
            onPress={() => {
              void saveWebDavConfig();
            }}
          />
          <PillButton
            label={busy === "upload" ? "上传中…" : "上传同步"}
            disabled={busy !== "idle"}
            testID="android-settings-webdav-upload"
            onPress={() => {
              void runWebDavUpload();
            }}
          />
          <PillButton
            label={busy === "download" ? "下载中…" : "下载同步"}
            disabled={busy !== "idle"}
            testID="android-settings-webdav-download"
            onPress={() => {
              void runWebDavDownload();
            }}
          />
          <PillButton
            label="清除凭据"
            danger
            disabled={busy !== "idle"}
            testID="android-settings-webdav-clear"
            onPress={() => {
              void clearWebDavCredentials();
            }}
          />
        </View>
        {notice ? (
          <Txt size={12} tone={noticeTone} testID="android-settings-webdav-notice">
            {notice.text}
          </Txt>
        ) : null}
        <Txt size={12} tone="muted" leading={18}>
          下载会与本机合并恢复：订阅/收藏取并集，播放进度取较大值，偏好以远端为准；上传会覆盖远端同步文件。密码仅保存在本次运行内存，不写入备份文件。
        </Txt>
      </View>
    );
  };
}
