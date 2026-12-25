package com.myt.cover.theme.expressive

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import com.myt.cover.ui.LocalCoverLoader

/**
 * 表现力主题独立预览入口（不导出、不接产品数据）：
 * `adb shell am start -n com.myt.cover/.theme.expressive.ExpressiveDemoActivity`
 *
 * 只负责三件事：给封面加载器（复用 App 的 [LocalCoverLoader]）、驱动演示控制器、跟随明暗切换系统栏图标。
 * 正式接线时把本 Activity 的 [ExpressiveApp] 调用换成 `AppViewModel` 的适配器即可，主题包本身不改。
 */
class ExpressiveDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val coverLoader = remember { AssetCoverLoader(applicationContext) }
            val sysDark = isSystemInDarkTheme()
            val controller = remember { ExpressiveDemoController(systemDark = { sysDark }) }
            LaunchedEffect(sysDark) { controller.setSystemDark(sysDark) }
            LaunchedEffect(controller) { controller.run() }
            val state = controller.state
            val dark = state.dark
            DisposableEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                onDispose { }
            }
            CompositionLocalProvider(LocalCoverLoader provides coverLoader) {
                ExpressiveApp(state = state, send = controller::send)
            }
        }
    }
}