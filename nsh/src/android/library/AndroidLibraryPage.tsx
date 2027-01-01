import { View } from "nsh";
import { Txt } from "../../ui";

// Android-first parity placeholder. Owner stream replaces this page implementation.
export function AndroidLibraryPage() {
  return (
    <View style={{ flex: 1, alignItems: "center", justifyContent: "center" }}>
      <Txt>Android Library 页面迁移中</Txt>
    </View>
  );
}
