package com.lanlinju.animius.data.remote.parse

import com.lanlinju.animius.util.getDefaultDomain

/**
 * 量子采集源（苹果CMS JSON）。
 *
 * 2026-10-22 实测：35 部样本合并命中 24/35、主干名补救 26/35（74%），明文直链 24/24、
 * 平均 344 ms、动漫库存 2061；与暴风/魔都共用同一套上游资源库（量子是超集）。
 *
 * 2026-12-13：原 `cj.lziapi.com` 已失联（DNS 解析到 Facebook IP，连接超时），
 * 改用同库的豪华资源 `hhzyapi.com`（全站 11.9 万条，搜索/详情/明文 m3u8 实测可用）。
 */
object LzSource : CmsSource() {

    override val CANDIDATE_DOMAINS: List<String> = listOf(
        "https://hhzyapi.com/",
        // 备用（同库，2026-12-13 实测可用）
        "https://api.guangsuapi.com/",
        // 老域名：本机 DNS 污染不可达，但部分网络/设备仍可连通，留作末位兜底
        "https://cj.lziapi.com/",
    )

    override val modeTag: String = "Lz"

    /** 顺延成功会并发改写它（搜索结果/详情请求可能同时在跑），加 @Volatile 保证可见性 */
    @Volatile
    override var baseUrl: String = getDefaultDomain()
}
