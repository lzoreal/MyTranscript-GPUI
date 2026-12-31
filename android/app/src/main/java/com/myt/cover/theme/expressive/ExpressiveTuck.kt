package com.myt.cover.theme.expressive

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * 收纳（Tuck）锚点表：Dock 上各图标在根坐标里的中心点。
 * 由 [ExDock] 在布局时写入；浮层与底栏长按菜单从这里取起点，退出时沿同一点收回。
 */
@Stable
class ExTuckAnchors {
    private val centers = mutableStateMapOf<String, Offset>()

    fun record(key: String, centerInRoot: Offset) {
        if (centers[key] != centerInRoot) centers[key] = centerInRoot
    }

    fun clear(key: String) {
        centers.remove(key)
    }

    /** 浮层 / 长按菜单对应的 Dock 锚点：电台相关浮层从「电台」长出，其余从第三格「发现」长出。 */
    fun anchorFor(sheet: ExSheet): Offset? = centers[anchorKey(sheet)]

    /** 底栏长按菜单对应被长按的图标（正在播放菜单挂在迷你胶囊对应的第三格中心）。 */
    fun anchorFor(menu: ExDockMenu): Offset? = centers[menuKey(menu)]

    companion object {
        fun anchorKey(sheet: ExSheet): String = when (sheet) {
            ExSheet.Station, ExSheet.AddStation, ExSheet.RadioSleep, ExSheet.RadioLyrics, ExSheet.RadioMore,
            ExSheet.RadioCountry, ExSheet.RadioLanguage -> "radio"
            // 底栏设置从设置页打开（此时底栏不在场），借用播客格的锚点位置保持底部浮层动效一致。
            ExSheet.Dock -> "podcasts"
            else -> "discover"
        }

        fun menuKey(menu: ExDockMenu): String = when (menu) {
            ExDockMenu.Library -> "podcasts"
            ExDockMenu.Radio -> "radio"
            ExDockMenu.Search -> "search"
            ExDockMenu.Player -> "discover"
        }
    }
}

val LocalExTuckAnchors = staticCompositionLocalOf { ExTuckAnchors() }

/** 记下 Dock 图标在根坐标中的位置（布局阶段写入，不触发额外重组）。 */
fun Modifier.exTuckAnchor(anchors: ExTuckAnchors, key: String): Modifier =
    onGloballyPositioned { anchors.record(key, it.boundsInRoot().center) }