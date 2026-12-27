package com.lanlinju.animius.util

/** 带结构化风控标志的异常（403/429 站点主动拒绝；源层设置，文本判定兜底） */
interface RiskControlFlag {
    val riskControl: Boolean
}

/**
 * 一次源失败的分类（2.1.1 / 07）：决定要不要记冷却、主要错误怎么选。
 *
 * - 风控（403/429/验证码）→ 源级冷却 2 小时、晚 3 s；
 * - 普通失败（超时/网络/5xx/结构不符/缓存详情失效）→ 源级冷却 10 分钟、晚 1.5 s；
 * - 业务失败（搜索无匹配/详情无剧集/没有第 N 集/标题为空）→ 不记冷却；
 * - 不计入（总预算耗尽、被取消等）→ 不记冷却。
 */
enum class SourceFailureKind {
    RISK,
    NORMAL,
    BUSINESS,
    NONE;

    companion object {
        private val NONE_WORDS = listOf("总预算耗尽")

        /** 业务性「站里没有」的失败原因：不记冷却（否则冷门番会把源打进冷却） */
        private val BUSINESS_WORDS = listOf(
            "搜索无匹配",
            "详情无剧集",
            "没有匹配条目",
            "没有第",
            "标题为空",
            "杂项条目",
            "详情标题不符",
            "详情为空",
            "详情标题为空",
            "日文原名不再发送",
            "候选不可信",
        )

        fun classify(reason: String?): SourceFailureKind {
            val text = reason?.trim().orEmpty()
            if (text.isEmpty()) return NORMAL
            if (SourceRiskSignal.isRiskControl(text)) return RISK
            if (NONE_WORDS.any { it in text }) return NONE
            if (BUSINESS_WORDS.any { it in text }) return BUSINESS
            return NORMAL
        }

        /** 异常优先看结构化风控标志，再退回文本分类 */
        fun classify(error: Throwable?): SourceFailureKind {
            if (error == null) return NONE
            if (SourceRiskSignal.isRiskControlError(error)) return RISK
            return classify(error.message)
        }
    }
}
