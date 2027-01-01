import { Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import { goBack, resolvedTheme, showToast } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
import { PROVIDERS, validateEndpoint } from "../ai/llm";
import { updateSettings, settings } from "../ai/state";
import { DEFAULT_TRANSLATE_CONFIG, type TranslateConfig } from "../transcript/translate";
import type { AiSettings } from "../study/store";

/** Editable copy of the persisted settings; `null` until the user changes or resets the form. */
function snapshotSettings(s: AiSettings): AiSettings {
  return { llm: { ...s.llm }, translate: { ...s.translate }, lang: s.lang, studyTarget: s.studyTarget };
}

const draft = signal<AiSettings | null>(null);
const error = signal<string | null>(null);

function Field(props: { label: string; value: string; placeholder?: string; testID?: string; secure?: boolean; onChange: (v: string) => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ gap: 6 }}>
        <Txt size={12.5} tone="muted">{props.label}</Txt>
        <Input
          testID={props.testID}
          value={props.value}
          placeholder={props.placeholder ?? ""}
          onChange={(e: { value: string }) => props.onChange(e.value)}
          style={{ height: 42, paddingHorizontal: 14, borderRadius: 12, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
        />
      </View>
    );
  };
}

export function AiSettingsPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    // Read-only fallback until the form is edited: never write a signal during render.
    const cur = draft() ?? snapshotSettings(settings());
    const patch = (next: Partial<AiSettings>) => draft.set({ ...cur, ...next });
    const patchLlm = (k: keyof AiSettings["llm"], v: string) => patch({ llm: { ...cur.llm, [k]: v } });
    const patchTr = (k: keyof TranslateConfig, v: string) => patch({ translate: { ...cur.translate, [k]: v } });

    const save = () => {
      error.set(null);
      try {
        if (cur.llm.endpoint.trim()) validateEndpoint(cur.llm.endpoint.trim());
        if (cur.translate.endpoint.trim()) validateEndpoint(cur.translate.endpoint.trim());
        updateSettings(cur);
        showToast("已保存");
      } catch (e: any) {
        error.set(e?.message ?? String(e));
      }
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="AI 设置" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 720, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 16 }}>
            <Txt size={13} tone="dim">模型服务</Txt>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              {PROVIDERS.map((pr) => (
                <Chip label={pr.label} selected={cur.llm.provider === pr.id} testID={`ai-settings-provider-${pr.id}`} onPress={() => patchLlm("provider", pr.id)} />
              ))}
            </View>
            <Field label="接口地址" value={cur.llm.endpoint} placeholder={PROVIDERS.find((x) => x.id === cur.llm.provider)?.endpoint || "https://"} testID="ai-settings-endpoint" onChange={(v) => patchLlm("endpoint", v)} />
            <Field label="模型" value={cur.llm.model} placeholder={PROVIDERS.find((x) => x.id === cur.llm.provider)?.model || ""} testID="ai-settings-model" onChange={(v) => patchLlm("model", v)} />
            <Field label="API Key" value={cur.llm.key} placeholder="sk-…" testID="ai-settings-key" secure onChange={(v) => patchLlm("key", v)} />

            <Txt size={13} tone="dim">翻译</Txt>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              {[["mymemory", "MyMemory"], ["google", "Google"], ["microsoft", "微软"], ["openai", "OpenAI"]].map(([id, label]) => (
                <Chip label={label} selected={cur.translate.engine === id} testID={`ai-settings-translate-${id}`} onPress={() => patchTr("engine", id)} />
              ))}
            </View>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              {[["简体中文", "简体中文"], ["繁體中文", "繁體中文"], ["English", "English"], ["日本語", "日本語"]].map(([id, label]) => (
                <Chip label={label} selected={cur.lang === id} testID={`ai-settings-lang-${id}`} onPress={() => patch({ lang: id, translate: { ...cur.translate, target: id } })} />
              ))}
            </View>
            <Field label="翻译接口地址" value={cur.translate.endpoint} placeholder={cur.translate.engine === "microsoft" ? "https://api.cognitive.microsofttranslator.com" : cur.translate.engine === "openai" ? "https://api.openai.com/v1" : "默认"} testID="ai-settings-translate-endpoint" onChange={(v) => patchTr("endpoint", v)} />
            <Field label="翻译密钥" value={cur.translate.key} testID="ai-settings-translate-key" secure onChange={(v) => patchTr("key", v)} />
            <Field label="翻译模型" value={cur.translate.model} placeholder={cur.translate.engine === "openai" ? "gpt-4o-mini" : ""} testID="ai-settings-translate-model" onChange={(v) => patchTr("model", v)} />

            {error() ? <Txt size={13} tone="danger" testID="ai-settings-error">{error()}</Txt> : null}
            <View style={{ flexDirection: "row", gap: 10, alignItems: "center", flexWrap: "wrap" }}>
              <View role="button" accessibilityLabel="保存" testID="ai-settings-save" onPress={save} style={{ height: 38, paddingHorizontal: 22, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={14} weight={600} color={p.on_accent}>保存</Txt>
              </View>
              <View role="button" accessibilityLabel="恢复默认" testID="ai-settings-reset" onPress={() => draft.set({ llm: { provider: "openai", endpoint: "", key: "", model: "" }, translate: { ...DEFAULT_TRANSLATE_CONFIG }, lang: "简体中文", studyTarget: "简体中文" })} style={{ height: 38, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}>
                <Txt size={13.5} weight={600} tone="soft">恢复默认</Txt>
              </View>
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
