package com.myt.cover.theme.expressive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Density
import com.kyant.backdrop.Backdrop
import com.myt.cover.feature.ui.BackdropFrameGate
import com.myt.cover.feature.ui.BackdropMotionMode
import com.myt.cover.feature.ui.BackdropRefreshScheduler
import com.myt.cover.feature.ui.MotionBackdrop
import kotlinx.coroutines.CoroutineScope

/**
 * 表现力主题的页面后景采样源（对照 SimpMusic / 既有 Motion 3.0 根捕获层）。
 *
 * 与 Kyant 自带 `Modifier.layerBackdrop` 每帧把整页重新录进 [GraphicsLayer] 不同，这里在绘制阶段
 * 复用 [BackdropFrameGate] 做空闲闸门：
 * - 静止帧（两次绘制间隔 ≥56ms）才把页面内容录进离屏层；
 * - 连续滚动 / 动画帧不重录，直接绘制上一张真实快照（FROZEN，默认）或按节拍录制（THROTTLED，Debug A/B）；
 * - 运动停止后由 [BackdropRefreshScheduler] 触发一次仅失效绘制阶段的重绘，补录最终帧。
 *
 * 底部 chrome（底栏轨道 / 迷你条 / 搜索圆钮）消费同一个 [ExBackdropSource]：每帧新增成本从
 * 「整页离屏录制 + N 份模糊」降到「页面常规绘制 + N 份静态玻璃」，滚动时不再连带重算后景层。
 */
@Stable
internal class ExBackdropSource(
    /**
     * 页面快照层。由 [rememberExBackdropSource] 创建并在组合内保持同一实例；消费方只在
     * [hasSnapshot] 为 true 时采样。
     */
    val layer: GraphicsLayer,
    internal val gate: BackdropFrameGate,
    internal val scheduler: BackdropRefreshScheduler,
    internal val scope: CoroutineScope,
    internal val idleTick: MutableIntState,
) : Backdrop {
    override val isCoordinatesDependent: Boolean = true

    /** 页面录制节点的根坐标（由 [exBackdropSource] 在布局后更新），用于把采样点换算到快照层。 */
    var coordinates: LayoutCoordinates? = null

    /** 是否已有一帧可用快照；未录制前消费方不采样，避免绘制空层。 */
    var hasSnapshot: Boolean = false

    /** 当前是否处于录制启用态；仅用于关闭玻璃 / 隐藏 chrome 时一次性复位闸门。 */
    internal var active: Boolean = false

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        val contentCoordinates = this@ExBackdropSource.coordinates ?: return
        if (coordinates == null || !hasSnapshot) return
        // 仅在采样坐标与快照层不同空间时做平移；layerBlock 在现有调用点（exGlass / exFloatingGlass）
        // 均未传，非空时也不会改变平移语义。
        val offset = try {
            contentCoordinates.localPositionOf(coordinates, Offset.Zero)
        } catch (_: Exception) {
            contentCoordinates.positionInWindow() - coordinates.positionInWindow()
        }
        val context = drawContext
        val savedSize = context.size
        context.canvas.save()
        context.transform.translate(-offset.x, -offset.y)
        drawLayer(layer)
        context.canvas.restore()
        context.size = savedSize
    }

    internal fun deactivate() {
        if (!active) return
        active = false
        hasSnapshot = false
        scheduler.cancel()
        gate.reset()
    }
}

@Composable
internal fun rememberExBackdropSource(): ExBackdropSource {
    val layer = rememberGraphicsLayer()
    val gate = remember { BackdropFrameGate() }
    val scheduler = remember { BackdropRefreshScheduler() }
    val scope = rememberCoroutineScope()
    val idleTick = remember { mutableIntStateOf(0) }
    return remember(layer, gate, scheduler, scope, idleTick) {
        ExBackdropSource(layer, gate, scheduler, scope, idleTick)
    }
}

/**
 * 把页面子树绘制到 [source] 的快照层，并按 [enabled] 打开/关闭闸门录制。
 * 未启用时只做普通 `drawContent()`，不创建离屏层快照。
 */
@Composable
internal fun Modifier.exBackdropSource(
    source: ExBackdropSource,
    enabled: Boolean,
): Modifier {
    val recording by rememberUpdatedState(enabled)
    return this
        .onGloballyPositioned { coordinates ->
            if (coordinates.isAttached) source.coordinates = coordinates
        }
        .drawWithContent {
            if (!recording) {
                source.deactivate()
                drawContent()
                return@drawWithContent
            }
            // 在绘制阶段读取 idleTick：静止补录只失效绘制，不触发页面重组。
            val tick = source.idleTick.intValue
            val now = System.nanoTime()
            val allow = if (MotionBackdrop.mode == BackdropMotionMode.THROTTLED) {
                source.gate.shouldRecordThrottled(now, MotionBackdrop.throttleGapNanos)
            } else {
                source.gate.shouldRecord(now)
            }
            if (allow && tick >= 0) {
                source.scheduler.cancel()
                source.active = true
                source.layer.record { this@drawWithContent.drawContent() }
                source.hasSnapshot = true
                drawLayer(source.layer)
            } else {
                // 连续帧（滚动/动画）：页面本体照常 drawContent（不能冻结画面），只跳过整页离屏录制，
                // 底栏/迷你条/搜索钮继续采样上一张真实快照；运动停止后由闸门补录最终帧。
                source.active = true
                source.scheduler.schedule(source.scope, source.gate) {
                    source.idleTick.intValue += 1
                }
                drawContent()
            }
        }
}
