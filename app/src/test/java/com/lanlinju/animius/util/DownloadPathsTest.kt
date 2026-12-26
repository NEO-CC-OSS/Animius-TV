package com.lanlinju.animius.util

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 离线下载目录规则（P1-2）：删除整部番的下载只能删该番自己的 `{base}/{mode}/{title}` 目录，
 * 越界标题（空 / `.` / `..` / 含 `../`）必须被拒绝。
 */
class DownloadPathsTest {

    @Test
    fun `anime dir is base slash mode slash title`() {
        val base = Files.createTempDirectory("download-paths").toFile()
        try {
            val dir = DownloadPaths.animeDir(base.absolutePath, SourceMode.Lz, "药屋少女的呢喃")
            assertEquals(File(File(base, "Lz"), "药屋少女的呢喃").canonicalFile, dir)
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun `safe dir check accepts normal title`() {
        val base = Files.createTempDirectory("download-paths").toFile()
        try {
            assertTrue(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Lz, "药屋少女的呢喃"))
            assertTrue(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Bf, "A B C"))
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun `blank or traversal title is rejected`() {
        val base = Files.createTempDirectory("download-paths").toFile()
        try {
            assertFalse(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Lz, ""))
            assertFalse(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Lz, "."))
            assertFalse(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Lz, ".."))
            assertFalse(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Lz, "../其他"))
            assertFalse(DownloadPaths.isSafeAnimeDir(base.absolutePath, SourceMode.Lz, "/etc"))
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun `only the existing directory of this anime is returned for deletion`() {
        val base = Files.createTempDirectory("download-paths").toFile()
        try {
            val animeDir = File(File(base, "Lz"), "药屋少女的呢喃").apply { mkdirs() }
            File(animeDir, "第01集.mp4").writeText("x")

            val dirs = DownloadPaths.animeDirsToDelete(base.absolutePath, SourceMode.Lz, "药屋少女的呢喃")
            assertEquals(listOf(animeDir.canonicalFile), dirs)
            // 另一部番的目录不受影响
            assertTrue(
                DownloadPaths.animeDirsToDelete(base.absolutePath, SourceMode.Lz, "别的番").isEmpty(),
            )
            // 越界标题不给删
            assertTrue(DownloadPaths.animeDirsToDelete(base.absolutePath, SourceMode.Lz, "..").isEmpty())
        } finally {
            base.deleteRecursively()
        }
    }
}
