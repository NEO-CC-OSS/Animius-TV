package com.lanlinju.animius.database_test

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lanlinju.animius.data.local.database.MIGRATION_3_4
import com.lanlinju.animius.util.SourceMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Room 3→4 收藏表迁移（2.1.1 / 06）：在真实 SQLite 上跑 MIGRATION_3_4，
 * 验证旧 detail_url 回填规范身份、同一身份 A/B 两条合并、不同番不合并、新唯一索引生效。
 *
 * 不依赖 room-testing（任务卡要求不新增依赖）；用公开的 SupportSQLiteOpenHelper
 * 以 version 3 建一个旧库（表结构与 app/schemas 的 3.json 一致），再调用迁移。
 */
@RunWith(AndroidJUnit4::class)
class FavouriteMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val opened = mutableListOf<Pair<String, SupportSQLiteDatabase>>()

    @After
    fun cleanup() {
        opened.forEach { (name, db) ->
            runCatching { db.close() }
            context.deleteDatabase(name)
        }
        opened.clear()
    }

    private fun openLegacyDb(name: String): SupportSQLiteDatabase {
        context.deleteDatabase(name)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `favourite_table` (" +
                                "`favourite_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                                "`title` TEXT NOT NULL, `detail_url` TEXT NOT NULL, " +
                                "`img_url` TEXT NOT NULL, `source` TEXT NOT NULL, " +
                                "`created_at` INTEGER NOT NULL)"
                        )
                        db.execSQL(
                            "CREATE UNIQUE INDEX IF NOT EXISTS `index_favourite_table_detail_url` " +
                                "ON `favourite_table` (`detail_url`)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                        // 旧库 onCreate 只建 v3；测试不通过 helper 升级
                    }
                })
                .build()
        )
        val db = helper.writableDatabase
        opened += name to db
        return db
    }

    @Test
    fun migrate3to4_backfillsIdentityAndMergesSameAnime() {
        val db = openLegacyDb("favourite_migration_merge.db")
        val urlA = "https://a.example.com/api.php/provide/vod/?ac=detail&ids=123"
        val urlB = "https://b.example.com/api.php/provide/vod/?ac=detail&ids=123"
        val urlOther = "https://a.example.com/api.php/provide/vod/?ac=detail&ids=456"
        db.execSQL(
            "INSERT INTO favourite_table (favourite_id, title, detail_url, img_url, source, created_at) " +
                "VALUES (1, '旧标题', ?, 'old-img', ?, 100)",
            arrayOf(urlA, SourceMode.Lz.name),
        )
        db.execSQL(
            "INSERT INTO favourite_table (favourite_id, title, detail_url, img_url, source, created_at) " +
                "VALUES (2, '新标题', ?, 'new-img', ?, 200)",
            arrayOf(urlB, SourceMode.Lz.name),
        )
        db.execSQL(
            "INSERT INTO favourite_table (favourite_id, title, detail_url, img_url, source, created_at) " +
                "VALUES (3, '另一部', ?, 'other-img', ?, 150)",
            arrayOf(urlOther, SourceMode.Lz.name),
        )

        MIGRATION_3_4.migrate(db)

        val rows = mutableListOf<List<String>>()
        db.query(
            "SELECT favourite_id, title, detail_url, img_url, source, created_at, canonical_key " +
                "FROM favourite_table ORDER BY favourite_id"
        ).use { c ->
            while (c.moveToNext()) {
                rows += listOf(
                    c.getLong(0).toString(),
                    c.getString(1),
                    c.getString(2),
                    c.getString(3),
                    c.getString(4),
                    c.getLong(5).toString(),
                    c.getString(6),
                )
            }
        }

        // A/B 合并成一条（id=1 保留、最早时间 100、展示字段取最新一条）；另一部保留
        assertEquals(2, rows.size)
        val merged = rows.first { it[6] == "Lz:ids:123" }
        assertEquals("1", merged[0])
        assertEquals("新标题", merged[1])
        assertEquals(urlB, merged[2])
        assertEquals("new-img", merged[3])
        assertEquals("100", merged[5])
        assertNotNull(rows.firstOrNull { it[6] == "Lz:ids:456" })

        // 新唯一索引存在且生效：同 canonical_key 再插一条会冲突
        var conflict = false
        try {
            db.execSQL(
                "INSERT INTO favourite_table (title, detail_url, img_url, source, created_at, canonical_key) " +
                    "VALUES ('dup', ?, '', ?, 300, 'Lz:ids:123')",
                arrayOf(urlA, SourceMode.Lz.name),
            )
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            conflict = true
        }
        assertTrue("同 canonical_key 应触发唯一索引冲突", conflict)

        // 旧 detail_url 唯一索引已随旧表删除；按规范身份查重才是唯一口径
        db.query(
            "SELECT name FROM sqlite_master WHERE type='index' AND tbl_name='favourite_table'"
        ).use { c ->
            val names = mutableListOf<String>()
            while (c.moveToNext()) names += c.getString(0)
            assertTrue(names.contains("index_favourite_table_canonical_key"))
            assertTrue(!names.contains("index_favourite_table_detail_url"))
        }
    }

    @Test
    fun migrate3to4_silisiliDifferentDomainsSamePathMerge() {
        val db = openLegacyDb("favourite_migration_silisili.db")
        db.execSQL(
            "INSERT INTO favourite_table (favourite_id, title, detail_url, img_url, source, created_at) " +
                "VALUES (1, 'A', 'https://a.silisili.link/voddetail/9.html', '', ?, 100)",
            arrayOf(SourceMode.Silisili.name),
        )
        db.execSQL(
            "INSERT INTO favourite_table (favourite_id, title, detail_url, img_url, source, created_at) " +
                "VALUES (2, 'B', 'https://b.silisili.link/voddetail/9.html', '', ?, 200)",
            arrayOf(SourceMode.Silisili.name),
        )
        MIGRATION_3_4.migrate(db)
        db.query("SELECT favourite_id, title, detail_url, canonical_key FROM favourite_table").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.count)
            assertEquals(1L, c.getLong(0))
            assertEquals("B", c.getString(1))
            assertEquals("https://b.silisili.link/voddetail/9.html", c.getString(2))
            assertEquals("Silisili:path:/voddetail/9.html", c.getString(3))
        }
    }
}
