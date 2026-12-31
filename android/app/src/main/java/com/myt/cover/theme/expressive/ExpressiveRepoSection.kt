package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设置 · 多仓库地址编辑区（插件仓库 / 主题仓库共用）：
 * 已配置仓库逐行展示可移除，下方输入框只用于追加新仓库；无卡片、无分隔线。
 */
@Composable
internal fun ExRepoUrlEditor(
    title: String,
    contentDesc: String,
    placeholder: String,
    repos: List<String>,
    input: String,
    onInputChange: (String) -> Unit,
    error: String?,
    errorTag: String,
    rowTagPrefix: String,
    refreshing: Boolean,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onRefresh: () -> Unit,
    onRestore: () -> Unit,
    footer: (@Composable () -> Unit)? = null,
) {
    val p = exPalette()
    ExSetSection(title) {
        repos.forEachIndexed { index, repo ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag("$rowTagPrefix-$index"),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExText(
                    text = repo,
                    size = 13.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                ExPillButton("移出") { onRemove(repo) }
            }
        }
        ExGlassInput(
            value = input,
            placeholder = placeholder,
            contentDesc = contentDesc,
            onChange = onInputChange,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExPillButton("添加") { onAdd() }
            ExPillButton("刷新", enabled = !refreshing, onClick = onRefresh)
            ExPillButton("恢复默认") { onRestore() }
        }
        error?.let {
            ExText(
                text = it,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = p.primary,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp).testTag(errorTag),
            )
        }
        footer?.invoke()
    }
}
