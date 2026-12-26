package com.lanlinju.animius.util

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * 离线下载的目录/文件路径规则（纯函数 + base 目录解析，便于 JVM 单测）。
 *
 * 真实保存路径（见 `AnimeDetailViewModel.getDefaultDownloadPath`）：
 * `{base}/{mode}/{title}/{episodeName}.mp4`
 * base 有两种：
 * - 内置：`context.getExternalFilesDir("download")`
 * - 公开：`Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS) + "/Animius"`
 *
 * 删除整部番的下载时只删 `{base}/{mode}/{title}` 这个目录（该番自己的目录），
 * 删除前必须过 [isSafeAnimeDir] 越界检查（标题为空 / 带 `..` / 含路径分隔符时拒绝）。
 */
object DownloadPaths {

    const val PUBLIC_DIR_NAME = "Animius"

    /** 内置 base：app 专属外部目录下的 download（未开启「使用下载目录」时的默认位置） */
    fun internalBase(context: Context): String? = context.getExternalFilesDir("download")?.absolutePath

    /** 公开 base：Downloads/Animius（开启「使用下载目录」时的位置） */
    fun publicBase(context: Context): String = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        PUBLIC_DIR_NAME,
    ).absolutePath

    /** 该番的下载目录：`{base}/{mode}/{title}`（已 canonical 化） */
    fun animeDir(baseDir: String, mode: SourceMode, title: String): File =
        File(File(File(baseDir), mode.name), title).canonicalFile

    /**
     * 越界检查：解析后的绝对路径必须**严格落在** `{base}/{mode}` 下面。
     *
     * 标题为空、为 `.`/`..`、含 `../` 或绝对路径时 canonical 化后会跳出 root → 返回 false，
     * 调用方不得删除。root 本身（`{base}/{mode}`）也返回 false，避免把同源的全部下载一起删掉。
     */
    fun isSafeAnimeDir(baseDir: String, mode: SourceMode, title: String): Boolean {
        // 标题里带路径分隔符一律拒绝（正常番名不会含 / 或 \；`../x`、`/etc` 这类直接判越界）
        if (title.isBlank() || '/' in title || '\\' in title) return false
        val root = File(File(baseDir), mode.name).canonicalFile
        val target = File(root, title).canonicalFile
        return target.path.startsWith(root.path + File.separator)
    }

    /** 删除前安全检查：返回该番自己的目录（不存在或越界时返回空列表） */
    fun animeDirsToDelete(baseDir: String, mode: SourceMode, title: String): List<File> {
        if (!isSafeAnimeDir(baseDir, mode, title)) return emptyList()
        val dir = animeDir(baseDir, mode, title)
        return if (dir.exists()) listOf(dir) else emptyList()
    }
}
