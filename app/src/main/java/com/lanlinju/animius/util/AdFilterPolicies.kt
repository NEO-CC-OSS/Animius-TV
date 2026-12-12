package com.lanlinju.animius.util

import com.lanlinju.hlsfilter.AdFilterPolicy

/**
 * 按源站选 m3u8 去广告策略。源身份由调用方显式传入（播放页的当前源、
 * 下载任务的源），不靠 playlist 域名反推——正片 CDN 域名本身大量轮换，
 * 域名判据不可靠。
 *
 * 当前各源统一：强信号开、启发式按设置（默认关）。依据 2026-12-12 五源
 * 真实 playlist 样本：Lz 广告组带 `# ppvod-ad-injected v1` 注释、
 * Bf 走 `/video/adjump/` 路径、Md 同一广告组逐字重复，均被强信号覆盖；
 * Silisili 所测两集无广告；Agedm 无样本，强信号只认明确标记且有保险丝兜底。
 * 公开规则里的指纹时长（6.433333 等）未经当前样本验证，暂不作种子，
 * 避免误杀；源站改版后在此按源调整。
 */
fun adFilterPolicyFor(
    mode: SourceMode?,
    enabled: Boolean,
    heuristicEnabled: Boolean,
): AdFilterPolicy {
    if (!enabled) return AdFilterPolicy(enabled = false)
    return when (mode) {
        SourceMode.Lz, SourceMode.Bf, SourceMode.Md,
        SourceMode.Silisili, SourceMode.Agedm,
        SourceMode.Skr, SourceMode.Girigiri, SourceMode.Gugufan, SourceMode.Jzacg,
        null -> AdFilterPolicy(
            enabled = true,
            strongEnabled = true,
            heuristicEnabled = heuristicEnabled,
        )
    }
}
