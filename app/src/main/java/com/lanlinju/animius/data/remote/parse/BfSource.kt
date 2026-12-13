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
 * 旧域名不再保留：超时类失败不会触发顺延，留在候选里只会把一次搜索耗满 10 s 预算。
 */
object BfSource : CmsSource() {

    override val CANDIDATE_DOMAINS: List<String> = listOf(
        "https://api.guangsuapi.com/",
        // 备用（同库，2026-12-13 实测可用）
        "https://api.apibdzy.com/",
        // 老域名：本机 DNS 污染不可达，但部分网络/设备仍可连通，留作末位兜底
        "https://bfzyapi.com/",
    )

    override val modeTag: String = "Bf"

    /** 顺延成功会并发改写它（搜索结果/详情请求可能同时在跑），加 @Volatile 保证可见性 */
    @Volatile
    override var baseUrl: String = getDefaultDomain()
}
