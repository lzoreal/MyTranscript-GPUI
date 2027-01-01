// Android-first Inbox: latest episodes per subscription with read/unread and batch actions.

import { View, signal } from "nsh";
import { podcastSubscriptions, resolvedTheme, showToast } from "../../store";
import { Chip, Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, IconAction, SectionTitle, ToggleRow, HeaderTextButton } from "./ui";
import {
  formatDate,
  formatDuration,
  inboxItems,
  inboxState,
  markInboxMany,
  markInboxRead,
  openEpisode,
  removeInboxItem,
  restoreInboxRemoved,
  setInboxAuto,
} from "./state";

const selecting = signal(false);
const selectedKeys = signal<Record<string, boolean>>({});

function InboxList() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const st = inboxState();
    const items = inboxItems();
    if (!st.auto) {
      return (
        <EmptyState
          testID="inbox-auto-off-empty"
          title="自动收件箱已关闭"
          actionLabel="开启自动收件箱"
          onAction={() => setInboxAuto(true)}
        />
      );
    }
    if (podcastSubscriptions().length === 0) {
      return <EmptyState testID="inbox-no-subs-empty" title="还没有订阅" />;
    }
    if (items.length === 0) {
      return <EmptyState testID="inbox-empty" title="收件箱是空的" />;
    }
    const selected = selectedKeys();
    const chosen = items.filter((x) => selected[x.ref.key]).map((x) => x.ref.key);
    const unreadCount = items.filter((x) => x.unread).length;
    const isSelecting = selecting();
    const removedCount = Object.keys(st.removed || {}).length;
    return (
      <View style={{ gap: 4 }}>
        <SectionTitle
          title={unreadCount > 0 ? `未读 ${unreadCount} · 共 ${items.length} 集` : `${items.length} 集`}
          trailing={
            <View style={{ flexDirection: "row", gap: 8 }}>
              {removedCount > 0 ? (
                <ActionPill label={`恢复已移除 ${removedCount}`} small testID="inbox-restore-removed" onPress={() => restoreInboxRemoved()} />
              ) : null}
              <ActionPill
                label={isSelecting ? "完成" : "批量"}
                small
                testID="inbox-select-toggle"
                onPress={() => {
                  selecting.update((v) => !v);
                  if (isSelecting) selectedKeys.set({});
                }}
              />
            </View>
          }
        />
        {isSelecting ? (
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
            <ActionPill
              label={chosen.length === items.length ? "取消全选" : "全选"}
              small
              testID="inbox-select-all"
              onPress={() => {
                if (chosen.length === items.length) selectedKeys.set({});
                else {
                  const next: Record<string, boolean> = {};
                  for (const it of items) next[it.ref.key] = true;
                  selectedKeys.set(next);
                }
              }}
            />
            <ActionPill label={`标已读${chosen.length ? ` (${chosen.length})` : ""}`} small disabled={chosen.length === 0} testID="inbox-batch-read" onPress={() => markInboxMany(chosen, true)} />
            <ActionPill label={`标未读${chosen.length ? ` (${chosen.length})` : ""}`} small disabled={chosen.length === 0} testID="inbox-batch-unread" onPress={() => markInboxMany(chosen, false)} />
            <ActionPill
              label={`移除${chosen.length ? ` (${chosen.length})` : ""}`}
              small
              disabled={chosen.length === 0}
              testID="inbox-batch-remove"
              onPress={() => {
                for (const key of chosen) removeInboxItem(key);
                selectedKeys.set({});
                showToast(`已移除 ${chosen.length} 条`);
              }}
            />
          </View>
        ) : null}
        {items.map(({ ref, unread }) => {
          const item = ref.item;
          const date = formatDate(item.pubDateMillis);
          const dur = formatDuration(item.durationSec);
          const meta = [ref.sub.title, date, dur].filter(Boolean).join(" · ");
          const mark = Boolean(selected[ref.key]);
          return (
            <View testID={`inbox-item-${ref.key}`} style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 10 }}>
              <View
                role="button"
                accessibilityLabel={isSelecting ? `选择 ${item.title}` : `打开单集 ${item.title}`}
                onPress={() => {
                  if (isSelecting) {
                    selectedKeys.update((m) => ({ ...m, [ref.key]: !m[ref.key] }));
                    return;
                  }
                  markInboxRead(ref.key, true);
                  openEpisode(ref.sub.id, item.guid);
                }}
                style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 }}
              >
                <View>
                  <EpisodeCover title={item.title} artwork={item.imageUrl || ref.sub.imageUrl} toneId={ref.sub.id} size={48} radius={13} />
                  {unread ? (
                    <View style={{ position: "absolute", top: -2, left: -2, width: 9, height: 9, borderRadius: 5, backgroundColor: p.accent }} />
                  ) : null}
                  {isSelecting && mark ? (
                    <View style={{ position: "absolute", right: -2, bottom: -2, width: 18, height: 18, borderRadius: 9, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
                      <Txt size={10} weight={700} color={p.on_accent}>
                        ✓
                      </Txt>
                    </View>
                  ) : null}
                </View>
                <View style={{ flex: 1, gap: 3 }}>
                  <Txt size={14.5} weight={unread ? 700 : 500} numberOfLines={2}>
                    {item.title}
                  </Txt>
                  <Txt size={12} tone="dim" numberOfLines={1}>
                    {meta}
                  </Txt>
                </View>
              </View>
              {isSelecting ? null : (
                <>
                  <ActionPill
                    label={unread ? "标已读" : "标未读"}
                    small
                    testID={`inbox-toggle-read-${ref.key}`}
                    onPress={() => markInboxRead(ref.key, unread)}
                  />
                  <IconAction
                    icon="close"
                    label={`移除 ${item.title}`}
                    testID={`inbox-remove-${ref.key}`}
                    onPress={() => {
                      removeInboxItem(ref.key);
                      showToast("已从收件箱移除");
                    }}
                  />
                </>
              )}
            </View>
          );
        })}
      </View>
    );
  };
}

export function AndroidInboxPage() {
  return () => {
    const st = inboxState();
    return (
      <AndroidPage title="收件箱" testID="android-inbox-page">
        <ToggleRow label="自动收件箱" checked={st.auto} testID="inbox-auto-toggle" onChange={(v) => setInboxAuto(v)} />
        <InboxList />
      </AndroidPage>
    );
  };
}

