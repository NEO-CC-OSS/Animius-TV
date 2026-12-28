package com.lanlinju.animius.data.local.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room 3→4：收藏表加 `canonical_key`（非空 + 唯一索引），去掉 detail_url 唯一索引，
 * 从旧 detail_url 回填身份并把同一身份的多条旧收藏合并为一条。非破坏性，不丢数据。
 *
 * 新表列顺序与 Room 期望的 schema 一致；索引名与 @Entity 默认命名一致
 * （index_favourite_table_canonical_key）。
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `favourite_table_new` (" +
                "`favourite_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`detail_url` TEXT NOT NULL, " +
                "`img_url` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, " +
                "`canonical_key` TEXT NOT NULL)"
        )

        val legacy = mutableListOf<FavouriteMigrationPlan.LegacyFavourite>()
        db.query(
            "SELECT favourite_id, title, detail_url, img_url, source, created_at " +
                "FROM favourite_table"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                legacy += FavouriteMigrationPlan.LegacyFavourite(
                    favouriteId = cursor.getLong(0),
                    title = cursor.getString(1),
                    detailUrl = cursor.getString(2),
                    imgUrl = cursor.getString(3),
                    source = cursor.getString(4),
                    createdAt = cursor.getLong(5),
                )
            }
        }

        FavouriteMigrationPlan.merge(legacy).forEach { row ->
            db.execSQL(
                "INSERT INTO `favourite_table_new` " +
                    "(`favourite_id`, `title`, `detail_url`, `img_url`, `source`, `created_at`, `canonical_key`) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf(
                    row.favouriteId,
                    row.title,
                    row.detailUrl,
                    row.imgUrl,
                    row.source,
                    row.createdAt,
                    row.canonicalKey,
                ),
            )
        }

        db.execSQL("DROP TABLE `favourite_table`")
        db.execSQL("ALTER TABLE `favourite_table_new` RENAME TO `favourite_table`")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_favourite_table_canonical_key` " +
                "ON `favourite_table` (`canonical_key`)"
        )
    }
}

/**
 * Room 4→5（2.1.1 / 09）：收藏身份从「源 + vod_id」改成「源 + 作品锚点」，并加 `metadata_id` 列。
 *
 * 旧数据没有 Bangumi id（`metadata_id` 一律 0），身份一律落到**标题锚**（`<MODE>|t:<归一化标题>`）；
 * `canonical_key` 之前是 `Lz:ids:123` 这种，迁移后同一源、同一部番的多条（不同域名/不同 vod_id）
 * 会合并成一条。非破坏性：只合并重复，不删除；`title/detail_url/img_url` 取最新一条、
 * `created_at` 取最早。
 *
 * 之后用户在详情页（元数据入口）打开这部番时，锚点会升级成 `m:<metadataId>` 并写回 `metadata_id`。
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `favourite_table_new` (" +
                "`favourite_id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`detail_url` TEXT NOT NULL, " +
                "`img_url` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, " +
                "`created_at` INTEGER NOT NULL, " +
                "`metadata_id` INTEGER NOT NULL, " +
                "`canonical_key` TEXT NOT NULL)"
        )

        val legacy = mutableListOf<FavouriteMigrationPlan.LegacyFavourite>()
        db.query(
            "SELECT favourite_id, title, detail_url, img_url, source, created_at " +
                "FROM favourite_table"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                legacy += FavouriteMigrationPlan.LegacyFavourite(
                    favouriteId = cursor.getLong(0),
                    title = cursor.getString(1),
                    detailUrl = cursor.getString(2),
                    imgUrl = cursor.getString(3),
                    source = cursor.getString(4),
                    createdAt = cursor.getLong(5),
                )
            }
        }

        FavouriteMigrationPlan.migrateToAnchors(legacy).forEach { row ->
            db.execSQL(
                "INSERT INTO `favourite_table_new` " +
                    "(`favourite_id`, `title`, `detail_url`, `img_url`, `source`, `created_at`, " +
                    "`metadata_id`, `canonical_key`) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf(
                    row.favouriteId,
                    row.title,
                    row.detailUrl,
                    row.imgUrl,
                    row.source,
                    row.createdAt,
                    row.metadataId,
                    row.canonicalKey,
                ),
            )
        }

        db.execSQL("DROP TABLE `favourite_table`")
        db.execSQL("ALTER TABLE `favourite_table_new` RENAME TO `favourite_table`")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_favourite_table_canonical_key` " +
                "ON `favourite_table` (`canonical_key`)"
        )
    }
}
