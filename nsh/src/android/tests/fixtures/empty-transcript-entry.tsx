// Test-only entry: boots the real app with an empty in-memory transcript document so the
// transcript empty state can be exercised without inventing a fake production route.
import { transcriptDoc } from "../../../ai/state";

transcriptDoc.set({ audio_secs: 0, speakers: [], speaker_inferred: false, cues: [] });
void import("../../../../App.tsx");
