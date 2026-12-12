package com.lanlinju.videoplayer

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import com.lanlinju.hlsfilter.AdFilterPolicy
import com.lanlinju.hlsfilter.FilterResult
import com.lanlinju.hlsfilter.M3u8AdFilter
import java.io.ByteArrayInputStream

/**
 * 在 Media3 playlist 解析层做 m3u8 广告过滤：包装默认 [HlsPlaylistParser]，
 * media playlist 文本先经 [M3u8AdFilter] 清洗再解析；master 清单原样放行，
 * 其 variant 子清单被拉取时同样经过本工厂，不会绕过过滤。
 * 只改清单文本，分片仍直连源站 CDN，相对路径以原 playlist URI 为 base 解析。
 *
 * 回退（绝不能因去广告播不了）：
 * - 过滤抛异常 / 保险丝 / 安全门槛 → 原始字节解析；
 * - 过滤后文本被默认解析器拒绝 → 原始字节再解析一次。
 * 播放层「起播失败禁用过滤重试」与用户逃生口在 VideoPlayer / 播放页实现。
 *
 * 注意 Media3 自带同名类
 * `androidx.media3.exoplayer.hls.playlist.FilteringHlsPlaylistParserFactory`，
 * 本类在 videoplayer 包下，不要 import 那个同名类。
 *
 * @param label 日志标识（源站名），不记录完整 URL（可能带签名）。
 */
@OptIn(UnstableApi::class)
class FilteringHlsPlaylistParserFactory(
    private val policy: AdFilterPolicy,
    private val label: String = "",
) : HlsPlaylistParserFactory {

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        wrap(HlsPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        mediaPlaylist: HlsMediaPlaylist?,
    ): ParsingLoadable.Parser<HlsPlaylist> =
        wrap(HlsPlaylistParser(multivariantPlaylist, mediaPlaylist))

    private fun wrap(delegate: HlsPlaylistParser): ParsingLoadable.Parser<HlsPlaylist> =
        ParsingLoadable.Parser { uri, input ->
            val originalBytes = input.readBytes()
            val result = runCatching {
                val text = originalBytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                M3u8AdFilter.filter(text = text, baseUri = uri.toString(), policy = policy)
            }.getOrNull()
            if (result != null) logResult(uri, result)
            if (result == null || result.fallbackToOriginal) {
                delegate.parse(uri, ByteArrayInputStream(originalBytes))
            } else {
                runCatching {
                    delegate.parse(uri, ByteArrayInputStream(result.text.toByteArray(Charsets.UTF_8)))
                }.getOrElse {
                    Log.w(TAG, "过滤后清单解析失败，回退原始清单 source=$label host=${uri.host}")
                    delegate.parse(uri, ByteArrayInputStream(originalBytes))
                }
            }
        }

    /** 只在实际删了广告或保险丝触发时记日志，避免每集刷屏；不记完整 URL。 */
    private fun logResult(uri: Uri, result: FilterResult) {
        when {
            result.removedGroups.isNotEmpty() && !result.fallbackToOriginal ->
                Log.i(
                    TAG,
                    "去广告 source=$label host=${uri.host} " +
                        "删${result.removedSegments}片/${"%.1f".format(result.removedDuration)}s " +
                        "组=${result.removedGroups.map { it.group to it.reasons }} " +
                        "总时长${"%.0f".format(result.totalDuration)}s"
                )
            result.fuseTriggered ->
                Log.w(
                    TAG,
                    "去广告保险丝触发、整份放行 source=$label host=${uri.host} " +
                        "reason=${result.fuseReason} 候选组=${result.removedGroups.map { it.group to it.reasons }}"
                )
        }
    }

    private companion object {
        const val TAG = "HlsAdFilter"
    }
}
