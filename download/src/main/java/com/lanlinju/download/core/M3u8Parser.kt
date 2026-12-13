package com.lanlinju.download.core

import android.util.Log
import com.lanlinju.download.utils.closeQuietly
import com.lanlinju.hlsfilter.M3u8AdFilter
import java.net.URI

class M3u8Parser(private val param: DownloadParam) {

    private var uri: URI
    private var originalUrl: String
    private var redirectUrl: String = ""
    private val tsUrlList = ArrayList<String>()
    private var key: String = ""
    private var iv: String = "0000000000000000"

    init {
        originalUrl = param.url
        uri = URI.create(originalUrl)
    }

    private fun isRedirectUrl(lines: List<String>): Boolean {
        val list = lines.filter { !it.startsWith("#") }
        return list[0].contains(".m3u8")
    }

    private fun parseRedirectUrl(lines: List<String>): String {
        val urls = ArrayList<Pair<Int, String>>()

        for (i in 1 until lines.size step 2) {
            if (lines[i].contains("BANDWIDTH")) {
                val bandwidth = parseBandwidth(lines[i])
                urls.add(Pair(bandwidth.toInt(), lines[i + 1]))
            }
        }
        // 选择最高码率下载
        val maxBandwidth = urls.maxByOrNull { it.first }
        val maxUrl = maxBandwidth!!.second

        redirectUrl = maxUrl.getFullUrl()
        return redirectUrl
    }

    private fun parseBandwidth(s: String): String {
        val bandwidthRegex = "BANDWIDTH=(.*?),".toRegex()
        return bandwidthRegex.find(s)!!.groupValues[1].trim()
    }

    private fun parseIv(s: String): String {
        if (s.contains("IV")) {
            val ivRegex = "IV=0x(.*?)".toRegex()
            ivRegex.find(originalUrl)?.let { iv = it.groupValues[1].trim() }
        }
        return iv
    }

    private fun parseKeyUrl(s: String): String {
        val keyRegex = "URI=\"(.*?)\"".toRegex()
        val keyUrl = keyRegex.find(s)!!.groupValues[1]

        return keyUrl.getFullUrl()
    }

    private fun parseTsUrl(tsUrl: String) {
        tsUrlList.add(tsUrl.getFullUrl())
    }

    private fun String.getFullUrl(): String {
        if (this.contains("http")) return this

        return if (!this.startsWith("/")) {
            val url = redirectUrl.ifEmpty { originalUrl }
            url.substring(0, url.lastIndexOf("/") + 1) + this
        } else {
            "${uri.scheme}://${uri.host}$this"
        }
    }

    private suspend fun getKeyContent(keyUrl: String, config: DownloadConfig): String {
        val response = config.request(keyUrl, emptyMap())
        response.body()!!.charStream().use {
            key = it.readText().trim()
        }
        return key
    }

    private suspend fun parseKey(s: String, config: DownloadConfig): String {
        val keyUrl = parseKeyUrl(s)
        return getKeyContent(keyUrl, config)
    }

    fun getTsUrlList(): List<String> {
        return tsUrlList
    }

    fun getKey(): String {
        return key
    }

    fun getIv(): String {
        return iv
    }

    private fun filterAds(lines: List<String>, m3u8Url: String): List<String> {
        val policy = param.adFilterPolicy ?: return lines
        if (!policy.enabled) return lines
        val result = runCatching {
            M3u8AdFilter.filter(
                text = lines.joinToString("\n"),
                baseUri = m3u8Url,
                policy = policy,
            )
        }.getOrNull() ?: return lines
        if (result.fallbackToOriginal) {
            if (result.fuseTriggered) {
                Log.w("HlsAdFilter", "下载去广告保险丝触发、整份放行 reason=${result.fuseReason}")
            }
            return lines
        }
        Log.i(
            "HlsAdFilter",
            "下载去广告 删${result.removedSegments}片/${"%.1f".format(result.removedDuration)}s " +
                "组=${result.removedGroups.map { it.group to it.reasons }}"
        )
        // filter 输出的文本以换行结尾，Kotlin split 会保留末尾空串；空行会被下面
        // 的 `!line.startsWith("#")` 当成分片 URI（解析成目录地址）而多下一个分片，
        // 必须剔除空行。原清单里的空行同理。
        return result.text.split("\n").filter { it.isNotBlank() }
    }

    suspend fun parseM3u8(m3u8Url: String, config: DownloadConfig) {
        val response = config.request(m3u8Url, emptyMap())
        try {
            if (!response.isSuccessful || response.body() == null) {
                throw RuntimeException("request failed")
            }
            val lines = response.body()!!.byteStream()
                .bufferedReader()
                .readLines()

            if (isRedirectUrl(lines)) {
                parseM3u8(parseRedirectUrl(lines), config)
                return
            }

            // 去广告：与播放端共用过滤核心。过滤异常/保险丝/门槛一律放行原文，
            // 绝不因去广告让下载失败。master 已在上面递归处理，这里只过滤 media 清单。
            val effectiveLines = filterAds(lines, m3u8Url)

            effectiveLines.forEach { line ->
                if (!line.startsWith("#")) {
                    parseTsUrl(line)
                } else {
                    if (line.contains("#EXT-X-KEY")) {
                        parseKey(line, config)
                        parseIv(line)
                    }
                }
            }
        } finally {
            response.closeQuietly()
        }
    }
}