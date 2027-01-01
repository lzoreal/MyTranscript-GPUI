import { View } from "nsh";
import { Txt } from "../../ui";

// Android-first parity placeholder. Owner stream replaces this page implementation.
export function AndroidHistoryPage() {
  return (
    <View style={{ flex: 1, alignItems: "center", justifyContent: "center" }}>
      <Txt>Android History 页面迁移中</Txt>
    </View>
  );
}
