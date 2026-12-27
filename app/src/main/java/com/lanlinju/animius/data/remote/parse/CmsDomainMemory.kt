package com.lanlinju.animius.data.remote.parse

import java.util.concurrent.ConcurrentHashMap

/**
 * 采集源「上次成功域名」的短期提示 + 地址级失败冷却（2.1.1 / 06、07）。
 *
 * - 上次成功域名：5 分钟短期提示，只影响候选排序；
 * - 地址级冷却（2.1.1 / 07）：某地址 403/429/验证码 → 10 分钟、晚 3 s；普通失败（超时/网络/5xx/
 *   结构不符）→ 2 分钟、晚 1.5 s。**只影响排序与启动延迟，不剔除地址**；
 * - 同源一个地址 403、另一个地址成功 → 只记那个坏地址，不把整个源记成风控；
 * - 成功会清掉该地址的失败记忆并更新上次成功域名。
 * - 两份记忆互相独立：清「上次成功」提示（[clearPreferred] / [invalidateIf]）**绝不动地址级冷却**，
 *   地址级失败只由该地址重新成功（[remember] / [clearFailure]）或到期清除。
 *
 * 线程安全，可被并发请求同时读写。每次请求在开始时取候选快照，请求过程只认本次实际成功域名。
 */
internal class CmsDomainMemory(
    private val ttlMs: Long = SUCCESS_TTL_MS,
    private val now: () -> Long = System::currentTimeMillis,
    private val normalCooldownMs: Long = ADDRESS_NORMAL_COOLDOWN_MS,
    private val riskCooldownMs: Long = ADDRESS_RISK_COOLDOWN_MS,
) {

    enum class AddressHealth { HEALTHY, NORMAL_COOLDOWN, RISK }

    private data class Entry(val domain: String, val atMs: Long)

    private data class Failure(val atMs: Long, val risk: Boolean)

    @Volatile
    private var entry: Entry? = null

    private val failures = ConcurrentHashMap<String, Failure>()

    /** 记住本次成功的域名（同时清掉它的地址级失败记忆） */
    fun remember(domain: String) {
        val normalized = CmsDomainPolicy.canonical(domain)
        if (normalized.isEmpty()) return
        entry = Entry(normalized, now())
        failures.remove(normalized)
    }

    /** 未过期的上次成功域名；过期自动清掉返回 null */
    fun preferred(): String? {
        val current = entry ?: return null
        val age = now() - current.atMs
        if (age < 0 || age >= ttlMs) {
            clearPreferred()
            return null
        }
        return current.domain
    }

    /**
     * 本次失败的域名若是「上次成功」提示则清掉它（不误伤并发请求刚写入的新成功域名）。
     * **只清提示，不动地址级失败冷却**（2.1.1 / 07 QA 复审 P1：以前这里连 failures 一起清，
     * 「上次成功的地址一旦 403」刚记上的地址冷却立刻被抹掉）。
     */
    fun invalidateIf(domain: String) {
        val normalized = CmsDomainPolicy.canonical(domain)
        if (entry?.domain == normalized) clearPreferred()
    }

    /**
     * 某个地址本次失败的统一入口：记该地址的地址级冷却 + 清掉它的「上次成功」提示。
     * 冷却与提示是两份独立记忆——清提示不会把刚记的冷却清掉。
     */
    fun onAddressFailure(domain: String, risk: Boolean) {
        markFailure(domain, risk)
        invalidateIf(domain)
    }

    /** 记一次地址级失败（risk=true 是 403/429/验证码，否则普通失败） */
    fun markFailure(domain: String, risk: Boolean) {
        val normalized = CmsDomainPolicy.canonical(domain)
        if (normalized.isNotEmpty()) failures[normalized] = Failure(now(), risk)
    }

    fun clearFailure(domain: String) {
        failures.remove(CmsDomainPolicy.canonical(domain))
    }

    /** 该地址当前的冷却状态（过期自动失效） */
    fun healthOf(domain: String): AddressHealth {
        val normalized = CmsDomainPolicy.canonical(domain)
        val failure = failures[normalized] ?: return AddressHealth.HEALTHY
        val age = now() - failure.atMs
        val window = if (failure.risk) riskCooldownMs else normalCooldownMs
        if (age < 0 || age >= window) {
            failures.remove(normalized, failure)
            return AddressHealth.HEALTHY
        }
        return if (failure.risk) AddressHealth.RISK else AddressHealth.NORMAL_COOLDOWN
    }

    /** 该地址在本次请求里的启动延迟：普通冷却 1.5 s、风控 3 s，健康 0 */
    fun delayMs(domain: String): Long = when (healthOf(domain)) {
        AddressHealth.HEALTHY -> 0L
        AddressHealth.NORMAL_COOLDOWN -> NORMAL_DELAY_MS
        AddressHealth.RISK -> RISK_DELAY_MS
    }

    /** 候选排序：健康地址在前（保持原顺序），普通冷却居中，风控最后；不剔除任何地址 */
    fun orderCandidates(candidates: List<String>): List<String> {
        val distinct = candidates.map { CmsDomainPolicy.canonical(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        val healthy = distinct.filter { healthOf(it) == AddressHealth.HEALTHY }
        val normal = distinct.filter { healthOf(it) == AddressHealth.NORMAL_COOLDOWN }
        val risk = distinct.filter { healthOf(it) == AddressHealth.RISK }
        return healthy + normal + risk
    }

    /** 只清「上次成功」提示，地址级冷却保留（冷却只由该地址成功或到期清除） */
    fun clearPreferred() {
        entry = null
    }

    companion object {
        /** 短期提示有效期：5 分钟（任务卡建议 5–10 分钟，常量可调） */
        const val SUCCESS_TTL_MS = 5 * 60 * 1000L

        /** 地址级普通失败冷却：1–2 分钟（取 2 分钟） */
        const val ADDRESS_NORMAL_COOLDOWN_MS = 2 * 60 * 1000L

        /** 地址级风控冷却：10 分钟 */
        const val ADDRESS_RISK_COOLDOWN_MS = 10 * 60 * 1000L

        const val NORMAL_DELAY_MS = 1_500L
        const val RISK_DELAY_MS = 3_000L
    }
}
