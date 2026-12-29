package com.myt.cover.theme.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.theme.schema.ThemeEditorJson
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.theme.store.ThemeStore

internal fun formatThemeBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    if (bytes < 1024L * 1024L) return "${(bytes + 512L) / 1024L} KB"
    val tenths = (bytes * 10L + 512L * 1024L) / (1024L * 1024L)
    return "${tenths / 10}.${tenths % 10} MB"
}

/** 设置 · 我的主题：结构化主题编辑器（直接改表单，不要求手写 JSON）。 */
@Composable
internal fun ExThemeEditorPanel(
    themeId: String,
    themeName: String,
    themeJson: String,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val p = exPalette()
    var values by remember(themeId, themeJson) {
        mutableStateOf(ThemeEditorJson.initialValues(themeJson))
    }
    var error by remember(themeId) { mutableStateOf<String?>(null) }
    fun set(path: String, value: String) {
        values = values + (path to value)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 8.dp)
            .background(p.surface.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("ex-theme-editor"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExText("编辑：$themeName", size = 15.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ExChip("保存", onClick = {
                val next = ThemeEditorJson.apply(themeJson, values)
                if (next == null) {
                    error = "数值格式无效"
                } else {
                    val check = ThemeSchema.check(next)
                    if (!check.ok) {
                        val issue = check.issues.firstOrNull { it.severity == "error" }
                        error = issue?.let { "${it.field}：${it.message}" } ?: "主题校验失败"
                    } else {
                        error = null
                        onSave(next)
                    }
                }
            }, selected = true, height = 28.dp, horizontalPadding = 10.dp)
            ExChip("取消", onClick = onCancel, height = 28.dp, horizontalPadding = 10.dp)
        }
        error?.let {
            ExText(it, size = 12.sp, weight = FontWeight.Medium, color = p.primary, maxLines = 3)
        }
        ExText("主题 id：$themeId", size = 11.sp, color = p.onSurfaceFaint)

        EditorPair(
            { EditorInput("名称", values["name"].orEmpty()) { set("name", it) } },
            { EditorInput("作者", values["author"].orEmpty()) { set("author", it) } },
        )
        EditorSection("亮色令牌")
        EditorPair(
            { EditorInput("bg", values["light.bg"].orEmpty()) { set("light.bg", it) } },
            { EditorInput("panel", values["light.panel"].orEmpty()) { set("light.panel", it) } },
        )
        EditorPair(
            { EditorInput("ink", values["light.ink"].orEmpty()) { set("light.ink", it) } },
            { EditorInput("accent", values["light.accent"].orEmpty()) { set("light.accent", it) } },
        )
        EditorSection("暗色令牌")
        EditorPair(
            { EditorInput("bg", values["dark.bg"].orEmpty()) { set("dark.bg", it) } },
            { EditorInput("panel", values["dark.panel"].orEmpty()) { set("dark.panel", it) } },
        )
        EditorPair(
            { EditorInput("ink", values["dark.ink"].orEmpty()) { set("dark.ink", it) } },
            { EditorInput("accent", values["dark.accent"].orEmpty()) { set("dark.accent", it) } },
        )

        EditorSection("样式")
        EditorPair(
            { EditorInput("圆角", values["style.radius"].orEmpty()) { set("style.radius", it) } },
            { EditorInput("卡片圆角", values["style.card_radius"].orEmpty()) { set("style.card_radius", it) } },
        )
        EditorPair(
            { EditorInput("边框宽", values["style.border_width"].orEmpty()) { set("style.border_width", it) } },
            { EditorInput("阴影", values["style.shadow"].orEmpty()) { set("style.shadow", it) } },
        )
        EditorPair(
            { EditorInput("全局模糊", values["style.blur"].orEmpty()) { set("style.blur", it) } },
            { EditorToggles("serif / sharp", listOf("serif" to "style.serif", "sharp" to "style.sharp"), values) { set(it.first, it.second) } },
        )
        EditorPair(
            { EditorInput("界面字体", values["style.font_ui"].orEmpty()) { set("style.font_ui", it) } },
            { EditorInput("正文字体", values["style.font_body"].orEmpty()) { set("style.font_body", it) } },
        )
        EditorPair(
            { EditorInput("标题字体", values["style.font_title"].orEmpty()) { set("style.font_title", it) } },
            { EditorInput("等宽字体", values["style.font_mono"].orEmpty()) { set("style.font_mono", it) } },
        )

        EditorSection("页面骨架")
        EditorChoice("外壳", "layout.shell", listOf("side", "top"), values) { set(it.first, it.second) }
        EditorChoice("首页", "layout.home", listOf("ledger", "editorial", "shelf", "console", "spotlight", "terminal", "glass"), values) { set(it.first, it.second) }
        EditorChoice("资料库", "layout.library", listOf("grid", "list", "console", "spotlight", "terminal", "glass"), values) { set(it.first, it.second) }
        EditorChoice("播放器", "layout.player", listOf("dock", "stage", "split", "minimal"), values) { set(it.first, it.second) }
        EditorChoice("文字稿", "layout.transcript", listOf("flow", "split", "focus", "paper"), values) { set(it.first, it.second) }
        EditorChoice("设置", "layout.settings", listOf("sidebar", "tabs", "cards"), values) { set(it.first, it.second) }

        EditorSection("特效")
        EditorChoice("背景特效", "effects.background", listOf("none", "glow", "scanlines", "grain", "ripple"), values) { set(it.first, it.second) }
        EditorPair(
            { EditorInput("强度 0..1", values["effects.intensity"].orEmpty()) { set("effects.intensity", it) } },
            {
                EditorToggles(
                    "封面辉光",
                    listOf("cover_glow" to "effects.cover_glow"),
                    values,
                ) { set(it.first, it.second) }
            },
        )

        EditorSection("页面背景（资源 id）")
        EditorPair(
            { EditorInput("亮色资源", values["background.light.asset"].orEmpty()) { set("background.light.asset", it) } },
            { EditorInput("暗色资源", values["background.dark.asset"].orEmpty()) { set("background.dark.asset", it) } },
        )
        EditorChoice("亮色 fit", "background.light.fit", listOf("cover", "contain", "stretch", "tile"), values) { set(it.first, it.second) }
        EditorTriple(
            { EditorInput("亮透明度", values["background.light.opacity"].orEmpty()) { set("background.light.opacity", it) } },
            { EditorInput("亮模糊", values["background.light.blur"].orEmpty()) { set("background.light.blur", it) } },
            { EditorInput("亮暗化", values["background.light.dim"].orEmpty()) { set("background.light.dim", it) } },
        )
        EditorChoice("暗色 fit", "background.dark.fit", listOf("cover", "contain", "stretch", "tile"), values) { set(it.first, it.second) }
        EditorTriple(
            { EditorInput("暗透明度", values["background.dark.opacity"].orEmpty()) { set("background.dark.opacity", it) } },
            { EditorInput("暗模糊", values["background.dark.blur"].orEmpty()) { set("background.dark.blur", it) } },
            { EditorInput("暗暗化", values["background.dark.dim"].orEmpty()) { set("background.dark.dim", it) } },
        )

        EditorSection("卡片材质")
        EditorPair(
            { EditorInput("图片资源 id", values["style.card_background.asset"].orEmpty()) { set("style.card_background.asset", it) } },
            { EditorInput("九宫格 slice", values["style.card_background.slice"].orEmpty()) { set("style.card_background.slice", it) } },
        )
        EditorPair(
            { EditorInput("透明度", values["style.card_background.opacity"].orEmpty()) { set("style.card_background.opacity", it) } },
            {
                EditorToggles(
                    "平铺中段",
                    listOf("tile" to "style.card_background.tile"),
                    values,
                ) { set(it.first, it.second) }
            },
        )
    }
}

@Composable
private fun EditorSection(title: String) {
    ExText(title, size = 12.5.sp, weight = FontWeight.Bold, color = exPalette().onSurface.copy(alpha = 0.7f), modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun EditorPair(a: @Composable () -> Unit, b: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { a() }
        Box(Modifier.weight(1f)) { b() }
    }
}

@Composable
private fun EditorTriple(a: @Composable () -> Unit, b: @Composable () -> Unit, c: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.weight(1f)) { a() }
        Box(Modifier.weight(1f)) { b() }
        Box(Modifier.weight(1f)) { c() }
    }
}

@Composable
private fun EditorInput(label: String, value: String, onChange: (String) -> Unit) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth()) {
        ExText(label, size = 11.sp, color = p.onSurfaceFaint, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .background(p.onSurface.copy(alpha = 0.06f), RoundedCornerShape(8.dp))
                .border(1.dp, p.onSurface.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = ExFontFamily,
                    color = p.onSurface,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(p.primary),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun EditorChoice(
    label: String,
    path: String,
    options: List<String>,
    values: Map<String, String>,
    onPick: (Pair<String, String>) -> Unit,
) {
    val selected = values[path].orEmpty()
    Column(Modifier.fillMaxWidth()) {
        ExText(label, size = 11.sp, color = exPalette().onSurfaceFaint)
        Spacer(Modifier.height(3.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { opt ->
                ExChip(
                    text = opt,
                    selected = selected == opt,
                    onClick = { onPick(path to opt) },
                    height = 26.dp,
                    horizontalPadding = 9.dp,
                )
            }
        }
    }
}

@Composable
private fun EditorToggles(
    label: String,
    items: List<Pair<String, String>>,
    values: Map<String, String>,
    onToggle: (Pair<String, String>) -> Unit,
) {
    val p = exPalette()
    Column(Modifier.fillMaxWidth()) {
        ExText(label, size = 11.sp, color = p.onSurfaceFaint)
        Spacer(Modifier.height(3.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { (text, path) ->
                val on = values[path] == "1"
                ExChip(
                    text = text,
                    selected = on,
                    onClick = { onToggle(path to if (on) "0" else "1") },
                    height = 26.dp,
                    horizontalPadding = 9.dp,
                )
            }
        }
    }
}

/** 主题资源图库：搜索、按大小/路径排序、占用统计、按需移除与未引用清理。 */
@Composable
internal fun ExThemeAssetsPanel(
    themeId: String,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onCleanup: () -> Unit,
) {
    val p = exPalette()
    val ctx = LocalContext.current
    var query by remember(themeId) { mutableStateOf("") }
    var bySize by remember(themeId) { mutableStateOf(false) }
    val all = ThemeStore.listAssets(ctx, themeId)
    val shown = all
        .filter { query.isBlank() || it.path.contains(query.trim(), ignoreCase = true) || it.id.contains(query.trim(), ignoreCase = true) }
        .let { list -> if (bySize) list.sortedByDescending { it.bytes } else list.sortedBy { it.path } }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp)
            .background(p.surface.copy(alpha = 0.05f), RoundedCornerShape(14.dp))
            .padding(10.dp)
            .testTag("ex-theme-assets"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExText("资源 ${all.size}", size = 13.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ExChip(if (bySize) "按大小" else "按路径", onClick = { bySize = !bySize }, height = 26.dp, horizontalPadding = 9.dp)
            ExChip("清理未引用", onClick = onCleanup, height = 26.dp, horizontalPadding = 9.dp)
            ExChip("导入", onClick = onAdd, selected = true, height = 26.dp, horizontalPadding = 9.dp)
        }
        EditorInput("搜索资源", query) { query = it }
        if (shown.isEmpty()) {
            ExText("暂无资源", size = 12.sp, color = p.onSurfaceFaint)
        } else {
            shown.forEach { a ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        ExText(a.path, size = 12.sp, weight = FontWeight.Medium, maxLines = 1)
                        ExText(
                            if (a.exists) "${a.kind} · ${formatThemeBytes(a.bytes)}" else "${a.kind} · 缺失",
                            size = 10.5.sp,
                            color = if (a.exists) p.onSurfaceFaint else p.primary,
                        )
                    }
                    ExChip("移除", onClick = { onRemove(a.path) }, height = 24.dp, horizontalPadding = 8.dp)
                }
            }
        }
    }
}
