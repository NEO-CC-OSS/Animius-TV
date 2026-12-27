package com.lanlinju.animius.parse

import com.lanlinju.animius.data.remote.parse.CmsResponseValidator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集源域名成功判定（2.1.1 / 06）：不能只看 `{` 开头。
 */
class CmsResponseValidatorTest {

    @Test
    fun `search accepts legal empty list as no match not domain failure`() {
        assertTrue(CmsResponseValidator.isSearchResponse("""{"code":1,"list":[]}"""))
        assertTrue(
            CmsResponseValidator.isSearchResponse(
                """{"list":[{"vod_id":1,"vod_name":"番"}]}""",
            ),
        )
    }

    @Test
    fun `search rejects non json or missing list`() {
        assertFalse(CmsResponseValidator.isSearchResponse("<html>challenge</html>"))
        assertFalse(CmsResponseValidator.isSearchResponse("""{"code":1}"""))
        assertFalse(CmsResponseValidator.isSearchResponse("""{"list":{}}"""))
        assertFalse(CmsResponseValidator.isSearchResponse(""))
    }

    @Test
    fun `detail requires non empty list with object`() {
        assertTrue(
            CmsResponseValidator.isDetailResponse(
                """{"list":[{"vod_id":1,"vod_name":"战车椅子"}]}""",
            ),
        )
        assertFalse(CmsResponseValidator.isDetailResponse("""{"list":[]}"""))
        assertFalse(CmsResponseValidator.isDetailResponse("""{"list":[{}]}"""))
        assertFalse(CmsResponseValidator.isDetailResponse("""{"list":[{"vod_name":"   "}]}"""))
        assertFalse(CmsResponseValidator.isDetailResponse("""{"list":[123]}"""))
        assertFalse(CmsResponseValidator.isDetailResponse("<html>challenge</html>"))
    }
}
