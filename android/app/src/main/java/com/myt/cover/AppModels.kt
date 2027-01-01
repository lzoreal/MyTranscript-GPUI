package com.myt.cover

data class SleepOption(val key: String, val label: String)

val SLEEP_OPTIONS = listOf(
    SleepOption("off", "关"),
    SleepOption("15", "15 分钟"),
    SleepOption("30", "30 分钟"),
    SleepOption("60", "1 小时"),
    SleepOption("end", "播完本集"),
)

