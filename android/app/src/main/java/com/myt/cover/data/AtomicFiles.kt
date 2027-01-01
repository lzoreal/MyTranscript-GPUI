package com.myt.cover.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 同目录临时文件 → 目标文件的原子替换（POSIX rename / Windows MoveFileEx）。
 * 不再先 `delete` 目标再 `renameTo`：中途崩溃时旧档仍在，读取方要么看到旧档要么看到新档。
 * minSdk 26，`java.nio.file.Files` 可直接使用；文件系统不支持原子移动时退回 REPLACE_EXISTING 移动。
 */
object AtomicFiles {
    fun replace(tmp: File, target: File) {
        try {
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (e: IOException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}