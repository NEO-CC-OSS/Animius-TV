package com.lanlinju.animius.util

import android.content.SharedPreferences
import com.lanlinju.animius.application.AnimeApplication

/**
 * 详情选源的时间参数（2.1.1 / 07，用户已拍板）：
 * - 缓存快速路径等 5 s；
 * - 普通失败冷却 10 分钟、晚 1.5 s；风控 2 小时、晚 3 s；
 * - 缓存快速路径失败 10 分钟内不再 0 s 单独先试。
 *
 * 常量可调；单测可传入更短的值避免真等 5 s / 1.5 s。
 */
data class SourceSchedule(
    val cacheFastPathWaitMs: Long = 5_000L,
    val normalDelayMs: Long = 1_500L,
    val riskDelayMs: Long = 3_000L,
    val normalCooldownMs: Long = 10 * 60 * 1000L,
    val riskCooldownMs: Long = 2 * 60 * 60 * 1000L,
    val fastPathSkipMs: Long = 10 * 60 * 1000L,
)

/** 源级健康度（只影响排序与启动延迟，不剔除源） */
enum class SourceHealth { HEALTHY, NORMAL_COOLDOWN, RISK }

/**
 * 详情选源的源级健康记忆（2.1.1 / 07）。
 *
 * - 风控（403/429/验证码）：2 小时，晚 3 s；
 * - 普通失败（超时/网络/5xx/结构不符/缓存详情失效）：10 分钟，晚 1.5 s；
 * - 缓存快速路径失败：10 分钟内不再 0 s 单独先试（缓存源 5 s 未返回被其他源抢先，或快速失败）；
 * - 成功：清掉该源全部记忆。
 *
 * 风控时间戳与旧的 [SourceRiskMemory] 共用同一个 SharedPreferences key（`source_risk_at_<mode>`），
 * 所以换集路径（仍用 SourceRiskMemory）与详情选源看到的是同一份风控记忆。
 * 只影响排序与启动时机——所有候选仍然会被尝试。
 */
class SourceHealthStore internal constructor(
    val schedule: SourceSchedule = SourceSchedule(),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private data class Record(
        val riskAt: Long = 0L,
        val normalAt: Long = 0L,
        val fastPathAt: Long = 0L,
    )

    private val lock = Any()
    private val records = mutableMapOf<SourceMode, Record>()

    fun health(mode: SourceMode): SourceHealth {
        val record = record(mode)
        val now = clock()
        return when {
            SourceRiskMemory.isWithinWindow(record.riskAt, now, schedule.riskCooldownMs) ->
                SourceHealth.RISK

            SourceRiskMemory.isWithinWindow(record.normalAt, now, schedule.normalCooldownMs) ->
                SourceHealth.NORMAL_COOLDOWN

            else -> SourceHealth.HEALTHY
        }
    }

    /** 缓存快速路径是否被跳过（缓存源刚在 5 s 内没返回 / 快速失败） */
    fun isFastPathSkipped(mode: SourceMode): Boolean =
        SourceRiskMemory.isWithinWindow(record(mode).fastPathAt, clock(), schedule.fastPathSkipMs)

    /** 该源在详情选源里的启动延迟（健康 0、普通冷却 1.5 s、风控 3 s） */
    fun delayMs(mode: SourceMode): Long = when (health(mode)) {
        SourceHealth.HEALTHY -> 0L
        SourceHealth.NORMAL_COOLDOWN -> schedule.normalDelayMs
        SourceHealth.RISK -> schedule.riskDelayMs
    }

    fun markRisk(mode: SourceMode) = update(mode) { it.copy(riskAt = clock()) }

    fun markNormalFailure(mode: SourceMode) = update(mode) { it.copy(normalAt = clock()) }

    fun markFastPathFailure(mode: SourceMode) = update(mode) { it.copy(fastPathAt = clock()) }

    /** 成功：清掉该源的风控 / 普通冷却 / 快速路径跳过 */
    fun clear(mode: SourceMode) {
        synchronized(lock) {
            records[mode] = Record()
            val prefs = prefs() ?: return
            runCatching {
                prefs.edit()
                    .remove(KEY_RISK + mode.name)
                    .remove(KEY_NORMAL + mode.name)
                    .remove(KEY_FAST_PATH + mode.name)
                    .apply()
            }
        }
    }

    /**
     * 有 SharedPreferences 时**每次直接读 prefs，不走内存缓存**：换集/串行路径仍用 [SourceRiskMemory.mark]
     * 写同一批 `source_risk_at_<mode>` key，内存缓存会让同进程两条路径看到的风控记忆不一致
     * （2.1.1 / 07 QA 非阻塞项）。只有拿不到 prefs（JVM 单测）时才退回内存 map。
     */
    private fun record(mode: SourceMode): Record {
        val prefs = prefs()
        if (prefs != null) {
            return Record(
                riskAt = runCatching { prefs.getLong(KEY_RISK + mode.name, 0L) }.getOrDefault(0L),
                normalAt = runCatching { prefs.getLong(KEY_NORMAL + mode.name, 0L) }.getOrDefault(0L),
                fastPathAt = runCatching { prefs.getLong(KEY_FAST_PATH + mode.name, 0L) }.getOrDefault(0L),
            )
        }
        return synchronized(lock) { records[mode] ?: Record() }
    }

    private fun update(mode: SourceMode, transform: (Record) -> Record) {
        synchronized(lock) {
            val next = transform(record(mode))
            records[mode] = next
            val prefs = prefs() ?: return
            runCatching {
                prefs.edit()
                    .putLong(KEY_RISK + mode.name, next.riskAt)
                    .putLong(KEY_NORMAL + mode.name, next.normalAt)
                    .putLong(KEY_FAST_PATH + mode.name, next.fastPathAt)
                    .apply()
            }
        }
    }

    private fun prefs(): SharedPreferences? = runCatching {
        AnimeApplication.getInstance().preferences
    }.getOrNull()

    companion object {
        /** 与 [SourceRiskMemory] 共用同一个风控 key，避免两份风控记忆不一致 */
        private const val KEY_RISK = "source_risk_at_"
        private const val KEY_NORMAL = "source_health_normal_at_"
        private const val KEY_FAST_PATH = "source_health_fast_path_at_"
    }
}

/**
 * 详情选源候选排序（纯函数）：健康 → 普通冷却 → 风控；当前源健康时排最前；不剔除任何源。
 */
object SourceHealthOrder {
    fun order(
        modes: List<SourceMode>,
        healthOf: (SourceMode) -> SourceHealth,
        current: SourceMode? = null,
    ): List<SourceMode> {
        if (modes.size <= 1) return modes
        val healthy = modes.filter { healthOf(it) == SourceHealth.HEALTHY }
        val normal = modes.filter { healthOf(it) == SourceHealth.NORMAL_COOLDOWN }
        val risk = modes.filter { healthOf(it) == SourceHealth.RISK }
        val head = if (current != null && current in healthy) {
            listOf(current) + healthy.filterNot { it == current }
        } else {
            healthy
        }
        return head + normal + risk
    }
}
