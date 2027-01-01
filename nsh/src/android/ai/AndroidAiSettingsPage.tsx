// Android 原生 AI 与翻译设置页：模型服务商/模型/API Key/Base URL、翻译引擎/语言/密钥、
// 释义语言，以及本机离线转写引擎的真实检测状态与转写入口。
import { Scroll, View, signal } from "nsh";
import { goBack, openScreen, resolvedTheme, showToast } from "../../store";
import { ScreenHeader, Txt } from "../../ui";
import { PROVIDERS, validateEndpoint } from "../../ai/llm";
import { settings, updateSettings } from "../../ai/state";
import { DEFAULT_LANGUAGE, DEFAULT_MODEL, detectAsrEngine, type AsrEngineStatus } from "../../media/asr";
import { defaultSettings, type AiSettings } from "../../study/store";
import { ActionChip } from "../transcript/AndroidUi";
import { InfoRow, PillButton, SectionTitle, TextField } from "../settings/parts";
import { ANDROID_DANGER, errorText } from "./parts";

const ENGINES: Array<{ id: string; label: string; endpoint: string; model: string }> = [
  { id: "mymemory", label: "MyMemory", endpoint: "", model: "" },
  { id: "google", label: "Google", endpoint: "", model: "" },
  { id: "microsoft", label: "微软", endpoint: "https://api.cognitive.microsofttranslator.com", model: "" },
  { id: "openai", label: "OpenAI", endpoint: "https://api.openai.com/v1", model: "gpt-4o-mini" },
];

const LANGUAGES = ["简体中文", "繁體中文", "English", "日本語", "한국어"];

const draft = signal<AiSettings | null>(null);
const error = signal<string | null>(null);
const asrEngine = signal<AsrEngineStatus | null>(null);
const asrBusy = signal(false);

function snapshot(s: AiSettings): AiSettings {
  return { llm: { ...s.llm }, translate: { ...s.translate }, lang: s.lang, studyTarget: s.studyTarget };
}

export function AndroidAiSettingsPage() {
  return () => {
    const p = resolvedTheme().palette;
    const cur = draft() ?? snapshot(settings());
    const provider = PROVIDERS.find((x) => x.id === cur.llm.provider);
    const engine = ENGINES.find((e) => e.id === cur.translate.engine) ?? ENGINES[0];
    const eng = asrEngine();

    const patchLlm = (key: "endpoint" | "model" | "key", value: string) => {
      draft.set({ ...cur, llm: { ...cur.llm, [key]: value } });
    };
    const patchTranslate = (key: "endpoint" | "model" | "key" | "region", value: string) => {
      draft.set({ ...cur, translate: { ...cur.translate, [key]: value } });
    };

    const back = () => {
      draft.set(null);
      error.set(null);
      goBack();
    };

    const save = () => {
      error.set(null);
      try {
        if (cur.llm.endpoint.trim()) validateEndpoint(cur.llm.endpoint);
        if (cur.translate.endpoint.trim()) validateEndpoint(cur.translate.endpoint);
        updateSettings(cur);
        draft.set(null);
        showToast("已保存");
      } catch (e: any) {
        error.set(errorText(e));
      }
    };

    const reset = () => {
      error.set(null);
      draft.set(defaultSettings());
    };

    const checkAsr = () => {
      if (asrBusy()) return;
      asrBusy.set(true);
      void detectAsrEngine()
        .then((s) => asrEngine.set(s))
        .finally(() => asrBusy.set(false));
    };

    const asrLabel = asrBusy()
      ? "正在检测转写引擎…"
      : eng
        ? eng.ok
          ? `已就绪 · ${eng.backend || "本地引擎"}${eng.version ? ` ${eng.version}` : ""}`
          : `不可用 · ${eng.reason || "本机没有可用的本地转写引擎"}`
        : "尚未检测";

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID="android-ai-settings-page">
        <ScreenHeader title="AI 与翻译" onBack={back} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 4, paddingBottom: 150, gap: 18 }}>
            <View style={{ gap: 12 }}>
              <SectionTitle label="模型服务" />
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">服务商</Txt>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  {PROVIDERS.map((pr) => (
                    <ActionChip
                      label={pr.label}
                      selected={cur.llm.provider === pr.id}
                      testID={`ai-settings-provider-${pr.id}`}
                      height={34}
                      onPress={() => draft.set({ ...cur, llm: { ...cur.llm, provider: pr.id } })}
                    />
                  ))}
                </View>
              </View>
              <TextField
                label="接口地址"
                value={cur.llm.endpoint}
                placeholder={provider?.endpoint || "https://"}
                testID="ai-settings-endpoint"
                onChange={(v: string) => patchLlm("endpoint", v)}
              />
              <TextField
                label="模型"
                value={cur.llm.model}
                placeholder={provider?.model || "模型名称"}
                testID="ai-settings-model"
                onChange={(v: string) => patchLlm("model", v)}
              />
              <TextField
                label="API Key"
                value={cur.llm.key}
                placeholder="sk-…"
                secure
                testID="ai-settings-key"
                onChange={(v: string) => patchLlm("key", v)}
              />
            </View>

            <View style={{ gap: 12 }}>
              <SectionTitle label="翻译" />
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">翻译引擎</Txt>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  {ENGINES.map((e) => (
                    <ActionChip
                      label={e.label}
                      selected={cur.translate.engine === e.id}
                      testID={`ai-settings-translate-${e.id}`}
                      height={34}
                      onPress={() => draft.set({ ...cur, translate: { ...cur.translate, engine: e.id } })}
                    />
                  ))}
                </View>
              </View>
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">译文语言</Txt>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  {LANGUAGES.map((l) => (
                    <ActionChip
                      label={l}
                      selected={cur.lang === l}
                      testID={`ai-settings-lang-${l}`}
                      height={34}
                      onPress={() => draft.set({ ...cur, lang: l, translate: { ...cur.translate, target: l } })}
                    />
                  ))}
                </View>
              </View>
              <TextField
                label="翻译接口地址"
                value={cur.translate.endpoint}
                placeholder={engine.endpoint || "https://"}
                testID="ai-settings-translate-endpoint"
                onChange={(v: string) => patchTranslate("endpoint", v)}
              />
              <TextField
                label="翻译密钥"
                value={cur.translate.key}
                placeholder="可选"
                secure
                testID="ai-settings-translate-key"
                onChange={(v: string) => patchTranslate("key", v)}
              />
              {cur.translate.engine === "microsoft" || cur.translate.engine === "azure" ? (
                <TextField
                  label="区域"
                  value={cur.translate.region}
                  placeholder="如 eastasia"
                  testID="ai-settings-translate-region"
                  onChange={(v: string) => patchTranslate("region", v)}
                />
              ) : null}
              <TextField
                label="翻译模型"
                value={cur.translate.model}
                placeholder={engine.model || "可选"}
                testID="ai-settings-translate-model"
                onChange={(v: string) => patchTranslate("model", v)}
              />
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">释义语言</Txt>
                <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                  {LANGUAGES.map((l) => (
                    <ActionChip
                      label={l}
                      selected={cur.studyTarget === l}
                      testID={`ai-settings-study-${l}`}
                      height={34}
                      onPress={() => draft.set({ ...cur, studyTarget: l })}
                    />
                  ))}
                </View>
              </View>
            </View>

            <View style={{ gap: 12 }}>
              <SectionTitle label="本地转写" />
              <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
                <Txt size={13.5} weight={500} tone="soft" style={{ flex: 1 }} testID="ai-settings-asr-status">{asrLabel}</Txt>
                <ActionChip label={asrBusy() ? "检测中…" : "检测引擎"} testID="ai-settings-asr-check" height={32} disabled={asrBusy()} onPress={checkAsr} />
              </View>
              <InfoRow label="默认模型" value={DEFAULT_MODEL} />
              <InfoRow label="默认语言" value={DEFAULT_LANGUAGE} />
              <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                <ActionChip label="打开转写页" testID="ai-settings-asr-open-transcript" height={34} onPress={() => openScreen("transcript")} />
              </View>
            </View>

            {error() ? <Txt size={13} weight={500} color={ANDROID_DANGER} testID="ai-settings-error">{error()}</Txt> : null}
            <View style={{ flexDirection: "row", gap: 10, flexWrap: "wrap" }}>
              <PillButton label="保存" primary testID="ai-settings-save" onPress={save} />
              <PillButton label="恢复默认" testID="ai-settings-reset" onPress={reset} />
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
