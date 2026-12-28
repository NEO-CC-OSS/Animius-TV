package com.lanlinju.animius.matching

import com.lanlinju.animius.domain.matching.EpisodeNames
import com.lanlinju.animius.domain.matching.TitleMatcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 2.1.1 / 11：体检脚本（Python）与 App（Kotlin）共用的匹配测试向量。
 * 向量文件 `app/src/test/resources/matching_vectors.json`，Python 侧由
 * `tools/tvbox_pool_audit.py --self-check` 读同一份文件；两边必须都通过。
 */
class MatchingVectorsTest {

    private fun resource(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/$name")) { "missing resource $name" }
            .bufferedReader().readText()

    private val root: JsonObject = Json.parseToJsonElement(resource("matching_vectors.json")).jsonObject

    private fun obj(v: kotlinx.serialization.json.JsonElement): JsonObject = v.jsonObject
    private fun str(o: JsonObject, key: String): String = o[key]!!.jsonPrimitive.content
    private fun bool(o: JsonObject, key: String): Boolean = o[key]!!.jsonPrimitive.content.toBoolean()

    @Test
    fun `title and season vectors agree with TitleMatcher`() {
        val vectors = root["title_season"]!!.jsonArray
        vectors.forEach { v ->
            val o = obj(v)
            val target = str(o, "target")
            val candidate = str(o, "candidate")
            val accept = bool(o, "accept")
            assertEquals(
                "isTrustworthy(target=$target, candidate=$candidate)",
                accept,
                TitleMatcher.isTrustworthy(target, candidate),
            )
        }
    }

    @Test
    fun `junk vectors agree with TitleMatcher`() {
        val vectors = root["junk"]!!.jsonArray
        vectors.forEach { v ->
            val o = obj(v)
            val target = str(o, "target")
            val candidate = str(o, "candidate")
            val accept = bool(o, "accept")
            assertEquals(
                "isJunkCandidate(target=$target, candidate=$candidate) 应返回 ${!accept}",
                !accept,
                TitleMatcher.isJunkCandidate(target, candidate),
            )
        }
    }

    @Test
    fun `episode name vectors agree with EpisodeNames`() {
        val vectors = root["episode_names"]!!.jsonArray
        vectors.forEach { v ->
            val o = obj(v)
            val name = str(o, "name")
            val reference = o["reference"]!!.jsonArray.map { it.jsonPrimitive.content }
            val candidate = o["candidate"]!!.jsonArray.map { it.jsonPrimitive.content }
            val ongoing = bool(o, "ongoing")
            val accept = bool(o, "accept")
            assertEquals(
                "episode_names[$name]",
                accept,
                EpisodeNames.isSequenceConsistent(reference, candidate, ongoing),
            )
        }
    }
}
