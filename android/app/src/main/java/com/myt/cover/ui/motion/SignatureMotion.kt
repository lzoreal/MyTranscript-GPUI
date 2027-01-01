package com.myt.cover.ui.motion

/**
 * MyTranscript 自研动效语言（借范式、不搬样）：从实体动效的四个机制
 * （连续身份 / 锚定因果 / 轻深度 / 质量阻尼）出发，用播客与文字稿自身语义长出的母题。
 *
 * 这些母题是常规界面动效，默认开启（受「界面动效」开关与系统动画缩放约束），
 * 与样片同款的拟物形态（转盘、Dock 长出、跳动条等，放在「拟物动效」开关里）分开。
 *
 * - 后排下一集 Next：播放页当前封面背后露出下一集封面的顶边 [NEXT_PEEK_DP]，换集时纵向轻微交接；
 * - 电台换台 Adjacent：相邻台只在左右屏幕边缘露出 [NEIGHBOR_PEEK_DP] 的圆标边，靠位移与缩放表达，不做绕轴 3D 旋转；
 * - 句带换气 / 时间投影 / 书签落页：文字稿侧母题，常量先固定在这里供后续接入。
 */
object Signature {
    /** 播放页：后排下一集封面向外露出的高度（dp）。 */
    const val NEXT_PEEK_DP = 8f

    /** 后排下一集：缩放（比主封面略小，四角内收形成"后排"感）。 */
    const val NEXT_PEEK_SCALE = 0.92f

    /** 后排下一集：不透明度。 */
    const val NEXT_PEEK_ALPHA = 0.90f

    /** 换集交接：纵向位移上限（dp），旧集抬走、新集从下方落位。 */
    const val SWAP_DISTANCE_DP = 18f

    /** 电台换台：相邻台露出的宽度（dp）。34dp ≈ 108dp 圆标的 1/3，看得出是一枚完整圆标而不是一弯月牙。 */
    const val NEIGHBOR_PEEK_DP = 34f

    /** 电台换台：邻标缩放与透明度（绝不绕轴旋转）。 */
    const val NEIGHBOR_SCALE = 0.88f
    const val NEIGHBOR_ALPHA = 0.88f

    /** 电台换台：邻标换台时的推进距离（dp），从场外推到露出 [NEIGHBOR_PEEK_DP]。 */
    const val NEIGHBOR_TRAVEL_DP = 22f

    /** 句带换气：文字稿换句时整条文字带纵向跟位上限（dp）。 */
    const val LINE_SHIFT_DP = 6f

    /** 书签落页：书签下落距离（dp）。 */
    const val BOOKMARK_DROP_DP = 14f

    /** 句带换气起始位移（dp）：换句瞬间整条文字带沿行进方向略滞后 LINE_SHIFT_DP，再回落到 0。 */
    fun lineBreathStart(prevLine: Int, nextLine: Int): Float = when {
        nextLine > prevLine -> LINE_SHIFT_DP
        nextLine < prevLine -> -LINE_SHIFT_DP
        else -> 0f
    }

    /** 书签落页的一帧：progress=0 在句上方 14dp、透明、略小；progress=1 落定。 */
    data class BookmarkDrop(val offsetDp: Float, val alpha: Float, val scale: Float)

    fun bookmarkDrop(progress: Float): BookmarkDrop {
        val p = progress.coerceIn(0f, 1f)
        return BookmarkDrop(
            offsetDp = -BOOKMARK_DROP_DP * (1f - p),
            alpha = p,
            scale = 0.90f + 0.10f * p,
        )
    }

    /**
     * 时间投影：拖动进度条到 [sec] 秒时，把时间投到文字稿对应句。
     * 返回最后一个起点不晚于 [sec] 的句下标；空稿返回 -1，早于首句归到 0。
     */
    fun projectedLineIndex(startsSec: List<Double>, sec: Double): Int {
        if (startsSec.isEmpty()) return -1
        var lo = 0
        var hi = startsSec.lastIndex
        var ans = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (startsSec[mid] <= sec) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }

    /** 与「下一集」按钮同口径：队列里当前集之后的下一条；不做循环，队列到末尾返回 null。 */
    fun nextEpisodeId(queueIds: List<String>, currentId: String?): String? {
        if (queueIds.size < 2 || currentId == null) return null
        val i = queueIds.indexOf(currentId)
        if (i < 0 || i >= queueIds.lastIndex) return null
        return queueIds[i + 1].takeIf { it != currentId }
    }

    /** 电台邻标的推进帧：advance ∈ [0,1] 为从场外推进到只露 [NEIGHBOR_PEEK_DP]；direction=+1 右缘、-1 左缘。 */
    data class NeighborFrame(
        val extraDp: Float,
        val scale: Float,
        val alpha: Float,
    )

    fun neighborFrame(advance: Float, direction: Int): NeighborFrame {
        val a = advance.coerceIn(0f, 1f)
        val sign = if (direction >= 0) 1f else -1f
        return NeighborFrame(
            // 离屏的那一段先收进来：advance=0 时多退 NEIGHBOR_TRAVEL_DP，推进到 1 时正好只露 12dp。
            extraDp = sign * NEIGHBOR_TRAVEL_DP * (1f - a),
            scale = NEIGHBOR_SCALE + (1f - NEIGHBOR_SCALE) * a * 0.5f,
            alpha = NEIGHBOR_ALPHA + (1f - NEIGHBOR_ALPHA) * a,
        )
    }

    /** 换集交接的纵向位移：incoming 从下方 +SWAP_DISTANCE 落到 0；outgoing 从 0 抬到 -SWAP_DISTANCE。 */
    fun swapOffsetDp(progress: Float, incoming: Boolean): Float {
        val p = progress.coerceIn(0f, 1f)
        return if (incoming) SWAP_DISTANCE_DP * (1f - p) else -SWAP_DISTANCE_DP * p
    }
}