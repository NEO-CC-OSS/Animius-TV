package com.lanlinju.hlsfilter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 过滤核心回归测试：合成 fixture + Lz/Bf 广告结构复刻。
 *
 * 样本背景（2026-12-12 五源真实 playlist 校准）：Lz 广告组带
 * `# ppvod-ad-injected v1` 注释、Bf 广告走 `/video/adjump/` 路径、
 * Md 同一广告组在一集内逐字重复。真实样本原文不入库，此处用同结构合成复刻。
 * 默认策略用例覆盖强信号+启发式；另有生产策略（启发式关）用例。
 */
class M3u8AdFilterTest {

    private fun seg(dur: Any, uri: String): String = "#EXTINF:$dur,\n$uri\n"

    private fun pad(value: Int, width: Int): String = value.toString().padStart(width, '0')

    private fun contentGroup(
        n: Int,
        dur: Any = 4.170833,
        prefix: String = "https://cdn.example.com/20240101/abc/1500kb/hls",
        start: Int = 0,
    ): String = buildString {
        for (i in 0 until n) append(seg(dur, "$prefix/${pad(start + i, 7)}.ts"))
    }

    private fun playlist(
        body: String,
        header: String = "#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:7\n#EXT-X-MEDIA-SEQUENCE:0\n",
        endlist: Boolean = true,
    ): String = "#EXTM3U\n" + header + body + if (endlist) "#EXT-X-ENDLIST\n" else ""

    private fun segmentUris(text: String): List<String> =
        text.split("\n").map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    private val adAdj: String = buildString {
        for (i in 0 until 8) append(seg(3, "/video/adjump/time/1796908173488000000$i.ts"))
        append(seg(1.76, "/video/adjump/time/17969081734890000008.ts"))
    }

    private val adLz: String = buildString {
        for (i in 0 until 6) append(seg(4, "/20261003/84_9109598f/2000k/hls/751808405d700000$i.ts"))
        append(seg(1.76, "/20261003/84_9109598f/2000k/hls/751808405d7000006.ts"))
    }

    @Test
    fun `片头adjump广告删除`() {
        val text = playlist(DISC + adAdj + DISC + contentGroup(300))
        val r = M3u8AdFilter.filter(text, BASE)
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 25.76) < 0.01)
        assertFalse("adjump" in r.text)
    }

    @Test
    fun `片中指纹广告删除`() {
        val adFp = seg(6.433333, "https://other.example.net/ad/0001.ts") + buildString {
            for (i in 2 until 6) append(seg(6.433333, "https://other.example.net/ad/${pad(i, 4)}.ts"))
        }
        val pol = AdFilterPolicy(fingerprintFirstDurations = listOf(6.433333))
        val text = playlist(contentGroup(150) + DISC + adFp + DISC + contentGroup(150, start = 150))
        val r = M3u8AdFilter.filter(text, BASE, pol)
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 32.17) < 0.1)
    }

    @Test
    fun `片尾1o广告启发式删除`() {
        val ad1o = buildString {
            for (i in 0 until 5) append(seg(4, "https://ads.example.org/x/1o$i.ts"))
            append(seg(2, "https://ads.example.org/x/1o9.ts"))
        }
        val text = playlist(contentGroup(300) + DISC + ad1o)
        val r = M3u8AdFilter.filter(text, BASE)
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 22) < 0.01)
    }

    @Test
    fun `无广告单组放行`() {
        val text = playlist(contentGroup(350))
        val r = M3u8AdFilter.filter(text, BASE)
        assertTrue(r.fallbackToOriginal)
        assertEquals(text, r.text)
    }

    @Test
    fun `master放行`() {
        val text = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=1280x720\n" +
            "/20240828/UnH650na/1500kb/hls/index.m3u8\n"
        val r = M3u8AdFilter.filter(text, BASE)
        assertTrue(r.fallbackToOriginal)
        assertEquals("master-or-no-segments", r.gate)
    }

    @Test
    fun `相对路径正片加协议相对广告`() {
        val adProto = buildString {
            for (i in 0 until 6) append(seg(4, "//ads.example.org/y/$i.ts"))
        }
        val body = buildString {
            for (i in 0 until 150) append(seg(4.170833, "${pad(i, 7)}.ts"))
            append(DISC).append(adProto).append(DISC)
            for (i in 150 until 300) append(seg(4.170833, "${pad(i, 7)}.ts"))
        }
        val r = M3u8AdFilter.filter(playlist(body), BASE)
        assertFalse(r.fallbackToOriginal)
        assertFalse("ads.example.org" in r.text)
        assertTrue("0000299.ts" in r.text)
    }

    @Test
    fun `正常封装多组不误删`() {
        val text = playlist(
            contentGroup(100) + DISC + contentGroup(100, start = 100) + DISC + contentGroup(100, start = 200)
        )
        val r = M3u8AdFilter.filter(text, BASE)
        assertTrue(r.fallbackToOriginal)
    }

    @Test
    fun `OP ED 90秒不误删`() {
        val op = contentGroup(22, dur = 4.09, start = 0) // ~90s
        val main = contentGroup(280, start = 22)
        val ed = contentGroup(22, dur = 4.09, start = 302)
        val r = M3u8AdFilter.filter(playlist(op + DISC + main + DISC + ed), BASE)
        assertTrue(r.fallbackToOriginal)
    }

    @Test
    fun `异路径OP组90秒保护`() {
        val opForeign = contentGroup(22, dur = 4.170833, prefix = "https://cdn.example.com/opdir/hls")
        val text = playlist(opForeign + DISC + contentGroup(300, start = 22))
        val r = M3u8AdFilter.filter(text, BASE)
        assertTrue(r.fallbackToOriginal)
    }

    @Test
    fun `KEY显式IV删广告保状态`() {
        val keyIv = "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\",IV=0x00000000000000000000000000000001\n"
        val body = keyIv + contentGroup(150) + DISC + "#EXT-X-KEY:METHOD=NONE\n" + adAdj + DISC +
            keyIv + contentGroup(150, start = 150)
        val r = M3u8AdFilter.filter(playlist(body), BASE)
        assertFalse(r.fallbackToOriginal)
        assertEquals(1, r.text.split("EXT-X-KEY:METHOD=AES-128").size - 1)
        assertFalse("adjump" in r.text)
    }

    @Test
    fun `AES无IV整份放行`() {
        val keyNoiv = "#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n"
        val body = keyNoiv + contentGroup(150) + DISC + adAdj + DISC + contentGroup(150, start = 150)
        val r = M3u8AdFilter.filter(playlist(body), BASE)
        assertTrue(r.fallbackToOriginal)
        assertEquals("aes128-no-iv", r.gate)
    }

    @Test
    fun `MAP保留`() {
        val mapTag = "#EXT-X-MAP:URI=\"init.mp4\"\n"
        val body = mapTag + contentGroup(150) + DISC + adAdj + DISC + contentGroup(150, start = 150)
        val r = M3u8AdFilter.filter(playlist(body), BASE)
        assertFalse(r.fallbackToOriginal)
        assertTrue("EXT-X-MAP:URI=\"init.mp4\"" in r.text)
    }

    @Test
    fun `直播无ENDLIST放行`() {
        val body = contentGroup(150) + DISC + adAdj + DISC + contentGroup(150, start = 150)
        val r = M3u8AdFilter.filter(playlist(body, endlist = false), BASE)
        assertTrue(r.fallbackToOriginal)
        assertEquals("live-no-endlist", r.gate)
    }

    @Test
    fun `VOD无ENDLIST可过滤`() {
        val body = contentGroup(150) + DISC + adAdj + DISC + contentGroup(150, start = 150)
        val hdr = "#EXT-X-VERSION:3\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-TARGETDURATION:7\n#EXT-X-MEDIA-SEQUENCE:0\n"
        val r = M3u8AdFilter.filter(playlist(body, header = hdr, endlist = false), BASE)
        assertFalse(r.fallbackToOriginal)
        assertFalse("adjump" in r.text)
    }

    @Test
    fun `短集只强信号`() {
        val shortMain = contentGroup(60) // ~250s
        val adHeur = buildString {
            for (i in 0 until 5) append(seg(4, "https://ads.example.org/z/$i.ts"))
        }
        val r1 = M3u8AdFilter.filter(playlist(shortMain + DISC + adHeur), BASE)
        assertTrue(r1.fallbackToOriginal)
        val r2 = M3u8AdFilter.filter(playlist(shortMain + DISC + adAdj), BASE)
        assertFalse(r2.fallbackToOriginal)
        assertFalse("adjump" in r2.text)
    }

    @Test
    fun `保险丝时长占比`() {
        val bigAd = buildString {
            for (i in 0 until 60) append(seg(3, "/video/adjump/time/$i.ts"))
        } // 180s，正片 834s，广告占 17.7%
        val text = playlist(contentGroup(200) + DISC + bigAd)
        val r = M3u8AdFilter.filter(text, BASE)
        assertTrue(r.fallbackToOriginal)
        assertTrue(r.fuseTriggered)
    }

    @Test
    fun `CUE残留清除`() {
        val body = contentGroup(150) + DISC + "#EXT-X-CUE-OUT:DURATION=25.76\n" + adAdj +
            "#EXT-X-CUE-IN\n" + DISC + contentGroup(150, start = 150)
        val r = M3u8AdFilter.filter(playlist(body), BASE)
        assertFalse(r.fallbackToOriginal)
        assertFalse("CUE" in r.text)
    }

    @Test
    fun `Md形态重复广告组`() {
        val adMd = buildString {
            listOf(3.0, 3.0, 3.0, 3.0, 5.0, 0.64).forEachIndexed { i, d ->
                append(seg(d, "/20261118/xxxx/10137kb/hls/ad$i.ts"))
            }
        }
        val body = contentGroup(187, dur = 3.753) + DISC + "#EXT-X-KEY:METHOD=NONE\n" + adMd + DISC +
            contentGroup(209, dur = 3.753, start = 187) + DISC + "#EXT-X-KEY:METHOD=NONE\n" + adMd
        val r = M3u8AdFilter.filter(
            playlist(body),
            "https://play.example.com/20240609/abc/1500kb/hls/index.m3u8",
        )
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 35.2) < 0.1)
        assertFalse("10137kb" in r.text)
    }

    @Test
    fun `可疑TLD强信号`() {
        val adTld = buildString {
            for (i in 0 until 4) append(seg(5, "https://promo.example.bet/p/$i.ts"))
        }
        val text = playlist(contentGroup(300) + DISC + adTld)
        val r = M3u8AdFilter.filter(text, BASE)
        assertFalse(r.fallbackToOriginal)
        assertFalse("example.bet" in r.text)
    }

    @Test
    fun `追踪分片组删除`() {
        val adTrack = seg(0.1, "https://t.example.com/pixel.gif") +
            seg(0.1, "https://t.example.com/pixel2.gif")
        val text = playlist(contentGroup(300) + DISC + adTrack)
        val r = M3u8AdFilter.filter(text, BASE)
        assertFalse(r.fallbackToOriginal)
        assertFalse("pixel" in r.text)
    }

    @Test
    fun `Lz形态注释标记`() {
        val body = buildString {
            for (i in 0 until 75) append(seg(4.170833, "a7346615402${pad(i, 7)}.ts"))
            append("# ppvod-ad-injected v1\n").append(DISC).append(adLz).append(DISC)
            for (i in 75 until 375) append(seg(4.170833, "a7346615402${pad(i, 7)}.ts"))
        }
        val r = M3u8AdFilter.filter(
            playlist(body),
            "https://lzcdn.example/20220404/794_e47294f5/1200k/hls/mixed.m3u8",
        )
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 25.76) < 0.01)
        assertFalse("ppvod" in r.text)
    }

    @Test
    fun `MEDIA-SEQUENCE头部删除偏移`() {
        val text = playlist(
            DISC + adAdj + DISC + contentGroup(300),
            header = "#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:7\n#EXT-X-MEDIA-SEQUENCE:100\n",
        )
        val r = M3u8AdFilter.filter(text, BASE)
        assertFalse(r.fallbackToOriginal)
        assertTrue("#EXT-X-MEDIA-SEQUENCE:109" in r.text)
    }

    // ---------- Lz/Bf 结构复刻（广告段结构与真实观察一致，正片时长分布复刻） ----------

    @Test
    fun `复刻Lz结构`() {
        val rng = PythonRandom42()
        val body = replicaContent(rng, 75, 0) { "a7346615402${pad(it, 7)}.ts" } +
            "# ppvod-ad-injected v1\n" + DISC + adLz + DISC +
            replicaContent(rng, 300, 75) { "a7346615402${pad(it, 7)}.ts" }
        val r = M3u8AdFilter.filter(
            playlist(body),
            "https://lzcdn.example/20220404/794_e47294f5/1200k/hls/mixed.m3u8",
        )
        val kept = segmentUris(r.text)
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 25.76) < 0.01)
        assertEquals(375, kept.size)
        assertTrue(kept[74].endsWith("0000074.ts"))
        assertTrue(kept[75].endsWith("0000075.ts"))
    }

    @Test
    fun `复刻Bf结构`() {
        val rng = PythonRandom42()
        // 与 Lz 复刻共用同一随机序列的后半段，单独跑时先消耗 Lz 部分保持口径一致
        replicaContent(rng, 375, 0) { "x$it.ts" }
        val body = DISC + replicaContent(rng, 75, 0) { "${pad(it, 7)}.ts" } +
            DISC + adAdj + DISC +
            replicaContent(rng, 300, 75) { "${pad(it, 7)}.ts" }
        val hdr = "#EXT-X-VERSION:3\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-MEDIA-SEQUENCE:0\n" +
            "#EXT-X-TARGETDURATION:8\n"
        val r = M3u8AdFilter.filter(
            playlist(body, header = hdr),
            "https://bfcdn.example/video/haizeiwang/ep001/index.m3u8",
        )
        val kept = segmentUris(r.text)
        assertFalse(r.fallbackToOriginal)
        assertTrue(abs(r.removedDuration - 25.76) < 0.01)
        assertEquals(375, kept.size)
        assertFalse(r.text.split("\n")[5].startsWith("#EXT-X-DISCONTINUITY"))
    }

    // ---------- 生产策略：强信号开、启发式关 ----------

    private val productionPolicy = AdFilterPolicy(heuristicEnabled = false)

    @Test
    fun `生产策略强信号仍删`() {
        val text = playlist(contentGroup(150) + DISC + adAdj + DISC + contentGroup(150, start = 150))
        val r = M3u8AdFilter.filter(text, BASE, productionPolicy)
        assertFalse(r.fallbackToOriginal)
        assertFalse("adjump" in r.text)
    }

    @Test
    fun `生产策略启发式候选不删`() {
        val ad1o = buildString {
            for (i in 0 until 5) append(seg(4, "https://ads.example.org/x/1o$i.ts"))
            append(seg(2, "https://ads.example.org/x/1o9.ts"))
        }
        val text = playlist(contentGroup(300) + DISC + ad1o)
        val r = M3u8AdFilter.filter(text, BASE, productionPolicy)
        assertTrue(r.fallbackToOriginal)
        assertEquals(text, r.text)
    }

    @Test
    fun `生产策略Md重复组仍删`() {
        val adMd = buildString {
            listOf(3.0, 3.0, 3.0, 3.0, 5.0, 0.64).forEachIndexed { i, d ->
                append(seg(d, "/20261118/xxxx/10137kb/hls/ad$i.ts"))
            }
        }
        val body = contentGroup(187, dur = 3.753) + DISC + "#EXT-X-KEY:METHOD=NONE\n" + adMd + DISC +
            contentGroup(209, dur = 3.753, start = 187) + DISC + "#EXT-X-KEY:METHOD=NONE\n" + adMd
        val r = M3u8AdFilter.filter(
            playlist(body),
            "https://play.example.com/20240609/abc/1500kb/hls/index.m3u8",
            productionPolicy,
        )
        assertFalse(r.fallbackToOriginal)
        assertFalse("10137kb" in r.text)
    }

    @Test
    fun `禁用策略整份放行`() {
        val text = playlist(DISC + adAdj + DISC + contentGroup(300))
        val r = M3u8AdFilter.filter(text, BASE, AdFilterPolicy(enabled = false))
        assertTrue(r.fallbackToOriginal)
        assertEquals(text, r.text)
    }

    private fun replicaContent(
        rng: PythonRandom42,
        n: Int,
        start: Int,
        nameFn: (Int) -> String,
    ): String = buildString {
        for (i in 0 until n) append(seg(rng.choice(OBSERVED_DURS), nameFn(start + i)))
    }

    companion object {
        private const val BASE = "https://cdn.example.com/20240101/abc/1500kb/hls/index.m3u8"
        private const val DISC = "#EXT-X-DISCONTINUITY\n"
        private val OBSERVED_DURS = List(6) { 4.170833 } + listOf(
            3.5035, 5.839167, 2.585922, 6.089422, 1.334667,
            4.796456, 3.169833, 2.127122, 5.296967, 6.798456,
        )
    }
}

/**
 * 复刻 Python `random.Random(42).choice`（MT19937 + init_by_array + 拒绝采样），
 * 使结构复刻样本的正片时长序列与样本校准时一致，而非仅分布相同。
 */
private class PythonRandom42 {
    private val mt = IntArray(624)
    private var index = 625

    init {
        initGenrand(19650218)
        initByArray(intArrayOf(42))
    }

    private fun initGenrand(seed: Int) {
        mt[0] = seed
        for (i in 1 until 624) {
            mt[i] = 1812433253 * (mt[i - 1] xor (mt[i - 1] ushr 30)) + i
        }
        index = 624
    }

    private fun initByArray(key: IntArray) {
        var i = 1
        var j = 0
        var k = maxOf(624, key.size)
        while (k > 0) {
            mt[i] = (mt[i] xor ((mt[i - 1] xor (mt[i - 1] ushr 30)) * 1664525)) + key[j] + j
            i++; j++
            if (i >= 624) { mt[0] = mt[623]; i = 1 }
            if (j >= key.size) j = 0
            k--
        }
        k = 623
        while (k > 0) {
            mt[i] = (mt[i] xor ((mt[i - 1] xor (mt[i - 1] ushr 30)) * 1566083941)) - i
            i++
            if (i >= 624) { mt[0] = mt[623]; i = 1 }
            k--
        }
        mt[0] = -2147483648 // 0x80000000
    }

    private fun genrandInt32(): Int {
        if (index >= 624) {
            val mag01 = intArrayOf(0, -1727483681) // 0x9908b0df
            var y: Int
            var kk = 0
            while (kk < 227) {
                y = (mt[kk] and -2147483648) or (mt[kk + 1] and 0x7fffffff)
                mt[kk] = mt[kk + 397] xor (y ushr 1) xor mag01[y and 1]
                kk++
            }
            while (kk < 623) {
                y = (mt[kk] and -2147483648) or (mt[kk + 1] and 0x7fffffff)
                mt[kk] = mt[kk + (397 - 624)] xor (y ushr 1) xor mag01[y and 1]
                kk++
            }
            y = (mt[623] and -2147483648) or (mt[0] and 0x7fffffff)
            mt[623] = mt[396] xor (y ushr 1) xor mag01[y and 1]
            index = 0
        }
        var y = mt[index++]
        y = y xor (y ushr 11)
        y = y xor ((y shl 7) and -1658038656) // 0x9d2c5680
        y = y xor ((y shl 15) and -272236544) // 0xefc60000
        y = y xor (y ushr 18)
        return y
    }

    private fun getrandbits(k: Int): Int = genrandInt32() ushr (32 - k)

    private fun randbelow(n: Int): Int {
        val k = 32 - Integer.numberOfLeadingZeros(n) // n.bit_length()
        var r = getrandbits(k)
        while (r >= n) r = getrandbits(k)
        return r
    }

    fun <T> choice(seq: List<T>): T = seq[randbelow(seq.size)]
}
