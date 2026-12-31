import { Picker, Scroll, View } from "nsh";
import { Switch } from "nsh/base";
import {
  installPluginJson,
  plugins,
  removePlugin,
  resolvedTheme,
  setPluginEnabled,
  showToast,
} from "../store";
import { Icon, IconButton, ScreenHeader, Txt } from "../ui";

async function pickPluginFile(): Promise<void> {
  try {
    const files = await Picker.pickFiles({
      filters: [{ name: "插件清单 JSON", extensions: ["json"] }],
      maxSize: 256 * 1024,
    });
    if (!files || files.length === 0) return;
    const picked = files[0];
    if (!picked.file) {
      showToast("文件过大");
      return;
    }
    const res = installPluginJson(await picked.file.text());
    showToast(res.message);
  } catch {
    showToast("无法读取插件清单");
  }
}

export function PluginsPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = plugins();
    const declarativeCount = list.filter((pl) => pl.manifest.runtime === "declarative").length;
    const quickjsCount = list.filter((pl) => pl.manifest.runtime === "quickjs").length;

    return (
      <View style={{ flex: 1 }}>
        <ScreenHeader
          title="插件"
          right={
            <View
              role="button"
              accessibilityLabel="导入插件清单"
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
          <View style={{ width: "100%", maxWidth: 760, alignSelf: "center", paddingHorizontal: 20, paddingBottom: 140, gap: 18 }}>
            <Txt size={13} tone="muted" testID="plugin-summary">
              声明式 {declarativeCount} · QuickJS {quickjsCount}
            </Txt>

            <View style={{ gap: 4 }}>
              {list.map((pl) => {
                const m = pl.manifest;
                const quickjs = m.runtime === "quickjs";
                const status = quickjs ? "需 QuickJS 运行时" : pl.enabled ? "运行中" : "未启用";
                const perms = (m.permissions ?? []).join(" · ");
                const on = !quickjs && pl.enabled;
                return (
                  <View testID={`plugin-row-${m.id}`} style={{ flexDirection: "row", alignItems: "flex-start", gap: 12, paddingVertical: 12 }}>
                    <View style={{ width: 40, height: 40, borderRadius: 12, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
                      <Icon name="plugin" size={20} color={quickjs ? p.dim : p.soft} />
                    </View>
                    <View style={{ flex: 1, gap: 3 }}>
                      <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                        <Txt size={15.5} weight={600} numberOfLines={1} style={{ flexShrink: 1 }}>{m.name}</Txt>
                        <Txt size={12} tone="dim">{m.version}</Txt>
                      </View>
                      <Txt size={12.5} tone={quickjs ? "dim" : pl.enabled ? "accent" : "muted"} testID={`plugin-status-${m.id}`}>
                        {status} · {m.runtime}
                      </Txt>
                      {m.description ? (
                        <Txt size={13} tone="muted" leading={19}>{m.description}</Txt>
                      ) : null}
                      <Txt size={12} tone="dim" numberOfLines={2}>
                        {m.id}{perms ? ` · ${perms}` : ""}
                      </Txt>
                    </View>
                    <View style={{ flexDirection: "row", alignItems: "center", gap: 4 }}>
                      <Switch
                        testID={`plugin-switch-${m.id}`}
                        accessibilityLabel={`${m.name} ${status}`}
                        checked={on}
                        disabled={quickjs}
                        onChange={(e) => {
                          setPluginEnabled(m.id, Boolean(e.checked));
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
                            const res = removePlugin(m.id);
                            showToast(res.message);
                          }}
                        />
                      ) : null}
                    </View>
                  </View>
                );
              })}
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
