package com.myt.cover.feature.files

import android.app.Application
import android.content.Intent
import com.myt.cover.MainActivity
import com.myt.cover.data.PrefsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 「清除全部本地数据」编排：清空偏好、密钥别名与全部私有目录/缓存，失败给出 toast，
 * 成功后以 CLEAR_TASK 重启 MainActivity 回到首次安装状态。
 */
class LocalDataWiper(
    private val app: Application,
    private val prefs: PrefsStore,
    private val clearAiKey: () -> Unit,
    private val clearWebDavSecret: () -> Unit,
    private val toast: (String) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    fun wipe(scope: CoroutineScope) {
        scope.launch {
            val ok = withContext(io) {
                runCatching {
                    prefs.clearAll()
                    runCatching { clearAiKey() }
                    runCatching { clearWebDavSecret() }
                    app.filesDir.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
                    app.cacheDir.listFiles()?.forEach { child -> runCatching { child.deleteRecursively() } }
                }.isSuccess
            }
            if (!ok) {
                toast("清除本地数据失败：无法清理应用私有目录")
                return@launch
            }
            val intent = Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("myt_wiped", true)
            app.startActivity(intent)
        }
    }
}