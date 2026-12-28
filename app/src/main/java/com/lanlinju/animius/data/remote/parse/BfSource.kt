package com.lanlinju.animius.data.remote.parse

import com.lanlinju.animius.util.getDefaultDomain

/**
 * 暴风采集源（苹果CMS JSON）。
 *
 * 2026-10-22 实测：35 部样本合并命中 23/35、主干名补救 26/35（74%），明文直链 23/23、
 * 平均 428 ms、动漫库存 5931；与量子/魔都共用同一套上游资源库。
 *
 * 2026-12-13：`bfzyapi.com` 与 `app.bfzyapi.com` 均已失联（DNS 被污染到 Facebook IP，
 * 连接超时），改用同库的光速资源 `api.guangsuapi.com`（全站 11.6 万条，实测可用）。
 *
 * 2026-12-28（2.1.1 / 10 候选重排）：`api.apibdzy.com` 时好时坏（12-27 实测 HTTP 12 s 0 字节超时），
 * 备用改加同库的 `hhzyapi.com`（实测可用）——Bf 不再只有一个可直连域名；
 * `api.apibdzy.com` 与老域名 `bfzyapi.com` 留末位兜底（不删，可能恢复/部分网络可达）。
 * 06/07 起候选域名是**每次请求全试**（首选先发，其余按 500 ms/冷却延迟并发接上），
 * 旧域名放末位只影响首包快慢、不拖满预算。
 */
object BfSource : CmsSource() {

    override val CANDIDATE_DOMAINS: List<String> = listOf(
        "https://api.guangsuapi.com/",
        // 备用（同库，2026-12-28 实测可用）
        "https://hhzyapi.com/",
        // 原备用：时好时坏（2026-12-27 HTTP 12 s 0 字节超时），降末位不删
        "https://api.apibdzy.com/",
        // 老域名：本机 DNS 污染不可达，但部分网络/设备仍可连通，留作末位兜底
        "https://bfzyapi.com/",
    )

    override val modeTag: String = "Bf"

    /** 顺延成功会并发改写它（搜索结果/详情请求可能同时在跑），加 @Volatile 保证可见性 */
    @Volatile
    override var baseUrl: String = getDefaultDomain()
}
