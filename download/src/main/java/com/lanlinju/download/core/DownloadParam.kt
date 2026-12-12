package com.lanlinju.download.core

import com.lanlinju.hlsfilter.AdFilterPolicy

open class DownloadParam(
    var url: String,
    var saveName: String = "",
    var savePath: String,
    /**
     * m3u8 去广告策略；null = 不过滤（保持旧行为）。
     * 过滤会改变分片总数，断点续传时与旧 tmp 记账不一致将整任务重下，
     * 见 M3u8Downloader.checkFiles 的校验。
     */
    var adFilterPolicy: AdFilterPolicy? = null,
) {

    /**
     * Each task with unique tag.
     */
    open fun tag() = url


    override fun equals(other: Any?): Boolean {
        if (other == null) return false
        if (this === other) return true

        return if (other is DownloadParam) {
            tag() == other.tag()
        } else {
            false
        }
    }

    override fun hashCode(): Int {
        return tag().hashCode()
    }
}