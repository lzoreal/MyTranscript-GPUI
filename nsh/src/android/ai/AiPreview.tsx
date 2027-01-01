// Test-only entry for the Android AI assistant page (the AI route has no dock/Me entry
// yet, so headless tests render the page and its two direct destinations through this wrapper).
// Not referenced by App/routes.
import { View, mount } from "nsh";
import { bootstrap, resolvedTheme, screen } from "../../store";
import { bootstrapAiState } from "../../ai/state";
import { AndroidAiPage } from "./AndroidAiPage";
import { AndroidAiSettingsPage } from "./AndroidAiSettingsPage";
import { AndroidTranscriptPage } from "../transcript/AndroidTranscriptPage";

function Preview() {
  void bootstrap();
  void bootstrapAiState();
  return () => {
    const p = resolvedTheme().palette;
    const cur = screen();
    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID="android-ai-preview">
        {cur === "ai-settings" ? <AndroidAiSettingsPage /> : cur === "transcript" ? <AndroidTranscriptPage /> : <AndroidAiPage />}
      </View>
    );
  };
}

mount(Preview);
