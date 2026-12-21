package com.myt.cover.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 电台节目单的不可变展示状态；切台、开始加载、成功、失败时整体替换。 */
data class RadioScheduleState(
    val stationId: String? = null,
    val schedule: RadioSchedule? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val fromCache: Boolean = false,
    val unsupported: Boolean = false,
)

/**
 * 节目单请求控制器：只保留最新一次请求的结果。
 *
 * 切台时立即清空上一台的节目单；取消异常原样上抛，不进入失败分支；
 * 每次请求带递增代号，即使底层实现吞掉取消异常，过期结果也不会覆盖新状态。
 */
class RadioScheduleLoader(
    private val scope: CoroutineScope,
    private val fetch: suspend (RadioStation, Long, Boolean) -> RadioScheduleResult,
    private val onChange: (RadioScheduleState) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var job: Job? = null
    private var generation = 0L

    var state = RadioScheduleState()
        private set(value) {
            field = value
            onChange(value)
        }

    fun cancel() {
        generation++
        job?.cancel()
        job = null
    }

    fun load(station: RadioStation, force: Boolean = false) {
        val provider = RadioScheduleRules.providerFor(station)
        if (provider == RadioScheduleProvider.NONE) {
            cancel()
            state = RadioScheduleState(stationId = station.id, unsupported = true)
            return
        }
        val nowMs = now()
        val today = RadioScheduleRules.dayKey(nowMs, RadioScheduleRules.zone(provider))
        val current = state
        val sameStation = current.stationId == station.id
        if (!force && sameStation && !current.loading &&
            current.error == null && current.schedule != null && current.schedule.day == today
        ) {
            return
        }

        job?.cancel()
        val requestGeneration = ++generation
        // 切台先清空旧台节目单，避免新面板在加载期间显示上一台的节目与来源标签。
        state = current.copy(
            stationId = station.id,
            schedule = if (sameStation) current.schedule else null,
            fromCache = if (sameStation) current.fromCache else false,
            unsupported = false,
            loading = true,
            error = null,
        )
        job = scope.launch {
            val result = try {
                Result.success(fetch(station, nowMs, force))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (requestGeneration != generation) return@launch
            val base = state
            state = result.fold(
                onSuccess = { res ->
                    base.copy(
                        schedule = res.schedule,
                        fromCache = res.fromCache,
                        loading = false,
                        error = null,
                    )
                },
                onFailure = { error ->
                    base.copy(
                        schedule = null,
                        fromCache = false,
                        loading = false,
                        error = error.message ?: "节目单获取失败",
                    )
                },
            )
            job = null
        }
    }
}