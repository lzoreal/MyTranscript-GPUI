package com.myt.cover.feature.library

import androidx.compose.ui.graphics.ImageBitmap
import com.myt.cover.data.CoverRepository
import com.myt.cover.data.TintPair
import com.myt.cover.model.Show

/** 封面图与染色读取出口：ui 层只依赖该接口，不直接依赖 data.CoverRepository。 */
interface CoverLoader {
    fun peek(show: Show): ImageBitmap?
    fun peekTint(show: Show): TintPair?
    suspend fun load(show: Show): ImageBitmap?
    suspend fun tint(show: Show): TintPair?
}

class AndroidCoverLoader(private val repo: CoverRepository) : CoverLoader {
    override fun peek(show: Show): ImageBitmap? = repo.peek(show)
    override fun peekTint(show: Show): TintPair? = repo.peekTint(show)
    override suspend fun load(show: Show): ImageBitmap? = repo.load(show)
    override suspend fun tint(show: Show): TintPair? = repo.tint(show)
}
