package com.myt.cover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

/** Compose 侧插件组件目录渲染：与 GPUI 预览保持同一套 17 种语义组件。 */
@Composable
internal fun PluginUiTree(
    root: JSONObject,
    modifier: Modifier = Modifier,
    onEvent: (JSONObject) -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PluginUiNode(root, onEvent)
    }
}

private fun JSONObject.prop(key: String): String {
    val value = opt(key) ?: return ""
    if (value == JSONObject.NULL) return ""
    return value.toString()
}

private fun JSONObject.propBool(key: String): Boolean = opt(key) == true || optString(key).equals("true", ignoreCase = true)

private fun JSONObject.propDouble(key: String): Double? = when (val value = opt(key)) {
    is Number -> value.toDouble()
    is String -> value.toDoubleOrNull()
    else -> null
}

@Composable
private fun PluginUiNode(node: JSONObject, onEvent: (JSONObject) -> Unit) {
    val component = node.optString("component")
    val props = node.optJSONObject("props") ?: JSONObject()
    val children = node.optJSONArray("children")
    when (component) {
        "text" -> Text(
            text = props.prop("text"),
            color = Tokens.T1,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        "button", "iconButton" -> {
            val label = props.prop("label").ifBlank { props.prop("text") }
            val primary = props.prop("variant") == "primary"
            Box(
                modifier = Modifier
                    .border(
                        1.dp,
                        if (primary) Tokens.Accent else Tokens.A28,
                        RoundedCornerShape(7.dp),
                    )
                    .clickable {
                        onEvent(
                            JSONObject()
                                .put("component", component)
                                .put("nodeId", props.prop("id").ifBlank { label })
                                .put("event", "click")
                                .put("action", props.prop("action")),
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (primary) Tokens.Ink else Tokens.T1,
                    fontSize = 12.sp,
                    fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
        "row" -> Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            children?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { PluginUiNode(it, onEvent) } }
        }
        "list", "listItem", "page", "section", "stack" -> Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (component == "page") 8.dp else 4.dp),
        ) {
            children?.let { arr -> for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { PluginUiNode(it, onEvent) } }
        }
        "badge" -> Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Tokens.Surface)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(text = props.prop("label"), color = Tokens.T3, fontSize = 10.sp)
        }
        "image" -> {
            val alt = props.prop("alt")
            Text(
                text = if (alt.isBlank()) "[图片]" else alt,
                color = Tokens.T3,
                fontSize = 12.sp,
            )
        }
        "progress" -> UiTrack(
            label = props.prop("label"),
            ratio = (props.propDouble("value") ?: 0.0).coerceIn(0.0, 1.0),
            height = 5,
        )
        "slider" -> UiTrack(
            label = props.prop("label").ifBlank { props.prop("value") },
            ratio = (props.propDouble("value") ?: 0.0).coerceIn(0.0, 1.0),
            height = 4,
        )
        "switch" -> {
            val on = props.propBool("checked") || props.propBool("value")
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (on) Tokens.Accent else Tokens.A22)
                        .clickable {
                            onEvent(
                                JSONObject()
                                    .put("component", "switch")
                                    .put("nodeId", props.prop("id").ifBlank { props.prop("label") })
                                    .put("event", "change")
                                    .put("value", !on),
                            )
                        }
                        .padding(2.dp),
                    contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(if (on) Tokens.Ink else Tokens.T2),
                    )
                }
                Text(text = props.prop("label"), color = Tokens.T1, fontSize = 12.sp)
            }
        }
        "textField" -> {
            val label = props.prop("label")
            val value = props.prop("value").ifBlank { props.prop("placeholder") }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (label.isNotBlank()) Text(text = label, color = Tokens.T3, fontSize = 11.sp)
                Box(
                    modifier = Modifier
                        .width(190.dp)
                        .height(28.dp)
                        .border(1.dp, Tokens.A22, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(text = value, color = Tokens.T1, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        "select" -> {
            val label = props.prop("label")
            val value = props.prop("value").ifBlank { label }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (label.isNotBlank()) Text(text = label, color = Tokens.T3, fontSize = 11.sp)
                Row(
                    modifier = Modifier
                        .width(190.dp)
                        .height(28.dp)
                        .border(1.dp, Tokens.A22, RoundedCornerShape(7.dp))
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = value,
                        color = Tokens.T1,
                        fontSize = 12.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = "▾", color = Tokens.T3, fontSize = 10.sp)
                }
            }
        }
        "spacer" -> Spacer(Modifier.height(4.dp))
        else -> if (children != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until children.length()) {
                    children.optJSONObject(i)?.let { PluginUiNode(it, onEvent) }
                }
            }
        }
    }
}

@Composable
private fun UiTrack(label: String, ratio: Double, height: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label.isNotBlank()) Text(text = label, color = Tokens.T3, fontSize = 11.sp)
        Box(
            modifier = Modifier
                .width(170.dp)
                .height(height.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Tokens.A14),
        ) {
            Box(
                modifier = Modifier
                    .width((170 * ratio).dp)
                    .height(height.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Tokens.Accent),
            )
        }
    }
}