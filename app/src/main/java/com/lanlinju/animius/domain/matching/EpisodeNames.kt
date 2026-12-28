package com.lanlinju.animius.domain.matching

/**
 * 集名序列规范化（2.1.1 / 11：TVBox 镜像体检脚本与 App 共用同一套规则，见共享 fixture）。
 *
 * 规则（任务卡 11 §8.4）：
 * - 规范化：去首尾空白、全角转半角、小写；
 * - 集号提取顺序：① `第N集/话/話` ② `EP N` / `E N` ③ 开头独立数字 N（含前导零）；
 * - 两侧都能提取 → 比较集号序列（必须从 1 开始连续、数量相等；连载中允许末尾少 1–2 集）；
 * - 一侧能提取另一侧不能 → 判不一致（拒绝）；
 * - 两侧都提不出 → 比较规范化整串列表逐项相等（连载中允许末尾少 1–2 集）。
 *
 * 纯函数，不依赖 Android。
 */
object EpisodeNames {

    /** 去首尾空白、全角转半角、小写 */
    fun normalize(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw.trim()) {
            val c = when {
                ch in '\uFF01'..'\uFF5E' -> (ch.code - 0xFEE0).toChar()
                ch == '\u3000' -> ' '
                else -> ch
            }
            sb.append(c)
        }
        return sb.toString().trim().lowercase()
    }

    private val chineseDigits = mapOf(
        '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9,
    )

    private val chineseEpisode = Regex("第\\s*([0-9一二三四五六七八九十]+)\\s*[集话話]")
    private val epEpisode = Regex("(?<![a-z])(?:ep|e)\\s*([0-9]+)")
    private val leadingNumber = Regex("^\\s*([0-9]+)(?![0-9])")

    /** 集号；提取不到返回 null */
    fun episodeNumber(raw: String): Int? {
        val s = normalize(raw)
        chineseEpisode.find(s)?.let { m ->
            parseNumber(m.groupValues[1])?.let { return it }
        }
        epEpisode.find(s)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { return it }
        }
        leadingNumber.find(s)?.let { m ->
            m.groupValues[1].toIntOrNull()?.let { return it }
        }
        return null
    }

    /**
     * 参照集名列表 [reference] 与候选集名列表 [candidate] 是否一致；
     * [ongoing] = 参照详情是连载中（`vod_remarks` 含 更新/连载/更新中 或 `vod_isend == 0`），
     * 只允许候选末尾少 1–2 集。
     */
    fun isSequenceConsistent(
        reference: List<String>,
        candidate: List<String>,
        ongoing: Boolean,
    ): Boolean {
        if (reference.isEmpty() || candidate.isEmpty()) return false
        val ref = reference.map(::normalize)
        val cand = candidate.map(::normalize)
        val refNums = ref.map(::episodeNumber)
        val candNums = cand.map(::episodeNumber)
        val refAllNum = refNums.all { it != null }
        val candAllNum = candNums.all { it != null }
        if (refAllNum && candAllNum) {
            val r = refNums.map { it!! }
            val c = candNums.map { it!! }
            if (!isConsecutiveFromOne(r) || !isConsecutiveFromOne(c)) return false
            val diff = r.size - c.size
            return if (ongoing) diff in 0..2 else diff == 0
        }
        if (refAllNum != candAllNum) return false
        // 两侧都提不出集号：比较规范化整串列表
        if (ref == cand) return true
        if (!ongoing) return false
        val diff = ref.size - cand.size
        return diff in 1..2 && cand == ref.take(cand.size)
    }

    /** 参照详情是否连载中：`vod_remarks` 含「更新/连载/更新中」或 `vod_isend == 0` */
    fun isOngoing(remarks: String?, isEnd: String?): Boolean {
        val r = remarks.orEmpty()
        if (r.contains("更新") || r.contains("连载")) return true
        return isEnd?.trim() == "0"
    }

    private fun isConsecutiveFromOne(nums: List<Int>): Boolean =
        nums.isNotEmpty() && nums.withIndex().all { (i, v) -> v == i + 1 }

    private fun parseNumber(raw: String): Int? {
        val normalized = raw.map { ch -> if (ch in '０'..'９') '0' + (ch - '０') else ch }.joinToString("")
        normalized.toIntOrNull()?.let { return it }
        val tenIndex = normalized.indexOf('十')
        if (tenIndex >= 0) {
            if (normalized.indexOf('十', tenIndex + 1) >= 0) return null
            val left = normalized.substring(0, tenIndex)
            val right = normalized.substring(tenIndex + 1)
            if (left.length > 1 || right.length > 1) return null
            val tens = if (left.isEmpty()) 1 else (chineseDigits[left[0]] ?: return null)
            val ones = if (right.isEmpty()) 0 else (chineseDigits[right[0]] ?: return null)
            return tens * 10 + ones
        }
        return if (normalized.length == 1) chineseDigits[normalized[0]] else null
    }
}
