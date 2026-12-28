package com.lanlinju.animius.util

/**
 * 收藏页打开「有元数据 id 的收藏」时的解析范围（2.1.1 / 09 QA P1 修复）。
 *
 * 收藏身份 = 「源 + 作品锚点」：不同源各自一条、不跨源合并（用户规则），
 * 所以从收藏页点开一条 `Bf|m:<id>` 时**必须只在 Bf 内**按标题/锚点解析——
 * 若跨源解析到 Lz，`mode` 变成 Lz → 心形按 `Lz|m:<id>` 观察 → 不亮；再点心形会多写一条 `Lz|m:<id>`。
 *
 * 原源已停用（`selectable=false`，如旧的 Skr/Agedm 收藏）时返回 null：不跨源兜底，按失败展示。
 */
object FavouriteOpenScope {

    data class Scope(
        val preferred: SourceMode,
        val exclude: Set<SourceMode>,
    )

    /** 原源可选用 → 只留它（exclude 其余可选源）；原源已停用 → null */
    fun scopeFor(source: SourceMode): Scope? {
        if (!source.selectable) return null
        return Scope(
            preferred = source,
            exclude = SourceMode.entries.filter { it.selectable && it != source }.toSet(),
        )
    }
}
