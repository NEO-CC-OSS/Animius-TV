package com.lanlinju.animius.data.remote.parse

import com.lanlinju.animius.util.log
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 采集源所有候选域名都失败。消息第一句是给用户看的人话，括号里留诊断（试过哪些域名/最后错误），
 * 不让裸异常直接冒到 UI。
 */
internal class CmsDomainException(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/**
 * 采集源域名顺延（2.1.1 / 06 改造）。
 *
 * 规则：
 * - **同一请求内所有候选都有机会**：首选立即发，其余候选稍后（[secondaryStaggerMs]）
 *   并发接上；谁先返回通过 [accept] 的响应谁胜出，其余请求取消。不再有「最多 3 个」上限；
 * - 任一失败（连接超时/DNS/重置/挑战页/非 JSON/结构不符/读超时）都算该域名失败，
 *   继续等其他候选；总耗时由调用方 10 s 预算封顶；
 * - 首批候选全挂后给一次「二次机会」[onExhausted]（用于按需拉远程域名清单）；
 * - 成功即返回实际成功域名与响应体；**不改任何共享 baseUrl**，由调用方按本次结果拼地址；
 * - 全失败抛 [CmsDomainException]，消息里带「已尝试哪些域名」。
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
     */
    suspend fun fetch(
        domains: List<String>,
        fetch: suspend (domain: String) -> String,
        accept: (String) -> Boolean = CmsDomainPolicy::looksLikeJsonObject,
        onExhausted: suspend (tried: Set<String>) -> List<String> = { emptyList() },
        onTry: (String) -> Unit = {},
    ): Outcome {
        val tried = Collections.synchronizedSet(LinkedHashSet<String>())
        var lastError: Throwable? = null

        fun snapshotTried(): List<String> = synchronized(tried) { tried.toList() }

        suspend fun attempt(candidates: List<String>, limit: Int): Outcome? {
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
                onFailure = { error -> lastError = error },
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
            attempt(extra, maxFallbackCandidates)?.let { return it }
        }

        throw CmsDomainException(failureMessage(snapshotTried(), lastError), lastError)
    }

    /**
     * 并发探测一批候选：第 0 个立即发，其余延迟 [secondaryStaggerMs] 后并发；
     * 第一个通过 [accept] 的响应胜出，取消其余在飞的请求。
     */
    private suspend fun attemptConcurrent(
        batch: List<String>,
        fetch: suspend (String) -> String,
        accept: (String) -> Boolean,
        record: (String) -> Unit,
        onFailure: (Throwable) -> Unit,
    ): Attempt? = coroutineScope {
        val results = Channel<Attempt>(Channel.UNLIMITED)
        val jobs = batch.mapIndexed { index, domain ->
            launch(Dispatchers.IO) {
                if (index > 0 && secondaryStaggerMs > 0) delay(secondaryStaggerMs)
                record(domain)
                val startedAt = System.currentTimeMillis()
                try {
                    val body = fetch(domain)
                    if (!accept(body)) {
                        throw IllegalStateException(
                            "$modeTag：返回非 JSON 或结构不符（疑似挑战页/验证码/403 或站点改版）",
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
            onFailure(error)
            log(
                "CMS domain fail mode=$modeTag domain=${attempt.domain} ms=${attempt.elapsedMs} " +
                    "err=${error.javaClass.simpleName}: ${error.message.orEmpty().take(80)}",
            )
        }
        jobs.forEach { it.cancel() }
        success
    }

    private fun failureMessage(tried: List<String>, cause: Throwable?): String {
        val hosts = tried.joinToString("、") { it.substringAfter("://").trimEnd('/') }
            .ifEmpty { "-" }
        val last = cause?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(80)}" }
        val detail = if (last.isNullOrBlank()) "已尝试 $hosts" else "已尝试 $hosts；最后错误 $last"
        return "$USER_MESSAGE（$detail）"
    }

    companion object {
        /** 用户可见文案：第一句必须是人话，别把裸异常抛给 UI */
        const val USER_MESSAGE = "播放源域名可能已失效，可在设置里修改域名"

        /** 首选发出后多久让其余候选并发接上（毫秒） */
        const val SECONDARY_STAGGER_MS = 500L
    }
}
