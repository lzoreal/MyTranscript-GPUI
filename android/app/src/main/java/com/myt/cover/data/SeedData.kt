package com.myt.cover.data

data class SeedShow(
    val id: String,
    val slug: String?,
    val name: String,
    val host: String,
    val freq: String,
    val cat: String,
    val c1: Long,
    val c2: Long,
    val mono: String,
    val unread: Int,
)

/**
 * 15 个节目的展示元数据：14 个来自 MyTranscript catalog（真实发行封面 + 离线取色的 c1/c2，
 * 不包含 The Pragmatic Engineer，另含 catalog 里真实存在、有封面和音频的 The Aspiring Psychologist Podcast），
 * The Pragmatic Engineer 为原型示例单集（无在线音频）。
 * 节目描述、单集、音频、文字稿由 assets/catalog.json 提供。
 */
val SEED_SHOWS: List<SeedShow> = listOf(
    SeedShow("hwmym", "how-we-made-your-mother", "How We Made Your Mother", "Audacy", "每周四", "科技", 0xFF1E3E59, 0xFF0B1F2E, "HW", 2),
    SeedShow("office", "office-ladies", "Office Ladies", "Audacy", "每周三", "喜剧", 0xFF523621, 0xFF29190C, "OL", 1),
    SeedShow("smartless", "smartless", "SmartLess", "Simplecast", "每周一", "喜剧", 0xFF58340F, 0xFF2C1905, "SL", 0),
    SeedShow("99pi", "99%-invisible", "99% Invisible", "Roman Mars", "每周二", "设计", 0xFF433D0B, 0xFF201D04, "99", 3),
    SeedShow("rest", "the-rest-is-history", "The Rest Is History", "Goalhanger", "每周两次", "历史", 0xFF682438, 0xFF370E19, "RH", 1),
    SeedShow("prag", null, "The Pragmatic Engineer", "Gergely Orosz", "每周四", "科技", 0xFFB61E20, 0xFF55090A, "PE", 0),
    SeedShow("algo", "algorithms-data-structures-programs", "Algorithms + Data Structures = Programs", "Buzzsprout", "每周五", "科技", 0xFF6E1F28, 0xFF3B0B10, "AD", 0),
    SeedShow("throw", "programming-throwdown", "Programming Throwdown", "Patrick Wheeler", "每两周", "科技", 0xFF0C460B, 0xFF042204, "PT", 0),
    SeedShow("hidden", "hidden-brain", "Hidden Brain", "Shankar Vedantam", "每周一", "心理", 0xFF24396F, 0xFF0E1B3C, "HB", 2),
    SeedShow("speak", "speaking-of-psychology", "Speaking of Psychology", "APA", "每月两期", "心理", 0xFF423D0B, 0xFF201E04, "SP", 0),
    SeedShow("daily", "the-daily", "The Daily", "The New York Times", "每个工作日", "新闻", 0xFF0F3F5D, 0xFF051F2E, "TD", 5),
    SeedShow("case", "casefile-true-crime", "Casefile True Crime", "Casefile", "每周三", "犯罪", 0xFF243E58, 0xFF0E1E2E, "CF", 0),
    SeedShow("twenties", "the-psychology-of-your-20s", "The Psychology of Your 20s", "Jemma Sbeg", "每周一", "心理", 0xFF533522, 0xFF2B190D, "P2", 1),
    SeedShow("taproot", "the-taproot-podcast", "The Taproot Podcast", "Eric Kort", "每周二", "科学", 0xFF632931, 0xFF351016, "TR", 0),
    SeedShow("aspiring", "the-aspiring-psychologist-podcast", "The Aspiring Psychologist", "Dr. Marianne Trent", "每周一", "心理", 0xFF164244, 0xFF082021, "AP", 0),
)
