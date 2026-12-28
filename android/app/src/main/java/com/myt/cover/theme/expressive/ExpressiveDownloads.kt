package com.myt.cover.theme.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import com.myt.cover.ui.MpIcon
import com.myt.cover.ui.MpIconKind

/**
 * 下载管理（对应经典 `DownloadsScreen`）：已占空间大数字 + 集数、下载当前单集、两个下载选项开关、
 * 已下载 / 下载中列表（进度条 + 取消或删除）、全部删除。
 * 用留白与字重分层，不加卡片容器与分隔线；下载中一行的状态文案用主色标出。
 */
@Composable
fun ExDownloadsView(
    state: ExUiState,
    send: (ExIntent) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val p = exPalette()
    val items = state.downloads
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(items.isEmpty()) { if (items.isEmpty()) confirmClear = false }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ExPageGutter,
            end = ExPageGutter,
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
    ) {
        item(key = "header", contentType = "header") {
            ExTopBar(
                title = "下载",
                backContentDescription = "返回播客",
                onBack = { send(ExIntent.Back) },
            )
        }
        item(key = "summary", contentType = "summary") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    ExText(
                        text = ExFormat.bytes(state.downloadTotalBytes),
                        size = 34.sp,
                        weight = FontWeight.ExtraBold,
                        letterSpacing = (-0.9).sp,
                    )
                    ExText(
                        text = "${state.downloadCount} 集",
                        size = 12.5.sp,
                        weight = FontWeight.Bold,
                        color = p.onSurfaceVariant,
                        letterSpacing = 1.2.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                val enabled = state.downloadCurrentEnabled
                val colorSpec = if (LocalExpressiveMotion.current) {
                    tween<Color>(Motion.CONTROL, easing = Motion.Std)
                } else {
                    snap()
                }
                val btnBg by animateColorAsState(
                    targetValue = if (enabled) p.primary else p.onSurface.copy(alpha = 0.10f),
                    animationSpec = colorSpec,
                    label = "downloadCurrentBg",
                )
                val btnTint by animateColorAsState(
                    targetValue = if (enabled) p.onPrimary else p.onSurfaceFaint,
                    animationSpec = colorSpec,
                    label = "downloadCurrentTint",
                )
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(btnBg)
                        .exClick(enabled = enabled, onClick = { send(ExIntent.DownloadCurrent) }, pressScale = 0.96f)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MpIcon(MpIconKind.Download, Modifier.size(15.dp), btnTint)
                    Spacer(Modifier.size(6.dp))
                    ExText(
                        text = "下载当前单集",
                        size = 13.sp,
                        weight = FontWeight.Bold,
                        color = btnTint,
                    )
                }
            }
        }
        item(key = "toggles", contentType = "toggles") {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                ExSwitchRow(
                    label = "连文字稿一起存",
                    checked = state.downloadTranscript,
                    onCheckedChange = { send(ExIntent.SetDownloadTranscript(it)) },
                )
                ExSwitchRow(
                    label = "只在 Wi-Fi 下下载",
                    checked = state.wifiOnlyDownload,
                    onCheckedChange = { send(ExIntent.SetWifiOnlyDownload(it)) },
                )
                ExSwitchRow(
                    label = "听完自动删除",
                    checked = state.downloadAutoDelete,
                    onCheckedChange = { send(ExIntent.SetDownloadAutoDelete(it)) },
                )
                ExSwitchRow(
                    label = "只在充电时下载",
                    checked = state.downloadChargingOnly,
                    onCheckedChange = { send(ExIntent.SetDownloadChargingOnly(it)) },
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExText("新单集保留", size = 13.sp, weight = FontWeight.Medium, color = p.onSurfaceVariant)
                    listOf(0 to "不删除", 3 to "最近 3 集", 5 to "最近 5 集", 10 to "最近 10 集", 20 to "最近 20 集").forEach { (n, label) ->
                        ExChip(
                            text = label,
                            onClick = { send(ExIntent.SetDownloadKeepLatest(n)) },
                            selected = state.downloadKeepLatest == n,
                            height = 30.dp,
                            horizontalPadding = 11.dp,
                        )
                    }
                }
            }
        }
        if (state.downloadsGroups.isNotEmpty()) {
            item(key = "groups", contentType = "groups") {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    state.downloadsGroups.forEach { g ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ExText(
                                text = g.showName,
                                size = 13.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceVariant,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            ExText(
                                text = "${g.count} 集 · ${ExFormat.bytes(g.bytes)}",
                                size = 12.5.sp,
                                weight = FontWeight.Medium,
                                color = p.onSurfaceFaint,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        if (items.isEmpty()) {
            item(key = "empty") {
                ExText(
                    text = "还没有下载的单集",
                    size = 14.sp,
                    weight = FontWeight.Medium,
                    color = p.onSurfaceFaint,
                    modifier = Modifier.exEmptyAppear().padding(top = 22.dp),
                )
            }
        } else {
            item(key = "gap") { Spacer(Modifier.height(8.dp)) }
            items(items, key = { it.id }, contentType = { "download" }) { item ->
                ExDownloadRow(item, send, modifier = exAnimateItem())
            }
            item(key = "clear") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(if (confirmClear) p.surfaceHigh else Color.Transparent)
                            .exClick(
                                onClick = {
                                    if (confirmClear) {
                                        confirmClear = false
                                        send(ExIntent.ConfirmClearDownloads)
                                    } else confirmClear = true
                                },
                                pressScale = 0.95f, highlight = 0.05f,
                            )
                            .padding(horizontal = 18.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExText(
                            if (confirmClear) "确认删除全部下载" else "全部删除",
                            size = 13.sp,
                            weight = FontWeight.SemiBold,
                            color = if (confirmClear) p.primary else p.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExDownloadRow(item: ExDownloadItem, send: (ExIntent) -> Unit, modifier: Modifier = Modifier) {
    val p = exPalette()
    val motionOn = LocalExpressiveMotion.current
    val colorSpec = if (motionOn) tween<Color>(Motion.CONTROL, easing = Motion.Std) else snap()
    val subTint by animateColorAsState(
        targetValue = if (item.downloading) p.primary else p.onSurfaceVariant,
        animationSpec = colorSpec,
        label = "downloadRowSub",
    )
    val fraction by animateFloatAsState(
        targetValue = item.fraction.coerceIn(0f, 1f),
        animationSpec = if (motionOn) tween(Motion.CONTROL, easing = Motion.Std) else snap(),
        label = "downloadRowProgress",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .exClick(onClick = { send(ExIntent.OpenDownload(item.id)) }, pressScale = 0.985f, highlight = 0.04f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val show = item.show
        if (show != null) {
            ExCover(show = show, modifier = Modifier.size(48.dp), shape = RoundedCornerShape(4.dp), monoSize = 15.sp)
        } else {
            Box(
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)).background(p.surfaceTop),
                contentAlignment = Alignment.Center,
            ) {
                ExText(
                    text = ExpressiveMapping.localFileInitials(item.title),
                    color = p.onSurface,
                    size = 15.sp,
                    weight = FontWeight.ExtraBold,
                    letterSpacing = 0.2.sp,
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            ExText(
                text = item.title,
                size = 14.5.sp,
                weight = FontWeight.SemiBold,
                maxLines = 2,
                lineHeight = 19.5.sp,
                letterSpacing = (-0.15).sp,
            )
            Spacer(Modifier.height(3.dp))
            ExText(
                text = item.sub,
                size = 12.sp,
                weight = FontWeight.Medium,
                color = subTint,
                maxLines = 2,
                lineHeight = 16.sp,
            )
            if (item.downloading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(50.dp))
                        .background(p.onSurface.copy(alpha = 0.12f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .height(3.dp)
                            .background(p.primary)
                    )
                }
            }
        }
        Spacer(Modifier.size(4.dp))
        ExIconButton(
            icon = MpIconKind.Close,
            contentDescription = if (item.downloading) "取消下载" else "删除下载",
            onClick = { send(ExIntent.RemoveDownload(item.id)) },
            size = 36.dp,
            iconSize = 15.dp,
            glass = false,
            tint = p.onSurfaceVariant,
        )
    }
}