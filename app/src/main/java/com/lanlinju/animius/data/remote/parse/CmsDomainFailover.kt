package com.lanlinju.animius.data.remote.parse

import com.lanlinju.animius.util.RiskControlFlag
import com.lanlinju.animius.util.SourceErrorPriority
import com.lanlinju.animius.util.SourceRiskSignal
import com.lanlinju.animius.util.log
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 采集源所有候选域名都失败。消息第一句是给用户看的人话，括号里留诊断（试过哪些域名/主要错误），
 * 不让裸异常直接冒到 UI。`riskControl` 是结构化风控标志（任一路由 403/429/验证码触发时为 true）。
 */
internal class CmsDomainException(
    message: String,
    cause: Throwable? = null,
    override val riskControl: Boolean = false,
) : IllegalStateException(message, cause), RiskControlFlag

/** 源站返回了 HTTP 状态码（403/429 带结构化风控标志，其余 2xx 之外的为普通失败） */
internal class CmsHttpStatusException(
    val status: Int,
    message: String,
) : IllegalStateException(message), RiskControlFlag {
    override val riskControl: Boolean get() = status == 403 || status == 429
}

/**
 * 采集源域名顺延（2.1.1 / 06 改造，07 加地址级冷却）。
 *
 * 规则：
 * - **同一请求内所有候选都有机会**：首选立即发，其余候选稍后（默认 [secondaryStaggerMs]）并发接上；
 *   谁先返回通过 [accept] 的响应谁胜出，其余请求取消。不再有「最多 3 个」上限；
 * - 地址级冷却（2.1.1 / 07）：调用方用 [delayFor] 给普通冷却地址 1.5 s、风控地址 3 s 的启动延迟；
 *   排序也由调用方按 [CmsDomainMemory.orderCandidates] 排好；**仍全试不剔除**；
 * - 任一失败（连接超时/DNS/重置/挑战页/非 JSON/结构不符/读超时）都算该域名失败，继续等其他候选；
 *   每个失败地址通过 [onDomainFailure] 回调（调用方记地址级冷却，不记源级）；
 * - 首批候选全挂后给一次「二次机会」[onExhausted]（用于按需拉远程域名清单）；
 * - 成功即返回实际成功域名与响应体；**不改任何共享 baseUrl**，由调用方按本次结果拼地址；
 * - 全失败抛 [CmsDomainException]，消息带「已尝试哪些域名」+「主要错误」（优先级：风控 > 结构 >
 *   5xx > 网络/超时 > 其他，同优先级取最后）；`riskControl` = 是否有候选是风控失败。
 *
 * 不变量：**除了 [CancellationException]，本类只会抛 [CmsDomainException]**。
 * `onExhausted`（拉清单）里的任何异常都在内部兜住，按「没拿到额外候选」处理。
 */
internal class CmsDomainFailover(
    private val modeTag: String,
    /** 二次机会（远程清单）最多再试几个；首轮所有候选不受此限制 */
    private val maxFallbackCandidates: Int = Int.MAX_VALUE,
    private val log: (String) -> Unit = { it.log("BehaviorTrace") },
    /** 首选之后其余候选并发接上的延迟；首选在这段时间内成功就不发其他请求 */
    private val secondaryStaggerMs: Long = SECONDARY_STAGGER_MS,
) {

    data class Outcome(
        val body: String,
        val domain: String,
        val tried: List<String>,
    )

    private data class Attempt(
        val domain: String,
        val body: String?,
        val error: Throwable?,
        val elapsedMs: Long,
    )

    /**
     * @param domains 候选域名（调用方已按优先级排好）
     * @param fetch 对某个域名发一次请求，返回响应体
     * @param accept 响应体是否可用（搜索/详情的结构判定，见 [CmsResponseValidator]）
     * @param onExhausted 首批全挂后的二次机会；返回额外候选（已试过的会被过滤掉）
     * @param onTry 真正开始请求某候选时回调（供外层超时文案记录已尝试域名）
     * @param delayFor 每个候选的启动延迟（按 index/domain；默认首个 0、其余 [secondaryStaggerMs]）
     * @param onDomainFailure 某个候选失败时回调（domain + error + 是否风控），供调用方记地址级冷却
     */
    suspend fun fetch(
        domains: List<String>,
        fetch: suspend (domain: String) -> String,
        accept: (String) -> Boolean = CmsDomainPolicy::looksLikeJsonObject,
        onExhausted: suspend (tried: Set<String>) -> List<String> = { emptyList() },
        onTry: (String) -> Unit = {},
        delayFor: (index: Int, domain: String) -> Long = { index, _ ->
            if (index == 0) 0L else secondaryStaggerMs
        },
        onDomainFailure: (domain: String, error: Throwable, risk: Boolean) -> Unit = { _, _, _ -> },
    ): Outcome {
        val tried = Collections.synchronizedSet(LinkedHashSet<String>())
        val allFailures = Collections.synchronizedList(mutableListOf<Throwable>())

        fun snapshotTried(): List<String> = synchronized(tried) { tried.toList() }

        suspend fun attempt(candidates: List<String>, limit: Int, indexOffset: Int = 0): Outcome? {
            val already = snapshotTried().toSet()
            val unique = candidates
                .map { CmsDomainPolicy.canonical(it) }
                .filter { it.isNotEmpty() && it !in already }
                .distinct()
            val batch = if (limit >= unique.size) unique else unique.take(limit)
            if (batch.isEmpty()) return null
            val success = attemptConcurrent(
                batch = batch,
                fetch = fetch,
                accept = accept,
                record = { domain ->
                    tried.add(domain)
                    onTry(domain)
                },
                onFailure = { domain, error ->
                    allFailures += error
                    onDomainFailure(domain, error, SourceRiskSignal.isRiskControlError(error))
                },
                delayFor = delayFor,
                indexOffset = indexOffset,
            )
            return success?.let { Outcome(it.body.orEmpty(), it.domain, snapshotTried()) }
        }

        attempt(domains, Int.MAX_VALUE)?.let { return it }

        // 二次机会（拉远程清单）不许把异常漏出去：它只是增益，失败就当没拿到候选
        val extra = try {
            val triedSet = snapshotTried().toSet()
            onExhausted(triedSet)
                .map { CmsDomainPolicy.canonical(it) }
                .filter { it.isNotEmpty() && it !in triedSet }
                .distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            (
                "CMS domain fallback mode=$modeTag onExhausted crashed: " +
                    "${e.javaClass.simpleName}: ${e.message.orEmpty().take(80)}"
                ).log("BehaviorTrace")
            emptyList()
        }
        if (extra.isNotEmpty()) {
            // 2.1.1 / 11（QA must-fix）：额外批次的 index 从 1 起，不能给 index=0 无条件 0 延迟——
            // 一个刚被 403/超时冷却的白名单域名，作为额外批次第一个也会按 07 延迟（普通 1.5 s / 风控 3 s）。
            attempt(extra, maxFallbackCandidates, indexOffset = 1)?.let { return it }
        }

        val snapshot = synchronized(allFailures) { allFailures.toList() }
        val primary = SourceErrorPriority.pick(snapshot)
        throw CmsDomainException(
            message = failureMessage(snapshotTried(), primary),
            cause = primary,
            riskControl = snapshot.any { SourceRiskSignal.isRiskControlError(it) },
        )
    }

    /**
     * 并发探测一批候选：按 [delayFor] 各自延迟启动；第一个通过 [accept] 的响应胜出，取消其余在飞的请求。
     */
    private suspend fun attemptConcurrent(
        batch: List<String>,
        fetch: suspend (domain: String) -> String,
        accept: (String) -> Boolean,
        record: (String) -> Unit,
        onFailure: (domain: String, error: Throwable) -> Unit,
        delayFor: (index: Int, domain: String) -> Long,
        indexOffset: Int = 0,
    ): Attempt? = coroutineScope {
        val results = Channel<Attempt>(Channel.UNLIMITED)
        val jobs = batch.mapIndexed { index, domain ->
            launch(Dispatchers.IO) {
                val delayMs = delayFor(indexOffset + index, domain)
                if (delayMs > 0) delay(delayMs)
                record(domain)
                val startedAt = System.currentTimeMillis()
                try {
                    val body = fetch(domain)
                    if (!accept(body)) {
                        throw IllegalStateException(
                            "$modeTag：返回非 JSON 或结构不符（疑似站点改版）",
                        )
                    }
                    results.trySend(
                        Attempt(domain, body, null, System.currentTimeMillis() - startedAt)
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    results.trySend(
                        Attempt(domain, null, e, System.currentTimeMillis() - startedAt)
                    )
                }
            }
        }

        var success: Attempt? = null
        var received = 0
        while (received < jobs.size) {
            val attempt = results.receive()
            received++
            val error = attempt.error
            if (error == null) {
                log(
                    "CMS domain ok mode=$modeTag ok=${attempt.domain} ms=${attempt.elapsedMs}",
                )
                success = attempt
                break
            }
            onFailure(attempt.domain, error)
            log(
                "CMS domain fail mode=$modeTag domain=${attempt.domain} ms=${attempt.elapsedMs} " +
                    "err=${error.javaClass.simpleName}: ${error.message.orEmpty().take(80)}",
            )
        }
        if (success != null) {
            // 成功前已经返回的失败也要回调（同源一个地址 403、另一个地址成功 → 只记那个坏地址）
            while (true) {
                val extra = results.tryReceive().getOrNull() ?: break
                if (extra.error != null) onFailure(extra.domain, extra.error)
            }
        }
        jobs.forEach { it.cancel() }
        success
    }

    private fun failureMessage(tried: List<String>, primary: Throwable?): String {
        val hosts = tried.joinToString("、") { it.substringAfter("://").trimEnd('/') }
            .ifEmpty { "-" }
        val main = primary?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(80)}" }
        val detail = if (main.isNullOrBlank()) "已尝试 $hosts" else "已尝试 $hosts；主要错误 $main"
        return "$USER_MESSAGE（$detail）"
    }

    companion object {
        /** 用户可见文案：第一句必须是人话，别把裸异常抛给 UI */
        const val USER_MESSAGE = "播放源域名可能已失效，可在设置里修改域名"

        /** 首选发出后多久让其余候选并发接上（毫秒） */
        const val SECONDARY_STAGGER_MS = 500L
    }
}
