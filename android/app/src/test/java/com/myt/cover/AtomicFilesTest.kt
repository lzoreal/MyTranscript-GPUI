package com.myt.cover

import com.myt.cover.data.AtomicFiles
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AtomicFilesTest {
    @Test
    fun replaceOverwritesExistingTargetWithoutLeavingTmp() {
        val dir = Files.createTempDirectory("myt-atomic-files").toFile()
        try {
            val target = File(dir, "state.json")
            val tmp = File(dir, "state.json.tmp")
            target.writeText("old", Charsets.UTF_8)
            tmp.writeText("new", Charsets.UTF_8)

            AtomicFiles.replace(tmp, target)

            assertEquals("new", target.readText(Charsets.UTF_8))
            assertFalse(tmp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun replaceCreatesTargetWhenMissing() {
        val dir = Files.createTempDirectory("myt-atomic-files").toFile()
        try {
            val target = File(dir, "tasks.json")
            val tmp = File(dir, "tasks.json.tmp")
            tmp.writeText("[]", Charsets.UTF_8)

            AtomicFiles.replace(tmp, target)

            assertTrue(target.isFile)
            assertEquals("[]", target.readText(Charsets.UTF_8))
            assertFalse(tmp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}