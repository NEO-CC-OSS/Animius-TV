package com.lanlinju.animius.data.remote.parse

import com.lanlinju.animius.util.getDefaultDomain

/**
 * 魔都采集源（苹果CMS JSON）。
 *
 * 2026-10-22 实测：35 部样本合并命中 8/35、主干名补救 18/35，明文直链 8/8、
 * 平均 359 ms、动漫库存 4526；与量子/暴风共用同一套上游资源库，作为第三个冗余源。
 *
 * 2026-12-13：`www.mdzyapi.com` 已失联（DNS 正常但 TLS 握手即断，快速失败），
 * 改用同库的百度资源 `api.apibdzy.com`（全站 5 万条，实测可用）。
 *
 * 2026-12-28（2.1.1 / 10 候选重排）：`api.apibdzy.com` 时好时坏（12-27 实测 DNS 正常、TCP/TLS 通，
 * 但 HTTP 12 s 0 字节超时；12-28 又恢复）→ 主域名改回同库的 `hhzyapi.com`，`api.guangsuapi.com` 作备，
 * `api.apibdzy.com` 降末位不删（可能恢复）。三源是同一份内容的不同站点（vod_id 各不相同），
 * 换域名不再破坏收藏（09 起身份用元数据锚点）。
 */
object MdSource : CmsSource() {

    override val CANDIDATE_DOMAINS: List<String> = listOf(
        // 主：同库，2026-12-28 实测可用（0.76 s 200）
        "https://hhzyapi.com/",
        // 备用（同库，2026-12-28 实测可用）
        "https://api.guangsuapi.com/",
        // 原主域名：时好时坏（2026-12-27 HTTP 12 s 0 字节超时 / 12-28 恢复），降末位不删
        "https://api.apibdzy.com/",
        // 老域名：本机 TLS 握手失败，但部分网络/设备仍可连通，留作末位兜底
        "https://www.mdzyapi.com/",
    )

    override val modeTag: String = "Md"

    /** 顺延成功会并发改写它（搜索结果/详情请求可能同时在跑），加 @Volatile 保证可见性 */
    @Volatile
    override var baseUrl: String = getDefaultDomain()
}
