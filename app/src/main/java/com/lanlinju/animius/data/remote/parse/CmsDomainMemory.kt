package com.lanlinju.animius.data.remote.parse

/**
 * 采集源「上次成功域名」的短期记忆（2.1.1 / 06）。
 *
 * 只影响本次候选排序（优先提示），不影响正确性：过期后自动失效、重新轮全部候选；
 * 失败时由调用方 [invalidateIf] 立即降级/清除。线程安全，可被并发请求同时读写。
 *
 * 注意：它不再是「当前域名」的唯一真相——每次请求在开始时取候选快照，
 * 请求过程与结果地址都只认自己这次实际成功的域名。
 */
internal class CmsDomainMemory(
    private val ttlMs: Long = SUCCESS_TTL_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {

    private data class Entry(val domain: String, val atMs: Long)

    @Volatile
    private var entry: Entry? = null

    /** 记住本次成功的域名 */
    fun remember(domain: String) {
        val normalized = CmsDomainPolicy.canonical(domain)
        if (normalized.isNotEmpty()) entry = Entry(normalized, now())
    }

    /** 未过期的上次成功域名；过期自动清掉返回 null */
    fun preferred(): String? {
        val current = entry ?: return null
        val age = now() - current.atMs
        if (age < 0 || age >= ttlMs) {
            clear()
            return null
        }
        return current.domain
    }

    /** 本次失败的域名若是当前记忆则清除（不误伤并发请求刚写入的新成功域名） */
    fun invalidateIf(domain: String) {
        val normalized = CmsDomainPolicy.canonical(domain)
        if (entry?.domain == normalized) clear()
    }

    fun clear() {
        entry = null
    }

    companion object {
        /** 短期提示有效期：5 分钟（任务卡建议 5–10 分钟，常量可调） */
        const val SUCCESS_TTL_MS = 5 * 60 * 1000L
    }
}
