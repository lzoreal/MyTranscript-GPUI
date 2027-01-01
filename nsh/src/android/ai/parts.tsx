// Android AI 页面共用的小组件与判定；只读共享状态，不修改共享页面/运行时。
import { View } from "nsh";
import { Input } from "nsh/base";
import { resolvedTheme } from "../../store";
import { settings } from "../../ai/state";
import { alpha, luminance } from "../../theme/color";

export const ANDROID_DANGER = "#D0574B";

export function errorText(e: any): string {
  return e?.message ?? String(e);
}

/** Same readiness rule as the shared AI pages: key required; custom providers also need an endpoint. */
export function llmModelReady(): boolean {
  const s = settings().llm;
  if (!s.key.trim()) return false;
  if (s.provider === "custom" && !s.endpoint.trim()) return false;
  return true;
}

/** Android pill text field used by the AI Q&A inputs. */
export function PillInput(props: {
  testID?: string;
  value: string;
  placeholder?: string;
  onChange: (value: string) => void;
  onSubmit?: () => void;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    return (
      <View
        style={{
          height: 48,
          borderRadius: 24,
          paddingHorizontal: 18,
          justifyContent: "center",
          backgroundColor: alpha(p.ink, dark ? 0.08 : 0.05),
        }}
      >
        <Input
          testID={props.testID}
          value={props.value}
          placeholder={props.placeholder ?? ""}
          onChange={(e: { value: string }) => props.onChange(e.value)}
          onSubmit={props.onSubmit ? () => props.onSubmit!() : undefined}
          style={
            {
              height: 46,
              color: p.ink,
              placeholderColor: p.dim,
              caretColor: p.accent,
              fontSize: 15,
              fontWeight: 500,
              backgroundColor: "transparent",
            } as any
          }
        />
      </View>
    );
  };
}
